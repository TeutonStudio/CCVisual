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
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.core.BlockPos
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.ClientTickEvent
import org.lwjgl.glfw.GLFW
import java.io.File
import java.util.UUID

/** Actual Screen input for the persistent inspector, focus isolation and context-only catalog. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object SidebarPreview {
    private var opened = false
    private var finished = false
    private var ticks = 0
    private lateinit var editor: EditorScreen
    private lateinit var number: Node
    private lateinit var vector: Node
    private lateinit var assignment: Node
    private lateinit var originalCanvas: NodeGraphCanvas
    private lateinit var originalInspector: NodeInspectorPanel
    private var recordingSource = ""
    private val mc get() = Minecraft.getInstance()
    private val output get() = File(System.getProperty("ccvisual.sidebarUiOutput"))
    private fun canvas() = editor.children().filterIsInstance<NodeGraphCanvas>().single()
    private fun inspector() = editor.children().filterIsInstance<NodeInspectorPanel>().single()
    private fun current(id: UUID) = requireNotNull(editor.currentGraph()).nodes.single { it.id == id }
    private fun press(prefix: String) {
        val control = inspector().controls().filterIsInstance<Button>().first { it.message.string.startsWith(prefix) }
        click(control)
    }
    private fun click(widget: AbstractWidget) = click(widget.x + widget.width / 2.0 to widget.y + widget.height / 2.0)
    private fun click(point: Pair<Double, Double>, button: Int = 0) {
        editor.mouseMoved(point.first, point.second)
        check(editor.mouseClicked(point.first, point.second, button)) { "Unconsumed click at $point, button $button" }
        editor.mouseReleased(point.first, point.second, button)
    }
    private fun shot(name: String) = Screenshot.grab(output, "$name.png", mc.mainRenderTarget) {
        println("SIDEBAR_UI_SCREENSHOT $name: $it")
    }
    private fun bounds() {
        check(mc.screen === editor) { "Inspector replaced the editor screen" }
        val pane = inspector()
        val graph = canvas()
        check(pane.x >= 0 && pane.x + pane.width <= editor.width) { "Inspector outside screen" }
        check(pane.y >= 0 && pane.y + pane.height <= editor.height) { "Inspector vertically outside screen" }
        val layout = EditorWorkspaceLayout(editor.width, editor.height)
        if (layout.overlayInspector) {
            check(graph.width == layout.content.width && graph.x < pane.x) { "Compact inspector does not overlay the canvas" }
        } else {
            check(graph.width > 0 && graph.x + graph.width <= pane.x) { "Inspector overlaps the full-sized graph viewport" }
        }
        check(graph.viewportSize().first == graph.width) { "Canvas still reserves a node palette column" }
        editor.children().filterIsInstance<AbstractWidget>().filter { it.visible }.forEach { control ->
            check(control.x >= 0 && control.x + control.width <= editor.width) { "Horizontal overflow: ${control.message.string}" }
            check(control.y >= 0 && control.y + control.height <= editor.height) { "Vertical overflow: ${control.message.string}" }
        }
        // The inspector clips its longer content and scrolls it inside the panel.
        pane.controls().filter { it.visible }.forEach { control ->
            check(control.x >= pane.x && control.x + control.width <= pane.x + pane.width) { "Inspector control overflow: ${control.message.string}" }
        }
    }
    private fun selected(id: UUID) {
        check(editor.session.selectedNode == id && canvas().selectedNodeId == id) { "Canvas and inspector selection diverged" }
        check(canvas() === originalCanvas) { "Selecting or editing a node recreated the canvas" }
        check(inspector() === originalInspector) { "Selecting or editing a node replaced the inspector" }
        bounds()
    }

    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.sidebarUiOutput") == null) return
        if (finished) return
        try {
            if (!opened && mc.screen is TitleScreen && mc.overlay == null) {
                opened = true
                File(output, "screenshots").mkdirs()
                mc.options.guiScale().set(2)
                mc.resizeDisplay()
                number = Node(type = NodeTypeId("math.number"), position = Vec2(20.0, 30.0),
                    params = MathNodes.defaults(NodeTypeId("math.number")) + mapOf("a" to 2.0, "b" to 3.0))
                vector = Node(type = NodeTypeId("math.vector"), position = Vec2(20.0, 260.0),
                    params = MathNodes.defaults(NodeTypeId("math.vector")))
                assignment = Node(type = NodeTypeId("variable.set"), position = Vec2(360.0, 30.0), params = mapOf("name" to "answer"))
                val graph = NodeGraph(listOf(number, vector, assignment), dataConnections = listOf(
                    DataEdge(PinRef(number.id, "result"), PinRef(assignment.id, "value")),
                ))
                editor = EditorScreen(ScriptComputerBlockEntity(BlockPos.ZERO, ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState()))
                EditorScreen::class.java.getDeclaredField("initializedRequest").also { it.isAccessible = true; it.setBoolean(editor, true) }
                editor.session.receive(UUID.randomUUID(), true, LuaProject.create("CCVisual · Inspektorspalte", graph = graph), "UI-Abnahme: Auswahl, Eigenschaften und Fokus")
                editor.session.graphMode = true
                mc.setScreen(editor)
            }
            if (!opened) return
            ticks++
            when (ticks) {
                15 -> {
                    check(editor.children().none { it is NodeInspectorPanel })
                    click(editor.children().filterIsInstance<Button>().single { it.message.string == "Inspektor" })
                    bounds()
                    originalCanvas = canvas()
                    originalInspector = inspector()
                    check(editor.session.selectedNode == null) { "Empty inspector silently selected the first node" }
                    shot("01-empty-inspector")
                    canvas().focusNode(number.id)
                }
                25 -> click(requireNotNull(canvas().nodeHeaderPoint(number.id)))
                35 -> {
                    selected(number.id)
                    check(inspector().controls().filterIsInstance<Button>().any { it.message.string.startsWith("Operation:") })
                    val field = inspector().controls().filterIsInstance<EditBox>().first()
                    click(field)
                    // Repeated clicks must preserve the child focus when Screen focuses the
                    // same parent widget again, including after the control handled its press.
                    click(field)
                    val before = requireNotNull(editor.currentGraph())
                    val selectedBefore = canvas().selectedNodeIds
                    editor.keyPressed(GLFW.GLFW_KEY_A, 0, GLFW.GLFW_MOD_CONTROL)
                    editor.keyPressed(GLFW.GLFW_KEY_DELETE, 0, 0)
                    editor.keyPressed(GLFW.GLFW_KEY_SPACE, 0, 0)
                    editor.charTyped(' ', 0)
                    check(requireNotNull(editor.currentGraph()).nodes.map { it.id } == before.nodes.map { it.id }) { "Text-field shortcut changed the graph structure" }
                    check(canvas().selectedNodeIds == selectedBefore) { "Text-field Ctrl+A selected graph nodes" }
                    check(!canvas().isMenuOpen) { "Text-field space opened the node catalog" }
                    // Vanilla EditBox checks physical Ctrl state. Clear its value explicitly, then
                    // send all replacement characters through the real parent event path.
                    field.value = ""
                    "12.5".forEach { check(editor.charTyped(it, 0)) { "Inspector did not receive numeric input" } }
                    check((current(number.id).params["a"] as Number).toDouble() == 12.5)
                }
                45 -> {
                    selected(number.id)
                    check((canvas().graph.nodes.single { it.id == number.id }.params["a"] as Number).toDouble() == 12.5) { "Canvas projection retained old properties" }
                    check("12.5" in requireNotNull(editor.doc()).source) { "Inspector property did not update Lua" }
                    shot("02-live-number-properties")
                    press("Operation:")
                    check(inspector().isMenuOpen)
                }
                55 -> {
                    shot("03-operation-dropdown")
                    check(editor.keyPressed(GLFW.GLFW_KEY_DOWN, 0, 0))
                    check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(MathNodes.operation(current(number.id)) == "subtract")
                    check(!inspector().isMenuOpen)
                }
                65 -> {
                    selected(number.id)
                    press("Operation:")
                    check(inspector().isMenuOpen)
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                    check(!inspector().isMenuOpen && mc.screen === editor)
                    canvas().focusNode(vector.id)
                }
                75 -> click(requireNotNull(canvas().nodeHeaderPoint(vector.id)))
                85 -> {
                    selected(vector.id)
                    val fields = inspector().controls().filterIsInstance<EditBox>()
                    check(fields.size == 3) { "Inspector did not follow vector selection" }
                    click(fields.last())
                    click(fields.first())
                    fields.first().value = ""
                    "7.25".forEach { check(editor.charTyped(it, 0)) { "Changing inspector fields lost text focus" } }
                    check((current(vector.id).params["a_1"] as Number).toDouble() == 7.25)
                    check(editor.keyPressed(GLFW.GLFW_KEY_TAB, 0, 0))
                    check(fields[1].isFocused) { "Tab did not advance to the next vector component" }
                    check(editor.keyPressed(GLFW.GLFW_KEY_TAB, 0, GLFW.GLFW_MOD_SHIFT))
                    check(fields[0].isFocused) { "Shift+Tab did not return to the previous vector component" }
                    editor.inspectSelection()
                    check(inspector().hasTextFocus) { "Inspector toolbar action lost field focus" }
                    shot("04-vector-selection")
                    recordingSource = requireNotNull(editor.doc()).source
                    press("Aufzeichnung")
                }
                95 -> {
                    selected(vector.id)
                    val log = inspector().controls().filterIsInstance<Checkbox>().first { it.message.string == "Log" }
                    click(log)
                    check(requireNotNull(editor.doc()).recordings[vector.id]?.get("enter")?.log == true)
                    check(requireNotNull(editor.doc()).source == recordingSource) { "Recording change altered Lua" }
                    check(ProjectCodec.copy(requireNotNull(editor.session.draft)).files.documents.single().recordings == requireNotNull(editor.doc()).recordings)
                }
                100 -> shot("05-recording-in-column")
                105 -> {
                    // Clear both shared selection holders, as when the graph selection is cleared.
                    canvas().selectedNodeId = null
                    editor.session.selectedNode = null
                }
                115 -> {
                    bounds()
                    check(editor.session.selectedNode == null && canvas().selectedNodeId == null)
                    check(inspector().controls().none { it is EditBox || it is Checkbox }) { "Inspector retained stale node controls" }
                    shot("06-cleared-selection")
                    canvas().selectedNodeId = number.id
                    editor.session.selectedNode = number.id
                    canvas().focusNode(number.id)
                    mc.options.guiScale().set(4)
                    mc.resizeDisplay()
                }
                130 -> {
                    bounds()
                    check(editor.session.selectedNode == number.id && canvas().selectedNodeId == number.id)
                    shot("07-compact-inspector")
                    val pane = inspector()
                    val before = canvas().viewport()
                    check(editor.mouseScrolled(pane.x + pane.width / 2.0, pane.y + pane.height / 2.0, 0.0, -20.0))
                    check(canvas().viewport() == before) { "Scrolling inspector zoomed the canvas" }
                    val actions = pane.controls().filterIsInstance<Button>().single { it.message.string.startsWith("Aktionen") }
                    check(actions.y >= pane.y && actions.y + actions.height <= pane.y + pane.height) { "Compact inspector footer cannot be reached by scrolling" }
                    mc.options.guiScale().set(2)
                    mc.resizeDisplay()
                }
                145 -> {
                    bounds()
                    val graph = canvas()
                    click(graph.x + 18.0 to graph.y + graph.height - 18.0, 1)
                    check(graph.isMenuOpen)
                    check(graph.menuItemPoint("Knoten hinzufügen") != null) { "Context menu is missing the node catalog" }
                    check(graph.menuItemPoint("Knoten suchen …") != null) { "Context menu is missing node search" }
                    check(graph.menuItemPoint("Einpassen") != null)
                }
                150 -> shot("08-context-node-catalog")
                155 -> click(requireNotNull(canvas().menuItemPoint("Knoten suchen …")))
                165 -> {
                    check(canvas().isMenuOpen)
                    "Text".forEach { check(editor.charTyped(it, 0)) }
                    check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(requireNotNull(editor.currentGraph()).nodes.count { it.type.value == "literal.string" } == 1)
                }
                175 -> {
                    bounds()
                    check(requireNotNull(editor.currentGraph()).nodes.size == 4)
                    check(requireNotNull(editor.currentGraph()).dataConnections.single() == DataEdge(PinRef(number.id, "result"), PinRef(assignment.id, "value")))
                    shot("09-context-inserted")
                    println("SIDEBAR_UI_SUCCESS: persistent right inspector, live selection/properties/Lua, focus-isolated shortcuts, dropdown/Escape, recordings/codec, empty selection, compact bounds and context catalog/search passed")
                    finished = true
                    mc.stop()
                }
            }
        } catch (failure: Throwable) {
            println("SIDEBAR_UI_FAILURE at tick $ticks")
            failure.printStackTrace()
            if (opened) shot("failure-$ticks")
            finished = true
            mc.stop()
        }
    }
}
