package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.LuaCodeGenerator
import dev.teutonstudio.ccvisual.graph.LuaGraphParser
import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.graph.NodeTypeRegistry
import dev.teutonstudio.ccvisual.network.GraphNetwork
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.MultiLineEditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class EditorScreen(private val blockEntity: ScriptComputerBlockEntity) : Screen(Component.literal("CCVisual Editor")) {
    private enum class View(val representation: ScriptComputerBlockEntity.RepresentationMode, val editable: Boolean) {
        SHOW_LUA(ScriptComputerBlockEntity.RepresentationMode.LUA, false), EDIT_LUA(ScriptComputerBlockEntity.RepresentationMode.LUA, true),
        SHOW_GRAPH(ScriptComputerBlockEntity.RepresentationMode.NODEGRAPH, false), EDIT_GRAPH(ScriptComputerBlockEntity.RepresentationMode.NODEGRAPH, true),
    }
    private var view = if (blockEntity.representationMode == ScriptComputerBlockEntity.RepresentationMode.LUA) View.SHOW_LUA else View.SHOW_GRAPH
    private var graph = blockEntity.nodeGraph
    private val registry = NodeTypeRegistry()
    private var lua: MultiLineEditBox? = null
    private var canvas: NodeGraphCanvas? = null
    private var observedSnapshot = blockEntity.clientSnapshotSequence

    override fun init() {
        clearWidgets()
        val labels = listOf("Zeige als Lua", "Editiere als Lua", "Zeige als NodeGraph", "Editiere als NodeGraph")
        View.entries.forEachIndexed { i, target -> addRenderableWidget(Button.builder(Component.literal(labels[i])) { switch(target) }.bounds(8 + i * 126, 8, 120, 20).build()) }
        if (view.representation == ScriptComputerBlockEntity.RepresentationMode.LUA) {
            lua = MultiLineEditBox(font, 8, 36, width - 16, height - 72, Component.literal("Lua"), Component.literal("Lua code")).also {
                it.setCharacterLimit(1_000_000); it.setValue(LuaCodeGenerator(registry).generate(graph)); it.active = view.editable
                addRenderableWidget(it)
            }
        } else canvas = NodeGraphCanvas(8, 36, width - 16, height - 72, graph, registry) { updated ->
            graph = updated
            GraphNetwork.sendIntent(blockEntity, graph, view.representation)
        }.also { it.active = view.editable; addRenderableWidget(it) }
        addRenderableWidget(Button.builder(Component.literal(if (view.editable) "Speichern" else "Schließen")) { onClose() }.bounds(width - 108, height - 28, 100, 20).build())
    }

    private fun switch(target: View) {
        if (view == View.EDIT_LUA) graph = LuaGraphParser().parse(lua?.value.orEmpty())
        canvas?.let { graph = it.graph }
        view = target
        sendIntent()
        init()
    }
    override fun onClose() {
        if (view == View.EDIT_LUA) graph = LuaGraphParser().parse(lua?.value.orEmpty())
        canvas?.let { graph = it.graph }
        sendIntent()
        super.onClose()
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
    private fun sendIntent() = GraphNetwork.sendIntent(blockEntity, graph, view.representation)
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) { renderBackground(g, mouseX, mouseY, partialTick); super.render(g, mouseX, mouseY, partialTick) }
}
