package dev.teutonstudio.ccvisual.graph

import dev.teutonstudio.ccvisual.project.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class FunctionCardsTest {
    @Test fun `scanner finds named local assigned method nested vararg returns and events`() {
        val source = """
            local assigned = function(a, ...)
                return a, "ok"
            end
            local function helper(flag)
                local function nested(value) return value end
                return nested(flag)
            end
            function C:update(dt)
                local event = os.pullEvent("key")
                os.pullEvent()
                os.queueEvent("flight_done", dt)
                return m.v(1, 2, 3)
            end
        """.trimIndent() + "\n"
        val scan = LuaFunctionCards.scan(UUID.randomUUID(), "hsp/control.lua", source)
        assertEquals(setOf("assigned", "helper", "helper::nested", "C:update"), scan.cards.map { it.qualifiedName }.toSet())
        val assigned = scan.cards.single { it.symbol == "assigned" }
        assertEquals(listOf("a", "..."), assigned.parameters.map { it.codeName })
        assertEquals(listOf(DataType.ANY, DataType.STRING), assigned.returns.map { it.inferredType })
        val method = scan.cards.single { it.symbol == "C:update" }
        assertEquals(listOf("self", "dt"), method.parameters.map { it.codeName })
        assertEquals(DataType.NUMBER, method.parameters.last().inferredType)
        assertEquals(DataType.VECTOR, method.returns.single().inferredType)
        assertEquals(setOf(PinDirection.INPUT, PinDirection.OUTPUT), method.events.map { it.direction }.toSet())
        assertEquals("Flugregelung aktualisieren", method.displayName)
    }

    @Test fun `function ids and manual metadata survive whitespace comments and body edits`() {
        val first = LuaFunctionCards.scan(UUID.randomUUID(), "ui.lua", "function U.render(value)\n return value\nend\n")
        val customized = first.cards.single().copy(
            displayName = "Cockpit zeichnen",
            parameters = first.cards.single().parameters.map { it.copy(displayName = "Anzeigeinhalt", typeOverride = DataType.TABLE) },
            events = listOf(FunctionEvent("manual", "redraw", "Neu zeichnen", PinDirection.INPUT, manual = true)),
        )
        val second = LuaFunctionCards.scan(UUID.randomUUID(), "ui.lua", "-- Kommentar\nfunction U.render(value) return { value } end\n", listOf(customized))
        val card = second.cards.single()
        assertEquals(customized.id, card.id)
        assertEquals("Cockpit zeichnen", card.displayName)
        assertEquals("Anzeigeinhalt", card.parameters.single().displayName)
        assertEquals(DataType.TABLE, card.parameters.single().typeOverride)
        assertTrue(card.events.single { it.id == "manual" }.manual)
    }

    @Test fun `project resolves require constructor and later method calls with data flow`() {
        var project = LuaProject.create("Heli")
        project = ProjectOperations.addFile(project, "hsp/control.lua")
        val main = ProjectDocuments.editLua(project.files.documents.single { it.path == "main.lua" }, """
            local Controller = require "hsp.control"
            control = Controller.new()
            control:update(0.1)
        """.trimIndent() + "\n")
        project = ProjectOperations.update(project, main)
        val module = ProjectDocuments.editLua(project.files.documents.single { it.path == "hsp/control.lua" }, """
            local C = {}
            function C.new() return {} end
            function C:update(dt) return dt end
            return C
        """.trimIndent() + "\n")
        project = ProjectOperations.update(project, module)
        val linked = project.files.documents.single { it.path == "main.lua" }.graph
        val calls = linked.nodes.filter { it.params["callSymbol"] != null }
        assertEquals(2, calls.size)
        assertTrue(calls.all { it.type.value.startsWith("function.card.") })
        val method = calls.single { ':' in it.params.getValue("callSymbol").toString() }
        assertTrue(linked.dataConnections.any { it.to.nodeId == method.id && it.to.pinId == "arg.self" })
    }

    @Test fun `registry exposes two line titles typed pins and event flow`() {
        val card = FunctionCardDefinition(
            path = "hsp/io.lua", symbol = "I:output", displayName = "Ausgänge setzen",
            parameters = listOf(FunctionSocket("arg.value", "value", "Wert", DataType.NUMBER)),
            returns = listOf(FunctionSocket("return.0", "result", "Ergebnis", DataType.BOOLEAN)),
            events = listOf(FunctionEvent("event.in.tick", "tick", "Takt", PinDirection.INPUT)),
        )
        val node = Node(type = NodeTypeId("function.card.${card.id}"))
        val definition = NodeTypeRegistry(functionCards = listOf(card)).resolve(node)!!
        assertEquals("Ausgänge setzen · I:output", definition.title)
        assertEquals(FlowKind.EVENT, definition.pins.filterIsInstance<ExecPin>().single { it.id == "event.in.tick" }.kind)
        assertEquals(DataType.NUMBER, definition.pins.filterIsInstance<DataPin>().single { it.id == "arg.value" }.dataType)
    }

    @Test fun `event and control flow cannot be mixed while event fanout is valid`() {
        val card = FunctionCardDefinition(path = "events.lua", symbol = "emit", displayName = "Senden",
            events = listOf(FunctionEvent("event.out.tick", "tick", "Takt", PinDirection.OUTPUT),
                FunctionEvent("event.in.tick", "tick", "Takt", PinDirection.INPUT)))
        val registry = NodeTypeRegistry(functionCards = listOf(card))
        val a = Node(type = NodeTypeId("function.card.${card.id}")); val b = Node(type = a.type); val c = Node(type = a.type)
        val eventGraph = NodeGraph(listOf(a, b, c), execConnections = listOf(
            ExecEdge(PinRef(a.id, "event.out.tick"), PinRef(b.id, "event.in.tick")),
            ExecEdge(PinRef(a.id, "event.out.tick"), PinRef(c.id, "event.in.tick")),
        ))
        assertTrue(GraphValidator.isValid(eventGraph, registry))
        assertFalse(GraphValidator.isValid(eventGraph.copy(execConnections = listOf(
            ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "event.in.tick")))), registry))
    }

    @Test fun `automatic layout is deterministic left to right and has no overlap`() {
        val nodes = List(4) { Node(type = NodeTypeId("function.call")) }
        val graph = NodeGraph(nodes, listOf(
            ExecEdge(PinRef(nodes[0].id, "next"), PinRef(nodes[1].id, "in")),
            ExecEdge(PinRef(nodes[1].id, "next"), PinRef(nodes[2].id, "in")),
        ))
        val first = GraphAutoLayout.arrange(graph); val second = GraphAutoLayout.arrange(graph)
        assertEquals(first, second)
        assertTrue(first.nodes[0].position.x < first.nodes[1].position.x)
        assertTrue(first.nodes[1].position.x < first.nodes[2].position.x)
        assertEquals(first.nodes.map { it.position }.toSet().size, first.nodes.size)
    }

    @Test fun `definition overview contains every top level and nested function exactly once`() {
        val source = """
            local function outer(value)
                local function nested() return value end
                return nested()
            end
            assigned = function(other) return other end
        """.trimIndent() + "\n"
        val document = ProjectDocuments.editLua(ProjectDocument(path = "functions.lua"), source)
        val overview = FunctionCardProject.definitionGraph(document)
        assertEquals(document.functionCards.size, overview.nodes.size)
        assertEquals(document.functionCards.map { it.id }.toSet(), overview.nodes.map { it.id }.toSet())
        assertTrue(overview.nodes.all { it.type.value == "function.definition" })
        assertTrue(overview.execConnections.isEmpty())
        assertTrue(overview.dataConnections.isEmpty())
    }

    @Test fun `viewport fit centers all cards and respects zoom limits`() {
        val rectangles = listOf(GraphRect(40.0, 20.0, 200.0, 100.0), GraphRect(600.0, 300.0, 240.0, 160.0))
        val fitted = GraphViewportFitter.fit(rectangles, viewportWidth = 800.0, viewportHeight = 500.0)
        assertTrue(fitted.zoom in 0.08..1.25)
        val left = fitted.panX + 40.0 * fitted.zoom
        val right = fitted.panX + 840.0 * fitted.zoom
        val top = fitted.panY + 20.0 * fitted.zoom
        val bottom = fitted.panY + 460.0 * fitted.zoom
        assertTrue(left >= 23.9 && right <= 776.1)
        assertTrue(top >= 23.9 && bottom <= 476.1)
    }

    @Test fun `function graph edits replace only the anchored call`() {
        val source = "-- Kopf\nfunction C:update(dt)\n  -- behalten\n  self:step( dt ) -- Ende\n  return dt\nend\n"
        val document = ProjectDocuments.editLua(ProjectDocument(path = "control.lua"), source)
        val card = document.functionCards.single()
        val call = card.graph.nodes.single { it.params["callSymbol"] == "self:step" }
        val requested = card.graph.copy(nodes = card.graph.nodes.map { node ->
            if (node.id == call.id) node.copy(params = node.params + ("rawArguments" to "dt * 2")) else node
        })
        val changed = ProjectDocuments.editFunctionGraph(document, card.id, requested)
        assertEquals("-- Kopf\nfunction C:update(dt)\n  -- behalten\n  self:step(dt * 2) -- Ende\n  return dt\nend\n", changed.source)
        assertEquals(document.functionCards.single().id, changed.functionCards.single().id)
    }
    @Test fun `function card boundaries expose parameters and preserve complete bodies`() {
        val source = "local function closure(value, ...)\n  local text = [=[unchanged]=]\n  local function nested() return value end\n  log(text)\n  return value, ...\nend\nreturn closure\n"
        val document = ProjectDocuments.editLua(ProjectDocument(path = "closure.lua"), source)
        val card = document.functionCards.single { it.symbol == "closure" }
        val registry = NodeTypeRegistry(functionCards = document.functionCards)
        assertEquals(1, card.graph.nodes.count { it.type.value == "function.input" })
        assertEquals(1, card.graph.nodes.count { it.type.value == "function.output" })
        assertTrue(card.graph.nodes.any { it.type.value == "function.definition" })
        val input = card.graph.nodes.single { it.type.value == "function.input" }
        val output = card.graph.nodes.single { it.type.value == "function.output" }
        assertEquals(card.parameters.map { it.id }, registry.resolve(input)!!.pins.filterIsInstance<DataPin>().map { it.id })
        assertEquals(card.returns.map { it.id }, registry.resolve(output)!!.pins.filterIsInstance<DataPin>().map { it.id })
        assertTrue(GraphValidator.isValid(card.graph, registry))
        assertEquals(source, LuaFunctionCards.replaceBody(document, card.id, card.graph, registry))
        val log = card.graph.nodes.single { it.params["callSymbol"] == "log" }
        val edited = card.graph.copy(nodes = card.graph.nodes.map { if (it.id == log.id) it.copy(params = it.params + ("rawArguments" to "value")) else it })
        assertEquals(source.replace("log(text)", "log(value)"), LuaFunctionCards.replaceBody(document, card.id, edited, registry))
    }

    @Test fun `anonymous callbacks and table methods have cards and scoped return sockets`() {
        val source = "local function outer(value)\n  local methods = { f = function() return 1, 2, 3 end }\n  register(function(x) return x, false end)\n  return value\nend\n"
        val scan = LuaFunctionCards.scan(UUID.randomUUID(), "anonymous.lua", source)
        assertEquals(3, scan.cards.size)
        val outer = scan.cards.single { it.symbol == "outer" }
        assertEquals(1, outer.returns.size)
        assertEquals(2, scan.cards.count { it.parentId == outer.id })
        assertEquals(setOf(1, 2, 3), scan.cards.map { it.returns.size }.toSet())
    }

    @Test fun `output wiring replaces final return while retaining the surrounding closure`() {
        val source = "local assigned = function(value)\n  return value\nend\nreturn assigned\n"
        val document = ProjectDocuments.editLua(ProjectDocument(path = "assigned.lua"), source)
        val card = document.functionCards.single()
        val output = card.graph.nodes.single { it.type.value == "function.output" }
        val number = Node(type = NodeTypeId("literal.number"), params = mapOf("value" to 42))
        val graph = card.graph.copy(nodes = card.graph.nodes + number, dataConnections = listOf(
            DataEdge(PinRef(number.id, "value"), PinRef(output.id, card.returns.single().id))))
        val updated = LuaFunctionCards.replaceBody(document, card.id, graph)
        assertEquals(source.replace("return value", "return 42"), updated)
        assertNull(LuaSource.syntaxError(updated))
    }

    @Test fun `direct parameter returns connect the boundary nodes without changing source formatting`() {
        val source = "local function echo(value) return  value end\nreturn echo\n"
        val document = ProjectDocuments.editLua(ProjectDocument(path = "echo.lua"), source)
        val card = document.functionCards.single()
        val input = card.graph.nodes.single { it.type.value == "function.input" }
        val output = card.graph.nodes.single { it.type.value == "function.output" }
        assertTrue(card.graph.dataConnections.contains(DataEdge(PinRef(input.id, "arg.value"), PinRef(output.id, "return.0"))))
        assertEquals(source, LuaFunctionCards.replaceBody(document, card.id, card.graph))
    }

    @Test fun `one line empty function accepts an inserted graph statement`() {
        val document = ProjectDocuments.editLua(ProjectDocument(path = "empty.lua"), "local function empty() end\nreturn empty\n")
        val card = document.functionCards.single()
        val output = card.graph.nodes.single { it.type.value == "function.output" }
        val entering = card.graph.execConnections.single { it.to.nodeId == output.id }
        val call = Node(type = NodeTypeId("function.call"), params = mapOf("function" to "print", "rawArguments" to "1"))
        val graph = card.graph.copy(nodes = card.graph.nodes + call, execConnections = card.graph.execConnections - entering + listOf(
            entering.copy(to = PinRef(call.id, "in")), ExecEdge(PinRef(call.id, "next"), entering.to)))
        val source = LuaFunctionCards.replaceBody(document, card.id, graph)
        assertNull(LuaSource.syntaxError(source), source)
        assertTrue("print(1)\nend" in source)
    }

}
