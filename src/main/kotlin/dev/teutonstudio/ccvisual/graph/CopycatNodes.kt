package dev.teutonstudio.ccvisual.graph

/** Value nodes which produce Copycat Architect's form/building documents in the bundled Lua runtime. */
object CopycatNodes {
    private data class Field(val id: String, val title: String, val type: DataType, val default: Any? = null,
        val range: IntRange? = null, val choices: List<String> = emptyList(), val optional: Boolean = false)
    private data class Spec(val definition: NodeTypeDefinition, val fields: List<Field>)
    private fun int(id: String, title: String, value: Int, range: IntRange) = Field(id, title, DataType.INTEGER, value, range)
    private fun text(id: String, title: String, value: String, vararg choices: String) = Field(id, title, DataType.STRING, value, choices = choices.toList())
    private fun src(id: String, title: String, type: DataType, optional: Boolean = false) = Field(id, title, type, optional = optional)
    private fun spec(id: String, title: String, category: String, result: DataType, vararg fields: Field, doc: String): Spec =
        Spec(NodeTypeDefinition(NodeTypeId(id), title, category,
            fields.map { DataPin(it.id, it.title, PinDirection.INPUT, it.type) } + DataPin("result", titleFor(result), PinDirection.OUTPUT, result),
            "", doc, fields.mapNotNull { f -> f.default?.let { f.id to it } }.toMap()), fields.toList())

    private val specs = listOf(
        Spec(NodeTypeDefinition(NodeTypeId("literal.integer"), "Ganzzahl", "Werte",
            listOf(DataPin("value", "Ganzzahl", PinDirection.OUTPUT, DataType.INTEGER)), "", "Ganze Zahl ohne Nachkommastellen.", mapOf("value" to 1)),
            listOf(int("value", "Wert", 1, Int.MIN_VALUE..Int.MAX_VALUE))),
        spec("value.to_integer", "Zahl zu Ganzzahl", "Werte", DataType.INTEGER,
            Field("value", "Zahl", DataType.NUMBER, 0.0), text("rounding", "Rundung", "floor", "floor", "ceil", "round", "truncate"),
            doc = "Abrunden, aufrunden, kaufmännisch runden oder Nachkommastellen abschneiden. Ergebnis ist eine Ganzzahl."),
        spec("copycat.source", "Copycat-Quelle", "Copycats / Formen", DataType.COPYCAT_SHAPE,
            text("source", "Copycat-Block-ID", "copycats:copycat_block"), int("size", "Größe / Schichten", 1, 1..16),
            int("turn", "Drehung Y (Viertel)", 0, 0..3), Field("top", "Oben", DataType.BOOLEAN, false),
            int("offsetX", "Versatz X (Voxel)", 0, -16..16), int("offsetY", "Versatz Y (Voxel)", 0, -16..16),
            int("offsetZ", "Versatz Z (Voxel)", 0, -16..16), text("group", "Materialgruppe", "body"),
            doc = "Grundform mit verkabelbarer Block-ID, Größe, Orientierung, Voxelversatz und Materialgruppe. Architect prüft die blockabhängige Geometrie beim Import."),
        *listOf("union" to "Formen vereinigen", "intersection" to "Schnittmenge", "difference" to "Form abziehen", "xor" to "Exklusive Vereinigung").map { (id, title) ->
            spec("copycat." + id, title, "Copycats / Formen", DataType.COPYCAT_SHAPE,
                src("a", "Form A", DataType.COPYCAT_SHAPE), src("b", "Form B", DataType.COPYCAT_SHAPE),
                doc = "Verknüpft zwei Formen. Weitere Knoten erlauben zusammengesetzte Ausdrücke; Materialgruppen bleiben erhalten.")
        }.toTypedArray(),
        spec("copycat.rotation", "Copycat-Drehung", "Copycats / Formen", DataType.COPYCAT_ROTATION,
            text("axis", "Achse", "Y", "X", "Y", "Z", "NORMAL"), int("turns", "Vierteldrehungen", 1, 0..3),
            doc = "Wiederverwendbare Drehung um X, Y, Z oder die Flächennormale."),
        spec("copycat.rotate", "Copycat-Form drehen", "Copycats / Formen", DataType.COPYCAT_SHAPE,
            src("shape", "Form", DataType.COPYCAT_SHAPE), src("rotation", "Drehung", DataType.COPYCAT_ROTATION),
            doc = "Dreht eine Form mit einem separat verkabelten Drehungswert."),
        spec("copycat.form", "Copycat-Form abschließen", "Copycats / Ausgabe", DataType.COPYCAT_FORM,
            src("shape", "Form", DataType.COPYCAT_SHAPE), text("id", "Form-ID", "visual_form"), text("name", "Name", "Visuelle Copycat-Form"),
            int("version", "Version", 1, 1..Int.MAX_VALUE),
            doc = "Formdokument mit CSG-Graph und Materialgruppen. Architect berechnet die Geometrie beim Import."),
        spec("copycat.form_json", "Copycat-Form als JSON", "Copycats / Ausgabe", DataType.STRING,
            src("form", "Formdokument", DataType.COPYCAT_FORM), doc = "Importierbares Form-JSON (Schema 3), z. B. für die Terminalausgabe."),
        spec("building.copycat", "Gebäude-Copycat", "Copycat-Gebäude / Quellen", DataType.BUILDING_COPYCAT,
            text("form", "Gespeicherte Form (ID@Version)", "full@1"), text("role", "Materialrolle", "wall"), text("block", "Vollblock-ID (optional)", ""),
            text("axis", "Drehachse", "Y", "X", "Y", "Z"), int("turns", "Vierteldrehungen", 0, 0..3),
            doc = "Quelle aus einer in Architect gespeicherten Form oder einer Vollblock-ID. Materialrolle und Drehung sind Dateneingänge."),
        spec("building.area", "Rechteckfläche", "Copycat-Gebäude / Geometrie", DataType.AREA,
            int("width", "Breite", 3, 1..32), int("depth", "Tiefe", 3, 1..32),
            int("x", "Ursprung X", 0, -32..31), int("z", "Ursprung Z", 0, -32..31),
            doc = "Wiederverwendbare Rasterfläche für Segmentanordnungen und Raumgeometrie."),
        spec("building.segment_layout", "Segmentanordnung", "Copycat-Gebäude / Geometrie", DataType.SEGMENT_LAYOUT,
            src("area", "Fläche (Breite × Höhe)", DataType.AREA), int("depth", "Segmenttiefe", 1, 1..128),
            doc = "Rasterfläche als Vorderansicht eines Segments; die Tiefe ist ein eigener Ganzzahl-Eingang."),
        spec("building.room_geometry", "Raumgeometrie", "Copycat-Gebäude / Geometrie", DataType.ROOM_GEOMETRY,
            src("area", "Grundfläche", DataType.AREA), int("height", "Raumhöhe", 4, 1..16),
            doc = "Verbindet eine Grundfläche und eine Raumhöhe zu einer wiederverwendbaren Raumgeometrie."),
        spec("building.segment", "Segment", "Copycat-Gebäude / Segmente", DataType.SEGMENT,
            src("copycat", "Copycat", DataType.BUILDING_COPYCAT), int("length", "Länge", 3, 1..128),
            int("height", "Höhe", 4, 1..16), int("depth", "Tiefe", 1, 1..128),
            doc = "Segment aus Copycat-Quelle, Länge, Höhe und Tiefe. Alle Maße sind Ganzzahl-Eingänge."),
        spec("building.segment_from_layout", "Segment aus Anordnung", "Copycat-Gebäude / Segmente", DataType.SEGMENT,
            src("copycat", "Copycat", DataType.BUILDING_COPYCAT), src("layout", "Anordnung", DataType.SEGMENT_LAYOUT),
            doc = "Segment aus separat aufgebauter Anordnung und Copycat-Quelle."),
        spec("building.repeat_segment", "Segmente reihen", "Copycat-Gebäude / Segmente", DataType.SEGMENT,
            src("segment", "Segment", DataType.SEGMENT), int("count", "Anzahl", 3, 1..128),
            text("axis", "Reihungsrichtung", "horizontal", "horizontal", "vertical", "depth"),
            doc = "Segment + Ganzzahl → Segment. Anzahl 1 reicht das Segment durch. Verschachtelte Muster halten die Architect-Grenze von 16 Eingängen ein; Ausdehnung höchstens 128 Blöcke pro Achse."),
        spec("building.join_segments", "Segmente verbinden", "Copycat-Gebäude / Segmente", DataType.SEGMENT,
            src("a", "Segment A", DataType.SEGMENT), src("b", "Segment B", DataType.SEGMENT),
            text("axis", "Richtung", "horizontal", "horizontal", "vertical", "depth"),
            doc = "Verbindet zwei Segmente in Reihenfolge. Mit Reihungs- und Anordnungsknoten kombinierbar."),
        *listOf("floor" to DataType.FLOOR, "ceiling" to DataType.CEILING).map { (id, type) ->
            spec("building." + id, titleFor(type), "Copycat-Gebäude / Räume", type,
                src("copycat", "Copycat", DataType.BUILDING_COPYCAT), int("thickness", "Dicke", 1, 1..4),
                doc = "Fläche aus einer Copycat-Quelle und einer Ganzzahl für die Dicke.")
        }.toTypedArray(),
        spec("building.room", "Raum", "Copycat-Gebäude / Räume", DataType.ROOM,
            src("geometry", "Raumgeometrie", DataType.ROOM_GEOMETRY),
            src("north", "Wand Nord", DataType.SEGMENT), src("east", "Wand Ost", DataType.SEGMENT),
            src("south", "Wand Süd", DataType.SEGMENT), src("west", "Wand West", DataType.SEGMENT),
            src("floor", "Boden (optional)", DataType.FLOOR, true), src("ceiling", "Decke (optional)", DataType.CEILING, true),
            src("corner", "Ecken (optional)", DataType.BUILDING_COPYCAT, true),
            doc = "Raum aus Geometrie und vier unabhängig verkabelten Wänden. Boden, Decke und Ecken sind optional. Wände müssen zur Grundfläche passen."),
        spec("building.storey", "Stockwerk", "Copycat-Gebäude / Aufbau", DataType.STOREY,
            src("room", "Raum", DataType.ROOM), int("x", "Raumversatz X", 0, -64..64), int("z", "Raumversatz Z", 0, -64..64),
            doc = "Beginnt ein Stockwerk mit einem Raum und einem verkabelten Versatz."),
        spec("building.add_room", "Raum zu Stockwerk", "Copycat-Gebäude / Aufbau", DataType.STOREY,
            src("storey", "Stockwerk", DataType.STOREY), src("room", "Weiterer Raum", DataType.ROOM),
            int("x", "Raumversatz X", 5, -64..64), int("z", "Raumversatz Z", 0, -64..64),
            doc = "Ergänzt einen Raum, ohne das Eingabestockwerk zu verändern. Bis zu 16 Räume pro Stockwerk."),
        spec("building.roof_layout", "Dachanordnung", "Copycat-Gebäude / Aufbau", DataType.ROOF_LAYOUT,
            text("type", "Dachtyp", "flat", "flat", "gable"), int("ridge", "Firstachse", 0, 0..1),
            int("overhang", "Überhang", 0, 0..2), int("thickness", "Dicke", 1, 1..4),
            doc = "Wiederverwendbare Einstellungen für ein Flach- oder Satteldach."),
        spec("building.roof", "Dach", "Copycat-Gebäude / Aufbau", DataType.ROOF,
            src("copycat", "Copycat", DataType.BUILDING_COPYCAT), src("layout", "Dachanordnung", DataType.ROOF_LAYOUT),
            doc = "Dach aus Copycat-Quelle und Dacheinstellungen. Die Grundfläche folgt dem Gebäude."),
        spec("building.building", "Gebäude", "Copycat-Gebäude / Aufbau", DataType.BUILDING,
            src("storey", "Erdgeschoss", DataType.STOREY), src("roof", "Dach (optional)", DataType.ROOF, true),
            text("name", "Gebäudename", "Visuelles Gebäude"),
            doc = "Gebäudedokument mit Erdgeschoss und optionalem Dach. Stockwerk einsetzen ergänzt weitere Ebenen."),
        spec("building.set_level", "Stockwerk einsetzen", "Copycat-Gebäude / Aufbau", DataType.BUILDING,
            src("building", "Gebäude", DataType.BUILDING), src("storey", "Stockwerk", DataType.STOREY), int("level", "Ebene (Keller < 0)", 1, -8..8),
            doc = "Setzt oder ersetzt eine Ebene, ohne die Eingabe zu verändern: 0 = Erdgeschoss, -1 bis -8 = Keller, 1 bis 8 = Obergeschosse."),
        spec("building.material", "Gebäudematerial zuweisen", "Copycat-Gebäude / Ausgabe", DataType.BUILDING,
            src("building", "Gebäude", DataType.BUILDING), text("role", "Materialrolle", "wall"), text("block", "Materialblock-ID", "minecraft:stone_bricks"),
            doc = "Weist einer Materialrolle einen Block zu. Mehrfach verwenden, um Wand, Boden und Dach unabhängig zu belegen."),
        spec("building.json", "Gebäude als JSON", "Copycat-Gebäude / Ausgabe", DataType.STRING,
            src("building", "Gebäude", DataType.BUILDING),
            doc = "Copycat-Architect-Gebäudedokument (Schema 2 mit Gebäudegraph Schema 1). Referenzierte Formen müssen in dessen Bibliothek vorhanden sein."),
    )
    private val byId = specs.associateBy { it.definition.id }
    fun definitions(): List<NodeTypeDefinition> = specs.map { it.definition }
    fun definition(node: Node): NodeTypeDefinition? = byId[node.type]?.definition
    fun choices(node: Node, key: String): List<String>? = byId[node.type]?.fields?.find { it.id == key }?.choices?.takeIf { it.isNotEmpty() }
    fun requiresConnection(type: DataType) = type in setOf(DataType.COPYCAT_SHAPE, DataType.COPYCAT_ROTATION, DataType.COPYCAT_FORM,
        DataType.BUILDING_COPYCAT, DataType.AREA, DataType.SEGMENT_LAYOUT, DataType.SEGMENT, DataType.ROOM_GEOMETRY,
        DataType.FLOOR, DataType.CEILING, DataType.ROOM, DataType.STOREY, DataType.ROOF_LAYOUT, DataType.ROOF, DataType.BUILDING)
    fun titleFor(type: DataType): String = when (type) {
        DataType.INTEGER -> "Ganzzahl"; DataType.COPYCAT_SHAPE -> "Copycat-Form"; DataType.COPYCAT_ROTATION -> "Drehung"
        DataType.COPYCAT_FORM -> "Formdokument"; DataType.BUILDING_COPYCAT -> "Gebäude-Copycat"; DataType.AREA -> "Fläche"
        DataType.SEGMENT_LAYOUT -> "Segmentanordnung"; DataType.SEGMENT -> "Segment"; DataType.ROOM_GEOMETRY -> "Raumgeometrie"
        DataType.FLOOR -> "Boden"; DataType.CEILING -> "Decke"; DataType.ROOM -> "Raum"; DataType.STOREY -> "Stockwerk"
        DataType.ROOF_LAYOUT -> "Dachanordnung"; DataType.ROOF -> "Dach"; DataType.BUILDING -> "Gebäude"
        else -> type.name
    }
    fun problems(node: Node, connected: Set<String>): List<String> {
        val spec = byId[node.type] ?: return emptyList()
        return buildList {
            spec.fields.filterNot { it.id in connected }.forEach { f ->
                val value = node.params[f.id] ?: f.default
                when {
                    requiresConnection(f.type) -> if (!f.optional) add(f.title + ": passenden Datenknoten verbinden")
                    f.type == DataType.INTEGER -> if (value !is Number || !value.toDouble().isFinite() || value.toDouble() % 1.0 != 0.0 ||
                        f.range?.let { value.toDouble() !in it.first.toDouble()..it.last.toDouble() } == true)
                        add(f.title + ": Ganzzahl von " + f.range?.first + " bis " + f.range?.last + " erwartet")
                    f.type == DataType.NUMBER -> if (value !is Number || !value.toDouble().isFinite()) add(f.title + ": endliche Zahl erwartet")
                    f.type == DataType.BOOLEAN -> if (value !is Boolean) add(f.title + ": Wahrheitswert erwartet")
                    f.type == DataType.STRING -> if (value !is String || f.choices.isNotEmpty() && value !in f.choices)
                        add(f.title + ": " + (if (f.choices.isEmpty()) "Text" else f.choices.joinToString(" / ")) + " erwartet")
                }
            }
        }
    }
    fun expression(node: Node, input: (String) -> String): String? {
        val spec = byId[node.type] ?: return null
        val op = when (node.type.value) { "literal.integer" -> "integer"; "value.to_integer" -> "to_integer"; else -> node.type.value }
        val fields = spec.fields.joinToString(", ") { "[\"" + it.id + "\"] = " + input(it.id) }
        return "__ccvisual_copycat(\"" + op + "\", {" + fields + "}, \"" + spec.definition.title + " (" + node.id + ")\")"
    }
}
