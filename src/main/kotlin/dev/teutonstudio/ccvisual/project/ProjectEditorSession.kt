package dev.teutonstudio.ccvisual.project

import java.util.UUID

/** Pure editor state: late acknowledgements and remote edits must never discard a local draft. */
class ProjectEditorSession {
    var draft: LuaProject? = null
        private set
    var remote: LuaProject? = null
        private set
    var conflict = false
        private set
    var pending: Pair<UUID, LuaProject>? = null
        private set
    var selectedDocument: UUID? = null
    var selectedFunction: UUID? = null
    var selectedNode: UUID? = null
    var graphMode = true
    var definitionOverview = false
    var hierarchyOverview = false
    var selectedGroup: UUID? = null
    var message = "Projekt wird geladen …"
    private data class Content(val name: String, val files: ProjectFiles)
    private val undo = ArrayDeque<Content>()
    private val redo = ArrayDeque<Content>()
    val dirty: Boolean get() = draft?.let { it.files != remote?.files || it.name != remote?.name } ?: false
    val canUndo get() = !conflict && pending == null && undo.isNotEmpty()
    val canRedo get() = !conflict && pending == null && redo.isNotEmpty()
    fun edit(project: LuaProject) {
        val previous = draft
        if (previous != null && (previous.files != project.files || previous.name != project.name)) {
            remember(undo, Content(previous.name, previous.files))
            redo.clear()
        }
        draft = project
    }
    fun undo(): Boolean = restore(undo, redo, "Änderung rückgängig gemacht")
    fun redo(): Boolean = restore(redo, undo, "Änderung wiederhergestellt")
    private fun restore(from: ArrayDeque<Content>, to: ArrayDeque<Content>, notice: String): Boolean {
        if (conflict || pending != null || from.isEmpty()) return false
        val current = draft ?: return false
        remember(to, Content(current.name, current.files))
        val content = from.removeLast()
        // History is local content. Never restore a stale server revision or version list.
        draft = current.copy(name = content.name, files = content.files)
        repairSelection()
        message = notice
        return true
    }
    private fun remember(history: ArrayDeque<Content>, content: Content) {
        history.addLast(content)
        if (history.size > 100) history.removeFirst()
    }
    private fun clearHistory() { undo.clear(); redo.clear() }
    private fun repairSelection() {
        val files = draft?.files ?: return
        if (selectedDocument !in files.documents.map { it.id }) selectedDocument = files.entrypoint
        val document = files.documents.find { it.id == selectedDocument }
        if (selectedFunction !in document?.functionCards.orEmpty().map { it.id }) selectedFunction = null
        if (selectedGroup !in files.cardGroups.map { it.id }) selectedGroup = null
        val selectable = when {
            hierarchyOverview -> files.documents.map { it.id } + files.cardGroups.map { it.id }
            definitionOverview -> document?.functionCards.orEmpty().map { it.id }
            else -> document?.let { selectedFunction?.let { id -> it.functionCards.find { card -> card.id == id }?.graph } ?: it.graph }
                ?.nodes.orEmpty().map { it.id }
        }
        if (selectedNode !in selectable) selectedNode = null
    }
    fun beginSave(id: UUID): LuaProject {
        require(!conflict) { "Zuerst Konflikt auflösen" }
        require(pending == null) { "Speichern läuft bereits" }
        val snapshot = ProjectCodec.copy(requireNotNull(draft))
        pending = id to snapshot
        return snapshot
    }
    fun failSave(message: String) { pending = null; this.message = message }
    fun receive(request: UUID, accepted: Boolean, canonical: LuaProject?, message: String) {
        val own = pending?.takeIf { it.first == request }
        if (own != null) pending = null
        if (canonical != null && (remote == null || canonical.revision >= remote!!.revision)) {
            val previousRemote = remote
            val local = draft
            val clean = !dirty
            remote = canonical
            when {
                local == null || clean -> {
                    if (own == null && (local == null || local.files != canonical.files || local.name != canonical.name)) clearHistory()
                    draft = canonical; conflict = false
                }
                own != null && accepted -> {
                    draft = if (local.files == own.second.files && local.name == own.second.name) canonical
                    else local.copy(revision = canonical.revision, versions = canonical.versions)
                    conflict = false
                }
                canonical.revision > (previousRemote?.revision ?: -1) -> conflict = true
            }
            repairSelection()
        }
        if (request != UUID(0, 0) || conflict) this.message = if (conflict) "Konflikt: lokaler Entwurf erhalten. Serverstand vergleichen." else message
    }
    fun rebaseExplicitly() {
        val server = requireNotNull(remote)
        draft = requireNotNull(draft).copy(revision = server.revision, versions = server.versions)
        clearHistory()
        conflict = false
        message = "Lokaler Entwurf auf aktuelle Revision gesetzt; noch nicht gespeichert."
    }
    fun useServerExplicitly() {
        draft = requireNotNull(remote)
        clearHistory()
        conflict = false
        selectedDocument = draft!!.files.entrypoint
        selectedFunction = null
        selectedNode = null
        definitionOverview = false
        hierarchyOverview = false
        selectedGroup = null
        message = "Serverstand übernommen"
    }
}
