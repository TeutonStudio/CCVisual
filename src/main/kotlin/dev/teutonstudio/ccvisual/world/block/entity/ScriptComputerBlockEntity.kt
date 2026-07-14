package dev.teutonstudio.ccvisual.world.block.entity

import dev.teutonstudio.ccvisual.graph.GraphNbtCodec
import dev.teutonstudio.ccvisual.graph.GraphValidator
import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.registry.ModBlockEntityTypes
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import java.util.UUID

class ScriptComputerBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(ModBlockEntityTypes.SCRIPT_COMPUTER.get(), pos, state) {

    private var nodeGraphId: UUID? = null
    private var nodeGraphRevision: Int = 0
    var nodeGraph: NodeGraph = NodeGraph()
        private set
    var clientSnapshotSequence: Int = 0
        private set
    var lastSnapshotAccepted: Boolean = true
        private set
    var representationMode: RepresentationMode = RepresentationMode.NODEGRAPH
        private set

    fun ensureNodeGraphReference(): NodeGraphReference {
        val currentId = nodeGraphId
        if (currentId != null) {
            return NodeGraphReference(currentId, nodeGraphRevision)
        }

        val newId = UUID.randomUUID()
        nodeGraphId = newId
        setChangedAndSync()
        return NodeGraphReference(newId, nodeGraphRevision)
    }

    fun nodeGraphReference(): NodeGraphReference? =
        nodeGraphId?.let { NodeGraphReference(it, nodeGraphRevision) }

    fun updateNodeGraphRevision(revision: Int) {
        require(revision >= nodeGraphRevision) { "NodeGraph revision must not move backwards" }
        if (revision != nodeGraphRevision) {
            nodeGraphRevision = revision
            setChangedAndSync()
        }
    }

    fun setRepresentationMode(mode: RepresentationMode) {
        if (level?.isClientSide != false) return
        if (mode != representationMode) {
            representationMode = mode
            nodeGraphRevision++
            setChangedAndSync()
        }
    }

    fun applyServerSnapshot(graph: NodeGraph, mode: RepresentationMode, expectedRevision: Int): Boolean {
        if (level?.isClientSide != false || expectedRevision != nodeGraphRevision || nodeGraphRevision == Int.MAX_VALUE || !GraphValidator.isValid(graph)) return false
        nodeGraph = graph
        representationMode = mode
        nodeGraphRevision++
        setChangedAndSync()
        return true
    }

    fun acceptClientSnapshot(id: UUID, revision: Int, graph: NodeGraph, mode: RepresentationMode, accepted: Boolean) {
        if (level?.isClientSide != true || revision < nodeGraphRevision || !GraphValidator.isValid(graph)) return
        nodeGraphId = id
        nodeGraphRevision = revision
        nodeGraph = graph
        representationMode = mode
        lastSnapshotAccepted = accepted
        clientSnapshotSequence++
    }

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        nodeGraphId = if (tag.hasUUID(TAG_NODE_GRAPH_ID)) tag.getUUID(TAG_NODE_GRAPH_ID) else null
        nodeGraphRevision = tag.getInt(TAG_NODE_GRAPH_REVISION)
        representationMode = tag.getString(TAG_REPRESENTATION_MODE)
            .takeIf(String::isNotBlank)
            ?.let { runCatching { RepresentationMode.valueOf(it) }.getOrNull() }
            ?: RepresentationMode.NODEGRAPH
        nodeGraph = tag.getCompound(TAG_NODE_GRAPH).let(GraphNbtCodec::decode)
            ?.takeIf(GraphValidator::isValid)
            ?: NodeGraph()
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        nodeGraphId?.let { tag.putUUID(TAG_NODE_GRAPH_ID, it) }
        tag.putInt(TAG_NODE_GRAPH_REVISION, nodeGraphRevision)
        tag.putString(TAG_REPRESENTATION_MODE, representationMode.name)
        tag.put(TAG_NODE_GRAPH, GraphNbtCodec.encode(nodeGraph))
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag =
        CompoundTag().also { saveAdditional(it, registries) }

    private fun setChangedAndSync() {
        setChanged()
        level?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    data class NodeGraphReference(val id: UUID, val revision: Int)

    enum class RepresentationMode { LUA, NODEGRAPH }

    companion object {
        private const val TAG_NODE_GRAPH_ID = "nodeGraphId"
        private const val TAG_NODE_GRAPH_REVISION = "nodeGraphRevision"
        private const val TAG_REPRESENTATION_MODE = "representationMode"
        private const val TAG_NODE_GRAPH = "nodeGraph"
    }
}
