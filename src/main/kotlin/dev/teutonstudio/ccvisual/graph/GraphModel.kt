package dev.teutonstudio.ccvisual.graph

import java.util.UUID

data class Vec2(val x: Double, val y: Double)

@JvmInline
value class NodeTypeId(val value: String) {
    init { require(value.isNotBlank()) }
    override fun toString(): String = value
}

enum class DataType {
    NUMBER, VECTOR, MATRIX, STRING, BOOLEAN, TABLE, PERIPHERAL_HANDLE, NIL, ANY,
    INTEGER, COPYCAT_SHAPE, COPYCAT_ROTATION, COPYCAT_FORM, BUILDING_COPYCAT,
    AREA, SEGMENT_LAYOUT, SEGMENT, ROOM_GEOMETRY, FLOOR, CEILING, ROOM, STOREY, ROOF_LAYOUT, ROOF, BUILDING,
}
enum class PinDirection { INPUT, OUTPUT }
enum class FlowKind { CONTROL, EVENT }

sealed interface Pin {
    val id: String
    val title: String
    val direction: PinDirection
}

data class ExecPin(
    override val id: String,
    override val title: String,
    override val direction: PinDirection,
    val kind: FlowKind = FlowKind.CONTROL,
) : Pin

data class DataPin(
    override val id: String,
    override val title: String,
    override val direction: PinDirection,
    val dataType: DataType,
    val dimension: Int? = null,
    val luaTypes: Set<DataType>? = null,
) : Pin

data class PinRef(val nodeId: UUID, val pinId: String)
data class ExecEdge(val from: PinRef, val to: PinRef)
data class DataEdge(val from: PinRef, val to: PinRef)

data class Node(
    val id: UUID = UUID.randomUUID(),
    val type: NodeTypeId,
    val position: Vec2 = Vec2(0.0, 0.0),
    val params: Map<String, Any> = emptyMap(),
)

data class NodeGraph(
    val nodes: List<Node> = emptyList(),
    val execConnections: List<ExecEdge> = emptyList(),
    val dataConnections: List<DataEdge> = emptyList(),
) {
    init {
        require(nodes.map(Node::id).toSet().size == nodes.size) { "Node ids must be unique" }
    }
}
