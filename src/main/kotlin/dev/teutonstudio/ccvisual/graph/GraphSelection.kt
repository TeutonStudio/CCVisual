package dev.teutonstudio.ccvisual.graph

import java.util.UUID

/** A clipboard fragment contains only selected nodes and connections within the selection. */
object GraphSelection {
    private val structuralCards = setOf("function.input", "function.output", "function.definition", "card.script", "card.group", "flow.condition", "flow.loop", "raw.section")

    fun copy(graph: NodeGraph, selection: Set<UUID>): NodeGraph {
        val nodes = graph.nodes.filter { it.id in selection && it.type.value !in structuralCards }
        val ids = nodes.mapTo(hashSetOf()) { it.id }
        return NodeGraph(nodes,
            graph.execConnections.filter { it.from.nodeId in ids && it.to.nodeId in ids },
            graph.dataConnections.filter { it.from.nodeId in ids && it.to.nodeId in ids })
    }

    data class Paste(val graph: NodeGraph, val selectedIds: Set<UUID>)

    fun paste(target: NodeGraph, fragment: NodeGraph, offset: Vec2 = Vec2(40.0, 40.0), newId: () -> UUID = UUID::randomUUID): Paste {
        require(target.nodes.size + fragment.nodes.size <= GraphValidator.MAX_NODES) { "Zu viele Knoten im Graph" }
        val ids = fragment.nodes.associate { it.id to newId() }
        fun ref(value: PinRef) = value.copy(nodeId = ids.getValue(value.nodeId))
        val nodes = fragment.nodes.map { node -> node.copy(id = ids.getValue(node.id),
            position = Vec2(node.position.x + offset.x, node.position.y + offset.y),
            params = node.params - setOf("sourceKey", "sourceOffset")) }
        return Paste(NodeGraph(target.nodes + nodes,
            target.execConnections + fragment.execConnections.map { ExecEdge(ref(it.from), ref(it.to)) },
            target.dataConnections + fragment.dataConnections.map { DataEdge(ref(it.from), ref(it.to)) }), ids.values.toSet())
    }
}
