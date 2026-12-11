package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class LegacyFunctionMigrationTest {
    @Test fun `schema two overlay recordings remain detached when the body graph replaces their nodes`() {
        val source = "function run()\n  print(1)\n  return 3\nend\n"
        val document = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), source)
        val call = Node(type = NodeTypeId("function.external"), params = mapOf("callSymbol" to "print", "rawArguments" to "1", "sourceKey" to "legacy.call.0"))
        val remainder = Node(type = NodeTypeId("raw.section"), params = mapOf("code" to "\n  print(1)\n  return 3\n", "sourceKey" to "raw.remainder"))
        val overlay = NodeGraph(listOf(call, remainder), listOf(ExecEdge(PinRef(call.id, "next"), PinRef(remainder.id, "in"))))
        val points = mapOf("enter" to Recording(debug = true, log = true))
        val legacy = document.copy(functionCards = document.functionCards.map { it.copy(graph = overlay) }, recordings = mapOf(remainder.id to points))
        val encoded = ProjectCodec.encode(LuaProject(files = ProjectFiles(listOf(legacy), legacy.id)))
        encoded.putInt("schema", 2)
        val migrated = ProjectCodec.decode(encoded).files.documents.single()
        assertEquals(source, migrated.source)
        assertTrue(migrated.functionCards.single().graph.nodes.any { it.type.value == "function.input" })
        assertFalse(remainder.id in migrated.recordings)
        val detached = migrated.detached.single { it.oldNode.id == remainder.id }
        assertEquals(remainder, detached.oldNode)
        assertEquals(points, detached.recordings)
        assertEquals(remainder.params["code"], detached.source)
    }
}
