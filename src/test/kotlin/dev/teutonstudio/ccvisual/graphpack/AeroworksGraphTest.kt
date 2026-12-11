package dev.teutonstudio.ccvisual.graphpack

import dev.teutonstudio.ccvisual.graph.*
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

class AeroworksGraphTest {
    private fun catalog(): AeroworksCatalog {
        val path = System.getenv("CCVISUAL_AEROWORKS_API")
        assumeTrue(path != null, "CC-Aeroworks published catalog required for the exchange tests")
        return Files.newBufferedReader(Path.of(path!!)).use(AeroworksCatalog::read)
    }

    @Test fun `native palette preserves nil payloads and binds effect results once`() {
        val registry = NodeTypeRegistry(aeroworks = catalog())
        fun node(type: String, params: Map<String, Any> = emptyMap()) = Node(type = NodeTypeId(type), params = params)
        val event = node("aeroworks.event.cc_aeroworks_console_input")
        val write = node("aeroworks.control_desk.setDisplayNumber", mapOf("address" to "desk_0", "arg.0" to 2, "arg.1" to 42))
        val printValue = node("terminal.print")
        val printPrevious = node("terminal.print")
        val printWrite = node("terminal.print")
        val printAgain = node("terminal.print")
        val nodes = listOf(event, write, printValue, printPrevious, printWrite, printAgain)
        val exec = nodes.zipWithNext { from, to -> ExecEdge(PinRef(from.id, "next"), PinRef(to.id, "in")) }
        val data = listOf(
            DataEdge(PinRef(event.id, "result.5"), PinRef(printValue.id, "value")),
            DataEdge(PinRef(event.id, "result.8"), PinRef(printPrevious.id, "value")),
            DataEdge(PinRef(write.id, "result.0"), PinRef(printWrite.id, "value")),
            DataEdge(PinRef(write.id, "result.0"), PinRef(printAgain.id, "value")),
        )
        val graph = NodeGraph(nodes, exec, data)
        assertTrue(registry.creatable().any { it.id.value == "aeroworks.dock_handle.getTransferBuffers" })
        assertTrue(registry.creatable().any { it.id.value == "aeroworks.control_desk.setTextColor" })
        assertTrue(registry.creatable().any { it.id.value == "aeroworks.peripherals.wrap.2" })
        assertTrue(GraphValidator.isValid(graph, registry))
        assertFalse(GraphValidator.isValid(graph.copy(execConnections = exec.drop(1)), registry))
        runLua("""
            local reads, writes, count = 0, 0, 0
            local seen = {}
            os = {pullEvent = function(kind)
                assert(kind == "cc_aeroworks_console_input")
                reads = reads + 1
                return kind, "desk", 1, 2, "socket_2", "module", nil, "roll", "controls.lua", 17, 100
            end}
            peripheral = {call = function(address, method, socket, value, ...)
                assert(address == "desk_0" and method == "setDisplayNumber" and socket == 2 and value == 42)
                assert(select("#", ...) == 0)
                writes = writes + 1
                return "42"
            end}
            print = function(value) count = count + 1; seen[count] = value end
        """.trimIndent() + "\n" + LuaCodeGenerator(registry).generate(graph) + """
            assert(reads == 1 and writes == 1 and count == 4)
            assert(seen[1] == nil and seen[2] == 17 and seen[3] == "42" and seen[4] == "42")
        """.trimIndent())
    }

    @Test fun `browser demos and typed graphs compile in Cobalt under schema two`() {
        val directory = System.getenv("CCVISUAL_AEROWORKS_FIXTURES")
        assumeTrue(directory != null, "Run GraphStudio's fixture exporter before cross-project tests")
        val catalog = catalog()
        val files = Files.list(Path.of(directory!!)).use { entries ->
            entries.filter { it.toString().endsWith(".graphpack") }.toList()
        }
        assertEquals(19, files.size)
        files.forEach { path ->
            val pack = GraphPack.read(path)
            val name = path.fileName.toString().removeSuffix(".graphpack")
            assertEquals(2, pack.schema, name)
            assertTrue(AeroworksCatalog.REQUIREMENT in pack.requirements, name)
            assertEquals(if (name in setOf("touch-test", "typed-touch")) "display-handler" else "program", pack.startMode, name)
            val compiled = pack.sources(catalog)
            compiled.forEach { (file, lua) -> compileLua(lua, file) }
            val source = Files.readString(path.resolveSibling("$name.lua"))
            assertEquals(source, compiled.getValue(pack.entrypoint), name)
        }
    }

    private fun compileLua(source: String, file: String) {
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        LoadState.load(state, source.byteInputStream(), "@$file", state.globals())
    }

    private fun runLua(source: String) {
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        LuaThread.runMain(state, LoadState.load(state, source.byteInputStream(), "@aeroworks.lua", state.globals()))
    }
}
