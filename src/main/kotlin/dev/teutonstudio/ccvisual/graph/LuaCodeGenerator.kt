package dev.teutonstudio.ccvisual.graph

import java.util.UUID

class LuaCodeGenerator(
    private val registry: NodeTypeRegistry,
    private val snippets: SnippetCatalog = SnippetCatalog(),
) {
    fun generate(graph: NodeGraph): String {
        val usedSnippets = graph.nodes.mapNotNull(::snippetId).distinct().mapNotNull(snippets::get)
        val prefix = usedSnippets.joinToString("\n\n") { snippet ->
            val args = snippet.inputs.joinToString(", ") { safeName(it.name) }
            "local function ${safeName(snippet.name)}($args)\n${indent(generateBody(snippet.graph))}\nend"
        }
        return listOf(prefix, generateBody(graph)).filter(String::isNotBlank).joinToString("\n\n").trimEnd() + "\n"
    }

    private fun generateBody(graph: NodeGraph): String {
        val nodes = graph.nodes.associateBy(Node::id)
        val incoming = graph.execConnections.map { it.to.nodeId }.toSet()
        val roots = graph.nodes.filter { it.id !in incoming }.sortedWith(compareBy<Node> { it.position.y }.thenBy { it.position.x })
        val visited = mutableSetOf<UUID>()
        return roots.joinToString("\n") { statement(it, graph, nodes, visited) }.trim()
    }

    private fun statement(node: Node, graph: NodeGraph, nodes: Map<UUID, Node>, visited: MutableSet<UUID>): String {
        if (!visited.add(node.id)) return "-- cycle omitted"
        fun next(pin: String): String = graph.execConnections.firstOrNull { it.from == PinRef(node.id, pin) }
            ?.to?.nodeId?.let(nodes::get)?.let { statement(it, graph, nodes, visited) }.orEmpty()
        fun expr(pin: String): String {
            val source = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, pin) }?.from ?: return literal(node.params[pin])
            return nodes[source.nodeId]?.let { expression(it, source.pinId, graph, nodes, mutableSetOf()) } ?: "nil"
        }
        return when (node.type.value) {
            "control.start" -> next("next")
            "control.if" -> buildString {
                append("if ${expr("condition")} then")
                next("then").takeIf(String::isNotBlank)?.let { append("\n${indent(it)}") }
                val otherwise = next("else")
                if (otherwise.isNotBlank()) append("\nelse\n${indent(otherwise)}")
                append("\nend")
            }
            "control.while" -> "while ${expr("condition")} do\n${indent(next("body"))}\nend" + next("next").prependIfNotBlank()
            "variable.set" -> "${safeName(node.params["name"]?.toString() ?: "value")} = ${node.params["rawValue"] ?: expr("value")}" + next("next").prependIfNotBlank()
            "function.call" -> "${safePath(node.params["function"]?.toString() ?: "unknown")}(${node.params["rawArguments"] ?: arguments(node, graph, nodes)})" + next("next").prependIfNotBlank()
            "snippet.call" -> "${safeName(snippet(node)?.name ?: node.params["name"]?.toString() ?: "snippet")}(${arguments(node, graph, nodes)})" + next("next").prependIfNotBlank()
            "raw.lua" -> node.params["code"]?.toString().orEmpty() + next("next").prependIfNotBlank()
            else -> if (node.type.value.startsWith("peripheral.")) {
                "${expr("handle")}.${node.type.value.substringAfterLast('.')}(${arguments(node, graph, nodes, setOf("handle"))})" + next("next").prependIfNotBlank()
            } else expression(node, "result", graph, nodes, mutableSetOf()) + next("next").prependIfNotBlank()
        }
    }

    private fun expression(node: Node, outputPin: String, graph: NodeGraph, nodes: Map<UUID, Node>, visiting: MutableSet<UUID>): String {
        if (!visiting.add(node.id)) return "nil"
        fun input(pin: String): String {
            val source = graph.dataConnections.firstOrNull { it.to == PinRef(node.id, pin) }?.from
            return source?.let { nodes[it.nodeId]?.let { n -> expression(n, it.pinId, graph, nodes, visiting) } } ?: literal(node.params[pin])
        }
        return when (node.type.value) {
            "literal.number" -> (node.params["value"] as? Number)?.toString() ?: "0"
            "literal.string" -> quote(node.params["value"]?.toString().orEmpty())
            "literal.boolean" -> ((node.params["value"] as? Boolean) ?: false).toString()
            "variable.get" -> safeName(node.params["name"]?.toString() ?: "value")
            "operator.binary" -> "(${input("left")} ${node.params["operator"] ?: "+"} ${input("right")})"
            "peripheral.wrap" -> "peripheral.wrap(${quote(node.params["side"]?.toString() ?: "back")})"
            "function.call" -> "${safePath(node.params["function"]?.toString() ?: "unknown")}(${arguments(node, graph, nodes)})"
            else -> if (node.type.value.startsWith("peripheral.")) "${input("handle")}.${node.type.value.substringAfterLast('.')}(${arguments(node, graph, nodes, setOf("handle"))})" else literal(node.params[outputPin])
        }
    }

    private fun arguments(node: Node, graph: NodeGraph, nodes: Map<UUID, Node>, excluded: Set<String> = emptySet()): String {
        val definition = registry[node.type]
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
    private fun quote(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    private fun safeName(value: String) = value.replace(Regex("[^A-Za-z0-9_]"), "_").let { if (it.firstOrNull()?.isDigit() == true) "_$it" else it }.ifBlank { "value" }
    private fun safePath(value: String) = value.split('.').joinToString(".", transform = ::safeName)
    private fun indent(value: String) = value.lineSequence().joinToString("\n") { "    $it" }
    private fun String.prependIfNotBlank() = if (isBlank()) "" else "\n$this"
}
