package dev.teutonstudio.ccvisual.network

import dev.teutonstudio.ccvisual.graph.GraphValidator
import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ChunkPos
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.handling.IPayloadContext

object GraphNetwork {
    fun register(event: RegisterPayloadHandlersEvent) {
        event.registrar("1")
            .playToServer(ApplyGraphIntentPayload.TYPE, ApplyGraphIntentPayload.STREAM_CODEC, ::handleIntent)
            .playToClient(GraphSnapshotPayload.TYPE, GraphSnapshotPayload.STREAM_CODEC, ::handleSnapshot)
    }

    fun sendIntent(entity: ScriptComputerBlockEntity, graph: NodeGraph, mode: ScriptComputerBlockEntity.RepresentationMode) {
        val reference = entity.nodeGraphReference() ?: return
        PacketDistributor.sendToServer(ApplyGraphIntentPayload(entity.blockPos, reference.id, reference.revision, graph, mode))
    }

    private fun handleIntent(payload: ApplyGraphIntentPayload, context: IPayloadContext) {
        val player = context.player() as? ServerPlayer ?: return
        val level = player.level() as? ServerLevel ?: return
        val entity = level.getBlockEntity(payload.pos) as? ScriptComputerBlockEntity ?: return
        val reference = entity.ensureNodeGraphReference()
        val closeEnough = player.distanceToSqr(payload.pos.x + 0.5, payload.pos.y + 0.5, payload.pos.z + 0.5) <= 64.0
        val accepted = closeEnough && payload.wellFormed && payload.graphId == reference.id &&
            payload.baseRevision == reference.revision && GraphValidator.isValid(payload.graph) &&
            entity.applyServerSnapshot(payload.graph, payload.mode, payload.baseRevision)
        val snapshot = GraphSnapshotPayload.from(entity, accepted)
        if (accepted) PacketDistributor.sendToPlayersTrackingChunk(level, ChunkPos(payload.pos), snapshot)
        else context.reply(snapshot)
    }

    private fun handleSnapshot(payload: GraphSnapshotPayload, context: IPayloadContext) {
        val entity = context.player().level().getBlockEntity(payload.pos) as? ScriptComputerBlockEntity ?: return
        entity.acceptClientSnapshot(payload.graphId, payload.revision, payload.graph, payload.mode, payload.accepted)
    }
}
