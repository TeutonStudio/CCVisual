package dev.teutonstudio.ccvisual.graph

/** Editable examples assembled from the ordinary catalog nodes. */
object CopycatExamples {
    private class Builder {
        val nodes = mutableListOf<Node>()
        val wires = mutableListOf<DataEdge>()
        private val registry = NodeTypeRegistry()
        fun node(type: String, x: Double, y: Double, vararg params: Pair<String, Any>): Node {
            val definition = requireNotNull(registry[NodeTypeId(type)])
            return Node(type = definition.id, position = Vec2(x, y), params = definition.defaultParams + params.toMap()).also(nodes::add)
        }
        fun wire(from: Node, to: Node, input: String, output: String = "result") {
            wires += DataEdge(PinRef(from.id, output), PinRef(to.id, input))
        }
        fun graph() = NodeGraph(nodes, dataConnections = wires)
    }
    fun form(): NodeGraph = Builder().run {
        val full = node("copycat.source", 20.0, 20.0)
        val cut = node("copycat.source", 20.0, 420.0, "source" to "copycats:copycat_vertical_slice", "size" to 3)
        val difference = node("copycat.difference", 340.0, 20.0)
        val form = node("copycat.form", 650.0, 20.0, "name" to "Copycat mit Ausschnitt")
        val json = node("copycat.form_json", 960.0, 20.0)
        val print = node("terminal.print", 1260.0, 20.0)
        wire(full, difference, "a"); wire(cut, difference, "b"); wire(difference, form, "shape")
        wire(form, json, "form"); wire(json, print, "value")
        graph()
    }

    fun building(): NodeGraph = Builder().run {
        val source = node("building.copycat", 20.0, 20.0)
        val unit = node("building.segment", 330.0, 20.0, "length" to 1)
        val count = node("literal.integer", 330.0, 350.0, "value" to 3)
        val row = node("building.repeat_segment", 640.0, 20.0)
        val area = node("building.area", 640.0, 380.0)
        val geometry = node("building.room_geometry", 950.0, 380.0)
        val floor = node("building.floor", 640.0, 680.0)
        val ceiling = node("building.ceiling", 950.0, 680.0)
        val room = node("building.room", 1260.0, 20.0)
        val storey = node("building.storey", 1570.0, 20.0)
        val building = node("building.building", 1880.0, 20.0)
        val json = node("building.json", 2190.0, 20.0)
        val print = node("terminal.print", 2500.0, 20.0)
        wire(source, unit, "copycat"); wire(unit, row, "segment"); wire(count, row, "count", "value")
        wire(area, geometry, "area"); wire(geometry, room, "geometry")
        for (side in listOf("north", "east", "south", "west")) wire(row, room, side)
        wire(source, floor, "copycat"); wire(source, ceiling, "copycat")
        wire(floor, room, "floor"); wire(ceiling, room, "ceiling")
        wire(room, storey, "room"); wire(storey, building, "storey")
        wire(building, json, "building"); wire(json, print, "value")
        graph()
    }
}
