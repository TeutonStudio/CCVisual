package dev.teutonstudio.ccvisual.graph

data class NodeTypeDefinition(
    val id: NodeTypeId,
    val title: String,
    val category: String,
    val pins: List<Pin>,
    val codegenTemplate: String,
    val documentation: String = "",
)

class NodeTypeRegistry(definitions: Iterable<NodeTypeDefinition> = builtins()) {
    private val definitions = linkedMapOf<NodeTypeId, NodeTypeDefinition>()

    init { definitions.forEach(::register) }

    fun register(definition: NodeTypeDefinition): NodeTypeDefinition {
        require(this.definitions.putIfAbsent(definition.id, definition) == null) {
            "Node type ${definition.id} is already registered"
        }
        return definition
    }

    fun upsert(definition: NodeTypeDefinition) { definitions[definition.id] = definition }
    operator fun get(id: NodeTypeId): NodeTypeDefinition? = definitions[id]
    fun all(): List<NodeTypeDefinition> = definitions.values.toList()

    companion object {
        private fun exec(id: String, direction: PinDirection) = ExecPin(id, id.replaceFirstChar(Char::uppercase), direction)
        private fun data(id: String, direction: PinDirection, type: DataType) = DataPin(id, id.replaceFirstChar(Char::uppercase), direction, type)
        private fun definition(id: String, title: String, category: String, pins: List<Pin>, template: String) =
            NodeTypeDefinition(NodeTypeId(id), title, category, pins, template)

        fun builtins(): List<NodeTypeDefinition> = listOf(
            definition("control.start", "Start", "Control Flow", listOf(exec("next", PinDirection.OUTPUT)), "{{next}}"),
            definition("control.if", "If / Else", "Control Flow", listOf(exec("in", PinDirection.INPUT), data("condition", PinDirection.INPUT, DataType.BOOLEAN), exec("then", PinDirection.OUTPUT), exec("else", PinDirection.OUTPUT)), "if {{condition}} then\n{{then}}\nelse\n{{else}}\nend"),
            definition("control.while", "While", "Control Flow", listOf(exec("in", PinDirection.INPUT), data("condition", PinDirection.INPUT, DataType.BOOLEAN), exec("body", PinDirection.OUTPUT), exec("next", PinDirection.OUTPUT)), "while {{condition}} do\n{{body}}\nend\n{{next}}"),
            definition("variable.get", "Get Variable", "Variables", listOf(data("value", PinDirection.OUTPUT, DataType.ANY)), "{{name}}"),
            definition("variable.set", "Set Variable", "Variables", listOf(exec("in", PinDirection.INPUT), data("value", PinDirection.INPUT, DataType.ANY), exec("next", PinDirection.OUTPUT)), "{{name}} = {{value}}\n{{next}}"),
            definition("literal.number", "Number", "Literals", listOf(data("value", PinDirection.OUTPUT, DataType.NUMBER)), "{{value}}"),
            definition("literal.string", "String", "Literals", listOf(data("value", PinDirection.OUTPUT, DataType.STRING)), "{{value}}"),
            definition("literal.boolean", "Boolean", "Literals", listOf(data("value", PinDirection.OUTPUT, DataType.BOOLEAN)), "{{value}}"),
            definition("operator.binary", "Binary Operator", "Operators", listOf(data("left", PinDirection.INPUT, DataType.ANY), data("right", PinDirection.INPUT, DataType.ANY), data("result", PinDirection.OUTPUT, DataType.ANY)), "({{left}} {{operator}} {{right}})"),
            definition("function.call", "Function Call", "Functions", listOf(exec("in", PinDirection.INPUT), data("result", PinDirection.OUTPUT, DataType.ANY), exec("next", PinDirection.OUTPUT)), "{{function}}({{arguments}})\n{{next}}"),
            definition("raw.lua", "Raw Lua", "Lua", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), "{{code}}\n{{next}}"),
            definition("peripheral.wrap", "Wrap Peripheral", "Peripherals", listOf(data("handle", PinDirection.OUTPUT, DataType.PERIPHERAL_HANDLE)), "peripheral.wrap({{side}})"),
            definition("snippet.call", "Snippet", "Snippets", listOf(exec("in", PinDirection.INPUT), exec("next", PinDirection.OUTPUT)), "{{snippet}}({{arguments}})\n{{next}}"),
        )
    }
}

