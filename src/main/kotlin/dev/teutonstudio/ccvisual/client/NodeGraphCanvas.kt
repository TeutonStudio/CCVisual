package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.Node
import dev.teutonstudio.ccvisual.graph.NodeGraph
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.network.chat.Component
import kotlin.math.max
import kotlin.math.min

class NodeGraphCanvas(x: Int, y: Int, width: Int, height: Int, var graph: NodeGraph) :
    AbstractWidget(x, y, width, height, Component.literal("Node graph")) {
    private var panX = 0.0
    private var panY = 0.0
    private var zoom = 1.0
    private var dragged: Node? = null
    private var lastX = 0.0
    private var lastY = 0.0

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(x, y, x + width, y + height, 0xff151922.toInt())
        graph.execConnections.forEach { edge ->
            val from = graph.nodes.firstOrNull { it.id == edge.from.nodeId } ?: return@forEach
            val to = graph.nodes.firstOrNull { it.id == edge.to.nodeId } ?: return@forEach
            line(g, sx(from.position.x + 150.0), sy(from.position.y + 24.0), sx(to.position.x), sy(to.position.y + 24.0), 0xffeeeeee.toInt())
        }
        graph.dataConnections.forEach { edge ->
            val from = graph.nodes.firstOrNull { it.id == edge.from.nodeId } ?: return@forEach
            val to = graph.nodes.firstOrNull { it.id == edge.to.nodeId } ?: return@forEach
            line(g, sx(from.position.x + 150.0), sy(from.position.y + 40.0), sx(to.position.x), sy(to.position.y + 40.0), 0xff5cc8ff.toInt())
        }
        graph.nodes.forEach { node ->
            val nx = sx(node.position.x); val ny = sy(node.position.y); val nw = (150 * zoom).toInt().coerceAtLeast(40)
            g.fill(nx, ny, nx + nw, ny + (64 * zoom).toInt(), 0xff303746.toInt())
            g.fill(nx, ny, nx + nw, ny + max(2, (18 * zoom).toInt()), 0xff52637e.toInt())
            g.drawString(net.minecraft.client.Minecraft.getInstance().font, node.type.value, nx + 4, ny + 5, 0xffffffff.toInt(), false)
            g.fill(nx - 2, ny + (32 * zoom).toInt(), nx + 3, ny + (37 * zoom).toInt(), 0xff5cc8ff.toInt())
            g.fill(nx + nw - 3, ny + (32 * zoom).toInt(), nx + nw + 2, ny + (37 * zoom).toInt(), 0xff5cc8ff.toInt())
        }
    }

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (!isMouseOver(mx, my)) return false
        lastX = mx; lastY = my
        if (button == 0) dragged = graph.nodes.lastOrNull { mx >= sx(it.position.x) && mx <= sx(it.position.x + 150) && my >= sy(it.position.y) && my <= sy(it.position.y + 64) }
        return true
    }

    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean {
        val node = dragged
        if (button == 0 && node != null) {
            graph = graph.copy(nodes = graph.nodes.map { if (it.id == node.id) it.copy(position = it.position.copy(x = it.position.x + dx / zoom, y = it.position.y + dy / zoom)) else it })
            dragged = graph.nodes.first { it.id == node.id }
        } else if (button == 1 || node == null) { panX += dx; panY += dy }
        lastX = mx; lastY = my
        return true
    }

    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean { dragged = null; return super.mouseReleased(mx, my, button) }
    override fun mouseScrolled(mx: Double, my: Double, scrollX: Double, scrollY: Double): Boolean {
        if (!isMouseOver(mx, my)) return false
        zoom = min(2.5, max(0.25, zoom * if (scrollY > 0) 1.1 else 0.9)); return true
    }
    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
    private fun sx(value: Double) = x + panX.toInt() + (value * zoom).toInt()
    private fun sy(value: Double) = y + panY.toInt() + (value * zoom).toInt()
    private fun line(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
        val steps = max(kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1)).coerceAtLeast(1)
        repeat(steps + 1) { i -> val px = x1 + (x2 - x1) * i / steps; val py = y1 + (y2 - y1) * i / steps; g.fill(px, py, px + 2, py + 2, color) }
    }
}

