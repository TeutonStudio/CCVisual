package dev.teutonstudio.ccvisual.graph

data class NodeTypeDefinition(
    val id: NodeTypeId,
    val title: String,
    val category: String,
    val pins: List<Pin>,
    val codegenTemplate: String,
    val documentation: String = "",
    val defaultParams: Map<String, Any> = emptyMap(),
)

class NodeTypeRegistry(
    definitions: Iterable<NodeTypeDefinition> = builtins(),
    functionCards: Iterable<FunctionCardDefinition> = emptyList(),
    internal val aeroworks: AeroworksCatalog = AeroworksCatalog.installed,
) {
    private val definitions = linkedMapOf<NodeTypeId, NodeTypeDefinition>()
    private val functionCards = functionCards.associateBy { it.id }

    init { (definitions + aeroworks.definitions).forEach(::register) }

    fun register(definition: NodeTypeDefinition): NodeTypeDefinition {
        require(this.definitions.putIfAbsent(definition.id, definition) == null) {
            "Node type ${definition.id} is already registered"
        }
        return definition
    }

    fun upsert(definition: NodeTypeDefinition) { definitions[definition.id] = definition }
    operator fun get(id: NodeTypeId): NodeTypeDefinition? = definitions[id]
    fun resolve(node: Node): NodeTypeDefinition? = MathNodes.resolve(node) ?: StandardNodes.definition(node) ?: functionDefinition(node) ?: flowDefinition(node) ?: get(node.type)
    fun all(): List<NodeTypeDefinition> = definitions.values.toList() + functionCards.values
        .sortedWith(compareBy<FunctionCardDefinition> { it.path }.thenBy { it.qualifiedName })
        .map(::callDefinition)
    fun creatable(): List<NodeTypeDefinition> = all().filterNot {
        it.id.value in setOf("function.definition", "function.external", "function.input", "function.output", "card.script", "card.group", "flow.condition", "flow.loop", "raw.section")
    }
    fun card(id: java.util.UUID): FunctionCardDefinition? = functionCards[id]
    fun card(node: Node): FunctionCardDefinition? = node.type.value.takeIf { it.startsWith(FUNCTION_PREFIX) }
        ?.removePrefix(FUNCTION_PREFIX)?.let { runCatching { java.util.UUID.fromString(it) }.getOrNull() }?.let(::card)

    private fun functionDefinition(node: Node): NodeTypeDefinition? {
        card(node)?.let { return callDefinition(it) }
        if (node.type.value == "function.definition") {
            val id = node.params["functionId"]?.toString()?.let { runCatching { java.util.UUID.fromString(it) }.getOrNull() }
            val card = id?.let(::card) ?: return get(node.type)
            return NodeTypeDefinition(node.type, "${card.displayName} · ${card.symbol}", "Projektfunktionen / ${module(card.path)}",
                listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), "",
                "Funktionsdefinition in ${card.path}; für Datenanschlüsse eine Aufrufinstanz aus der Palette verwenden")
        }
        if (node.type.value in setOf("function.input", "function.output")) {
            val id = node.params["functionId"]?.toString()?.let { runCatching { java.util.UUID.fromString(it) }.getOrNull() }
            val card = id?.let(::card)
            val input = node.type.value == "function.input"
            val sockets = if (input) card?.parameters.orEmpty() else card?.returns.orEmpty()
            val pins = buildList {
                add(exec(if (input) "next" else "in", if (input) PinDirection.OUTPUT else PinDirection.INPUT))
                sockets.forEach { socket -> add(DataPin(socket.id, socket.displayName,
                    if (input) PinDirection.OUTPUT else PinDirection.INPUT, socket.dataType)) }
                if (card == null && input) node.params.filterKeys { it.startsWith("name.") }.forEach { (key, value) ->
                    add(DataPin(key.removePrefix("name."), value.toString(), PinDirection.OUTPUT, DataType.ANY))
                }
            }
            return NodeTypeDefinition(node.type, if (input) "Karteneingang" else "Kartenausgang", "Kartengrenzen", pins, "")
        }
        if (node.type.value == "function.return") {
            val count = LuaGraphParser.splitArguments(node.params["rawValues"]?.toString().orEmpty()).size
            return NodeTypeDefinition(node.type, "Rückgabe", "Lua", buildList {
                add(exec("in", PinDirection.INPUT)); add(exec("next", PinDirection.OUTPUT))
                repeat(count) { add(DataPin("value.$it", "Ergebnis ${it + 1}", PinDirection.INPUT, DataType.ANY)) }
            }, "")
        }
        if (node.type.value == "function.external") {
            val symbol = node.params["callSymbol"]?.toString() ?: "unbekannt"
            return NodeTypeDefinition(node.type, "Externer Aufruf · $symbol", "Lua",
                buildList {
                    add(exec("in", PinDirection.INPUT))
                    val count = LuaGraphParser.splitArguments(node.params["rawArguments"]?.toString().orEmpty()).size
                    repeat(count) { add(DataPin("arg.$it", "Argument ${it + 1}", PinDirection.INPUT, DataType.ANY)) }
                    add(data("result", PinDirection.OUTPUT, DataType.ANY))
                    val resultCount = maxOf((node.params["returnCount"] as? Number)?.toInt() ?: 1,
                        node.params.keys.mapNotNull { it.removePrefix("result.").toIntOrNull()?.plus(1) }.maxOrNull() ?: 1).coerceIn(1, GraphValidator.MAX_PARAMS_PER_NODE)
                    for (index in 1 until resultCount) add(DataPin("result.$index", "Ergebnis ${index + 1}", PinDirection.OUTPUT, DataType.ANY))
                    add(exec("next", PinDirection.OUTPUT))
                }, "")
        }
        return null
    }

    private fun flowDefinition(node: Node): NodeTypeDefinition? {
        val prefix = when (node.type.value) {
            "flow.condition" -> "Bedingung"
            "flow.loop" -> "Schleife"
            "raw.section" -> "Raw Lua"
            "card.script" -> "Skriptkarte"
            "card.group" -> "Kartengruppe"
            else -> return null
        }
        val label = node.params["label"]?.toString()?.replace('\n', ' ')?.take(90).orEmpty()
        return NodeTypeDefinition(node.type, if (label.isBlank()) prefix else "$prefix · $label", "Lua-Ablauf",
            buildList {
                add(exec("in", PinDirection.INPUT)); add(exec("next", PinDirection.OUTPUT))
                repeat((node.params["branchCount"] as? Number)?.toInt()?.coerceIn(0, GraphValidator.MAX_NODES) ?: 0) {
                    add(ExecPin("body.$it", if (it == 0) "Ablauf" else "Zweig ${it + 1}", PinDirection.OUTPUT))
                }
            }, "")
    }

    private fun callDefinition(card: FunctionCardDefinition) = NodeTypeDefinition(
        NodeTypeId("$FUNCTION_PREFIX${card.id}"), "${card.displayName} · ${card.symbol}",
        "Projektfunktionen / ${module(card.path)}", functionPins(card), "", "Aufruf von ${card.qualifiedName}",
        mapOf("functionId" to card.id),
    )

    private fun functionPins(card: FunctionCardDefinition): List<Pin> = buildList {
        add(exec("in", PinDirection.INPUT))
        card.events.filter { it.enabled && it.direction == PinDirection.INPUT }.forEach {
            add(ExecPin(it.id, it.displayName, PinDirection.INPUT, FlowKind.EVENT))
        }
        card.parameters.forEach { add(DataPin(it.id, it.displayName, PinDirection.INPUT, it.dataType)) }
        card.returns.forEach { add(DataPin(it.id, it.displayName, PinDirection.OUTPUT, it.dataType)) }
        card.events.filter { it.enabled && it.direction == PinDirection.OUTPUT }.forEach {
            add(ExecPin(it.id, it.displayName, PinDirection.OUTPUT, FlowKind.EVENT))
        }
        add(exec("next", PinDirection.OUTPUT))
    }

    private fun module(path: String) = path.removeSuffix(".lua").substringAfterLast('/').ifBlank { path }

    companion object {
        private fun exec(id: String, direction: PinDirection) = ExecPin(id, when (id) { "in" -> "Eingang"; "next" -> "Weiter"; "then" -> "Wenn wahr"; "else" -> "Sonst"; "body" -> "Durchlauf"; else -> id }, direction)
        private fun data(id: String, direction: PinDirection, type: DataType) = DataPin(id, when (id) { "value" -> "Wert"; "condition" -> "Bedingung"; "left" -> "Links"; "right" -> "Rechts"; "result" -> "Ergebnis"; "handle" -> "Gerät"; "side" -> "Seite"; "nickname" -> "Spitzname"; else -> id }, direction, type)
        private fun definition(id: String, title: String, category: String, pins: List<Pin>, template: String, defaults: Map<String, Any> = emptyMap()) =
            NodeTypeDefinition(NodeTypeId(id), title, category, pins, template, defaultParams = defaults)

        fun builtins(): List<NodeTypeDefinition> = listOf(
            definition("control.start", "Start", "Ablauf", listOf(exec("next", PinDirection.OUTPUT)), "{{next}}"),
            definition("control.if", "Wenn / Sonst", "Ablauf", listOf(exec("in", PinDirection.INPUT), data("condition", PinDirection.INPUT, DataType.BOOLEAN), exec("then", PinDirection.OUTPUT), exec("else", PinDirection.OUTPUT), exec("next", PinDirection.OUTPUT)), "if {{condition}} then\n{{then}}\nelse\n{{else}}\nend", mapOf("condition" to false)),
            definition("control.while", "Solange", "Ablauf", listOf(exec("in", PinDirection.INPUT), data("condition", PinDirection.INPUT, DataType.BOOLEAN), exec("body", PinDirection.OUTPUT), exec("next", PinDirection.OUTPUT)), "while {{condition}} do\n{{body}}\nend\n{{next}}", mapOf("condition" to false)),
            definition("variable.get", "Variable lesen", "Variablen", listOf(data("value", PinDirection.OUTPUT, DataType.ANY)), "{{name}}", mapOf("name" to "value")),
            definition("variable.set", "Variable setzen", "Variablen", listOf(exec("in", PinDirection.INPUT), data("value", PinDirection.INPUT, DataType.ANY), exec("next", PinDirection.OUTPUT)), "{{name}} = {{value}}\n{{next}}", mapOf("name" to "value", "value" to 0.0, "local" to false)),
            definition("literal.number", "Zahl", "Werte", listOf(data("value", PinDirection.OUTPUT, DataType.NUMBER)), "{{value}}", mapOf("value" to 0.0)),
            definition("literal.string", "Text", "Werte", listOf(data("value", PinDirection.OUTPUT, DataType.STRING)), "{{value}}", mapOf("value" to "")),
            definition("literal.boolean", "Wahrheitswert", "Werte", listOf(data("value", PinDirection.OUTPUT, DataType.BOOLEAN)), "{{value}}", mapOf("value" to false)),
            definition("operator.binary", "Lua-Operator", "Logik", listOf(data("left", PinDirection.INPUT, DataType.ANY), data("right", PinDirection.INPUT, DataType.ANY), data("result", PinDirection.OUTPUT, DataType.ANY)), "({{left}} {{operator}} {{right}})", mapOf("operator" to "+", "left" to 0.0, "right" to 0.0)),
            definition("function.call", "Lua-Funktion aufrufen", "Lua", listOf(exec("in", PinDirection.INPUT), data("result", PinDirection.OUTPUT, DataType.ANY), exec("next", PinDirection.OUTPUT)), "{{function}}({{arguments}})\n{{next}}", mapOf("function" to "print", "rawArguments" to "")),
            definition("function.definition", "Lua-Funktion", "Projektfunktionen", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), ""),
            definition("function.input", "Karteneingang", "Kartengrenzen", listOf(exec("next", PinDirection.OUTPUT)), ""),
            definition("function.output", "Kartenausgang", "Kartengrenzen", listOf(exec("in", PinDirection.INPUT)), ""),
            definition("function.return", "Rückgabe", "Lua", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), ""),
            definition("card.script", "Skriptkarte", "Projekt", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), ""),
            definition("card.group", "Kartengruppe", "Projekt", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), ""),
            definition("function.external", "Externer Aufruf", "Lua", listOf(exec("in", PinDirection.INPUT), data("result", PinDirection.OUTPUT, DataType.ANY), exec("next", PinDirection.OUTPUT)), ""),
            definition("flow.condition", "Bedingung", "Lua-Ablauf", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), ""),
            definition("flow.loop", "Schleife", "Lua-Ablauf", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), ""),
            definition("raw.section", "Raw Lua", "Lua-Ablauf", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), ""),
            definition("raw.lua", "Lua-Code", "Lua", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), "{{code}}\n{{next}}", mapOf("code" to "")),
            definition("peripheral.wrap", "Gerät verbinden", "Peripherie", listOf(data("side", PinDirection.INPUT, DataType.STRING), data("handle", PinDirection.OUTPUT, DataType.PERIPHERAL_HANDLE)), "peripheral.wrap({{side}})", mapOf("side" to "back")),
            definition("peripheral.wrap_nickname", "Gerät per Spitzname", "Peripherie", listOf(data("nickname", PinDirection.INPUT, DataType.STRING), data("handle", PinDirection.OUTPUT, DataType.PERIPHERAL_HANDLE)), "peripheral.wrap(require(\"ccvisual.peripherals\").resolveNickname({{nickname}}))", mapOf("nickname" to "")).copy(
                documentation = "Verbindet ein erreichbares Gerät über seinen eindeutigen TeutonLib-Spitznamen. CCVisual und TeutonLib müssen auf dem ausführenden CC-Computer verfügbar sein; unbekannte oder mehrfach vergebene Spitznamen erzeugen einen Lua-Fehler."),
            definition("snippet.call", "Baustein aufrufen", "Bausteine", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), "{{snippet}}({{arguments}})\n{{next}}", mapOf("name" to "snippet")),
        ) + MathNodes.definitions() + StandardNodes.definitions() + CopycatNodes.definitions()

        private const val FUNCTION_PREFIX = "function.card."
    }
}
