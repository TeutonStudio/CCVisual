package dev.teutonstudio.ccvisual.graph

import dev.teutonstudio.ccvisual.project.LuaSource
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

class LuaExecutionSemanticsTest {
    private fun run(graph: NodeGraph, registry: NodeTypeRegistry = NodeTypeRegistry()): String {
        assertTrue(GraphValidator.isValid(graph, registry), GraphValidator.problems(graph, registry).toString())
        val lua = LuaCodeGenerator(registry).generate(graph)
        assertNull(LuaSource.syntaxError(lua), lua)
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        val closure = LoadState.load(state, lua.byteInputStream(), "@graph-semantics", state.globals())
        LuaThread.runMain(state, closure)
        return lua
    }

    @Test fun `executable external and method calls run once and return distinct values`() {
        val card = FunctionCardDefinition(path = "calls.lua", symbol = "produce", displayName = "Erzeugen", returns = listOf(
            FunctionSocket("return.0", "first", "Erstes Ergebnis"), FunctionSocket("return.1", "second", "Zweites Ergebnis")))
        for (typed in listOf(false, true)) {
            val setup = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to """
                local calls = 0
                local first, second
                local function produce() calls = calls + 1; return 10, 20 end
                local function consume(a, b) first, second = a, b end
            """.trimIndent()))
            val producer = Node(type = NodeTypeId(if (typed) "function.card.${card.id}" else "function.external"),
                params = mapOf("callSymbol" to "produce", "rawArguments" to "", "returnCount" to 2))
            val consumer = Node(type = NodeTypeId("function.external"), params = mapOf("callSymbol" to "consume", "rawArguments" to "nil, nil"))
            val check = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "assert(calls == 1); assert(first == 10); assert(second == 20)"))
            val flow = listOf(setup, producer, consumer, check)
            val graph = NodeGraph(flow, flow.zipWithNext { a, b -> ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "in")) }, listOf(
                DataEdge(PinRef(producer.id, if (typed) "return.0" else "result"), PinRef(consumer.id, "arg.0")),
                DataEdge(PinRef(producer.id, if (typed) "return.1" else "result.1"), PinRef(consumer.id, "arg.1"))))
            val lua = run(graph, NodeTypeRegistry(functionCards = listOf(card)))
            assertEquals(2, Regex("produce\\(").findAll(lua).count(), lua) // declaration plus exactly one call
            assertTrue("local __ccvisual_" in lua)
        }
    }

    @Test fun `generic executable call saves its output once`() {
        val setup = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "local calls = 0; local function tick() calls = calls + 1; return 7 end"))
        val call = Node(type = NodeTypeId("function.call"), params = mapOf("function" to "tick"))
        val set = Node(type = NodeTypeId("variable.set"), params = mapOf("name" to "answer"))
        val check = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "assert(calls == 1); assert(answer == 7)"))
        val nodes = listOf(setup, call, set, check)
        run(NodeGraph(nodes, nodes.zipWithNext { a, b -> ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "in")) },
            listOf(DataEdge(PinRef(call.id, "result"), PinRef(set.id, "value")))))
    }

    @Test fun `assigned results are reused and extra return temporaries stay local`() {
        val setup = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "local calls = 0; local function produce() calls = calls + 1; return 10, 20 end"))
        val call = Node(type = NodeTypeId("function.external"), params = mapOf("callSymbol" to "produce", "rawArguments" to "", "result.0" to "first", "returnCount" to 2))
        val set = Node(type = NodeTypeId("variable.set"), params = mapOf("name" to "second"))
        val check = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "assert(calls == 1); assert(first == 10 and second == 20); for k in pairs(_G) do assert(not k:match('^__ccvisual_')) end"))
        val nodes = listOf(setup, call, set, check)
        run(NodeGraph(nodes, nodes.zipWithNext { a, b -> ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "in")) },
            listOf(DataEdge(PinRef(call.id, "result.1"), PinRef(set.id, "value")))))
    }

    @Test fun `a pure data call is inlined rather than also executed as a root`() {
        val setup = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "local calls = 0; local function tick() calls = calls + 1; return 9 end"))
        val call = Node(type = NodeTypeId("function.call"), params = mapOf("function" to "tick"))
        val set = Node(type = NodeTypeId("variable.set"), params = mapOf("name" to "answer"))
        val check = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "assert(calls == 1 and answer == 9)"))
        run(NodeGraph(listOf(setup, call, set, check), listOf(
            ExecEdge(PinRef(setup.id, "next"), PinRef(set.id, "in")), ExecEdge(PinRef(set.id, "next"), PinRef(check.id, "in"))),
            listOf(DataEdge(PinRef(call.id, "result"), PinRef(set.id, "value")))))
    }

    @Test fun `rewiring the method self input changes the receiver`() {
        val card = FunctionCardDefinition(path = "calls.lua", symbol = "C:step", displayName = "Schritt", parameters = listOf(FunctionSocket("arg.self", "self", "Objekt")))
        val setup = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "local a = {}; local b = {}; function b:step() assert(self == b); called = true end"))
        val receiver = Node(type = NodeTypeId("variable.get"), params = mapOf("name" to "b"))
        val call = Node(type = NodeTypeId("function.card.${card.id}"), params = mapOf("callSymbol" to "a:step", "rawArguments" to ""))
        val check = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "assert(called)"))
        run(NodeGraph(listOf(setup, receiver, call, check), listOf(
            ExecEdge(PinRef(setup.id, "next"), PinRef(call.id, "in")), ExecEdge(PinRef(call.id, "next"), PinRef(check.id, "in"))),
            listOf(DataEdge(PinRef(receiver.id, "value"), PinRef(call.id, "arg.self")))), NodeTypeRegistry(functionCards = listOf(card)))
    }
}
