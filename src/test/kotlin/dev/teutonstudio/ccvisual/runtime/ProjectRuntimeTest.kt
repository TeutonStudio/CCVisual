package dev.teutonstudio.ccvisual.runtime

import dev.teutonstudio.ccvisual.project.LuaProject
import dev.teutonstudio.ccvisual.project.LuaProjectImporter
import dev.teutonstudio.ccvisual.project.ProjectCodec
import dev.teutonstudio.ccvisual.project.ProjectSavedData
import net.minecraft.core.RegistryAccess
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.Tag
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries
import java.io.IOException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException

class ProjectRuntimeTest {
    private fun project(sources: Map<String, String>, entrypoint: String = "main.lua"): LuaProject =
        LuaProjectImporter.import("Testprojekt", sources, entrypoint)

    private fun read(mount: ProjectMount, path: String): String = mount.openForRead(path).use { channel ->
        val buffer = ByteBuffer.allocate(channel.size().toInt())
        while (buffer.hasRemaining()) assertTrue(channel.read(buffer) > 0)
        String(buffer.array(), Charsets.UTF_8)
    }

    @Test fun `bundle reserves launcher without colliding with source and escapes arbitrary strings`() {
        val source = "local text = \"Grüße \\\"\"\nreturn text -- ]==]\n"
        val bundle = ProjectBundle.create(project(mapOf("main.lua" to source, "run.lua" to "return 2", ".hidden/init.lua" to "return 3")))
        assertEquals(source, bundle.files["project/main.lua"])
        assertEquals("return 2", bundle.files["project/run.lua"])
        assertTrue(bundle.files.getValue("run.lua").contains("cc.require"))
        assertThrows(UnsupportedOperationException::class.java) { (bundle.files as MutableMap)["bad"] = "" }
        runLua("assert(" + ProjectBundle.luaString("a\u0000\n\r\t1\\\"ä") + " == string.char(97,0,10,13,9,49,92,34,195,164))")
    }

    @Test fun `read only mount lists directories uses utf8 bytes and retains open deployment handles`() {
        val bundle = ProjectBundle.create(project(mapOf("main.lua" to "return 'ä'", "lib/nested/tool.lua" to "return 1")))
        val mount = ProjectMount()
        mount.publish(bundle)
        assertEquals(listOf("project", "run.lua"), mutableListOf<String>().also { mount.list("", it) })
        assertEquals(listOf("nested"), mutableListOf<String>().also { mount.list("project/lib", it) })
        assertTrue(mount.isDirectory("project/lib/nested"))
        assertFalse(mount.isDirectory("project/main.lua"))
        assertFalse(mount.exists("project/../main.lua"))
        assertThrows(IOException::class.java) { mount.list("project/main.lua", mutableListOf()) }
        assertThrows(IOException::class.java) { mount.openForRead("project") }
        assertThrows(IOException::class.java) { mount.getSize("missing") }
        assertEquals("return 'ä'".toByteArray().size.toLong(), mount.getSize("project/main.lua"))
        val oldHandle = mount.openForRead("project/main.lua")
        mount.publish(ProjectBundle.create(project(mapOf("main.lua" to "return 9"))))
        assertEquals("return 9", read(mount, "project/main.lua"))
        val old = ByteBuffer.allocate(oldHandle.size().toInt())
        oldHandle.read(old)
        assertEquals("return 'ä'", String(old.array(), Charsets.UTF_8))
        assertEquals(0, oldHandle.read(ByteBuffer.allocate(0)))
        assertEquals(-1, oldHandle.read(ByteBuffer.allocate(1)))
        assertThrows(NonWritableChannelException::class.java) { oldHandle.write(ByteBuffer.allocate(1)) }
        assertThrows(NonWritableChannelException::class.java) { oldHandle.truncate(0) }
        oldHandle.position(2)
        assertEquals(2, oldHandle.position())
        oldHandle.close()
        assertThrows(ClosedChannelException::class.java) { oldHandle.size() }
    }

    @Test fun `invalid saved draft preserves previously deployed revision and reports rejected revision`() {
        val saved = project(mapOf("main.lua" to "return 1")).copy(revision = 2)
        val publication = ProjectPublication()
        assertTrue(publication.publish(saved))
        val invalid = saved.copy(revision = 3, files = saved.files.copy(documents = saved.files.documents.map { it.copy(source = "local =") }))
        assertFalse(publication.publish(invalid))
        assertEquals(2, publication.state.bundle?.revision)
        assertEquals(3, publication.state.savedRevision)
        assertTrue(publication.state.error.orEmpty().contains("main.lua"))
        assertEquals("return 1", read(publication.mount, "project/main.lua"))
        assertTrue(publication.publish(saved.copy(revision = 4)))
        assertEquals(4, publication.state.bundle?.revision)
        assertNull(publication.state.error)
    }

    @Test fun `world reload restores last published sources while keeping invalid current draft and error`() {
        val original = project(mapOf("main.lua" to "return 'gültig'", "lib/tool.lua" to "return 1"))
        val store = ProjectSavedData(ProjectCodec.encode(original))
        val publication = ProjectPublication()
        assertTrue(publication.publish(store.read(), store::writePublished))
        val draft = original.copy(files = original.files.copy(documents = original.files.documents.map {
            if (it.id == original.files.entrypoint) it.copy(source = "local =") else it
        }))
        val invalid = store.commit(0, draft, null)
        assertFalse(publication.publish(invalid, store::writePublished))
        val disk = store.save(CompoundTag(), RegistryAccess.EMPTY)
        val bytes = ByteArrayOutputStream()
        NbtIo.write(disk, DataOutputStream(bytes))
        val diskAgain = NbtIo.read(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
        val reloadedStore = ProjectSavedData(diskAgain.getCompound("project"), diskAgain.getCompound("published"))
        val restored = ProjectPublication()
        restored.restore(requireNotNull(reloadedStore.readPublished()))
        assertFalse(restored.publish(reloadedStore.read(), reloadedStore::writePublished))
        assertEquals("local =", reloadedStore.read().files.documents.single { it.id == original.files.entrypoint }.source)
        assertEquals(0, restored.state.bundle?.revision)
        assertEquals(1, restored.state.savedRevision)
        assertNotNull(restored.state.error)
        assertEquals("return 'gültig'", read(restored.mount, "project/main.lua"))
        val publishedTag = diskAgain.getCompound("published")
        assertFalse(publishedTag.contains("files"))
        assertFalse(publishedTag.contains("versions"))
        assertEquals(original.files.documents.size, publishedTag.getList("sources", Tag.TAG_COMPOUND.toInt()).size)
    }

    @Test fun `publication codec refuses unknown schemas duplicate paths and invalid Lua`() {
        val bundle = ProjectBundle.create(project(mapOf("main.lua" to "return 1")))
        val encoded = ProjectBundleCodec.encode(bundle)
        assertEquals(bundle.files, ProjectBundleCodec.decode(encoded).files)
        assertThrows(IllegalArgumentException::class.java) { ProjectBundleCodec.decode(encoded.copy().also { it.putInt("schema", 999) }) }
        val duplicates = encoded.copy()
        val files = duplicates.getList("sources", Tag.TAG_COMPOUND.toInt())
        files.add(files.getCompound(0).copy())
        assertThrows(IllegalArgumentException::class.java) { ProjectBundleCodec.decode(duplicates) }
        val broken = encoded.copy()
        broken.getList("sources", Tag.TAG_COMPOUND.toInt()).getCompound(0).put("source", ListTag().also {
            it.add(net.minecraft.nbt.StringTag.valueOf("local ="))
        })
        assertThrows(IllegalArgumentException::class.java) { ProjectBundleCodec.decode(broken) }
    }

    @Test fun `launcher uses actual CC require loader with nested modules cache args and isolated globals`() {
        val sources = mapOf(
            "entry/main.lua" to """
                assert(select('#', ...) == 3)
                assert(select(1, ...) == 'first' and select(3, ...) == 'third')
                local a = require('lib.counter')
                local b = require('lib.counter')
                assert(a == b and count == 1)
                assert(require('lib').answer == 42)
                assert(require('external').value == 11)
                assert(require('empty') == true)
                -- The live mount already contains a module from the following deployment.
                -- It was absent from this snapshot and must remain absent from this run.
                local found = pcall(require, 'late')
                assert(not found)
                saved = 'inside'
                assert(_G.saved == 'inside')
                return 7, nil, 9
            """.trimIndent(),
            "lib/counter.lua" to "count = (count or 0) + 1; return {}",
            "lib/init.lua" to "return { answer = require('lib.answer') }",
            "lib/answer.lua" to "return 42",
            "empty.lua" to "local empty = true",
        )
        val launcher = ProjectBundle.create(project(sources, "entry/main.lua")).files.getValue("run.lua")
        val factory = requireNotNull(javaClass.classLoader.getResourceAsStream("data/computercraft/lua/rom/modules/main/cc/require.lua")) {
            "CC:Tweaked runtime must be available for integration tests"
        }.bufferedReader().use { it.readText() }
        runLua("""
            fs = {
              getDir = function(path) return path:match('^(.*)/') or '' end,
              combine = function(a, b) return (a .. '/' .. b):gsub('/+', '/') end,
              exists = function(path) return path == '/deploy/project/late.lua' end,
              isDir = function() return false end,
            }
            shell = { getRunningProgram = function() return 'deploy/run.lua' end }
            loadfile = function(path)
              assert(path == '/deploy/project/late.lua')
              return function() return 'following revision' end
            end
            local registry = { _LOADED = { external = { value = 11 } } }
            debug = { getregistry = function() return registry end }
            local factory
            require = function(name)
              if name == 'cc.expect' then return { expect = function(_, value) return value end } end
              assert(name == 'cc.require')
              return factory
            end
            factory = assert(load(${ProjectBundle.luaString(factory)}, '@cc.require', 't', _ENV))()
            saved = 'outside'
            local run = assert(load(${ProjectBundle.luaString(launcher)}, '@deploy/run.lua', 't', _ENV))
            local result = table.pack(run('first', nil, 'third'))
            assert(result.n == 3 and result[1] == 7 and result[2] == nil and result[3] == 9)
            assert(saved == 'outside' and count == nil)
            -- A new run has a fresh package cache and must not reuse the previous run's globals.
            run('first', nil, 'third')
        """.trimIndent())
    }

    private fun runLua(source: String) {
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        val closure = LoadState.load(state, source.byteInputStream(), "@runtime-test", state.globals())
        LuaThread.runMain(state, closure)
    }
}
