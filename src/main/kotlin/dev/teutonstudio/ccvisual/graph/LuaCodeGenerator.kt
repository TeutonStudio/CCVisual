package dev.teutonstudio.ccvisual.graph

import java.util.UUID
import dev.teutonstudio.ccvisual.project.LuaSource

class LuaCodeGenerator(
    private val registry: NodeTypeRegistry,
    private val snippets: SnippetCatalog = SnippetCatalog(),
) {
    private var needsMath = false
    private var needsCopycat = false
    private var preservedSources: Map<UUID, String> = emptyMap()
    private var resultVariables: Map<UUID, List<String>> = emptyMap()
    private var pureExpressionCalls: Set<UUID> = emptySet()
    private var activeResults: Set<UUID> = emptySet()
    private var activeHandler: UUID? = null

    private fun api(node: Node) = node.type.value.takeIf { it.startsWith(AeroworksCatalog.PREFIX) }
        ?.removePrefix(AeroworksCatalog.PREFIX)?.let(registry.aeroworks::function)

    private fun apiCall(node: Node, function: AeroworksCatalog.Function, graph: NodeGraph, input: (String) -> String): String =
        registry.aeroworks.call(function, node.params["global"] == true, {
            val pin = if (registry.aeroworks.invokesHandle(function)) "handle" else "address"
            require(connected(graph, node, pin) || node.params[pin] is String && node.params[pin] != "") { "CC-Aeroworks: $pin verbinden" }
            input(pin)
        }) { index, field ->
            val pin = "arg.$index"
            if (connected(graph, node, pin)) input(pin)
            else {
                val value = node.params[pin] ?: field.default
                if (field.optional && (value == null || value == "")) null else AeroworksCatalog.literal(value, field.type)
            }
        }

    private fun connected(graph: NodeGraph, node: Node, pin: String) = graph.dataConnections.any { it.to == PinRef(node.id, pin) }

    fun generate(graph: NodeGraph, preservedSources: Map<UUID, String> = emptyMap()): String {
        this.preservedSources = preservedSources
        needsMath = false
        needsCopycat = false
        val usedSnippets = graph.nodes.mapNotNull(::snippetId).distinct().mapNotNull(snippets::get)
        val prefix = usedSnippets.joinToString("\n\n") { snippet ->
            val args = snippet.inputs.joinToString(", ") { safeName(it.name) }
            "local function ${safeName(snippet.name)}($args)\n${indent(generateBody(snippet.graph))}\nend"
        }
        val body = generateBody(graph)
        val mathHelpers = if (needsMath && "local function __ccvisual_math(kind, op, n, a, b, context)" !in body)
            requireNotNull(javaClass.getResourceAsStream("/assets/ccvisual/lua/math.lua")).bufferedReader().use { it.readText() } else ""
        val copycatHelpers = if (needsCopycat && "local __ccvisual_copycat = (function()" !in body)
            requireNotNull(javaClass.getResourceAsStream("/assets/ccvisual/lua/copycat.lua")).bufferedReader().use { it.readText() } else ""
        val result = listOf(mathHelpers, copycatHelpers, prefix).filter(String::isNotBlank).joinToString("\n\n").let { generatedPrefix ->
            if (generatedPrefix.isEmpty()) body else generatedPrefix + "\n\n" + body
        }
        val imported = graph.nodes.any { LuaNodeSource.SOURCE in it.params || "blockKind" in it.params }
        return if (imported || result.isEmpty() || result.endsWith("\n")) result else result + "\n"
    }

    /** Render one statement against all its expression dependencies, without following execution wires. */
    fun generateStatement(node: Node, graph: NodeGraph): String {
        preservedSources = emptyMap()
        needsMath = false
        needsCopycat = false
        prepareCallResults(graph)
        activeResults = graph.nodes.filter { api(it)?.sequenced == true }.mapTo(mutableSetOf(), Node::id)
        activeHandler = graph.nodes.firstOrNull { it.type.value == AeroworksCatalog.HANDLER }?.id
        return try {
            statement(node, graph.copy(execConnections = emptyList()), graph.nodes.associateBy(Node::id), mutableSetOf())
        } finally {
            activeResults = emptySet()
            activeHandler = null
        }
    }

    private fun generateBody(graph: NodeGraph): String {
        prepareCallResults(graph)
        val nodes = graph.nodes.associateBy(Node::id)
        val incoming = graph.execConnections.map { it.to.nodeId }.toSet()
        val roots = graph.nodes.filter { node -> node.id !in incoming && node.id !in pureExpressionCalls && registry.resolve(node)?.pins.orEmpty().any { it is ExecPin } }
        val visited = mutableSetOf<UUID>()
        val handlers = roots.filter { it.type.value == AeroworksCatalog.HANDLER }
        require(handlers.isEmpty() || roots.size == 1) { "Gebundenen Display-Handler als einzigen Programmeinstieg verwenden" }
        return roots.map { statement(it, graph, nodes, visited) }.fold("") { result, part -> concatenate(result, part) }
    }

    private fun statement(node: Node, graph: NodeGraph, nodes: Map<UUID, Node>, visited: MutableSet<UUID>): String {
        val outerResults = activeResults
        val outerHandler = activeHandler
        return try {
            statementInScope(node, graph, nodes, visited)
        } finally {
            activeResults = outerResults
            activeHandler = outerHandler
        }
    }

    private fun statementInScope(node: Node, graph: NodeGraph, nodes: Map<UUID, Node>, visited: MutableSet<UUID>): String {
        require(visited.add(node.id)) { "Zyklus oder mehrfach verwendeter Ausführungsknoten: ${node.id}" }
        fun next(pin: String): String = graph.execConnections.firstOrNull { it.from == PinRef(node.id, pin) }
            ?.to?.nodeId?.let(nodes::get)?.let { statement(it, graph, nodes, visited) }.orEmpty()
        fun expr(pin: String): String {
            val source = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, pin) }?.from
                ?: return literal(node.params[pin] ?: registry.resolve(node)?.defaultParams?.get(pin))
            return nodes[source.nodeId]?.let { expression(it, source.pinId, graph, nodes, mutableSetOf()) } ?: "nil"
        }
        fun finish(code: String, preserveEnvelope: Boolean = true): String {
            val emitted = if (preserveEnvelope) LuaNodeSource.envelope(node, code) else code
            return concatenate(emitted, next("next"))
        }
        api(node)?.let { function ->
            val call = apiCall(node, function, graph, ::expr)
            val prefix = assignmentPrefix(node)
            activeResults = activeResults + node.id
            return finish(if (prefix.isEmpty()) "do $call end" else prefix + call)
        }
        if (node.type.value == AeroworksCatalog.HANDLER) {
            require(activeHandler == null) { "Display-Handler können nicht verschachtelt werden" }
            activeHandler = node.id
            val callbacks = registry.aeroworks.displayHandlers.mapNotNull { name ->
                next(name).takeIf(String::isNotBlank)?.let { "$name = function(_gs_event)\n${indent(it)}\nend," }
            }
            require(callbacks.isNotEmpty()) { "Mindestens einen Display-Callback verbinden" }
            return "return {\n${indent(callbacks.joinToString("\n"))}\n}"
        }
        if (node.type.value == "function.input") return next("next")
        if (node.type.value == "function.output") {
            val card = node.params["functionId"]?.toString()?.let { runCatching { UUID.fromString(it) }.getOrNull() }?.let(registry::card)
            val linked = graph.dataConnections.any { it.to.nodeId == node.id }
            val configured = card?.returns.orEmpty().any { it.id in node.params }
            if (linked || configured) return LuaNodeSource.envelope(node, "return " + card?.returns.orEmpty().joinToString(", ") { socket ->
                val edge = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, socket.id) }
                edge?.from?.let { source -> nodes[source.nodeId]?.let { expression(it, source.pinId, graph, nodes, mutableSetOf()) } }
                    ?: node.params[socket.id]?.let(::literal)
                    ?: LuaGraphParser.splitArguments(node.params["rawValues"]?.toString().orEmpty()).getOrNull(card!!.returns.indexOf(socket)) ?: "nil"
            })
            return LuaNodeSource.unchanged(node) ?: node.params["rawValues"]?.toString()?.let {
                LuaNodeSource.envelope(node, "return" + if (it.isBlank()) "" else " $it")
            }.orEmpty()
        }
        if ("blockKind" in node.params) {
            val count = (node.params["branchCount"] as? Number)?.toInt() ?: 1
            val block = buildString {
                for (branch in 0 until count) {
                    append(node.params["header.$branch"]?.toString().orEmpty())
                    append(next("body.$branch"))
                }
                append(node.params["footer"]?.toString().orEmpty())
            }
            return finish(block, preserveEnvelope = false)
        }
        // A connected expression changes a statement even when its textual parameters did not change.
        val connected = graph.dataConnections.any { it.to.nodeId == node.id }
        val needsBinding = resultVariables[node.id]?.withIndex()?.any { (index, name) -> node.params["result.$index"] != name } == true
        val original = (preservedSources[node.id] ?: LuaNodeSource.unchanged(node)?.takeUnless { connected })?.takeUnless { needsBinding }
        if (original != null) {
            fun mathDependency(id: UUID, seen: Set<UUID> = emptySet()): Boolean = id !in seen &&
                (nodes[id]?.let { MathNodes.kind(it) != null } == true || graph.dataConnections.filter { it.to.nodeId == id }
                    .any { mathDependency(it.from.nodeId, seen + id) })
            if (mathDependency(node.id)) needsMath = true
            fun copycatDependency(id: UUID, seen: Set<UUID> = emptySet()): Boolean = id !in seen &&
                (nodes[id]?.let { CopycatNodes.definition(it) != null } == true || graph.dataConnections.filter { it.to.nodeId == id }
                    .any { copycatDependency(it.from.nodeId, seen + id) })
            if (copycatDependency(node.id)) needsCopycat = true
            return concatenate(original, next("next"))
        }
        if (StandardNodes.definition(node) != null) {
            require(StandardNodes.problems(node).isEmpty()) { "Ungültiger Knoten ${node.id}: ${StandardNodes.problems(node)}" }
            StandardNodes.call(node, ::expr)?.let { call -> return finish(assignmentPrefix(node) + call) }
            return when (node.type.value) {
                "control.forever" -> finish("while true do\n${indent(next("body"))}\nend")
                "control.repeat" -> finish("for __ccvisual_repeat_${node.id.toString().replace("-", "")} = 1, math.floor(${expr("count")}) do\n${indent(next("body"))}\nend")
                "terminal.clear" -> finish("term.clear()\nterm.setCursorPos(1, 1)")
                "table.set" -> finish("do\n    local __ccvisual_table = ${expr("table")}\n    __ccvisual_table[${expr("key")}] = ${expr("value")}\nend")
                "timer.wait" -> {
                    val suffix = node.id.toString().replace("-", "")
                    finish("do\n    local __ccvisual_timer_$suffix = ${expr("timer")}\n    local __ccvisual_event_$suffix\n    repeat\n        local __ccvisual_name_$suffix\n        __ccvisual_name_$suffix, __ccvisual_event_$suffix = os.pullEvent(\"timer\")\n    until __ccvisual_event_$suffix == __ccvisual_timer_$suffix\nend")
                }
                else -> error("${node.type}: Ausdrucksknoten kann nicht als Ablauf ausgeführt werden")
            }
        }
        return when (node.type.value) {
            "control.start" -> next("next")
            "control.if" -> finish(buildString {
                append("if ${node.params["rawCondition"] ?: expr("condition")} then")
                next("then").takeIf(String::isNotBlank)?.let { append("\n${indent(it)}") }
                val otherwise = next("else")
                if (otherwise.isNotBlank()) append("\nelse\n${indent(otherwise)}")
                append("\nend")
            })
            "control.while" -> finish("while ${node.params["rawCondition"] ?: expr("condition")} do\n${indent(next("body"))}\nend")
            "variable.set" -> finish((if (node.params["local"] == true) "local " else "") + "${safeName(node.params["name"]?.toString() ?: "value")} = ${if (connected) expr("value") else node.params["rawValue"] ?: expr("value")}")
            "function.call" -> finish(assignmentPrefix(node) + "${safePath(node.params["function"]?.toString() ?: "unknown")}(${if (connected) arguments(node, graph, nodes) else node.params["rawArguments"] ?: arguments(node, graph, nodes)})")
            "function.external" -> finish(assignmentPrefix(node) + "${invocationSymbol(node, graph, nodes)}(${externalArguments(node, graph, nodes)})")
            "function.definition" -> finish(node.params["code"]?.toString().orEmpty(), preserveEnvelope = false)
            "function.return" -> {
                val values = if (connected) arguments(node, graph, nodes) else node.params["rawValues"]?.toString().orEmpty()
                finish("return" + if (values.isBlank()) "" else " $values")
            }
            "snippet.call" -> finish("${safeName(snippet(node)?.name ?: node.params["name"]?.toString() ?: "snippet")}(${arguments(node, graph, nodes)})")
            "raw.lua", "raw.section" -> finish(node.params["code"]?.toString().orEmpty(), preserveEnvelope = false)
            "flow.condition", "flow.loop" -> finish(node.params["code"]?.toString().orEmpty(), preserveEnvelope = false)
            "card.script", "card.group" -> next("next")
            else -> if (registry.card(node) != null) {
                finish(assignmentPrefix(node) + "${invocationSymbol(node, graph, nodes)}(${functionArguments(node, graph, nodes)})")
            } else if (node.type.value.startsWith("peripheral.")) {
                finish(assignmentPrefix(node) + "${expr("handle")}.${node.type.value.substringAfterLast('.')}(${arguments(node, graph, nodes, setOf("handle"))})")
            } else finish(expression(node, "result", graph, nodes, mutableSetOf()))
        }
    }

    private fun expression(node: Node, outputPin: String, graph: NodeGraph, nodes: Map<UUID, Node>, visiting: MutableSet<UUID>): String {
        if (!visiting.add(node.id)) return "nil"
        fun input(pin: String): String {
            val source = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, pin) }?.from
            return source?.let { nodes[it.nodeId]?.let { n -> expression(n, it.pinId, graph, nodes, visiting.toMutableSet()) } }
                ?: literal(node.params[pin] ?: registry.resolve(node)?.defaultParams?.get(pin))
        }
        api(node)?.let { function ->
            if (function.sequenced) {
                require(node.id in activeResults) { "CC-Aeroworks-Aufruf muss vor seiner Rückgabe ausgeführt werden: ${function.method}" }
                return outputValue(node, outputPin, "nil")
            }
            return "(${apiCall(node, function, graph, ::input)})"
        }
        if (node.type.value == AeroworksCatalog.HANDLER) {
            require(activeHandler == node.id) { "Display-Ereignis nur im gebundenen Handler verfügbar" }
            return "_gs_event"
        }
        if (StandardNodes.definition(node) != null) require(StandardNodes.problems(node).isEmpty()) { "Ungültiger Knoten ${node.id}: ${StandardNodes.problems(node)}" }
        CopycatNodes.expression(node, ::input)?.let {
            require(CopycatNodes.problems(node, graph.dataConnections.filter { edge -> edge.to.nodeId == node.id }.map { edge -> edge.to.pinId }.toSet()).isEmpty()) {
                "Ungültiger Copycat-Knoten " + node.id
            }
            needsCopycat = true
            return it
        }
        StandardNodes.expression(node, ::input)?.let { return it }
        if (StandardNodes.isEffect(node)) return outputValue(node, outputPin, "nil")
        if (MathNodes.kind(node) != null) {
            needsMath = true
            require(MathNodes.problems(node).isEmpty()) { "Ungültiger Rechner ${node.id}: ${MathNodes.problems(node)}" }
            val args = MathNodes.inputs(node).map { pin ->
                val source = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, pin.id) }?.from
                if (source != null) nodes[source.nodeId]?.let { expression(it, source.pinId, graph, nodes, visiting.toMutableSet()) } ?: "nil"
                else MathNodes.literal(node, pin)
            }
            return "__ccvisual_math(${quote(MathNodes.kind(node)!!)}, ${quote(MathNodes.operation(node))}, ${MathNodes.dimension(node)}, ${args[0]}, ${args.getOrElse(1) { "nil" }}, ${quote("${MathNodes.resolve(node)!!.title} (${node.id})")})"
        }
        return when (node.type.value) {
            "literal.number" -> (node.params["value"] as? Number)?.toString() ?: "0"
            "literal.string" -> quote(node.params["value"]?.toString().orEmpty())
            "literal.boolean" -> ((node.params["value"] as? Boolean) ?: false).toString()
            "variable.get" -> safeName(node.params["name"]?.toString() ?: "value")
            "operator.binary" -> "(${input("left")} ${node.params["operator"] ?: "+"} ${input("right")})"
            "peripheral.wrap" -> "peripheral.wrap(${input("side")})"
            "peripheral.wrap_nickname" -> "peripheral.wrap(require(\"ccvisual.peripherals\").resolveNickname(${input("nickname")}))"
            "function.call" -> outputValue(node, outputPin, "${safePath(node.params["function"]?.toString() ?: "unknown")}(${node.params["rawArguments"] ?: arguments(node, graph, nodes)})")
            "function.external" -> outputValue(node, outputPin, "${invocationSymbol(node, graph, nodes)}(${externalArguments(node, graph, nodes)})")
            "function.input" -> registry.card(node.params["functionId"]?.toString()?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: UUID(0, 0))
                ?.parameters?.find { it.id == outputPin }?.codeName ?: node.params["name.$outputPin"]?.toString() ?: "nil"
            else -> if (registry.card(node) != null) outputValue(node, outputPin, "${invocationSymbol(node, graph, nodes)}(${functionArguments(node, graph, nodes)})")
            else if (isPeripheralCall(node)) outputValue(node, outputPin, "nil") else literal(node.params[outputPin])
        }
    }

    private fun callSymbol(node: Node): String = node.params["callSymbol"]?.toString()
        ?: registry.card(node)?.symbol ?: "unknown"

    private fun assignmentPrefix(node: Node): String {
        val explicit = (0 until node.params.size).mapNotNull { index -> node.params["result.$index"]?.toString() }.takeWhile(String::isNotBlank)
        val names = resultVariables[node.id] ?: explicit
        if (names.isEmpty()) return ""
        val local = node.params["local"] == true || explicit.isEmpty()
        val temporaries = names.filter { it !in explicit }
        val declarations = if (!local && temporaries.isNotEmpty()) "local " + temporaries.joinToString(", ") + "\n" else ""
        return declarations + (if (local) "local " else "") + names.joinToString(", ") + " = "
    }

    private fun isPeripheralCall(node: Node) = node.type.value.startsWith("peripheral.") &&
        node.type.value !in setOf("peripheral.wrap", "peripheral.wrap_nickname")
    private fun isCall(node: Node) = api(node)?.sequenced == true || node.type.value in setOf("function.call", "function.external") || registry.card(node) != null || StandardNodes.outputs(node).isNotEmpty() && StandardNodes.isEffect(node) || isPeripheralCall(node)

    private fun outputIndex(node: Node, pin: String): Int = StandardNodes.outputs(node).indexOfFirst { it.id == pin }.takeIf { it >= 0 }
        ?: registry.card(node)?.returns?.indexOfFirst { it.id == pin }?.takeIf { it >= 0 }
        ?: pin.removePrefix("result.").toIntOrNull() ?: 0

    private fun prepareCallResults(graph: NodeGraph) {
        val names = graph.nodes.flatMap { it.params.values }.filterIsInstance<String>().flatMap { value ->
            LuaSource.tokens(value).filterNot { it.trivia }.map { it.text }
        }.toMutableSet()
        val pure = mutableSetOf<UUID>()
        val bindings = mutableMapOf<UUID, List<String>>()
        graph.nodes.filter(::isCall).forEach { node ->
            val referenced = graph.dataConnections.filter { it.from.nodeId == node.id }
            val aero = api(node)
            val standard = StandardNodes.isEffect(node) || isPeripheralCall(node) || aero?.sequenced == true
            if (aero != null && referenced.isEmpty()) return@forEach
            if (referenced.isEmpty() && !standard) return@forEach
            val named = node.params.keys.any { it.startsWith("result.") }
            val executes = standard || named || LuaNodeSource.SOURCE in node.params || graph.execConnections.any { it.from.nodeId == node.id || it.to.nodeId == node.id }
            if (!executes) { pure += node.id; return@forEach }
            val last = maxOf(referenced.maxOfOrNull { outputIndex(node, it.from.pinId) } ?: 0,
                node.params.keys.mapNotNull { it.removePrefix("result.").toIntOrNull() }.maxOrNull() ?: 0)
            bindings[node.id] = (0..last).map { index -> node.params["result.$index"]?.toString() ?: run {
                var name = "__ccvisual_${node.id.toString().replace("-", "")}_$index"
                while (!names.add(name)) name += "_"
                name
            } }
        }
        resultVariables = bindings
        pureExpressionCalls = pure
    }

    private fun invocationSymbol(node: Node, graph: NodeGraph, nodes: Map<UUID, Node>): String {
        val symbol = callSymbol(node)
        if (':' !in symbol) return symbol
        val self = registry.card(node)?.parameters?.firstOrNull { it.codeName == "self" } ?: return symbol
        val edge = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, self.id) } ?: return symbol
        val receiver = nodes[edge.from.nodeId]?.let { expression(it, edge.from.pinId, graph, nodes, mutableSetOf()) } ?: "nil"
        return if (LuaSource.key(receiver) == LuaSource.key(symbol.substringBeforeLast(':'))) symbol
            else "($receiver):${symbol.substringAfterLast(':')}"
    }

    private fun functionArguments(node: Node, graph: NodeGraph, nodes: Map<UUID, Node>): String {
        val card = registry.card(node) ?: return node.params["rawArguments"]?.toString().orEmpty()
        val parameters = card.parameters.filterNot { it.codeName == "self" && ':' in callSymbol(node) }
        val hasConnections = parameters.any { graph.dataConnections.any { edge -> edge.to == PinRef(node.id, it.id) } }
        val hasConstants = parameters.any { it.id in node.params }
        if (!hasConnections && !hasConstants) return node.params["rawArguments"]?.toString().orEmpty()
        val fallback = LuaGraphParser.splitArguments(node.params["rawArguments"]?.toString().orEmpty())
        return parameters.mapIndexed { index, pin ->
            val edge = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, pin.id) }
            edge?.from?.let { source -> nodes[source.nodeId]?.let { expression(it, source.pinId, graph, nodes, mutableSetOf()) } }
                ?: node.params[pin.id]?.let(::literal)
                ?: fallback.getOrNull(index) ?: node.params["arg.$index"]?.toString() ?: "nil"
        }.joinToString(", ")
    }

    private fun externalArguments(node: Node, graph: NodeGraph, nodes: Map<UUID, Node>): String {
        val count = maxOf(LuaGraphParser.splitArguments(node.params["rawArguments"]?.toString().orEmpty()).size,
            node.params.keys.mapNotNull { it.removePrefix("arg.").toIntOrNull()?.plus(1) }.maxOrNull() ?: 0,
            graph.dataConnections.filter { it.to.nodeId == node.id }.mapNotNull { it.to.pinId.removePrefix("arg.").toIntOrNull()?.plus(1) }.maxOrNull() ?: 0)
        if (graph.dataConnections.none { it.to.nodeId == node.id }) return node.params["rawArguments"]?.toString().orEmpty()
        val fallback = LuaGraphParser.splitArguments(node.params["rawArguments"]?.toString().orEmpty())
        return (0 until count).joinToString(", ") { index ->
            val edge = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, "arg.$index") }
            edge?.from?.let { source -> nodes[source.nodeId]?.let { expression(it, source.pinId, graph, nodes, mutableSetOf()) } }
                ?: fallback.getOrNull(index) ?: node.params["arg.$index"]?.toString() ?: "nil"
        }
    }

    private fun outputValue(node: Node, outputPin: String, call: String): String {
        val index = outputIndex(node, outputPin)
        val name = resultVariables[node.id]?.getOrNull(index) ?: node.params["result.$index"]?.toString()
        // Assigned results are read once; expressions must never repeat a side-effecting call.
        return name ?: if (index == 0) call else "(select(${index + 1}, $call))"
    }

    private fun concatenate(first: String, second: String): String = when {
        first.isEmpty() -> second
        second.isEmpty() -> first
        first.endsWith("\n") || second.startsWith("\n") || ('\n' in first && first.substringAfterLast('\n').all(Char::isWhitespace)) -> first + second
        else -> "$first\n$second"
    }

    private fun arguments(node: Node, graph: NodeGraph, nodes: Map<UUID, Node>, excluded: Set<String> = emptySet()): String {
        val definition = registry.resolve(node)
        return definition?.pins.orEmpty().filterIsInstance<DataPin>().filter { it.direction == PinDirection.INPUT && it.id !in excluded }
            .joinToString(", ") { pin ->
                val edge = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, pin.id) }
                edge?.from?.let { source -> nodes[source.nodeId]?.let { expression(it, source.pinId, graph, nodes, mutableSetOf()) } }
                    ?: literal(node.params[pin.id])
            }
    }

    private fun snippetId(node: Node): UUID? = (node.params["snippetId"] as? UUID)
        ?: node.params["snippetId"]?.toString()?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    private fun snippet(node: Node) = snippetId(node)?.let(snippets::get)
    private fun literal(value: Any?): String = when (value) { null -> "nil"; is String -> quote(value); is Boolean, is Number -> value.toString(); else -> "nil" }
    private fun quote(value: String) = buildString {
        append('"')
        value.forEach { char -> when (char) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (char.code < 32 || char.code == 127) append("\\" + char.code.toString().padStart(3, '0')) else append(char)
        } }
        append('"')
    }
    private fun safeName(value: String) = value.replace(Regex("[^A-Za-z0-9_]"), "_").let { if (it.firstOrNull()?.isDigit() == true) "_$it" else it }.ifBlank { "value" }
    private fun safePath(value: String) = value.split('.').joinToString(".", transform = ::safeName)
    private fun indent(value: String) = value.lineSequence().joinToString("\n") { "    $it" }
    private fun String.prependIfNotBlank() = if (isBlank()) "" else "\n$this"
}
