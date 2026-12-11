package dev.teutonstudio.ccvisual.graph

import dev.teutonstudio.ccvisual.project.LuaSource
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

class StandardNodesTest {
    private val registry = NodeTypeRegistry()
    private fun node(type: String, vararg params: Pair<String, Any>) = Node(type = NodeTypeId(type),
        params = registry[NodeTypeId(type)]?.defaultParams.orEmpty() + params.toMap())
    private fun data(from: Node, output: String, to: Node, input: String) = DataEdge(PinRef(from.id, output), PinRef(to.id, input))
    private fun sequence(vararg nodes: Node) = nodes.toList().zipWithNext { a, b -> ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "in")) }
    private fun run(graph: NodeGraph, registry: NodeTypeRegistry = this.registry): String {
        assertTrue(GraphValidator.isValid(graph, registry), GraphValidator.problems(graph, registry).toString())
        val lua = LuaCodeGenerator(registry).generate(graph)
        assertNull(LuaSource.syntaxError(lua), lua)
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        LuaThread.runMain(state, LoadState.load(state, lua.byteInputStream(), "@standard-nodes", state.globals()))
        return lua
    }

    @Test fun `one event supplies its name and multiple arguments without pulling again`() {
        val setup = node("raw.lua", "code" to """
            local pulls, values = 0, {}
            local os = {}
            os.pullEvent = function(filter)
                assert(filter == nil)
                pulls = pulls + 1
                return "monitor_touch", "left", 4, 8
            end
            print = function(value) values[#values + 1] = value end
        """.trimIndent())
        val event = node("event.wait")
        val name = node("terminal.print")
        val side = node("terminal.print")
        val x = node("terminal.print")
        val check = node("raw.lua", "code" to "assert(pulls == 1); assert(values[1] == 'monitor_touch' and values[2] == 'left' and values[3] == 4)")
        val lua = run(NodeGraph(listOf(setup, event, name, side, x, check), sequence(setup, event, name, side, x, check), listOf(
            data(event, "event", name, "value"), data(event, "arg1", side, "value"), data(event, "arg2", x, "value"))))
        assertEquals(2, Regex("os\\.pullEvent").findAll(lua).count(), lua) // stub plus exactly one pull
    }

    @Test fun `timer waiting ignores other timer ids and evaluates its id once`() {
        val setup = node("raw.lua", "code" to """
            local starts, pulls = 0, 0
            local os = {}
            os.startTimer = function(seconds) assert(seconds == 2); starts = starts + 1; return 42 end
            os.pullEvent = function(filter) assert(filter == "timer"); pulls = pulls + 1; return "timer", pulls == 1 and 3 or 42 end
        """.trimIndent())
        val timer = node("timer.start", "seconds" to 2.0)
        val wait = node("timer.wait")
        val check = node("raw.lua", "code" to "assert(starts == 1 and pulls == 2)")
        run(NodeGraph(listOf(setup, timer, wait, check), sequence(setup, timer, wait, check), listOf(data(timer, "timer", wait, "timer"))))
    }

    @Test fun `table creation has stable identity across writes reads and list operations`() {
        val create = node("table.create")
        val set = node("table.set", "key" to "name", "value" to "Minecraft")
        val append = node("table.insert", "value" to 7.0)
        val get = node("table.get", "key" to "name")
        val length = node("table.length")
        val text = node("variable.set", "name" to "name")
        val size = node("variable.set", "name" to "size")
        val check = node("raw.lua", "code" to "assert(name == 'Minecraft' and size == 1)")
        run(NodeGraph(listOf(create, set, append, get, length, text, size, check), sequence(create, set, append, text, size, check), listOf(
            data(create, "table", set, "table"), data(create, "table", append, "table"), data(create, "table", get, "table"),
            data(create, "table", length, "table"), data(get, "value", text, "value"), data(length, "result", size, "value"))))
    }

    @Test fun `literal contains searches treat patterns as text and strings preserve control characters`() {
        val value = "A\r\n\t\u0000\\\"9"
        val literal = node("literal.string", "value" to value)
        val set = node("variable.set", "name" to "text")
        val contains = node("string.contains", "text" to "100% [done]", "search" to "% [")
        val found = node("variable.set", "name" to "found")
        val comparison = node("logic.compare", "operator" to ">=", "left" to 15.0, "right" to 10.0)
        val negate = node("logic.not")
        val result = node("variable.set", "name" to "result")
        val check = node("raw.lua", "code" to "assert(#text == 8 and text:byte(2) == 13 and text:byte(5) == 0); assert(found and not result)")
        run(NodeGraph(listOf(literal, set, contains, found, comparison, negate, result, check), sequence(set, found, result, check), listOf(
            data(literal, "value", set, "value"), data(contains, "result", found, "value"), data(comparison, "result", negate, "value"), data(negate, "result", result, "value"))))
    }

    @Test fun `repeat count is evaluated once while body executes the requested number of times`() {
        val setup = node("raw.lua", "code" to "local calls, count = 0, 0; local function amount() calls = calls + 1; return 3.8 end")
        val amount = node("function.call", "function" to "amount")
        val repeat = node("control.repeat")
        val body = node("raw.lua", "code" to "count = count + 1")
        val check = node("raw.lua", "code" to "assert(calls == 1 and count == 3)")
        run(NodeGraph(listOf(setup, amount, repeat, body, check), sequence(setup, repeat, check) + ExecEdge(PinRef(repeat.id, "body"), PinRef(body.id, "in")),
            listOf(data(amount, "result", repeat, "count"))))
    }

    @Test fun `peripheral result is captured once before multiple consumers`() {
        val definition = NodeTypeDefinition(NodeTypeId("peripheral.monitor.getSize"), "Größe lesen", "Peripherie", listOf(
            ExecPin("in", "Eingang", PinDirection.INPUT), DataPin("handle", "Gerät", PinDirection.INPUT, DataType.PERIPHERAL_HANDLE),
            DataPin("result", "Ergebnis", PinDirection.OUTPUT, DataType.NUMBER), ExecPin("next", "Weiter", PinDirection.OUTPUT)), "")
        val custom = NodeTypeRegistry(NodeTypeRegistry.builtins() + definition)
        val setup = node("raw.lua", "code" to "local calls = 0; local device = {getSize = function() calls = calls + 1; return 7 end}")
        val handle = node("variable.get", "name" to "device")
        val read = Node(type = definition.id)
        val a = node("variable.set", "name" to "a")
        val b = node("variable.set", "name" to "b")
        val check = node("raw.lua", "code" to "assert(calls == 1 and a == 7 and b == 7)")
        run(NodeGraph(listOf(setup, handle, read, a, b, check), sequence(setup, read, a, b, check), listOf(
            data(handle, "value", read, "handle"), data(read, "result", a, "value"), data(read, "result", b, "value"))), custom)
    }

    @Test fun `project calls accept literal pin values and connected inputs override those values`() {
        val card = FunctionCardDefinition(path = "main.lua", symbol = "calculate", displayName = "Berechnen", parameters = listOf(
            FunctionSocket("arg.a", "a", "Zahl", DataType.NUMBER), FunctionSocket("arg.text", "text", "Text", DataType.STRING)),
            returns = listOf(FunctionSocket("return.result", "result", "Ergebnis", DataType.NUMBER)))
        val custom = NodeTypeRegistry(functionCards = listOf(card))
        for (wired in listOf(false, true)) {
            val setup = node("raw.lua", "code" to "local function calculate(a, text) assert(text == 'line\\n2'); return a + 1 end")
            val call = Node(type = NodeTypeId("function.card.${card.id}"), params = mapOf("rawArguments" to "", "arg.a" to 3.0, "arg.text" to "line\n2"))
            val value = node("literal.number", "value" to 8.0)
            val result = node("variable.set", "name" to "answer")
            val check = node("raw.lua", "code" to "assert(answer == ${if (wired) 9 else 4})")
            run(NodeGraph(listOf(setup, call, value, result, check), sequence(setup, call, result, check),
                listOf(data(call, "return.result", result, "value")) + if (wired) listOf(data(value, "value", call, "arg.a")) else emptyList()), custom)
        }
        val source = "calculate( 2, 'line\\n2' ) -- retained\n"
        val imported = LuaNodeSource.capture(Node(type = NodeTypeId("function.card.${card.id}"), params = mapOf("rawArguments" to " 2, 'line\\n2' ")), source)
        assertEquals(source, LuaCodeGenerator(custom).generate(NodeGraph(listOf(imported))))
    }

    @Test fun `function output constants replace captured nil returns and preserve remaining raw slots`() {
        val card = FunctionCardDefinition(path = "main.lua", symbol = "answer", displayName = "Antwort", returns = listOf(
            FunctionSocket("return.number", "number", "Zahl"), FunctionSocket("return.text", "text", "Text")))
        val custom = NodeTypeRegistry(functionCards = listOf(card))
        val input = Node(type = NodeTypeId("function.input"), params = mapOf("functionId" to card.id))
        val output = LuaNodeSource.capture(Node(type = NodeTypeId("function.output"), params = mapOf("functionId" to card.id, "rawValues" to "nil, 'retained'")),
            "return nil, 'retained' -- tail\n")
        val original = NodeGraph(listOf(input, output), sequence(input, output))
        assertEquals("return nil, 'retained' -- tail\n", LuaCodeGenerator(custom).generate(original))
        val configured = output.copy(params = output.params + ("return.number" to 7.0))
        val source = LuaCodeGenerator(custom).generate(original.copy(nodes = listOf(input, configured)))
        assertTrue("-- tail" in source)
        run(NodeGraph(listOf(node("raw.lua", "code" to "local function answer()\n$source\nend\nlocal a, b = answer(); assert(a == 7 and b == 'retained')"))))
        val literal = node("literal.number", "value" to 12.0)
        val wired = original.copy(nodes = listOf(input, configured, literal), dataConnections = listOf(data(literal, "value", configured, "return.number")))
        val wiredSource = LuaCodeGenerator(custom).generate(wired)
        run(NodeGraph(listOf(node("raw.lua", "code" to "local function answer()\n$wiredSource\nend\nlocal a, b = answer(); assert(a == 12 and b == 'retained')"))))
    }

    @Test fun `standard nodes reject wrong pin types invalid configuration and premature effect reads`() {
        val text = node("literal.string")
        val output = node("redstone.set_output")
        assertFalse(GraphValidator.isValid(NodeGraph(listOf(text, output), dataConnections = listOf(data(text, "value", output, "powered")))))
        for (invalid in listOf(node("redstone.set_analog_output", "strength" to 15.5), node("redstone.get_input", "side" to "north"),
            node("control.sleep", "seconds" to -1.0), node("logic.compare", "operator" to "or error('injected') or"), node("literal.number", "value" to Double.NaN))) {
            assertFalse(GraphValidator.isValid(NodeGraph(listOf(invalid))), invalid.toString())
            assertTrue(GraphValidator.problems(NodeGraph(listOf(invalid))).any { it.nodeId == invalid.id })
        }
        val event = node("event.wait")
        val print = node("terminal.print")
        val graph = NodeGraph(listOf(event, print), dataConnections = listOf(data(event, "event", print, "value")))
        assertFalse(GraphValidator.isValid(graph))
        assertTrue(GraphValidator.problems(graph).any { "Ausführungsanschluss" in it.message })
        assertTrue(GraphValidator.isValid(graph.copy(execConnections = sequence(event, print))))
    }
}
