package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.GraphNbtCodec
import dev.teutonstudio.ccvisual.graph.NodeGraph
import net.minecraft.nbt.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.zip.GZIPOutputStream

class ProjectCompressionTest {
    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { output ->
        GZIPOutputStream(output).use { it.write(bytes) }
    }.toByteArray()
    private fun bytes(tag: CompoundTag): ByteArray = ByteArrayOutputStream().also {
        NbtIo.write(tag, DataOutputStream(it))
    }.toByteArray()
    private fun document(tag: CompoundTag) = tag.getCompound("files").getList("documents", Tag.TAG_COMPOUND.toInt()).getCompound(0)

    @Test fun `gzip stores complete script and function graphs compactly and reopens them exactly`() {
        val source = "function calculate(value)\n" + " value = value + 1\n".repeat(300) + " return value\nend\n"
        var project = LuaProject.create()
        project = ProjectOperations.update(project, ProjectDocuments.editLua(project.files.documents.single(), source))
        val encoded = ProjectCodec.encode(project)
        val doc = document(encoded)
        assertTrue(doc.get("graph") is ByteArrayTag)
        val card = doc.getList("functions", Tag.TAG_COMPOUND.toInt()).getCompound(0)
        assertTrue(card.get("graph") is ByteArrayTag)
        val graph = project.files.documents.single().functionCards.single().graph
        val uncompressed = bytes(GraphNbtCodec.encode(graph)).size
        assertTrue(card.getByteArray("graph").size < uncompressed / 2)
        assertEquals(project, ProjectCodec.decode(encoded))
    }

    @Test fun `ordinary graph compounds remain readable in schema three`() {
        var project = LuaProject.create()
        project = ProjectOperations.update(project, ProjectDocuments.editLua(project.files.documents.single(), "function echo(value)\n return value\nend\n"))
        val encoded = ProjectCodec.encode(project)
        val original = project.files.documents.single()
        document(encoded).put("graph", GraphNbtCodec.encode(original.graph))
        document(encoded).getList("functions", Tag.TAG_COMPOUND.toInt()).getCompound(0)
            .put("graph", GraphNbtCodec.encode(original.functionCards.single().graph))
        assertEquals(project, ProjectCodec.decode(encoded))
    }

    @Test fun `corrupt gzip and trailing graph bytes are rejected`() {
        val encoded = ProjectCodec.encode(LuaProject.create())
        document(encoded).putByteArray("graph", byteArrayOf(1, 2, 3))
        assertThrows(IllegalArgumentException::class.java) { ProjectCodec.decode(encoded) }
        document(encoded).putByteArray("graph", gzip(bytes(GraphNbtCodec.encode(NodeGraph())) + byteArrayOf(0)))
        assertThrows(IllegalArgumentException::class.java) { ProjectCodec.decode(encoded) }
    }

    @Test fun `high expansion gzip is rejected before parsing unbounded NBT`() {
        val encoded = ProjectCodec.encode(LuaProject.create())
        document(encoded).putByteArray("graph", gzip(ByteArray(ProjectCodec.MAX_GRAPH_BYTES + 1)))
        val failure = assertThrows(IllegalArgumentException::class.java) { ProjectCodec.decode(encoded) }
        assertTrue(failure.message.orEmpty().contains("4 MiB"))
    }

    @Test fun `all history graphs share a single expansion and allocation budget`() {
        val encoded = ProjectCodec.encode(LuaProject.create())
        val graph = GraphNbtCodec.encode(NodeGraph()).also { it.putByteArray("padding", ByteArray(1024 * 1024)) }
        document(encoded).putByteArray("graph", gzip(bytes(graph)))
        val snapshot = encoded.getCompound("files")
        encoded.put("versions", ListTag().also { versions -> repeat(16) { index ->
            versions.add(CompoundTag().also {
                it.putUUID("id", UUID.randomUUID()); it.putString("name", "v$index"); it.putLong("createdAt", index.toLong())
                it.put("files", snapshot.copy())
            })
        } })
        val failure = assertThrows(IllegalArgumentException::class.java) { ProjectCodec.decode(encoded) }
        assertTrue(failure.message.orEmpty().contains("16 MiB") || failure.message.orEmpty().contains("max allowed"))
    }
}
