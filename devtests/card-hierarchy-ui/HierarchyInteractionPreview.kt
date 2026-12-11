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
import org.lwjgl.glfw.GLFW
import java.io.File
import java.util.UUID

/** Opt-in screen routing acceptance, including the native KilaGraph navigation callbacks. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object HierarchyInteractionPreview {
    private var opened = false
    private var ticks = 0
    private lateinit var editor: EditorScreen
    private lateinit var script: UUID
    private lateinit var method: UUID
    private var createdRoot: UUID? = null
    private val outer = UUID.fromString("10000000-0000-0000-0000-000000000001")
    private val inner = UUID.fromString("10000000-0000-0000-0000-000000000002")
    private val mc get() = Minecraft.getInstance()
    private val screen get() = requireNotNull(mc.screen)
    private val output get() = File(System.getProperty("ccvisual.hierarchyUiOutput"))
    private fun canvas() = editor.children().filterIsInstance<NodeGraphCanvas>().single()
    private fun widgets() = editor.activePage?.children().orEmpty() + screen.children()
    private fun press(prefix: String) = widgets().filterIsInstance<Button>()
        .first { it.message.string.trimStart { character -> character.isWhitespace() || character == '›' }.startsWith(prefix) }.onPress()
    private fun choose(index: Int) {
        repeat(index) { check(screen.keyPressed(GLFW.GLFW_KEY_DOWN, 0, 0)) }
        check(screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
    }
    private fun text(value: String) {
        value.forEach { check(screen.charTyped(it, 0)) }
        check(screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
    }
    private fun activate(id: UUID) {
        val c = canvas()
        val point = requireNotNull(c.nodeHeaderPoint(id))
        repeat(2) {
            editor.mouseMoved(point.first, point.second)
            val consumed = editor.mouseClicked(point.first, point.second, 0)
            check(consumed)
            editor.mouseReleased(point.first, point.second, 0)
        }
    }
    private fun shot(name: String) = Screenshot.grab(output, "$name.png", mc.mainRenderTarget) {
        println("HIERARCHY_UI_SCREENSHOT $name: $it")
    }
    private fun bounds() {
        widgets().filterIsInstance<Button>().forEach { button ->
            check(button.x >= 0 && button.x + button.width <= screen.width) { "Horizontal overflow: ${button.message.string}" }
            check(button.y >= 0 && button.y + button.height <= screen.height) { "Vertical overflow: ${button.message.string}" }
        }
    }
    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.hierarchyUiOutput") == null) return
        try {
            if (!opened && mc.screen is TitleScreen && mc.overlay == null) {
                opened = true
                File(output, "screenshots").mkdirs()
                mc.options.guiScale().set(2); mc.resizeDisplay()
                var project = LuaProjectImporter.import("Kartenhierarchie · Integration", mapOf(
                    "main.lua" to "",
                    "lib/methods.lua" to "function echo(value)\n return value\nend\n",
                ), "main.lua")
                script = project.files.documents.single { it.path == "lib/methods.lua" }.id
                method = project.files.documents.single { it.id == script }.functionCards.single().id
                project = ProjectOperations.addGroup(project, "System", id = outer)
                project = ProjectOperations.addGroup(project, "Steuerung", outer, inner)
                project = ProjectOperations.moveDocument(project, script, inner)
                editor = EditorScreen(ScriptComputerBlockEntity(BlockPos.ZERO, ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState()))
                EditorScreen::class.java.getDeclaredField("initializedRequest").also { it.isAccessible = true; it.setBoolean(editor, true) }
                editor.session.receive(UUID.randomUUID(), true, project, "Hierarchieprüfung")
                editor.session.graphMode = true; editor.session.hierarchyOverview = true
                mc.setScreen(editor)
            }
            if (!opened) return
            ticks++
            when (ticks) {
                15 -> { bounds(); check(editor.currentGraph()!!.nodes.any { it.id == outer && it.type.value == "card.group" }); shot("01-project-cards") }
                25 -> { activate(outer); check(editor.session.selectedGroup == outer) }
                35 -> { activate(inner); check(editor.session.selectedGroup == inner); shot("02-nested-group") }
                45 -> { activate(script); check(!editor.session.hierarchyOverview && editor.session.selectedDocument == script) }
                55 -> {
                    val definition = editor.currentGraph()!!.nodes.single { it.params["functionId"]?.toString() == method.toString() }
                    activate(definition.id)
                }
                65 -> {
                    check(editor.session.selectedFunction == method)
                    val graph = editor.currentGraph()!!
                    val input = graph.nodes.single { it.type.value == "function.input" }
                    val outputNode = graph.nodes.single { it.type.value == "function.output" }
                    check(canvas().portPoint(input.id, "next", PinDirection.OUTPUT) != null)
                    check(canvas().portPoint(outputNode.id, "in", PinDirection.INPUT) != null)
                    shot("03-method-boundaries")
                    press("↑ Karten")
                    check(editor.session.selectedFunction == null && !editor.session.hierarchyOverview)
                }
                75 -> { press("↑ Karten"); check(editor.session.hierarchyOverview && editor.session.selectedGroup == inner); activate(script) }
                85 -> {
                    // Filesystem selection must leave the group overview.
                    editor.selectGroup(inner)
                    editor.switchWorkspace(Workspace.FILES)
                    press("v lib/")
                    press("* main.lua")
                    check(!editor.session.hierarchyOverview && editor.doc()!!.path == "main.lua")
                    editor.selectGroup(inner)
                    editor.session.selectedNode = script
                    check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(screen === editor && editor.activePage is CardHierarchyScreen)
                    check(widgets().filterIsInstance<EditorButton>().single { it.selected }.message.string.contains("lib/methods.lua"))
                }
                95 -> {
                    press("+ Gruppe"); choose(0); text("Neue Wurzel")
                    val group = editor.session.draft!!.files.cardGroups.single { it.name == "Neue Wurzel" }
                    check(group.parentId == null); createdRoot = group.id
                    press("+ Gruppe"); choose(1); text("Untergruppe")
                    check(editor.session.draft!!.files.cardGroups.single { it.name == "Untergruppe" }.parentId == createdRoot)
                }
                105 -> {
                    press("Skript · lib/methods.lua")
                    press("Kartenaktionen"); choose(1)
                    check(screen === editor && editor.activePage is CardMoveScreen)
                    press("Projektwurzel")
                    check(editor.session.draft!!.files.documentGroups[script] == null)
                    check(screen === editor && editor.activePage is CardHierarchyScreen); bounds(); shot("04-hierarchy-manager")
                }
                115 -> {
                    press("Gruppe · System"); press("Kartenaktionen"); choose(3)
                    check(editor.session.draft!!.files.cardGroups.none { it.id == outer })
                    check(editor.session.draft!!.files.cardGroups.single { it.id == inner }.parentId == null)
                    check(editor.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0))
                    editor.selectGroup()
                    press("Kartenhierarchie · Integration")
                    "Gruppenansicht als Lua-Paket".forEach { check(editor.charTyped(it, 0)) }
                    check(editor.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
                    check(screen === editor && editor.activePage is CardPackageScreen)
                    val preview = widgets().filterIsInstance<LuaEditorWidget>().single()
                    val source = preview.value
                    check(!screen.charTyped('x', 0)); screen.keyPressed(GLFW.GLFW_KEY_BACKSPACE, 0, 0)
                    check(preview.value == source && LuaSource.syntaxError(source) == null)
                    bounds(); shot("05-lua-package")
                }
                125 -> {
                    ProjectCodec.validate(requireNotNull(editor.session.draft))
                    println("HIERARCHY_UI_SUCCESS: native group/script/method navigation, boundary ports, parent navigation, file manager state, inspector selection, root/subgroup creation, script move, group dissolve and read-only Lua package passed")
                    mc.stop()
                }
            }
        } catch (error: Throwable) {
            println("HIERARCHY_UI_FAILURE at tick $ticks")
            error.printStackTrace()
            if (opened) shot("failure-$ticks")
            mc.stop()
        }
    }
}
