package dev.teutonstudio.ccvisual.client

import com.lowdragmc.kilagraph.graph.util.KGGraphView
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI
import com.lowdragmc.lowdraglib2.gui.ui.UI
import com.lowdragmc.lowdraglib2.gui.ui.UIElement
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager
import com.lowdragmc.lowdraglib2.gui.ui.Style
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node as KilaNode
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.port.PortCapacity
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.IGraphCommand
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.LayoutCommands
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.WireCommands
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.ModelElement
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.PortElement
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.Capabilities
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel
import dev.teutonstudio.ccvisual.graph.*
import dev.vfyjxf.taffy.style.TaffyPosition
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.network.chat.Component
import net.minecraft.util.Tuple
import org.joml.Vector2f
import org.lwjgl.glfw.GLFW
import java.util.Base64
import java.util.UUID
import kotlin.math.abs

/**
 * KilaGraph is the interactive canvas. Its graph is a disposable projection: the Lua editor's
 * NodeGraph remains the saved document and every native command passes through its validator.
 */
class NodeGraphCanvas(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    var graph: NodeGraph,
    private val registry: NodeTypeRegistry,
    private val onGraphChanged: (NodeGraph) -> Unit,
    private val readOnly: Boolean = false,
    private val allowInsert: Boolean = !readOnly,
    private val allowDelete: Boolean = !readOnly,
    private val allowConnections: Boolean = !readOnly,
    private val canConnectData: ((DataPin, DataPin) -> Boolean)? = null,
    private val validateSemantics: Boolean = true,
) : AbstractWidget(x, y, width, height, Component.literal("KilaGraph · Lua")) {
    private val selection = linkedSetOf<UUID>()
    val selectedNodeIds: Set<UUID> get() = selection.toSet()
    var selectedNodeId: UUID? = null
        set(value) {
            field = value
            if (!readingNativeSelection) {
                selection.clear()
                if (value != null) selection.add(value)
                if (nativeReady) {
                    canvas.clearAllSelected()
                    models[value]?.let { canvas.addSelected(it) }
                }
            }
        }
    var onNodeSelected: ((UUID?) -> Unit)? = null
    var onNodeActivated: ((UUID) -> Unit)? = null
    var onNodeInspect: ((UUID) -> Unit)? = null
    private var loaded = graph
    private var pendingGraph: NodeGraph? = null
    private var pendingAction: (() -> Unit)? = null
    private var reload = false
    private var disposed = false
    private var nativeReady = false
    private var readingNativeSelection = false
    private var lastTick = Long.MIN_VALUE
    private var pendingViewport: GraphViewportTransform? = null
    private var lastClickNode: UUID? = null
    private var lastClickAt = 0L
    private data class PointerPress(val x: Double, val y: Double, val node: UUID?)
    private val pointerButtons = mutableSetOf<Int>()
    private var pointerPress: PointerPress? = null
    private var pointerMoved = false
    val isInteracting get() = pointerButtons.isNotEmpty()
    internal fun ownsPointer(button: Int) = button in pointerButtons
    private var feedback: String? = null
    private val models = linkedMapOf<UUID, NodeModel>()
    private val ids = hashMapOf<NodeModel, UUID>()
    private val menu = EditorMenu()
    private val canvas = object : KGGraphView() {
        override fun initHeaders() {}
        override fun initPanels() {}
        override fun claimsCommand(command: String) = command == CommandEvents.SELECT_ALL
        // loadGraph schedules an automatic fit on the next native tick. The enclosing
        // editor restores the user's viewport and handles explicit fitting itself.
        override fun fitGraphChildren(padding: Float) {}
        override fun moveElementTop(element: ModelElement) {
            val layer = getLayer(element.layerName) ?: return
            if (layer.hasChild(element) && layer.children.lastOrNull() !== element) {
                // GraphView's default remove/add unregisters the selected node and erases its
                // measured bounds until the next render. Reorder in place so the release and
                // a fast second click still hit the same card, including in an embedded screen.
                layer.reorderChildren(layer.children.filterNot { it === element } + element)
            }
        }
        override fun createMenu(mouseX: Float, mouseY: Float): TreeBuilder.Menu {
            val entries = TreeBuilder.Menu.start()
            if (!readOnly && allowInsert) {
                val point = graphPoint(mouseX.toDouble(), mouseY.toDouble())
                entries.leaf(Component.literal("Knoten suchen …")) {
                    pendingAction = { openInsertMenu(point, mouseX.toInt(), mouseY.toInt()) }
                }
                entries.branch(Component.literal("Knoten hinzufügen")) { branch ->
                    this@NodeGraphCanvas.registry.creatable().groupBy { it.category }.forEach { (category, definitions) ->
                        branch.branch(Component.literal(category)) { group ->
                            definitions.forEach { definition ->
                                group.leaf(Component.literal(definition.title)) {
                                    pendingAction = { addNode(definition, point) }
                                }
                            }
                        }
                    }
                }
            }
            if (selectedNodeId != null) {
                entries.leaf(Component.literal("Knoten bearbeiten")) { pendingAction = { inspectSelected() } }
                if (canOpenSelected()) entries.leaf(Component.literal("Karte öffnen")) {
                    pendingAction = { selectedNodeId?.let { onNodeActivated?.invoke(it) } }
                }
                if (!readOnly && allowInsert) {
                    entries.leaf(Component.literal("Auswahl kopieren · Strg+C")) { pendingAction = { copySelected() } }
                    entries.leaf(Component.literal("Auswahl duplizieren · Strg+D")) { pendingAction = { duplicateSelected() } }
                }
            }
            if (!readOnly && allowInsert && clipboard != null) entries.leaf(Component.literal("Einfügen · Strg+V")) {
                pendingAction = { pasteClipboard() }
            }
            entries.leaf(Component.literal("Einpassen")) { zoomToFit() }
            if (!readOnly && allowDelete && getSelected().any { it is NodeModel || it is WireModel }) {
                entries.leaf(Component.literal("Auswahl löschen")) { deleteSelectedElements() }
            }
            return entries
        }
    }
    private val root = UIElement()
    private val ui: ModularUI
    val isMenuOpen get() = menu.isOpen || nativeReady && canvas.isMenuOpen

    init {
        canvas.layout {
            it.positionType(TaffyPosition.ABSOLUTE).left(x.toFloat()).top(y.toFloat())
                .width(graphWidth().toFloat()).height(height.toFloat())
        }
        canvas.graphView.graphViewStyle {
            it.lodEnabled(false).minScale(MIN_ZOOM.toFloat()).maxScale(MAX_ZOOM.toFloat())
                .gridSize(24f).gridLineWidth(1f).gridLineColor(0xff242424.toInt()).gridAccentColor(0xff343434.toInt())
        }
        Style.importantPipeline(canvas.style) { it.backgroundTexture(ColorRectTexture(EditorTheme.BACKGROUND)) }
        Style.importantPipeline(canvas.graphView.style) { it.backgroundTexture(ColorRectTexture(EditorTheme.BACKGROUND)) }
        canvas.header.setDisplay(false)
        canvas.blackboard.setDisplay(false)
        canvas.inspector.setDisplay(false)
        canvas.preview.setDisplay(false)
        root.layout { it.widthPercent(100f).heightPercent(100f) }
        root.addChild(canvas)
        ui = ModularUI(UI.of(root, StylesheetManager.MODERN), Minecraft.getInstance().player)
        canvas.addCommandListener { command, _, _ ->
            pendingGraph = snapshot(layoutOnly = command is GraphCommands.MoveElementsCommand || command is LayoutCommands.AutoLayoutCommand)
        }
        canvas.setReadOnly(readOnly)
        load(graph)
        ui.setScreenAndInit(requireNotNull(Minecraft.getInstance().screen))
        nativeReady = true
    }

    private class ViewNode(private val title: String, private val pins: List<Pin>, private val cardWidth: Float) : KilaNode() {
        override fun getDisplayName() = Component.literal(title)
        override fun getNodeWidth() = cardWidth
        override fun onDefinePorts(context: IPortDefinitionContext) {
            pins.forEach { pin ->
                val tooltip = Tooltips.of(Component.literal("${pin.title} · ${pinTypeName(pin)}"))
                if (pin.direction == PinDirection.INPUT) context.addInputPort(nativePinId(pin.id), typeHandle(pin))
                    .withDisplayName(Component.literal(pin.title)).withTooltips(tooltip)
                    .withoutConfigurator().withoutSerialization().build()
                else context.addOutputPort(nativePinId(pin.id), typeHandle(pin))
                    .withDisplayName(Component.literal(pin.title)).withTooltips(tooltip).build()
            }
        }
    }

    private inner class ViewGraph : Graph() {
        override fun createGraphModel(): CustomGraphModelImpl = object : CustomGraphModelImpl(this) {
            override fun canAssignTo(destination: PortModel, source: PortModel): Boolean {
                if (!allowConnections || readOnly) return false
                val from = domainPin(source) ?: return false
                val to = domainPin(destination) ?: return false
                return when {
                    from is ExecPin && to is ExecPin -> from.kind == to.kind
                    from is DataPin && to is DataPin -> canConnectData?.invoke(from, to) ?: GraphValidator.compatible(from, to)
                    else -> false
                }
            }
        }
        override fun getSupportNodes(): List<Class<out KilaNode>> = emptyList()
        override fun getSupportTypes(): List<TypeHandle> = listOf(CONTROL_HANDLE, EVENT_HANDLE) + DATA_HANDLES.values
        override fun getLibrarySupportTypes(): List<TypeHandle> = emptyList()
        override fun canExecuteCommand(command: IGraphCommand): Boolean = !readOnly && when (command) {
            is GraphCommands.MoveElementsCommand, is LayoutCommands.AutoLayoutCommand -> true
            is WireCommands.CreateWireCommand -> allowConnections
            is GraphCommands.DeleteElementsCommand -> command.elementsToDelete.all {
                when (it) {
                    is WireModel -> allowConnections
                    is NodeModel -> allowDelete
                    else -> false
                }
            }
            else -> false
        }
    }

    private fun load(value: NodeGraph) {
        loaded = value
        models.clear()
        ids.clear()
        val view = ViewGraph()
        value.nodes.forEach { node ->
            val definition = registry.resolve(node)
            val title = definition?.title ?: node.type.value
            val caption = nodeSummary(node)?.takeIf { it.isNotBlank() }?.let { "$title · $it" } ?: title
            val pins = definition?.pins.orEmpty()
            val model = view.graphModel.createNodeModel(ViewNode(caption, pins, nodeWidth(node).toFloat()),
                Vector2f(node.position.x.toFloat(), node.position.y.toFloat()))
            model.clearCapabilities()
            model.setCapability(Capabilities.SELECTABLE, true)
            model.setCapability(Capabilities.MOVABLE, !readOnly)
            model.setCapability(Capabilities.DELETABLE, !readOnly && allowDelete)
            // Lua control flow is sequential, while event and data outputs can fan out.
            pins.forEach { pin ->
                val portId = nativePinId(pin.id)
                val port = if (pin.direction == PinDirection.INPUT) model.inputsById[portId] else model.outputsById[portId]
                port?.portCapacity = when {
                    pin is ExecPin && pin.kind == FlowKind.CONTROL -> PortCapacity.SINGLE
                    pin.direction == PinDirection.INPUT && pin is DataPin -> PortCapacity.SINGLE
                    else -> PortCapacity.MULTIPLE
                }
            }
            models[node.id] = model
            ids[model] = node.id
        }
        fun connect(from: PinRef, to: PinRef) {
            val output = models[from.nodeId]?.outputsById?.get(nativePinId(from.pinId))
            val input = models[to.nodeId]?.inputsById?.get(nativePinId(to.pinId))
            if (output != null && input != null) view.graphModel.createWire(input, output)
        }
        value.execConnections.forEach { connect(it.from, it.to) }
        value.dataConnections.forEach { connect(it.from, it.to) }
        canvas.loadGraph(view)
        models.values.forEach { model ->
            (canvas.getModelElement(model) as? NodeElement)?.let { element ->
                Style.importantPipeline(element.style) { it.backgroundTexture(ColorRectTexture(EditorTheme.PANEL)) }
                element.nodeStyle.focusOverlay(ColorBorderTexture(1, EditorTheme.ACCENT))
                element.nodeTittle?.let { title ->
                    Style.importantPipeline(title.style) { it.backgroundTexture(ColorRectTexture(EditorTheme.SELECTED)) }
                    title.colorLine.setDisplay(false)
                }
                tintText(element)
            }
        }
        canvas.blackboard.setDisplay(false)
        canvas.inspector.setDisplay(false)
        canvas.preview.setDisplay(false)
        selection.retainAll(models.keys)
        selection.forEach { id -> models[id]?.let { canvas.addSelected(it) } }
        loaded = value
    }

    private fun tintText(element: UIElement) {
        if (element is TextElement) {
            Style.importantPipeline(element.textStyle) { it.textColor(EditorTheme.TEXT).textShadow(false) }
        }
        element.children.forEach(::tintText)
    }

    private fun domainPin(port: PortModel): Pin? {
        val id = ids[port.nodeModel] ?: return null
        val node = loaded.nodes.find { it.id == id } ?: return null
        val pinId = luaPinId(port.portId) ?: return null
        return registry.resolve(node)?.pins?.find { it.id == pinId }
    }

    private fun snapshot(layoutOnly: Boolean = false): NodeGraph {
        val native = canvas.graph?.graphModel ?: return loaded
        // The native model may still contain deletion tombstones until the next update.
        val remaining = native.nodeModels.filterNotNull().toSet()
        val nodes = loaded.nodes.mapNotNull { node -> models[node.id]?.takeIf { it in remaining }?.let { model ->
            node.copy(position = Vec2(model.position.x.toDouble(), model.position.y.toDouble()))
        } }
        // Missing sockets cannot be projected as native wires. Moving a broken graph
        // must retain those connections for later repair as well.
        if (layoutOnly) return loaded.copy(nodes = nodes)
        val exec = mutableListOf<ExecEdge>()
        val data = mutableListOf<DataEdge>()
        native.wireModels.filterNotNull().forEach { wire ->
            val fromPort = wire.fromPort ?: return@forEach
            val toPort = wire.toPort ?: return@forEach
            val fromId = ids[fromPort.nodeModel] ?: return@forEach
            val toId = ids[toPort.nodeModel] ?: return@forEach
            val fromPin = domainPin(fromPort) ?: return@forEach
            val toPin = domainPin(toPort) ?: return@forEach
            val from = PinRef(fromId, fromPin.id)
            val to = PinRef(toId, toPin.id)
            if (fromPin is ExecPin) exec.add(ExecEdge(from, to)) else data.add(DataEdge(from, to))
        }
        return NodeGraph(nodes, exec.distinct(), data.distinct())
    }

    private fun afterInput() {
        val nativeSelection = canvas.getSelected().mapNotNullTo(linkedSetOf()) { ids[it] }
        selection.clear()
        selection.addAll(nativeSelection)
        val selected = selectedNodeId?.takeIf { it in nativeSelection } ?: nativeSelection.firstOrNull()
        if (selected != selectedNodeId) {
            readingNativeSelection = true
            selectedNodeId = selected
            readingNativeSelection = false
            onNodeSelected?.invoke(selected)
        }
        val next = pendingGraph
        pendingGraph = null
        if (next != null && next != loaded) {
            if (changeGraph(next)) {
                // The native command already updated its models. Replacing them here
                // loses pointer capture and schedules another viewport fit.
                loaded = next
                reload = graph != next
            } else reload = true
        }
        val action = pendingAction
        pendingAction = null
        action?.invoke()
    }

    private fun changeGraph(next: NodeGraph): Boolean {
        val previous = graph
        return try {
            require(GraphValidator.isSafeToStore(next)) { "Graph überschreitet Speicherlimits" }
            graph = next
            onGraphChanged(next)
            feedback = if (validateSemantics) GraphValidator.problems(graph, registry).firstOrNull()?.message else null
            true
        } catch (e: IllegalArgumentException) {
            graph = previous
            feedback = e.message ?: "Änderung nicht möglich"
            false
        }
    }

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        if (disposed) return
        if (!isInteracting && (reload || graph != loaded)) {
            val navigation = pendingViewport ?: viewport()
            load(graph)
            pendingViewport = navigation
            reload = false
        }
        val tick = Minecraft.getInstance().level?.gameTime ?: System.nanoTime() / 50_000_000L
        if (tick != lastTick) { ui.tick(); lastTick = tick }
        pendingViewport?.let { applyViewport(it); pendingViewport = null }
        clampNativeMenus()
        ui.widget.render(g, mouseX, mouseY, partialTick)
        val font = Minecraft.getInstance().font
        feedback?.let {
            g.fill(x, y + height - 18, x + width, y + height, EditorTheme.BACKGROUND)
            g.drawString(font, EditorTheme.text(font, it, width - 12), x + 6, y + height - 12, EditorTheme.WARNING, false)
        }
        renderMenus(g, mouseX, mouseY)
    }

    private fun clampNativeMenus() {
        val window = Minecraft.getInstance().window
        root.children.filterIsInstance<Menu<*, *>>().forEach { popup ->
            if (popup.sizeWidth <= 0 || popup.sizeHeight <= 0) return@forEach
            val px = popup.positionX
            val py = popup.positionY
            val boundedX = px.coerceIn(2f, (window.guiScaledWidth - popup.sizeWidth - 2).coerceAtLeast(2f))
            val boundedY = py.coerceIn(2f, (window.guiScaledHeight - popup.sizeHeight - 2).coerceAtLeast(2f))
            if (abs(boundedX - px) > 0.1 || abs(boundedY - py) > 0.1) {
                // GraphView anchors context menus with IMPORTANT layout values. Use the same
                // priority so LDLib's ordinary menu edge correction cannot be masked by them.
                Style.importantPipeline(popup.getLayout()) {
                    it.left(popup.layoutX + boundedX - px).top(popup.layoutY + boundedY - py)
                }
            }
        }
    }

    /** Popups also render after neighboring widgets via the enclosing screen's overlay pass. */
    fun renderMenus(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        if (disposed) return
        if (canvas.isMenuOpen) {
            val context = GUIContext.of(ui, g, mouseX, mouseY, 0f)
            root.children.filterIsInstance<Menu<*, *>>().forEach { it.drawInBackground(context) }
            context.callPostRendering()
        }
        menu.render(g, Minecraft.getInstance().font, mouseX, mouseY)
    }
    fun closeMenus() {
        menu.close()
        root.children.filterIsInstance<Menu<*, *>>().toList().forEach { it.close() }
    }
    fun openInsertMenu() {
        val point = graphPoint(x + graphWidth() / 2.0, y + height / 2.0)
        openInsertMenu(point, x + 12, y + 12)
    }
    private fun openInsertMenu(point: Vec2, anchorX: Int, anchorY: Int) {
        if (readOnly || !allowInsert) { feedback = "Struktur in Lua bearbeiten"; return }
        closeMenus()
        val entries = registry.creatable().map { definition ->
            EditorMenu.Entry("${definition.category} / ${definition.title}", { addNode(definition, point) })
        }
        val window = Minecraft.getInstance().window
        menu.open(anchorX, anchorY, 270, entries, window.guiScaledWidth, window.guiScaledHeight, searchable = true)
        isFocused = true
    }
    fun inspectSelected() { selectedNodeId?.let { onNodeInspect?.invoke(it) } }
    private fun canOpenSelected() = selectedNodeId?.let { id -> graph.nodes.find { it.id == id } }?.let {
        it.type.value in setOf("card.group", "card.script") || registry.card(it) != null ||
            it.params["functionId"] != null || it.params["cardId"] != null
    } == true
    fun deleteSelected() {
        if (readOnly || !allowDelete) return
        canvas.deleteSelectedElements()
        afterInput()
    }
    fun selectAllNodes() {
        canvas.clearAllSelected()
        models.values.forEach { canvas.addSelected(it) }
        afterInput()
    }
    fun restoreSelection(ids: Set<UUID>) {
        selection.clear()
        selection.addAll(ids.filter { it in models })
        readingNativeSelection = true
        selectedNodeId = selectedNodeId?.takeIf { it in selection } ?: selection.firstOrNull()
        readingNativeSelection = false
        canvas.clearAllSelected()
        selection.forEach { id -> models[id]?.let { canvas.addSelected(it) } }
    }
    fun copySelected() {
        if (!allowInsert || readOnly) return
        val fragment = GraphSelection.copy(graph, selectedNodeIds)
        if (fragment.nodes.isEmpty()) { feedback = "Knoten auswählen; Strukturkarten in Lua bearbeiten"; return }
        clipboard = fragment
        feedback = "${fragment.nodes.size} Knoten kopiert · Strg+V zum Einfügen"
    }
    fun duplicateSelected() {
        if (!allowInsert || readOnly) return
        val fragment = GraphSelection.copy(graph, selectedNodeIds)
        if (fragment.nodes.isEmpty()) { feedback = "Knoten auswählen; Strukturkarten in Lua bearbeiten"; return }
        paste(fragment, Vec2(40.0, 40.0))
    }
    fun pasteClipboard() {
        if (!allowInsert || readOnly) return
        val fragment = clipboard ?: run { feedback = "Zuerst Knoten mit Strg+C kopieren"; return }
        val origin = graphPoint(x + graphWidth() / 2.0, y + height / 2.0)
        val left = fragment.nodes.minOfOrNull { it.position.x } ?: return
        val top = fragment.nodes.minOf { it.position.y }
        paste(fragment, Vec2(origin.x - left, origin.y - top))
    }
    private fun paste(fragment: NodeGraph, offset: Vec2) {
        try {
            require(fragment.nodes.all { registry.resolve(it) != null }) { "Benötigte Funktion fehlt in diesem Projekt" }
            val pasted = GraphSelection.paste(graph, fragment, offset)
            if (!changeGraph(pasted.graph)) return
            val retained = pasted.selectedIds.filterTo(linkedSetOf()) { id -> graph.nodes.any { it.id == id } }
            readingNativeSelection = true
            selectedNodeId = retained.firstOrNull()
            readingNativeSelection = false
            selection.clear(); selection.addAll(retained)
            onNodeSelected?.invoke(selectedNodeId)
            reload = true
            feedback = if (retained.isEmpty()) "Einfügen abgelehnt: Projektprüfung beachten" else "${retained.size} Knoten eingefügt"
        } catch (e: IllegalArgumentException) { feedback = e.message ?: "Einfügen nicht möglich" }
    }
    fun showServerRejection() { feedback = "Server hat Änderung abgelehnt" }
    fun autoArrange() {
        if (readOnly) return
        if (changeGraph(GraphAutoLayout.arrange(graph))) zoomToFit()
    }
    fun zoomToFit() {
        pendingViewport = GraphViewportFitter.fit(graphRectangles(), graphWidth().toDouble(), height.toDouble(),
            minZoom = MIN_ZOOM, maxZoom = MAX_FIT_ZOOM)
    }
    fun zoomForValidation(minReadableZoom: Double = 0.55) {
        val fitted = GraphViewportFitter.fit(graphRectangles(), graphWidth().toDouble(), height.toDouble(),
            minZoom = MIN_ZOOM, maxZoom = MAX_FIT_ZOOM)
        if (fitted.zoom >= minReadableZoom || graph.nodes.isEmpty()) pendingViewport = fitted
        else graph.nodes.minWithOrNull(compareBy<Node> { it.position.x }.thenBy { it.position.y })?.let { focusNode(it.id, minReadableZoom) }
    }
    fun focusNode(id: UUID, targetZoom: Double = 0.8) {
        val node = graph.nodes.find { it.id == id } ?: return
        val zoom = targetZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        pendingViewport = GraphViewportTransform(zoom, graphWidth() / 2.0 - zoom * (node.position.x + nodeWidth(node) / 2),
            height / 2.0 - zoom * (node.position.y + nodeHeight(node) / 2))
    }
    fun viewport(): GraphViewportTransform = pendingViewport ?: canvas.graphView.let {
        GraphViewportTransform(it.scale.toDouble(), -it.offsetX * it.scale.toDouble(), -it.offsetY * it.scale.toDouble())
    }
    internal fun viewportSize() = graphWidth() to height
    fun restoreViewport(view: GraphViewportTransform) { pendingViewport = view }
    private fun applyViewport(view: GraphViewportTransform) {
        val native = canvas.graphView
        native.scale = view.zoom.toFloat()
        native.offsetX = (-view.panX / native.scale).toFloat()
        native.offsetY = (-view.panY / native.scale).toFloat()
        native.contentRoot.transform { it.translate(-native.offsetX * native.scale, -native.offsetY * native.scale).scale(native.scale) }
    }
    private fun graphPoint(screenX: Double, screenY: Double): Vec2 {
        val point = canvas.getContentViewContainer().worldToLocalLayoutOffset(Vector2f(screenX.toFloat(), screenY.toFloat()))
        return Vec2(point.x.toDouble(), point.y.toDouble())
    }
    /** Native layout coordinates, also used by the opt-in client interaction acceptance. */
    internal fun nodeHeaderPoint(id: UUID): Pair<Double, Double>? {
        val title = (models[id]?.let { canvas.getModelElement(it) } as? NodeElement)?.nodeTittle ?: return null
        val point = title.localToWorld(Vector2f(title.positionX + title.sizeWidth / 2, title.positionY + title.sizeHeight / 2))
        return point.x.toDouble() to point.y.toDouble()
    }
    internal fun portPoint(id: UUID, pinId: String, direction: PinDirection): Pair<Double, Double>? {
        val model = models[id] ?: return null
        val nativeId = nativePinId(pinId)
        val port = if (direction == PinDirection.INPUT) model.inputsById[nativeId] else model.outputsById[nativeId]
        val element = port?.let { canvas.getModelElement(it) } as? PortElement ?: return null
        val icon = element.connector.connectorIcon
        val point = icon.localToWorld(Vector2f(icon.positionX + icon.sizeWidth / 2, icon.positionY + icon.sizeHeight / 2))
        return point.x.toDouble() to point.y.toDouble()
    }
    internal fun menuItemPoint(label: String): Pair<Double, Double>? {
        fun find(element: UIElement): UIElement? {
            if (element is Menu<*, *>) element.nodeUIs.entries.firstOrNull {
                ((it.key.key as? Tuple<*, *>)?.b as? Component)?.string == label
            }?.let { return it.value }
            return element.children.firstNotNullOfOrNull(::find)
        }
        val row = root.children.filterIsInstance<Menu<*, *>>().firstNotNullOfOrNull(::find) ?: return null
        val point = row.localToWorld(Vector2f(row.positionX + row.sizeWidth / 2, row.positionY + row.sizeHeight / 2))
        return point.x.toDouble() to point.y.toDouble()
    }
    private fun graphRectangles() = graph.nodes.map { GraphRect(it.position.x, it.position.y, nodeWidth(it), nodeHeight(it)) }
    private fun nodeWidth(node: Node): Double {
        val definition = registry.resolve(node) ?: return 180.0
        val inputs = definition.pins.filter { it.direction == PinDirection.INPUT }.maxOfOrNull { it.title.length } ?: 0
        val outputs = definition.pins.filter { it.direction == PinDirection.OUTPUT }.maxOfOrNull { it.title.length } ?: 0
        return maxOf(180, (inputs + outputs) * 6 + 48, definition.title.length * 6 + 20).coerceAtMost(320).toDouble()
    }
    private fun nodeHeight(node: Node): Double {
        val model = models[node.id]
        val measured = model?.let { canvas.getModelElement(it)?.sizeHeight }?.toDouble() ?: 0.0
        val pins = registry.resolve(node)?.pins.orEmpty()
        return maxOf(measured, 52.0 + 18 * maxOf(pins.count { it.direction == PinDirection.INPUT }, pins.count { it.direction == PinDirection.OUTPUT }))
    }
    private fun addNode(definition: NodeTypeDefinition, position: Vec2) {
        if (readOnly || !allowInsert) return
        val node = Node(type = definition.id, position = position, params = definition.defaultParams + MathNodes.defaults(definition.id))
        if (!changeGraph(graph.copy(nodes = graph.nodes + node))) return
        selectedNodeId = node.id
        onNodeSelected?.invoke(node.id)
    }
    private fun nodeSummary(node: Node): String? = when (node.type.value) {
        "literal.number" -> (node.params["value"] ?: 0.0).toString()
        "literal.integer" -> (node.params["value"] ?: 1).toString()
        "literal.boolean" -> if (node.params["value"] == true) "Wahr" else "Falsch"
        "literal.string" -> "\"${node.params["value"] ?: ""}\""
        "variable.get", "variable.set" -> node.params["name"]?.toString() ?: "value"
        "operator.binary" -> node.params["operator"]?.toString() ?: "+"
        "function.call" -> node.params["function"]?.toString() ?: "print"
        "raw.lua" -> node.params["code"]?.toString()?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(72)
        else -> null
    }

    private fun graphWidth() = width.coerceAtLeast(1)

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (disposed || !active) return false
        if (menu.isOpen) return menu.mouseClicked(mx, my, button)
        if (!isMouseOver(mx, my) && !canvas.isMenuOpen) return false
        isFocused = true
        val wasMenu = canvas.isMenuOpen
        ui.refreshHoveredElementAtScreen(mx.toFloat(), my.toFloat())
        val result = ui.widget.mouseClicked(mx, my, button)
        afterInput()
        if (!wasMenu && isMouseOver(mx, my)) {
            pointerButtons.add(button)
            if (button == 0) {
                pointerPress = PointerPress(mx, my, selectedNodeId?.takeIf { nodeBodyHit(it, mx, my) })
                pointerMoved = false
            }
        }
        return result || wasMenu || isMouseOver(mx, my)
    }
    private fun nodeBodyHit(id: UUID, mx: Double, my: Double): Boolean {
        val element = models[id]?.let { canvas.getModelElement(it) } as? NodeElement ?: return false
        val point = element.localToWorld(Vector2f(element.positionX, element.positionY))
        val inset = 8 * canvas.graphView.scale
        return mx >= point.x + inset && mx <= point.x + element.sizeWidth * canvas.graphView.scale - inset &&
            my >= point.y && my <= point.y + element.sizeHeight * canvas.graphView.scale
    }
    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean {
        if (disposed) return false
        if (menu.isOpen) return true
        pointerPress?.let { if (abs(mx - it.x) > 4 || abs(my - it.y) > 4) pointerMoved = true }
        val result = ui.widget.mouseDragged(mx, my, button, dx, dy)
        afterInput()
        return result
    }
    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        if (disposed) return false
        ui.refreshHoveredElementAtScreen(mx.toFloat(), my.toFloat())
        val result = ui.widget.mouseReleased(mx, my, button)
        pointerButtons.remove(button)
        afterInput()
        if (button == 0) {
            val press = pointerPress
            pointerPress = null
            val id = press?.node
            if (!pointerMoved && press != null && abs(mx - press.x) <= 4 && abs(my - press.y) <= 4 &&
                id != null && selectedNodeId == id && nodeBodyHit(id, mx, my)) {
                val now = System.currentTimeMillis()
                if (lastClickNode == id && now - lastClickAt <= 350L) {
                    lastClickNode = null
                    if (canOpenSelected()) onNodeActivated?.invoke(id) else onNodeInspect?.invoke(id)
                } else { lastClickNode = id; lastClickAt = now }
            } else lastClickNode = null
        }
        return result
    }
    override fun mouseMoved(mx: Double, my: Double) {
        if (disposed) return
        ui.refreshHoveredElementAtScreen(mx.toFloat(), my.toFloat())
        ui.widget.mouseMoved(mx, my)
    }
    override fun mouseScrolled(mx: Double, my: Double, scrollX: Double, scrollY: Double): Boolean {
        if (disposed) return false
        if (menu.isOpen) { menu.mouseScrolled(scrollY); return true }
        if (!isMouseOver(mx, my) && !canvas.isMenuOpen) return false
        ui.refreshHoveredElementAtScreen(mx.toFloat(), my.toFloat())
        val result = ui.widget.mouseScrolled(mx, my, scrollX, scrollY)
        afterInput()
        return result
    }
    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (disposed) return false
        if (menu.isOpen) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) menu.close() else menu.keyPressed(keyCode)
            return true
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER && selectedNodeId != null) { inspectSelected(); return true }
        if (modifiers and GLFW.GLFW_MOD_CONTROL != 0) when (keyCode) {
            GLFW.GLFW_KEY_A -> { selectAllNodes(); return true }
            GLFW.GLFW_KEY_C -> { copySelected(); return true }
            GLFW.GLFW_KEY_V -> { pasteClipboard(); return true }
            GLFW.GLFW_KEY_D -> { duplicateSelected(); return true }
            GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_Y -> return false
        }
        val result = ui.widget.keyPressed(keyCode, scanCode, modifiers)
        afterInput()
        return result
    }
    override fun keyReleased(keyCode: Int, scanCode: Int, modifiers: Int) = !disposed && ui.widget.keyReleased(keyCode, scanCode, modifiers)
    override fun charTyped(codePoint: Char, modifiers: Int): Boolean = if (disposed) false else if (menu.isOpen) {
        menu.charTyped(codePoint); true
    } else ui.widget.charTyped(codePoint, modifiers)
    override fun setFocused(focused: Boolean) {
        super.setFocused(focused)
        if (nativeReady && !disposed) ui.widget.setFocused(focused)
    }
    /** Release native widget listeners whenever the enclosing screen rebuilds or closes. */
    fun dispose() {
        if (disposed) return
        closeMenus()
        disposed = true
        ui.onRemoved()
    }
    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

    companion object {
        private var clipboard: NodeGraph? = null
        private const val MIN_ZOOM = 0.08
        private const val MAX_ZOOM = 2.5
        private const val MAX_FIT_ZOOM = 1.25
        // LDLib reserves dots for nested ports. Lua socket IDs (arg.value, result.1, …)
        // stay unchanged in the document; only this disposable projection encodes them.
        private fun nativePinId(id: String) = "lua_" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(id.toByteArray(Charsets.UTF_8))
        private fun luaPinId(id: String): String? = if (!id.startsWith("lua_")) null else runCatching {
            String(Base64.getUrlDecoder().decode(id.removePrefix("lua_")), Charsets.UTF_8)
        }.getOrNull()
        // LDLib otherwise derives this color from its identifier, which looks like Boolean red.
        private val CONTROL_HANDLE = TypeHandles.EXECUTION_FLOW.also {
            TypeHandleHelpers.setCustomColor(it, 0xffeeeeee.toInt())
        }
        private val DATA_HANDLES: Map<DataType, TypeHandle> = DataType.entries.associateWith { type ->
            TypeHandleHelpers.customType(Any::class.java, "ccvisual.lua.${type.name.lowercase()}", CopycatNodes.titleFor(type)).also {
                TypeHandleHelpers.setCustomColor(it, when (type) {
                    DataType.INTEGER -> 0xffa0e0a0.toInt()
                    DataType.NUMBER -> 0xff80d080.toInt()
                    DataType.STRING -> 0xffffb060.toInt()
                    DataType.BOOLEAN -> 0xffff7070.toInt()
                    DataType.VECTOR -> 0xffe0cc60.toInt()
                    DataType.MATRIX -> 0xffd080cf.toInt()
                    DataType.TABLE -> 0xffb080ff.toInt()
                    DataType.PERIPHERAL_HANDLE -> 0xff60d0d0.toInt()
                    DataType.NIL -> 0xff888888.toInt()
                    DataType.ANY -> 0xff5cc8ff.toInt()
                    DataType.COPYCAT_SHAPE, DataType.COPYCAT_ROTATION, DataType.COPYCAT_FORM -> 0xffe6b3ff.toInt()
                    DataType.BUILDING_COPYCAT -> 0xffecab70.toInt()
                    DataType.AREA, DataType.SEGMENT_LAYOUT, DataType.ROOM_GEOMETRY, DataType.ROOF_LAYOUT -> 0xffd4cf80.toInt()
                    DataType.SEGMENT -> 0xff83c9e8.toInt()
                    DataType.FLOOR, DataType.CEILING -> 0xffc6bc9a.toInt()
                    DataType.ROOM, DataType.STOREY, DataType.ROOF, DataType.BUILDING -> 0xff87cfa8.toInt()
                })
            }
        }
        private val EVENT_HANDLE = TypeHandleHelpers.customType(Any::class.java, "ccvisual.lua.event", "Ereignis").also {
            TypeHandleHelpers.setCustomColor(it, 0xffbf75ff.toInt())
        }
        private fun typeHandle(pin: Pin): TypeHandle = when (pin) {
            is ExecPin -> if (pin.kind == FlowKind.CONTROL) CONTROL_HANDLE else EVENT_HANDLE
            is DataPin -> DATA_HANDLES.getValue(pin.dataType)
        }
        private fun pinTypeName(pin: Pin) = when (pin) {
            is ExecPin -> if (pin.kind == FlowKind.CONTROL) "Kontrollfluss" else "Ereignis"
            is DataPin -> CopycatNodes.titleFor(pin.dataType) + (pin.dimension?.let { " ($it)" } ?: "")
        }
    }
}
