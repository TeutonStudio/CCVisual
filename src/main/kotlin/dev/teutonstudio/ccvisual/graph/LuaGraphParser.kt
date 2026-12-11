package dev.teutonstudio.ccvisual.graph

import dev.teutonstudio.ccvisual.project.LuaSource

/** Complete Lua coverage: recognized statements are editable nodes; other syntax stays verbatim. */
class LuaGraphParser {
    fun parse(source: String): NodeGraph {
        val nodes = mutableListOf<Node>()
        val edges = mutableListOf<ExecEdge>()
        fun sequence(text: String, offset: Int = 0): List<Node> {
            val roots = mutableListOf<Node>()
            LuaSource.chunks(text).forEach { chunk ->
                val block = block(chunk.text)
                val node = if (block == null) parseStatement(chunk.text, nodes.size) else {
                    val parameters = linkedMapOf<String, Any>("blockKind" to block.kind, "branchCount" to block.headers.size, "footer" to block.footer)
                    block.headers.forEachIndexed { index, header -> parameters["header.$index"] = header }
                    Node(type = NodeTypeId(if (block.kind == "if") "flow.condition" else "flow.loop"),
                        position = Vec2(40.0, 30.0 + nodes.size * 100.0), params = parameters)
                }
                val positioned = node.copy(params = node.params + ("sourceOffset" to offset + chunk.start))
                nodes += positioned
                roots += positioned
                var bodyOffset = offset + chunk.start
                block?.bodies?.forEachIndexed { index, body ->
                    bodyOffset += block.headers[index].length
                    val children = sequence(body, bodyOffset)
                    children.firstOrNull()?.let { edges += ExecEdge(PinRef(node.id, "body.$index"), PinRef(it.id, "in")) }
                    bodyOffset += body.length
                }
            }
            roots.zipWithNext { from, to -> edges += ExecEdge(PinRef(from.id, "next"), PinRef(to.id, "in")) }
            return roots
        }
        sequence(source)
        return NodeGraph(nodes, edges)
    }

    fun parseStatement(source: String, index: Int): Node {
        val position = Vec2(40.0, 30.0 + index * 100.0)
        val tokens = LuaSource.tokens(source).filterNot { it.trivia }
        val code = if (tokens.isEmpty()) "" else source.substring(tokens.first().start, tokens.last().end)
        fun node(type: String, params: Map<String, Any>) = LuaNodeSource.capture(Node(type = NodeTypeId(type), position = position, params = params), source)
        if (tokens.none { it.text == ";" }) {
            val assignedCall = Regex("^(local\\s+)?([A-Za-z_][A-Za-z0-9_]*(?:\\s*,\\s*[A-Za-z_][A-Za-z0-9_]*)*)\\s*=\\s*([A-Za-z_][A-Za-z0-9_.:]*)\\s*\\((.*)\\)$", RegexOption.DOT_MATCHES_ALL).matchEntire(code)
            if (assignedCall != null && assignedCall.groupValues[3] != "require" && LuaSource.syntaxError(source) == null) {
                val params = callParams(assignedCall.groupValues[3], assignedCall.groupValues[4]).toMutableMap()
                params["local"] = assignedCall.groupValues[1].isNotEmpty()
                assignedCall.groupValues[2].split(',').map(String::trim).forEachIndexed { result, name -> params["result.$result"] = name }
                return node("function.external", params)
            }
            val assignment = Regex("^(local\\s+)?([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(.+)$", RegexOption.DOT_MATCHES_ALL).matchEntire(code)
            if (assignment != null && !assignment.groupValues[3].startsWith("=") && LuaSource.syntaxError("return ${assignment.groupValues[3]}") == null) {
                return node("variable.set", mapOf("name" to assignment.groupValues[2], "rawValue" to assignment.groupValues[3], "local" to assignment.groupValues[1].isNotEmpty()))
            }
            val call = Regex("^([A-Za-z_][A-Za-z0-9_.:]*)\\s*\\((.*)\\)$", RegexOption.DOT_MATCHES_ALL).matchEntire(code)
            if (call != null && LuaSource.syntaxError("return $code") == null) return node("function.external", callParams(call.groupValues[1], call.groupValues[2]))
            if (tokens.firstOrNull()?.text == "return") return node("function.return", mapOf("rawValues" to code.removePrefix("return").trim()))
        }
        return node("raw.lua", mapOf("code" to source))
    }

    private fun callParams(symbol: String, arguments: String): Map<String, Any> = linkedMapOf<String, Any>(
        "callSymbol" to symbol, "rawArguments" to arguments,
    ).also { params -> splitArguments(arguments).forEachIndexed { index, argument -> params["arg.$index"] = argument } }

    companion object {
        fun splitArguments(arguments: String): List<String> {
            val tokens = LuaSource.tokens(arguments).filterNot { it.trivia }
            val result = mutableListOf<String>()
            var depth = 0; var start = 0
            val blocks = mutableListOf<String>(); var pendingDo = 0
            (tokens + LuaSource.Token(",", arguments.length, arguments.length)).forEach { token ->
                when (token.text) {
                    "(", "[", "{" -> depth++
                    ")", "]", "}" -> depth--
                    "function", "if", "repeat" -> blocks += token.text
                    "for", "while" -> { blocks += token.text; pendingDo++ }
                    "do" -> if (pendingDo > 0) pendingDo-- else blocks += "do"
                    "end", "until" -> if (blocks.isNotEmpty()) blocks.removeAt(blocks.lastIndex)
                }
                if (token.text == "," && depth == 0 && blocks.isEmpty()) {
                    val value = arguments.substring(start, token.start).trim()
                    if (value.isNotEmpty()) result += value
                    start = token.end
                }
            }
            return result
        }
    }

    private data class Block(val kind: String, val headers: List<String>, val bodies: List<String>, val footer: String)

    /** Preserve every byte of headers, branch separators and loop terminators. */
    private fun block(source: String): Block? {
        val tokens = LuaSource.tokens(source).filterNot { it.trivia }
        val kind = tokens.firstOrNull()?.text?.takeIf { it in setOf("if", "while", "for", "do", "repeat") } ?: return null
        val stack = mutableListOf<String>()
        var pendingDo = 0
        var headerEnd: Int? = if (kind in setOf("do", "repeat")) tokens.first().end else null
        var branchStart = 0
        val headers = mutableListOf<String>()
        val bodies = mutableListOf<String>()
        var bodyStart: Int? = null
        var endStart: Int? = null
        for ((index, token) in tokens.withIndex()) {
            if (stack.size == 1 && kind == "if" && token.text in setOf("else", "elseif")) {
                val start = bodyStart ?: return null
                bodies += source.substring(start, token.start)
                branchStart = token.start
                bodyStart = if (token.text == "else") token.end else null
                if (token.text == "else") headers += source.substring(branchStart, token.end)
            }
            if (stack.size == 1 && bodyStart == null && token.text == "then" && kind == "if") {
                headers += source.substring(branchStart, token.end); bodyStart = token.end
            }
            if (headerEnd == null && stack.size == 1 && token.text == "do" && kind in setOf("while", "for")) headerEnd = token.end
            when (token.text) {
                "function", "if", "repeat" -> stack += token.text
                "while", "for" -> { stack += token.text; pendingDo++ }
                "do" -> if (pendingDo > 0) pendingDo-- else stack += "do"
                "end", "until" -> if (stack.isNotEmpty()) {
                    stack.removeAt(stack.lastIndex)
                    if (stack.isEmpty()) { endStart = token.start; break }
                }
            }
            if (index == 0 && headerEnd != null) { headers += source.substring(0, headerEnd); bodyStart = headerEnd }
            else if (headers.isEmpty() && headerEnd != null) { headers += source.substring(0, headerEnd); bodyStart = headerEnd }
        }
        val end = endStart ?: return null
        val start = bodyStart ?: return null
        bodies += source.substring(start, end)
        if (headers.size != bodies.size) return null
        // A chunk containing additional statements after end cannot be represented by this block.
        if (kind != "repeat") {
            val closing = tokens.firstOrNull { it.start == end } ?: return null
            if (tokens.any { it.start >= closing.end && it.text != ";" }) return null
        }
        return Block(kind, headers, bodies, source.substring(end))
    }
}
