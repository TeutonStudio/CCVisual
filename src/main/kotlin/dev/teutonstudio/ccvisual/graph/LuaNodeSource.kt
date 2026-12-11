package dev.teutonstudio.ccvisual.graph

import dev.teutonstudio.ccvisual.project.LuaSource
import java.util.UUID

/** Source envelopes live in the graph, so a graph saved without its document is still lossless. */
object LuaNodeSource {
    const val SOURCE = "lua.source"
    private const val BASELINE = "lua.baseline"

    fun capture(node: Node, source: String): Node = node.copy(params = node.params + mapOf(
        SOURCE to source,
        BASELINE to fingerprint(node),
    ))

    fun unchanged(node: Node): String? = node.params[SOURCE]?.toString()?.takeIf {
        node.params[BASELINE] == fingerprint(node)
    }

    fun envelope(node: Node, replacement: String): String {
        val source = node.params[SOURCE]?.toString() ?: return replacement
        if (unchanged(node) != null && LuaSource.key(source) == LuaSource.key(replacement)) return source
        val tokens = LuaSource.tokens(source).filterNot { it.trivia }
        if (tokens.isEmpty()) return replacement + source
        return source.substring(0, tokens.first().start) + replacement + source.substring(tokens.last().end)
    }

    fun fingerprint(node: Node): String {
        val type = if (node.type.value == "function.external" || node.type.value.startsWith("function.card.")) "call" else node.type.value
        val ignored = setOf("sourceKey", "sourceOffset", "label", "functionId", "unresolvedFunctionId")
        val values = node.params.filterKeys { !it.startsWith("lua.") && it !in ignored }
            .toSortedMap().entries.joinToString("\u0000") { "${it.key}:${it.value.javaClass.name}:${it.value}" }
        return UUID.nameUUIDFromBytes("$type\u0000$values".toByteArray(Charsets.UTF_8)).toString()
    }
}
