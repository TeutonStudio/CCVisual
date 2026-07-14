package dev.teutonstudio.ccvisual.network

import dev.teutonstudio.ccvisual.CCVisual
import dev.teutonstudio.ccvisual.graph.GraphNbtCodec
import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import java.util.UUID

data class ApplyGraphIntentPayload(
    val pos: BlockPos,
    val graphId: UUID,
    val baseRevision: Int,
    val graph: NodeGraph,
    val mode: ScriptComputerBlockEntity.RepresentationMode,
    val wellFormed: Boolean = true,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<ApplyGraphIntentPayload>(ResourceLocation.fromNamespaceAndPath(CCVisual.MOD_ID, "apply_graph_intent"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, ApplyGraphIntentPayload> = tagCodec(::toTag, ::fromTag)

        private fun toTag(payload: ApplyGraphIntentPayload) = baseTag(payload.pos, payload.graphId, payload.baseRevision, payload.graph, payload.mode)
        private fun fromTag(tag: CompoundTag): ApplyGraphIntentPayload {
            val decoded = decodeBase(tag)
            return ApplyGraphIntentPayload(decoded.pos, decoded.graphId, decoded.revision, decoded.graph, decoded.mode, decoded.wellFormed)
        }
    }
}

data class GraphSnapshotPayload(
    val pos: BlockPos,
    val graphId: UUID,
    val revision: Int,
    val graph: NodeGraph,
    val mode: ScriptComputerBlockEntity.RepresentationMode,
    val accepted: Boolean,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<GraphSnapshotPayload>(ResourceLocation.fromNamespaceAndPath(CCVisual.MOD_ID, "graph_snapshot"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, GraphSnapshotPayload> = tagCodec(::toTag, ::fromTag)

        fun from(entity: ScriptComputerBlockEntity, accepted: Boolean): GraphSnapshotPayload {
            val reference = entity.ensureNodeGraphReference()
            return GraphSnapshotPayload(entity.blockPos, reference.id, reference.revision, entity.nodeGraph, entity.representationMode, accepted)
        }

        private fun toTag(payload: GraphSnapshotPayload) =
            baseTag(payload.pos, payload.graphId, payload.revision, payload.graph, payload.mode).also { it.putBoolean("accepted", payload.accepted) }

        private fun fromTag(tag: CompoundTag): GraphSnapshotPayload {
            val decoded = decodeBase(tag)
            return GraphSnapshotPayload(decoded.pos, decoded.graphId, decoded.revision, decoded.graph, decoded.mode, tag.getBoolean("accepted"))
        }
    }
}

private data class DecodedBase(
    val pos: BlockPos,
    val graphId: UUID,
    val revision: Int,
    val graph: NodeGraph,
    val mode: ScriptComputerBlockEntity.RepresentationMode,
    val wellFormed: Boolean,
)

private fun baseTag(pos: BlockPos, graphId: UUID, revision: Int, graph: NodeGraph, mode: ScriptComputerBlockEntity.RepresentationMode) = CompoundTag().also {
    it.putLong("pos", pos.asLong()); it.putUUID("graphId", graphId); it.putInt("revision", revision)
    it.put("graph", GraphNbtCodec.encode(graph)); it.putString("mode", mode.name)
}

private fun decodeBase(tag: CompoundTag): DecodedBase {
    val graph = GraphNbtCodec.decode(tag.getCompound("graph"))
    val graphId = if (tag.hasUUID("graphId")) tag.getUUID("graphId") else UUID(0L, 0L)
    val mode = runCatching { ScriptComputerBlockEntity.RepresentationMode.valueOf(tag.getString("mode")) }.getOrNull()
    return DecodedBase(BlockPos.of(tag.getLong("pos")), graphId, tag.getInt("revision"), graph ?: NodeGraph(), mode ?: ScriptComputerBlockEntity.RepresentationMode.NODEGRAPH, graph != null && mode != null && tag.hasUUID("graphId"))
}

private fun <T : Any> tagCodec(encoder: (T) -> CompoundTag, decoder: (CompoundTag) -> T) = object : StreamCodec<RegistryFriendlyByteBuf, T> {
    override fun encode(buffer: RegistryFriendlyByteBuf, value: T) = ByteBufCodecs.COMPOUND_TAG.encode(buffer, encoder(value))
    override fun decode(buffer: RegistryFriendlyByteBuf): T = decoder(ByteBufCodecs.COMPOUND_TAG.decode(buffer))
}
