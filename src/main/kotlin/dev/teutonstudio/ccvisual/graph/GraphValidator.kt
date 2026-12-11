package dev.teutonstudio.ccvisual.graph

object GraphValidator {
    const val MAX_NODES = 2_048
    const val MAX_EDGES = 8_192
    const val MAX_PARAMS_PER_NODE = 512
    const val MAX_PARAM_KEY_LENGTH = 256
    const val MAX_PARAM_VALUE_LENGTH = 65_536

    /** Drafts may contain authoring errors, but must still fit the persisted graph format. */
    fun isSafeToStore(graph: NodeGraph): Boolean {
        val ids = graph.nodes.map { it.id }.toSet()
        return graph.nodes.size <= MAX_NODES && graph.execConnections.size <= MAX_EDGES && graph.dataConnections.size <= MAX_EDGES &&
            graph.nodes.map { it.id }.distinct().size == graph.nodes.size &&
            graph.nodes.all { node ->
                node.type.value.length <= MAX_PARAM_KEY_LENGTH && node.position.x.isFinite() && node.position.y.isFinite() &&
                    node.params.size <= MAX_PARAMS_PER_NODE &&
                    node.params.all { (key, value) -> key.length <= MAX_PARAM_KEY_LENGTH && validParam(value) }
            } &&
            (graph.execConnections.map { it.from to it.to } + graph.dataConnections.map { it.from to it.to }).all { (from, to) ->
                from.nodeId in ids && to.nodeId in ids &&
                    from.pinId.length <= MAX_PARAM_KEY_LENGTH && to.pinId.length <= MAX_PARAM_KEY_LENGTH
            }
    }

    fun isValid(graph: NodeGraph, registry: NodeTypeRegistry = NodeTypeRegistry()): Boolean = runCatching {
        if (!isSafeToStore(graph)) return false
        val connected = connectedInputs(graph)
        if (graph.nodes.any { registry.resolve(it) == null || MathNodes.problems(it).isNotEmpty() || StandardNodes.problems(it).isNotEmpty() || CopycatNodes.problems(it, connected[it.id].orEmpty()).isNotEmpty() || registry.aeroworks.problems(it, connected[it.id].orEmpty()).isNotEmpty() }) return false
        val nodes = graph.nodes.associateBy(Node::id)
        if (nodes.size != graph.nodes.size) return false
        if (graph.nodes.any { node ->
                !node.position.x.isFinite() || !node.position.y.isFinite() ||
                    node.params.size > MAX_PARAMS_PER_NODE ||
                    node.params.any { (key, value) -> key.length > MAX_PARAM_KEY_LENGTH || !validParam(value) }
            }) return false

        if (!acyclic(graph.dataConnections.map { it.from.nodeId to it.to.nodeId })) return false
        val execInputs = hashSetOf<PinRef>()
        val execOutputs = hashSetOf<PinRef>()
        val controlEdges = mutableListOf<Pair<java.util.UUID, java.util.UUID>>()
        for (edge in graph.execConnections) {
            val from = pin(nodes[edge.from.nodeId], edge.from.pinId, registry) as? ExecPin ?: return false
            val to = pin(nodes[edge.to.nodeId], edge.to.pinId, registry) as? ExecPin ?: return false
            if (from.direction != PinDirection.OUTPUT || to.direction != PinDirection.INPUT || from.kind != to.kind) return false
            if (from.kind == FlowKind.CONTROL) {
                if (!execInputs.add(edge.to) || !execOutputs.add(edge.from)) return false
                controlEdges += edge.from.nodeId to edge.to.nodeId
            }
        }
        if (!acyclic(controlEdges)) return false

        val dataInputs = hashSetOf<PinRef>()
        for (edge in graph.dataConnections) {
            if (!dataInputs.add(edge.to)) return false
            val from = pin(nodes[edge.from.nodeId], edge.from.pinId, registry) as? DataPin ?: return false
            val to = pin(nodes[edge.to.nodeId], edge.to.pinId, registry) as? DataPin ?: return false
            if (from.direction != PinDirection.OUTPUT || to.direction != PinDirection.INPUT || !compatible(from, to)) return false
        }
        if (effectOrderProblems(graph, registry).isNotEmpty()) return false
        true
    }.getOrDefault(false)

    data class Problem(val nodeId: java.util.UUID?, val message: String)

    fun problems(graph: NodeGraph, registry: NodeTypeRegistry = NodeTypeRegistry()): List<Problem> {
        if (isValid(graph, registry)) return emptyList()
        val connected = connectedInputs(graph)
        return buildList {
            graph.nodes.forEach { node ->
                if (registry.resolve(node) == null) add(Problem(node.id, "Unbekannter Knotentyp: ${node.type}"))
                (MathNodes.problems(node) + StandardNodes.problems(node) + CopycatNodes.problems(node, connected[node.id].orEmpty()) + registry.aeroworks.problems(node, connected[node.id].orEmpty())).forEach { add(Problem(node.id, it)) }
            }
            val nodes = graph.nodes.associateBy { it.id }
            graph.nodes.forEach { node ->
                if (!node.position.x.isFinite() || !node.position.y.isFinite()) add(Problem(node.id, "Ungültige Knotenposition"))
                if (node.params.size > MAX_PARAMS_PER_NODE || node.params.any { (key, value) -> key.length > MAX_PARAM_KEY_LENGTH || !validParam(value) }) add(Problem(node.id, "Ungültige oder zu große Knotenparameter"))
            }
            val inputs = hashSetOf<PinRef>(); val outputs = hashSetOf<PinRef>()
            val controlEdges = mutableListOf<Pair<java.util.UUID, java.util.UUID>>()
            graph.execConnections.forEach { edge ->
                val from = pin(nodes[edge.from.nodeId], edge.from.pinId, registry)
                val to = pin(nodes[edge.to.nodeId], edge.to.pinId, registry)
                if (from !is ExecPin || to !is ExecPin || from.direction != PinDirection.OUTPUT || to.direction != PinDirection.INPUT || from.kind != to.kind)
                    add(Problem(edge.to.nodeId, "Ausführungsverbindung verweist auf fehlende oder falsche Pins"))
                if (from is ExecPin && from.kind == FlowKind.CONTROL) {
                    if (!inputs.add(edge.to) || !outputs.add(edge.from)) add(Problem(edge.to.nodeId, "Ausführungspin mehrfach verbunden"))
                    controlEdges += edge.from.nodeId to edge.to.nodeId
                }
            }
            val dataInputs = hashSetOf<PinRef>()
            graph.dataConnections.forEach { edge ->
                val from = pin(nodes[edge.from.nodeId], edge.from.pinId, registry)
                val to = pin(nodes[edge.to.nodeId], edge.to.pinId, registry)
                if (from !is DataPin || to !is DataPin || from.direction != PinDirection.OUTPUT || to.direction != PinDirection.INPUT || !compatible(from, to))
                    add(Problem(edge.to.nodeId, "Eingang ${edge.to.pinId}: fehlende Pins, inkompatible Typen oder Dimensionen"))
                if (!dataInputs.add(edge.to)) add(Problem(edge.to.nodeId, "Dateneingang mehrfach verbunden"))
            }
            if (!acyclic(controlEdges)) add(Problem(graph.execConnections.firstOrNull()?.from?.nodeId, "Zyklus in Ausführungsverbindungen; Schleifenknoten verwenden"))
            if (!acyclic(graph.dataConnections.map { it.from.nodeId to it.to.nodeId })) add(Problem(graph.dataConnections.firstOrNull()?.from?.nodeId, "Zyklus in Datenabhängigkeiten"))
            addAll(effectOrderProblems(graph, registry))
            if (isEmpty()) add(Problem(null, "Graph überschreitet Größenlimits"))
        }
    }

    /** Effects yield a value only after their execution wire has reached them. */
    private fun effectOrderProblems(graph: NodeGraph, registry: NodeTypeRegistry): List<Problem> {
        val nodes = graph.nodes.associateBy(Node::id)
        val control = graph.execConnections.filter { edge ->
            (pin(nodes[edge.from.nodeId], edge.from.pinId, registry) as? ExecPin)?.kind == FlowKind.CONTROL
        }.groupBy({ it.from.nodeId }, { it.to.nodeId })
        val data = graph.dataConnections.groupBy({ it.from.nodeId }, { it.to.nodeId })
        fun reachable(start: java.util.UUID, edges: Map<java.util.UUID, List<java.util.UUID>>): Set<java.util.UUID> {
            val found = hashSetOf<java.util.UUID>()
            val pending = ArrayDeque(edges[start].orEmpty())
            while (pending.isNotEmpty()) {
                val id = pending.removeFirst()
                if (found.add(id)) pending.addAll(edges[id].orEmpty())
            }
            return found
        }
        val problems = mutableListOf<Problem>()
        val handlers = graph.nodes.filter { it.type.value == AeroworksCatalog.HANDLER }
        handlers.forEach { handler ->
            if (control[handler.id].isNullOrEmpty()) problems.add(Problem(handler.id, "Mindestens einen Display-Callback verbinden"))
            if (graph.execConnections.any { it.to.nodeId == handler.id } || graph.nodes.any { other ->
                other.id != handler.id && registry.resolve(other)?.pins.orEmpty().any { it is ExecPin } &&
                    graph.execConnections.none { it.to.nodeId == other.id }
            }) problems.add(Problem(handler.id, "Gebundenen Display-Handler als einzigen Programmeinstieg verwenden"))
        }
        graph.nodes.filter { producer ->
            val aero = registry.aeroworks.function(producer.type.value.removePrefix(AeroworksCatalog.PREFIX))
            producer in handlers || aero?.let { it.sequenced && it.returns.isNotEmpty() } == true ||
                StandardNodes.isEffect(producer) && StandardNodes.outputs(producer).isNotEmpty()
        }.forEach { producer ->
            val executedAfter = reachable(producer.id, control)
            reachable(producer.id, data).forEach { id ->
                val consumer = nodes.getValue(id)
                val inlineCall = consumer.type.value in setOf("function.call", "function.external") && graph.execConnections.none { it.from.nodeId == id || it.to.nodeId == id } && data[id].orEmpty().isNotEmpty()
                val executes = !inlineCall && registry.resolve(consumer)?.pins.orEmpty().any { it is ExecPin && it.direction == PinDirection.INPUT }
                if (executes && id !in executedAfter) {
                    problems.add(Problem(id, "${registry.resolve(producer)?.title}: zuerst den Ausführungsanschluss mit dem verbrauchenden Ablauf verbinden"))
                }
            }
        }
        return problems
    }

    private fun acyclic(edges: List<Pair<java.util.UUID, java.util.UUID>>): Boolean {
        val outgoing = edges.groupBy({ it.first }, { it.second })
        val indegree = mutableMapOf<java.util.UUID, Int>()
        edges.forEach { (from, to) -> indegree.putIfAbsent(from, 0); indegree[to] = (indegree[to] ?: 0) + 1 }
        val ready = ArrayDeque(indegree.filterValues { it == 0 }.keys)
        var visited = 0
        while (ready.isNotEmpty()) {
            val id = ready.removeFirst(); visited++
            outgoing[id].orEmpty().forEach { to ->
                val degree = indegree.getValue(to) - 1; indegree[to] = degree
                if (degree == 0) ready.addLast(to)
            }
        }
        return visited == indegree.size
    }

    fun compatible(output: DataType, input: DataType): Boolean =
        output == input || (output == DataType.INTEGER && input == DataType.NUMBER) || output == DataType.ANY || input == DataType.ANY || output == DataType.NIL

    fun compatible(output: DataPin, input: DataPin): Boolean =
        (output.luaTypes ?: setOf(output.dataType)).all { from ->
            (input.luaTypes ?: setOf(input.dataType)).any { to -> compatible(from, to) }
        } &&
        (output.dimension == null || input.dimension == null || output.dimension == input.dimension)

    private fun connectedInputs(graph: NodeGraph): Map<java.util.UUID, Set<String>> =
        graph.dataConnections.groupBy({ it.to.nodeId }, { it.to.pinId }).mapValues { it.value.toSet() }

    private fun pin(node: Node?, pinId: String, registry: NodeTypeRegistry): Pin? =
        node?.let { registry.resolve(it) }?.pins?.firstOrNull { it.id == pinId }

    private fun validParam(value: Any): Boolean = when (value) {
        is Float -> value.isFinite()
        is Double -> value.isFinite()
        is Boolean, is Byte, is Short, is Int, is Long, is java.util.UUID -> true
        is String -> value.length <= MAX_PARAM_VALUE_LENGTH
        else -> false
    }
}
