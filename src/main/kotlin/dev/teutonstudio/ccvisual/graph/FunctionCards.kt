package dev.teutonstudio.ccvisual.graph

import dev.teutonstudio.ccvisual.project.LuaProject
import dev.teutonstudio.ccvisual.project.LuaSource
import dev.teutonstudio.ccvisual.project.ProjectDocument
import dev.teutonstudio.ccvisual.project.ProjectDocuments
import dev.teutonstudio.ccvisual.project.DetachedMetadata
import java.util.UUID
import kotlin.math.max

data class FunctionSocket(
    val id: String,
    val codeName: String,
    val displayName: String,
    val inferredType: DataType = DataType.ANY,
    val typeOverride: DataType? = null,
) {
    val dataType: DataType get() = typeOverride ?: inferredType
}

data class FunctionEvent(
    val id: String,
    val name: String,
    val displayName: String = name,
    val direction: PinDirection,
    val manual: Boolean = false,
    val enabled: Boolean = true,
)

data class FunctionCardDefinition(
    val id: UUID = UUID.randomUUID(),
    val path: String,
    val symbol: String,
    val qualifiedName: String = symbol,
    val displayName: String,
    val parameters: List<FunctionSocket> = emptyList(),
    val returns: List<FunctionSocket> = emptyList(),
    val events: List<FunctionEvent> = emptyList(),
    val graph: NodeGraph = NodeGraph(),
    val sourceKey: String = "",
    val parentId: UUID? = null,
    val bodyStart: Int = -1,
    val bodyEnd: Int = -1,
)

data class FunctionSourceSpan(
    val card: FunctionCardDefinition,
    val start: Int,
    val end: Int,
    val bodyStart: Int,
    val bodyEnd: Int,
)

data class FunctionScanResult(val cards: List<FunctionCardDefinition>, val spans: List<FunctionSourceSpan>)

object FunctionCardNames {
    private val modules = mapOf(
        "control" to "Flugregelung", "io" to "Ein-/Ausgabe", "ui" to "Anzeige",
        "sensors" to "Sensoren", "transmission" to "Transmission", "calibration" to "Kalibrierung",
        "config" to "Konfiguration", "math" to "Mathematik", "channels" to "Kanäle",
        "balance" to "Schwerpunkt", "build" to "Aufbau", "setup" to "Einrichtung",
        "rotors" to "Rotoren", "font" to "Schrift", "heli" to "Helikopter",
    )
    private val actions = mapOf(
        "new" to "erzeugen", "update" to "aktualisieren", "read" to "lesen", "write" to "schreiben",
        "render" to "zeichnen", "draw" to "zeichnen", "validate" to "prüfen", "check" to "prüfen",
        "save" to "speichern", "load" to "laden", "refresh" to "aktualisieren", "output" to "Ausgänge setzen",
        "inputs" to "Eingaben lesen", "sensors" to "Sensoren lesen", "neutral" to "neutralisieren",
        "begin" to "starten", "abort" to "abbrechen", "step" to "Schritt ausführen", "run" to "ausführen",
        "main" to "Hauptschleife", "gpsWorker" to "GPS erfassen", "action" to "Aktion ausführen",
        "fault" to "Fehler behandeln", "disarm" to "deaktivieren", "touch" to "Touch verarbeiten",
        "layout" to "Layout berechnen", "heightRange" to "Höhenbereich berechnen",
    )
    private val sockets = mapOf(
        "self" to "Objekt", "c" to "Konfiguration", "config" to "Konfiguration", "s" to "Sensorzustand",
        "state" to "Zustand", "input" to "Eingaben", "inputs" to "Eingaben", "dt" to "Zeitschritt",
        "target" to "Ziel", "control" to "Steuerung", "event" to "Ereignis", "rows" to "Bildzeilen",
        "width" to "Breite", "height" to "Höhe", "status" to "Status", "command" to "Stellbefehle",
        "value" to "Wert", "name" to "Name", "path" to "Pfad", "message" to "Meldung",
    )

    fun function(path: String, symbol: String): String {
        val module = modules[path.substringAfterLast('/').substringBeforeLast('.')] ?: human(path.substringAfterLast('/').substringBeforeLast('.'))
        val actionKey = symbol.substringAfterLast(':').substringAfterLast('.').substringAfterLast("::")
        val action = actions[actionKey] ?: human(actionKey)
        if (actionKey in setOf("output", "inputs", "sensors")) return action
        return if (action.equals(module, true)) module else "$module $action"
    }

    fun socket(name: String): String = sockets[name] ?: human(name)
    private fun human(value: String): String = value.replace('_', ' ').replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .trim().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

object GraphAutoLayout {
    fun arrange(graph: NodeGraph, horizontalGap: Double = 300.0, verticalGap: Double = 200.0): NodeGraph {
        if (graph.nodes.isEmpty()) return graph
        val ids = graph.nodes.map(Node::id).toSet()
        val edges = (graph.execConnections.map { it.from.nodeId to it.to.nodeId } +
            graph.dataConnections.map { it.from.nodeId to it.to.nodeId }).filter { it.first in ids && it.second in ids }
        val incoming = edges.groupBy({ it.second }, { it.first })
        val outgoing = edges.groupBy({ it.first }, { it.second })
        val indegree = graph.nodes.associate { it.id to incoming[it.id].orEmpty().distinct().size }.toMutableMap()
        val ready = ArrayDeque(graph.nodes.filter { indegree.getValue(it.id) == 0 }.sortedBy { it.position.y }.map { it.id })
        val rank = mutableMapOf<UUID, Int>()
        while (ready.isNotEmpty()) {
            val id = ready.removeFirst()
            val current = rank[id] ?: 0
            outgoing[id].orEmpty().distinct().forEach { next ->
                rank[next] = max(rank[next] ?: 0, current + 1)
                indegree[next] = indegree.getValue(next) - 1
                if (indegree[next] == 0) ready.addLast(next)
            }
        }
        graph.nodes.forEachIndexed { index, node -> rank.putIfAbsent(node.id, index) }
        val lanes = mutableMapOf<Int, Int>()
        return graph.copy(nodes = graph.nodes.map { node ->
            val column = rank.getValue(node.id)
            val lane = lanes.getOrDefault(column, 0).also { lanes[column] = it + 1 }
            node.copy(position = Vec2(35.0 + column * horizontalGap, 30.0 + lane * verticalGap))
        })
    }
}

object LuaFunctionCards {
    private data class Draft(
        val start: Int, val end: Int, val bodyStart: Int, val bodyEnd: Int,
        val symbol: String, val parameters: List<String>, val sourceKey: String,
        var parent: Draft? = null, var id: UUID = UUID.randomUUID(),
    )

    fun scan(documentId: UUID, path: String, source: String, old: List<FunctionCardDefinition> = emptyList()): FunctionScanResult {
        if (LuaSource.syntaxError(source, path) != null) return FunctionScanResult(old, emptyList())
        val tokens = LuaSource.tokens(source).filterNot { it.trivia }
        val drafts = mutableListOf<Draft>()
        var i = 0
        while (i < tokens.size) {
            if (tokens[i].text != "function") { i++; continue }
            val parsed = parseHeader(source, tokens, i)
            if (parsed == null) { i++; continue }
            val endIndex = matchingEnd(tokens, i)
            if (endIndex == null) { i++; continue }
            val end = tokens[endIndex].end
            drafts += Draft(tokens[i].start, end, parsed.bodyStart, tokens[endIndex].start, parsed.symbol, parsed.parameters,
                fingerprint(LuaSource.key(source.substring(tokens[i].start, end))))
            i++
        }
        drafts.forEach { child -> child.parent = drafts.filter { it !== child && it.start < child.start && it.end > child.end }.minByOrNull { it.end - it.start } }
        val oldUnused = old.toMutableList()
        drafts.sortedBy { it.start }.forEach { draft ->
            val parentName = draft.parent?.let { parent -> qualified(parent) }
            val q = if (parentName == null) draft.symbol else "$parentName::${draft.symbol.substringAfterLast(':').substringAfterLast('.')}"
            val byName = oldUnused.filter { it.qualifiedName == q }
            val match = byName.singleOrNull() ?: oldUnused.filter { it.sourceKey == draft.sourceKey }.singleOrNull()
            if (match != null) { draft.id = match.id; oldUnused.remove(match) }
        }
        val byId = old.associateBy { it.id }
        val preliminary = drafts.map { draft ->
            val previous = byId[draft.id]
            val inferredParameters = buildList {
                if (':' in draft.symbol) add("self")
                addAll(draft.parameters.filter { it != "..." })
                if ("..." in draft.parameters) add("...")
            }
            val previousSockets = previous?.parameters.orEmpty().associateBy { it.codeName }
            val parameters = inferredParameters.mapIndexed { index, name -> previousSockets[name] ?: FunctionSocket(
                id = socketId("arg", name, index), codeName = name, displayName = FunctionCardNames.socket(name), inferredType = inferParameter(name),
            ) }
            val text = source.substring(draft.bodyStart, draft.bodyEnd)
            val scopedText = excludeNested(source, draft, drafts)
            val inferredReturns = inferReturns(scopedText)
            val oldReturns = previous?.returns.orEmpty()
            val returns = inferredReturns.mapIndexed { index, type -> oldReturns.getOrNull(index)?.copy(inferredType = type) ?: FunctionSocket(
                id = "return.$index", codeName = if (index == 0) "result" else "result${index + 1}",
                displayName = if (index == 0) "Ergebnis" else "Ergebnis ${index + 1}", inferredType = type,
            ) }
            val detectedEvents = detectEvents(scopedText)
            val oldEvents = previous?.events.orEmpty().associateBy { it.id }
            val events = (detectedEvents.map { detected -> oldEvents[detected.id]?.let { previous ->
                if (previous.manual) previous else previous.copy(name = detected.name, displayName = detected.displayName, direction = detected.direction)
            } ?: detected } +
                previous?.events.orEmpty().filter { it.manual }).distinctBy { it.id }
            FunctionCardDefinition(
                id = draft.id, path = path, symbol = draft.symbol, qualifiedName = qualified(draft),
                displayName = previous?.displayName ?: FunctionCardNames.function(path, draft.symbol),
                parameters = parameters, returns = returns, events = events,
                graph = buildBodyGraph(source, draft, drafts, previous?.graph, old), sourceKey = draft.sourceKey,
                parentId = draft.parent?.id,
                bodyStart = draft.bodyStart, bodyEnd = draft.bodyEnd,
            )
        }
        val cardsById = preliminary.associateBy { it.id }
        val spans = drafts.mapNotNull { draft -> cardsById[draft.id]?.let { FunctionSourceSpan(it, draft.start, draft.end, draft.bodyStart, draft.bodyEnd) } }
        return FunctionScanResult(preliminary, spans)
    }

    /** Project the current body text even while another Lua error prevents a full scan. */
    fun recoverBodies(source: String, cards: List<FunctionCardDefinition>, previous: ProjectDocument? = null): List<FunctionCardDefinition> {
        val tokens = LuaSource.tokens(source).filterNot { it.trivia }
        val drafts = cards.mapNotNull { card ->
            if (card.bodyStart < 0 || card.bodyEnd !in card.bodyStart..source.length) return@mapNotNull null
            val header = tokens.indices.asSequence().filter { tokens[it].text == "function" }.mapNotNull { index ->
                parseHeader(source, tokens, index)?.takeIf { it.bodyStart == card.bodyStart }?.let { index to it }
            }.firstOrNull() ?: return@mapNotNull null
            val end = tokens.firstOrNull { it.start == card.bodyEnd && it.text == "end" }?.end ?: return@mapNotNull null
            Draft(tokens[header.first].start, end, card.bodyStart, card.bodyEnd,
                header.second.symbol, header.second.parameters, card.sourceKey, id = card.id)
        }
        val byId = drafts.associateBy { it.id }
        val oldById = cards.associateBy { it.id }
        drafts.forEach { it.parent = oldById[it.id]?.parentId?.let(byId::get) }
        val previousRanges = if (previous != null && previous.functionCards.any { it.bodyStart < 0 } &&
            LuaSource.syntaxError(previous.source, previous.path) == null)
            scan(previous.id, previous.path, previous.source, previous.functionCards).cards.associateBy { it.id }
        else previous?.functionCards.orEmpty().associateBy { it.id }
        return cards.map { card -> byId[card.id]?.let { draft ->
            val before = previousRanges[card.id]
            val unchanged = previous != null && before != null && before.bodyStart >= 0 && before.bodyEnd in before.bodyStart..previous.source.length &&
                previous.source.substring(before.bodyStart, before.bodyEnd) == source.substring(card.bodyStart, card.bodyEnd)
            if (unchanged) card else card.copy(graph = buildBodyGraph(source, draft, drafts, card.graph, cards))
        } ?: card }
    }

    fun functionSource(document: ProjectDocument, cardId: UUID): String? =
        scan(document.id, document.path, document.source, document.functionCards).spans.find { it.card.id == cardId }
            ?.let { document.source.substring(it.start, it.end) }

    fun replaceFunction(document: ProjectDocument, cardId: UUID, replacement: String): String {
        val span = scan(document.id, document.path, document.source, document.functionCards).spans.find { it.card.id == cardId }
            ?: error("Funktionsquelle nicht mehr gefunden")
        val source = document.source.substring(0, span.start) + replacement + document.source.substring(span.end)
        require(LuaSource.syntaxError(source, document.path) == null) { "Ungültiger Lua-Funktionscode" }
        return source
    }

    private data class Header(val symbol: String, val parameters: List<String>, val bodyStart: Int)

    private fun parseHeader(source: String, tokens: List<LuaSource.Token>, functionIndex: Int): Header? {
        var cursor = functionIndex + 1
        var symbol: String? = null
        if (tokens.getOrNull(cursor)?.text == "(") {
            val eq = tokens.getOrNull(functionIndex - 1)?.text == "="
            val name = tokens.getOrNull(functionIndex - 2)?.text
            val tableDepth = tokens.take(functionIndex).fold(0) { depth, token -> when (token.text) {
                "{" -> depth + 1; "}" -> depth - 1; else -> depth
            } }
            if (eq && tableDepth == 0 && name?.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) == true) symbol = name
        } else {
            val parts = mutableListOf<String>()
            while (cursor < tokens.size && tokens[cursor].text != "(") {
                val token = tokens[cursor].text
                if (!(token.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) || token == "." || token == ":")) return null
                parts += token; cursor++
            }
            symbol = parts.joinToString("")
        }
        if (symbol.isNullOrBlank()) symbol = "anonymous_${tokens.take(functionIndex + 1).count { it.text == "function" }}"
        if (tokens.getOrNull(cursor)?.text != "(") return null
        val close = matching(tokens, cursor, "(", ")") ?: return null
        val parameters = split(tokens.subList(cursor + 1, close)).map { it.joinToString("") { token -> token.text }.trim() }.filter(String::isNotBlank)
        return Header(symbol, parameters, tokens[close].end)
    }

    private fun matchingEnd(tokens: List<LuaSource.Token>, start: Int): Int? {
        val stack = mutableListOf("function")
        var pendingDo = 0
        for (i in start + 1 until tokens.size) when (tokens[i].text) {
            "function", "if", "repeat" -> stack += tokens[i].text
            "while", "for" -> { stack += tokens[i].text; pendingDo++ }
            "do" -> if (pendingDo > 0) pendingDo-- else stack += "do"
            "end" -> if (stack.isNotEmpty()) { stack.removeAt(stack.lastIndex); if (stack.isEmpty()) return i }
            "until" -> if (stack.lastOrNull() == "repeat") { stack.removeAt(stack.lastIndex); if (stack.isEmpty()) return i }
        }
        return null
    }

    private fun matching(tokens: List<LuaSource.Token>, start: Int, open: String, close: String): Int? {
        var depth = 0
        for (i in start until tokens.size) {
            if (tokens[i].text == open) depth++
            if (tokens[i].text == close) {
                depth--
                if (depth == 0) return i
            }
        }
        return null
    }

    private fun split(tokens: List<LuaSource.Token>): List<List<LuaSource.Token>> {
        if (tokens.isEmpty()) return emptyList()
        val result = mutableListOf<MutableList<LuaSource.Token>>(mutableListOf())
        var depth = 0
        tokens.forEach { token ->
            when (token.text) { "(", "[", "{" -> depth++; ")", "]", "}" -> depth-- }
            if (token.text == "," && depth == 0) result.add(mutableListOf()) else result.last().add(token)
        }
        return result
    }

    private fun qualified(draft: Draft): String = draft.parent?.let { "${qualified(it)}::${draft.symbol.substringAfterLast(':').substringAfterLast('.')}" } ?: draft.symbol
    private fun socketId(prefix: String, name: String, index: Int) = "$prefix.${name.replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { index.toString() }}"
    private fun inferParameter(name: String): DataType = when (name.lowercase()) {
        "dt", "width", "height", "value", "level", "heading", "minimum", "maximum", "x", "y", "z" -> DataType.NUMBER
        "name", "path", "message", "status", "kind" -> DataType.STRING
        "enabled", "force", "inverse", "solid", "dry" -> DataType.BOOLEAN
        "q", "position", "target", "direction", "velocity", "forward", "right" -> DataType.VECTOR
        "device", "peripheral", "handle" -> DataType.PERIPHERAL_HANDLE
        "..." -> DataType.ANY
        else -> DataType.ANY
    }

    private fun excludeNested(source: String, draft: Draft, all: List<Draft>): String {
        val body = StringBuilder(source.substring(draft.bodyStart, draft.bodyEnd))
        all.filter { it.parent === draft }.forEach { child ->
            for (index in child.start until child.end) {
                val relative = index - draft.bodyStart
                if (body[relative] != '\n' && body[relative] != '\r') body.setCharAt(relative, ' ')
            }
        }
        return body.toString()
    }

    private fun inferReturns(body: String): List<DataType> {
        val tokens = LuaSource.tokens(body).filterNot { it.trivia }
        val results = mutableListOf<List<DataType>>()
        tokens.forEachIndexed { index, token ->
            if (token.text != "return") return@forEachIndexed
            val row = mutableListOf<LuaSource.Token>()
            var depth = 0
            for (i in index + 1 until tokens.size) {
                val t = tokens[i]
                if (depth == 0 && t.start > token.end && '\n' in body.substring(token.end, t.start)) break
                when (t.text) { "(", "[", "{" -> depth++; ")", "]", "}" -> depth-- }
                if (depth == 0 && t.text in setOf("end", "else", "elseif", "until")) break
                row += t
            }
            if (row.isNotEmpty()) results += split(row).map(::inferExpression)
        }
        val count = results.maxOfOrNull(List<DataType>::size) ?: return emptyList()
        return List(count) { index -> results.mapNotNull { it.getOrNull(index) }.distinct().singleOrNull() ?: DataType.ANY }
    }

    private fun inferExpression(tokens: List<LuaSource.Token>): DataType {
        val first = tokens.firstOrNull()?.text ?: return DataType.NIL
        val joined = tokens.joinToString("") { it.text }
        return when {
            first == "nil" -> DataType.NIL
            first == "true" || first == "false" -> DataType.BOOLEAN
            first.startsWith("\"") || first.startsWith("'") || first.startsWith("[") -> DataType.STRING
            first == "{" -> DataType.TABLE
            first.toDoubleOrNull() != null -> DataType.NUMBER
            joined.startsWith("m.v(") || joined.contains("vector(") -> DataType.VECTOR
            joined.startsWith("peripheral.wrap(") -> DataType.PERIPHERAL_HANDLE
            else -> DataType.ANY
        }
    }

    private fun detectEvents(body: String): List<FunctionEvent> {
        val result = mutableListOf<FunctionEvent>()
        val pattern = Regex("os\\.(pullEventRaw|pullEvent|queueEvent)\\s*\\(\\s*(?:(['\"])([^'\"]+)\\2)?")
        pattern.findAll(body).forEach { match ->
            val output = match.groupValues[1] == "queueEvent"
            val name = match.groupValues[3].ifBlank { if (output) "Ereignis" else "Beliebiges Ereignis" }
            val direction = if (output) PinDirection.OUTPUT else PinDirection.INPUT
            result += FunctionEvent("event.${if (output) "out" else "in"}.${safe(name)}", name, name, direction)
        }
        return result.distinctBy { it.id }
    }

    /** Generate a complete function body, including its explicit card boundary nodes. */
    fun generateBody(card: FunctionCardDefinition, graph: NodeGraph = card.graph,
        registry: NodeTypeRegistry = NodeTypeRegistry(functionCards = listOf(card))): String =
        LuaCodeGenerator(registry).generate(graph)

    /** Replace only the lexical body. Local declarations, assignments and captured scopes remain intact. */
    fun replaceBody(document: ProjectDocument, cardId: UUID, graph: NodeGraph,
        registry: NodeTypeRegistry = NodeTypeRegistry(functionCards = document.functionCards)): String {
        val scanned = scan(document.id, document.path, document.source, document.functionCards).spans.find { it.card.id == cardId }
        val card = document.functionCards.single { it.id == cardId }
        val start = scanned?.bodyStart ?: card.bodyStart
        val end = scanned?.bodyEnd ?: card.bodyEnd
        require(start >= 0 && end >= start && end <= document.source.length) { "Funktionsquelle nicht mehr gefunden" }
        val generated = generateBody(card, graph, registry)
        val body = if (generated.isNotEmpty() && !generated.last().isWhitespace()) generated + "\n" else generated
        return document.source.replaceRange(start, end, body)
    }

    private fun buildBodyGraph(source: String, draft: Draft, all: List<Draft>, old: NodeGraph?, oldCards: List<FunctionCardDefinition>): NodeGraph {
        val body = source.substring(draft.bodyStart, draft.bodyEnd)
        val parsed = LuaGraphParser().parse(body)
        val nested = all.filter { it.parent === draft }
        val occurrences = mutableMapOf<String, Int>()
        val additional = mutableListOf<Node>()
        val templateEdges = mutableListOf<ExecEdge>()
        val statements = parsed.nodes.map { node ->
            val text = node.params[LuaNodeSource.SOURCE]?.toString()
            val offset = (node.params["sourceOffset"] as? Number)?.toInt()?.plus(draft.bodyStart)
            val children = if (text == null || offset == null) emptyList() else nested.filter {
                it.start >= offset && it.end <= offset + text.length
            }.sortedBy { it.start }
            val converted = if (children.isNotEmpty()) {
                // A declaration, table literal or callback is a source template containing real method nodes.
                val params = linkedMapOf<String, Any>("blockKind" to "template", "branchCount" to children.size,
                    "label" to (node.params["callSymbol"]?.toString() ?: "Funktionsdefinitionen"))
                var cursor = 0
                children.forEachIndexed { index, child ->
                    val start = child.start - offset!!
                    val end = child.end - offset
                    params["header.$index"] = text!!.substring(cursor, start)
                    val definition = LuaNodeSource.capture(Node(type = NodeTypeId("function.definition"), params = mapOf(
                        "functionId" to child.id, "symbol" to child.symbol, "code" to text.substring(start, end),
                        "sourceKey" to "definition.${child.id}",
                    )), text.substring(start, end))
                    additional += definition
                    templateEdges += ExecEdge(PinRef(node.id, "body.$index"), PinRef(definition.id, "in"))
                    cursor = end
                }
                params["footer"] = text!!.substring(cursor)
                node.copy(type = NodeTypeId("raw.section"), params = params)
            } else node
            val keyBase = converted.params[LuaNodeSource.SOURCE]?.toString()?.let(LuaSource::key)
                ?: converted.params.filterKeys { it != "sourceKey" }.toSortedMap().toString()
            val key = fingerprint(keyBase)
            val occurrence = occurrences.getOrDefault(key, 0).also { occurrences[key] = it + 1 }
            converted.copy(params = converted.params + ("sourceKey" to "$key:$occurrence"))
        }
        val input = Node(id = UUID.nameUUIDFromBytes("${draft.id}:input".toByteArray(Charsets.UTF_8)),
            type = NodeTypeId("function.input"), params = buildMap {
                put("functionId", draft.id); put("sourceKey", "boundary.input")
                (if (':' in draft.symbol) listOf("self") + draft.parameters else draft.parameters).forEachIndexed { index, name ->
                    put("name.${socketId("arg", name, index)}", name)
                }
            })
        val topLevelIncoming = parsed.execConnections.map { it.to.nodeId }.toSet()
        val first = statements.firstOrNull { it.id !in topLevelIncoming }
        val byId = statements.associateBy(Node::id)
        var last = first
        val traversed = mutableSetOf<UUID>()
        while (last != null && traversed.add(last.id)) {
            val current = last
            val next = parsed.execConnections.firstOrNull { it.from == PinRef(current.id, "next") }?.to?.nodeId
            if (next == null) break
            last = byId[next]
        }
        val finalReturn = last?.takeIf { it.type.value == "function.return" }
        val output = if (finalReturn != null) {
            val changed = finalReturn.copy(type = NodeTypeId("function.output"), params = finalReturn.params + mapOf(
                "functionId" to draft.id, "sourceKey" to "boundary.output"))
            LuaNodeSource.capture(changed, finalReturn.params[LuaNodeSource.SOURCE]?.toString().orEmpty())
        } else Node(id = UUID.nameUUIDFromBytes("${draft.id}:output".toByteArray(Charsets.UTF_8)),
            type = NodeTypeId("function.output"), params = mapOf("functionId" to draft.id, "sourceKey" to "boundary.output"))
        val bodyNodes = if (finalReturn != null) statements.map { if (it.id == finalReturn.id) output else it } else statements + output
        val nodes = listOf(input) + bodyNodes + additional
        val edges = (parsed.execConnections + templateEdges).toMutableList()
        edges += ExecEdge(PinRef(input.id, "next"), PinRef(first?.id ?: output.id, "in"))
        if (finalReturn == null && last != null) edges += ExecEdge(PinRef(last.id, "next"), PinRef(output.id, "in"))
        val oldByKey = old?.nodes.orEmpty().groupBy { it.params["sourceKey"] }
        val oldRegistry = NodeTypeRegistry(functionCards = oldCards)
        val generator = LuaCodeGenerator(oldRegistry)
        val oldEmitted = old?.nodes.orEmpty().associate { node -> node.id to runCatching {
            LuaSource.key(generator.generateStatement(node, old!!))
        }.getOrNull() }
        val oldByEmission = old?.nodes.orEmpty().filter { oldEmitted[it.id]?.isNotEmpty() == true }.groupBy { oldEmitted[it.id] }
        val preservedOwners = mutableSetOf<UUID>()
        val reconciled = nodes.map { node ->
            val text = node.params[LuaNodeSource.SOURCE]?.toString()
            val emitted = text?.let(LuaSource::key)
            val previous = oldByKey[node.params["sourceKey"]]?.singleOrNull()
                ?: emitted?.let { oldByEmission[it]?.singleOrNull() }
            if (previous == null) node else {
                val hasInputs = old!!.dataConnections.any { it.to.nodeId == previous.id }
                if (hasInputs && emitted != null && oldEmitted[previous.id] == emitted) {
                    preservedOwners += previous.id
                    LuaNodeSource.capture(previous.copy(params = previous.params + ("sourceKey" to node.params.getValue("sourceKey"))), text)
                } else node.copy(id = previous.id, position = previous.position)
            }
        }
        val remap = nodes.zip(reconciled).associate { (before, after) -> before.id to after.id }
        fun mapped(pin: PinRef) = pin.copy(nodeId = remap[pin.nodeId] ?: pin.nodeId)
        val dependencies = mutableSetOf<UUID>()
        fun retainDependencies(id: UUID) {
            old?.dataConnections.orEmpty().filter { it.to.nodeId == id }.forEach { edge ->
                if (dependencies.add(edge.from.nodeId)) retainDependencies(edge.from.nodeId)
            }
        }
        preservedOwners.forEach(::retainDependencies)
        val known = reconciled.map { it.id }.toSet()
        val extras = old?.nodes.orEmpty().filter { it.id in dependencies && it.id !in known &&
            oldRegistry.resolve(it)?.pins?.none { pin -> pin is ExecPin } == true }
        val retainedIds = (reconciled + extras).map { it.id }.toSet()
        val retainedData = old?.dataConnections.orEmpty().filter {
            it.from.nodeId in retainedIds && it.to.nodeId in retainedIds && (it.to.nodeId in preservedOwners || it.to.nodeId in dependencies)
        }
        val inputNode = reconciled.single { it.type.value == "function.input" }
        val outputNode = reconciled.single { it.type.value == "function.output" }
        val parameterNames = inputNode.params.filterKeys { it.startsWith("name.") }.entries.associate { (key, value) -> value.toString() to key.removePrefix("name.") }
        val priorReturns = oldCards.firstOrNull { it.id == draft.id }?.returns.orEmpty()
        val automaticReturns = LuaGraphParser.splitArguments(outputNode.params["rawValues"]?.toString().orEmpty()).mapIndexedNotNull { index, value ->
            val inputPin = parameterNames[value] ?: return@mapIndexedNotNull null
            val target = PinRef(outputNode.id, priorReturns.getOrNull(index)?.id ?: "return.$index")
            if (retainedData.any { it.to == target }) null else DataEdge(PinRef(inputNode.id, inputPin), target)
        }
        // Parsing owns control structure; unchanged expression subgraphs remain user editable.
        val graph = NodeGraph(reconciled + extras, edges.map { ExecEdge(mapped(it.from), mapped(it.to)) }, retainedData + automaticReturns)
        val arranged = GraphAutoLayout.arrange(graph)
        val oldIds = old?.nodes.orEmpty().map { it.id }.toSet()
        return arranged.copy(nodes = arranged.nodes.map { node -> reconciled.firstOrNull { it.id == node.id && it.id in oldIds } ?: node })
    }

    private fun safe(value: String) = value.replace(Regex("[^A-Za-z0-9_]"), "_")
    private fun fingerprint(value: String): String = UUID.nameUUIDFromBytes(value.toByteArray(Charsets.UTF_8)).toString()
}

object FunctionCardProject {
    fun cards(project: LuaProject): List<FunctionCardDefinition> = project.files.documents.flatMap { it.functionCards }

    /**
     * A deterministic, derived overview. It deliberately has no source anchors: editing the
     * overview must never rewrite Lua. Double-clicking a node opens the real function graph.
     */
    fun definitionGraph(document: ProjectDocument): NodeGraph {
        val cards = document.functionCards
        if (cards.isEmpty()) return NodeGraph()
        val columns = when {
            cards.size <= 4 -> cards.size
            cards.size <= 12 -> 3
            else -> 4
        }.coerceAtLeast(1)
        fun cardHeight(card: FunctionCardDefinition): Double {
            val inputs = 1 + card.parameters.size + card.events.count { it.enabled && it.direction == PinDirection.INPUT }
            val outputs = 1 + card.returns.size + card.events.count { it.enabled && it.direction == PinDirection.OUTPUT }
            return maxOf(64.0, 50.0 + maxOf(inputs, outputs) * 14.0)
        }
        val rows = (cards.size + columns - 1) / columns
        val rowY = DoubleArray(rows)
        for (row in 1 until rows) {
            val previous = cards.drop((row - 1) * columns).take(columns)
            rowY[row] = rowY[row - 1] + previous.maxOf(::cardHeight) + 45.0
        }
        val nodes = cards.mapIndexed { index, card ->
            val column = index % columns
            val row = index / columns
            Node(
                id = card.id,
                type = NodeTypeId("function.definition"),
                position = Vec2(40.0 + column * 310.0, 35.0 + rowY[row]),
                params = mapOf(
                    "functionId" to card.id,
                    "symbol" to card.symbol,
                    "path" to card.path,
                ),
            )
        }
        return NodeGraph(nodes = nodes)
    }

    fun relink(project: LuaProject): LuaProject {
        fun relinkFiles(files: dev.teutonstudio.ccvisual.project.ProjectFiles): dev.teutonstudio.ccvisual.project.ProjectFiles {
        val allCards = files.documents.flatMap { it.functionCards }
        val byId = allCards.associateBy { it.id }
        val registry = NodeTypeRegistry(functionCards = allCards)
        val cardsByDocument = files.documents.associate { it.id to it.functionCards }
        val updatedDocuments = files.documents.map { document ->
            val requires = requireAliases(document.source)
            fun linkGraph(graph: NodeGraph): NodeGraph {
                val receivers = mutableMapOf<String, String>()
                val rewritten = graph.nodes.map { node ->
                    val symbol = node.params["callSymbol"]?.toString()
                    if (symbol == null) return@map node
                    val resolved = resolve(symbol, document, requires, receivers, files.documents, cardsByDocument)
                    if (resolved != null) {
                        node.params["result.0"]?.toString()?.let { receivers[it] = resolved.path.removeSuffix(".lua") }
                        node.copy(type = NodeTypeId("function.card.${resolved.id}"), params = node.params - "unresolvedFunctionId")
                    } else {
                        val missing = node.type.value.removePrefix("function.card.").takeIf { node.type.value.startsWith("function.card.") }
                        node.copy(type = NodeTypeId("function.external"), params = if (missing == null) node.params else node.params + ("unresolvedFunctionId" to missing))
                    }
                }
                val producers = mutableMapOf<String, Pair<UUID, String>>()
                val automatic = mutableListOf<DataEdge>()
                rewritten.forEach { node ->
                    val card = cardFor(node, byId)
                    val callSymbol = node.params["callSymbol"]?.toString().orEmpty()
                    card?.parameters?.forEachIndexed { index, socket ->
                        val implicitSelf = callSymbol.substringBefore(':').takeIf { socket.codeName == "self" && ':' in callSymbol }
                        val argumentIndex = index - if (card.parameters.firstOrNull()?.codeName == "self" && ':' in callSymbol) 1 else 0
                        val argument = implicitSelf ?: node.params["arg.$argumentIndex"]?.toString()?.trim()
                        producers[argument]?.let { (source, pin) -> automatic += DataEdge(PinRef(source, pin), PinRef(node.id, socket.id)) }
                    }
                    card?.returns?.forEachIndexed { index, socket -> node.params["result.$index"]?.toString()?.let { producers[it] = node.id to socket.id } }
                }
                val retained = graph.dataConnections.filter { edge ->
                    edge.from.nodeId in rewritten.map(Node::id) && edge.to.nodeId in rewritten.map(Node::id) &&
                        automatic.none { it.to == edge.to }
                }
                return graph.copy(nodes = rewritten, dataConnections = (retained + automatic).distinct())
            }
            val linked = document.copy(
                graph = linkGraph(document.graph),
                functionCards = document.functionCards.map { card -> card.copy(graph = linkGraph(card.graph)) },
            )
            val linkedNodes = (linked.graph.nodes + linked.functionCards.flatMap { it.graph.nodes }).associateBy { it.id }
            val lost = linked.recordings.mapNotNull { (id, values) ->
                val node = linkedNodes[id] ?: return@mapNotNull null
                val invalid = values.filterKeys { it !in ProjectDocuments.dataPoints(node, registry) }
                if (invalid.isEmpty()) null else DetachedMetadata(oldNode = node,
                    source = linked.anchors.find { it.nodeId == id }?.text ?: node.params["callSymbol"]?.let { "$it(${node.params["rawArguments"]?.toString().orEmpty()})" }.orEmpty(),
                    recordings = invalid)
            }
            if (lost.isEmpty()) linked else linked.copy(
                recordings = linked.recordings.mapValues { (id, values) ->
                    values - lost.filter { it.oldNode.id == id }.flatMap { it.recordings.keys }.toSet()
                }.filterValues { it.isNotEmpty() },
                detached = linked.detached + lost,
            )
        }
        return files.copy(documents = updatedDocuments)
        }
        return project.copy(files = relinkFiles(project.files),
            versions = project.versions.map { version -> version.copy(files = relinkFiles(version.files)) })
    }

    private fun cardFor(node: Node, byId: Map<UUID, FunctionCardDefinition>): FunctionCardDefinition? =
        node.type.value.removePrefix("function.card.").takeIf { node.type.value.startsWith("function.card.") }
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }?.let(byId::get)

    private fun resolve(
        symbol: String,
        document: ProjectDocument,
        requires: Map<String, String>,
        receivers: Map<String, String>,
        documents: List<ProjectDocument>,
        cardsByDocument: Map<UUID, List<FunctionCardDefinition>>,
    ): FunctionCardDefinition? {
        val local = document.functionCards.filter { it.symbol == symbol || it.qualifiedName == symbol || it.qualifiedName.endsWith("::$symbol") }
        if (local.size == 1) return local.single()
        val owner = symbol.substringBefore('.', symbol.substringBefore(':'))
        val member = symbol.substringAfter('.', symbol.substringAfter(':'))
        val module = requires[owner] ?: receivers[owner]
        if (module != null) {
            val target = documentsByModule(documents, module)
            val candidates = target?.let { cardsByDocument[it.id].orEmpty() }.orEmpty().filter {
                it.symbol.substringAfterLast('.').substringAfterLast(':') == member
            }
            if (candidates.size == 1) return candidates.single()
        }
        val tail = symbol.substringAfterLast('.').substringAfterLast(':')
        return documents.flatMap { cardsByDocument[it.id].orEmpty() }.filter {
            it.symbol.substringAfterLast('.').substringAfterLast(':') == tail
        }.singleOrNull()
    }

    private fun documentsByModule(documents: List<ProjectDocument>, module: String): ProjectDocument? {
        val path = module.replace('.', '/')
        return documents.singleOrNull { it.path.removeSuffix(".lua") == path || it.path.removeSuffix(".lua").endsWith("/$path") }
    }

    private fun requireAliases(source: String): Map<String, String> {
        val pattern = Regex("(?:local\\s+)?([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*require\\s*(?:\\(\\s*)?(['\"])([^'\"]+)\\2\\s*\\)?")
        return pattern.findAll(source).associate { it.groupValues[1] to it.groupValues[3] }
    }
}
