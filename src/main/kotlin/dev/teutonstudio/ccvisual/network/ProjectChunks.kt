package dev.teutonstudio.ccvisual.network

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.WeakHashMap

internal object ProjectChunks {
    private class Stream(val id: UUID, val pos: BlockPos, val size: Int) {
        val created = System.nanoTime()
        var index = 0
        val body = ByteArrayOutputStream(ProjectChunkPayload.PART)
    }

    private val pending = WeakHashMap<Any, Stream>()
    private const val TIMEOUT = 90_000_000_000L
    private const val MAX_PENDING_BYTES = 96 * 1024 * 1024

    @Synchronized
    fun accept(connection: Any, part: ProjectChunkPayload): ByteArray? {
        val length = part.size
        val offset = part.index.toLong() * ProjectChunkPayload.PART
        if (length !in 1..ProjectChunkPayload.MAX || offset !in 0 until length.toLong() ||
            part.bytes.size != minOf(ProjectChunkPayload.PART.toLong(), length - offset).toInt()) {
            pending.remove(connection)
            return null
        }
        pending.entries.removeIf { System.nanoTime() - it.value.created > TIMEOUT }
        if (part.index == 0) pending[connection] = Stream(part.stream, part.pos, length)
        val stream = pending[connection] ?: return null
        if (stream.id != part.stream || stream.pos != part.pos || stream.size != length || stream.index != part.index) {
            pending.remove(connection)
            return null
        }
        if (pending.values.sumOf { it.body.size().toLong() } + part.bytes.size > MAX_PENDING_BYTES) {
            pending.remove(connection)
            error("Zu viele laufende Graphpaket-Übertragungen")
        }
        stream.body.write(part.bytes)
        stream.index++
        if (stream.body.size() != length) return null
        pending.remove(connection)
        return stream.body.toByteArray()
    }

    fun send(pos: BlockPos, tag: CompoundTag, id: UUID = UUID.randomUUID(), send: (ProjectChunkPayload) -> Unit) {
        val bytes = ByteArrayOutputStream()
        NbtIo.write(tag, DataOutputStream(bytes))
        val data = bytes.toByteArray()
        require(data.size <= ProjectChunkPayload.MAX) { "Projekt ist zu groß für die Übertragung" }
        var index = 0
        for (start in data.indices step ProjectChunkPayload.PART) {
            val end = minOf(start + ProjectChunkPayload.PART, data.size)
            send(ProjectChunkPayload(pos, id, index++, data.size, data.copyOfRange(start, end)))
        }
    }

    fun read(bytes: ByteArray): CompoundTag {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val tag = NbtIo.read(input, NbtAccounter.create(ProjectChunkPayload.MAX.toLong() * 2))
        require(input.available() == 0) { "Zusätzliche Projektdaten" }
        return tag
    }
}
