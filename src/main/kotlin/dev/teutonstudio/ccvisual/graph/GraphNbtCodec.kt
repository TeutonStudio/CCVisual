package dev.teutonstudio.ccvisual.graph

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.nbt.StringTag
import java.util.UUID

object GraphNbtCodec {
    fun encode(graph: NodeGraph): CompoundTag = CompoundTag().also { root ->
        root.put(NODES, ListTag().also { list -> graph.nodes.forEach { list.add(encodeNode(it)) } })
        root.put(EXEC_EDGES, ListTag().also { list -> graph.execConnections.forEach { list.add(encodeEdge(it.from, it.to)) } })
        root.put(DATA_EDGES, ListTag().also { list -> graph.dataConnections.forEach { list.add(encodeEdge(it.from, it.to)) } })
    }

    fun decode(root: CompoundTag): NodeGraph? = runCatching {
        if (!root.contains(NODES, Tag.TAG_LIST.toInt()) || !root.contains(EXEC_EDGES, Tag.TAG_LIST.toInt()) || !root.contains(DATA_EDGES, Tag.TAG_LIST.toInt())) return null
        val nodesTag = root.getList(NODES, Tag.TAG_COMPOUND.toInt())
        val execTag = root.getList(EXEC_EDGES, Tag.TAG_COMPOUND.toInt())
        val dataTag = root.getList(DATA_EDGES, Tag.TAG_COMPOUND.toInt())
        if (nodesTag.size > GraphValidator.MAX_NODES || execTag.size > GraphValidator.MAX_EDGES || dataTag.size > GraphValidator.MAX_EDGES) return null
        NodeGraph(
            List(nodesTag.size) { decodeNode(nodesTag.getCompound(it)) },
            List(execTag.size) { decodeEdge(execTag.getCompound(it)).let { edge -> ExecEdge(edge.first, edge.second) } },
            List(dataTag.size) { decodeEdge(dataTag.getCompound(it)).let { edge -> DataEdge(edge.first, edge.second) } },
        )
    }.getOrNull()

    private fun encodeNode(node: Node) = CompoundTag().also { tag ->
        tag.putUUID(ID, node.id)
        tag.putString(TYPE, node.type.value)
        tag.putDouble(X, node.position.x)
        tag.putDouble(Y, node.position.y)
        tag.put(PARAMS, CompoundTag().also { params -> node.params.forEach { (key, value) -> params.put(key, encodeParam(value)) } })
    }

    private fun decodeNode(tag: CompoundTag): Node {
        val paramsTag = tag.getCompound(PARAMS)
        if (!tag.hasUUID(ID) || paramsTag.allKeys.size > GraphValidator.MAX_PARAMS_PER_NODE) error("Invalid node")
        return Node(
            tag.getUUID(ID),
            NodeTypeId(tag.getString(TYPE)),
            Vec2(tag.getDouble(X), tag.getDouble(Y)),
            paramsTag.allKeys.associateWith { decodeParam(paramsTag.getCompound(it)) },
        )
    }

    private fun encodeEdge(from: PinRef, to: PinRef) = CompoundTag().also { tag ->
        tag.putUUID(FROM_NODE, from.nodeId); tag.putString(FROM_PIN, from.pinId)
        tag.putUUID(TO_NODE, to.nodeId); tag.putString(TO_PIN, to.pinId)
    }

    private fun decodeEdge(tag: CompoundTag): Pair<PinRef, PinRef> {
        if (!tag.hasUUID(FROM_NODE) || !tag.hasUUID(TO_NODE)) error("Invalid edge")
        return PinRef(tag.getUUID(FROM_NODE), tag.getString(FROM_PIN)) to PinRef(tag.getUUID(TO_NODE), tag.getString(TO_PIN))
    }

    private fun encodeParam(value: Any) = CompoundTag().also { tag ->
        when (value) {
            is Boolean -> { tag.putString(KIND, BOOLEAN); tag.putBoolean(VALUE, value) }
            is Byte -> { tag.putString(KIND, "byte"); tag.putByte(VALUE, value) }
            is Short -> { tag.putString(KIND, "short"); tag.putShort(VALUE, value) }
            is Int -> { tag.putString(KIND, "int"); tag.putInt(VALUE, value) }
            is Long -> { tag.putString(KIND, LONG); tag.putLong(VALUE, value) }
            is Float -> { tag.putString(KIND, "float"); tag.putFloat(VALUE, value) }
            is Double -> { tag.putString(KIND, DOUBLE); tag.putDouble(VALUE, value) }
            is UUID -> { tag.putString(KIND, UUID_KIND); tag.putUUID(VALUE, value) }
            else -> {
                tag.putString(KIND, STRING)
                tag.put("stringChunks", ListTag().also { list -> value.toString().chunked(8_000).forEach { list.add(StringTag.valueOf(it)) } })
            }
        }
    }

    private fun decodeParam(tag: CompoundTag): Any = when (tag.getString(KIND)) {
        BOOLEAN -> tag.getBoolean(VALUE)
        "byte" -> tag.getByte(VALUE)
        "short" -> tag.getShort(VALUE)
        "int" -> tag.getInt(VALUE)
        "float" -> tag.getFloat(VALUE)
        LONG -> tag.getLong(VALUE)
        DOUBLE -> tag.getDouble(VALUE)
        UUID_KIND -> tag.getUUID(VALUE)
        STRING -> if (tag.contains("stringChunks")) {
            require(tag.contains("stringChunks", Tag.TAG_LIST.toInt()))
            val raw = tag.get("stringChunks") as ListTag
            require(raw.isEmpty() || raw.elementType.toInt() == Tag.TAG_STRING.toInt())
            val chunks = tag.getList("stringChunks", Tag.TAG_STRING.toInt())
            require(chunks.size <= 9)
            (0 until chunks.size).joinToString("") { chunks.getString(it) }
        } else tag.getString(VALUE)
        else -> error("Unknown parameter type")
    }

    private const val NODES = "nodes"; private const val EXEC_EDGES = "execEdges"; private const val DATA_EDGES = "dataEdges"
    private const val ID = "id"; private const val TYPE = "type"; private const val X = "x"; private const val Y = "y"; private const val PARAMS = "params"
    private const val FROM_NODE = "fromNode"; private const val FROM_PIN = "fromPin"; private const val TO_NODE = "toNode"; private const val TO_PIN = "toPin"
    private const val KIND = "kind"; private const val VALUE = "value"; private const val BOOLEAN = "boolean"; private const val LONG = "long"
    private const val DOUBLE = "double"; private const val UUID_KIND = "uuid"; private const val STRING = "string"
}
