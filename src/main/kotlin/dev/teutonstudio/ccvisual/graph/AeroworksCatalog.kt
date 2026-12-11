package dev.teutonstudio.ccvisual.graph

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import dev.teutonstudio.ccvisual.runtime.ProjectBundle.Companion.luaString
import java.io.Reader
import java.nio.file.Files
import net.neoforged.fml.ModList

/** Optional, published Lua contract. Neither compiler loads any Aeroworks classes. */
class AeroworksCatalog private constructor(
    private val contexts: Map<String, Context>,
    private val functions: Map<String, Function>,
    val displayHandlers: List<String>,
) {
    internal data class Field(val name: String, val type: String, val optional: Boolean, val default: JsonElement?)
    private data class Context(val id: String, val name: String, val availability: String, val receiver: String, val api: String, val global: String?)
    internal data class Function(
        val id: String, val context: String?, val method: String, val arguments: List<Field>,
        val returns: List<Field>, val effect: Boolean, val mod: String?, val availability: String? = null,
    ) {
        val sequenced get() = effect || returns.size != 1
    }
    private data class Manifest(
        val schema: Int, val mod: String, val version: String, val contexts: List<Context>,
        val functions: List<Function>, val events: List<Event>, val displayHandlers: List<String>,
    )
    private data class Event(val id: String, val returns: List<Field>)

    internal fun function(id: String) = functions[id]
    internal fun invokesHandle(function: Function) = contexts[function.context]?.receiver == "handle"
    internal fun invokesPeripheral(function: Function) = contexts[function.context]?.receiver == "peripheral"

    internal fun problems(node: Node, connected: Set<String>): List<String> {
        val function = function(node.type.value.removePrefix(PREFIX)) ?: return emptyList()
        return buildList {
            if (invokesHandle(function) && "handle" !in connected) add("Handle verbinden")
            if (invokesPeripheral(function) && "address" !in connected && (node.params["address"] as? String).isNullOrBlank()) {
                add("Peripheral-Adresse verbinden oder eintragen")
            }
            function.arguments.forEachIndexed { index, field ->
                val key = "arg.$index"
                val value = node.params[key] ?: field.default
                if (key !in connected && !(field.optional && (value == null || value == ""))) {
                    runCatching { literal(value, field.type) }.onFailure { add("${field.name}: ${it.message}") }
                }
            }
        }
    }

    internal fun call(function: Function, global: Boolean, receiver: () -> String, argument: (Int, Field) -> String?): String {
        if (function.context == null) return "select(2, os.pullEvent(${luaString(function.method)}))"
        val context = contexts.getValue(function.context)
        val args = function.arguments.mapIndexed(argument).dropLastWhile { it == null }.map { it ?: "nil" }
        val method = luaString(function.method)
        if (context.receiver == "peripheral") return "peripheral.call(${(listOf(receiver(), method) + args).joinToString(", ")})"
        val target = when {
            context.receiver == "handle" -> "(assert(${receiver()}, \"CC-Aeroworks handle missing\"))"
            global && context.global != null -> "_G[${luaString(context.global)}]"
            context.receiver == "global" -> "_G[${luaString(context.api)}]"
            else -> "require(${luaString(context.api)})"
        }
        return "$target[$method](${args.joinToString(", ")})"
    }

    internal val definitions: List<NodeTypeDefinition> by lazy {
        if (functions.isEmpty()) return@lazy emptyList()
        functions.values.map { function ->
            val context = contexts[function.context]
            val id = NodeTypeId(PREFIX + function.id)
            val arguments = function.arguments.mapIndexed { index, field ->
                data("arg.$index", field.name + if (field.optional) " (optional)" else "", PinDirection.INPUT, field.type)
            }
            val receiver = when (context?.receiver) {
                "peripheral" -> listOf(data("address", "Peripheral-Adresse", PinDirection.INPUT, "string"))
                "handle" -> listOf(data("handle", "Handle", PinDirection.INPUT, context.api))
                else -> emptyList()
            }
            val results = function.returns.mapIndexed { index, field -> data("result.$index", field.name, PinDirection.OUTPUT, field.type) }
            val flow = if (function.sequenced) listOf(ExecPin("in", "Ausführen", PinDirection.INPUT), ExecPin("next", "Weiter", PinDirection.OUTPUT)) else emptyList()
            val title = listOfNotNull(context?.name, function.method).joinToString(" · ") + if (id.value.endsWith(".2")) function.arguments.joinToString(", ", " (", ")") { it.name } else ""
            val defaults = buildMap {
                if (context?.global != null) put("global", false)
                function.arguments.forEachIndexed { index, field ->
                    field.default?.asString?.let { put("arg.$index", it) }
                }
            }
            val details = listOfNotNull(
                context?.availability,
                function.mod?.let { "Benötigt $it" },
                function.availability,
                function.arguments.joinToString(", ") { "${it.name}: ${it.type}" }.takeIf(String::isNotBlank),
                function.returns.joinToString(", ") { "${it.name}: ${it.type}" }.takeIf(String::isNotBlank),
            ).joinToString(" · ")
            NodeTypeDefinition(id, title, "CC-Aeroworks / ${context?.name ?: "Ereignisse"}", flow + receiver + arguments + results, "", details, defaults)
        } + NodeTypeDefinition(
            NodeTypeId(HANDLER), "Gebundener Display-Handler", "CC-Aeroworks / Display",
            listOf(data("event", "Display-Ereignis", PinDirection.OUTPUT, "table")) +
                displayHandlers.map { ExecPin(it, it, PinDirection.OUTPUT) },
            "", "Als Lua-Datei exportieren und an eine Anzeige binden.",
        )
    }

    companion object {
        internal const val PREFIX = "aeroworks."
        internal const val HANDLER = "aeroworks.display_handler"
        internal const val VERSION = "1.6.0"
        internal const val REQUIREMENT = "cc_aeroworks@$VERSION"
        private val empty = AeroworksCatalog(emptyMap(), emptyMap(), emptyList())

        internal val installed: AeroworksCatalog by lazy {
            val file = ModList.get()?.getModFileById("cc_aeroworks")?.file ?: return@lazy empty
            val resource = file.findResource("assets", "cc_aeroworks", "ccvisual.api.json")
            if (!Files.isRegularFile(resource)) return@lazy empty
            runCatching { Files.newBufferedReader(resource).use(::read) }.getOrElse { problem ->
                org.slf4j.LoggerFactory.getLogger(AeroworksCatalog::class.java).warn("CC-Aeroworks Lua catalog is unavailable", problem)
                empty
            }
        }

        internal fun read(reader: Reader): AeroworksCatalog {
            val manifest = Gson().fromJson(reader, Manifest::class.java)
            require(manifest.mod == "cc_aeroworks" && manifest.version == VERSION && manifest.schema == 2) { "CC-Aeroworks-$VERSION-Katalog erwartet" }
            val contexts = manifest.contexts.associateBy(Context::id)
            val entries = manifest.functions + manifest.events.map { Function("event.${it.id}", null, it.id, emptyList(), it.returns, true, null) }
            return AeroworksCatalog(contexts, entries.associateBy(Function::id), manifest.displayHandlers)
        }

        internal fun valueType(value: String): Set<DataType> {
            var depth = 0
            var start = 0
            val parts = mutableListOf<String>()
            value.forEachIndexed { index, char ->
                when (char) {
                    '<' -> depth++
                    '>' -> depth--
                    '|' -> if (depth == 0) { parts.add(value.substring(start, index)); start = index + 1 }
                }
            }
            parts.add(value.substring(start))
            return parts.mapTo(linkedSetOf()) { type ->
                when {
                    type.startsWith("table") || type.endsWith("[]") -> DataType.TABLE
                    type.startsWith("integer") -> DataType.INTEGER
                    type.startsWith("number") -> DataType.NUMBER
                    type == "string" -> DataType.STRING
                    type == "boolean" -> DataType.BOOLEAN
                    type == "nil" -> DataType.NIL
                    type == "handle" || type.endsWith("Handle") || type == "ControlDesk" -> DataType.PERIPHERAL_HANDLE
                    else -> DataType.ANY
                }
            }
        }

        private fun data(id: String, name: String, direction: PinDirection, type: String): DataPin {
            val values = valueType(type)
            return DataPin(id, name, direction, (values - DataType.NIL).singleOrNull() ?: values.singleOrNull() ?: DataType.ANY, luaTypes = values)
        }

        internal fun literal(value: Any?, type: String): String {
            if (value == null) {
                require(DataType.NIL in valueType(type) || type == "any") { "Lua-Wert für $type fehlt" }
                return "nil"
            }
            val types = valueType(type)
            val element = if (value is JsonElement) value else if (value is String && DataType.TABLE in types && DataType.STRING !in types)
                JsonParser.parseString(value) else Gson().toJsonTree(value)
            return literalJson(element, types)
        }

        private fun literalJson(value: JsonElement, types: Set<DataType>): String {
            val any = DataType.ANY in types
            return when {
                value.isJsonNull && (any || DataType.NIL in types) -> "nil"
                value.isJsonArray && (any || DataType.TABLE in types) ->
                    value.asJsonArray.joinToString(", ", "{", "}") { literalJson(it, setOf(DataType.ANY)) }
                value.isJsonObject && (any || DataType.TABLE in types) ->
                    value.asJsonObject.entrySet().joinToString(", ", "{", "}") { (key, item) -> "[${luaString(key)}]=${literalJson(item, setOf(DataType.ANY))}" }
                value.isJsonPrimitive -> {
                    val item = value.asJsonPrimitive
                    when {
                        item.isString && (any || DataType.STRING in types) -> luaString(item.asString)
                        item.isBoolean && (any || DataType.BOOLEAN in types) -> item.asBoolean.toString()
                        item.isNumber && (any || DataType.NUMBER in types || DataType.INTEGER in types) -> {
                            val number = item.asDouble
                            require(number.isFinite()) { "Endliche Zahl erwartet" }
                            if (!any && DataType.NUMBER !in types) {
                                require(number in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble() && number % 1 == 0.0) { "Ganzzahl erwartet" }
                                number.toInt().toString()
                            } else item.asString
                        }
                        else -> error("Inkompatibler Lua-Festwert")
                    }
                }
                else -> error("Inkompatibler Lua-Festwert")
            }
        }
    }
}
