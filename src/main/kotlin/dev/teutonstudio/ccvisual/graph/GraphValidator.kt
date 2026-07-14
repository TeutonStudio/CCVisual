package dev.teutonstudio.ccvisual.graph

object GraphValidator {
    const val MAX_NODES = 2_048
    const val MAX_EDGES = 8_192
    const val MAX_PARAMS_PER_NODE = 64
    const val MAX_PARAM_KEY_LENGTH = 256
    const val MAX_PARAM_VALUE_LENGTH = 16_384

    fun isValid(graph: NodeGraph, registry: NodeTypeRegistry = NodeTypeRegistry()): Boolean = runCatching {
        if (graph.nodes.size > MAX_NODES || graph.execConnections.size > MAX_EDGES || graph.dataConnections.size > MAX_EDGES) return false
        val nodes = graph.nodes.associateBy(Node::id)
        if (nodes.size != graph.nodes.size) return false
        if (graph.nodes.any { node ->
                !node.position.x.isFinite() || !node.position.y.isFinite() ||
                    node.params.size > MAX_PARAMS_PER_NODE ||
                    node.params.any { (key, value) -> key.length > MAX_PARAM_KEY_LENGTH || !validParam(value) }
            }) return false

        val execInputs = hashSetOf<PinRef>()
        for (edge in graph.execConnections) {
            if (!execInputs.add(edge.to)) return false
            val from = pin(nodes[edge.from.nodeId], edge.from.pinId, registry) as? ExecPin ?: return false
            val to = pin(nodes[edge.to.nodeId], edge.to.pinId, registry) as? ExecPin ?: return false
            if (from.direction != PinDirection.OUTPUT || to.direction != PinDirection.INPUT) return false
        }

        val dataInputs = hashSetOf<PinRef>()
        for (edge in graph.dataConnections) {
            if (!dataInputs.add(edge.to)) return false
            val from = pin(nodes[edge.from.nodeId], edge.from.pinId, registry) as? DataPin ?: return false
            val to = pin(nodes[edge.to.nodeId], edge.to.pinId, registry) as? DataPin ?: return false
            if (from.direction != PinDirection.OUTPUT || to.direction != PinDirection.INPUT || !compatible(from.dataType, to.dataType)) return false
        }
        true
    }.getOrDefault(false)

    fun compatible(output: DataType, input: DataType): Boolean =
        output == input || output == DataType.ANY || input == DataType.ANY || output == DataType.NIL

    private fun pin(node: Node?, pinId: String, registry: NodeTypeRegistry): Pin? =
        node?.let { registry[it.type] }?.pins?.firstOrNull { it.id == pinId }

    private fun validParam(value: Any): Boolean = when (value) {
        is Boolean, is Byte, is Short, is Int, is Long, is Float, is Double, is java.util.UUID -> true
        is String -> value.length <= MAX_PARAM_VALUE_LENGTH
        else -> false
    }
}
