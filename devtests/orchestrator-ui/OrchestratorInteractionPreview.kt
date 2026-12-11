package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.*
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
import java.io.File
import java.util.UUID

/** Tests the public authoring workflow through real screen/widget input. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object OrchestratorInteractionPreview {
    private var opened = false
    private var ticks = 0
    private lateinit var editor: EditorScreen
    private val mc get() = Minecraft.getInstance()
    private val screen get() = requireNotNull(mc.screen)
    private val output get() = File(System.getProperty("ccvisual.orchestratorUiOutput"))
    private fun canvas() = editor.children().filterIsInstance<NodeGraphCanvas>().single()
    private fun widgets() = editor.activePage?.children().orEmpty() + screen.children()
    private fun press(prefix: String) = widgets().filterIsInstance<Button>().first { it.message.string.startsWith(prefix) }.onPress()
    private fun menu(query: String) {
        press("Neu / Import")
        query.forEach { check(screen.charTyped(it, 0)) }
        check(screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0, 0))
    }
    private fun bounds() {
        widgets().filterIsInstance<Button>().forEach {
            check(it.x >= 0 && it.x + it.width <= screen.width) { "Horizontal overflow: ${it.message.string}" }
            check(it.y >= 0 && it.y + it.height <= screen.height) { "Vertical overflow: ${it.message.string}" }
        }
    }
    private fun shot(name: String) = Screenshot.grab(output, "$name.png", mc.mainRenderTarget) { println("ORCHESTRATOR_UI_SCREENSHOT $name: $it") }

    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.orchestratorUiOutput") == null) return
        try {
            if (!opened && screen is TitleScreen && mc.overlay == null) {
                opened = true
                File(output, "screenshots").mkdirs()
                mc.options.guiScale().set(2); mc.resizeDisplay()
                val project = LuaProject.create(name = "CCVisual · Visuell programmieren")
                editor = EditorScreen(ScriptComputerBlockEntity(BlockPos.ZERO, ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState()))
                EditorScreen::class.java.getDeclaredField("initializedRequest").also { it.isAccessible = true; it.setBoolean(editor, true) }
                editor.session.receive(UUID.randomUUID(), true, project, "Orchestrator-Abnahme")
                mc.setScreen(editor)
            }
            if (!opened) return
            ticks++
            when (ticks) {
                15 -> { bounds(); menu("Aus Vorlage hinzufügen"); check(screen === editor && editor.activePage is ProjectStarterScreen) }
                25 -> { bounds(); shot("01-templates") }
                35 -> { press("Hinzufügen"); check(screen === editor) }
                45 -> {
                    check(editor.doc()!!.path == "examples/hello.lua")
                    check(editor.doc()!!.graph.nodes.any { it.type.value == "terminal.print" })
                    check(editor.session.draft!!.files.entrypoint == editor.doc()!!.id)
                    check(ProjectCodec.copy(editor.session.draft!!) == editor.session.draft)
                    bounds(); shot("02-hello-graph")
                }
                55 -> { press("Rückgängig"); check(editor.session.draft!!.files.documents.size == 1) }
                65 -> { press("Wiederholen"); check(editor.session.draft!!.files.documents.size == 2); editor.selectDocument(editor.session.draft!!.files.entrypoint) }
                75 -> {
                    val c = canvas()
                    c.selectAllNodes(); check(c.selectedNodeIds.size == 2)
                    c.copySelected(); c.duplicateSelected()
                    check(editor.currentGraph()!!.nodes.size == 4)
                    check(editor.currentGraph()!!.execConnections.size == 2)
                }
                85 -> { bounds(); shot("03-duplicate"); press("Rückgängig"); check(editor.currentGraph()!!.nodes.size == 2) }
                95 -> { menu("Neue Funktion"); check(screen === editor && editor.activePage is ProjectFunctionScreen) }
                105 -> { bounds(); shot("04-create-function"); press("Erstellen") }
                115 -> {
                    check(screen === editor)
                    val card = requireNotNull(editor.card())
                    check(card.symbol == "meineFunktion")
                    check(card.parameters.size == 1 && card.returns.size == 1)
                    check(editor.currentGraph()!!.nodes.map { it.type.value }.toSet() == setOf("function.input", "function.output"))
                    bounds(); shot("05-function-graph")
                }
                125 -> { press("Transfer"); check(screen === editor && editor.activePage is MediaTransferScreen) }
                135 -> { bounds(); shot("06-export"); press("Lua-Installer kopieren"); check(mc.keyboardHandler.clipboard.contains("local files =")) }
                145 -> { mc.options.guiScale().set(4); mc.resizeDisplay(); bounds() }
                155 -> { shot("07-compact-export"); press("Graph"); menu("Aus Vorlage hinzufügen") }
                165 -> { bounds(); shot("08-compact-templates"); press("Abbrechen"); menu("Neue Funktion") }
                175 -> { bounds(); shot("09-compact-function"); press("Abbrechen") }
                185 -> {
                    bounds()
                    println("ORCHESTRATOR_UI_SUCCESS: templates, editable graphs, entrypoint, project history, multi-selection, duplicate internal wires, function creation, typed boundaries, offline installer and compact layouts passed")
                    mc.stop()
                }
            }
        } catch (failure: Throwable) {
            println("ORCHESTRATOR_UI_FAILURE at tick $ticks")
            failure.printStackTrace()
            if (opened) shot("failure-$ticks")
            mc.stop()
        }
    }
}
