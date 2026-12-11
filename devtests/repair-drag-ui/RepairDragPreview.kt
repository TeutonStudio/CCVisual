package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.*
import dev.teutonstudio.ccvisual.network.GraphNetwork
import dev.teutonstudio.ccvisual.network.ProjectSnapshotPayload
import dev.teutonstudio.ccvisual.project.*
import dev.teutonstudio.ccvisual.registry.ModBlocks
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.components.Button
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

/** Real screen input across rendered frames, including a quick click followed by a drag. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object RepairDragPreview {
    private var ticks = 0
    private var opened = false
    private lateinit var editor: EditorScreen
    private lateinit var draggingCanvas: NodeGraphCanvas
    private lateinit var remoteProject: LuaProject
    private val raw = Node(type = NodeTypeId("raw.lua"), position = Vec2(40.0, 40.0), params = mapOf("code" to "local broken ="))
    private val unknown = Node(type = NodeTypeId("missing.node"), position = Vec2(330.0, 40.0))
    private var down = 0.0 to 0.0
    private var previous = down
    private var position = raw.position
    private var committedPosition = raw.position
    private val brokenEdge = ExecEdge(PinRef(raw.id, "next"), PinRef(unknown.id, "in"))
    private val view = GraphViewportTransform(0.8, 32.0, 24.0)
    private val mc get() = Minecraft.getInstance()
    private val output get() = File(System.getProperty("ccvisual.repairDragUiOutput"))
    private fun canvas() = editor.children().filterIsInstance<NodeGraphCanvas>().single()
    private fun node() = editor.currentGraph()!!.nodes.single { it.id == raw.id }
    private fun shot(name: String) = Screenshot.grab(output, "$name.png", mc.mainRenderTarget) {
        println("REPAIR_DRAG_UI_SCREENSHOT $name: $it")
    }
    private fun press(prefix: String) {
        val controls = editor.activePage?.children().orEmpty() + editor.children() +
            editor.children().filterIsInstance<NodeInspectorPanel>().singleOrNull()?.controls().orEmpty()
        controls.filterIsInstance<Button>().first { it.message.string.startsWith(prefix) }.onPress()
    }
    private fun pointerDown() {
        draggingCanvas = canvas()
        down = requireNotNull(draggingCanvas.nodeHeaderPoint(raw.id))
        previous = down
        position = node().position
        editor.mouseMoved(down.first, down.second)
        check(editor.mouseClicked(down.first, down.second, 0))
        check(editor.focused === draggingCanvas) { "Canvas lost focus on pointer press" }
    }
    private fun move(step: Int) {
        val next = down.first + 8 * step to down.second + 6 * step
        editor.mouseMoved(next.first, next.second)
        check(editor.mouseDragged(next.first, next.second, 0, next.first - previous.first, next.second - previous.second))
        previous = next
        check(canvas() === draggingCanvas) { "Canvas rebuilt during pointer gesture" }
        check(editor.focused === draggingCanvas) { "Quick second press opened inspector during drag" }
    }
    private fun release() {
        editor.mouseReleased(previous.first, previous.second, 0)
        check(node().position.x > position.x + 10 && node().position.y > position.y + 5) {
            "Drag did not move the node: ${node().position}, before $position"
        }
        committedPosition = node().position
        check(editor.currentGraph()!!.execConnections == listOf(brokenEdge)) { "Moving dropped an unprojectable connection" }
        check(!draggingCanvas.isInteracting)
    }
    private fun checkView() {
        val current = canvas().viewport()
        check(node().position == committedPosition) { "Committed node position reset after rendering" }
        check(abs(current.zoom - view.zoom) < 0.0001 && abs(current.panX - view.panX) < 0.01 && abs(current.panY - view.panY) < 0.01) {
            "Viewport reset after native ticks: $current, expected $view"
        }
    }
    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.repairDragUiOutput") == null) return
        try {
            if (!opened && mc.screen is TitleScreen && mc.overlay == null) {
                opened = true
                output.mkdirs()
                mc.options.guiScale().set(2); mc.resizeDisplay()
                val document = ProjectDocument(path = "main.lua", source = "local broken =", graph = NodeGraph(listOf(raw, unknown), listOf(brokenEdge)))
                val project = LuaProject(files = ProjectFiles(listOf(document), document.id))
                remoteProject = project.copy(revision = 1, name = "Serveränderung während Drag")
                editor = EditorScreen(ScriptComputerBlockEntity(BlockPos.ZERO, ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState()))
                EditorScreen::class.java.getDeclaredField("initializedRequest").also { it.isAccessible = true; it.setBoolean(editor, true) }
                editor.session.receive(UUID.randomUUID(), true, project, "Fehler im Graph korrigieren")
                mc.setScreen(editor)
                press("Inspektor")
            }
            if (!opened) return
            ticks++
            when (ticks) {
                10 -> {
                    check(LuaSource.syntaxError(editor.doc()!!.source) != null)
                    check(!GraphValidator.isValid(editor.currentGraph()!!))
                    check(editor.keyPressed(GLFW.GLFW_KEY_INSERT, 0, 0))
                    check(canvas().isMenuOpen)
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                    canvas().restoreViewport(view)
                }
                20 -> {
                    val point = requireNotNull(canvas().nodeHeaderPoint(raw.id))
                    editor.mouseMoved(point.first, point.second)
                    editor.mouseClicked(point.first, point.second, 0)
                    editor.mouseReleased(point.first, point.second, 0)
                }
                21 -> pointerDown()
                22 -> move(1)
                23 -> {
                    move(2)
                    GraphNetwork.onSnapshot!!.invoke(ProjectSnapshotPayload(BlockPos.ZERO, UUID(0, 0), true, "Remote update", ProjectCodec.encode(remoteProject)))
                    check(editor.session.remote!!.revision == 0) { "Remote snapshot applied before move reached the draft" }
                    editor.refresh()
                }
                24 -> { move(3); check(canvas() === draggingCanvas) }
                25 -> release()
                32 -> {
                    check(editor.session.conflict && editor.session.remote!!.revision == 1)
                    check(editor.session.draft!!.name != remoteProject.name)
                    check(editor.activePage is ProjectConflictScreen)
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                    checkView()
                    shot("01-invalid-lua-drag")
                }
                35 -> pointerDown()
                36 -> move(1)
                37 -> move(2)
                38 -> move(3)
                39 -> release()
                46 -> {
                    checkView()
                    canvas().selectedNodeId = unknown.id
                    editor.session.selectedNode = unknown.id
                    canvas().deleteSelected()
                    check(editor.currentGraph()!!.nodes.none { it.id == unknown.id })
                }
                48 -> {
                    pointerDown()
                    check(editor.keyPressed(GLFW.GLFW_KEY_P, 0, GLFW.GLFW_MOD_CONTROL))
                    editor.mouseReleased(down.first, down.second, 0)
                    check(!draggingCanvas.isInteracting) { "Opening a menu swallowed pointer release" }
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                }
                55 -> {
                    checkView()
                    editor.selectNode(raw.id)
                    press("Eigenschaften"); press("code:")
                    check(mc.screen === editor && editor.activePage is TextInputScreen)
                    requireNotNull(editor.activePage).children().filterIsInstance<LuaEditorWidget>().single().setValue("local broken = 42")
                    press("Übernehmen")
                    check(mc.screen === editor)
                    check(LuaSource.syntaxError(editor.doc()!!.source) == null)
                    check(editor.doc()!!.source.contains("local broken = 42"))
                    check(ProjectCodec.copy(editor.session.draft!!).files == editor.session.draft!!.files)
                }
                65 -> {
                    checkView()
                    check(editor.keyPressed(GLFW.GLFW_KEY_INSERT, 0, 0))
                    "Text ausgeben".forEach { editor.charTyped(it, 0) }
                    editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0)
                    check(editor.currentGraph()!!.nodes.size == 2)
                }
                75 -> {
                    checkView(); shot("02-repaired-in-graph")
                    println("REPAIR_DRAG_UI_SUCCESS: invalid Lua and semantic errors remain editable, quick click-drag across frames, deferred rebuild, repeated movement, viewport retention, delete, inspector repair, codec and insertion passed")
                    mc.stop()
                }
            }
        } catch (error: Throwable) {
            println("REPAIR_DRAG_UI_FAILURE at tick $ticks")
            error.printStackTrace()
            if (opened) shot("failure-$ticks")
            mc.stop()
        }
    }
}
