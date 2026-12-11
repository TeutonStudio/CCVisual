package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FunctionGraphEditingTest {
    @Test fun `repairing a function after an invalid Lua edit keeps the other new body text`() {
        var document = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"),
            "function run()\n print(1)\n print(2)\nend\n")
        val cardId = document.functionCards.single().id
        document = ProjectDocuments.editLua(document, "function run()\n print(99)\n print(\nend\n")
        val card = document.functionCards.single()
        assertEquals(cardId, card.id)
        assertTrue(card.graph.nodes.any { it.params["rawArguments"] == "99" })
        val broken = card.graph.nodes.single { it.type.value == "raw.lua" }
        val fixed = ProjectDocuments.editFunctionGraph(document, card.id, card.graph.copy(nodes = card.graph.nodes.map {
            if (it.id == broken.id) it.copy(params = it.params + ("code" to " print(3)\n")) else it
        }))
        assertNull(LuaSource.syntaxError(fixed.source))
        assertTrue("print(99)" in fixed.source)
        assertTrue("print(3)" in fixed.source)
        assertFalse("print(1)" in fixed.source)
    }

    @Test fun `early schema three cards recover body offsets before invalid Lua editing`() {
        var initial = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "function run()\n print(1)\nend\n")
        val authoredCard = initial.functionCards.single()
        val unusedExpression = Node(type = NodeTypeId("literal.number"), params = mapOf("value" to 42))
        initial = ProjectDocuments.editFunctionGraph(initial, authoredCard.id,
            authoredCard.graph.copy(nodes = authoredCard.graph.nodes + unusedExpression))
        val project = LuaProject(files = ProjectFiles(listOf(initial), initial.id))
        val encoded = ProjectCodec.encode(project)
        encoded.getCompound("files").getList("documents", 10).getCompound(0).getList("functions", 10).getCompound(0).also {
            it.remove("bodyStart"); it.remove("bodyEnd")
        }
        var document = ProjectCodec.decode(encoded).files.documents.single()
        val authoredGraph = document.functionCards.single().graph
        document = ProjectDocuments.editLua(document, document.source + "if then\n")
        val card = document.functionCards.single()
        assertEquals(authoredGraph, card.graph)
        val call = card.graph.nodes.single { it.params["rawArguments"] == "1" }
        val fixed = ProjectDocuments.editFunctionGraph(document, card.id, card.graph.copy(nodes = card.graph.nodes.map {
            if (it.id == call.id) it.copy(params = it.params + ("rawArguments" to "2")) else it
        }))
        assertTrue("print(2)" in fixed.source)
        assertTrue(fixed.source.endsWith("if then\n"))
    }

    @Test fun `invalid generated function body survives reload and can be repaired on the graph`() {
        var document = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"),
            "function first()\n return 1\nend\nfunction second()\n return 2\nend\n")
        val first = document.functionCards.first()
        val input = first.graph.nodes.single { it.type.value == "function.input" }
        val output = first.graph.nodes.single { it.type.value == "function.output" }
        val raw = Node(type = NodeTypeId("raw.lua"), params = mapOf("code" to "if true then\n"))
        val graph = first.graph.copy(nodes = first.graph.nodes + raw,
            execConnections = listOf(ExecEdge(PinRef(input.id, "next"), PinRef(raw.id, "in")),
                ExecEdge(PinRef(raw.id, "next"), PinRef(output.id, "in"))))
        document = ProjectDocuments.editFunctionGraph(document, first.id, graph)
        assertNotNull(LuaSource.syntaxError(document.source))
        assertEquals(graph, document.functionCards.first().graph)
        document = ProjectCodec.copy(LuaProject(files = ProjectFiles(listOf(document), document.id))).files.documents.single()
        val second = document.functionCards.last()
        val secondOutput = second.graph.nodes.single { it.type.value == "function.output" }
        document = ProjectDocuments.editFunctionGraph(document, second.id, second.graph.copy(nodes = second.graph.nodes.map {
            if (it.id == secondOutput.id) it.copy(params = it.params + ("rawValues" to "3")) else it
        }))
        assertTrue("return 3" in document.source)
        val broken = document.functionCards.first().graph
        val fixed = ProjectDocuments.editFunctionGraph(document, first.id, broken.copy(nodes = broken.nodes.map {
            if (it.id == raw.id) it.copy(params = it.params + ("code" to "print('fixed')\n")) else it
        }))
        assertNull(LuaSource.syntaxError(fixed.source))
        assertTrue("print('fixed')" in fixed.source)
        assertTrue("return 3" in fixed.source)
        assertEquals(raw.id, fixed.functionCards.first().graph.nodes.single { it.id == raw.id }.id)
    }

    @Test fun `method body accepts inserted statements and saves their graph identity`() {
        val source = "local captured = 2\nlocal function run(value)\n  print(value)\nend\nreturn run\n"
        val document = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), source)
        val card = document.functionCards.single()
        val output = card.graph.nodes.single { it.type.value == "function.output" }
        val entering = card.graph.execConnections.single { it.to.nodeId == output.id }
        val added = Node(type = NodeTypeId("function.call"), params = mapOf("function" to "print", "rawArguments" to "captured * 3"))
        val requested = card.graph.copy(nodes = card.graph.nodes + added, execConnections = card.graph.execConnections - entering + listOf(
            entering.copy(to = PinRef(added.id, "in")), ExecEdge(PinRef(added.id, "next"), entering.to)))
        val changed = ProjectDocuments.editFunctionGraph(document, card.id, requested)
        assertNull(LuaSource.syntaxError(changed.source))
        assertTrue(changed.source.startsWith("local captured = 2\nlocal function run(value)"))
        assertTrue("print(captured * 3)" in changed.source)
        assertTrue(changed.source.endsWith("end\nreturn run\n"))
        val project = LuaProject(files = ProjectFiles(listOf(changed), changed.id))
        val reopened = ProjectCodec.copy(project).files.documents.single()
        assertEquals(requested, reopened.functionCards.single().graph)
        assertEquals(changed.source, reopened.source)
    }

    @Test fun `nested method body edit updates its enclosing definition and keeps closure scope`() {
        val source = "local function outer(value)\n  local function inner()\n    return value\n  end\n  return inner()\nend\nreturn outer\n"
        val document = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), source)
        val inner = document.functionCards.single { it.symbol == "inner" }
        val output = inner.graph.nodes.single { it.type.value == "function.output" }
        val requested = inner.graph.copy(nodes = inner.graph.nodes.map { if (it.id == output.id) it.copy(params = it.params + ("rawValues" to "value * 2")) else it })
        val changed = ProjectDocuments.editFunctionGraph(document, inner.id, requested)
        assertNull(LuaSource.syntaxError(changed.source))
        assertTrue("return value * 2" in changed.source)
        assertTrue(changed.source.startsWith("local function outer(value)\n  local function inner()"))
        val outer = changed.functionCards.single { it.symbol == "outer" }
        assertTrue(outer.graph.nodes.any { it.params["code"]?.toString()?.contains("return value * 2") == true })
        assertEquals(changed.source, LuaCodeGenerator(NodeTypeRegistry(functionCards = changed.functionCards)).generate(changed.graph))
    }

    @Test fun `method return can be replaced by connected expression and recording survives reopen`() {
        var document = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "function answer()\n  return 1\nend\n")
        val card = document.functionCards.single()
        val output = card.graph.nodes.single { it.type.value == "function.output" }
        val number = Node(type = NodeTypeId("literal.number"), params = mapOf("value" to 42))
        val graph = card.graph.copy(nodes = card.graph.nodes + number, dataConnections = listOf(
            DataEdge(PinRef(number.id, "value"), PinRef(output.id, "return.0"))))
        document = ProjectDocuments.editFunctionGraph(document, card.id, graph)
        document = ProjectDocuments.record(document, number.id, "value", Recording(debug = true))
        val reopened = ProjectCodec.copy(LuaProject(files = ProjectFiles(listOf(document), document.id))).files.documents.single()
        assertTrue("return 42" in reopened.source)
        assertEquals(graph, reopened.functionCards.single().graph)
        assertEquals(Recording(debug = true), reopened.recordings[number.id]?.get("value"))
        val edited = ProjectDocuments.editLua(reopened, "-- unrelated header\n" + reopened.source)
        assertTrue(edited.functionCards.single().graph.nodes.any { it.id == number.id })
        assertEquals(graph.dataConnections, edited.functionCards.single().graph.dataConnections)
        assertEquals(reopened.recordings, edited.recordings)
    }
}
