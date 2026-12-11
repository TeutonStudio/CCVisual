package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.StringTag
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ProjectValidationTest {
    @Test fun `repairable graph drafts preserve codec safety and remain blocked for execution`() {
        val node = Node(type = NodeTypeId("control.sleep"), params = mapOf("seconds" to "unfinished"))
        val graph = NodeGraph(listOf(node))
        assertTrue(GraphValidator.isSafeToStore(graph))
        assertFalse(GraphValidator.isValid(graph))
        val document = ProjectDocuments.editGraph(ProjectDocument(path = "main.lua", source = "print('previous')\n"), graph)
        val project = LuaProject(files = ProjectFiles(listOf(document), document.id))
        assertEquals(project, ProjectCodec.copy(project))
        assertThrows(IllegalArgumentException::class.java) { dev.teutonstudio.ccvisual.runtime.ProjectBundle.create(project) }
        assertThrows(IllegalArgumentException::class.java) { graph.copy(nodes = listOf(node, node)) }
        for (unsafe in listOf(
            graph.copy(nodes = listOf(node.copy(position = Vec2(Double.NaN, 0.0)))),
            graph.copy(nodes = listOf(node.copy(params = mapOf("seconds" to "x".repeat(GraphValidator.MAX_PARAM_VALUE_LENGTH + 1))))),
        )) {
            assertFalse(GraphValidator.isSafeToStore(unsafe))
            assertThrows(IllegalArgumentException::class.java) { ProjectDocuments.editGraph(document, unsafe) }
        }
    }

    @Test fun `malformed text lists fail closed instead of clearing source`() {
        val project = LuaProject.create()
        val tag = ProjectCodec.encode(project)
        val files = tag.getCompound("files").getList("documents", 10)
        files.getCompound(0).remove("source")
        assertThrows(IllegalArgumentException::class.java) { ProjectCodec.decode(tag) }
        files.getCompound(0).put("source", ListTag().also { it.add(StringTag.valueOf("print('ok')")) })
        assertEquals("print('ok')", ProjectCodec.decode(tag).files.documents.single().source)
    }
    @Test fun `folder expansion exposes nested files and prevents file directory collisions`() {
        var project = LuaProject.create()
        project = ProjectOperations.addFile(project, "lib/tools.lua")
        val expanded = ProjectFileTree.rows(project.files, emptySet())
        assertEquals(listOf("lib", "lib/tools.lua", "main.lua"), expanded.map { it.path })
        assertEquals(listOf("lib", "main.lua"), ProjectFileTree.rows(project.files, setOf("lib")).map { it.path })
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.addFile(project, "main.lua/nested.lua") }
    }
    @Test fun `cycles and multiply connected execution outputs are rejected with node references`() {
        val a = Node(type = NodeTypeId("function.call"))
        val b = Node(type = NodeTypeId("function.call"))
        val cycle = NodeGraph(listOf(a, b), listOf(ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "in")), ExecEdge(PinRef(b.id, "next"), PinRef(a.id, "in"))))
        assertFalse(GraphValidator.isValid(cycle))
        assertTrue(GraphValidator.problems(cycle).any { it.nodeId != null && "Zyklus" in it.message })
        val missing = cycle.copy(execConnections = listOf(ExecEdge(PinRef(a.id, "unknown"), PinRef(b.id, "in"))))
        assertEquals(b.id, GraphValidator.problems(missing).first().nodeId)
    }
    @Test fun `syntax diagnostics identify the corresponding node when an edited graph has invalid Lua`() {
        val doc = ProjectDocuments.editLua(ProjectDocument(path = "test.lua"), "x = 1\n")
        val node = doc.graph.nodes.single()
        val broken = ProjectDocuments.editGraph(doc, doc.graph.copy(nodes = listOf(node.copy(params = node.params + ("rawValue" to ")")))))
        val problem = ProjectDocuments.issues(broken).single { it.kind == ProjectIssue.Kind.LUA }
        assertEquals(doc.id, problem.documentId)
        assertEquals(node.id, problem.nodeId)
    }
    @Test fun `metadata-only differences show the selected recording values`() {
        var project = LuaProject.create()
        val doc = ProjectDocuments.editLua(project.files.documents.single(), "x = 1\n")
        project = ProjectOperations.update(project, doc)
        val recorded = ProjectOperations.update(project, ProjectDocuments.record(doc, doc.graph.nodes.single().id, "value", Recording(log = true)))
        val diff = ProjectOperations.compare(recorded.files, project.files)
        assertTrue("Aufzeichnung" in diff)
        assertTrue("log=true" in diff)
        assertFalse("Lua:" in diff)
    }
}
