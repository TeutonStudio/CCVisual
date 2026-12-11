package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.project.LuaProjectImporter
import dev.teutonstudio.ccvisual.registry.ModBlocks
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.core.BlockPos
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.ClientTickEvent
import java.io.File
import java.util.UUID

/** Opt-in real-client acceptance; excluded from normal builds. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object HeliFunctionPreview {
    private val output get() = File(System.getProperty("ccvisual.heliUiOutput"))
    private var ticks = 0
    private var opened = false
    private lateinit var editor: EditorScreen

    private fun shot(name: String) {
        val mc = Minecraft.getInstance()
        Screenshot.grab(output, "$name.png", mc.mainRenderTarget) { println("HELI_UI_SCREENSHOT $name: $it") }
    }

    private fun openFunction(path: String, symbol: String) {
        val document = editor.session.draft!!.files.documents.single { it.path == path }
        val card = document.functionCards.single { it.symbol == symbol }
        editor.session.selectedDocument = document.id
        editor.session.selectedFunction = card.id
        editor.session.selectedNode = null
        editor.session.graphMode = true
        editor.session.definitionOverview = false
        editor.refresh()
    }

    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        try {
            if (!opened && mc.screen is TitleScreen && mc.overlay == null) {
                opened = true
                File(output, "screenshots").mkdirs()
                mc.options.guiScale().set(2); mc.resizeDisplay()
                val root = File(System.getProperty("ccvisual.heliSource"))
                val sources = root.walkTopDown().filter { file -> file.isFile && file.extension == "lua" &&
                    "tests" !in file.relativeTo(root).invariantSeparatorsPath.split('/') && file.name != "HeliSteuerungSkriptPack-install.lua" }
                    .associate { it.relativeTo(root).invariantSeparatorsPath to it.readText() }
                val project = LuaProjectImporter.import("HeliSteuerungSkriptPack", sources, "heli.lua")
                check(project.files.documents.size == 17)
                check(project.files.documents.sumOf { it.functionCards.size } == 149)
                val block = ScriptComputerBlockEntity(BlockPos.ZERO, ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState())
                editor = EditorScreen(block)
                EditorScreen::class.java.getDeclaredField("initializedRequest").also { it.isAccessible = true; it.setBoolean(editor, true) }
                editor.session.receive(UUID.randomUUID(), true, project, "Heli-Abnahme: 149 Funktionskarten")
                editor.session.selectedDocument = project.files.entrypoint
                editor.session.graphMode = true
                editor.session.definitionOverview = true
                mc.setScreen(editor)
            }
            if (!opened) return
            ticks++
            when (ticks) {
                35 -> shot("01-heli-definitionskarten")
                50 -> openFunction("hsp/control.lua", "C:update")
                70 -> shot("02-control-update")
                85 -> openFunction("hsp/io.lua", "I:output")
                105 -> shot("03-io-output")
                120 -> openFunction("hsp/ui.lua", "U.render")
                140 -> shot("04-ui-render")
                155 -> {
                    println("HELI_UI_SUCCESS: definitions overview, C:update, I:output and U.render rendered from 17 files / 149 cards")
                    mc.stop()
                }
            }
        } catch (error: Throwable) {
            error.printStackTrace(); mc.stop()
        }
    }
}
