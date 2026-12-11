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

/** Opt-in development-client interaction test, excluded from normal builds. */
@EventBusSubscriber(modid = "ccvisual", value = [Dist.CLIENT])
object MathPreview {
    private val output get() = File(System.getProperty("ccvisual.mathUiOutput"))
    private var ticks = 0
    private var opened = false
    private lateinit var editor: EditorScreen
    private lateinit var block: ScriptComputerBlockEntity
    private lateinit var number: Node
    private lateinit var vector: Node
    private lateinit var matrix: Node
    private fun inspector() = editor.children().filterIsInstance<NodeInspectorPanel>().single()
    private fun controls(): List<AbstractWidget> =
        Minecraft.getInstance().screen!!.children().filterIsInstance<AbstractWidget>() + inspector().controls()
    private fun press(prefix: String) {
        controls().filterIsInstance<Button>().first { it.message.string.startsWith(prefix) }.onPress()
    }
    private fun chooseNext(prefix: String) {
        press(prefix)
        val screen = Minecraft.getInstance().screen!!
        check(screen.keyPressed(GLFW.GLFW_KEY_DOWN, 0, 0))
        check(screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0))
    }
    private fun pageButton(label: String) = controls().filterIsInstance<Button>()
        .first { it.message.string == label }
    private fun shot(name: String) {
        val mc = Minecraft.getInstance()
        Screenshot.grab(output, "$name.png", mc.mainRenderTarget) { println("MATH_UI_SCREENSHOT $name: $it") }
    }
    private fun openInspector(node: Node) {
        editor.selectNode(node.id)
        if (editor.children().none { it is NodeInspectorPanel }) {
            editor.children().filterIsInstance<Button>().single { it.message.string == "Inspektor" }.onPress()
        }
        press("Eigenschaften")
        check(Minecraft.getInstance().screen === editor)
    }
    private fun current(id: UUID) = editor.doc()!!.graph.nodes.single { it.id == id }
    @SubscribeEvent fun tick(event: ClientTickEvent.Post) {
        if (System.getProperty("ccvisual.mathUiOutput") == null) return
        val mc = Minecraft.getInstance()
        try {
            if (!opened && mc.screen is TitleScreen && mc.overlay == null) {
                opened = true
                File(output,"screenshots").mkdirs()
                mc.options.guiScale().set(2); mc.resizeDisplay()
                number = Node(type=NodeTypeId("math.number"),position=Vec2(15.0,400.0),params=MathNodes.defaults(NodeTypeId("math.number")))
                vector = Node(type=NodeTypeId("math.vector"),position=Vec2(15.0,210.0),params=MathNodes.defaults(NodeTypeId("math.vector")) + ("operation" to "length"))
                matrix = Node(type=NodeTypeId("math.matrix"),position=Vec2(15.0,20.0),params=MathNodes.defaults(NodeTypeId("math.matrix")) + ("operation" to "matvec"))
                block = ScriptComputerBlockEntity(BlockPos.ZERO,ModBlocks.SCRIPT_COMPUTER.get().defaultBlockState())
                editor = EditorScreen(block)
                EditorScreen::class.java.getDeclaredField("initializedRequest").also { it.isAccessible = true; it.setBoolean(editor,true) }
                editor.session.receive(UUID.randomUUID(),true,LuaProject.create("Rechnerprüfung",graph=NodeGraph(listOf(number,vector,matrix))),"Entwicklungsclient: Rechner und Verkabelung")
                editor.session.graphMode = true
                mc.setScreen(editor)
                editor.children().filterIsInstance<NodeGraphCanvas>().single().zoomToFit()
            }
            if (!opened) return
            ticks++
            when (ticks) {
                20 -> {
                    val canvas = editor.children().filterIsInstance<NodeGraphCanvas>().single()
                    fun connect(from: Node, to: Node) {
                        // Use the real rendered pin positions, including the fitted viewport.
                        val output = requireNotNull(canvas.portPoint(from.id, "result", PinDirection.OUTPUT))
                        val input = requireNotNull(canvas.portPoint(to.id, "a", PinDirection.INPUT))
                        editor.mouseMoved(output.first, output.second)
                        check(editor.mouseClicked(output.first, output.second, 0))
                        var previous = output
                        for (step in 1..5) {
                            val next = output.first + (input.first - output.first) * step / 5 to
                                output.second + (input.second - output.second) * step / 5
                            editor.mouseMoved(next.first, next.second)
                            editor.mouseDragged(next.first, next.second, 0, next.first - previous.first, next.second - previous.second)
                            previous = next
                        }
                        editor.mouseReleased(input.first, input.second, 0)
                    }
                    connect(matrix,vector); connect(vector,number)
                    check(editor.doc()!!.graph.dataConnections.size == 2)
                    canvas.zoomToFit()
                }
                35 -> shot("01-calculators-wired")
                45 -> openInspector(number)
                55 -> {
                    chooseNext("Operation:")
                    check(MathNodes.operation(current(number.id)) == "subtract")
                    controls().filterIsInstance<EditBox>().single().value = "12.5"
                    check(current(number.id).params["a"] == 12.5)
                }
                65 -> shot("02-number-inspector")
                75 -> openInspector(vector)
                85 -> {
                    // Length -> normalization changes the output to VECTOR: removes the number wire.
                    chooseNext("Operation:")
                    check(MathNodes.operation(current(vector.id)) == "normalize")
                    check(editor.doc()!!.graph.dataConnections.size == 1)
                }
                95 -> shot("03-vector-operation-change")
                105 -> openInspector(matrix)
                115 -> {
                    chooseNext("Dimension:")
                    check(MathNodes.dimension(current(matrix.id)) == 4)
                    check(MathNodes.operation(current(matrix.id)) == "add")
                    check(editor.doc()!!.graph.dataConnections.isEmpty())
                    val fields = controls().filterIsInstance<EditBox>()
                    check(fields.isNotEmpty() && fields.size % 4 == 0)
                    fields[0].value = "7.25"
                    // Short windows show the same matrix through the inspector's real pagination.
                    while (pageButton("›").active) pageButton("›").onPress()
                    controls().filterIsInstance<EditBox>().last().value = "4"
                    check(current(matrix.id).params["a_4_4"] == 4.0)
                    while (pageButton("‹").active) pageButton("‹").onPress()
                }
                125 -> shot("04-matrix-grid-4x4")
                135 -> { controls().filterIsInstance<EditBox>().first().value = "invalid" }
                145 -> shot("05-invalid-number")
                155 -> { controls().filterIsInstance<EditBox>().first().value = "7.25" }
                165 -> {
                    // Persist through the actual disk codec, then reopen the same editor session.
                    val project = ProjectOperations.version(editor.session.draft!!,"Rechnerprüfung",42)
                    val file = File(output,"project.nbt")
                    net.minecraft.nbt.NbtIo.writeCompressed(ProjectCodec.encode(project),file.toPath())
                    val loaded = ProjectCodec.decode(net.minecraft.nbt.NbtIo.readCompressed(file.toPath(),net.minecraft.nbt.NbtAccounter.unlimitedHeap()))
                    check(loaded == project)
                    editor.session.edit(loaded)
                    mc.setScreen(EditorScreen(block).also {
                        EditorScreen::class.java.getDeclaredField("initializedRequest").also { f -> f.isAccessible=true; f.setBoolean(it,true) }
                        editor = it
                    })
                    check(current(matrix.id).params["a_4_4"] == 4.0)
                    openInspector(matrix)
                }
                180 -> shot("06-reopened-matrix")
                195 -> { println("MATH_UI_SUCCESS: all calculator interactions, connections, numeric errors, NBT reload and reopening passed"); mc.stop() }
            }
        } catch (e: Throwable) { println("MATH_UI_FAILURE at tick $ticks"); e.printStackTrace(); mc.stop() }
    }
}
