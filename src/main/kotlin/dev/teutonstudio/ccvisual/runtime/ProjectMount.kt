package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.filesystem.FileOperationException
import dan200.computercraft.api.filesystem.Mount
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel

/** Readers see an atomic deployment; open handles retain their original immutable bytes. */
class ProjectMount : Mount {
    private class Contents(bundle: ProjectBundle?) {
        val files = bundle?.mountedFiles().orEmpty()
        val directories = buildSet {
            add("")
            files.keys.forEach { path ->
                var parent = path.substringBeforeLast('/', "")
                while (parent.isNotEmpty()) {
                    add(parent)
                    parent = parent.substringBeforeLast('/', "")
                }
            }
        }
    }

    @Volatile private var contents = Contents(null)

    fun publish(bundle: ProjectBundle) { contents = Contents(bundle) }

    private fun valid(path: String) = path.isEmpty() || (!path.startsWith('/') && path.split('/').all { it.isNotEmpty() && it != "." && it != ".." })
    override fun exists(path: String): Boolean = valid(path) && contents.let { path in it.files || path in it.directories }
    override fun isDirectory(path: String): Boolean = valid(path) && path in contents.directories
    override fun list(path: String, contents: MutableList<String>) {
        val current = this.contents
        if (!valid(path) || path !in current.directories) throw FileOperationException(path, "Not a directory")
        val prefix = if (path.isEmpty()) "" else "$path/"
        (current.files.keys + current.directories).asSequence().filter { it.startsWith(prefix) && it != path }
            .map { it.removePrefix(prefix).substringBefore('/') }.distinct().sorted().forEach(contents::add)
    }
    override fun getSize(path: String): Long {
        val current = contents
        if (valid(path) && path in current.directories) return 0
        return if (valid(path)) current.files[path]?.size?.toLong() ?: throw FileOperationException(path, "No such file")
        else throw FileOperationException(path, "No such file")
    }
    override fun openForRead(path: String): SeekableByteChannel {
        val bytes = if (valid(path)) contents.files[path] else null
        return ReadChannel(bytes ?: throw FileOperationException(path, "No such file"))
    }

    private class ReadChannel(private val bytes: ByteArray) : SeekableByteChannel {
        private var open = true
        private var offset = 0L
        private fun checkOpen() { if (!open) throw ClosedChannelException() }
        override fun isOpen() = open
        override fun close() { open = false }
        override fun position(): Long { checkOpen(); return offset }
        override fun position(newPosition: Long): SeekableByteChannel {
            checkOpen(); require(newPosition >= 0) { "Negative position" }; offset = newPosition; return this
        }
        override fun size(): Long { checkOpen(); return bytes.size.toLong() }
        override fun read(dst: ByteBuffer): Int {
            checkOpen()
            if (!dst.hasRemaining()) return 0
            if (offset >= bytes.size) return -1
            val count = minOf(dst.remaining().toLong(), bytes.size - offset).toInt()
            dst.put(bytes, offset.toInt(), count); offset += count; return count
        }
        override fun write(src: ByteBuffer): Int { checkOpen(); throw NonWritableChannelException() }
        override fun truncate(size: Long): SeekableByteChannel { checkOpen(); throw NonWritableChannelException() }
    }
}
