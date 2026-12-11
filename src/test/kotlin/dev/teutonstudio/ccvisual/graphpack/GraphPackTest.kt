package dev.teutonstudio.ccvisual.graphpack

import com.google.gson.JsonPrimitive
import dev.teutonstudio.ccvisual.project.LuaProject
import dev.teutonstudio.ccvisual.project.ProjectCodec
import dev.teutonstudio.ccvisual.runtime.ProjectBundle
import dev.teutonstudio.ccvisual.runtime.ProjectBundleCodec
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GraphPackTest {
    @Test fun `editable Lua cards resolve exact definitions and round trip through world data`() {
        val pack = GraphPack.decode(zip(
            "manifest.json" to """{"format":"graphstudio.graphpack","schema":1,"name":"Paket","root":"root",
                "entrypoint":"main.lua","cards":[{"id":"root","path":"cards/0.json","name":"Root","file":"main.lua"},
                {"id":"child","path":"cards/1.json","name":"Child"}],"files":["lib/value.lua","data.txt"],"requirements":["teutonlib"]}""",
            "cards/0.json" to """{"mode":"syntax","root":"chunk","nodes":[
                {"id":"chunk","kind":"LUA_SYNTAX","label":"Root","x":0,"y":0,"output":"LUA_CHUNK",
                 "inputs":[{"id":"child","label":"Expression","type":"LUA_EXPRESSION","source":"call"}],
                 "params":{"pieces":["return "," + require('lib.value')"]}},
                {"id":"call","kind":"LUA_SYNTAX","label":"Child","x":100,"y":0,"reference":"child",
                 "output":"LUA_EXPRESSION","inputs":[],"params":{"pieces":[""],"inline":true}}]}""",
            "cards/1.json" to """{"mode":"syntax","root":"literal","nodes":[{"id":"literal","kind":"LUA_SYNTAX",
                 "label":"Child","x":1,"y":2,"output":"LUA_EXPRESSION","inputs":[],"params":{"pieces":["40"]}}]}""",
            "files/lib/value.lua" to "return 2",
            "files/data.txt" to "ä",
        ))
        assertEquals("return 40 + require('lib.value')", pack.sources()["main.lua"])
        val child = pack.graphCard("child")
        val edited = pack.withCard(child.copy(nodes = child.nodes.map { node ->
            node.copy(params = node.params.deepCopy().apply { array("pieces").set(0, JsonPrimitive("41")) })
        }))
        assertEquals("return 41 + require('lib.value')", edited.sources()["main.lua"])
        val old = LuaProject.create()
        val project = old.copy(files = old.files.copy(graphPack = edited))
        val roundtrip = ProjectCodec.copy(project)
        assertEquals(project, roundtrip)
        val bundle = ProjectBundle.create(roundtrip)
        assertEquals("return 41 + require('lib.value')", bundle.files["project/main.lua"])
        assertArrayEquals("ä".encodeToByteArray(), ProjectBundleCodec.decode(ProjectBundleCodec.encode(bundle)).binaryFiles()["project/data.txt"])
    }

    @Test fun `ZIP traversal and missing data are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            GraphPack.decode(zip("../main.lua" to "print(1)"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            GraphPack.decode(zip("manifest.json" to """{"format":"graphstudio.graphpack","schema":1,
                "name":"Test","entrypoint":"main.lua","root":"root","cards":[{"id":"root","path":"cards/0.json","name":"Root"}],
                "files":["main.lua"],"requirements":[]}"""))
        }
    }

    @Test fun `generated browser fixtures import and publish`() {
        val directory = System.getenv("CCVISUAL_GRAPHPACK_FIXTURES")
        assumeTrue(directory != null, "Browser fixtures are optional for a standalone CCVisual checkout")
        val count = GraphPack.read(Path.of(directory!!, "ccvisual-count.graphpack"))
        val program = count.sources().getValue(count.entrypoint)
        assertEquals("for _gsi1 = 1, 4 do\n    print(\"Gemeinsamer Anzahlwert\")\nend\n", program)
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        val validate = "local count = 0; print = function() count = count + 1 end\n" + program + "\nassert(count == 4)"
        LuaThread.runMain(state, LoadState.load(state, validate.byteInputStream(), "@count.lua", state.globals()))
        val scada = GraphPack.read(Path.of(directory, "ccvisual-scada.graphpack"))
        val project = LuaProject.create().let { it.copy(files = it.files.copy(graphPack = scada)) }
        val published = ProjectBundle.create(project)
        assertEquals(234, published.sourcePaths.size)
        assertEquals("startup.lua", published.entrypoint)
        java.util.zip.ZipFile(Path.of(directory, "ccvisual-scada.graphpack").toFile()).use { archive ->
            published.sourcePaths.forEach { path ->
                val original = archive.getInputStream(archive.getEntry("files/$path")).bufferedReader().use { it.readText() }
                assertEquals(original, published.files["project/$path"], path)
            }
        }
        assertTrue(scada.cards.size > 1_000)
        assertEquals(published.sourcePaths, ProjectBundleCodec.decode(ProjectBundleCodec.encode(published)).sourcePaths)
    }

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { archive ->
            files.forEach { (name, data) ->
                archive.putNextEntry(ZipEntry(name))
                archive.write(data.encodeToByteArray())
                archive.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
