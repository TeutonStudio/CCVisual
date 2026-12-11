package dev.teutonstudio.ccvisual.network

import dev.teutonstudio.ccvisual.CCVisual
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import java.util.UUID

/** Tags are decoded and validated on the main thread, not the Netty thread. */
data class ProjectIntentPayload(val pos: BlockPos, val requestId: UUID, val action: String, val baseRevision: Int, val project: CompoundTag, val versionName: String) : CustomPacketPayload {
    internal fun toTag() = CompoundTag().also { tag ->
        tag.putLong("pos", pos.asLong()); tag.putUUID("request", requestId); tag.putString("action", action)
        tag.putInt("base", baseRevision); tag.put("project", project); tag.putString("version", versionName)
    }
    override fun type() = TYPE
    companion object {
        val TYPE = CustomPacketPayload.Type<ProjectIntentPayload>(ResourceLocation.fromNamespaceAndPath(CCVisual.MOD_ID, "project_intent"))
        val STREAM_CODEC = tagCodec(ProjectIntentPayload::toTag, ::fromTag)
        internal fun fromTag(tag: CompoundTag) = ProjectIntentPayload(
            BlockPos.of(tag.getLong("pos")), tag.getUUID("request"), tag.getString("action"),
            tag.getInt("base"), tag.getCompound("project"), tag.getString("version"),
        )
    }
}
data class ProjectSnapshotPayload(val pos: BlockPos, val requestId: UUID, val accepted: Boolean, val message: String, val project: CompoundTag) : CustomPacketPayload {
    internal fun toTag() = CompoundTag().also { tag ->
        tag.putLong("pos", pos.asLong()); tag.putUUID("request", requestId); tag.putBoolean("accepted", accepted)
        tag.putString("message", message); tag.put("project", project)
    }
    override fun type() = TYPE
    companion object {
        val TYPE = CustomPacketPayload.Type<ProjectSnapshotPayload>(ResourceLocation.fromNamespaceAndPath(CCVisual.MOD_ID, "project_snapshot"))
        val STREAM_CODEC = tagCodec(ProjectSnapshotPayload::toTag, ::fromTag)
        internal fun fromTag(tag: CompoundTag) = ProjectSnapshotPayload(
            BlockPos.of(tag.getLong("pos")), tag.getUUID("request"), tag.getBoolean("accepted"),
            tag.getString("message"), tag.getCompound("project"),
        )
    }
}
private fun <T : Any> tagCodec(encoder: (T) -> CompoundTag, decoder: (CompoundTag) -> T) = object : StreamCodec<RegistryFriendlyByteBuf, T> {
    override fun encode(buffer: RegistryFriendlyByteBuf, value: T) = ByteBufCodecs.COMPOUND_TAG.encode(buffer, encoder(value))
    override fun decode(buffer: RegistryFriendlyByteBuf): T = decoder(ByteBufCodecs.COMPOUND_TAG.decode(buffer))
}

/** One ordered stream per connection. Only the completed, bounded byte array is decoded as NBT. */
internal data class ProjectChunkPayload(
    val pos: BlockPos, val stream: UUID, val index: Int, val size: Int, val bytes: ByteArray,
) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        const val PART = 128 * 1024
        const val MAX = 33 * 1024 * 1024
        val TYPE = CustomPacketPayload.Type<ProjectChunkPayload>(ResourceLocation.fromNamespaceAndPath(CCVisual.MOD_ID, "project_chunk"))
        private val dataCodec = ByteBufCodecs.byteArray(PART)
        val STREAM_CODEC = object : StreamCodec<RegistryFriendlyByteBuf, ProjectChunkPayload> {
            override fun encode(buffer: RegistryFriendlyByteBuf, value: ProjectChunkPayload) {
                buffer.writeBlockPos(value.pos)
                buffer.writeUUID(value.stream)
                buffer.writeVarInt(value.index)
                buffer.writeVarInt(value.size)
                dataCodec.encode(buffer, value.bytes)
            }
            override fun decode(buffer: RegistryFriendlyByteBuf) = ProjectChunkPayload(
                buffer.readBlockPos(), buffer.readUUID(), buffer.readVarInt(), buffer.readVarInt(), dataCodec.decode(buffer),
            )
        }
    }
}

internal data class TransferResponsePayload(
    val requestId: UUID, val message: String, val targets: CompoundTag,
) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = CustomPacketPayload.Type<TransferResponsePayload>(ResourceLocation.fromNamespaceAndPath(CCVisual.MOD_ID, "transfer_response"))
        val STREAM_CODEC = tagCodec<TransferResponsePayload>({ p -> CompoundTag().also {
            it.putUUID("request", p.requestId)
            it.putString("message", p.message)
            it.put("targets", p.targets)
        } }, { TransferResponsePayload(it.getUUID("request"), it.getString("message"), it.getCompound("targets")) })
    }
}
