package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.*
import dev.teutonstudio.ccvisual.project.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import java.util.UUID

internal abstract class ProjectSubScreen(editor: EditorScreen, title: String) : WorkspacePage(editor, title) {
    protected var feedback = ""
    private val menu = EditorMenu()
    override val status get() = feedback
    override val menuOpen get() = menu.isOpen
    protected open val showHeading = true
    protected fun button(label: String, x: Int, y: Int, w: Int, selected: Boolean = false, primary: Boolean = false, action: () -> Unit): Button =
        addRenderableWidget(EditorButton(x, y, w, label, {
            try { action() } catch (e: IllegalArgumentException) { feedback = e.message ?: "Ungültige Eingabe" }
        }, selected, primary = primary))
    protected fun dropdown(label: String, x: Int, y: Int, w: Int, searchable: Boolean = false, entries: () -> List<EditorMenu.Entry>): Button =
        button("$label ▾", x, y, w) {
            val options = entries().map { entry -> entry.copy(action = {
                try { entry.action() } catch (e: IllegalArgumentException) { feedback = e.message ?: "Ungültige Eingabe" }
            }) }
            menu.open(bounds.x + x, bounds.y + y + 21, maxOf(w, options.maxOfOrNull { font.width(it.label) + 32 } ?: w),
                options, editor.width, editor.height, searchable)
        }
    protected fun footer() { button("Zurück", 8, height - 27, 70) { onClose() } }
    protected open fun renderDetails(g: GuiGraphics, mx: Int, my: Int, delta: Float) {}
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        localDrawing(g) {
            if (showHeading) {
                g.drawString(font, EditorTheme.text(font, title.string, width - 16), 8, 10, EditorTheme.ACCENT, false)
                g.fill(8, 25, width - 8, 26, EditorTheme.BORDER)
            }
            renderDetails(g, mx - bounds.x, my - bounds.y, delta)
        }
    }
    override fun renderMenus(g: GuiGraphics, mx: Int, my: Int) = menu.render(g, font, mx, my)
    override fun removed() { menu.close() }
    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (menu.isOpen) return menu.mouseClicked(mx, my, button)
        return super.mouseClicked(mx, my, button)
    }
    override fun mouseScrolled(mx: Double, my: Double, scrollX: Double, scrollY: Double): Boolean {
        if (menu.isOpen) return menu.mouseScrolled(scrollY)
        return super.mouseScrolled(mx, my, scrollX, scrollY)
    }
    override fun keyPressed(key: Int, scan: Int, modifiers: Int): Boolean {
        if (menu.isOpen) return menu.keyPressed(key)
        if (hasControlDown() && key == org.lwjgl.glfw.GLFW.GLFW_KEY_S) { editor.save(); return true }
        return super.keyPressed(key, scan, modifiers)
    }
    override fun charTyped(char: Char, modifiers: Int): Boolean {
        if (menu.isOpen) return menu.charTyped(char)
        return super.charTyped(char, modifiers)
    }
}

internal class TextInputScreen(
    editor: EditorScreen, title: String, private val initial: String, private val limit: Int = ProjectLimits.MAX_SOURCE,
    private val multiline: Boolean = false, private val apply: (String) -> Unit,
) : WorkspacePage(editor, title) {
    private var field: EditBox? = null
    private var code: LuaEditorWidget? = null
    override var status = ""
        private set
    override fun init() {
        val retained = field?.value ?: code?.value ?: initial
        clearWidgets()
        if (multiline) code = LuaEditorWidget(font, 8, 32, width - 16, height - 85).also {
            it.setCharacterLimit(limit); it.setValue(retained); addRenderableWidget(it); setInitialFocus(it)
        } else field = EditBox(font, 8, 36, width - 16, 20, title).also {
            it.setMaxLength(limit); it.value = retained; addRenderableWidget(it); setInitialFocus(it)
        }
        addRenderableWidget(EditorButton(8, height - 28, 100, "Übernehmen", { submit() }, primary = true))
        addRenderableWidget(EditorButton(112, height - 28, 90, "Abbrechen", { onClose() }))
    }
    private fun submit() {
        try { apply(field?.value ?: code!!.value); onClose() }
        catch (e: IllegalArgumentException) { status = e.message ?: "Ungültige Eingabe" }
    }
    override fun keyPressed(key: Int, scan: Int, modifiers: Int): Boolean {
        if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) && (!multiline || hasControlDown())) {
            submit(); return true
        }
        return super.keyPressed(key, scan, modifiers)
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        localDrawing(g) {
            g.drawString(font, EditorTheme.text(font, title.string, width - 16), 8, 10, EditorTheme.ACCENT, false)
            g.fill(8, 25, width - 8, 26, EditorTheme.BORDER)
            if (width > 370) {
                val hint = if (multiline) "Strg+Enter: übernehmen" else "Enter: übernehmen"
                g.drawString(font, hint, 210, height - 22, EditorTheme.MUTED, false)
            }
        }
    }
}

internal class ProjectFilesScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Projektdateien / Verzeichnisse") {
    private var page = 0
    private val collapsed = mutableSetOf<String>()
    override fun init() {
        clearWidgets()
        val project = editor.session.draft ?: return
        val rows = ((height - 123) / 23).coerceAtLeast(1)
        val files = ProjectFileTree.rows(project.files, collapsed)
        page = page.coerceIn(0, (files.size - 1).coerceAtLeast(0) / rows)
        files.drop(page * rows).take(rows).forEachIndexed { index, file ->
            button(file.label(collapsed, project.files.entrypoint), 8, 32 + index * 23, width - 16,
                selected = file.documentId == editor.session.selectedDocument) {
                if (file.documentId == null) {
                    if (!collapsed.add(file.path)) collapsed.remove(file.path)
                    init()
                } else {
                    editor.selectDocument(file.documentId)
                }
            }
        }
        val y = height - 83
        button("Neue Datei", 8, y, 84) {
            editor.show(TextInputScreen(editor, "Lua-Dateipfad (z. B. lib/tools.lua)", "", 160) { path ->
                editor.session.edit(ProjectOperations.addFile(requireNotNull(editor.session.draft), path))
            })
        }
        button("Kartenhierarchie", 96, y, 108) { editor.show(CardHierarchyScreen(editor)) }
        dropdown("Dateiaktionen", 208, y, width - 216) {
            val doc = editor.doc()
            listOf(
                EditorMenu.Entry("Umbenennen", {
                    val current = requireNotNull(editor.doc())
                    editor.show(TextInputScreen(editor, "Dateipfad", current.path, 160) { path ->
                        editor.session.edit(ProjectOperations.rename(requireNotNull(editor.session.draft), current.id, path))
                    })
                }, enabled = doc != null),
                EditorMenu.Entry("Als Einstieg verwenden", {
                    val current = requireNotNull(editor.session.draft)
                    editor.session.edit(current.copy(files = current.files.copy(entrypoint = requireNotNull(doc).id))); init()
                }, enabled = doc != null, selected = doc?.id == project.files.entrypoint),
                EditorMenu.Entry("Löschen", {
                    editor.session.edit(ProjectOperations.delete(requireNotNull(editor.session.draft), requireNotNull(doc).id))
                    editor.session.selectedDocument = editor.session.draft!!.files.entrypoint
                    editor.session.selectedFunction = null; editor.session.selectedNode = null; init()
                }, enabled = doc != null && project.files.documents.size > 1),
            )
        }
        button("<", 8, height - 58, 24) { page--; init() }.active = page > 0
        button(">", 36, height - 58, 24) { page++; init() }.active = (page + 1) * rows < files.size
        button("Aktuell: ${editor.doc()?.path.orEmpty()}", 66, height - 58, width - 74) { }.active = false
        footer()
    }
}

internal class CardHierarchyScreen(editor: EditorScreen, initialSelection: UUID? =
    if (editor.session.hierarchyOverview) editor.session.selectedNode ?: editor.session.selectedGroup else editor.session.selectedDocument,
) : ProjectSubScreen(editor, "Kartenhierarchie") {
    private var selected: UUID? = initialSelection
    private var page = 0
    override fun init() {
        clearWidgets()
        val project = editor.session.draft ?: return
        val files = project.files
        val items = ProjectCardHierarchy.rows(files)
        if (selected !in items.map { it.id }) selected = null
        val visible = ((height - 129) / 23).coerceAtLeast(1)
        page = page.coerceIn(0, (items.size - 1).coerceAtLeast(0) / visible)
        val compact = height < 157
        button("Projektkarten öffnen", 8, 27, width - 16) { editor.selectGroup() }
        items.drop(page * visible).take(visible).forEachIndexed { i, item ->
            button("› ".repeat(item.depth) + (if (item.isGroup) "Gruppe · " else "Skript · ") + item.label,
                8, (if (compact) 48 else 54) + i * 23, width - 16, selected = item.id == selected) { selected = item.id; init() }
        }
        val group = files.cardGroups.find { it.id == selected }
        val document = files.documents.find { it.id == selected }
        val actionsY = height - 78
        fun createGroup(parent: UUID?) {
            editor.show(TextInputScreen(editor, "Gruppenname", "", 120) { name ->
                val current = requireNotNull(editor.session.draft)
                val updated = ProjectOperations.addGroup(current, name, parent)
                editor.session.edit(updated)
                selected = updated.files.cardGroups.last().id
            })
        }
        dropdown("+ Gruppe", 8, actionsY, 82) {
            listOf(
                EditorMenu.Entry("In Projektwurzel", { createGroup(null) }),
                EditorMenu.Entry("In ausgewählter Gruppe", { createGroup(group?.id) }, enabled = group != null),
                EditorMenu.Entry("Neben ausgewählter Karte", { createGroup(group?.parentId ?: document?.id?.let(files.documentGroups::get)) }, enabled = selected != null),
            )
        }
        dropdown("Kartenaktionen", 94, actionsY, width - 102) {
            buildList {
                add(EditorMenu.Entry("Öffnen", {
                    if (group != null) editor.selectGroup(group.id) else document?.let { editor.selectDocument(it.id) }
                }, enabled = selected != null))
                add(EditorMenu.Entry("Verschieben nach …", {
                    editor.show(CardMoveScreen(editor, requireNotNull(selected), group != null))
                }, enabled = selected != null))
                add(EditorMenu.Entry("Gruppe umbenennen …", {
                    val currentGroup = requireNotNull(group)
                    editor.show(TextInputScreen(editor, "Gruppenname", currentGroup.name, 120) { name ->
                        editor.session.edit(ProjectOperations.renameGroup(requireNotNull(editor.session.draft), currentGroup.id, name))
                    })
                }, enabled = group != null))
                add(EditorMenu.Entry("Gruppe auflösen (Inhalt behalten)", {
                    editor.session.edit(ProjectOperations.deleteGroup(requireNotNull(editor.session.draft), requireNotNull(group).id))
                    if (editor.session.selectedGroup == group.id) editor.session.selectedGroup = group.parentId
                    selected = group.parentId; init()
                }, enabled = group != null))
            }
        }
        button("‹", 8, height - 53, 25) { page--; init() }.active = page > 0
        button("›", 37, height - 53, 25) { page++; init() }.active = (page + 1) * visible < items.size
        button("${files.cardGroups.size} Gruppen · ${files.documents.size} Skripte", 68, height - 53, width - 76) { }.active = false
        footer()
    }
}

internal class CardMoveScreen(editor: EditorScreen, private val target: UUID, private val isGroup: Boolean) : ProjectSubScreen(editor, "Karte verschieben") {
    private var page = 0
    override fun init() {
        clearWidgets()
        val files = editor.session.draft?.files ?: return
        val descendants = mutableSetOf(target)
        if (isGroup) {
            var changed: Boolean
            do { changed = false; files.cardGroups.forEach { if (it.parentId in descendants && descendants.add(it.id)) changed = true } } while (changed)
        }
        val destinations = ProjectCardHierarchy.rows(files).filter { it.isGroup && (!isGroup || it.id !in descendants) }
        fun move(parent: UUID?) {
            val project = requireNotNull(editor.session.draft)
            editor.session.edit(if (isGroup) ProjectOperations.moveGroup(project, target, parent) else ProjectOperations.moveDocument(project, target, parent))
            editor.replacePage(CardHierarchyScreen(editor, target))
        }
        button("Projektwurzel", 8, 34, width - 16) { move(null) }
        val visible = ((height - 120) / 23).coerceAtLeast(1)
        page = page.coerceIn(0, (destinations.size - 1).coerceAtLeast(0) / visible)
        destinations.drop(page * visible).take(visible).forEachIndexed { i, group ->
            button("› ".repeat(group.depth) + group.label, 8, 59 + i * 23, width - 16) { move(group.id) }
        }
        button("‹", 82, height - 27, 25) { page--; init() }.active = page > 0
        button("›", 111, height - 27, 25) { page++; init() }.active = (page + 1) * visible < destinations.size
        footer()
    }
}

internal class CardPackageScreen(editor: EditorScreen, private val source: String) : ProjectSubScreen(editor, "Lua-Kartenpaket") {
    override fun init() {
        clearWidgets()
        addRenderableWidget(LuaEditorWidget(font, 8, 34, width - 16, (height - 100).coerceAtLeast(25)).also {
            it.setCharacterLimit(source.length.coerceAtLeast(1)); it.setValue(source)
        })
        button("Lua kopieren", 82, height - 27, 106) { minecraft?.keyboardHandler?.clipboard = source; feedback = "Kartenpaket kopiert" }
        footer()
    }
    override fun charTyped(char: Char, modifiers: Int) = false
    override fun keyPressed(key: Int, scan: Int, modifiers: Int): Boolean {
        if (key in setOf(GLFW.GLFW_KEY_BACKSPACE, GLFW.GLFW_KEY_DELETE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_TAB)) return true
        if (hasControlDown() && key in setOf(GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_Y)) return true
        if (hasShiftDown() && key == GLFW.GLFW_KEY_INSERT) return true
        return super.keyPressed(key, scan, modifiers)
    }
    override fun renderDetails(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        g.drawString(font, font.plainSubstrByWidth("Gruppen sind Tabellen; Skriptkarten sind aufrufbare Lua-Funktionen.", width - 16), 8, height - 53, EditorTheme.MUTED, false)
    }
}

internal class FunctionCardScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Funktionskarte / Anschlüsse") {
    private var page = 0
    override fun init() {
        clearWidgets()
        val card = editor.card() ?: run { feedback = "Keine Funktion ausgewählt"; footer(); return }
        fun update(change: (FunctionCardDefinition) -> FunctionCardDefinition) {
            editor.editFunction(change(requireNotNull(editor.card()))); init()
        }
        button("Name: ${card.displayName}", 8, 34, width - 16) {
            editor.show(TextInputScreen(editor, "Deutscher Anzeigename", card.displayName, 120) { name -> update { it.copy(displayName = name) } })
        }
        data class Row(val kind: String, val index: Int, val socket: FunctionSocket? = null, val event: FunctionEvent? = null)
        val rows = buildList {
            card.parameters.forEachIndexed { index, socket -> add(Row("Eingang", index, socket = socket)) }
            card.returns.forEachIndexed { index, socket -> add(Row("Ausgang", index, socket = socket)) }
            card.events.forEachIndexed { index, event -> add(Row("Event", index, event = event)) }
        }
        val visible = ((height - 116) / 24).coerceAtLeast(1)
        page = page.coerceIn(0, (rows.size - 1).coerceAtLeast(0) / visible)
        rows.drop(page * visible).take(visible).forEachIndexed { row, item ->
            val y = 59 + row * 24
            val socket = item.socket
            val event = item.event
            val optionsWidth = (width * 0.38).toInt().coerceIn(100, 195)
            val optionsX = width - optionsWidth - 8
            button(if (socket != null) "${item.kind}: ${socket.displayName} · ${socket.codeName}" else "Event: ${event!!.displayName} · ${event.name}",
                8, y, optionsX - 12) {
                editor.show(TextInputScreen(editor, if (socket != null) "Pin-Anzeigename" else "Ereignisname",
                    socket?.displayName ?: event!!.displayName, 80) { name ->
                    update { current ->
                        when (item.kind) {
                            "Eingang" -> current.copy(parameters = current.parameters.mapIndexed { i, value -> if (i == item.index) value.copy(displayName = name) else value })
                            "Ausgang" -> current.copy(returns = current.returns.mapIndexed { i, value -> if (i == item.index) value.copy(displayName = name) else value })
                            else -> current.copy(events = current.events.mapIndexed { i, value -> if (i == item.index) value.copy(name = name, displayName = name, manual = true) else value })
                        }
                    }
                })
            }
            dropdown(if (socket != null) socket.typeOverride?.name ?: "Automatisch · ${socket.dataType}"
                else if (!event!!.enabled) "Deaktiviert" else if (event.direction == PinDirection.INPUT) "Ereigniseingang" else "Ereignisausgang",
                optionsX, y, optionsWidth) {
                if (socket != null) {
                    val choices = listOf<DataType?>(null) + DataType.entries
                    choices.map { type -> EditorMenu.Entry(type?.name ?: "Automatisch", {
                        update { current ->
                            if (item.kind == "Eingang") current.copy(parameters = current.parameters.mapIndexed { i, value -> if (i == item.index) value.copy(typeOverride = type) else value })
                            else current.copy(returns = current.returns.mapIndexed { i, value -> if (i == item.index) value.copy(typeOverride = type) else value })
                        }
                    }, selected = socket.typeOverride == type) }
                } else {
                    listOf(PinDirection.INPUT, PinDirection.OUTPUT, null).map { direction ->
                        EditorMenu.Entry(when (direction) { PinDirection.INPUT -> "Ereigniseingang"; PinDirection.OUTPUT -> "Ereignisausgang"; null -> "Deaktiviert" }, {
                            update { current -> current.copy(events = current.events.mapIndexed { i, value ->
                                if (i != item.index) value else value.copy(direction = direction ?: value.direction, enabled = direction != null, manual = true)
                            }) }
                        }, selected = if (direction == null) !event!!.enabled else event!!.enabled && event.direction == direction)
                    }
                }
            }
        }
        val eventY = height - 54
        dropdown("+ Ereignis", 8, eventY, 112) {
            listOf(PinDirection.INPUT, PinDirection.OUTPUT).map { direction ->
                EditorMenu.Entry(if (direction == PinDirection.INPUT) "Ereigniseingang" else "Ereignisausgang", {
                    editor.show(TextInputScreen(editor, "Ereignisname", "event", 80) { name -> update { current ->
                        val prefix = if (direction == PinDirection.INPUT) "in" else "out"
                        val id = "event.$prefix.${name.replace(Regex("[^A-Za-z0-9_]"), "_")}.${current.events.size}"
                        current.copy(events = current.events + FunctionEvent(id, name, name, direction, manual = true))
                    } })
                })
            }
        }
        button("${card.events.count { it.enabled }} aktiv", 124, eventY, (width - 196).coerceAtLeast(35)) { }.active = false
        button("<", width - 64, eventY, 25) { page--; init() }.active = page > 0
        button(">", width - 35, eventY, 27) { page++; init() }.active = (page + 1) * visible < rows.size
        footer()
    }
}

internal class ProjectIssuesScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Projektprüfung: Lua / Graph / Metadaten") {
    private var page = 0
    override fun init() {
        clearWidgets()
        val project = editor.session.draft ?: return
        val registry = NodeTypeRegistry(functionCards = project.files.documents.flatMap { it.functionCards })
        val issues = project.files.documents.flatMap { ProjectDocuments.issues(it, registry) }
        val rows = ((height - 85) / 24).coerceAtLeast(1)
        page = page.coerceIn(0, (issues.size - 1).coerceAtLeast(0) / rows)
        issues.drop(page * rows).take(rows).forEachIndexed { i, issue ->
            val path = project.files.documents.single { it.id == issue.documentId }.path
            button("${issue.kind} / $path: ${issue.message}", 8, 33 + i * 24, width - 16) {
                editor.session.selectedDocument = issue.documentId; editor.session.selectedNode = issue.nodeId
                val document = project.files.documents.single { it.id == issue.documentId }
                editor.session.selectedFunction = document.functionCards.firstOrNull { card -> card.graph.nodes.any { it.id == issue.nodeId } }?.id
                editor.session.definitionOverview = false
                editor.session.hierarchyOverview = false
                editor.session.selectedGroup = project.files.documentGroups[issue.documentId]
                editor.switchWorkspace(if (issue.kind == ProjectIssue.Kind.LUA) Workspace.LUA else Workspace.GRAPH)
                if (issue.kind != ProjectIssue.Kind.LUA && issue.nodeId != null) editor.inspectSelection()
            }
        }
        if (issues.isEmpty()) feedback = "Keine Lua-, Graph- oder Zuordnungsfehler gefunden"
        button("<", 8, height - 55, 25) { page--; init() }.active = page > 0
        button(">", 37, height - 55, 25) { page++; init() }.active = (page + 1) * rows < issues.size
        footer()
    }
}

internal class ProjectVersionsScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Feste Projektversionen") {
    private var page = 0
    override fun init() {
        clearWidgets()
        val project = editor.session.draft ?: return
        val versions = project.versions.reversed()
        val rows = ((height - 72) / 24).coerceAtLeast(1)
        page = page.coerceIn(0, (versions.size - 1).coerceAtLeast(0) / rows)
        versions.drop(page * rows).take(rows).forEachIndexed { i, version ->
            button(version.name, 8, 33 + i * 24, width - 190) {
                editor.show(ProjectTextScreen(editor, "Version: ${version.name}", version.files.documents.joinToString("\n\n") { "-- ${it.path}\n${it.source}" }))
            }
            button("Vergleich", width - 178, 33 + i * 24, 78) {
                editor.show(ProjectTextScreen(editor, "Arbeitsstand gegenüber ${version.name}", ProjectOperations.compare(project.files, version.files)))
            }
            button("Laden", width - 96, 33 + i * 24, 88) {
                editor.show(ProjectRestoreScreen(editor, version.id))
            }
        }
        if (versions.isEmpty()) feedback = "Noch keine benannten Versionen."
        button("Version anlegen", 146, height - 27, (width - 154).coerceAtMost(130), primary = true) {
            editor.show(TextInputScreen(editor, "Version benennen", "", 120, apply = { name -> editor.save(name) }))
        }.active = editor.session.pending == null && !editor.session.conflict
        button("<", 84, height - 27, 25) { page--; init() }.active = page > 0
        button(">", 113, height - 27, 25) { page++; init() }.active = (page + 1) * rows < versions.size
        footer()
    }
}

internal class ProjectTextScreen(editor: EditorScreen, title: String, private val text: String) : ProjectSubScreen(editor, title) {
    override fun init() {
        clearWidgets()
        addRenderableWidget(object : net.minecraft.client.gui.components.MultiLineEditBox(font, 8, 32, width - 16, height - 72, Component.empty(), title) {
            override fun keyPressed(key: Int, scan: Int, modifiers: Int): Boolean = if (hasControlDown() && key == org.lwjgl.glfw.GLFW.GLFW_KEY_C) super.keyPressed(key, scan, modifiers) else false
            override fun charTyped(char: Char, modifiers: Int) = false
        }.also { it.setCharacterLimit(Int.MAX_VALUE); it.value = text })
        footer()
    }
}

internal class ProjectRestoreScreen(editor: EditorScreen, private val id: UUID) : ProjectSubScreen(editor, "Version als Arbeitsstand laden") {
    override fun init() {
        clearWidgets()
        button("Aktuellen Entwurf ersetzen", 8, 56, 190) {
            editor.session.edit(ProjectOperations.restore(requireNotNull(editor.session.draft), id))
            editor.session.selectedDocument = editor.session.draft!!.files.entrypoint
            editor.session.selectedNode = null
            editor.session.selectedFunction = null; editor.session.definitionOverview = false
            editor.session.hierarchyOverview = false; editor.session.selectedGroup = null
            editor.session.message = "Version als Entwurf geladen; noch nicht gespeichert."
            onClose()
        }
        button("Vergleich ansehen", 8, 82, 190) {
            val project = requireNotNull(editor.session.draft)
            editor.show(ProjectTextScreen(editor, "Vergleich vor Wiederherstellung", ProjectOperations.compare(project.files, project.versions.single { it.id == id }.files)))
        }
        footer()
    }
    override fun renderDetails(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        g.drawString(font, EditorTheme.text(font, "Version als lokalen Entwurf laden.", width - 16), 8, 38, EditorTheme.WARNING, false)
    }
}

internal class ProjectConflictScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Konflikt: Serverstand und lokaler Entwurf") {
    override fun init() {
        clearWidgets()
        button("Änderungen vergleichen", 8, 38, 230) {
            val local = requireNotNull(editor.session.draft); val remote = requireNotNull(editor.session.remote)
            editor.show(ProjectTextScreen(editor, "Lokaler Entwurf gegenüber Server", ProjectOperations.compare(local.files, remote.files)))
        }
        button("Entwurf auf Serverrevision anwenden", 8, 65, 230) { editor.session.rebaseExplicitly(); onClose() }
        button("Entwurf verwerfen / Server übernehmen", 8, 92, 230) { editor.session.useServerExplicitly(); onClose() }
        footer()
    }
}
