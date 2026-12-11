package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ProjectGraphSemanticsTest {
    @Test fun `source comments survive later edits to a retained expression subgraph`() {
        val original = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "x = 1\n")
        val owner = original.graph.nodes.single()
        val value = Node(type = NodeTypeId("literal.number"), params = mapOf("value" to 42))
        val wired = ProjectDocuments.editGraph(original, original.graph.copy(nodes = original.graph.nodes + value,
            dataConnections = listOf(DataEdge(PinRef(value.id, "value"), PinRef(owner.id, "value")))))
        val commented = ProjectDocuments.editLua(wired, "-- new comment\n" + wired.source)
        val changed = ProjectDocuments.editGraph(commented, commented.graph.copy(nodes = commented.graph.nodes.map {
            if (it.id == value.id) it.copy(params = mapOf("value" to 43)) else it
        }))
        assertEquals("-- new comment\nx = 43\n", changed.source)
    }

    @Test fun `connected value replaces parsed raw expression without emitting data nodes as statements`() {
        val doc = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "x = 1\n")
        val assignment = doc.graph.nodes.single()
        val value = Node(type = NodeTypeId("literal.number"), params = mapOf("value" to 42))
        val graph = doc.graph.copy(nodes = doc.graph.nodes + value,
            dataConnections = listOf(DataEdge(PinRef(value.id, "value"), PinRef(assignment.id, "value"))))
        val changed = ProjectDocuments.editGraph(doc, graph)
        assertNull(LuaSource.syntaxError(changed.source))
        assertEquals("x = 42\n", changed.source)
        assertFalse(changed.graph.nodes.first().params.containsKey("rawValue"))
    }
    @Test fun `single raw replacement and renamed statement retain their identity and settings`() {
        var doc = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "local x = 1\nprint(x)\n")
        val raw = doc.graph.nodes.first()
        doc = ProjectDocuments.record(doc, raw.id, "error", Recording(debug = true))
        val changed = ProjectDocuments.editLua(doc, "local x = 2\nprint(x)\n")
        assertEquals(raw.id, changed.graph.nodes.first().id)
        assertEquals(doc.recordings, changed.recordings)
        val renamed = ProjectDocuments.editLua(changed, "local x = 2\nshow(x)\n")
        assertEquals(changed.graph.nodes.last().id, renamed.graph.nodes.last().id)
    }
    @Test fun `raw statement expanded to multiple chunks remains a single anchor until actual Lua edit`() {
        val doc = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "local x = 1\n")
        val node = doc.graph.nodes.single()
        val changed = ProjectDocuments.editGraph(doc, doc.graph.copy(nodes = listOf(node.copy(params = mapOf("code" to "local x = 2\nprint(x)\n")))))
        assertEquals(1, changed.anchors.size)
        assertEquals(changed.source, changed.anchors.single().text)
    }
    @Test fun `unrelated Lua edits preserve unchanged expression subgraphs and their recordings`() {
        val source = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "x = 1\nprint(x)\n")
        val assignment = source.graph.nodes.first()
        val value = Node(type = NodeTypeId("literal.number"), params = mapOf("value" to 42))
        val graph = source.graph.copy(nodes = source.graph.nodes + value,
            dataConnections = listOf(DataEdge(PinRef(value.id, "value"), PinRef(assignment.id, "value"))))
        var document = ProjectDocuments.editGraph(source, graph)
        document = ProjectDocuments.record(document, value.id, "value", Recording(debug = true))
        val edited = ProjectDocuments.editLua(document, document.source.replace("print(x)", "print('new')"))
        assertTrue(edited.graph.nodes.any { it.id == value.id })
        assertEquals(document.graph.dataConnections, edited.graph.dataConnections)
        assertEquals(document.recordings, edited.recordings)
        assertTrue(edited.detached.isEmpty())
    }

    @Test fun `multiple statements on one line remain raw instead of claiming a single call or assignment`() {
        for (source in listOf("print(1) print(2)", "x = 1 y = 2")) {
            val doc = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), source)
            assertEquals("raw.lua", doc.graph.nodes.single().type.value)
            assertEquals(source, doc.source)
        }
    }

}
