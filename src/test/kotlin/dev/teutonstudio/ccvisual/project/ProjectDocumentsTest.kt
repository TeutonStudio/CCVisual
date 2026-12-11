package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ProjectDocumentsTest {
    private fun document(source: String) = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), source)
    private fun marked(source: String): ProjectDocument {
        var doc = document(source)
        doc = ProjectDocuments.record(doc, doc.graph.nodes.first().id, "enter", Recording(log = true, debug = true))
        return doc
    }
    @Test fun `lexer preserves comments long strings nested blocks and continuations`() {
        val source = "--[=[ if end ]=]\nmessage = [==[a\nend\n]==]\n" +
            "if ready then\n for i = 1, 3 do\n print('end --')\n end\nend\n" +
            "x = 1\n + 2\nprint\n('ok')\n-- tail\n"
        val doc = document(source)
        assertEquals(source, doc.anchors.joinToString("") { it.text })
        assertEquals(4, doc.graph.nodes.size)
        assertEquals("raw.lua", doc.graph.nodes[1].type.value)
        assertNull(LuaSource.syntaxError(source))
    }
    @Test fun `normal Lua edits and moves keep IDs layout and all checkbox combinations`() {
        for (log in listOf(false, true)) for (debug in listOf(false, true)) {
            var doc = document("x = 1\nprint(x)\n")
            val id = doc.graph.nodes.first().id
            doc = ProjectDocuments.record(doc, id, "value", Recording(log, debug))
            doc = doc.copy(graph = doc.graph.copy(nodes = doc.graph.nodes.map { if (it.id == id) it.copy(position = Vec2(33.0, 44.0)) else it }))
            val moved = ProjectDocuments.editLua(doc, "print(x)\nx = 2\n")
            assertEquals(id, moved.graph.nodes.last().id)
            assertEquals(Vec2(33.0, 44.0), moved.graph.nodes.last().position)
            assertEquals(Recording(log, debug), moved.recordings[id]?.get("value"))
            assertTrue(moved.detached.isEmpty())
        }
    }
    @Test fun `ambiguous edits keep original settings until explicit reattachment`() {
        val doc = marked("print('a')\nprint('b')\n")
        val updated = ProjectDocuments.editLua(doc, "print('c')\nprint('d')\n")
        assertEquals(1, updated.detached.size)
        assertEquals("print('a')\n", updated.detached.single().source)
        assertTrue(updated.recordings.isEmpty())
        val target = updated.graph.nodes.last().id
        val repaired = ProjectDocuments.reattach(updated, updated.detached.single().id, target)
        assertEquals(Recording(true, true), repaired.recordings[target]?.get("enter"))
        assertTrue(repaired.detached.isEmpty())
    }
    @Test fun `syntax failures expose editable raw code and retain identity layout and settings`() {
        val doc = marked("print('a')\n")
        val broken = ProjectDocuments.editLua(doc, "if then\n")
        assertEquals("if then\n", broken.source)
        val raw = broken.graph.nodes.single()
        assertEquals("raw.lua", raw.type.value)
        assertEquals("if then\n", raw.params["code"])
        assertEquals(doc.graph.nodes.single().id, raw.id)
        assertEquals(doc.graph.nodes.single().position, raw.position)
        assertEquals(doc.recordings, broken.recordings)
        assertTrue(ProjectDocuments.issues(broken).any { it.kind == ProjectIssue.Kind.LUA })
        val moved = ProjectDocuments.editGraph(broken, broken.graph.copy(nodes = listOf(raw.copy(position = Vec2(210.0, 70.0)))))
        assertEquals(broken.source, moved.source)
        assertEquals(Vec2(210.0, 70.0), moved.graph.nodes.single().position)
        val fixed = ProjectDocuments.editGraph(moved, moved.graph.copy(nodes = listOf(moved.graph.nodes.single().copy(
            params = raw.params + ("code" to "print('fixed')\n")))))
        assertEquals(doc.graph.nodes.single().id, fixed.graph.nodes.single().id)
        assertEquals(doc.recordings, fixed.recordings)
        assertEquals("print('fixed')\n", fixed.source)
        assertTrue(ProjectDocuments.issues(fixed).isEmpty())
    }
    @Test fun `invalid Lua suffix leaves preceding statements and their settings intact`() {
        val doc = marked("print('kept')\nx = 1\n")
        val broken = ProjectDocuments.editLua(doc, "print('kept')\nx = (\n")
        assertEquals(doc.graph.nodes.map { it.id }, broken.graph.nodes.map { it.id })
        assertEquals("raw.lua", broken.graph.nodes.last().type.value)
        assertEquals("x = (\n", broken.graph.nodes.last().params["code"])
        assertEquals(doc.recordings, broken.recordings)
        assertEquals(broken.source, broken.anchors.joinToString("") { it.text })
    }
    @Test fun `partial graph repairs remain editable and saveable until all semantic errors are fixed`() {
        val first = Node(type = NodeTypeId("control.sleep"), params = mapOf("seconds" to -1.0))
        val second = Node(type = NodeTypeId("control.sleep"), params = mapOf("seconds" to -2.0))
        val graph = NodeGraph(listOf(first, second))
        var draft = ProjectDocuments.editGraph(ProjectDocument(path = "main.lua"), graph)
        assertEquals(graph, draft.graph)
        assertEquals(2, ProjectDocuments.issues(draft).count { it.kind == ProjectIssue.Kind.GRAPH })
        draft = ProjectDocuments.editGraph(draft, graph.copy(nodes = listOf(first.copy(params = mapOf("seconds" to 1.0)), second)))
        assertEquals(1, ProjectDocuments.issues(draft).count { it.kind == ProjectIssue.Kind.GRAPH })
        draft = ProjectCodec.copy(LuaProject(files = ProjectFiles(listOf(draft), draft.id))).files.documents.single()
        val moved = ProjectDocuments.editGraph(draft, draft.graph.copy(nodes = draft.graph.nodes.map { it.copy(position = Vec2(40.0, 80.0)) }))
        assertEquals(listOf(Vec2(40.0, 80.0), Vec2(40.0, 80.0)), moved.graph.nodes.map { it.position })
        val repaired = ProjectDocuments.editGraph(moved, moved.graph.copy(nodes = moved.graph.nodes.map { it.copy(params = mapOf("seconds" to 1.0)) }))
        assertTrue(ProjectDocuments.issues(repaired).isEmpty())
        assertEquals("sleep(1.0)\nsleep(1.0)\n", repaired.source)
    }
    @Test fun `graph property editing preserves untouched code comments and node identity`() {
        val source = "-- before\nx  =  1 -- comment\n\nprint( 'unchanged' ) -- tail\n"
        val doc = marked(source)
        val node = doc.graph.nodes.first()
        val changed = ProjectDocuments.editGraph(doc, doc.graph.copy(nodes = doc.graph.nodes.map {
            if (it.id == node.id) it.copy(params = it.params + ("rawValue" to "2")) else it
        }))
        assertEquals("-- before\nx = 2 -- comment\n\nprint( 'unchanged' ) -- tail\n", changed.source)
        assertEquals(doc.recordings, changed.recordings)
        assertEquals(node.id, changed.graph.nodes.first().id)
        val moved = ProjectDocuments.editGraph(changed, changed.graph.copy(nodes = changed.graph.nodes.map { it.copy(position = Vec2(100.0, 200.0)) }))
        assertEquals(changed.source, moved.source)
    }
    @Test fun `raw code property editing does not duplicate surrounding comments`() {
        val doc = marked("-- before\nlocal x, y = 1, 2\n")
        val node = doc.graph.nodes.single()
        val changed = ProjectDocuments.editGraph(doc, doc.graph.copy(nodes = listOf(node.copy(params = mapOf("code" to "-- changed\nlocal x = 2\n")))))
        assertEquals("-- changed\nlocal x = 2\n", changed.source)
        assertEquals(doc.recordings, changed.recordings)
    }
    @Test fun `graph insertion retains untouched source and metadata through later Lua edits`() {
        val doc = marked("-- header\nlocal x = 1\nprint(x) -- existing\n")
        val added = Node(type = NodeTypeId("function.call"), position = Vec2(10.0, 900.0), params = mapOf("function" to "print", "rawArguments" to "'new'"))
        val graph = doc.graph.copy(nodes = doc.graph.nodes + added,
            execConnections = doc.graph.execConnections + ExecEdge(PinRef(doc.graph.nodes.last().id, "next"), PinRef(added.id, "in")))
        val changed = ProjectDocuments.editGraph(doc, graph)
        assertTrue(changed.source.startsWith(doc.source))
        val edited = ProjectDocuments.editLua(changed, changed.source.replace("'new'", "'updated'"))
        assertEquals(doc.recordings, edited.recordings)
        assertEquals(doc.graph.nodes.first().id, edited.graph.nodes.first().id)
        assertEquals(added.id, edited.graph.nodes.last().id)
    }
    @Test fun `deleted configured nodes remain assignable`() {
        val doc = marked("print('old')\n")
        val empty = ProjectDocuments.editGraph(doc, NodeGraph())
        assertEquals("", empty.source)
        assertEquals(1, empty.detached.size)
        val restored = ProjectDocuments.editLua(empty, "print('new')\n")
        assertEquals(1, restored.detached.size)
    }
}
