package dev.teutonstudio.ccvisual.client

import com.google.gson.JsonPrimitive
import dev.teutonstudio.ccvisual.graph.*
import dev.teutonstudio.ccvisual.graphpack.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import java.nio.file.Path
import java.util.IdentityHashMap
import java.util.UUID

internal class GraphPackImportScreen(editor: EditorScreen) : ProjectSubScreen(editor, "Graphpaket importieren") {
    private var selected: GraphPack? = null
    private var file: EditBox? = null

    override fun init() {
        val retained = file?.value.orEmpty()
        clearWidgets()
        file = addRenderableWidget(EditBox(font, 8, 39, width - 16, 20, Component.literal("Pfad zur .graphpack-Datei"))).also {
            it.setMaxLength(4096)
            it.value = retained
            it.setHint(Component.literal("Dateipfad oder Datei hier ablegen"))
        }
        button("Datei prüfen", 8, 65, 110) {
            load(runCatching { Path.of(requireNotNull(file).value) })
        }
        button("Als Entwurf übernehmen", 124, 65, (width - 132).coerceIn(80, 175)) {
            val pack = selected ?: return@button
            val draft = requireNotNull(editor.session.draft)
            editor.session.edit(pack.importInto(draft))
            editor.switchWorkspace(Workspace.PACKAGE, reset = true)
        }.active = selected != null
        footer()
    }

    override fun onFilesDrop(paths: List<Path>) {
        if (paths.size != 1) { feedback = "Eine einzelne .graphpack-Datei ablegen."; return }
        val path = paths.single()
        file?.value = path.toString()
        load(Result.success(path))
    }

    private fun load(path: Result<Path>) {
        val loaded = path.mapCatching { location ->
            require(location.fileName?.toString()?.endsWith(".graphpack", ignoreCase = true) == true) { "Eine .graphpack-Datei auswählen" }
            GraphPack.read(location).also { it.graphCard(it.root) }
        }
        selected = loaded.getOrNull()
        feedback = loaded.exceptionOrNull()?.message ?: "Graphpaket geladen"
        init()
    }

    override fun renderDetails(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        val pack = selected ?: return
        val mods = net.neoforged.fml.ModList.get()
        val missing = pack.requirements.filterNot { requirement ->
            val id = requirement.substringBefore('@')
            val version = requirement.substringAfter('@', "")
            val installed = mods.getModContainerById(id).orElse(null)
            installed != null && (version.isEmpty() || installed.modInfo.version.toString() == version)
        }
        val details = buildString {
            append("${pack.name} · ${pack.cards.size} Karten\nEinstieg: ${pack.entrypoint}")
            if (pack.startMode == "display-handler") append("\nStartart: An Display binden")
            if (pack.requirements.isNotEmpty()) append("\nErweiterungen: ${pack.requirements.joinToString()}")
            if (missing.isNotEmpty()) append("\nLokal fehlen: ${missing.joinToString()}")
        }
        g.drawWordWrap(font, Component.literal(details), 8, 93, width - 16, EditorTheme.TEXT)
    }
}

internal class GraphPackScreen(editor: EditorScreen) : ProjectSubScreen(editor, "GraphStudio-Karten") {
    private var selectedCard: String? = null
    private data class View(val transform: dev.teutonstudio.ccvisual.graph.GraphViewportTransform, val width: Int, val height: Int, val selected: Set<UUID>)
    private val views = mutableMapOf<String, View>()
    private val trail = ArrayDeque<String>()
    private var canvas: NodeGraphCanvas? = null
    private var pendingCard: PackCard? = null
    private var node: String? = null
    private var rebuild = false
    private val pack get() = editor.session.draft?.files?.graphPack
    override val showHeading = false
    override val capturesPointer get() = super.capturesPointer || canvas?.isInteracting == true
    override val menuOpen get() = super.menuOpen || canvas?.isMenuOpen == true

    override fun init() {
        rememberView()
        canvas?.dispose()
        canvas = null
        clearWidgets()
        val pack = pack ?: return
        val cardId = selectedCard?.takeIf(pack.cards::containsKey) ?: pack.root
        selectedCard = cardId
        val card = runCatching { pack.graphCard(cardId) }.getOrElse {
            feedback = it.message ?: "Karte konnte nicht geöffnet werden"
            footer()
            return
        }
        dropdown(pack.cards.getValue(cardId).name, 8, 2, width - 106, searchable = true) {
            pack.cards.values.map { entry ->
                EditorMenu.Entry(entry.name, action = { open(entry.id) }, selected = entry.id == cardId)
            }
        }
        button("Import …", width - 92, 2, 84) { editor.show(GraphPackImportScreen(editor)) }
        val projection = PackCanvas(card)
        canvas = NodeGraphCanvas(bounds.x + 8, bounds.y + 27, width - 16, (height - 58).coerceAtLeast(32), projection.graph, projection.registry,
            onGraphChanged = { graph -> pendingCard = projection.apply(graph) },
            allowInsert = false, allowDelete = false, canConnectData = projection::compatible, validateSemantics = false,
        ).also { view ->
            view.selectedNodeId = node?.let(projection.ids::get)
            view.onNodeSelected = { id -> node = projection.names[id] }
            view.onNodeActivated = { id ->
                val item = projection.names[id]?.let(card.index::get)
                if (item?.reference != null) open(item.reference) else showValues(card, item)
            }
            view.onNodeInspect = { id -> showValues(card, projection.names[id]?.let(card.index::get)) }
            val saved = views[cardId]
            if (saved == null) view.zoomToFit() else {
                val (w, h) = view.viewportSize()
                view.restoreViewport(saved.transform.copy(panX = saved.transform.panX + (w - saved.width) / 2.0,
                    panY = saved.transform.panY + (h - saved.height) / 2.0))
                view.restoreSelection(saved.selected)
            }
            node = projection.names[view.selectedNodeId]
            addPlacedWidget(view)
        }
        button("Knoten bearbeiten", 8, height - 28, 110) { inspectSelected() }
        button("Prüfen", 124, height - 28, 64) { checkPackage() }
        button("↑ Karte", 194, height - 28, 64) { if (trail.isNotEmpty()) open(trail.removeLast(), remember = false) }.active = trail.isNotEmpty()
    }

    internal fun inspectSelected() {
        val id = selectedCard ?: return
        if (node == null) { feedback = "Knoten auswählen"; return }
        editor.attempt {
            val current = pendingCard ?: pack?.graphCard(id) ?: return@attempt
            showValues(current, current.index[node])
        }
    }

    internal fun checkPackage() {
        flushCard()
        feedback = runCatching {
            dev.teutonstudio.ccvisual.runtime.ProjectBundle.create(requireNotNull(editor.session.draft))
            "Lua-Paket ist gültig"
        }.getOrElse { it.message ?: "Lua-Paket ist ungültig" }
    }

    private fun showValues(card: PackCard, item: PackNode?) {
        if (item == null) return
        flushCard()
        editor.show(PackNodeScreen(editor, card.id, item.id))
    }

    private fun rememberView() {
        val view = canvas ?: return
        val id = selectedCard ?: return
        val (w, h) = view.viewportSize()
        views[id] = View(view.viewport(), w, h, view.selectedNodeIds)
    }

    private fun open(id: String, remember: Boolean = true) {
        if (id == selectedCard) return
        flushCard()
        rememberView()
        canvas?.dispose()
        canvas = null
        if (remember) selectedCard?.let(trail::addLast)
        selectedCard = id
        node = null
        rebuild = true
    }

    override fun flushEdits() = flushCard()
    internal fun fit() { canvas?.zoomToFit() }

    private fun flushCard() {
        val card = pendingCard ?: return
        pendingCard = null
        val draft = editor.session.draft ?: return
        val existing = draft.files.graphPack ?: return
        runCatching { existing.withCard(card) }.onSuccess { next ->
            editor.session.edit(draft.copy(files = draft.files.copy(graphPack = next)))
        }.onFailure { feedback = it.message ?: "Karte konnte nicht übernommen werden" }
    }

    override fun tick() {
        if (canvas?.isInteracting != true) {
            flushCard()
            if (rebuild) { rebuild = false; init() }
        }
    }

    override fun keyPressed(key: Int, scan: Int, modifiers: Int): Boolean {
        if (canvas?.isMenuOpen == true) return canvas!!.keyPressed(key, scan, modifiers)
        if (!menuOpen && key == GLFW.GLFW_KEY_F && !hasControlDown()) { fit(); return true }
        return super.keyPressed(key, scan, modifiers)
    }

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean =
        if (canvas?.isMenuOpen == true) canvas!!.mouseClicked(mx, my, button) else super.mouseClicked(mx, my, button)

    override fun mouseMoved(mx: Double, my: Double) { canvas?.mouseMoved(mx, my) }
    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean =
        if (canvas?.ownsPointer(button) == true) canvas!!.mouseDragged(mx, my, button, dx, dy)
        else super.mouseDragged(mx, my, button, dx, dy)
    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        val view = canvas
        if (view?.ownsPointer(button) != true) return super.mouseReleased(mx, my, button)
        if (button == 0) isDragging = false
        return view.mouseReleased(mx, my, button)
    }
    override fun charTyped(char: Char, modifiers: Int): Boolean =
        if (canvas?.isMenuOpen == true) canvas!!.charTyped(char, modifiers) else super.charTyped(char, modifiers)

    override fun renderMenus(g: GuiGraphics, mx: Int, my: Int) {
        canvas?.renderMenus(g, mx, my)
        super.renderMenus(g, mx, my)
    }

    override fun removed() { flushCard(); rememberView(); canvas?.dispose(); canvas = null; super.removed() }
}

private class PackNodeScreen(
    editor: EditorScreen, private val cardId: String, private val nodeId: String,
) : ProjectSubScreen(editor, "GraphStudio-Knoten bearbeiten") {
    override fun init() {
        clearWidgets()
        val card = requireNotNull(editor.session.draft?.files?.graphPack).graphCard(cardId)
        val node = card.index.getValue(nodeId)
        val pieces = node.params.getAsJsonArray("pieces")
        val variables = buildList {
            if (node.params.get("value")?.isJsonPrimitive == true) add("value" to "Wert")
            if (node.params.get("staticValue")?.isJsonPrimitive == true && node.inputs.none { it.source != null }) add("staticValue" to "Statischer Wert")
            node.inputs.filter { it.source == null && it.type in editableTypes }.forEach { add(it.id to it.label) }
            pieces?.forEachIndexed { index, _ -> add("piece.$index" to "Lua-Text ${index + 1}") }
        }.distinctBy { it.first }
        if (variables.isNotEmpty()) dropdown("Feld auswählen", 8, 35, width - 16, searchable = true) {
            variables.map { (key, label) ->
                EditorMenu.Entry(label, action = { edit(node, key, label) })
            }
        } else feedback = "Verbindungen und Position auf der Graphkarte bearbeiten."
        footer()
    }

    private fun edit(node: PackNode, key: String, label: String) {
        val part = key.removePrefix("piece.").toIntOrNull()?.takeIf { key.startsWith("piece.") }
        val port = node.inputs.firstOrNull { it.id == key }
        val old = if (part != null) node.params.array("pieces")[part].asJsonPrimitive
            else node.params.get(key)?.takeUnless { it.isJsonNull } ?: port?.default
        val type = port?.type ?: when {
            old?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive?.isBoolean == true -> "BOOLEAN"
            old?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive?.isNumber == true -> "NUMBER"
            else -> "STRING"
        }
        editor.show(TextInputScreen(editor, label, old?.let { if (it.isJsonPrimitive) it.asString else it.toString() }.orEmpty(), multiline = part != null) { value ->
            val draft = requireNotNull(editor.session.draft)
            val pack = requireNotNull(draft.files.graphPack)
            val current = pack.graphCard(cardId)
            val existing = current.index.getValue(nodeId)
            val params = existing.params.deepCopy()
            val replacement = when {
                port?.optional == true && value.isBlank() -> com.google.gson.JsonNull.INSTANCE
                type == "TABLE" -> com.google.gson.JsonParser.parseString(value).also { require(it.isJsonObject || it.isJsonArray) { "JSON-Tabelle erwartet" } }
                type == "STRING|INT" || type == "INT|STRING" -> value.toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(value)
                type == "BOOLEAN" -> JsonPrimitive(requireNotNull(value.toBooleanStrictOrNull()) { "true oder false eingeben" })
                type == "INT" || type == "COUNT" -> JsonPrimitive(requireNotNull(value.toIntOrNull()?.takeIf { type != "COUNT" || it >= 0 }) { "Gültige Ganzzahl eingeben" })
                type == "NUMBER" -> JsonPrimitive(requireNotNull(value.toDoubleOrNull()?.takeIf { it.isFinite() }) { "Endliche Zahl eingeben" })
                else -> JsonPrimitive(value)
            }
            if (part == null) params.add(key, replacement) else params.array("pieces").set(part, replacement)
            val edited = current.copy(nodes = current.nodes.map { if (it.id == nodeId) it.copy(params = params) else it })
            editor.session.edit(draft.copy(files = draft.files.copy(graphPack = pack.withCard(edited))))
        })
    }

    private companion object { val editableTypes = setOf("BOOLEAN", "INT", "COUNT", "NUMBER", "STRING", "VALUE", "ANY") }
}

private class PackCanvas(private val card: PackCard) {
    val ids = card.nodes.associate { node -> node.id to UUID.nameUUIDFromBytes("${card.id}:\u0000${node.id}".encodeToByteArray()) }
    val names = ids.entries.associate { (name, id) -> id to name }
    private val pinTypes = IdentityHashMap<DataPin, String>()
    private val sourceKinds = IdentityHashMap<DataPin, String>()
    private fun pin(id: String, label: String, type: String, direction: PinDirection) = DataPin(id, label, direction, when (type) {
        "INT", "COUNT" -> DataType.INTEGER
        "BOOLEAN" -> DataType.BOOLEAN
        "NUMBER" -> DataType.NUMBER
        "STRING", "LUA_NAME" -> DataType.STRING
        "POSITION" -> DataType.VECTOR
        "TABLE" -> DataType.TABLE
        else -> DataType.ANY
    }).also { pinTypes[it] = type }

    private val definitions = card.nodes.associate { item ->
        val id = ids.getValue(item.id)
        id to NodeTypeDefinition(NodeTypeId("graphstudio.$id"), item.label, "GraphStudio", buildList {
            item.output?.let { add(pin("value", it, it, PinDirection.OUTPUT).also { output -> sourceKinds[output] = item.kind }) }
            item.inputs.forEach { add(pin(it.id, it.label, it.type, PinDirection.INPUT)) }
        }, "")
    }
    val registry = NodeTypeRegistry(definitions.values)
    val graph = NodeGraph(card.nodes.map { item ->
        val id = ids.getValue(item.id)
        Node(id, definitions.getValue(id).id, item.position, item.reference?.let { mapOf("cardId" to it) }.orEmpty())
    }, dataConnections = card.nodes.flatMap { item ->
        item.inputs.mapNotNull { port ->
            val source = ids[port.source] ?: return@mapNotNull null
            DataEdge(PinRef(source, "value"), PinRef(ids.getValue(item.id), port.id))
        }
    })
    fun compatible(from: DataPin, to: DataPin) = compatiblePackPorts(pinTypes.getValue(from), pinTypes.getValue(to), sourceKinds[from])

    fun apply(graph: NodeGraph): PackCard {
        val inputs = graph.dataConnections.associate { it.to to names.getValue(it.from.nodeId) }
        val nodes = graph.nodes.associateBy { it.id }
        val updated = card.nodes.map { item ->
            val id = ids.getValue(item.id)
            item.copy(position = nodes.getValue(id).position,
                inputs = item.inputs.map { port -> port.copy(source = inputs[PinRef(id, port.id)]) })
        }
        val result = updated.firstOrNull { it.kind == "RESULT" && it.inputs.any { port -> port.id == "resultSource" } }
        return card.copy(root = if (result != null) result.inputs.single { it.id == "resultSource" }.source else card.root,
            nodes = updated)
    }
}
