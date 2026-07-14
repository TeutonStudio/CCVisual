package dev.teutonstudio.ccvisual.graph

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class GraphValidationTest {
    @Test fun `invalid packet graph is rejected without exception`() {
        val start = Node(type = NodeTypeId("control.start"))
        val invalid = NodeGraph(
            nodes = listOf(start),
            execConnections = listOf(ExecEdge(PinRef(start.id, "next"), PinRef(UUID.randomUUID(), "in"))),
        )

        val result = runCatching { GraphValidator.isValid(invalid) }
        assertTrue(result.isSuccess)
        assertFalse(result.getOrThrow())
    }

    @Test fun `well typed graph is accepted`() {
        val literal = Node(type = NodeTypeId("literal.number"))
        val assignment = Node(type = NodeTypeId("variable.set"))
        val graph = NodeGraph(
            nodes = listOf(literal, assignment),
            dataConnections = listOf(DataEdge(PinRef(literal.id, "value"), PinRef(assignment.id, "value"))),
        )

        assertTrue(GraphValidator.isValid(graph))
    }
}
