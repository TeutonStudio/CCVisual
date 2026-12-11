package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.*
import dev.teutonstudio.ccvisual.network.GraphNetwork
import dev.teutonstudio.ccvisual.network.ProjectSnapshotPayload
import dev.teutonstudio.ccvisual.project.*
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import java.nio.file.Path
import java.util.UUID
import java.util.WeakHashMap

class EditorScreen(internal val blockEntity: ScriptComputerBlockEntity) : Screen(Component.literal("Skriptcomputer")) {
    companion object {
        // Reopening the same loaded computer keeps an unsaved/conflicted draft.
        private val sessions = WeakHashMap<ScriptComputerBlockEntity, ProjectEditorSession>()
    }
    internal val session = sessions.getOrPut(blockEntity) { ProjectEditorSession() }
    private var lua: LuaEditorWidget? = null
    private var canvas: NodeGraphCanvas? = null
    private var luaDocument: UUID? = null
    private var rebuild = false
    private var luaChangedAt: Long? = null
    private var initializedRequest = false
    private val snapshots = ArrayDeque<ProjectSnapshotPayload>()
    private val menu = EditorMenu()
    private data class SavedViewport(val transform: GraphViewportTransform, val width: Int, val height: Int, val selectedNode: UUID?, val selectedNodes: Set<UUID>)
    private val viewports = mutableMapOf<String, SavedViewport>()
    private var canvasLocation: String? = null
    private var workspace = Workspace.GRAPH
    private var workspaceInitialized = false
    private var layout = EditorWorkspaceLayout(427, 240)
    private var inspectorVisible = false
    private val pages = mutableMapOf<Workspace, WorkspacePage>()
    private val dialogs = ArrayDeque<WorkspacePage>()
    internal var activePage: WorkspacePage? = null
        private set
    private val transfer by lazy { MediaTransferScreen(this) }
    private val inspector = NodeInspectorPanel(this)
    private var focusInspectorPending = false
    private var saveButton: Button? = null
    private var undoButton: Button? = null
    private var redoButton: Button? = null
    internal fun doc(): ProjectDocument? = session.draft?.files?.documents?.find { it.id == session.selectedDocument }
    internal fun card(): FunctionCardDefinition? = session.selectedFunction?.let { id -> doc()?.functionCards?.find { it.id == id } }
    internal fun registry(): NodeTypeRegistry = NodeTypeRegistry(functionCards = session.draft?.files?.documents.orEmpty().flatMap { it.functionCards })
    internal fun currentGraph(): NodeGraph? = when {
        session.hierarchyOverview -> session.draft?.files?.let { ProjectCardHierarchy.graph(it, session.selectedGroup) }
        session.definitionOverview -> doc()?.let(FunctionCardProject::definitionGraph)
        else -> card()?.graph ?: doc()?.graph
    }
    internal fun attempt(action: () -> Unit) {
        try { action() } catch (e: IllegalArgumentException) { session.message = e.message ?: "Ungültige Eingabe" }
    }
    internal fun edit(document: ProjectDocument) {
        session.edit(ProjectOperations.update(requireNotNull(session.draft), document))
        currentGraph()?.let { canvas?.graph = it }
    }
    internal fun selectNode(id: UUID?) {
        session.selectedNode = id
        canvas?.selectedNodeId = id
        inspector.syncSelection()
    }
    internal fun editFunction(card: FunctionCardDefinition) {
        edit(ProjectDocuments.editFunctionCard(requireNotNull(doc()), card))
    }
    internal fun editCurrentGraph(graph: NodeGraph) {
        if (session.hierarchyOverview) {
            session.edit(ProjectOperations.layoutCards(requireNotNull(session.draft), session.selectedGroup, graph))
            return
        }
        val current = requireNotNull(doc())
        require(!session.definitionOverview) { "Definitionsübersicht ist schreibgeschützt" }
        edit(if (session.selectedFunction == null) ProjectDocuments.editGraph(current, graph, registry())
        else ProjectDocuments.editFunctionGraph(current, requireNotNull(session.selectedFunction), graph, registry()))
    }
    internal fun inspectSelection() {
        if (session.hierarchyOverview) {
            show(CardHierarchyScreen(this))
        } else if (session.definitionOverview) {
            val selected = doc()?.functionCards?.find { it.id == session.selectedNode }
            if (selected == null) session.message = "Zuerst eine Definitionskarte auswählen"
            else { session.selectedFunction = selected.id; session.definitionOverview = false; show(FunctionCardScreen(this)) }
        } else if (currentGraph()?.nodes?.any { it.id == session.selectedNode } == true) {
            if (!inspectorVisible) {
                inspectorVisible = true
                init()
            }
            inspector.syncSelection()
            focusInspectorPending = true
        }
        else session.message = "Zuerst einen Knoten auswählen"
    }
    private fun focusInspector() {
        focusInspectorPending = false
        if (inspector !in children()) return
        focused = inspector
        inspector.isFocused = true
        inspector.focusFirstField()
    }
    private fun location() = "${session.selectedDocument}/${session.selectedFunction}/${session.definitionOverview}/${session.hierarchyOverview}/${session.selectedGroup}"
    private fun rememberViewport() {
        canvasLocation?.let { key -> canvas?.let {
            val (w, h) = it.viewportSize()
            viewports[key] = SavedViewport(it.viewport(), w, h, it.selectedNodeId, it.selectedNodeIds)
        } }
    }
    internal fun selectDocument(id: UUID) {
        flushLua(); rememberViewport()
        session.selectedDocument = id; session.selectedFunction = null; session.selectedNode = null
        session.selectedGroup = session.draft?.files?.documentGroups?.get(id)
        session.definitionOverview = false
        session.hierarchyOverview = false
        switchWorkspace(if (workspace == Workspace.LUA) Workspace.LUA else Workspace.GRAPH)
    }
    private fun selectGraph(function: UUID? = null, overview: Boolean = false) {
        flushLua(); rememberViewport()
        session.selectedFunction = function; session.selectedNode = null
        session.definitionOverview = overview; session.graphMode = true
        session.hierarchyOverview = false
        switchWorkspace(Workspace.GRAPH)
    }
    internal fun selectGroup(id: UUID? = null) {
        require(id == null || session.draft?.files?.cardGroups?.any { it.id == id } == true) { "Kartengruppe fehlt" }
        flushLua(); rememberViewport()
        session.selectedGroup = id; session.selectedFunction = null; session.selectedNode = null
        session.hierarchyOverview = true; session.definitionOverview = false
        switchWorkspace(Workspace.PROJECT)
    }
    private fun openMenu(x: Int, y: Int, entries: List<EditorMenu.Entry>, searchable: Boolean = false) {
        canvas?.closeMenus()
        menu.open(x, y, minOf(300, width - 16), entries, width, height, searchable)
    }
    private fun creationMenu(): List<EditorMenu.Entry> {
        val project = session.draft ?: return emptyList()
        return listOf(
            EditorMenu.Entry("Neue Lua-Datei …", {
                show(TextInputScreen(this, "Lua-Dateipfad (z. B. lib/tools.lua)", "", 160) { path ->
                    val updated = ProjectOperations.addFile(requireNotNull(session.draft), path, session.selectedGroup)
                    session.edit(updated)
                    selectDocument(updated.files.documents.single { it.path == path }.id)
                })
            }, enabled = project.files.documents.size < ProjectLimits.MAX_FILES),
            EditorMenu.Entry("Neue Funktion …", { show(ProjectFunctionScreen(this)) }),
            EditorMenu.Entry("Neue Gruppe …", {
                val parent = session.selectedGroup
                show(TextInputScreen(this, "Gruppenname", "", 120) { name ->
                    val updated = ProjectOperations.addGroup(requireNotNull(session.draft), name, parent)
                    session.edit(updated)
                    selectGroup(updated.files.cardGroups.last().id)
                })
            }),
            EditorMenu.Entry("Aus Vorlage hinzufügen …", { show(ProjectStarterScreen(this)) }),
            EditorMenu.Entry("Graphpaket importieren …", { show(GraphPackImportScreen(this)) }),
        )
    }

    private fun renameProject() {
        val project = requireNotNull(session.draft)
        show(TextInputScreen(this, "Projektname", project.name, 120) { name ->
            require(name.isNotBlank()) { "Projektname benötigt" }
            session.edit(requireNotNull(session.draft).copy(name = name))
        })
    }

    private fun editMenu(): List<EditorMenu.Entry> = listOf(
        EditorMenu.Entry("Rückgängig · Strg+Z", { changeHistory() }, enabled = session.canUndo || luaChangedAt != null),
        EditorMenu.Entry("Wiederholen · Strg+Umschalt+Z / Strg+Y", { changeHistory(redo = true) }, enabled = session.canRedo),
        EditorMenu.Entry("Alles auswählen · Strg+A", { canvas?.selectAllNodes() }, enabled = session.graphMode && canvas != null),
        EditorMenu.Entry("Auswahl kopieren · Strg+C", { canvas?.copySelected() }, enabled = editableGraph()),
        EditorMenu.Entry("Einfügen · Strg+V", { canvas?.pasteClipboard() }, enabled = editableGraph()),
        EditorMenu.Entry("Auswahl duplizieren · Strg+D", { canvas?.duplicateSelected() }, enabled = editableGraph()),
        EditorMenu.Entry("Auswahl löschen · Entf", { canvas?.deleteSelected() }, enabled = editableGraph()),
    )
    private fun editableGraph() = session.graphMode && canvas != null && !session.definitionOverview && !session.hierarchyOverview
    private fun changeHistory(redo: Boolean = false) {
        flushInputs()
        if (if (redo) session.redo() else session.undo()) {
            // The widget contains the pre-history source; it must not flush it back during init.
            lua = null; luaDocument = null; luaChangedAt = null
            init()
        } else if (session.pending != null || session.conflict) {
            session.message = if (session.conflict) "Zuerst den Serverkonflikt lösen" else "Speichern abschließen, bevor der Verlauf geändert wird"
        }
    }
    private fun openProjectSearch() {
        val project = session.draft ?: return
        val entries = buildList {
            add(EditorMenu.Entry("Projektkarten öffnen", { selectGroup() }))
            project.files.cardGroups.forEach { group -> add(EditorMenu.Entry("Gruppe / ${group.name}", { selectGroup(group.id) })) }
            project.files.documents.sortedBy { it.path }.forEach { document ->
                add(EditorMenu.Entry("Datei / ${document.path}", { selectDocument(document.id) }))
                document.functionCards.forEach { function ->
                    add(EditorMenu.Entry("Funktion / ${document.path} / ${function.qualifiedName}", {
                        selectDocument(document.id); selectGraph(function.id)
                    }))
                }
            }
        }
        openMenu(layout.content.x + 8, layout.content.y + 8, entries, searchable = true)
    }
    private fun openNodeSearch() {
        val graph = currentGraph() ?: return
        val registry = registry()
        val entries = graph.nodes.map { node ->
            val title = registry.resolve(node)?.title ?: node.type.value
            val detail = node.params.filterKeys { !it.startsWith("lua.") && it !in setOf("sourceKey", "sourceOffset") }
                .values.joinToString(" ") { it.toString().replace('\n', ' ').take(80) }.take(120)
            EditorMenu.Entry("$title / $detail", {
                selectNode(node.id); canvas?.focusNode(node.id)
            }, selected = node.id == session.selectedNode)
        }
        openMenu(layout.content.x + 8, layout.content.y + 8, entries, searchable = true)
    }
    private fun graphMenu(): List<EditorMenu.Entry> = buildList {
        add(EditorMenu.Entry("Projektkarten", { selectGroup() }, selected = session.hierarchyOverview && session.selectedGroup == null))
        session.selectedGroup?.let { group ->
            add(EditorMenu.Entry("Gruppe öffnen", { selectGroup(group) }, selected = session.hierarchyOverview))
        }
        add(EditorMenu.Entry("Skriptkarte · ${doc()?.path.orEmpty()}", { selectGraph() }, selected = card() == null && !session.definitionOverview && !session.hierarchyOverview))
        add(EditorMenu.Entry("Definitionen", { selectGraph(overview = true) }, selected = session.definitionOverview))
        doc()?.functionCards?.forEach { function ->
            add(EditorMenu.Entry("${function.displayName} · ${function.symbol}", { selectGraph(function.id) }, selected = function.id == session.selectedFunction))
        }
    }
    private fun openGroupLua() {
        val files = requireNotNull(session.draft).files
        show(CardPackageScreen(this, ProjectCardHierarchy.lua(files, session.selectedGroup)))
    }

    internal fun switchWorkspace(next: Workspace, reset: Boolean = false) {
        flushInputs()
        dialogs.clear()
        if (reset) pages.remove(next)
        workspace = next
        workspaceInitialized = true
        session.graphMode = next != Workspace.LUA
        if (next == Workspace.PROJECT) {
            session.hierarchyOverview = true
            session.definitionOverview = false
            session.selectedFunction = null
        } else if (next == Workspace.GRAPH || next == Workspace.LUA) {
            session.hierarchyOverview = false
            if (next == Workspace.LUA) session.definitionOverview = false
        }
        init()
    }

    internal fun show(page: WorkspacePage) {
        flushInputs()
        dialogs.addLast(page)
        init()
    }

    internal fun replacePage(page: WorkspacePage) {
        flushInputs()
        dialogs.removeLastOrNull()
        if (dialogs.lastOrNull()?.javaClass == page.javaClass) dialogs.removeLast()
        dialogs.addLast(page)
        init()
    }

    internal fun backFrom(page: WorkspacePage) {
        if (page !== activePage) return
        flushInputs()
        if (dialogs.lastOrNull() === page) { dialogs.removeLast(); init() }
        else switchWorkspace(Workspace.GRAPH)
    }

    private fun flushInputs() {
        flushLua()
        activePage?.flushEdits()
    }

    internal fun refresh() { rebuild = true }
    private fun busy() = canvas?.isInteracting == true || activePage?.capturesPointer == true

    private fun pageForWorkspace(): WorkspacePage? {
        return when (workspace) {
            Workspace.FILES -> pages.getOrPut(workspace) { ProjectFilesScreen(this) }
            Workspace.PACKAGE -> {
                val hasPackage = session.draft?.files?.graphPack != null
                val current = pages[workspace]
                if (current != null && (current is GraphPackScreen) == hasPackage) current
                else (if (hasPackage) GraphPackScreen(this) else GraphPackImportScreen(this)).also { pages[workspace] = it }
            }
            Workspace.VERSIONS -> pages.getOrPut(workspace) { ProjectVersionsScreen(this) }
            Workspace.TRANSFER -> transfer
            else -> null
        }
    }

    override fun init() {
        flushInputs()
        rememberViewport()
        menu.close()
        inspector.closeMenus()
        inspector.isFocused = false
        canvas?.dispose()
        activePage?.removed()
        activePage = null
        clearWidgets()
        focused = null
        lua = null
        canvas = null
        luaDocument = null
        canvasLocation = null
        undoButton = null
        redoButton = null
        saveButton = null
        layout = EditorWorkspaceLayout(width, height)
        GraphNetwork.onSnapshot = { payload ->
            if (payload.pos == blockEntity.blockPos && blockEntity.level === minecraft?.level) {
                snapshots.addLast(payload)
                if (!busy()) receiveSnapshots()
            }
        }
        GraphNetwork.onTransfer = { response ->
            if (transfer.receive(response) && activePage === transfer) refresh()
        }
        if (!initializedRequest) {
            initializedRequest = true
            GraphNetwork.request(blockEntity, UUID.randomUUID())
        }
        val project = session.draft ?: return
        if (!workspaceInitialized) {
            workspace = when {
                project.files.graphPack != null -> Workspace.PACKAGE
                session.hierarchyOverview -> Workspace.PROJECT
                !session.graphMode -> Workspace.LUA
                else -> Workspace.GRAPH
            }
            workspaceInitialized = true
        }
        if (session.selectedGroup != null && project.files.cardGroups.none { it.id == session.selectedGroup }) session.selectedGroup = null
        if (doc() == null) session.selectedDocument = project.files.entrypoint
        val doc = doc() ?: return
        if (session.selectedFunction != null && card() == null) session.selectedFunction = null
        if (currentGraph()?.nodes?.none { it.id == session.selectedNode } == true) session.selectedNode = null
        buildChrome()
        val embedded = dialogs.lastOrNull() ?: pageForWorkspace()
        if (embedded != null) {
            activePage = embedded
            embedded.mount(requireNotNull(minecraft), if (dialogs.isEmpty()) layout.content else layout.content.modal())
            return
        }

        val left = layout.content.x
        val contentTop = layout.content.y
        val editorHeight = layout.content.height
        val showInspector = inspectorVisible && workspace == Workspace.GRAPH
        val inspectorWidth = if (showInspector) layout.inspectorWidth else 0
        val graphWidth = layout.content.width - if (showInspector && !layout.overlayInspector) inspectorWidth + 4 else 0
        if (!session.graphMode) {
            luaDocument = doc.id
            lua = LuaEditorWidget(font, left, contentTop, layout.content.width, editorHeight).also {
                it.setCharacterLimit(ProjectLimits.MAX_SOURCE)
                it.setValue(doc.source)
                it.setValueListener { luaChangedAt = System.currentTimeMillis() }
                addRenderableWidget(it)
            }
        } else {
            val registry = registry()
            val overview = session.definitionOverview
            val hierarchy = session.hierarchyOverview
            canvasLocation = location()
            canvas = NodeGraphCanvas(left, contentTop, graphWidth, editorHeight, currentGraph() ?: doc.graph, registry, { graph ->
                if (overview) return@NodeGraphCanvas
                editCurrentGraph(graph)
                canvas?.graph = currentGraph() ?: graph
            }, readOnly = overview,
                allowInsert = !overview && !hierarchy, allowDelete = !overview && !hierarchy,
                allowConnections = !overview && !hierarchy).also {
                it.selectedNodeId = session.selectedNode
                it.onNodeSelected = { id -> session.selectedNode = id; inspector.syncSelection() }
                it.onNodeInspect = { id -> session.selectedNode = id; inspectSelection() }
                it.onNodeActivated = { id ->
                    currentGraph()?.nodes?.find { node -> node.id == id }?.let { node ->
                        if (node.type.value == "card.group") { selectGroup(node.id); return@let }
                        if (node.type.value == "card.script") { selectDocument(node.id); return@let }
                        val target = registry.card(node)?.id ?: node.params["functionId"]?.toString()?.let { value -> runCatching { UUID.fromString(value) }.getOrNull() }
                        val owner = session.draft?.files?.documents?.firstOrNull { document -> document.functionCards.any { card -> card.id == target } }
                        if (target != null && owner != null) {
                            rememberViewport()
                            session.selectedDocument = owner.id; session.selectedFunction = target; session.selectedNode = null
                            session.definitionOverview = false; refresh()
                        } else inspectSelection()
                    }
                }
                val saved = viewports[canvasLocation]
                if (saved != null) {
                    if (session.selectedNode == saved.selectedNode) it.restoreSelection(saved.selectedNodes)
                    val (w, h) = it.viewportSize()
                    it.restoreViewport(saved.transform.copy(
                        panX = saved.transform.panX + (w - saved.width) / 2.0,
                        panY = saved.transform.panY + (h - saved.height) / 2.0,
                    ))
                } else if (overview || hierarchy) it.zoomToFit() else it.zoomForValidation()
                if (session.selectedNode != null && session.selectedNode != saved?.selectedNode) it.focusNode(requireNotNull(session.selectedNode))
                addRenderableWidget(it)
            }
        }
        if (showInspector) {
            inspector.setBounds(layout.content.right - inspectorWidth, contentTop, inspectorWidth, editorHeight)
            addRenderableWidget(inspector)
        }
    }

    private fun positionTitle(): String = when {
        workspace == Workspace.PROJECT -> session.selectedGroup?.let { id ->
            session.draft?.files?.cardGroups?.find { it.id == id }?.name
        } ?: session.draft?.name.orEmpty()
        workspace == Workspace.GRAPH || workspace == Workspace.LUA -> when {
            session.definitionOverview -> "Definitionen · ${doc()?.path.orEmpty()}"
            card() != null -> "${doc()?.path.orEmpty()} › ${card()!!.displayName}"
            else -> doc()?.path.orEmpty()
        }
        else -> workspace.label
    }

    private fun buildChrome() {
        val frame = layout.frame
        val body = layout.inner
        val tabY = body.y
        addRenderableWidget(WorkspaceTab(body.x, frame.y - 17, Workspace.PROJECT.label, Workspace.PROJECT.symbol, TabEdge.TOP,
            { workspace == Workspace.PROJECT }) { selectGroup() })
        Workspace.entries.filter { it != Workspace.PROJECT }.forEachIndexed { index, item ->
            val gap = minOf(25, ((frame.height - 30) / 6).coerceAtLeast(22))
            addRenderableWidget(WorkspaceTab(frame.x - 17, tabY + gap * index, item.label, item.symbol,
                TabEdge.LEFT, { workspace == item }) {
                when (item) {
                    Workspace.GRAPH -> {
                        if (session.hierarchyOverview) selectGraph() else switchWorkspace(item)
                    }
                    else -> switchWorkspace(item)
                }
            })
        }
        addRenderableWidget(WorkspaceTab(frame.right, body.y, "Inspektor", "≡", TabEdge.RIGHT, {
            inspectorVisible && workspace == Workspace.GRAPH
        }) {
            val packPage = activePage as? GraphPackScreen
            if (packPage != null) packPage.inspectSelected()
            else { inspectorVisible = !inspectorVisible; init() }
        }).active = workspace == Workspace.GRAPH || (workspace == Workspace.PACKAGE && session.draft?.files?.graphPack != null)
        val diagnosis = if (session.conflict) "Konflikt lösen" else "Projektprüfung"
        addRenderableWidget(WorkspaceTab(frame.right, body.y + 25, diagnosis, "!", TabEdge.RIGHT,
            { activePage is ProjectIssuesScreen || activePage is ProjectConflictScreen }) {
            val packPage = activePage as? GraphPackScreen
            when {
                session.conflict -> show(ProjectConflictScreen(this))
                packPage != null -> packPage.checkPackage()
                else -> show(ProjectIssuesScreen(this))
            }
        })
        addRenderableWidget(WorkspaceTab(frame.right, frame.bottom - 49, "Neu / Import", "+", TabEdge.RIGHT) {
            openMenu(frame.right - 215, frame.bottom - 22, creationMenu(), searchable = true)
        })
        addRenderableWidget(WorkspaceTab(frame.right, frame.bottom - 24, "Schließen", "×", TabEdge.RIGHT) { onClose() })

        val y = layout.toolbarY
        fun tool(x: Int, w: Int, label: String, symbol: String? = null, primary: Boolean = false, action: () -> Unit) =
            addRenderableWidget(EditorButton(x, y, w, label, { attempt(action) }, symbol = symbol, primary = primary))
        undoButton = tool(body.x, 25, "Rückgängig", "↶") { changeHistory() }
        redoButton = tool(body.x + 28, 25, "Wiederholen", "↷") { changeHistory(redo = true) }
        tool(body.x + 56, 27, "Einpassen", "□") {
            if (activePage is GraphPackScreen) (activePage as GraphPackScreen).fit() else canvas?.zoomToFit()
        }.active = workspace in setOf(Workspace.GRAPH, Workspace.PROJECT, Workspace.PACKAGE)
        val parentTool = workspace == Workspace.GRAPH || workspace == Workspace.PROJECT
        if (parentTool) tool(body.x + 86, 23, "↑ Karten", "↑") { openParentCard() }
        val saveWidth = if (body.width < 430) 30 else 76
        saveButton = tool(body.right - saveWidth, saveWidth, "Speichern", if (saveWidth == 30) "S" else null, primary = true) { save() }
        tool(body.right - saveWidth - 28, 24, "Suchen", "⌕") { openProjectSearch() }
        val titleX = body.x + if (parentTool) 112 else 87
        val titleWidth = body.right - saveWidth - 32 - titleX
        if (titleWidth > 15) tool(titleX, titleWidth, positionTitle()) {
            openMenu(titleX, y + 22, buildList {
                addAll(graphMenu())
                add(EditorMenu.Entry("Projekt umbenennen …", { renameProject() }))
                if (workspace == Workspace.PROJECT) add(EditorMenu.Entry("Gruppenansicht als Lua-Paket …", { openGroupLua() }))
                add(EditorMenu.Entry("Knoten hinzufügen …", { canvas?.openInsertMenu() }, enabled = editableGraph()))
                add(EditorMenu.Entry("Knoten suchen · Strg+F", { openNodeSearch() }, enabled = canvas != null))
                add(EditorMenu.Entry("Graph anordnen", { canvas?.autoArrange() }, enabled = editableGraph()))
                add(EditorMenu.Entry("Karte nach oben", { openParentCard() }, enabled = workspace in setOf(Workspace.GRAPH, Workspace.PROJECT)))
                add(EditorMenu.Entry("Funktionsanschlüsse …", { show(FunctionCardScreen(this@EditorScreen)) }, enabled = card() != null))
                add(EditorMenu.Entry("Nur Datei als Lua öffnen", { switchWorkspace(Workspace.LUA) }))
                add(EditorMenu.Entry("Funktionsquelltext bearbeiten …", { editFunctionSource() }, enabled = card() != null))
                addAll(editMenu())
                if (session.draft?.files?.graphPack != null) add(EditorMenu.Entry("Zum Lua-Projekt wechseln", {
                    val project = requireNotNull(session.draft)
                    session.edit(project.copy(files = project.files.copy(graphPack = null)))
                    switchWorkspace(Workspace.GRAPH)
                }))
            }, searchable = true)
        }
    }

    private fun openParentCard() {
        val parent = if (session.hierarchyOverview) session.draft?.files?.cardGroups?.find { it.id == session.selectedGroup }?.parentId
            else doc()?.id?.let { session.draft?.files?.documentGroups?.get(it) }
        val function = card()
        if (function != null) selectGraph(function.parentId) else selectGroup(parent)
    }

    private fun editFunctionSource() {
        val selected = card() ?: return
        val original = LuaFunctionCards.functionSource(requireNotNull(doc()), selected.id).orEmpty()
        show(TextInputScreen(this, "Lua-Funktion · ${selected.symbol}", original, multiline = true) { replacement ->
            val current = requireNotNull(doc())
            edit(ProjectDocuments.editLua(current, LuaFunctionCards.replaceFunction(current, selected.id, replacement)))
        })
    }

    internal fun flushLua() {
        val widget = lua ?: return
        val project = session.draft ?: return
        val document = project.files.documents.find { it.id == luaDocument } ?: return
        if (widget.value != document.source) edit(ProjectDocuments.editLua(document, widget.value))
        luaChangedAt = null
    }
    internal fun save(versionName: String? = null) {
        flushInputs()
        val id = UUID.randomUUID()
        attempt {
            val draft = session.beginSave(id)
            try { GraphNetwork.save(blockEntity, id, draft, versionName); session.message = "Speichern …" }
            catch (e: Exception) { session.failSave(e.message ?: "Speichern fehlgeschlagen") }
        }
        rebuild = true
    }
    override fun tick() {
        super.tick()
        if (luaChangedAt?.let { System.currentTimeMillis() - it >= 350 } == true) attempt { flushLua() }
        if (!busy()) receiveSnapshots()
        if (rebuild && !busy() && !isDragging) { rebuild = false; init() }
        if (inspector in children()) inspector.syncSelection()
        if (focusInspectorPending) focusInspector()
        activePage?.tick()
    }

    private fun receiveSnapshots() {
        if (snapshots.isEmpty()) return
        flushInputs()
        while (snapshots.isNotEmpty()) {
            val payload = snapshots.removeFirst()
            val canonical = runCatching { if (payload.project.isEmpty) null else ProjectCodec.decode(payload.project) }.getOrNull()
            session.receive(payload.requestId, payload.accepted, canonical, payload.message)
        }
        lua = null
        luaDocument = null
        if (session.conflict && dialogs.none { it is ProjectConflictScreen }) dialogs.addLast(ProjectConflictScreen(this))
        rebuild = true
    }

    override fun onFilesDrop(paths: List<Path>) {
        if (session.draft == null) return
        val current = activePage
        val page = current as? GraphPackImportScreen ?: GraphPackImportScreen(this).also(::show)
        page.onFilesDrop(paths)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (menu.isOpen) return menu.keyPressed(keyCode)
        val page = activePage
        if (page?.menuOpen == true) return page.keyPressed(keyCode, scanCode, modifiers)
        if (inspector.isMenuOpen) return inspector.keyPressed(keyCode, scanCode, modifiers)
        if (canvas?.isMenuOpen == true) return canvas!!.keyPressed(keyCode, scanCode, modifiers)
        val control = modifiers and GLFW.GLFW_MOD_CONTROL != 0 || hasControlDown()
        if (control && keyCode == GLFW.GLFW_KEY_S && dialogs.lastOrNull() !is TextInputScreen) { save(); return true }
        if (dialogs.isNotEmpty() && page != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { backFrom(page); return true }
            page.keyPressed(keyCode, scanCode, modifiers)
            return true
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (canvas?.keyPressed(keyCode, scanCode, modifiers) == true) return true
            if (inspector in children()) { inspectorVisible = false; init(); return true }
        }
        if (control) when (keyCode) {
            GLFW.GLFW_KEY_Z -> { changeHistory(redo = modifiers and GLFW.GLFW_MOD_SHIFT != 0 || hasShiftDown()); return true }
            GLFW.GLFW_KEY_Y -> { changeHistory(redo = true); return true }
            GLFW.GLFW_KEY_P -> { openProjectSearch(); return true }
            GLFW.GLFW_KEY_F -> if (canvas != null) { openNodeSearch(); return true }
        }
        if (page != null && keyCode != GLFW.GLFW_KEY_ESCAPE && page.keyPressed(keyCode, scanCode, modifiers)) return true
        if (inspector in children() && focused === inspector && inspector.keyPressed(keyCode, scanCode, modifiers)) return true
        if (inspector in children() && inspector.hasTextFocus) return super.keyPressed(keyCode, scanCode, modifiers)
        if (canvas != null) {
            if (control && keyCode in setOf(GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_C, GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_D)) {
                return canvas!!.keyPressed(keyCode, scanCode, modifiers or GLFW.GLFW_MOD_CONTROL)
            }
            when (keyCode) {
                GLFW.GLFW_KEY_F -> { canvas?.zoomToFit(); return true }
                GLFW.GLFW_KEY_INSERT, GLFW.GLFW_KEY_SPACE -> { canvas?.openInsertMenu(); return true }
                GLFW.GLFW_KEY_ENTER -> { inspectSelection(); return true }
                GLFW.GLFW_KEY_DELETE -> { canvas?.deleteSelected(); return true }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun charTyped(char: Char, modifiers: Int): Boolean = when {
        menu.isOpen -> menu.charTyped(char)
        activePage?.menuOpen == true || dialogs.isNotEmpty() -> activePage?.charTyped(char, modifiers) ?: false
        inspector.isMenuOpen -> inspector.charTyped(char, modifiers)
        canvas?.isMenuOpen == true -> canvas!!.charTyped(char, modifiers)
        activePage?.charTyped(char, modifiers) == true -> true
        else -> super.charTyped(char, modifiers)
    }

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (menu.isOpen) return menu.mouseClicked(mx, my, button)
        val page = activePage
        if (page?.menuOpen == true) return page.mouseClicked(mx, my, button)
        if (page != null && page.bounds.contains(mx, my)) {
            val handled = page.mouseClicked(mx, my, button)
            if (handled || dialogs.isNotEmpty()) return true
        }
        if (dialogs.isNotEmpty()) return true
        if (inspector.isMenuOpen) return inspector.mouseClicked(mx, my, button)
        if (canvas?.isMenuOpen == true) return canvas!!.mouseClicked(mx, my, button)
        if (inspector in children() && inspector.isMouseOver(mx, my)) {
            focused = inspector
            inspector.isFocused = true
            isDragging = button == 0
            return inspector.mouseClicked(mx, my, button)
        }
        val handled = super.mouseClicked(mx, my, button)
        if (focusInspectorPending) focusInspector()
        return handled
    }

    override fun mouseMoved(mx: Double, my: Double) {
        super.mouseMoved(mx, my)
        if (!menu.isOpen && !inspector.isMenuOpen) {
            activePage?.mouseMoved(mx, my)
            canvas?.mouseMoved(mx, my)
        }
    }

    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean {
        if (canvas?.ownsPointer(button) == true) return canvas!!.mouseDragged(mx, my, button, dx, dy)
        if (activePage?.mouseDragged(mx, my, button, dx, dy) == true || dialogs.isNotEmpty() || menu.isOpen) return true
        if ((button == 1 || button == 2) && focused === canvas) return canvas?.mouseDragged(mx, my, button, dx, dy) ?: false
        return super.mouseDragged(mx, my, button, dx, dy)
    }

    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        if (canvas?.ownsPointer(button) == true) {
            if (button == 0) isDragging = false
            return canvas!!.mouseReleased(mx, my, button)
        }
        if (activePage?.mouseReleased(mx, my, button) == true || dialogs.isNotEmpty() || menu.isOpen) return true
        if ((button == 1 || button == 2 || isDragging) && focused === canvas) {
            isDragging = false
            return canvas?.mouseReleased(mx, my, button) ?: false
        }
        return super.mouseReleased(mx, my, button)
    }

    override fun mouseScrolled(mx: Double, my: Double, scrollX: Double, scrollY: Double): Boolean {
        if (menu.isOpen) return menu.mouseScrolled(scrollY)
        if (inspector.isMenuOpen || inspector in children() && inspector.isMouseOver(mx, my)) {
            return inspector.mouseScrolled(mx, my, scrollX, scrollY)
        }
        val page = activePage
        if (page != null && (page.menuOpen || page.bounds.contains(mx, my))) {
            if (page.mouseScrolled(mx, my, scrollX, scrollY)) return true
        }
        if (dialogs.isNotEmpty()) return true
        if (canvas?.isMenuOpen == true) return canvas!!.mouseScrolled(mx, my, scrollX, scrollY)
        return super.mouseScrolled(mx, my, scrollX, scrollY)
    }

    override fun onClose() {
        flushInputs()
        if (minecraft?.connection != null) GraphNetwork.close(blockEntity)
        super.onClose()
    }

    override fun removed() {
        flushInputs()
        rememberViewport()
        activePage?.removed()
        activePage = null
        menu.close()
        inspector.closeMenus()
        canvas?.dispose()
        GraphNetwork.onSnapshot = null
        GraphNetwork.onTransfer = null
        lua = null
        canvas = null
    }

    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) = layout.draw(g)

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        undoButton?.active = session.canUndo || (luaChangedAt != null && session.pending == null && !session.conflict)
        redoButton?.active = session.canRedo
        saveButton?.active = session.pending == null && !session.conflict
        super.render(g, mouseX, mouseY, partialTick)
        val page = activePage
        if (page != null) {
            val area = page.bounds
            if (dialogs.isNotEmpty()) {
                val content = layout.content
                g.fill(content.x, content.y, content.right, content.bottom, 0x70262626)
                EditorTheme.bevel(g, area.x, area.y, area.width, area.height, EditorTheme.PANEL)
            }
            g.enableScissor(area.x, area.y, area.right, area.bottom)
            try { page.render(g, mouseX, mouseY, partialTick) } finally { g.disableScissor() }
        }
        val inner = layout.inner
        val revision = session.draft?.let { "r${it.revision}${if (session.dirty || luaChangedAt != null) " •" else ""}" }.orEmpty()
        val status = when {
            session.conflict -> session.message
            page?.status?.isNotBlank() == true -> page.status
            else -> session.message
        }
        g.drawString(font, revision, inner.x + 2, layout.statusY + 2, EditorTheme.ACCENT, false)
        val gap = font.width(revision) + 10
        g.drawString(font, EditorTheme.text(font, status, inner.width - gap), inner.x + gap, layout.statusY + 2,
            if (session.conflict) EditorTheme.WARNING else EditorTheme.MUTED, false)
        page?.renderMenus(g, mouseX, mouseY)
        canvas?.renderMenus(g, mouseX, mouseY)
        if (inspector in children()) inspector.renderMenus(g, mouseX, mouseY)
        menu.render(g, font, mouseX, mouseY)
    }
}
