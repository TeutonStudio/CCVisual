package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import io.netty.buffer.Unpooled
import net.minecraft.core.RegistryAccess
import net.minecraft.nbt.*
import net.minecraft.network.RegistryFriendlyByteBuf
import dev.teutonstudio.ccvisual.network.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.*
import java.util.UUID

class ProjectPersistenceTest {
    private fun project(): LuaProject {
        var project = LuaProject.create()
        val doc = ProjectDocuments.editLua(project.files.documents.single(), "x = 1\n")
        project = ProjectOperations.update(project, ProjectDocuments.record(doc, doc.graph.nodes.single().id, "value", Recording(true, true)))
        return ProjectOperations.addFile(project, "lib/tools.lua")
    }
    @Test fun `disk codec and saved data reload preserve files versions layout and recordings`() {
        val original = ProjectOperations.version(project(), "v1", 42)
        val store = ProjectSavedData(ProjectCodec.encode(original))
        val root = store.save(CompoundTag(), RegistryAccess.EMPTY)
        val bytes = ByteArrayOutputStream()
        NbtIo.write(root, DataOutputStream(bytes))
        val reloaded = NbtIo.read(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
        val roundTrip = ProjectSavedData(reloaded.getCompound("project")).read()
        assertEquals(original, roundTrip)
        assertEquals(2, roundTrip.files.documents.size)
        assertEquals(42L, roundTrip.versions.single().createdAt)
    }
    @Test fun `version restore is a new working copy and cannot change stored snapshots`() {
        val original = ProjectOperations.version(project(), "v1", 42)
        val doc = original.files.documents.first()
        val changed = ProjectOperations.update(original, ProjectDocuments.editLua(doc, "x = 2\n"))
        assertEquals("x = 1\n", changed.versions.single().files.documents.first().source)
        assertTrue(ProjectOperations.compare(changed.files, original.files).contains("+ x = 2"))
        assertTrue(ProjectOperations.compare(changed.files, original.files).contains("IDE-Metadaten"))
        val restored = ProjectOperations.restore(changed, original.versions.single().id)
        assertEquals(original.files, restored.files)
        assertEquals(original.versions, restored.versions)
    }
    @Test fun `server assigns history rejects stale writes and preserves invalid Lua drafts`() {
        val original = project()
        val store = ProjectSavedData(ProjectCodec.encode(original))
        val first = store.commit(0, original, "v1")
        assertEquals(1, first.revision)
        assertEquals(1, first.versions.size)
        assertThrows(IllegalArgumentException::class.java) { store.commit(0, original, null) }
        val doc = first.files.documents.first()
        val broken = ProjectOperations.update(first, ProjectDocuments.editLua(doc, "x = ("))
        val saved = store.commit(1, broken.copy(versions = emptyList()), null)
        assertEquals("x = (", saved.files.documents.first().source)
        assertEquals(first.versions, saved.versions)
        assertEquals(saved, store.read())
    }
    @Test fun `file paths and entrypoint are enforced while rename retains document identity`() {
        val original = project()
        val id = original.files.entrypoint
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.delete(original, id) }
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.addFile(original, "../escape.lua") }
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.addFile(original, "main.lua") }
        val renamed = ProjectOperations.rename(original, id, "src/start.lua")
        assertEquals(id, renamed.files.entrypoint)
        assertEquals(original.files.documents.first().recordings, renamed.files.documents.first().recordings)
    }
    @Test fun `legacy migration retains every original graph ID and layout`() {
        val graph = NodeGraph(listOf(
            Node(type = NodeTypeId("raw.lua"), position = Vec2(300.0, -50.0), params = mapOf("code" to "local value = 1")),
            Node(type = NodeTypeId("literal.number"), position = Vec2(700.0, 30.0), params = mapOf("value" to 42.0)),
        ))
        val migrated = LuaProject.create(id = UUID.randomUUID(), graph = graph)
        assertEquals(graph, migrated.files.documents.single().graph)
        assertEquals("main.lua", migrated.files.documents.single().path)
        assertEquals(migrated, ProjectCodec.copy(migrated))
    }
    @Test fun `future schemas are refused and encoded world data remains intact`() {
        val encoded = ProjectCodec.encode(project()).also { it.putInt("schema", 500) }
        val store = ProjectSavedData(encoded)
        assertThrows(IllegalArgumentException::class.java) { store.read() }
        assertEquals(encoded, store.save(CompoundTag(), RegistryAccess.EMPTY).getCompound("project"))
    }
    @Test fun `schema one projects migrate to function catalogs and encode in the current schema`() {
        var project = LuaProject.create()
        val source = "-- alt\nfunction C:update(dt)\n return dt\nend\n"
        project = ProjectOperations.update(project, ProjectDocuments.editLua(project.files.documents.single(), source))
        val legacy = ProjectCodec.encode(project).also { root ->
            root.putInt("schema", 1)
            root.getCompound("files").getList("documents", Tag.TAG_COMPOUND.toInt()).getCompound(0).remove("functions")
        }
        val migrated = ProjectCodec.decode(legacy)
        assertEquals(source, migrated.files.documents.single().source)
        assertEquals("C:update", migrated.files.documents.single().functionCards.single().symbol)
        assertEquals(ProjectCodec.SCHEMA, ProjectCodec.encode(migrated).getInt("schema"))
    }

    @Test fun `schema two roundtrip rebuilds derived calls but preserves ids layout names and overrides`() {
        val source = "function U.render(value)\n print(value)\n return value\nend\n"
        var project = LuaProject.create()
        var document = ProjectDocuments.editLua(project.files.documents.single(), source)
        val original = document.functionCards.single()
        val customized = original.copy(displayName = "Anzeige zeichnen",
            parameters = original.parameters.map { it.copy(displayName = "Inhalt", typeOverride = DataType.TABLE) },
            graph = original.graph.copy(nodes = original.graph.nodes.mapIndexed { index, node -> node.copy(position = Vec2(700.0 + index * 50, 80.0)) }))
        document = ProjectDocuments.editFunctionCard(document, customized)
        project = ProjectOperations.update(project, document)
        val restored = ProjectCodec.copy(project)
        val card = restored.files.documents.single().functionCards.single()
        assertEquals(customized.id, card.id)
        assertEquals("Anzeige zeichnen", card.displayName)
        assertEquals(DataType.TABLE, card.parameters.single().typeOverride)
        assertEquals(customized.graph.nodes.map { it.id to it.position }, card.graph.nodes.map { it.id to it.position })
    }
    @Test fun `schema three retains inserted function expressions boundary IDs and data connections`() {
        var project = LuaProject.create()
        var document = ProjectDocuments.editLua(project.files.documents.single(), "function calculate(value)\n return value\nend\n")
        val card = document.functionCards.single()
        val output = card.graph.nodes.single { it.type.value == "function.output" }
        val literal = Node(type = NodeTypeId("literal.number"), position = Vec2(640.0, -20.0), params = mapOf("value" to 73.0))
        val edge = DataEdge(PinRef(literal.id, "value"), PinRef(output.id, card.returns.single().id))
        val graph = card.graph.copy(nodes = card.graph.nodes + literal, dataConnections = listOf(edge))
        document = ProjectDocuments.editFunctionGraph(document, card.id, graph)
        project = ProjectOperations.update(project, document)
        val restored = ProjectCodec.copy(project)
        val reopened = restored.files.documents.single().functionCards.single()
        assertEquals(document.functionCards.single().graph, reopened.graph)
        assertTrue(reopened.graph.nodes.any { it.id == literal.id && it.type.value == "literal.number" })
        assertEquals(listOf(edge), reopened.graph.dataConnections)
        assertEquals(project, restored)
    }
    @Test fun `unicode strings above modified UTF limits survive NBT serialization`() {
        var original = LuaProject.create()
        val doc = ProjectDocuments.editLua(original.files.documents.single(), "text = '" + "界".repeat(25_000) + "'\n")
        original = ProjectOperations.update(original, doc)
        val bytes = ByteArrayOutputStream()
        NbtIo.write(ProjectCodec.encode(original), DataOutputStream(bytes))
        val restored = ProjectCodec.decode(NbtIo.read(DataInputStream(ByteArrayInputStream(bytes.toByteArray()))))
        assertEquals(original, restored)
    }
    @Test fun `payload codecs preserve request IDs revision and project metadata`() {
        val original = ProjectIntentPayload(net.minecraft.core.BlockPos(1, 2, 3), UUID.randomUUID(), "apply", 7, ProjectCodec.encode(project()), "")
        val buffer = RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY)
        try {
            ProjectIntentPayload.STREAM_CODEC.encode(buffer, original)
            assertEquals(original, ProjectIntentPayload.STREAM_CODEC.decode(buffer))
        } finally { buffer.release() }
    }
    @Test fun `pre-project NBT string parameters remain readable`() {
        val node = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "print('legacy')"))
        val encoded = GraphNbtCodec.encode(NodeGraph(listOf(node)))
        val parameter = encoded.getList("nodes", 10).getCompound(0).getCompound("params").getCompound("code")
        parameter.remove("stringChunks")
        parameter.putString("value", "print('legacy')")
        assertEquals("print('legacy')", GraphNbtCodec.decode(encoded)!!.nodes.single().params["code"])
    }

}
