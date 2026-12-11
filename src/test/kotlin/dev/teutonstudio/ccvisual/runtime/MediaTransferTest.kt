package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.filesystem.WritableMount
import dan200.computercraft.core.filesystem.WritableFileMount
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.OpenOption
import java.nio.file.Path

class MediaTransferTest {
    @TempDir lateinit var root: Path

    @Test fun `native CC mount stores nested scripts and companion data without overwriting`() {
        val mount = WritableFileMount(root.toFile(), 10_000)
        val content = mapOf("run.lua" to "return true".encodeToByteArray(), "project/lib/cfg.dat" to byteArrayOf(0, -1))
        MediaTransfer.writeBundle(mount, "demo", content)
        assertEquals("return true", Files.readString(root.resolve("demo/run.lua")))
        assertArrayEquals(content.getValue("project/lib/cfg.dat"), Files.readAllBytes(root.resolve("demo/project/lib/cfg.dat")))
        assertThrows(IllegalArgumentException::class.java) { MediaTransfer.writeBundle(mount, "demo", content) }
        assertThrows(IllegalArgumentException::class.java) {
            MediaTransfer.writeBundle(mount, "full", mapOf("large.lua" to ByteArray(10_000)))
        }
        assertFalse(Files.exists(root.resolve("full")))
    }

    @Test fun `failed file write removes temporary tree`() {
        val storage = WritableFileMount(root.toFile(), 10_000)
        val mount = object : WritableMount by storage {
            override fun openFile(path: String, options: Set<OpenOption>): java.nio.channels.SeekableByteChannel {
                if (path.endsWith("broken.lua")) throw IOException("test failure")
                return storage.openFile(path, options)
            }
        }
        assertThrows(IOException::class.java) {
            MediaTransfer.writeBundle(mount, "demo", mapOf("run.lua" to byteArrayOf(1), "project/broken.lua" to byteArrayOf(2)))
        }
        assertEquals(emptyList<String>(), mutableListOf<String>().also { storage.list("", it) })
    }
}
