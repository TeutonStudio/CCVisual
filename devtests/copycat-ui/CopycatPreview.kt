package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.*
import dev.teutonstudio.ccvisual.project.*
import dev.teutonstudio.ccvisual.registry.ModBlocks
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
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

@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object CopycatPreview {
    private var opened = false
    private var finished = false
    private var ticks = 0
    private var lastAdvance = 0L
    private lateinit var editor: EditorScreen
    private lateinit var row: UUID
    private lateinit var integer: UUID
    private val mc get() = Minecraft.getInstance()
    private val output get() = File(System.getProperty("ccvisual.copycatUiOutput"))
    private fun canvas() = editor.children().filterIsInstance<NodeGraphCanvas>().single()
    private fun inspector() = editor.children().filterIsInstance<NodeInspectorPanel>().single()
    private fun click(widget: AbstractWidget) {
        val x = widget.x + widget.width / 2.0
        val y = widget.y + widget.height / 2.0
        val screen = requireNotNull(mc.screen)
        screen.mouseMoved(x, y); check(screen.mouseClicked(x, y, 0)); screen.mouseReleased(x, y, 0)
    }
    private fun press(prefix: String) = click(inspector().controls().filterIsInstance<Button>().first { it.message.string.startsWith(prefix) })
    private fun select(id: UUID) {
        editor.selectNode(id); canvas().focusNode(id, 0.85)
    }
    private fun shot(name: String) = Screenshot.grab(output, name + ".png", mc.mainRenderTarget) { println("COPYCAT_UI_SCREENSHOT " + name + ": " + it) }
    private fun current(id: UUID) = requireNotNull(editor.currentGraph()).nodes.single { it.id == id }

    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.copycatUiOutput") == null) return
        if (finished) return
        try {
            if (!opened && mc.screen is TitleScreen && mc.overlay == null) {
                opened = true
                output.mkdirs()
                mc.options.guiScale().set(2); mc.resizeDisplay()
                val graph = CopycatExamples.building()
                row = graph.nodes.single { it.type.value == "building.repeat_segment" }.id
                integer = graph.nodes.single { it.type.value == "literal.integer" }.id
                editor = EditorScreen(ScriptComputerBlockEntity(BlockPos.ZERO, ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState()))
                EditorScreen::class.java.getDeclaredField("initializedRequest").also { it.isAccessible = true; it.setBoolean(editor, true) }
                editor.session.receive(UUID.randomUUID(), true, LuaProject.create("CCVisual · Copycat-Gebäude", graph = graph), "Copycat-Abnahme")
                editor.session.graphMode = true
                mc.setScreen(editor)
                editor.children().filterIsInstance<Button>().single { it.message.string == "Inspektor" }.onPress()
            }
            if (!opened) return
            // Several game ticks can run before one rendered frame during startup.
            // Give every action and screenshot a real frame to become visible.
            val now = System.nanoTime()
            if (now - lastAdvance < 100_000_000L) return
            lastAdvance = now
            ticks++
            when (ticks) {
                10 -> select(row)
                20 -> {
                    val count = inspector().controls().filterIsInstance<Button>().single { it.message.string.startsWith("Anzahl:") }
                    check(!count.active && "verbunden" in count.message.string)
                    check(editor.registry().resolve(current(row))!!.pins.filterIsInstance<DataPin>().single { it.id == "count" }.dataType == DataType.INTEGER)
                }
                25 -> shot("01-segment-und-ganzzahl")
                30 -> {
                    val graph = requireNotNull(editor.currentGraph())
                    editor.editCurrentGraph(graph.copy(dataConnections = graph.dataConnections.filterNot { it.to == PinRef(row, "count") }))
                }
                40 -> press("Anzahl:")
                50 -> {
                    val screen = editor.activePage as TextInputScreen
                    check(mc.screen === editor)
                    val field = screen.children().filterIsInstance<EditBox>().single()
                    field.value = "3.5"; check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(editor.activePage === screen) { "Fractional count was accepted" }
                    field.value = "4"; check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(mc.screen === editor)
                }
                60 -> {
                    check((current(row).params["count"] as Number).toInt() == 4)
                    check("[\"count\"] = 4" in requireNotNull(editor.doc()).source)
                    val graph = requireNotNull(editor.currentGraph())
                    editor.editCurrentGraph(graph.copy(nodes = graph.nodes.map { if (it.id == row) it.copy(params = it.params + ("count" to 3)) else it }))
                    select(integer)
                }
                70 -> { shot("02-ganzzahl-inspektor"); press("Ganzzahl:") }
                80 -> {
                    val screen = editor.activePage as TextInputScreen
                    check(mc.screen === editor)
                    val field = screen.children().filterIsInstance<EditBox>().single()
                    field.value = "1.25"; editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0)
                    check(editor.activePage === screen)
                    field.value = "5"; editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0)
                    check(mc.screen === editor && current(integer).params["value"] == 5)
                }
                90 -> canvas().openInsertMenu()
                100 -> {
                    "Segmente reihen".forEach { check(editor.charTyped(it, 0)) }
                }
                105 -> shot("03-knotensuche")
                110 -> {
                    check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(editor.currentGraph()!!.nodes.count { it.type.value == "building.repeat_segment" } == 2)
                    check(ProjectCodec.copy(requireNotNull(editor.session.draft)).files.documents.first().graph == editor.doc()!!.graph)
                }
                120 -> {
                    editor.editCurrentGraph(CopycatExamples.form())
                    canvas().zoomToFit()
                }
                130 -> { shot("04-copycat-form"); mc.options.guiScale().set(4); mc.resizeDisplay(); editor.show(ProjectStarterScreen(editor)) }
                140 -> {
                    val screen = requireNotNull(mc.screen)
                    requireNotNull(editor.activePage).children().filterIsInstance<AbstractWidget>().filter { it.visible }.forEach {
                        check(it.y >= 0 && it.y + it.height <= screen.height) { "Template control overflows: " + it.message.string }
                    }
                    shot("05-kompakte-vorlagen")
                    println("COPYCAT_UI_SUCCESS: typed segment/integer sockets, connected inspector, fractional rejection, integer edits, Lua regeneration, search insertion, persistence, form graph and compact templates passed")
                    finished = true
                    mc.stop()
                }
            }
        } catch (failure: Throwable) {
            println("COPYCAT_UI_FAILURE at tick " + ticks)
            failure.printStackTrace()
            if (opened) shot("failure-" + ticks)
            finished = true
            mc.stop()
        }
    }
}
