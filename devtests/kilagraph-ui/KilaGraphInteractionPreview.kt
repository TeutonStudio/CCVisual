package dev.teutonstudio.ccvisual.client

import com.lowdragmc.kilagraph.graph.util.KGGraphView
import dev.teutonstudio.ccvisual.graph.*
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.network.chat.Component
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.ClientTickEvent
import org.lwjgl.glfw.GLFW
import java.io.File
import java.util.UUID
import kotlin.math.abs

/** Real native widget input, model projection, method-card activation and viewport lifecycle. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object KilaGraphInteractionPreview {
    private var ticks = 0
    private var opened = false
    private lateinit var preview: Preview
    private val mc get() = Minecraft.getInstance()
    private val output get() = File(System.getProperty("ccvisual.kilaUiOutput"))
    private fun shot(name: String) = Screenshot.grab(output, "$name.png", mc.mainRenderTarget) {
        println("KILAGRAPH_UI_SCREENSHOT $name: $it")
    }
    private fun click(point: Pair<Double, Double>, button: Int = 0) {
        preview.mouseMoved(point.first, point.second)
        check(preview.mouseClicked(point.first, point.second, button))
        preview.mouseReleased(point.first, point.second, button)
    }
    private fun drag(from: Pair<Double, Double>, to: Pair<Double, Double>, button: Int = 0) {
        preview.mouseMoved(from.first, from.second)
        check(preview.mouseClicked(from.first, from.second, button))
        var previous = from
        for (step in 1..5) {
            val next = from.first + (to.first - from.first) * step / 5 to from.second + (to.second - from.second) * step / 5
            preview.mouseMoved(next.first, next.second)
            preview.mouseDragged(next.first, next.second, button, next.first - previous.first, next.second - previous.second)
            previous = next
        }
        preview.mouseReleased(to.first, to.second, button)
    }
    private class Preview : Screen(Component.literal("CCVisual · KilaGraph acceptance")) {
        val number = Node(type = NodeTypeId("literal.number"), position = Vec2(30.0, 210.0), params = mapOf("value" to 42.0))
        val start = Node(type = NodeTypeId("control.start"), position = Vec2(30.0, 30.0))
        val assignment = Node(type = NodeTypeId("variable.set"), position = Vec2(400.0, 30.0), params = mapOf("name" to "answer"))
        val method = FunctionCardDefinition(path = "main.lua", symbol = "echo", displayName = "Echo",
            parameters = listOf(FunctionSocket("arg.value", "value", "Wert")),
            returns = listOf(FunctionSocket("result.1", "result", "Ergebnis")))
        val call = Node(type = NodeTypeId("function.card.${method.id}"), position = Vec2(400.0, 230.0), params = mapOf("functionId" to method.id))
        var document = NodeGraph(listOf(number, start, assignment, call))
        var commits = 0
        var activated: UUID? = null
        lateinit var canvas: NodeGraphCanvas
        override fun init() {
            if (::canvas.isInitialized) canvas.dispose()
            canvas = NodeGraphCanvas(12, 28, width - 24, height - 42, document,
                NodeTypeRegistry(functionCards = listOf(method)), { document = it; commits++ })
            canvas.onNodeActivated = { activated = it }
            addRenderableWidget(canvas)
            canvas.zoomToFit()
        }
        override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            g.fill(0, 0, width, height, EditorTheme.BACKGROUND)
            super.render(g, mouseX, mouseY, partialTick)
            g.drawString(font, "KilaGraph: Lua-Karten · Daten · Kontrollfluss", 12, 10, EditorTheme.TEXT, false)
            canvas.renderMenus(g, mouseX, mouseY)
        }
        override fun removed() { canvas.dispose() }
    }
    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.kilaUiOutput") == null) return
        try {
            if (!opened && mc.screen is TitleScreen && mc.overlay == null) {
                opened = true
                File(output, "screenshots").mkdirs()
                mc.options.guiScale().set(2); mc.resizeDisplay()
                preview = Preview(); mc.setScreen(preview)
            }
            if (!opened) return
            ticks++
            val c = preview.canvas
            when (ticks) {
                20 -> {
                    val native = NodeGraphCanvas::class.java.getDeclaredField("canvas").also { it.isAccessible = true }.get(c)
                    check(native is KGGraphView)
                    check(c.portPoint(preview.call.id, "arg.value", PinDirection.INPUT) != null)
                    check(c.portPoint(preview.call.id, "result.1", PinDirection.OUTPUT) != null)
                    shot("01-native-cards")
                }
                30 -> drag(requireNotNull(c.portPoint(preview.number.id, "value", PinDirection.OUTPUT)),
                    requireNotNull(c.portPoint(preview.assignment.id, "value", PinDirection.INPUT)))
                40 -> {
                    check(preview.document.dataConnections.single() == DataEdge(PinRef(preview.number.id, "value"), PinRef(preview.assignment.id, "value")))
                    drag(requireNotNull(c.portPoint(preview.start.id, "next", PinDirection.OUTPUT)),
                        requireNotNull(c.portPoint(preview.assignment.id, "in", PinDirection.INPUT)))
                }
                50 -> {
                    check(preview.document.execConnections.size == 1)
                    val point = requireNotNull(c.nodeHeaderPoint(preview.number.id))
                    drag(point, point.first + 40 to point.second + 24)
                }
                60 -> {
                    check(preview.document.nodes.single { it.id == preview.number.id }.position != preview.number.position)
                    check(GraphValidator.isValid(preview.document, NodeTypeRegistry(functionCards = listOf(preview.method))))
                    shot("02-native-wires-and-move")
                    val point = requireNotNull(c.nodeHeaderPoint(preview.call.id))
                    click(point); click(point)
                    check(preview.activated == preview.call.id)
                }
                70 -> {
                    click(c.x + 50.0 to c.y + c.height - 35.0, 1)
                    check(c.isMenuOpen)
                }
                80 -> {
                    check(c.menuItemPoint("Knoten hinzufügen") != null)
                    check(c.menuItemPoint("Einpassen") != null)
                    val menuBottom = requireNotNull(c.menuItemPoint("Auswahl löschen"))
                    check(menuBottom.second in 0.0..preview.height.toDouble()) { "Native menu clipped below screen: $menuBottom" }
                    shot("03-native-context-menu")
                    c.closeMenus()
                    c.openInsertMenu()
                    "Text".forEach { check(c.charTyped(it, 0)) }
                    check(c.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(preview.document.nodes.size == 5)
                }
                90 -> {
                    click(requireNotNull(c.nodeHeaderPoint(preview.assignment.id)))
                    check(c.selectedNodeId == preview.assignment.id)
                    c.deleteSelected()
                    check(preview.document.nodes.none { it.id == preview.assignment.id })
                    check(preview.document.execConnections.isEmpty() && preview.document.dataConnections.isEmpty())
                    val view = c.viewport()
                    c.restoreViewport(view)
                    check(abs(c.viewport().zoom - view.zoom) < 0.0001)
                    shot("04-native-delete")
                    println("KILAGRAPH_UI_SUCCESS: native canvas, typed method sockets, data/control connection, node movement, method activation, native menu, searchable insertion, deletion and viewport passed; commits=${preview.commits}")
                    mc.stop()
                }
            }
        } catch (error: Throwable) {
            println("KILAGRAPH_UI_FAILURE at tick $ticks")
            error.printStackTrace()
            if (opened) shot("failure-$ticks")
            mc.stop()
        }
    }
}
