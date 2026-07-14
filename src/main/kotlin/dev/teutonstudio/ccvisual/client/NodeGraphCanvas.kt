package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.*
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.network.chat.Component
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class NodeGraphCanvas(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    var graph: NodeGraph,
    private val registry: NodeTypeRegistry,
    private val onGraphChanged: (NodeGraph) -> Unit,
) : AbstractWidget(x, y, width, height, Component.literal("Node graph")) {
    private data class PinHit(val node: Node, val pin: Pin, val x: Int, val y: Int)
    private sealed interface PaletteEntry {
        data class Category(val title: String) : PaletteEntry
        data class Type(val definition: NodeTypeDefinition) : PaletteEntry
    }

    private var panX = 0.0
    private var panY = 0.0
    private var zoom = 1.0
    private var draggedNode: Node? = null
    private var connecting: PinHit? = null
    private var cursorX = 0.0
    private var cursorY = 0.0
    private var feedback: String? = null
    private var paletteScroll = 0
    private var draggedType: NodeTypeDefinition? = null

    private val paletteEntries: List<PaletteEntry> = buildList {
        registry.all().groupBy { it.category }.forEach { (category, definitions) ->
            add(PaletteEntry.Category(category))
            definitions.forEach { add(PaletteEntry.Type(it)) }
        }
    }

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        cursorX = mouseX.toDouble(); cursorY = mouseY.toDouble()
        g.fill(x, y, x + width, y + height, 0xff151922.toInt())
        graph.execConnections.forEach { edge -> drawEdge(g, edge.from, edge.to, 0xffeeeeee.toInt()) }
        graph.dataConnections.forEach { edge -> drawEdge(g, edge.from, edge.to, 0xff5cc8ff.toInt()) }
        connecting?.let { line(g, it.x, it.y, mouseX, mouseY, pinColor(it.pin)) }

        graph.nodes.forEach { node -> drawNode(g, node) }
        feedback?.let { g.drawString(Minecraft.getInstance().font, it, x + 6, y + height - 14, 0xffff6868.toInt(), false) }
        drawPalette(g, mouseX, mouseY)
        draggedType?.let { drawDraggedType(g, it, mouseX, mouseY) }
    }

    private fun drawPalette(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val font = Minecraft.getInstance().font
        val left = paletteLeft()
        g.fill(left, y, x + width, y + height, 0xee202631.toInt())
        g.fill(left, y, x + width, y + PALETTE_TITLE_HEIGHT, 0xff3b4658.toInt())
        g.drawString(font, "Nodes", left + 7, y + 6, 0xffffffff.toInt(), false)
        g.enableScissor(left, y + PALETTE_TITLE_HEIGHT, x + width, y + height)
        var entryY = y + PALETTE_TITLE_HEIGHT - paletteScroll
        paletteEntries.forEach { entry ->
            val entryHeight = entryHeight(entry)
            if (entryY + entryHeight >= y + PALETTE_TITLE_HEIGHT && entryY <= y + height) {
                when (entry) {
                    is PaletteEntry.Category -> {
                        g.fill(left, entryY, x + width, entryY + entryHeight, 0xff2c3441.toInt())
                        g.drawString(font, entry.title, left + 6, entryY + 3, 0xff8fb7e8.toInt(), false)
                    }
                    is PaletteEntry.Type -> {
                        val hovered = mouseX in (left + 4) until (x + width - 4) && mouseY in entryY until (entryY + entryHeight)
                        g.fill(left + 4, entryY + 1, x + width - 4, entryY + entryHeight - 1, if (hovered) 0xff46556b.toInt() else 0xff303947.toInt())
                        g.drawString(font, entry.definition.title, left + 10, entryY + 4, 0xffe4e8ee.toInt(), false)
                        g.drawString(font, "::", x + width - 20, entryY + 4, 0xff8491a3.toInt(), false)
                    }
                }
            }
            entryY += entryHeight
        }
        g.disableScissor()
    }

    private fun drawDraggedType(g: GuiGraphics, definition: NodeTypeDefinition, mouseX: Int, mouseY: Int) {
        val ghostWidth = 130
        g.fill(mouseX + 8, mouseY + 5, mouseX + 8 + ghostWidth, mouseY + 27, 0xcc52637e.toInt())
        g.drawString(Minecraft.getInstance().font, "+ ${definition.title}", mouseX + 13, mouseY + 12, 0xffffffff.toInt(), false)
    }

    private fun drawNode(g: GuiGraphics, node: Node) {
        val definition = registry[node.type]
        val pins = definition?.pins.orEmpty()
        val nx = sx(node.position.x); val ny = sy(node.position.y)
        val nw = scaled(NODE_WIDTH).coerceAtLeast(40)
        val nh = scaled(nodeHeight(pins)).coerceAtLeast(32)
        g.fill(nx, ny, nx + nw, ny + nh, 0xff303746.toInt())
        g.fill(nx, ny, nx + nw, ny + scaled(HEADER_HEIGHT).coerceAtLeast(2), 0xff52637e.toInt())
        g.drawString(Minecraft.getInstance().font, definition?.title ?: node.type.value, nx + 4, ny + 5, 0xffffffff.toInt(), false)
        pins.forEach { pin ->
            val hit = pinHit(node, pin, pins)
            g.fill(hit.x - 3, hit.y - 3, hit.x + 4, hit.y + 4, pinColor(pin))
            val labelX = if (pin.direction == PinDirection.INPUT) hit.x + 6 else hit.x - scaled(pin.title.length * 6.0) - 6
            g.drawString(Minecraft.getInstance().font, pin.title, labelX, hit.y - 4, 0xffdddddd.toInt(), false)
        }
    }

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (!active || !isMouseOver(mx, my)) return false
        cursorX = mx; cursorY = my; feedback = null
        if (mx >= paletteLeft()) {
            if (button == 0) draggedType = paletteTypeAt(my)
            return true
        }
        val pin = hitPin(mx, my)
        if (button == 0 && pin?.pin?.direction == PinDirection.OUTPUT) {
            connecting = pin
            return true
        }
        if (button == 1 && pin?.pin?.direction == PinDirection.INPUT) {
            val updated = when (pin.pin) {
                is ExecPin -> graph.copy(execConnections = graph.execConnections.filterNot { it.to == PinRef(pin.node.id, pin.pin.id) })
                is DataPin -> graph.copy(dataConnections = graph.dataConnections.filterNot { it.to == PinRef(pin.node.id, pin.pin.id) })
            }
            if (updated != graph) { graph = updated; onGraphChanged(graph) }
            return true
        }
        if (button == 0) draggedNode = graph.nodes.lastOrNull { insideNode(it, mx, my) }
        return true
    }

    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean {
        cursorX = mx; cursorY = my
        if (button == 0 && draggedType != null) return true
        if (button == 0 && connecting != null) return true
        val node = draggedNode
        if (button == 0 && node != null) {
            graph = graph.copy(nodes = graph.nodes.map {
                if (it.id == node.id) it.copy(position = Vec2(it.position.x + dx / zoom, it.position.y + dy / zoom)) else it
            })
            draggedNode = graph.nodes.first { it.id == node.id }
        } else if (button == 1) {
            panX += dx; panY += dy
        }
        return true
    }

    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        if (button == 0) {
            draggedType?.let { definition ->
                if (mx >= x && mx < paletteLeft() && my >= y && my < y + height) addNode(definition, mx, my)
                draggedType = null
                return true
            }
            connecting?.let { finishConnection(it, hitPin(mx, my)) }
            connecting = null
            if (draggedNode != null) onGraphChanged(graph)
            draggedNode = null
            return true
        }
        return super.mouseReleased(mx, my, button)
    }

    private fun finishConnection(from: PinHit, target: PinHit?) {
        if (target == null || target.pin.direction != PinDirection.INPUT || from.node.id == target.node.id) {
            feedback = "Verbindung abgebrochen"
            return
        }
        val fromRef = PinRef(from.node.id, from.pin.id)
        val toRef = PinRef(target.node.id, target.pin.id)
        val candidate = when {
            from.pin is ExecPin && target.pin is ExecPin -> graph.copy(
                execConnections = graph.execConnections.filterNot { it.to == toRef } + ExecEdge(fromRef, toRef),
            )
            from.pin is DataPin && target.pin is DataPin && GraphValidator.compatible(from.pin.dataType, target.pin.dataType) -> graph.copy(
                dataConnections = graph.dataConnections.filterNot { it.to == toRef } + DataEdge(fromRef, toRef),
            )
            else -> {
                feedback = "Inkompatible Pin-Typen"
                return
            }
        }
        if (!GraphValidator.isValid(candidate, registry)) {
            feedback = "Servervalidierung würde Verbindung ablehnen"
            return
        }
        graph = candidate
        feedback = null
        onGraphChanged(graph)
    }

    fun showServerRejection() {
        feedback = "Server hat Änderung abgelehnt"
    }

    override fun mouseScrolled(mx: Double, my: Double, scrollX: Double, scrollY: Double): Boolean {
        if (!isMouseOver(mx, my)) return false
        if (mx >= paletteLeft()) {
            val contentHeight = paletteEntries.sumOf(::entryHeight)
            val maxScroll = (contentHeight - (height - PALETTE_TITLE_HEIGHT)).coerceAtLeast(0)
            paletteScroll = (paletteScroll - (scrollY * 18).toInt()).coerceIn(0, maxScroll)
            return true
        }
        zoom = min(2.5, max(0.25, zoom * if (scrollY > 0) 1.1 else 0.9))
        return true
    }

    private fun paletteTypeAt(mouseY: Double): NodeTypeDefinition? {
        if (mouseY < y + PALETTE_TITLE_HEIGHT || mouseY >= y + height) return null
        var entryY = y + PALETTE_TITLE_HEIGHT - paletteScroll
        paletteEntries.forEach { entry ->
            val entryHeight = entryHeight(entry)
            if (mouseY >= entryY && mouseY < entryY + entryHeight) return (entry as? PaletteEntry.Type)?.definition
            entryY += entryHeight
        }
        return null
    }

    private fun addNode(definition: NodeTypeDefinition, mouseX: Double, mouseY: Double) {
        val graphX = (mouseX - x - panX) / zoom
        val graphY = (mouseY - y - panY) / zoom
        val rightEdge = (paletteLeft() - x - panX) / zoom
        val nodeX = (graphX - NODE_WIDTH / 2.0).coerceAtMost(rightEdge - NODE_WIDTH - 8.0)
        val node = Node(type = definition.id, position = Vec2(nodeX, graphY - HEADER_HEIGHT / 2.0))
        graph = graph.copy(nodes = graph.nodes + node)
        feedback = "${definition.title} hinzugefügt"
        onGraphChanged(graph)
    }

    private fun paletteLeft() = x + width - PALETTE_WIDTH
    private fun entryHeight(entry: PaletteEntry) = if (entry is PaletteEntry.Category) CATEGORY_HEIGHT else TYPE_HEIGHT

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

    private fun drawEdge(g: GuiGraphics, from: PinRef, to: PinRef, color: Int) {
        val fromHit = pinHit(from) ?: return
        val toHit = pinHit(to) ?: return
        line(g, fromHit.x, fromHit.y, toHit.x, toHit.y, color)
    }

    private fun hitPin(mx: Double, my: Double): PinHit? = graph.nodes.asReversed().firstNotNullOfOrNull { node ->
        val pins = registry[node.type]?.pins.orEmpty()
        pins.map { pinHit(node, it, pins) }.firstOrNull { abs(mx - it.x) <= 6 && abs(my - it.y) <= 6 }
    }

    private fun pinHit(ref: PinRef): PinHit? {
        val node = graph.nodes.firstOrNull { it.id == ref.nodeId } ?: return null
        val pins = registry[node.type]?.pins.orEmpty()
        val pin = pins.firstOrNull { it.id == ref.pinId } ?: return null
        return pinHit(node, pin, pins)
    }

    private fun pinHit(node: Node, pin: Pin, pins: List<Pin>): PinHit {
        val sidePins = pins.filter { it.direction == pin.direction }
        val row = sidePins.indexOf(pin).coerceAtLeast(0)
        val px = if (pin.direction == PinDirection.INPUT) sx(node.position.x) else sx(node.position.x + NODE_WIDTH)
        return PinHit(node, pin, px, sy(node.position.y + PIN_START + row * PIN_SPACING))
    }

    private fun insideNode(node: Node, mx: Double, my: Double): Boolean {
        val pins = registry[node.type]?.pins.orEmpty()
        return mx >= sx(node.position.x) && mx <= sx(node.position.x + NODE_WIDTH) &&
            my >= sy(node.position.y) && my <= sy(node.position.y + nodeHeight(pins))
    }

    private fun nodeHeight(pins: List<Pin>): Double = max(64.0, PIN_START + max(pins.count { it.direction == PinDirection.INPUT }, pins.count { it.direction == PinDirection.OUTPUT }) * PIN_SPACING + 8.0)
    private fun pinColor(pin: Pin) = when (pin) {
        is ExecPin -> 0xffeeeeee.toInt()
        is DataPin -> when (pin.dataType) {
            DataType.NUMBER -> 0xff80d080.toInt(); DataType.STRING -> 0xffffb060.toInt(); DataType.BOOLEAN -> 0xffff7070.toInt()
            DataType.TABLE -> 0xffb080ff.toInt(); DataType.PERIPHERAL_HANDLE -> 0xff60d0d0.toInt(); DataType.NIL -> 0xff888888.toInt(); DataType.ANY -> 0xff5cc8ff.toInt()
        }
    }
    private fun sx(value: Double) = x + panX.toInt() + scaled(value)
    private fun sy(value: Double) = y + panY.toInt() + scaled(value)
    private fun scaled(value: Double) = (value * zoom).toInt()
    private fun line(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
        val steps = max(abs(x2 - x1), abs(y2 - y1)).coerceAtLeast(1)
        repeat(steps + 1) { i ->
            val px = x1 + (x2 - x1) * i / steps; val py = y1 + (y2 - y1) * i / steps
            g.fill(px, py, px + 2, py + 2, color)
        }
    }

    companion object {
        private const val NODE_WIDTH = 150.0
        private const val HEADER_HEIGHT = 18.0
        private const val PIN_START = 30.0
        private const val PIN_SPACING = 14.0
        private const val PALETTE_WIDTH = 172
        private const val PALETTE_TITLE_HEIGHT = 22
        private const val CATEGORY_HEIGHT = 15
        private const val TYPE_HEIGHT = 18
    }
}
