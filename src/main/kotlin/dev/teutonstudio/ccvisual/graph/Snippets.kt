package dev.teutonstudio.ccvisual.graph

import java.util.UUID

data class SnippetSocket(val name: String, val dataType: DataType)

data class SnippetDefinition(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val inputs: List<SnippetSocket> = emptyList(),
    val outputs: List<SnippetSocket> = emptyList(),
    val graph: NodeGraph,
)

class SnippetCatalog(entries: Iterable<SnippetDefinition> = emptyList()) {
    private val byId = linkedMapOf<UUID, SnippetDefinition>()
    init { entries.forEach(::put) }
    fun put(snippet: SnippetDefinition) { byId[snippet.id] = snippet }
    operator fun get(id: UUID): SnippetDefinition? = byId[id]
    fun findByName(name: String): SnippetDefinition? = byId.values.firstOrNull { it.name == name }
    fun all(): List<SnippetDefinition> = byId.values.toList()
}

