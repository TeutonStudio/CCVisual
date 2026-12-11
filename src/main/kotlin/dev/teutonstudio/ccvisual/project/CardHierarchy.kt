package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.Node
import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.graph.NodeTypeId
import dev.teutonstudio.ccvisual.graph.Vec2
import java.util.UUID

/** User organisation is independent from paths, require() and the lexical scope of Lua functions. */
data class CardGroup(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val parentId: UUID? = null,
    val position: Vec2? = null,
)

data class ProjectCardHierarchyRow(
    val id: UUID,
    val parentId: UUID?,
    val depth: Int,
    val label: String,
    val isGroup: Boolean,
)

object ProjectCardHierarchy {
    const val MAX_GROUPS = 256

    fun validate(files: ProjectFiles) {
        require(files.cardGroups.size <= MAX_GROUPS) { "Maximal $MAX_GROUPS Kartengruppen" }
        val groups = files.cardGroups.associateBy { it.id }
        val documents = files.documents.map { it.id }.toSet()
        require(groups.size == files.cardGroups.size && groups.keys.none { it in documents }) { "Karten-IDs müssen eindeutig sein" }
        files.cardGroups.forEach { group ->
            require(group.name.isNotBlank() && group.name.length <= 120) { "Gruppenname benötigt (max. 120 Zeichen)" }
            require(group.parentId == null || group.parentId in groups) { "Übergeordnete Kartengruppe fehlt" }
            require(group.position == null || validPosition(group.position)) { "Ungültige Kartenposition" }
            val visited = mutableSetOf(group.id)
            var parent = group.parentId
            while (parent != null) {
                require(visited.add(parent)) { "Kartengruppen dürfen keinen Hierarchiezyklus bilden" }
                parent = groups[parent]?.parentId
            }
        }
        require(files.documentGroups.all { (document, group) -> document in documents && group in groups }) { "Skript oder Kartengruppe fehlt" }
        require(files.cardPositions.all { (id, position) -> id in documents && validPosition(position) }) { "Ungültige Skriptkartenposition" }
    }

    /** Direct children, with groups before scripts. Root is represented by null. */
    fun children(files: ProjectFiles, parentId: UUID? = null): List<ProjectCardHierarchyRow> {
        require(parentId == null || files.cardGroups.any { it.id == parentId }) { "Kartengruppe fehlt" }
        val groups = files.cardGroups.filter { it.parentId == parentId }.sortedWith(compareBy<CardGroup> { it.name.lowercase() }.thenBy { it.id })
            .map { ProjectCardHierarchyRow(it.id, parentId, 0, it.name, true) }
        val scripts = files.documents.filter { files.documentGroups[it.id] == parentId }.sortedBy { it.path }
            .map { ProjectCardHierarchyRow(it.id, parentId, 0, it.path, false) }
        return groups + scripts
    }

    fun rows(files: ProjectFiles, collapsed: Set<UUID> = emptySet()): List<ProjectCardHierarchyRow> {
        validate(files)
        return buildList {
            fun visit(parentId: UUID?, depth: Int) {
                children(files, parentId).forEach { row ->
                    add(row.copy(depth = depth))
                    if (row.isGroup && row.id !in collapsed) visit(row.id, depth + 1)
                }
            }
            visit(null, 0)
        }
    }

    /** Breadcrumbs from the outermost group to the selected group, inclusive. */
    fun ancestors(files: ProjectFiles, groupId: UUID?): List<CardGroup> {
        validate(files)
        val byId = files.cardGroups.associateBy { it.id }
        val result = mutableListOf<CardGroup>()
        var current = groupId
        while (current != null) {
            val group = requireNotNull(byId[current]) { "Kartengruppe fehlt" }
            result += group
            current = group.parentId
        }
        return result.asReversed()
    }

    /** Containers are navigation cards. Their graph is derived and never changes Lua execution. */
    fun graph(files: ProjectFiles, parentId: UUID? = null): NodeGraph {
        validate(files)
        val groups = files.cardGroups.associateBy { it.id }
        val documents = files.documents.associateBy { it.id }
        return NodeGraph(nodes = children(files, parentId).mapIndexed { index, card ->
            val fallback = Vec2(40.0 + index % 3 * 310.0, 35.0 + index / 3 * 150.0)
            if (card.isGroup) Node(card.id, NodeTypeId("card.group"), groups.getValue(card.id).position ?: fallback,
                mapOf("label" to card.label, "groupId" to card.id))
            else Node(card.id, NodeTypeId("card.script"), files.cardPositions[card.id] ?: fallback,
                mapOf("label" to card.label, "documentId" to card.id, "path" to documents.getValue(card.id).path))
        })
    }

    /**
     * A group is a Lua package of named cards, not an execution sequence. Indexed children allow
     * repeated user labels. Script factories retain their own locals, returns and vararg scope.
     */
    fun lua(files: ProjectFiles, parentId: UUID? = null): String {
        validate(files)
        val groups = files.cardGroups.associateBy { it.id }
        val documents = files.documents.associateBy { it.id }
        return buildString {
            fun container(id: UUID?, indent: String) {
                val group = id?.let(groups::getValue)
                append("{ kind = \"group\", id = ").append(quote(id?.toString() ?: "root"))
                append(", name = ").append(quote(group?.name ?: "Projekt"))
                append(", cards = {\n")
                children(files, id).forEach { card ->
                    append(indent).append("  ")
                    if (card.isGroup) container(card.id, "$indent  ") else {
                        val document = documents.getValue(card.id)
                        append("{ kind = \"script\", id = ").append(quote(card.id.toString()))
                        append(", path = ").append(quote(document.path)).append(", run = function(...)\n")
                        append(document.source)
                        if (!document.source.endsWith('\n')) append('\n')
                        append(indent).append("    end }")
                    }
                    append(",\n")
                }
                append(indent).append("} }")
            }
            append("-- Kartengruppen enthalten Skriptfabriken; run(...) startet ein Skript.\nreturn ")
            container(parentId, "")
            append('\n')
        }
    }

    private fun quote(value: String): String = buildString {
        append('"')
        value.forEach { character -> when {
            character == '"' -> append("\\\"")
            character == '\\' -> append("\\\\")
            character.code < 32 || character.code == 127 -> append('\\').append(character.code.toString().padStart(3, '0'))
            else -> append(character)
        } }
        append('"')
    }

    internal fun validPosition(position: Vec2): Boolean = position.x.isFinite() && position.y.isFinite()
}
