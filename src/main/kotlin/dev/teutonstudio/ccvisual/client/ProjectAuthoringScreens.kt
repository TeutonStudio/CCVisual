package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.project.*
import dev.teutonstudio.ccvisual.network.GraphNetwork
import dev.teutonstudio.ccvisual.network.TransferResponsePayload
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import java.util.UUID
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Checkbox
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component

internal class ProjectStarterScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Aus Vorlage hinzufügen") {
    private var selected = ProjectAuthoring.starters.first()
    private var path: EditBox? = null
    private var entrypoint: Checkbox? = null
    private var fieldsTop = 0
    override fun init() {
        val previousPath = path?.value ?: "examples/${selected.id}.lua"
        val previousEntry = entrypoint?.selected() ?: true
        clearWidgets()
        fun select(starter: ProjectAuthoring.Starter) {
            val suggested = "examples/" + selected.id + ".lua"
            val wasSuggested = path?.value == suggested
            selected = starter
            if (wasSuggested) path?.value = "examples/" + starter.id + ".lua"
            init()
        }
        val compact = height < 34 + ProjectAuthoring.starters.size * 23 + 100
        if (compact) dropdown(selected.title, 8, 29, width - 16, searchable = true) {
            ProjectAuthoring.starters.map { starter -> EditorMenu.Entry(starter.title, { select(starter) }, selected = starter.id == selected.id) }
        } else ProjectAuthoring.starters.forEachIndexed { i, starter ->
            button(starter.title, 8, 34 + i * 23, width - 16, selected.id == starter.id) { select(starter) }
                .tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(starter.description))
        }
        fieldsTop = if (compact) 52 else 34 + ProjectAuthoring.starters.size * 23
        val y = fieldsTop
        path = addRenderableWidget(EditBox(font, 8, y + 15, width - 16, 20, Component.literal("Neue Lua-Datei"))).also {
            it.setMaxLength(160); it.value = previousPath
        }
        entrypoint = addRenderableWidget(Checkbox.builder(Component.literal("Als Einstiegsskript verwenden"), font)
            .pos(8, y + 41).selected(previousEntry).build())
        button("Hinzufügen", 8, height - 28, 100) {
            val updated = ProjectAuthoring.addStarter(requireNotNull(editor.session.draft), selected.id, requireNotNull(path).value, editor.session.selectedGroup)
            val document = updated.files.documents.single { it.path == path!!.value }
            editor.session.edit(if (entrypoint!!.selected()) updated.copy(files = updated.files.copy(entrypoint = document.id)) else updated)
            editor.selectDocument(document.id)
        }
        button("Abbrechen", 112, height - 28, 90) { onClose() }
    }
    override fun renderDetails(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        val y = fieldsTop
        g.drawString(font, "Neue Lua-Datei (vorhandene Dateien bleiben erhalten)", 8, y + 3, EditorTheme.MUTED, false)
        if (height > y + 115) g.drawWordWrap(font, Component.literal(selected.description), 8, y + 67, width - 16, EditorTheme.TEXT)
    }
}

internal class ProjectFunctionScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Neue visuelle Funktion") {
    private var name: EditBox? = null
    private var parameters: EditBox? = null
    private var returns: EditBox? = null
    private val firstRow get() = if (height < 195) 40 else 48
    private val rowStep get() = if (height < 195) 28 else 42
    override fun init() {
        val retained = listOf(name?.value ?: "meineFunktion", parameters?.value ?: "wert", returns?.value ?: "ergebnis")
        clearWidgets()
        fun field(y: Int, value: String, label: String): EditBox = addRenderableWidget(EditBox(font, 8, y, width - 16, 20, Component.literal(label))).also {
            it.setMaxLength(512); it.value = value
        }
        name = field(firstRow, retained[0], "Funktionsname")
        parameters = field(firstRow + rowStep, retained[1], "Parameter")
        returns = field(firstRow + rowStep * 2, retained[2], "Rückgaben")
        button("Erstellen", 8, height - 28, 100) {
            fun names(text: String): List<String> = if (text.isBlank()) emptyList() else text.split(',').map(String::trim)
            val functionName = name!!.value.trim()
            val updated = ProjectAuthoring.addFunction(requireNotNull(editor.doc()), functionName, names(parameters!!.value), names(returns!!.value))
            editor.edit(updated)
            editor.session.selectedFunction = updated.functionCards.single { it.symbol == functionName && it.parentId == null }.id
            editor.session.selectedNode = null
            editor.session.definitionOverview = false; editor.session.hierarchyOverview = false
            editor.switchWorkspace(Workspace.GRAPH)
        }
        button("Abbrechen", 112, height - 28, 90) { onClose() }
        setInitialFocus(requireNotNull(name))
    }
    override fun renderDetails(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        g.drawString(font, "Name · lokal in ${editor.doc()?.path.orEmpty()}", 8, firstRow - 11, EditorTheme.MUTED, false)
        g.drawString(font, "Parameter · durch Kommas getrennt", 8, firstRow + rowStep - 11, EditorTheme.MUTED, false)
        g.drawString(font, "Rückgaben · durch Kommas getrennt", 8, firstRow + rowStep * 2 - 11, EditorTheme.MUTED, false)
        if (height > 215) g.drawWordWrap(font, Component.literal("Im Funktionsgraphen die Parameter am Karteneingang verwenden und Ergebnisse mit dem Kartenausgang verbinden. Aufrufknoten stehen danach in der Palette."), 8, 164, width - 16, EditorTheme.TEXT)
    }
}

internal class MediaTransferScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Lua übertragen") {
    private var targets = emptyMap<UUID, String>()
    private var selected: UUID? = null
    private var request: UUID? = null
    private var offeredRevision: Int? = null
    private var folder: EditBox? = null
    private var write: net.minecraft.client.gui.components.Button? = null
    private var reload: net.minecraft.client.gui.components.Button? = null

    internal fun receive(response: TransferResponsePayload): Boolean {
        if (response.requestId != request) return false
        request = null
        if (response.targets.contains("entries")) {
            targets = response.targets.getList("entries", Tag.TAG_COMPOUND.toInt()).associate { item ->
                val tag = item as CompoundTag
                tag.getUUID("id") to tag.getString("label")
            }
            selected = targets.keys.singleOrNull()
        } else {
            targets = emptyMap()
            selected = null
            offeredRevision = null
        }
        feedback = if (response.targets.contains("entries") && targets.isEmpty()) "Keine erreichbaren Datendisketten oder CC-Computer." else response.message
        return true
    }

    override fun init() {
        val retained = folder?.value ?: "ccvisual-${editor.session.draft?.id.toString().take(8)}"
        clearWidgets()
        val revision = editor.session.remote?.revision ?: return
        val refreshWidth = (width / 3).coerceIn(95, 155)
        reload = button("Ziele aktualisieren", 8, 32, refreshWidth) {
            request = UUID.randomUUID()
            offeredRevision = revision
            feedback = "Laufwerke und Computer werden gesucht …"
            GraphNetwork.listTargets(editor.blockEntity, requireNotNull(request), revision)
            tick()
        }
        dropdown(targets[selected] ?: "Transferziel wählen", refreshWidth + 12, 32, width - refreshWidth - 20, searchable = true) {
            targets.map { (id, label) -> EditorMenu.Entry(label, action = { selected = id; init() }, selected = id == selected) }
        }.active = targets.isNotEmpty() && request == null
        val writeWidth = (width / 2).coerceIn(120, 194)
        folder = addRenderableWidget(EditBox(font, 8, 59, width - writeWidth - 21, 20, Component.literal("Neues Zielverzeichnis"))).also {
            it.setMaxLength(64)
            it.value = retained
            it.setHint(Component.literal("Neues Zielverzeichnis"))
            it.setResponder { tick() }
        }
        write = button("Revision $revision schreiben", width - writeWidth - 8, 59, writeWidth, primary = true) {
            val id = selected ?: return@button
            val base = requireNotNull(offeredRevision)
            request = UUID.randomUUID()
            feedback = "Lua-Dateien werden geschrieben …"
            GraphNetwork.writeTarget(editor.blockEntity, requireNotNull(request), base, id, requireNotNull(folder).value)
            init()
        }
        button("Lua-Installer kopieren", 8, 91, (width - 20) / 2) {
            runCatching { ProjectInstaller.generate(requireNotNull(editor.session.draft)) }.onSuccess { installer ->
                minecraft?.keyboardHandler?.clipboard = installer
                feedback = "Installer kopiert. Auf einem CC-Computer als install.lua ausführen."
            }.onFailure { feedback = it.message ?: "Lua-Installer konnte nicht erstellt werden" }
        }
        dropdown("Kopieren", (width - 20) / 2 + 12, 91, width - (width - 20) / 2 - 20) {
            listOf(
                EditorMenu.Entry("Aktuelle Lua-Datei", {
                    minecraft?.keyboardHandler?.clipboard = requireNotNull(editor.doc()).source
                    feedback = "Lua-Datei kopiert."
                }, enabled = editor.doc() != null),
                EditorMenu.Entry("Startbefehl", {
                    minecraft?.keyboardHandler?.clipboard = "local p = peripheral.find(\"ccvisual\")\n" +
                        "shell.run(p.getLauncherPath())"
                    feedback = "Startbefehl für einen verbundenen CC-Computer kopiert."
                }),
            )
        }
        tick()
    }

    override fun tick() {
        val project = editor.session
        reload?.active = request == null
        write?.active = selected != null && request == null && offeredRevision == project.remote?.revision &&
            folder?.value?.isNotBlank() == true && !project.dirty && project.pending == null && !project.conflict
    }

    override val status: String
        get() = if (editor.session.dirty && request == null) "Projekt zuerst speichern · Strg+S" else super.status
}
