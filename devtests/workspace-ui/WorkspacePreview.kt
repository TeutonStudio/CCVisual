package dev.teutonstudio.ccvisual.client

import dan200.computercraft.shared.ModRegistry
import dan200.computercraft.shared.computer.blocks.ComputerBlockEntity
import dan200.computercraft.shared.media.MountMedia
import dan200.computercraft.shared.peripheral.diskdrive.DiskDriveBlockEntity
import dev.teutonstudio.ccvisual.registry.ModBlocks
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.world.Difficulty
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameRules
import net.minecraft.world.level.GameType
import net.minecraft.world.level.LevelSettings
import net.minecraft.world.level.WorldDataConfiguration
import net.minecraft.world.level.levelgen.WorldOptions
import net.minecraft.world.level.levelgen.presets.WorldPresets
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.ClientTickEvent
import org.lwjgl.glfw.GLFW
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Exercises the common workspace and sends real project/transfer packets to an isolated local server. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object WorkspacePreview {
    private val mc get() = Minecraft.getInstance()
    private val output get() = File(System.getProperty("ccvisual.workspaceUiOutput"))
    private var step = 0
    private var ticks = 0
    private var rendered = 0L
    private lateinit var editor: EditorScreen
    private lateinit var origin: BlockPos
    private lateinit var serverWork: CompletableFuture<Void>
    private var localSource = ""

    @SubscribeEvent
    fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.workspaceUiOutput") == null || step < 0) return
        try {
            if (step > 0) check(++ticks < 950) { "Timed out: ${if (::editor.isInitialized) editor.session.message else mc.screen}" }
            when (step) {
                0 -> {
                    if (mc.screen is AccessibilityOnboardingScreen && mc.overlay == null) {
                        mc.options.onboardAccessibility = false
                        mc.setScreen(TitleScreen())
                    }
                    val title = mc.screen as? TitleScreen ?: return
                    if (mc.overlay != null) return
                    File(output, "screenshots").mkdirs()
                    mc.options.guiScale().set(2)
                    mc.options.renderDistance().set(4)
                    mc.options.simulationDistance().set(5)
                    mc.options.enableVsync().set(false)
                    mc.resizeDisplay()
                    next()
                    val settings = LevelSettings("Workspace UI", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                        GameRules(), WorldDataConfiguration.DEFAULT)
                    mc.createWorldOpenFlows().createFreshLevel("workspace-${UUID.randomUUID()}", settings, WorldOptions(7, false, false),
                        { registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions() }, title)
                }
                1 -> {
                    val player = mc.player ?: return
                    val server = mc.singleplayerServer ?: return
                    origin = player.blockPosition().east(2)
                    serverWork = server.submit {
                        val level = server.overworld()
                        level.setBlockAndUpdate(origin, ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState())
                        level.setBlockAndUpdate(origin.east(), ModRegistry.Blocks.DISK_DRIVE.get().defaultBlockState())
                        (level.getBlockEntity(origin.east()) as DiskDriveBlockEntity).setItem(0, ItemStack(ModRegistry.Items.DISK.get()))
                        level.setBlockAndUpdate(origin.west(), ModRegistry.Blocks.COMPUTER_NORMAL.get().defaultBlockState())
                    }
                    next()
                }
                2 -> {
                    if (!serverWork.isDone) return
                    serverWork.join()
                    val entity = mc.level?.getBlockEntity(origin) as? ScriptComputerBlockEntity ?: return
                    editor = EditorScreen(entity)
                    mc.setScreen(editor)
                    next()
                }
                3 -> {
                    if (editor.session.draft == null || editor.children().none { it is NodeGraphCanvas }) return
                    check(editor.width == 854 && editor.height == 480)
                    check(editor.children().none { it is NodeInspectorPanel })
                    click("Projektübersicht")
                    next()
                }
                4 -> {
                    if (!hasRendered()) return
                    shot("01-projektuebersicht")
                    editor.onFilesDrop(listOf(fixture().toPath()))
                    check(editor.activePage is GraphPackImportScreen)
                    next()
                }
                5 -> {
                    if (!hasRendered()) return
                    shot("02-graphpaket-import")
                    click("Als Entwurf übernehmen")
                    check(editor.activePage is GraphPackScreen)
                    next()
                }
                6 -> {
                    if (!hasRendered()) return
                    shot("03-graphpaket")
                    val canvas = pageWidgets().filterIsInstance<NodeGraphCanvas>().single()
                    val reference = canvas.graph.nodes.maxBy { it.position.x }
                    val point = requireNotNull(canvas.nodeHeaderPoint(reference.id))
                    repeat(2) { pointerClick(point.first, point.second) }
                    next()
                }
                7 -> {
                    if (ticks < 4) return
                    val canvas = pageWidgets().filterIsInstance<NodeGraphCanvas>().single()
                    check(canvas.graph.nodes.size == 1) { "Reference did not open its card" }
                    check(button("↑ Karte").active)
                    val point = requireNotNull(canvas.nodeHeaderPoint(canvas.graph.nodes.single().id))
                    pointerClick(point.first, point.second)
                    click("Inspektor")
                    click("Feld auswählen")
                    check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    pageWidgets().filterIsInstance<LuaEditorWidget>().single().value = "41"
                    click("Übernehmen")
                    check(editor.session.draft?.files?.graphPack?.sources()?.get("main.lua") == "return 41 + require('lib.value')")
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                    click("↑ Karte")
                    next()
                }
                8 -> {
                    if (pageWidgets().filterIsInstance<NodeGraphCanvas>().singleOrNull()?.graph?.nodes?.size != 2) return
                    click("Speichern")
                    next()
                }
                9 -> {
                    if (editor.session.pending != null || editor.session.dirty) return
                    check(editor.session.remote?.files?.graphPack != null)
                    editor = EditorScreen(editor.blockEntity)
                    mc.setScreen(editor)
                    next()
                }
                10 -> {
                    if (editor.activePage !is GraphPackScreen) return
                    check(pageWidgets().filterIsInstance<NodeGraphCanvas>().single().graph.nodes.size == 2)
                    click("Versionen")
                    click("Version anlegen")
                    check(editor.activePage is TextInputScreen)
                    "Erste Fassung".forEach { check(editor.charTyped(it, 0)) }
                    check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    next()
                }
                11 -> {
                    if (editor.session.remote?.versions?.size != 1) return
                    click("Vergleich")
                    check(editor.activePage is ProjectTextScreen)
                    next()
                }
                12 -> {
                    if (!hasRendered()) return
                    shot("04-versionsvergleich")
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                    click("Laden")
                    check(editor.activePage is ProjectRestoreScreen)
                    click("Aktuellen Entwurf ersetzen")
                    check(editor.activePage is ProjectVersionsScreen)
                    mc.options.guiScale().set(4)
                    mc.resizeDisplay()
                    check(editor.width == 427 && editor.height == 240)
                    click("Transfer")
                    click("Ziele aktualisieren")
                    next()
                }
                13 -> {
                    val target = button("Transferziel wählen")
                    if (!target.active) return
                    chooseTarget(origin.east().toShortString())
                    pageWidgets().filterIsInstance<EditBox>().single().value = "disk-test"
                    next()
                }
                14 -> {
                    if (!hasRendered()) return
                    shot("05-transfer-kompakt")
                    click("Revision ")
                    next()
                }
                15 -> {
                    if (editor.activePage?.status?.startsWith("Geschrieben: disk-test/") != true) return
                    click("Ziele aktualisieren")
                    next()
                }
                16 -> {
                    if (!button("Transferziel wählen").active) return
                    chooseTarget("Computer")
                    pageWidgets().filterIsInstance<EditBox>().single().value = "computer-test"
                    click("Revision ")
                    next()
                }
                17 -> {
                    if (editor.activePage?.status?.startsWith("Geschrieben: computer-test/") != true) return
                    val server = requireNotNull(mc.singleplayerServer)
                    serverWork = server.submit {
                        val level = server.overworld()
                        val disk = level.getBlockEntity(origin.east()) as DiskDriveBlockEntity
                        val computer = level.getBlockEntity(origin.west()) as ComputerBlockEntity
                        val diskMount = requireNotNull(MountMedia.DISK.createDataMount(disk.getItem(0), level))
                        val computerMount = requireNotNull(computer.createServerComputer().createRootMount())
                        for ((mount, directory) in listOf(diskMount to "disk-test", computerMount to "computer-test")) {
                            check(mount.exists("$directory/run.lua"))
                            check(mount.exists("$directory/project/lib/value.lua"))
                            check(mount.openForRead("$directory/project/main.lua").use { channel ->
                                val data = java.nio.ByteBuffer.allocate(128)
                                channel.read(data)
                                String(data.array(), 0, data.position())
                            } == "return 41 + require('lib.value')")
                        }
                        val station = level.getBlockEntity(origin) as ScriptComputerBlockEntity
                        val store = station.project()
                        val current = store.read()
                        store.commit(current.revision, current.copy(name = "Serverstand"), null)
                    }
                    click("Lua")
                    localSource = "print('Lokaler Entwurf')"
                    editor.children().filterIsInstance<LuaEditorWidget>().single().value = localSource
                    click("Graph")
                    check(editor.doc()?.source == localSource)
                    next()
                }
                18 -> {
                    if (!serverWork.isDone) return
                    serverWork.join()
                    click("Speichern")
                    next()
                }
                19 -> {
                    if (editor.activePage !is ProjectConflictScreen) return
                    check(editor.session.conflict && editor.doc()?.source == localSource)
                    check(mc.screen === editor)
                    click("Änderungen vergleichen")
                    check(editor.activePage is ProjectTextScreen)
                    next()
                }
                20 -> {
                    if (!hasRendered()) return
                    shot("06-konfliktvergleich-kompakt")
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                    check(editor.activePage == null)
                    click("Konflikt lösen")
                    click("Entwurf auf Serverrevision anwenden")
                    check(!editor.session.conflict && editor.session.dirty && editor.doc()?.source == localSource)
                    next()
                }
                21 -> {
                    if (!hasRendered()) return
                    editor.selectNode(editor.currentGraph()?.nodes?.firstOrNull()?.id)
                    click("Inspektor")
                    check(editor.children().any { it is NodeInspectorPanel })
                    next()
                }
                22 -> {
                    if (!hasRendered()) return
                    shot("07-inspektor-kompakt")
                    println("WORKSPACE_UI_SUCCESS: project tabs, file drop, entry and reference cards, named version, disk and computer contents, Lua retention, real revision conflict and compact overlay")
                    step = -1
                    mc.stop()
                }
            }
        } catch (failure: Throwable) {
            println("WORKSPACE_UI_FAILURE at step $step tick $ticks")
            failure.printStackTrace()
            if (::editor.isInitialized) shot("failure-$step")
            step = -1
            mc.stop()
        }
    }

    private fun next() { step++; ticks = 0; rendered = System.nanoTime() }
    private fun hasRendered() = ticks >= 4 && System.nanoTime() - rendered > 150_000_000L
    private fun shot(name: String) = Screenshot.grab(output, "$name.png", mc.mainRenderTarget) { println("WORKSPACE_UI_SCREENSHOT $name: $it") }
    private fun pageWidgets() = editor.activePage?.children().orEmpty().filterIsInstance<AbstractWidget>()
    private fun button(label: String): Button {
        val buttons = (pageWidgets() + editor.children()).filterIsInstance<Button>()
        return buttons.firstOrNull { it.message.string == label } ?: buttons.first { it.message.string.startsWith(label) }
    }
    private fun click(label: String) {
        val button = button(label)
        check(button.active) { "$label unavailable" }
        pointerClick(button.x + button.width / 2.0, button.y + button.height / 2.0)
    }
    private fun pointerClick(x: Double, y: Double) {
        check(mc.screen === editor)
        editor.mouseMoved(x, y)
        check(editor.mouseClicked(x, y, 0)) { "Click not handled at $x, $y" }
        editor.mouseReleased(x, y, 0)
    }
    private fun chooseTarget(label: String) {
        click("Transferziel wählen")
        label.forEach { check(editor.charTyped(it, 0)) }
        check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
    }

    private fun fixture(): File = File(output, "workspace.graphpack").also { file ->
        val entries = mapOf(
            "manifest.json" to """{"format":"graphstudio.graphpack","schema":1,"name":"Workspace","root":"root",
                "entrypoint":"main.lua","cards":[{"id":"root","path":"cards/0.json","name":"Einstieg","file":"main.lua"},
                {"id":"child","path":"cards/1.json","name":"Wert"}],"files":["lib/value.lua"],"requirements":[]}""",
            "cards/0.json" to """{"mode":"syntax","root":"chunk","nodes":[
                {"id":"chunk","kind":"LUA_SYNTAX","label":"Einstieg","x":0,"y":0,"output":"LUA_CHUNK",
                 "inputs":[{"id":"child","label":"Expression","type":"LUA_EXPRESSION","source":"call"}],
                 "params":{"pieces":["return "," + require('lib.value')"]}},
                {"id":"call","kind":"LUA_SYNTAX","label":"Referenz","x":220,"y":0,"reference":"child",
                 "output":"LUA_EXPRESSION","inputs":[],"params":{"pieces":[""],"inline":true}}]}""",
            "cards/1.json" to """{"mode":"syntax","root":"literal","nodes":[{"id":"literal","kind":"LUA_SYNTAX",
                 "label":"Wert","x":1,"y":2,"output":"LUA_EXPRESSION","inputs":[],"params":{"pieces":["40"]}}]}""",
            "files/lib/value.lua" to "return 2",
        )
        ZipOutputStream(file.outputStream()).use { archive ->
            entries.forEach { (name, data) ->
                archive.putNextEntry(ZipEntry(name))
                archive.write(data.encodeToByteArray())
                archive.closeEntry()
            }
        }
    }
}
