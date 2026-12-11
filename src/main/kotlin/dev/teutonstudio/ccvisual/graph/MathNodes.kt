package dev.teutonstudio.ccvisual.graph

/** Single source for calculator operations, typed pins, dimensions and flat component keys. */
object MathNodes {
    private val titles = mapOf("number" to "Zahlenrechner", "vector" to "Vektorrechner", "matrix" to "Matrizenrechner")
    val operationTitles = linkedMapOf("add" to "Addition", "subtract" to "Subtraktion", "multiply" to "Multiplikation", "divide" to "Division", "modulo" to "Modulo", "power" to "Potenz", "sqrt" to "Quadratwurzel", "scale" to "Skalierung", "length" to "Länge", "normalize" to "Normierung", "dot" to "Skalarprodukt", "cross" to "Kreuzprodukt", "matmul" to "Matrixmultiplikation", "matvec" to "Matrix-Vektor-Produkt", "transpose" to "Transponieren", "determinant" to "Determinante", "inverse" to "Inverse")
    fun kind(node: Node): String? = node.type.value.removePrefix("math.").takeIf { node.type.value.startsWith("math.") && it in titles }
    fun dimension(node: Node) = (node.params["dimension"] as? Number)?.toInt() ?: 3
    fun operation(node: Node) = node.params["operation"]?.toString() ?: "add"
    fun operations(node: Node): List<String> = when (kind(node)) {
        "number" -> listOf("add", "subtract", "multiply", "divide", "modulo", "power", "sqrt")
        "vector" -> listOf("add", "subtract", "scale", "length", "normalize", "dot") + if (dimension(node) == 3) listOf("cross") else emptyList()
        "matrix" -> listOf("add", "subtract", "scale", "matmul", "transpose", "determinant", "inverse") + if (dimension(node) != 4) listOf("matvec") else emptyList()
        else -> emptyList()
    }
    fun definitions() = titles.map { (kind, title) -> resolve(Node(type = NodeTypeId("math.$kind")))!!.copy(title = title) }
    fun resolve(node: Node): NodeTypeDefinition? {
        val kind = kind(node) ?: return null
        val op = operation(node); val n = dimension(node)
        val type = when (kind) { "number" -> DataType.NUMBER; "vector" -> DataType.VECTOR; else -> DataType.MATRIX }
        fun pin(id: String, t: DataType, direction: PinDirection = PinDirection.INPUT) = DataPin(id, id.uppercase(), direction, t, if (t == DataType.VECTOR || t == DataType.MATRIX) n else null)
        val unary = op in setOf("sqrt", "length", "normalize", "transpose", "determinant", "inverse")
        val result = when (op) { "length", "dot", "determinant" -> DataType.NUMBER; "matvec" -> DataType.VECTOR; else -> type }
        val inputs = listOf(pin("a", type)) + if (unary) emptyList() else listOf(pin(if (op == "scale") "scalar" else "b", when (op) { "scale" -> DataType.NUMBER; "matvec" -> DataType.VECTOR; else -> type }))
        return NodeTypeDefinition(node.type, "${titles.getValue(kind)} · ${operationTitles[op] ?: op}", "Mathematik", inputs + pin("result", result, PinDirection.OUTPUT), "")
    }
    fun keys(pin: DataPin): List<String> = when (pin.dataType) {
        DataType.VECTOR -> (1..pin.dimension!!).map { "${pin.id}_$it" }
        DataType.MATRIX -> (1..pin.dimension!!).flatMap { r -> (1..pin.dimension).map { c -> "${pin.id}_${r}_$c" } }
        else -> listOf(pin.id)
    }
    fun inputs(node: Node) = resolve(node)?.pins.orEmpty().filterIsInstance<DataPin>().filter { it.direction == PinDirection.INPUT }
    fun defaults(type: NodeTypeId): Map<String, Any> {
        val node = Node(type = type)
        if (kind(node) == null) return emptyMap()
        return mapOf("operation" to "add", "dimension" to 3L) + inputs(node).flatMap(::keys).associateWith { 0.0 }
    }
    fun problems(node: Node): List<String> {
        val kind = kind(node) ?: return emptyList()
        return buildList {
            if (operation(node) !in operations(node)) add("Ungültige Rechneroperation")
            val rawDimension = node.params["dimension"]
            val allowed = if (kind == "vector") 2..3 else 2..4
            if (kind != "number" && (dimension(node) !in allowed || rawDimension != null &&
                (rawDimension !is Number || rawDimension.toDouble() != dimension(node).toDouble()))) {
                add("Ungültige Dimension")
                return@buildList
            }
            inputs(node).forEach { pin -> keys(pin).forEach { key ->
                val value = node.params[key]
                if (value != null && (value !is Number || !value.toDouble().isFinite())) add("Eingang ${pin.id}, $key: endliche Zahl erwartet")
            } }
        }
    }
    data class Change(val graph: NodeGraph, val removed: List<DataEdge>)
    fun change(graph: NodeGraph, node: Node, params: Map<String, Any>, registry: NodeTypeRegistry = NodeTypeRegistry()): Change {
        val canonical = params.mapValues { (key, value) -> if (key == "dimension" && value is Number) value.toLong() else value }
        var updated = node.copy(params = node.params + canonical)
        if (operation(updated) !in operations(updated)) updated = updated.copy(params = updated.params + ("operation" to "add"))
        updated = updated.copy(params = inputs(updated).flatMap(::keys).associateWith { 0.0 } + updated.params)
        val nodes = graph.nodes.map { if (it.id == node.id) updated else it }
        val byId = nodes.associateBy(Node::id)
        val removed = graph.dataConnections.filter { edge ->
            if (edge.from.nodeId != node.id && edge.to.nodeId != node.id) false else {
                val from = byId[edge.from.nodeId]?.let(registry::resolve)?.pins?.filterIsInstance<DataPin>()?.find { it.id == edge.from.pinId }
                val to = byId[edge.to.nodeId]?.let(registry::resolve)?.pins?.filterIsInstance<DataPin>()?.find { it.id == edge.to.pinId }
                from == null || to == null || !GraphValidator.compatible(from, to)
            }
        }
        return Change(graph.copy(nodes = nodes, dataConnections = graph.dataConnections - removed.toSet()), removed)
    }
    fun literal(node: Node, pin: DataPin): String {
        fun number(key: String) = (node.params[key] as? Number)?.toString() ?: "0"
        val n = pin.dimension ?: 0
        return when (pin.dataType) {
            DataType.VECTOR -> (1..n).joinToString(",", "{", "}") { number("${pin.id}_$it") }
            DataType.MATRIX -> (1..n).joinToString(",", "{", "}") { r -> (1..n).joinToString(",", "{", "}") { c -> number("${pin.id}_${r}_$c") } }
            else -> number(pin.id)
        }
    }
}
