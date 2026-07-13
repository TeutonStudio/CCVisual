package dev.teutonstudio.ccvisual.graph

/** A deliberately conservative parser: supported simple statements become nodes; all other Lua remains lossless raw Lua. */
class LuaGraphParser {
    fun parse(source: String): NodeGraph {
        val chunks = splitTopLevel(source)
        val nodes = chunks.mapIndexed { index, code -> parseChunk(code, index) }
        val exec = nodes.zipWithNext { from, to -> ExecEdge(PinRef(from.id, "next"), PinRef(to.id, "in")) }
        return NodeGraph(nodes, exec, emptyList())
    }

    private fun parseChunk(code: String, index: Int): Node {
        val position = Vec2(40.0, 30.0 + index * 90.0)
        val assignment = Regex("^([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(.+)$", RegexOption.DOT_MATCHES_ALL).matchEntire(code.trim())
        if (assignment != null) return Node(type = NodeTypeId("variable.set"), position = position, params = mapOf("name" to assignment.groupValues[1], "rawValue" to assignment.groupValues[2]))
        val call = Regex("^([A-Za-z_][A-Za-z0-9_.]*)\\((.*)\\)$", RegexOption.DOT_MATCHES_ALL).matchEntire(code.trim())
        if (call != null) return Node(type = NodeTypeId("function.call"), position = position, params = mapOf("function" to call.groupValues[1], "rawArguments" to call.groupValues[2]))
        return Node(type = NodeTypeId("raw.lua"), position = position, params = mapOf("code" to code.trimEnd()))
    }

    private fun splitTopLevel(source: String): List<String> {
        val result = mutableListOf<String>()
        val current = mutableListOf<String>()
        var depth = 0
        source.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (current.isEmpty() && trimmed.isEmpty()) return@forEach
            current += line
            if (Regex("^(if|while|for|function|local function)\\b").containsMatchIn(trimmed)) depth++
            if (trimmed == "end" || trimmed.startsWith("until ")) depth--
            if (depth <= 0 && trimmed.isNotEmpty()) { result += current.joinToString("\n"); current.clear(); depth = 0 }
        }
        if (current.isNotEmpty()) result += current.joinToString("\n")
        return result
    }
}
