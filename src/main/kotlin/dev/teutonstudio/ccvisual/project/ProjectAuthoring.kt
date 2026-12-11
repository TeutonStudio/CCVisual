package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import java.util.UUID

/** First-class authoring operations: the graph remains editable after adding an example. */
object ProjectAuthoring {
    data class Starter(val id: String, val title: String, val description: String, val graph: () -> NodeGraph)

    private fun node(type: String, x: Double, y: Double, vararg params: Pair<String, Any>) =
        Node(type = NodeTypeId(type), position = Vec2(x, y), params = params.toMap())
    private fun flow(a: Node, b: Node, pin: String = "next") = ExecEdge(PinRef(a.id, pin), PinRef(b.id, "in"))

    val starters: List<Starter> = listOf(
        Starter("hello", "Hallo Minecraft", "Start und Textausgabe: der erste ausführbare Graph.") {
            val start = node("control.start", 30.0, 40.0)
            val print = node("terminal.print", 300.0, 40.0, "value" to "Hallo Minecraft!")
            NodeGraph(listOf(start, print), listOf(flow(start, print)))
        },
        Starter("pulse", "Redstone-Takt", "Schaltet hinten im Sekundentakt. Beenden mit Strg+T am CC-Computer.") {
            val start = node("control.start", 30.0, 40.0)
            val loop = node("control.forever", 300.0, 40.0)
            val on = node("redstone.set_output", 570.0, 40.0, "side" to "back", "powered" to true)
            val waitOn = node("control.sleep", 840.0, 40.0, "seconds" to 1.0)
            val off = node("redstone.set_output", 1110.0, 40.0, "side" to "back", "powered" to false)
            val waitOff = node("control.sleep", 1380.0, 40.0, "seconds" to 1.0)
            NodeGraph(listOf(start, loop, on, waitOn, off, waitOff), listOf(
                flow(start, loop), flow(loop, on, "body"), flow(on, waitOn), flow(waitOn, off), flow(off, waitOff)))
        },
        Starter("events", "Auf Ereignisse reagieren", "Wartet auf CC-Ereignisse und gibt ihren Namen aus. Strg+T beendet.") {
            val start = node("control.start", 30.0, 40.0)
            val loop = node("control.forever", 300.0, 40.0)
            val event = node("event.wait", 570.0, 40.0, "filter" to "")
            val print = node("terminal.print", 840.0, 40.0)
            NodeGraph(listOf(start, loop, event, print), listOf(flow(start, loop), flow(loop, event, "body"), flow(event, print)),
                listOf(DataEdge(PinRef(event.id, "event"), PinRef(print.id, "value"))))
        },
        Starter("switch", "Redstone-Schalter", "Liest links und steuert rechts; wartet zwischen Abfragen 0,1 Sekunden.") {
            val start = node("control.start", 30.0, 40.0)
            val loop = node("control.forever", 300.0, 40.0)
            val input = node("redstone.get_input", 570.0, 250.0, "side" to "left")
            val output = node("redstone.set_output", 570.0, 40.0, "side" to "right")
            val wait = node("control.sleep", 840.0, 40.0, "seconds" to 0.1)
            NodeGraph(listOf(start, loop, input, output, wait), listOf(flow(start, loop), flow(loop, output, "body"), flow(output, wait)),
                listOf(DataEdge(PinRef(input.id, "value"), PinRef(output.id, "powered"))))
        },
        Starter("copycat-form", "Copycat-Form", "Grundformen verknüpfen und als Copycat-Architect-JSON ausgeben.", CopycatExamples::form),
        Starter("copycat-building", "Copycat-Gebäude", "Segment + Ganzzahl → Segmente reihen → Raum → Stockwerk → Gebäude-JSON.", CopycatExamples::building),
    )

    fun addStarter(project: LuaProject, starterId: String, path: String, groupId: UUID? = null): LuaProject {
        val starter = starters.single { it.id == starterId }
        val added = ProjectOperations.addFile(project, path, groupId)
        val document = added.files.documents.single { it.path == path }
        val graph = starter.graph()
        val source = LuaCodeGenerator(NodeTypeRegistry()).generate(graph)
        require(LuaSource.syntaxError(source, path) == null) { "Vorlage erzeugt ungültiges Lua" }
        return ProjectOperations.update(added, document.copy(source = source, graph = graph))
    }

    private val keywords = setOf("and", "break", "do", "else", "elseif", "end", "false", "for", "function", "goto", "if", "in", "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while")
    fun identifier(name: String) = Regex("[A-Za-z_][A-Za-z0-9_]*").matches(name) && name !in keywords

    fun addFunction(document: ProjectDocument, name: String, parameters: List<String>, returns: List<String>): ProjectDocument {
        require(LuaSource.syntaxError(document.source, document.path) == null) { "Lua-Syntax zuerst korrigieren" }
        require(identifier(name)) { "Funktionsname muss ein gültiger Lua-Bezeichner sein" }
        require(parameters.size <= 24 && returns.size <= 24) { "Maximal 24 Parameter oder Rückgaben" }
        require((parameters + returns).all(::identifier)) { "Parameter und Rückgaben benötigen gültige Lua-Bezeichner" }
        require(parameters.distinct().size == parameters.size && returns.distinct().size == returns.size) { "Doppelte Anschlussnamen" }
        require(document.functionCards.none { it.symbol == name && it.parentId == null }) { "Funktion existiert bereits" }
        require(LuaSource.tokens(document.source).none { !it.trivia && it.text == name }) { "Name wird in dieser Datei bereits verwendet" }
        val declaration = buildString {
            append("local function $name(${parameters.joinToString(", ")})\n")
            if (returns.isNotEmpty()) append("    return ${returns.joinToString(", ") { "nil" }}\n")
            append("end\n\n")
        }
        var updated = ProjectDocuments.editLua(document, declaration + document.source)
        val card = updated.functionCards.single { it.symbol == name && it.parentId == null }
        // Adding a declaration must not turn a visually authored program back into imported calls.
        // Its independent root is emitted before the existing executable roots in graph order.
        val definition = updated.graph.nodes.single { it.type.value == "function.definition" && it.params["functionId"]?.toString() == card.id.toString() }
            .copy(position = Vec2((document.graph.nodes.minOfOrNull { it.position.x } ?: 340.0) - 300.0,
                document.graph.nodes.minOfOrNull { it.position.y } ?: 40.0))
        updated = updated.copy(graph = document.graph.copy(nodes = listOf(definition) + document.graph.nodes),
            anchors = if (document.anchors.joinToString("") { it.text } == document.source)
                listOf(SourceAnchor(definition.id, declaration)) + document.anchors else emptyList())
        updated = ProjectDocuments.editFunctionCard(updated, card.copy(
            displayName = name,
            parameters = card.parameters.mapIndexed { index, socket -> socket.copy(displayName = parameters.getOrElse(index) { socket.displayName }) },
            returns = card.returns.mapIndexed { index, socket -> socket.copy(displayName = returns.getOrElse(index) { socket.displayName }, typeOverride = DataType.ANY) },
        ))
        return updated
    }
}
