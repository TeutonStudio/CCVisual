package dev.teutonstudio.ccvisual.graph

import org.junit.jupiter.api.Assertions.*
import dev.teutonstudio.ccvisual.project.LuaSource
import org.junit.jupiter.api.Test

class LuaRoundTripTest {
    private val registry = NodeTypeRegistry()
    private val generator = LuaCodeGenerator(registry)
    private val parser = LuaGraphParser()

    @Test fun `five representative programs survive Lua round trip`() {
        val programs = listOf(
            "if ready then\n    print(\"yes\")\nelse\n    print(\"no\")\nend",
            "while running do\n    os.sleep(1)\nend",
            "counter = counter + 1",
            "monitor.write(\"hello\")",
            "draw_status(ready)",
        )
        programs.forEach { lua ->
            val graph = parser.parse(lua)
            assertEquals(normalize(lua), normalize(generator.generate(graph)))
        }
    }

    @Test fun `repeat loop is an editable lossless branch graph`() {
        val source = "repeat\n  coroutine.yield()\nuntil done"
        val graph = parser.parse(source)
        assertEquals(NodeTypeId("flow.loop"), graph.nodes.first().type)
        assertTrue(graph.execConnections.any { it.from.pinId == "body.0" })
        assertEquals(source, generator.generate(graph))
    }

    @Test fun `complete Lua syntax comments whitespace closures and line endings survive exactly`() {
        val programs = listOf(
            "-- comment\r\nlocal a, b = call( 1, { 2, 3 } ) -- tail\r\nreturn a, b\r\n",
            "local t = { method = function(x, ...) return x, ... end }\nreturn t",
            "local function factory(x) return function(y) return x + y end end\nreturn factory(2)(3)\n",
            "local s = [==[end, function, -- literal]==]\n--[=[ multi\nline ]=]\nreturn s\n",
            "for k, v in pairs({ 1, 2 }) do\n  if k == 1 then\n    print(v)\n  elseif k == 2 then\n    print(k)\n  else\n    break\n  end\nend\n",
            "local count = 0; repeat count = count + 1 until count > 3\nreturn count",
            "do\n  local value = 0\n  while value < 2 do\n    value = value + 1\n  end\nend\n",
            "-- only a comment\n\n",
            "\t\r\n",
            "",
        )
        programs.forEach { source ->
            assertNull(LuaSource.syntaxError(source), source)
            val graph = parser.parse(source)
            assertTrue(GraphValidator.isValid(graph, registry), source)
            assertEquals(source, generator.generate(graph), source)
        }
    }

    @Test fun `branch call edits preserve the condition else branch and comments`() {
        val source = "-- head\nif ready then\n  print( 1 ) -- first\nelseif retry then\n  print(2)\nelse\n  print(3)\nend\nprint(4)\n"
        val graph = parser.parse(source)
        val call = graph.nodes.single { it.params["rawArguments"] == " 1 " }
        val changed = graph.copy(nodes = graph.nodes.map { if (it.id == call.id) it.copy(params = it.params + ("rawArguments" to "10")) else it })
        val lua = generator.generate(changed)
        assertEquals(source.replace("print( 1 )", "print(10)"), lua)
        assertNull(LuaSource.syntaxError(lua))
    }

    @Test fun `local call and assignment stay local after graph edits`() {
        val source = "local value = sensor( 1 )\nlocal counter = 2\nreturn value, counter\n"
        val graph = parser.parse(source)
        val changed = graph.copy(nodes = graph.nodes.map { node -> when {
            node.params["callSymbol"] == "sensor" -> node.copy(params = node.params + ("rawArguments" to "3"))
            node.type.value == "variable.set" -> node.copy(params = node.params + ("rawValue" to "4"))
            else -> node
        } })
        assertEquals("local value = sensor(3)\nlocal counter = 4\nreturn value, counter\n", generator.generate(changed))
    }

    @Test fun `if continuation is emitted after the closing end`() {
        val branch = Node(type = NodeTypeId("control.if"), params = mapOf("condition" to true))
        val then = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "print(1)"))
        val next = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "print(2)"))
        val graph = NodeGraph(listOf(branch, then, next), listOf(
            ExecEdge(PinRef(branch.id, "then"), PinRef(then.id, "in")),
            ExecEdge(PinRef(branch.id, "next"), PinRef(next.id, "in")),
        ))
        assertTrue(GraphValidator.isValid(graph, registry))
        assertEquals("if true then\n    print(1)\nend\nprint(2)\n", generator.generate(graph))
    }

    @Test fun `connected external argument and assigned return use values without repeating the call`() {
        val graph = parser.parse("local a, b = make(1)\nconsume(b)\n")
        val make = graph.nodes.first()
        val consume = graph.nodes.last()
        val number = Node(type = NodeTypeId("literal.number"), params = mapOf("value" to 5))
        val changed = graph.copy(nodes = graph.nodes + number, dataConnections = listOf(
            DataEdge(PinRef(number.id, "value"), PinRef(make.id, "arg.0")),
            DataEdge(PinRef(make.id, "result"), PinRef(consume.id, "arg.0")),
        ))
        assertEquals("local a, b = make(5)\nconsume(a)\n", generator.generate(changed))
    }

    private fun normalize(lua: String) = lua.trim().lines().joinToString("\n") { it.trimEnd() }
}
