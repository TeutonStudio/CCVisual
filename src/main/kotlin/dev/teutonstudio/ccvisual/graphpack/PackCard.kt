package dev.teutonstudio.ccvisual.graphpack

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import dev.teutonstudio.ccvisual.graph.*

internal data class PackPort(val id: String, val label: String, val type: String, val source: String?, val optional: Boolean, val default: JsonElement?)
internal data class PackNode(
    val id: String,
    val kind: String,
    val label: String,
    val output: String?,
    val position: Vec2,
    val inputs: List<PackPort>,
    val params: JsonObject,
    val reference: String?,
)

internal data class PackCard(val id: String, val mode: String, val root: String?, val nodes: List<PackNode>) {
    val index = nodes.associateByUnique(PackNode::id)

    fun encode(original: JsonObject): JsonObject = original.deepCopy().apply {
        add("root", root?.let(::JsonPrimitive) ?: JsonNull.INSTANCE)
        val known = nodes.associateBy { it.id }
        val originalNodes = array("nodes")
        originalNodes.forEach { raw ->
            val json = raw.asJsonObject
            val node = known.getValue(json.string("id"))
            json.addProperty("x", node.position.x)
            json.addProperty("y", node.position.y)
            json.add("params", node.params.deepCopy())
            json.array("inputs").zip(node.inputs).forEach { (value, port) ->
                value.asJsonObject.add("source", port.source?.let(::JsonPrimitive) ?: JsonNull.INSTANCE)
            }
        }
    }

    companion object {
        fun decode(id: String, json: JsonObject, references: Set<String>): PackCard {
            val mode = json.string("mode")
            require(mode in setOf("declarative", "syntax", "reference")) { "Unbekannter Kartentyp $mode" }
            val rawNodes = json.array("nodes")
            require(rawNodes.size() <= GraphValidator.MAX_NODES) { "Zu viele Knoten in $id" }
            val nodes = rawNodes.map { item ->
                val node = item.asJsonObject
                val inputs = node.array("inputs")
                require(inputs.size() <= 256) { "Zu viele Knotenanschlüsse" }
                val x = node.get("x").asDouble
                val y = node.get("y").asDouble
                require(x.isFinite() && y.isFinite()) { "Ungültige Knotenposition" }
                val reference = node.optionalString("reference")
                require(reference == null || reference in references) { "Graphreferenz fehlt: $reference" }
                PackNode(
                    node.string("id").also { require(it.length in 1..512) },
                    node.string("kind").also { require(it.length in 1..120) },
                    node.string("label").also { require(it.length <= 256) },
                    node.optionalString("output"),
                    Vec2(x, y),
                    inputs.map { raw ->
                        val port = raw.asJsonObject
                        PackPort(port.string("id"), port.string("label"), port.string("type"), port.optionalString("source"),
                            port.get("optional")?.asBoolean == true, port.get("default")?.takeUnless { it.isJsonNull })
                    }.also { ports -> require(ports.map { it.id }.distinct().size == ports.size && ports.all { it.id.length in 1..128 }) },
                    node.getAsJsonObject("params") ?: JsonObject(),
                    reference,
                )
            }
            val card = PackCard(id, mode, json.optionalString("root"), nodes)
            require(card.root == null || card.root in card.index) { "Ergebnisknoten fehlt in $id" }
            nodes.forEach { node ->
                require(node.inputs.all { it.source == null || it.source in card.index }) { "Fehlende Quellreferenz: ${node.label}" }
            }
            return card
        }
    }
}

internal fun compatiblePackPorts(from: String, to: String, sourceKind: String? = null): Boolean {
    if (to.startsWith("RESULT_OF:")) return sourceKind?.removePrefix("LUA_") == to.removePrefix("RESULT_OF:")
    if (from == to) return true
    if (from == "SCRIPT" || to == "SCRIPT" || from == "PROGRAM") return false
    if ('|' in from) return from.split('|').filter { it != "NIL" || "NIL" in to }.all { compatiblePackPorts(it, to) }
    if ('|' in to) return to.split('|').any { compatiblePackPorts(from, it) }
    return to == "ANY" || from == "ANY" ||
        from == "COUNT" && to == "INT" ||
        from in setOf("INT", "COUNT") && to == "NUMBER" ||
        from in setOf("INT", "COUNT", "NUMBER", "STRING", "BOOLEAN", "POSITION", "TABLE", "HANDLE", "NIL") && to == "VALUE" ||
        from == "LUA_NAME" && to == "LUA_EXPRESSION"
}
