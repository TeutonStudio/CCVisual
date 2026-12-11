package dev.teutonstudio.ccvisual.graphpack

import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import dev.teutonstudio.ccvisual.graph.AeroworksCatalog
import dev.teutonstudio.ccvisual.runtime.ProjectBundle

internal class PackCompiler(private val pack: GraphPack, private val catalog: AeroworksCatalog) {
    private val cards = mutableMapOf<String, PackCard>()
    private val activeCards = linkedSetOf<String>()
    private var budget = 0

    fun compile(id: String): String {
        budget = 0
        cards.clear()
        val card = card(id)
        return try {
            when (card.mode) {
                "syntax" -> syntax(card)
                "declarative" -> Declarative(card).compile()
                else -> error("Referenzkarte hat keinen Lua-Einstieg")
            }
        } catch (problem: IllegalArgumentException) {
            throw IllegalArgumentException("${pack.cards.getValue(id).name}: ${problem.message}", problem)
        } catch (problem: IllegalStateException) {
            throw IllegalArgumentException("${pack.cards.getValue(id).name}: ${problem.message}", problem)
        }
    }

    private fun card(id: String) = cards.getOrPut(id) { pack.graphCard(id) }

    private fun syntax(card: PackCard): String {
        require(activeCards.size < 128 && activeCards.add(card.id)) { "Zyklus zwischen Lua-Definitionen: ${card.id}" }
        val activeNodes = linkedSetOf<String>()
        val output = StringBuilder()
        fun emit(text: String) {
            require(output.length.toLong() + text.length <= GraphPack.MAX_FILE_SIZE) { "Lua-Ausgabe ist zu groß" }
            output.append(text)
        }
        fun render(id: String) {
            require(++budget <= 60_000 && activeNodes.size < 512 && activeNodes.add(id)) { "Zyklus oder Größenlimit am Lua-Knoten $id" }
            val node = card.index.getValue(id)
            require(node.kind.startsWith("LUA_SYNTAX")) { "Lua-Syntax am Eingang fehlt: ${node.label}" }
            val pieces = node.params.array("pieces")
            if (node.params.get("inline")?.asBoolean == true && node.reference != null) {
                val definition = card(node.reference)
                emit(syntax(definition))
            } else {
                require(pieces.size() == node.inputs.size + 1) { "Ungültige Lua-Syntax: ${node.label}" }
                node.inputs.forEachIndexed { index, port ->
                    emit(pieces[index].asString)
                    port.source?.let(::render) ?: require(port.optional) { "Lua-Eingang offen: ${node.label} / ${port.label}" }
                }
                emit(pieces[pieces.size() - 1].asString)
            }
            activeNodes.remove(id)
        }
        return try {
            render(requireNotNull(card.root) { "Lua-Ergebnis fehlt" })
            output.toString()
        } finally {
            activeCards.remove(card.id)
        }
    }

    private class Context(
        val depth: Int = 0,
        val cache: MutableMap<String, String> = mutableMapOf(),
        val results: MutableMap<String, List<String>> = mutableMapOf(),
        val handler: Boolean = false,
    ) {
        fun child(handler: Boolean = this.handler) = Context(depth + 1, cache.toMutableMap(), results.toMutableMap(), handler)
    }

    private inner class Declarative(private val card: PackCard) {
        private val lines = StringBuilder()
        private val uses = card.nodes.flatMap { it.inputs.mapNotNull(PackPort::source) }.groupingBy { it }.eachCount()
        private val stable = mutableMapOf<String, Boolean>()
        private val active = linkedSetOf<String>()
        private var work = 0
        private var serial = 0

        fun compile(): String {
            val root = card.index[card.root] ?: error("Skript am Ergebnisknoten verbinden")
            run(root, Context())
            return lines.toString()
        }

        private fun emit(context: Context, line: String) {
            require(lines.length.toLong() + line.length + context.depth * 4 + 1 <= GraphPack.MAX_FILE_SIZE) { "Lua-Ausgabe ist zu groß" }
            lines.append("    ".repeat(context.depth)).appendLine(line)
        }

        private fun <T> visit(node: PackNode, action: () -> T): T {
            require(++work <= 20_000 && active.size < 512 && active.add(node.id)) { "Zyklus oder Kompilierungslimit bei ${node.label}" }
            return try { action() } finally { active.remove(node.id) }
        }

        private fun kind(node: PackNode) = node.kind.removePrefix("LUA_").also {
            if (it.startsWith("AERO") || it in setOf("NIL", "TABLE_VALUE", "TABLE_GET", "AS_NUMBER")) {
                require(pack.schema == 2) { "Dieser Knoten benötigt Graphpaket 2" }
            }
        }

        private fun api(kind: String): AeroworksCatalog.Function {
            require(AeroworksCatalog.REQUIREMENT in pack.requirements) { "Graphpaket benötigt ${AeroworksCatalog.REQUIREMENT}" }
            return catalog.function(kind.removePrefix("AERO.")) ?: error("CC-Aeroworks ${AeroworksCatalog.VERSION} bzw. Lua-Knoten fehlt: $kind")
        }

        private fun apiCall(node: PackNode, function: AeroworksCatalog.Function, ctx: Context, inline: Boolean): String =
            catalog.call(function, node.params.get("global")?.asBoolean == true, {
                argument(node, if (catalog.invokesHandle(function)) "handle" else "address", ctx, inline)
            }) { index, field ->
                val key = "arg_$index"
                val port = node.inputs.firstOrNull { it.id == key } ?: error("CC-Aeroworks-Eingang fehlt: ${field.name}")
                val value = node.params.get(key)?.takeUnless(JsonElement::isJsonNull) ?: field.default
                if (port.source != null) argument(node, key, ctx, inline)
                else if (value == null && field.optional) null
                else AeroworksCatalog.literal(value, field.type)
            }
        private fun stable(node: PackNode, depth: Int = 0): Boolean {
            require(depth < 512) { "Zyklus bei ${node.label}" }
            return stable.getOrPut(node.id) {
                val kind = kind(node)
                (kind in literals || kind in operators || kind in setOf("NOT", "SQRT", "POSITION", "ARG_NUMBER")) &&
                    node.inputs.all { port -> port.source?.let { stable(card.index.getValue(it), depth + 1) } ?: true }
            }
        }

        private fun argument(node: PackNode, key: String, ctx: Context, inline: Boolean): String {
            val port = node.inputs.firstOrNull { it.id == key } ?: error("Unbekannter Anschluss: ${node.label} / $key")
            val source = port.source?.let(card.index::getValue)
            val fallback = node.params.get(key)?.takeUnless(JsonElement::isJsonNull) ?: port.default
            if (source != null) {
                val type = source.output ?: error("Ausgangstyp fehlt bei ${source.label}")
                require(compatiblePackPorts(type, port.type, source.kind)) { "Inkompatibler Anschluss: ${node.label} / ${port.label}" }
            }
            if (key == "side" && methods[kind(node)]?.startsWith("redstone.") == true) {
                val text = source?.params?.get("value")?.asString ?: fallback?.asString
                return ProjectBundle.luaString(side(text ?: error("Redstone-Seite fehlt")))
            }
            return if (source != null) expression(source, ctx, inline) else literal(fallback, port.type)
        }

        private fun expression(node: PackNode, ctx: Context, inline: Boolean): String = visit(node) {
            if (!inline) ctx.cache[node.id]?.let { return@visit it }
            val kind = kind(node)
            node.params.get("staticValue")?.let { value ->
                return@visit if (node.output == "POSITION") {
                    val point = value.asJsonObject
                    "({x=${literal(point.get("x"), "INT")}, y=${literal(point.get("y"), "INT")}, z=${literal(point.get("z"), "INT")}})"
                } else literal(value, requireNotNull(node.output))
            }
            if (kind in literals) {
                val value = node.params.get("value")
                return@visit if (kind == "SIDE") ProjectBundle.luaString(side(value.asString)) else literal(value, kind)
            }
            fun arg(id: String, forceInline: Boolean = false) = argument(node, id, ctx, inline || forceInline)
            val op = operators[kind]
            val code = when {
                op != null -> "(${arg("a")} $op ${arg("b", op == "and" || op == "or")})"
                kind == "NOT" -> "(not ${arg("value")})"
                kind == "ARG_NUMBER" -> "tonumber(arg[${arg("index")}])"
                kind == "POSITION" -> "({x=${arg("x")}, y=${arg("y")}, z=${arg("z")}})"
                kind == "ADDON_CALL" -> addonCall(node, ctx, inline)
                kind.startsWith("AERO.") && ".return." in kind -> {
                    val producer = kind.substringBeforeLast(".return.")
                    val index = kind.substringAfterLast(".return.").toInt() - 1
                    val source = node.inputs.singleOrNull { it.id == "call" }?.source ?: error("CC-Aeroworks-Aufruf verbinden")
                    require(kind(card.index.getValue(source)) == producer) { "Falscher CC-Aeroworks-Aufruf für diese Rückgabe" }
                    ctx.results[source]?.getOrNull(index) ?: error("CC-Aeroworks-Aufruf vor seiner Rückgabe ausführen")
                }
                kind.startsWith("AERO.") -> {
                    val function = api(kind)
                    require(!function.sequenced) { "CC-Aeroworks-Aufruf als Aktion ausführen" }
                    "(${apiCall(node, function, ctx, inline)})"
                }
                kind == "TABLE_VALUE" -> AeroworksCatalog.literal(node.params.get("value"), "table")
                kind == "AS_NUMBER" -> "assert(tonumber(${arg("value")}), \"Numerischer Pulteingang erwartet\")"
                kind == "TABLE_GET" -> "(${arg("table")})[${arg("key")}]"
                kind == "AERO_FIRST_DESK" -> "(function(desks) local key = nil; for id in pairs(desks) do if key == nil or id < key then key = id end end; return assert(desks[key], \"No CC-Aeroworks desk found\") end)(${arg("desks")})"
                kind == "AERO_HANDLER_EVENT" -> {
                    require(ctx.handler) { "Display-Ereignis nur im gebundenen Handler verfügbar" }
                    "_gs_event"
                }
                else -> {
                    val method = methods[kind] ?: error("Nicht unterstützter Ausdruck: ${node.label}")
                    "$method(${node.inputs.joinToString(", ") { arg(it.id) }})"
                }
            }
            if (!inline && kind != "POSITION" && (uses[node.id] ?: 0) > 1 && stable(node)) {
                val name = next()
                emit(ctx, "local $name = $code")
                ctx.cache[node.id] = name
                name
            } else code
        }

        private fun run(node: PackNode, ctx: Context): Unit = visit(node) {
            fun body(port: String, scope: Context = ctx, optional: Boolean = false) {
                val source = node.inputs.firstOrNull { it.id == port }?.source
                if (source != null) run(card.index.getValue(source), scope)
                else require(optional) { "Skriptanschluss fehlt: ${node.label} / $port" }
            }
            fun arg(port: String, inline: Boolean = false) = argument(node, port, ctx, inline)
            val kind = kind(node)
            require(node.output == "SCRIPT") { "Skript erwartet bei ${node.label}" }
            when {
                kind.startsWith("AERO.") -> {
                    val function = api(kind)
                    require(function.sequenced) { "CC-Aeroworks-Leseaufruf als Wert verbinden" }
                    val code = apiCall(node, function, ctx, false)
                    val names = function.returns.map { next() }
                    if (names.isEmpty()) emit(ctx, "do $code end")
                    else {
                        emit(ctx, "local ${names.joinToString(", ")} = $code")
                        ctx.results[node.id] = names
                    }
                }
                kind == "AERO_HANDLER" -> {
                    require(node.id == card.root) { "Display-Handler direkt mit dem Programm verbinden" }
                    val callbacks = node.inputs.filter { it.source != null }
                    require(callbacks.isNotEmpty() && callbacks.all { it.id in catalog.displayHandlers }) { "Gültigen Display-Callback verbinden" }
                    emit(ctx, "return {")
                    callbacks.forEach { callback ->
                        val scope = ctx.child(handler = true)
                        emit(scope, "${callback.id} = function(_gs_event)")
                        body(callback.id, scope.child())
                        emit(scope, "end,")
                    }
                    emit(ctx, "}")
                }
                kind == "SEQUENCE" -> node.inputs.forEach { body(it.id) }
                kind == "IF" -> {
                    if (node.params.get("twoConditions")?.asBoolean == true) {
                        require(node.inputs.any { it.id in setOf("yes", "both", "secondOnly", "no") && it.source != null }) { "Mindestens einen Zweig verbinden" }
                        val firstValue = arg("condition")
                        val first = next()
                        emit(ctx, "local $first = $firstValue")
                        val secondValue = arg("condition2")
                        val second = next()
                        emit(ctx, "local $second = $secondValue")
                        fun secondBranch(parent: Context, yes: String, no: String) {
                            emit(parent, "if $second then")
                            body(yes, parent.child(), true)
                            emit(parent, "else")
                            body(no, parent.child(), true)
                            emit(parent, "end")
                        }
                        emit(ctx, "if $first then")
                        secondBranch(ctx.child(), "both", "yes")
                        emit(ctx, "else")
                        secondBranch(ctx.child(), "secondOnly", "no")
                    } else {
                        emit(ctx, "if ${arg("condition")} then")
                        body("yes", ctx.child())
                        if (node.inputs.any { it.id == "no" && it.source != null }) {
                            emit(ctx, "else")
                            body("no", ctx.child())
                        }
                    }
                    emit(ctx, "end")
                }
                kind == "WHILE" -> {
                    emit(ctx, "while ${arg("condition", true)} do")
                    body("body", ctx.child())
                    emit(ctx, "end")
                }
                kind == "REPEAT" -> {
                    val index = ++serial
                    emit(ctx, "for _gsi$index = 1, ${arg("count")} do")
                    body("body", ctx.child())
                    emit(ctx, "end")
                }
                kind == "ADDON_CALL" -> emit(ctx, addonCall(node, ctx, false))
                else -> {
                    val method = methods[kind] ?: error("Unbekannte Aktion: ${node.label}")
                    emit(ctx, "$method(${node.inputs.joinToString(", ") { arg(it.id) }})")
                }
            }
        }

        private fun next() = "_gs${++serial}"

        private fun addonCall(node: PackNode, ctx: Context, inline: Boolean): String {
            val method = node.params.string("method")
            require(identifier.matches(method)) { "Ungültiger Lua-Methodenname" }
            val mode = node.params.string("receiver")
            val arguments = node.inputs.filter { it.id != "address" }.map { argument(node, it.id, ctx, inline) }
            val quoted = ProjectBundle.luaString(method)
            return when (mode) {
                "peripheral" -> "peripheral.call(${(listOf(argument(node, "address", ctx, inline), quoted) + arguments).joinToString(", ")})"
                "nickname" -> {
                    val address = argument(node, "address", ctx, inline)
                    "peripheral.call(${(listOf("require(\"ccvisual.peripherals\").resolveNickname($address)", quoted) + arguments).joinToString(", ")})"
                }
                "global" -> {
                    val api = node.params.string("api")
                    require(identifier.matches(api)) { "Ungültiger Lua-API-Name" }
                    "$api[$quoted](${arguments.joinToString(", ")})"
                }
                "module" -> {
                    val module = node.params.string("api")
                    require(moduleName.matches(module)) { "Ungültiger Lua-Modulname" }
                    "require(${ProjectBundle.luaString(module)})[$quoted](${arguments.joinToString(", ")})"
                }
                else -> error("Unbekannter Lua-Aufruf: $mode")
            }
        }
    }

    private companion object {
        val identifier = Regex("[A-Za-z_][A-Za-z_0-9]*")
        val moduleName = Regex("[A-Za-z_][A-Za-z_0-9.]*")
        val literals = setOf("INT", "COUNT", "NUMBER", "STRING", "BOOLEAN", "SIDE", "NIL")
        val operators = mapOf("ADD" to "+", "SUBTRACT" to "-", "MULTIPLY" to "*", "DIVIDE" to "/",
            "LESS" to "<", "GREATER" to ">", "EQUAL" to "==", "AND" to "and", "OR" to "or")
        val methods = mapOf("SQRT" to "math.sqrt", "PRINT" to "print", "WRITE" to "write", "SLEEP" to "sleep",
            "REDSTONE_IN" to "redstone.getInput", "REDSTONE_ANALOG_IN" to "redstone.getAnalogInput",
            "REDSTONE_OUT" to "redstone.setOutput", "REDSTONE_ANALOG_OUT" to "redstone.setAnalogOutput",
            "TERM_CLEAR" to "term.clear", "TERM_CURSOR" to "term.setCursorPos",
            "TURTLE_FORWARD" to "turtle.forward", "TURTLE_BACK" to "turtle.back", "TURTLE_UP" to "turtle.up",
            "TURTLE_DOWN" to "turtle.down", "TURTLE_LEFT" to "turtle.turnLeft", "TURTLE_RIGHT" to "turtle.turnRight",
            "TURTLE_DIG" to "turtle.dig", "TURTLE_PLACE" to "turtle.place", "TURTLE_SELECT" to "turtle.select",
            "TURTLE_DETECT" to "turtle.detect", "OS_ID" to "os.getComputerID", "OS_CLOCK" to "os.clock")
        val sides = mapOf("links" to "left", "rechts" to "right", "vorn" to "front", "vorne" to "front",
            "hinten" to "back", "oben" to "top", "unten" to "bottom")

        fun side(value: String): String {
            val key = value.trim().lowercase(java.util.Locale.ROOT)
            return sides[key] ?: key.takeIf { it in sides.values } ?: error("Unbekannte Redstone-Seite: $value")
        }

        fun literal(value: JsonElement?, type: String): String {
            if ((value == null || value.isJsonNull) && type in setOf("ANY", "NIL")) return "nil"
            if (type == "TABLE" || type == "ANY" && value != null && !value.isJsonPrimitive) return AeroworksCatalog.literal(value, if (type == "TABLE") "table" else "any")
            if ('|' in type) {
                val inferred = when {
                    value == null || value.isJsonNull -> "NIL"
                    value.isJsonArray || value.isJsonObject -> "TABLE"
                    value.asJsonPrimitive.isString -> "STRING"
                    value.asJsonPrimitive.isBoolean -> "BOOLEAN"
                    value.asDouble % 1 == 0.0 -> "INT"
                    else -> "NUMBER"
                }
                require(compatiblePackPorts(inferred, type)) { "Lua-Wert für $type erwartet" }
                return literal(value, inferred)
            }
            if (type == "NIL") return "nil"
            val primitive = value as? JsonPrimitive ?: error("Wert für $type fehlt")
            return when (type) {
                "STRING" -> ProjectBundle.luaString(primitive.takeIf { it.isString }?.asString ?: error("Text erwartet"))
                "BOOLEAN" -> primitive.takeIf { it.isBoolean }?.asString ?: error("Boolean erwartet")
                "INT", "COUNT", "NUMBER" -> {
                    val number = primitive.takeIf { it.isNumber }?.asDouble ?: error("Zahl erwartet")
                    require(number.isFinite()) { "Endliche Zahl erwartet" }
                    if (type == "NUMBER") number.toString()
                    else {
                        require(number >= (if (type == "COUNT") 0 else Int.MIN_VALUE) && number <= Int.MAX_VALUE && number % 1 == 0.0) {
                            "Ganzzahl außerhalb des Wertebereichs"
                        }
                        number.toInt().toString()
                    }
                }
                "VALUE", "ANY" -> literal(primitive, if (primitive.isString) "STRING" else if (primitive.isBoolean) "BOOLEAN" else "NUMBER")
                else -> error("Kein Festwert für $type")
            }
        }
    }
}
