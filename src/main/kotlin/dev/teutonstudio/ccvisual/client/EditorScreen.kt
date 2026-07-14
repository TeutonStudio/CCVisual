package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.LuaCodeGenerator
import dev.teutonstudio.ccvisual.graph.LuaGraphParser
import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.graph.NodeTypeRegistry
import dev.teutonstudio.ccvisual.network.GraphNetwork
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

class EditorScreen(private val blockEntity: ScriptComputerBlockEntity) : Screen(Component.literal("CCVisual Editor")) {
    private var mode = blockEntity.representationMode
    private var graph = blockEntity.nodeGraph
    private val registry = NodeTypeRegistry()
    private var lua: LuaEditorWidget? = null
    private var canvas: NodeGraphCanvas? = null
    private var observedSnapshot = blockEntity.clientSnapshotSequence

    override fun init() {
        clearWidgets()
        addRenderableWidget(Button.builder(Component.literal("NodeGraph")) { switch(ScriptComputerBlockEntity.RepresentationMode.NODEGRAPH) }.bounds(8, 8, 120, 20).build())
        addRenderableWidget(Button.builder(Component.literal("Lua")) { switch(ScriptComputerBlockEntity.RepresentationMode.LUA) }.bounds(134, 8, 120, 20).build())
        if (mode == ScriptComputerBlockEntity.RepresentationMode.LUA) {
            lua = LuaEditorWidget(font, 8, 36, width - 16, height - 76).also {
                it.setCharacterLimit(1_000_000); it.setValue(LuaCodeGenerator(registry).generate(graph))
                addRenderableWidget(it)
            }
        } else canvas = NodeGraphCanvas(8, 36, width - 16, height - 72, graph, registry) { updated ->
            graph = updated
            GraphNetwork.sendIntent(blockEntity, graph, mode)
        }.also { addRenderableWidget(it) }
    }

    private fun switch(target: ScriptComputerBlockEntity.RepresentationMode) {
        if (mode == ScriptComputerBlockEntity.RepresentationMode.LUA) graph = LuaGraphParser().parse(lua?.value.orEmpty())
        canvas?.let { graph = it.graph }
        mode = target
        sendIntent()
        init()
    }
    override fun onClose() {
        super.onClose()
    }
    private fun save() {
        if (mode == ScriptComputerBlockEntity.RepresentationMode.LUA) graph = LuaGraphParser().parse(lua?.value.orEmpty())
        canvas?.let { graph = it.graph }
        sendIntent()
    }
    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_S) { save(); return true }
        if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_Q || keyCode == GLFW.GLFW_KEY_ESCAPE) { super.onClose(); return true }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }
    override fun tick() {
        super.tick()
        if (blockEntity.clientSnapshotSequence != observedSnapshot) {
            observedSnapshot = blockEntity.clientSnapshotSequence
            graph = blockEntity.nodeGraph
            canvas?.graph = graph
            if (!blockEntity.lastSnapshotAccepted) canvas?.showServerRejection()
        }
    }
    private fun sendIntent() = GraphNetwork.sendIntent(blockEntity, graph, mode)
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(g, mouseX, mouseY, partialTick)
        super.render(g, mouseX, mouseY, partialTick)
        if (mode == ScriptComputerBlockEntity.RepresentationMode.LUA) {
            g.fill(0, height - 28, width, height, 0xff1e1e1e.toInt())
            g.drawString(font, "^S Save + apply    ^Q/Esc Close without saving", 10, height - 18, 0xffd4d4d4.toInt(), false)
        }
    }
}
