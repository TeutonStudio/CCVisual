package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.FunctionCardProject
import dev.teutonstudio.ccvisual.graph.NodeGraph
import java.util.UUID

object ProjectOperations {
    fun addFile(project: LuaProject, path: String, groupId: UUID? = null): LuaProject {
        require(ProjectLimits.validPath(path)) { "Lua-Pfad erwartet, z. B. lib/start.lua" }
        require(project.files.documents.none { it.path == path || it.path.startsWith("$path/") || path.startsWith("${it.path}/") }) { "Dateipfad existiert bereits oder überschneidet sich mit einer Datei" }
        require(project.files.documents.size < ProjectLimits.MAX_FILES) { "Maximal 32 Dateien" }
        require(groupId == null || project.files.cardGroups.any { it.id == groupId }) { "Kartengruppe fehlt" }
        val document = ProjectDocument(path = path)
        return FunctionCardProject.relink(project.copy(files = project.files.copy(
            documents = project.files.documents + document,
            documentGroups = if (groupId == null) project.files.documentGroups else project.files.documentGroups + (document.id to groupId),
        )))
    }
    fun rename(project: LuaProject, id: UUID, path: String): LuaProject {
        require(ProjectLimits.validPath(path)) { "Ungültiger Lua-Pfad" }
        require(project.files.documents.none { it.id != id && (it.path == path || it.path.startsWith("$path/") || path.startsWith("${it.path}/")) }) { "Dateipfad existiert bereits oder überschneidet sich mit einer Datei" }
        val document = project.files.documents.single { it.id == id }
        val renamed = document.copy(path = path, functionCards = document.functionCards.map { card -> card.copy(path = path) })
        return update(project, renamed)
    }
    fun delete(project: LuaProject, id: UUID): LuaProject {
        require(project.files.documents.size > 1) { "Letzte Datei kann nicht gelöscht werden" }
        require(id != project.files.entrypoint) { "Zuerst ein anderes Einstiegsskript auswählen" }
        require(project.files.documents.any { it.id == id }) { "Skript fehlt" }
        return FunctionCardProject.relink(project.copy(files = project.files.copy(
            documents = project.files.documents.filterNot { it.id == id },
            documentGroups = project.files.documentGroups - id,
            cardPositions = project.files.cardPositions - id,
        )))
    }
    fun update(project: LuaProject, document: ProjectDocument): LuaProject {
        require(project.files.documents.any { it.id == document.id })
        return FunctionCardProject.relink(project.copy(files = project.files.copy(documents = project.files.documents.map { if (it.id == document.id) document else it })))
    }
    fun version(project: LuaProject, name: String, now: Long): LuaProject {
        require(name.isNotBlank() && name.length <= 120) { "Versionsname benötigt (max. 120 Zeichen)" }
        require(project.versions.size < ProjectLimits.MAX_VERSIONS) { "Maximal 64 Versionen; neues Projekt anlegen" }
        val frozen = ProjectCodec.copy(project).files
        return project.copy(versions = project.versions + ProjectVersion(UUID.randomUUID(), name, now, frozen)).also(ProjectCodec::validate)
    }
    fun restore(project: LuaProject, id: UUID): LuaProject = project.copy(files = ProjectCodec.copy(project).versions.single { it.id == id }.files)

    fun addGroup(project: LuaProject, name: String, parentId: UUID? = null, id: UUID = UUID.randomUUID()): LuaProject =
        withHierarchy(project, project.files.copy(cardGroups = project.files.cardGroups + CardGroup(id, name.trim(), parentId)))

    fun renameGroup(project: LuaProject, id: UUID, name: String): LuaProject {
        require(project.files.cardGroups.any { it.id == id }) { "Kartengruppe fehlt" }
        return withHierarchy(project, project.files.copy(cardGroups = project.files.cardGroups.map {
            if (it.id == id) it.copy(name = name.trim()) else it
        }))
    }

    fun moveGroup(project: LuaProject, id: UUID, parentId: UUID?): LuaProject {
        require(project.files.cardGroups.any { it.id == id }) { "Kartengruppe fehlt" }
        if (project.files.cardGroups.single { it.id == id }.parentId == parentId) return project
        return withHierarchy(project, project.files.copy(cardGroups = project.files.cardGroups.map {
            if (it.id == id) it.copy(parentId = parentId, position = null) else it
        }))
    }

    fun moveDocument(project: LuaProject, id: UUID, parentId: UUID?): LuaProject {
        require(project.files.documents.any { it.id == id }) { "Skript fehlt" }
        require(parentId == null || project.files.cardGroups.any { it.id == parentId }) { "Kartengruppe fehlt" }
        if (project.files.documentGroups[id] == parentId) return project
        val parents = if (parentId == null) project.files.documentGroups - id else project.files.documentGroups + (id to parentId)
        return withHierarchy(project, project.files.copy(documentGroups = parents, cardPositions = project.files.cardPositions - id))
    }

    fun moveCard(project: LuaProject, id: UUID, parentId: UUID?): LuaProject =
        if (project.files.cardGroups.any { it.id == id }) moveGroup(project, id, parentId) else moveDocument(project, id, parentId)

    /** Removing a container lifts its children one level; no script or Lua definition is deleted. */
    fun deleteGroup(project: LuaProject, id: UUID): LuaProject {
        val removed = project.files.cardGroups.single { it.id == id }
        val groups = project.files.cardGroups.filterNot { it.id == id }.map {
            if (it.parentId == id) it.copy(parentId = removed.parentId, position = null) else it
        }
        val moved = project.files.documentGroups.filterValues { it == id }.keys
        val parents = project.files.documentGroups.toMutableMap()
        moved.forEach { document -> if (removed.parentId == null) parents.remove(document) else parents[document] = removed.parentId }
        return withHierarchy(project, project.files.copy(cardGroups = groups, documentGroups = parents,
            cardPositions = project.files.cardPositions - moved))
    }

    fun layoutCards(project: LuaProject, parentId: UUID?, graph: NodeGraph): LuaProject {
        val expected = ProjectCardHierarchy.graph(project.files, parentId)
        val byId = graph.nodes.associateBy { it.id }
        require(expected.nodes.size == graph.nodes.size && expected.nodes.all { node ->
            val changed = byId[node.id]
            changed != null && changed.type == node.type && changed.params == node.params && ProjectCardHierarchy.validPosition(changed.position)
        } && graph.execConnections.isEmpty() && graph.dataConnections.isEmpty()) { "Gruppenübersicht enthält nur verschiebbare Karten" }
        return withHierarchy(project, project.files.copy(
            cardGroups = project.files.cardGroups.map { group -> byId[group.id]?.let { group.copy(position = it.position) } ?: group },
            cardPositions = project.files.cardPositions + graph.nodes.filter { it.type.value == "card.script" }.associate { it.id to it.position },
        ))
    }

    private fun withHierarchy(project: LuaProject, files: ProjectFiles): LuaProject {
        ProjectCardHierarchy.validate(files)
        return project.copy(files = files)
    }

    /** Text and metadata are separate so layout/recording-only changes are visible too. */
    fun compare(current: ProjectFiles, previous: ProjectFiles): String = buildString {
        val old = previous.documents.associateBy { it.id }
        val new = current.documents.associateBy { it.id }
        if (current.entrypoint != previous.entrypoint) appendLine("Einstiegsskript geändert")
        if (current.cardGroups != previous.cardGroups || current.documentGroups != previous.documentGroups || current.cardPositions != previous.cardPositions) {
            appendLine("Kartenhierarchie geändert")
            val oldGroups = previous.cardGroups.associateBy { it.id }
            val newGroups = current.cardGroups.associateBy { it.id }
            (oldGroups.keys + newGroups.keys).forEach { id ->
                val before = oldGroups[id]; val after = newGroups[id]
                when {
                    before == null -> appendLine("  Gruppe hinzugefügt: ${after!!.name}")
                    after == null -> appendLine("  Gruppe entfernt: ${before.name}")
                    before != after -> appendLine("  Gruppe geändert: ${before.name} -> ${after.name}")
                }
            }
            (previous.documentGroups.keys + current.documentGroups.keys).forEach { id ->
                if (previous.documentGroups[id] != current.documentGroups[id]) appendLine("  Skript verschoben: ${new[id]?.path ?: old[id]?.path}")
            }
            if (current.cardPositions != previous.cardPositions) appendLine("  Kartenpositionen geändert")
        }
        (old.keys + new.keys).distinct().forEach { id ->
            val a = old[id]; val b = new[id]
            when {
                a == null -> appendLine("+ ${b!!.path}")
                b == null -> appendLine("- ${a.path}")
                else -> {
                    if (a.path != b.path) appendLine("${a.path} -> ${b.path}")
                    if (a.source != b.source) {
                        appendLine("Lua: ${b.path}")
                        val before = a.source.lines(); val after = b.source.lines()
                        var prefix = 0
                        while (prefix < minOf(before.size, after.size) && before[prefix] == after[prefix]) prefix++
                        var suffix = 0
                        while (suffix < minOf(before.size, after.size) - prefix && before[before.lastIndex - suffix] == after[after.lastIndex - suffix]) suffix++
                        before.subList(prefix, before.size - suffix).forEach { appendLine("- $it") }
                        after.subList(prefix, after.size - suffix).forEach { appendLine("+ $it") }
                    }
                    if (a.graph != b.graph || a.recordings != b.recordings || a.detached != b.detached || a.functionCards != b.functionCards) {
                        appendLine("IDE-Metadaten: ${b.path}")
                        val oldNodes = a.graph.nodes.associateBy { it.id }
                        val newNodes = b.graph.nodes.associateBy { it.id }
                        (oldNodes.keys + newNodes.keys).distinct().forEach { nodeId ->
                            val beforeNode = oldNodes[nodeId]; val afterNode = newNodes[nodeId]
                            when {
                                beforeNode == null -> appendLine("  Knoten hinzugefügt: $nodeId (${afterNode!!.type})")
                                afterNode == null -> appendLine("  Knoten entfernt: $nodeId (${beforeNode.type})")
                                else -> {
                                    if (beforeNode.position != afterNode.position) appendLine("  Layout $nodeId: ${beforeNode.position} -> ${afterNode.position}")
                                    if (beforeNode.params != afterNode.params || beforeNode.type != afterNode.type) appendLine("  Eigenschaften geändert: $nodeId")
                                }
                            }
                        }
                        if (a.graph.execConnections != b.graph.execConnections || a.graph.dataConnections != b.graph.dataConnections) appendLine("  Verbindungen geändert")
                        (a.recordings.keys + b.recordings.keys).distinct().forEach { nodeId ->
                            val beforeSettings = a.recordings[nodeId].orEmpty(); val afterSettings = b.recordings[nodeId].orEmpty()
                            (beforeSettings.keys + afterSettings.keys).distinct().forEach { point ->
                                val before = beforeSettings[point]; val after = afterSettings[point]
                                if (before != after) appendLine("  Aufzeichnung $nodeId/$point: $before -> $after")
                            }
                        }
                        if (a.detached != b.detached) appendLine("  Offene Zuordnungen: ${a.detached.size} -> ${b.detached.size}")
                        if (a.functionCards != b.functionCards) appendLine("  Funktionskarten: ${a.functionCards.size} -> ${b.functionCards.size}")
                    }
                }
            }
        }
        if (isEmpty()) append("Keine Änderungen")
    }
}
