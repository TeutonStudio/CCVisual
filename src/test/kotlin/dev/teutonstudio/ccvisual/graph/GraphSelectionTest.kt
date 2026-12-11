package dev.teutonstudio.ccvisual.graph

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class GraphSelectionTest {
    @Test fun `copy keeps selected nodes and their internal connections`() {
        val first = Node(type = NodeTypeId("literal.number"))
        val second = Node(type = NodeTypeId("operator.binary"))
        val outside = Node(type = NodeTypeId("operator.binary"))
        val internal = DataEdge(PinRef(first.id, "value"), PinRef(second.id, "a"))
        val external = DataEdge(PinRef(first.id, "value"), PinRef(outside.id, "a"))
        val graph = NodeGraph(listOf(first, second, outside), dataConnections = listOf(internal, external))
        val copied = GraphSelection.copy(graph, setOf(first.id, second.id))
        assertEquals(listOf(first, second), copied.nodes)
        assertEquals(listOf(internal), copied.dataConnections)
        assertEquals(3, graph.nodes.size)
    }

    @Test fun `paste remaps both kinds of connections and keeps original graph`() {
        val start = Node(type = NodeTypeId("control.start"), position = Vec2(10.0, 20.0))
        val call = Node(type = NodeTypeId("function.call"), params = mapOf("function" to "print", "sourceKey" to "old"))
        val literal = Node(type = NodeTypeId("literal.string"), params = mapOf("value" to "hello"))
        val fragment = NodeGraph(listOf(start, call, literal),
            listOf(ExecEdge(PinRef(start.id, "next"), PinRef(call.id, "in"))),
            listOf(DataEdge(PinRef(literal.id, "value"), PinRef(call.id, "arg"))))
        val result = GraphSelection.paste(fragment, fragment)
        assertEquals(6, result.graph.nodes.size)
        assertEquals(3, result.selectedIds.size)
        assertTrue(result.selectedIds.intersect(fragment.nodes.map { it.id }.toSet()).isEmpty())
        assertEquals(Vec2(50.0, 60.0), result.graph.nodes[3].position)
        assertEquals(result.graph.nodes[3].id, result.graph.execConnections.last().from.nodeId)
        assertEquals(result.graph.nodes[4].id, result.graph.execConnections.last().to.nodeId)
        assertEquals(result.graph.nodes[5].id, result.graph.dataConnections.last().from.nodeId)
        assertEquals(result.graph.nodes[4].id, result.graph.dataConnections.last().to.nodeId)
        assertFalse("sourceKey" in result.graph.nodes[4].params)
        assertEquals(3, fragment.nodes.size)
    }

    @Test fun `function boundaries and definitions are not duplicated with a selection`() {
        val nodes = listOf("function.input", "function.output", "function.definition", "card.script", "literal.number")
            .map { Node(type = NodeTypeId(it)) }
        val copied = GraphSelection.copy(NodeGraph(nodes), nodes.map { it.id }.toSet())
        assertEquals(listOf(nodes.last()), copied.nodes)
    }

    @Test fun `paste enforces graph node limit before inserting`() {
        val target = NodeGraph(List(GraphValidator.MAX_NODES) { Node(type = NodeTypeId("literal.number")) })
        val fragment = NodeGraph(listOf(Node(type = NodeTypeId("literal.number"))))
        assertThrows(IllegalArgumentException::class.java) { GraphSelection.paste(target, fragment) }
        assertEquals(GraphValidator.MAX_NODES, target.nodes.size)
    }
}
