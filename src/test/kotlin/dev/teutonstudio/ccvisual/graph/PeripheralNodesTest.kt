package dev.teutonstudio.ccvisual.graph

import dev.teutonstudio.ccvisual.project.LuaSource
import dev.teutonstudio.ccvisual.project.LuaProject
import dev.teutonstudio.ccvisual.project.ProjectCodec
import dev.teutonstudio.ccvisual.project.ProjectDocument
import dev.teutonstudio.ccvisual.project.ProjectDocuments
import dev.teutonstudio.ccvisual.project.ProjectFiles
import dev.teutonstudio.ccvisual.runtime.ProjectBundle
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

class PeripheralNodesTest {
    private val registry = NodeTypeRegistry()
    private fun node(type: String, vararg params: Pair<String, Any>) = Node(type = NodeTypeId(type),
        params = registry[NodeTypeId(type)]?.defaultParams.orEmpty() + params.toMap())

    @Test fun `side and nickname adapters both expose string to peripheral without execution pins`() {
        for ((type, input, label) in listOf(Triple("peripheral.wrap", "side", "Seite"), Triple("peripheral.wrap_nickname", "nickname", "Spitzname"))) {
            val definition = registry.creatable().single { it.id == NodeTypeId(type) }
            assertEquals(DataPin(input, label, PinDirection.INPUT, DataType.STRING), definition.pins[0])
            assertEquals(DataType.PERIPHERAL_HANDLE, (definition.pins[1] as DataPin).dataType)
            assertFalse(definition.pins.any { it is ExecPin })
        }
    }

    @Test fun `nickname adapter resolves literal and connected values and wraps the returned address`() {
        for (connected in listOf(false, true)) {
            val nickname = "Öl \"oben\""
            val setup = node("raw.lua", "code" to """
                local lookups, wraps = 0, 0
                local device = { value = 7 }
                local peripheral = { wrap = function(address)
                    assert(address == "teutonlib:link_123"); wraps = wraps + 1; return device
                end }
                local require = function(name)
                    assert(name == "ccvisual.peripherals")
                    return { resolveNickname = function(nickname)
                        assert(nickname == ${ProjectBundle.luaString(nickname)}); lookups = lookups + 1
                        return "teutonlib:link_123"
                    end }
                end
            """.trimIndent())
            val handle = node("peripheral.wrap_nickname", "nickname" to if (connected) "unused" else nickname)
            val literal = node("literal.string", "value" to nickname)
            val result = node("variable.set", "name" to "resolved")
            val check = node("raw.lua", "code" to "assert(resolved == device and lookups == 1 and wraps == 1)")
            val graph = NodeGraph(listOf(setup, handle, literal, result, check),
                listOf(setup, result, check).zipWithNext { a, b -> ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "in")) },
                listOf(DataEdge(PinRef(handle.id, "handle"), PinRef(result.id, "value"))) +
                    if (connected) listOf(DataEdge(PinRef(literal.id, "value"), PinRef(handle.id, "nickname"))) else emptyList())
            assertTrue(GraphValidator.isValid(graph), GraphValidator.problems(graph).toString())
            val source = LuaCodeGenerator(registry).generate(graph)
            assertNull(LuaSource.syntaxError(source), source)
            assertEquals(source, LuaCodeGenerator(registry).generate(LuaGraphParser().parse(source)))
            val state = LuaState()
            CoreLibraries.standardGlobals(state)
            LuaThread.runMain(state, LoadState.load(state, source.byteInputStream(), "@peripheral-nickname", state.globals()))
        }
    }

    @Test fun `generic addon calls preserve argument types and return values in execution order`() {
        val setup = node("raw.lua", "code" to """
            local calls = 0
            local peripheral = {call = function(address, method, value)
                assert(address == "drive_0" and method == "test" and value == 12)
                calls = calls + 1
                return "first", "second"
            end}
        """.trimIndent())
        val invoke = node("cc_device.invoke", "address" to "drive_0", "method" to "test",
            "argumentCount" to 1, "returnCount" to 2, "arg.0" to 12)
        val first = node("variable.set", "name" to "first")
        val second = node("variable.set", "name" to "second")
        val check = node("raw.lua", "code" to "assert(calls == 1 and first == 'first' and second == 'second')")
        val nodes = listOf(setup, invoke, first, second, check)
        val graph = NodeGraph(nodes, nodes.zipWithNext { a, b -> ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "in")) },
            listOf(DataEdge(PinRef(invoke.id, "result.0"), PinRef(first.id, "value")),
                DataEdge(PinRef(invoke.id, "result.1"), PinRef(second.id, "value"))))
        assertTrue(GraphValidator.isValid(graph, registry), GraphValidator.problems(graph, registry).toString())
        val source = LuaCodeGenerator(registry).generate(graph)
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        LuaThread.runMain(state, LoadState.load(state, source.byteInputStream(), "@cc-extension", state.globals()))
    }

    @Test fun `existing side adapter still generates normal peripheral wrap`() {
        val handle = node("peripheral.wrap", "side" to "back")
        val result = node("variable.set", "name" to "device")
        assertEquals("device = peripheral.wrap(\"back\")\n", LuaCodeGenerator(registry).generate(NodeGraph(listOf(handle, result),
            dataConnections = listOf(DataEdge(PinRef(handle.id, "handle"), PinRef(result.id, "value"))))))
    }

    @Test fun `nickname expression identity survives unrelated graph edits saving and Lua reparsing`() {
        val original = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "device = nil\ncount = 1\n")
        val owner = original.graph.nodes.first()
        val other = original.graph.nodes.last()
        val handle = node("peripheral.wrap_nickname")
        val nickname = node("literal.string", "value" to "Pumpe")
        val edges = listOf(DataEdge(PinRef(nickname.id, "value"), PinRef(handle.id, "nickname")),
            DataEdge(PinRef(handle.id, "handle"), PinRef(owner.id, "value")))
        var document = ProjectDocuments.editGraph(original, original.graph.copy(
            nodes = original.graph.nodes + listOf(handle, nickname), dataConnections = edges))
        document = ProjectDocuments.editGraph(document, document.graph.copy(nodes = document.graph.nodes.map {
            if (it.id == other.id) it.copy(params = it.params + ("rawValue" to "2")) else it
        }))
        assertTrue("count = 2" in document.source, document.source)
        val reopened = ProjectCodec.copy(LuaProject(files = ProjectFiles(listOf(document), document.id))).files.documents.single()
        assertEquals(handle, reopened.graph.nodes.single { it.id == handle.id })
        assertEquals(edges, reopened.graph.dataConnections)
        val reparsed = ProjectDocuments.editLua(reopened, "-- unrelated header\n" + reopened.source)
        assertEquals(handle, reparsed.graph.nodes.single { it.id == handle.id })
        assertEquals(edges, reparsed.graph.dataConnections)
        val renamed = ProjectDocuments.editGraph(reparsed, reparsed.graph.copy(nodes = reparsed.graph.nodes.map {
            if (it.id == nickname.id) it.copy(params = it.params + ("value" to "Motor")) else it
        }))
        assertTrue("resolveNickname(\"Motor\")" in renamed.source, renamed.source)
        assertFalse("resolveNickname(\"Pumpe\")" in renamed.source, renamed.source)
    }

    @Test fun `nickname expression remains editable inside a saved method graph`() {
        val original = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "function device()\n  return peripheral.wrap(\"back\")\nend\n")
        val card = original.functionCards.single()
        assertEquals(DataType.PERIPHERAL_HANDLE, card.returns.single().dataType)
        val output = card.graph.nodes.single { it.type.value == "function.output" }
        val handle = node("peripheral.wrap_nickname", "nickname" to "Pumpe")
        val graph = card.graph.copy(nodes = card.graph.nodes + handle, dataConnections = listOf(
            DataEdge(PinRef(handle.id, "handle"), PinRef(output.id, card.returns.single().id))))
        val document = ProjectDocuments.editFunctionGraph(original, card.id, graph)
        val reopened = ProjectCodec.copy(LuaProject(files = ProjectFiles(listOf(document), document.id))).files.documents.single()
        assertEquals(graph, reopened.functionCards.single().graph)
        val reparsed = ProjectDocuments.editLua(reopened, "-- unrelated header\n" + reopened.source)
        val reparsedCard = reparsed.functionCards.single()
        val retainedHandle = reparsedCard.graph.nodes.single { it.id == handle.id }
        // Lua rescanning may arrange expression nodes, while their identity and values stay editable.
        assertEquals(handle.id, retainedHandle.id)
        assertEquals(handle.type, retainedHandle.type)
        assertEquals(handle.params, retainedHandle.params)
        assertEquals(graph.dataConnections, reparsedCard.graph.dataConnections)
        val renamed = ProjectDocuments.editFunctionGraph(reparsed, reparsedCard.id,
            reparsedCard.graph.copy(nodes = reparsedCard.graph.nodes.map {
                if (it.id == handle.id) it.copy(params = it.params + ("nickname" to "Motor")) else it
            }))
        assertTrue("resolveNickname(\"Motor\")" in renamed.source, renamed.source)
        assertFalse("resolveNickname(\"Pumpe\")" in renamed.source, renamed.source)
    }
}
