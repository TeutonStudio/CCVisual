package dev.teutonstudio.ccvisual.network

import dev.teutonstudio.ccvisual.project.*
import dev.teutonstudio.ccvisual.runtime.MediaTransfer
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.handling.IPayloadContext
import java.util.UUID
import java.util.WeakHashMap

object GraphNetwork {
    var onSnapshot: ((ProjectSnapshotPayload) -> Unit)? = null
    internal var onTransfer: ((TransferResponsePayload) -> Unit)? = null
    private val watchers = WeakHashMap<ServerPlayer, ScriptComputerBlockEntity>()

    fun register(event: RegisterPayloadHandlersEvent) {
        event.registrar("3")
            .playToServer(ProjectIntentPayload.TYPE, ProjectIntentPayload.STREAM_CODEC, ::handleIntent)
            .playToClient(ProjectSnapshotPayload.TYPE, ProjectSnapshotPayload.STREAM_CODEC) { payload, _ -> onSnapshot?.invoke(payload) }
            .playToClient(TransferResponsePayload.TYPE, TransferResponsePayload.STREAM_CODEC) { payload, _ -> onTransfer?.invoke(payload) }
            .playBidirectional(ProjectChunkPayload.TYPE, ProjectChunkPayload.STREAM_CODEC, ::handleChunk)
    }

    fun request(entity: ScriptComputerBlockEntity, requestId: UUID) = PacketDistributor.sendToServer(
        ProjectIntentPayload(entity.blockPos, requestId, "read", 0, CompoundTag(), ""))
    fun close(entity: ScriptComputerBlockEntity) = PacketDistributor.sendToServer(
        ProjectIntentPayload(entity.blockPos, UUID.randomUUID(), "close", 0, CompoundTag(), ""))

    fun save(entity: ScriptComputerBlockEntity, requestId: UUID, project: LuaProject, versionName: String? = null) {
        ProjectCodec.validate(project)
        val payload = ProjectIntentPayload(entity.blockPos, requestId, if (versionName == null) "apply" else "version",
            project.revision, ProjectCodec.encode(project.copy(versions = emptyList())), versionName.orEmpty())
        if (project.files.graphPack != null) {
            ProjectChunks.send(payload.pos, payload.toTag(), requestId) { PacketDistributor.sendToServer(it) }
        } else PacketDistributor.sendToServer(payload)
    }

    internal fun listTargets(entity: ScriptComputerBlockEntity, id: UUID, revision: Int) = PacketDistributor.sendToServer(
        ProjectIntentPayload(entity.blockPos, id, "transfer_list", revision, CompoundTag(), ""))

    internal fun writeTarget(entity: ScriptComputerBlockEntity, id: UUID, revision: Int, target: UUID, directory: String) {
        val data = CompoundTag().apply { putUUID("target", target); putString("directory", directory) }
        PacketDistributor.sendToServer(ProjectIntentPayload(entity.blockPos, id, "transfer_write", revision, data, ""))
    }

    private fun handleChunk(part: ProjectChunkPayload, context: IPayloadContext) {
        val upload = context.flow() == PacketFlow.SERVERBOUND
        if (upload) {
            val player = context.player() as? ServerPlayer ?: return
            if (accessibleEntity(player, part.pos) == null) {
                if (part.index.toLong() * ProjectChunkPayload.PART + part.bytes.size >= part.size) {
                    context.reply(ProjectSnapshotPayload(part.pos, part.stream, false, "Programmiercomputer nicht verfügbar", CompoundTag()))
                }
                return
            }
        }
        val bytes = runCatching { ProjectChunks.accept(context.connection(), part) }.getOrElse { failure ->
            if (upload) context.reply(ProjectSnapshotPayload(part.pos, part.stream, false,
                failure.message ?: "Graphpaket-Übertragung fehlgeschlagen", CompoundTag()))
            return
        } ?: return
        if (upload) {
            val intent = runCatching { ProjectIntentPayload.fromTag(ProjectChunks.read(bytes)) }.getOrNull() ?: return
            if (intent.pos == part.pos && intent.action in setOf("apply", "version")) handleIntent(intent, context)
        } else {
            val snapshot = runCatching { ProjectSnapshotPayload.fromTag(ProjectChunks.read(bytes)) }.getOrNull() ?: return
            if (snapshot.pos == part.pos) onSnapshot?.invoke(snapshot)
        }
    }

    private fun accessibleEntity(player: ServerPlayer, pos: BlockPos): ScriptComputerBlockEntity? {
        val level = player.serverLevel()
        if (!level.chunkSource.hasChunk(pos.x shr 4, pos.z shr 4) || player.distanceToSqr(pos.center) > 64.0 || !level.mayInteract(player, pos)) return null
        return (level.getBlockEntity(pos) as? ScriptComputerBlockEntity)?.takeIf { it.runtimeAvailable && !it.isRemoved }
    }

    private fun handleIntent(payload: ProjectIntentPayload, context: IPayloadContext) {
        val player = context.player() as? ServerPlayer ?: return
        if (payload.action == "close") {
            if (watchers[player]?.blockPos == payload.pos) watchers.remove(player)
            return
        }
        val entity = accessibleEntity(player, payload.pos)
        if (entity == null) {
            val message = "Programmiercomputer außer Reichweite oder nicht verfügbar"
            if (payload.action.startsWith("transfer_")) context.reply(TransferResponsePayload(payload.requestId, message, CompoundTag()))
            else context.reply(ProjectSnapshotPayload(payload.pos, payload.requestId, false, message, CompoundTag()))
            return
        }
        if (payload.action.startsWith("transfer_")) {
            handleTransfer(entity, player, payload, context)
            return
        }

        var canonical: LuaProject? = null
        var publicationNotice: String? = null
        val result = runCatching {
            val store = entity.project()
            canonical = store.read()
            when (payload.action) {
                "read" -> watchers[player] = entity
                "apply", "version" -> {
                    val draft = ProjectCodec.decode(payload.project)
                    val saved = store.commit(payload.baseRevision, draft, payload.versionName.takeIf { payload.action == "version" })
                    publicationNotice = if (entity.publish(saved)) "Gespeichert · für CC:Tweaked veröffentlicht"
                        else "Gespeichert · Laufzeit: ${entity.peripheral.publication.state.error.orEmpty().take(170)}"
                    canonical = saved
                }
                else -> error("Unbekannte Projektoperation")
            }
        }
        val project = canonical
        val snapshot = ProjectSnapshotPayload(payload.pos, payload.requestId, result.isSuccess,
            result.exceptionOrNull()?.message?.take(250) ?: publicationNotice ?: "Projekt geladen",
            project?.let(ProjectCodec::encode) ?: CompoundTag())
        val large = project?.let { it.files.graphPack != null || it.versions.any { version -> version.files.graphPack != null } } == true
        sendSnapshot(snapshot, large, context::reply)
        if (result.isSuccess && payload.action != "read") {
            watchers.entries.removeIf { (viewer, station) -> accessibleEntity(viewer, station.blockPos) !== station }
            val change = snapshot.copy(requestId = UUID(0, 0))
            watchers.entries.filter { (viewer, station) -> viewer !== player && station === entity }.forEach { (viewer, _) ->
                sendSnapshot(change, large) { PacketDistributor.sendToPlayer(viewer, it) }
            }
        }
    }

    private fun sendSnapshot(
        snapshot: ProjectSnapshotPayload, large: Boolean, send: (net.minecraft.network.protocol.common.custom.CustomPacketPayload) -> Unit,
    ) {
        if (large) ProjectChunks.send(snapshot.pos, snapshot.toTag(), send = send) else send(snapshot)
    }

    private fun handleTransfer(entity: ScriptComputerBlockEntity, player: ServerPlayer, payload: ProjectIntentPayload, context: IPayloadContext) {
        var targets = CompoundTag()
        val message = runCatching {
            val revision = entity.project().read().revision
            require(payload.baseRevision == revision) { "Die gespeicherte Revision wurde geändert" }
            when (payload.action) {
                "transfer_list" -> {
                    targets = MediaTransfer.list(entity, player, revision)
                    "Erreichbare Transferziele aktualisiert"
                }
                "transfer_write" -> MediaTransfer.write(entity, player, revision, payload.project.getUUID("target"), payload.project.getString("directory"))
                else -> error("Unbekannte Transferoperation")
            }
        }.getOrElse { it.message ?: "Lua-Transfer fehlgeschlagen" }
        context.reply(TransferResponsePayload(payload.requestId, message.take(250), targets))
    }
}
