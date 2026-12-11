package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.*
import dev.teutonstudio.ccvisual.project.*
import dev.teutonstudio.ccvisual.registry.ModBlocks
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Checkbox
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.core.BlockPos
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.ClientTickEvent
import org.lwjgl.glfw.GLFW
import java.io.File
import java.util.UUID
import kotlin.math.abs

/** Exercises actual screen event routing, popups and the graph/inspector identity. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object EditorInteractionPreview {
    private var ticks = 0
    private var opened = false
    private lateinit var editor: EditorScreen
    private lateinit var numberId: UUID
    private lateinit var functionCallId: UUID
    private var savedView: GraphViewportTransform? = null
    private val mc get() = Minecraft.getInstance()
    private val screen get() = requireNotNull(mc.screen)
    private val output get() = File(System.getProperty("ccvisual.editorUiOutput"))
    private fun canvas() = editor.children().filterIsInstance<NodeGraphCanvas>().single()
    private fun inspector() = editor.children().filterIsInstance<NodeInspectorPanel>().single()
    private fun controls(): List<AbstractWidget> = screen.children().filterIsInstance<AbstractWidget>() +
        (screen.children().filterIsInstance<NodeInspectorPanel>().singleOrNull()?.controls() ?: emptyList())
    private fun press(prefix: String) = controls().filterIsInstance<Button>().first { it.message.string.startsWith(prefix) }.onPress()
    private fun search(value: String) {
        value.forEach { check(screen.charTyped(it, 0)) }
        check(screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
    }
    private fun shot(name: String) = Screenshot.grab(output, "$name.png", mc.mainRenderTarget) { println("EDITOR_UI_SCREENSHOT $name: $it") }
    private fun bounds() {
        screen.children().filterIsInstance<Button>().forEach { button ->
            check(button.x >= 0 && button.x + button.width <= screen.width) { "Horizontal overflow: ${button.message.string}" }
            check(button.y >= 0 && button.y + button.height <= screen.height) { "Vertical overflow: ${button.message.string}" }
        }
        screen.children().filterIsInstance<NodeInspectorPanel>().singleOrNull()?.controls()?.forEach { control ->
            check(control.x >= inspector().x && control.x + control.width <= inspector().x + inspector().width) { "Inspector overflow: ${control.message.string}" }
        }
    }
    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.editorUiOutput") == null) return
        try {
            if (!opened && screen is TitleScreen && mc.overlay == null) {
                opened = true
                File(output, "screenshots").mkdirs()
                mc.options.guiScale().set(2); mc.resizeDisplay()
                val project = LuaProjectImporter.import("Editor · Integration", mapOf(
                    "main.lua" to "",
                    "lib/functions.lua" to "function echo(value)\n    return value\nend\nfunction render(message)\n    echo(message)\nend\n",
                ), "main.lua")
                editor = EditorScreen(ScriptComputerBlockEntity(BlockPos.ZERO, ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState()))
                EditorScreen::class.java.getDeclaredField("initializedRequest").also { it.isAccessible = true; it.setBoolean(editor, true) }
                editor.session.receive(UUID.randomUUID(), true, project, "UI-Prüfung · Rechtsklick, Dropdowns und Funktionsknoten")
                editor.session.graphMode = true
                mc.setScreen(editor)
            }
            if (!opened) return
            ticks++
            when (ticks) {
                15 -> { bounds(); check(screen.children().none { it is NodeInspectorPanel }); shot("01-editor") }
                25 -> {
                    val c = canvas()
                    val px = c.x + 160.0; val py = c.y + 110.0
                    check(editor.mouseClicked(px, py, 1)); check(editor.mouseReleased(px, py, 1))
                    check(c.isMenuOpen)
                }
                35 -> {
                    val point = requireNotNull(canvas().menuItemPoint("Knoten suchen …"))
                    check(editor.mouseClicked(point.first, point.second, 0))
                    editor.mouseReleased(point.first, point.second, 0)
                    check(canvas().isMenuOpen)
                    shot("02-rechtsklick-suche")
                }
                45 -> {
                    search("Zahlenrechner")
                    check(editor.doc()!!.graph.nodes.size == 1)
                    val node = editor.doc()!!.graph.nodes.single()
                    check(node.type.value == "math.number")
                    numberId = node.id
                    check(editor.session.selectedNode == numberId && canvas().selectedNodeId == numberId)
                }
                55 -> shot("03-knoten-eingefuegt")
                65 -> { press("Inspektor"); savedView = canvas().viewport(); press("Eigenschaften"); press("Operation:") }
                75 -> shot("04-operation-dropdown")
                85 -> {
                    repeat(3) { screen.keyPressed(GLFW.GLFW_KEY_DOWN, 0, 0) }
                    screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0)
                    check(MathNodes.operation(editor.currentGraph()!!.nodes.single()) == "divide")
                    check(screen === editor)
                    check(canvas().viewport() == savedView)
                    check(canvas().selectedNodeId == numberId)
                }
                95 -> {
                    val c = canvas(); val before = c.viewport()
                    val px = c.x + 40.0; val py = c.y + 40.0
                    editor.mouseMoved(px, py)
                    editor.mouseClicked(px, py, 1)
                    editor.mouseMoved(px + 35, py + 20)
                    editor.mouseDragged(px + 35, py + 20, 1, 35.0, 20.0)
                    editor.mouseReleased(px + 35, py + 20, 1)
                    check(!c.isMenuOpen)
                    check(abs(c.viewport().panX - before.panX - 35) < 0.01 && abs(c.viewport().panY - before.panY - 20) < 0.01)
                    check(editor.keyPressed(GLFW.GLFW_KEY_INSERT, 0, 0))
                    check(c.isMenuOpen)
                    editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0)
                    check(!c.isMenuOpen && screen === editor)
                    check(editor.doc()!!.graph.nodes.size == 1)
                }
                105 -> { press("Suchen"); search("lib/functions.lua"); check(editor.doc()!!.path == "lib/functions.lua") }
                115 -> { press("lib/functions.lua"); search("render"); check(editor.card()?.symbol == "render") }
                125 -> {
                    val c = canvas(); val node = editor.currentGraph()!!.nodes.single { it.params["callSymbol"] == "echo" }
                    functionCallId = node.id
                    c.focusNode(node.id)
                }
                130 -> {
                    val point = requireNotNull(canvas().nodeHeaderPoint(functionCallId))
                    editor.mouseMoved(point.first, point.second)
                    check(editor.mouseClicked(point.first, point.second, 0))
                    editor.mouseReleased(point.first, point.second, 0)
                    check(editor.session.selectedNode == functionCallId)
                    bounds()
                }
                135 -> shot("05-funktionsgraph")
                145 -> {
                    check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(screen === editor)
                    press("Aufzeichnung")
                    check(editor.currentGraph()!!.nodes.any { it.id == functionCallId })
                    val selected = editor.currentGraph()!!.nodes.single { it.id == functionCallId }
                    val input = editor.registry().resolve(selected)!!.pins.filterIsInstance<DataPin>().first { it.direction == PinDirection.INPUT }
                    check(controls().filterIsInstance<Button>().any { it.message.string.contains("Eingang: ${input.title}") }) { "Dynamic input missing from inspector" }
                    val boxes = controls().filterIsInstance<Checkbox>()
                    check(boxes.size >= 8)
                    boxes[6].onPress() // Log for the dynamic parameter after enter/complete/error.
                    check(editor.doc()!!.recordings[functionCallId]?.get("arg.value")?.log == true)
                    check(ProjectCodec.copy(editor.session.draft!!).files.documents.single { it.id == editor.doc()!!.id }.recordings == editor.doc()!!.recordings)
                    bounds()
                }
                155 -> shot("06-inspektor-gleicher-knoten")
                165 -> {
                    mc.options.guiScale().set(4); mc.resizeDisplay()
                    bounds()
                    val c = canvas(); val view = c.viewport()
                    val node = c.graph.nodes.single { it.id == functionCallId }
                    val (w, h) = c.viewportSize()
                    check(view.panX + (node.position.x + 80) * view.zoom in 0.0..w.toDouble()) { "Selected node lost after resize" }
                    check(view.panY + (node.position.y + 30) * view.zoom in 0.0..h.toDouble()) { "Selected node lost vertically after resize" }
                }
                175 -> shot("07-kompakte-ansicht")
                185 -> {
                    press("Suchen"); search("main.lua")
                    check(editor.doc()!!.graph.nodes.single().id == numberId)
                    canvas().selectedNodeId = numberId; editor.session.selectedNode = numberId
                    editor.keyPressed(GLFW.GLFW_KEY_DELETE, 0, 0)
                    check(editor.doc()!!.graph.nodes.isEmpty())
                }
                195 -> {
                    val c = canvas()
                    val px = c.x + (editor.children().filterIsInstance<NodeInspectorPanel>().singleOrNull()?.let { it.x - c.x } ?: c.width) - 12.0; val py = c.y + c.height - 12.0
                    editor.mouseMoved(px, py)
                    check(editor.mouseClicked(px, py, 1))
                    check(editor.mouseReleased(px, py, 1))
                    check(c.isMenuOpen)
                }
                205 -> {
                    val point = requireNotNull(canvas().menuItemPoint("Knoten hinzufügen"))
                    editor.mouseMoved(point.first, point.second)
                }
                215 -> {
                    val point = requireNotNull(canvas().menuItemPoint("Mathematik")) {
                        "Moving over Knoten hinzufügen did not open its category submenu"
                    }
                    editor.mouseMoved(point.first, point.second)
                }
                225 -> {
                    val point = requireNotNull(canvas().menuItemPoint("Zahlenrechner")) {
                        "Moving over Mathematik did not open its node submenu"
                    }
                    check(point.first in 0.0..screen.width.toDouble() && point.second in 0.0..screen.height.toDouble()) {
                        "Node submenu is outside the compact screen: $point"
                    }
                    editor.mouseMoved(point.first, point.second)
                    shot("08-kategorie-untermenue")
                }
                235 -> {
                    val point = requireNotNull(canvas().menuItemPoint("Zahlenrechner"))
                    check(editor.mouseClicked(point.first, point.second, 0))
                    editor.mouseReleased(point.first, point.second, 0)
                }
                245 -> {
                    check(editor.doc()!!.graph.nodes.single().type.value == "math.number")
                    check(!canvas().isMenuOpen)
                    println("EDITOR_UI_SUCCESS: context insertion/search, native category submenu hover and click insertion across frames, direct dropdown selection, dismissal, screen-level pan, viewport retention, function identity, dynamic recording, codec roundtrip and compact layout passed")
                    mc.stop()
                }
            }
        } catch (e: Throwable) {
            println("EDITOR_UI_FAILURE at tick $ticks")
            e.printStackTrace()
            if (opened) shot("failure-$ticks")
            mc.stop()
        }
    }
}
