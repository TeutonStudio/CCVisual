package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import dev.teutonstudio.ccvisual.graphpack.GraphPack
import java.util.UUID

data class Recording(val log: Boolean = false, val debug: Boolean = false)
data class SourceAnchor(val nodeId: UUID, val text: String)
data class DetachedMetadata(val id: UUID = UUID.randomUUID(), val oldNode: Node, val source: String, val recordings: Map<String, Recording>)
data class ProjectDocument(
    val id: UUID = UUID.randomUUID(),
    val path: String,
    val source: String = "",
    val graph: NodeGraph = NodeGraph(),
    val anchors: List<SourceAnchor> = emptyList(),
    val recordings: Map<UUID, Map<String, Recording>> = emptyMap(),
    val detached: List<DetachedMetadata> = emptyList(),
    val functionCards: List<FunctionCardDefinition> = emptyList(),
)
data class ProjectFiles(
    val documents: List<ProjectDocument>,
    val entrypoint: UUID,
    val cardGroups: List<CardGroup> = emptyList(),
    val documentGroups: Map<UUID, UUID> = emptyMap(),
    val cardPositions: Map<UUID, Vec2> = emptyMap(),
    val graphPack: GraphPack? = null,
)
data class ProjectVersion(val id: UUID, val name: String, val createdAt: Long, val files: ProjectFiles)
data class LuaProject(
    val id: UUID = UUID.randomUUID(),
    val name: String = "Lua-Projekt",
    val revision: Int = 0,
    val files: ProjectFiles,
    val versions: List<ProjectVersion> = emptyList(),
) {
    companion object {
        fun create(name: String = "Lua-Projekt", id: UUID = UUID.randomUUID(), graph: NodeGraph? = null): LuaProject {
            val document = if (graph == null) ProjectDocument(path = "main.lua") else {
                val source = LuaCodeGenerator(NodeTypeRegistry()).generate(graph)
                val chunks = LuaSource.chunks(source)
                val simple = graph.dataConnections.isEmpty() && graph.nodes.all { it.type.value in setOf("variable.set", "function.call", "raw.lua") }
                val ordered = ProjectDocuments.linearOrder(graph)
                val anchors = if (simple && ordered != null && ordered.size == chunks.size)
                    ordered.mapIndexed { index, node -> SourceAnchor(node.id, chunks[index].text) } else emptyList()
                ProjectDocument(path = "main.lua", source = source, graph = graph, anchors = anchors)
            }
            return LuaProject(id, name, files = ProjectFiles(listOf(document), document.id))
        }
    }
}

data class ProjectIssue(val kind: Kind, val documentId: UUID, val nodeId: UUID?, val message: String) {
    enum class Kind { LUA, GRAPH, METADATA }
}

object ProjectDocuments {
    private val registry = NodeTypeRegistry()
    fun dataPoints(node: Node, registry: NodeTypeRegistry = this.registry): List<String> =
        listOf("enter", "complete", "error") + if (node.type.value == "raw.lua") emptyList() else
            registry.resolve(node)?.pins.orEmpty().filterIsInstance<DataPin>().map { it.id }.distinct()

    private fun nodes(document: ProjectDocument): List<Node> =
        document.graph.nodes + document.functionCards.flatMap { it.graph.nodes }

    private fun functionNodeSource(node: Node): String = node.params["callSymbol"]?.let {
        "$it(${node.params["rawArguments"]?.toString().orEmpty()})"
    } ?: node.params["code"]?.toString() ?: node.params["label"]?.toString().orEmpty()

    private fun structuralKey(node: Node): String? = when (node.type.value) {
        "variable.set" -> "set:${node.params["name"]}"
        "function.call" -> "call:${node.params["function"]}"
        "function.external" -> "call:${node.params["callSymbol"]}"
        "function.definition" -> "definition:${node.params["functionId"]}"
        else -> null
    }

    fun editLua(old: ProjectDocument, source: String): ProjectDocument {
        require(source.length <= ProjectLimits.MAX_SOURCE)
        if (old.source == source && (source.isEmpty() || old.anchors.isNotEmpty()) &&
            (old.functionCards.isNotEmpty() || LuaSource.tokens(source).none { !it.trivia && it.text == "function" })) return old
        val syntaxError = LuaSource.syntaxError(source, old.path)
        val functionScan = if (syntaxError != null) FunctionScanResult(LuaFunctionCards.recoverBodies(source, updatedFunctionBodies(old, source), old), emptyList())
            else LuaFunctionCards.scan(old.id, old.path, source, old.functionCards)
        val chunks = LuaSource.chunks(source)
        val parsed = chunks.mapIndexed { index, chunk ->
            val significantStart = LuaSource.tokens(chunk.text).firstOrNull { !it.trivia }?.start?.plus(chunk.start)
            val function = functionScan.spans.singleOrNull { span ->
                span.card.parentId == null && significantStart != null && span.start in significantStart until chunk.end
            }
            if (LuaSource.syntaxError(chunk.text, old.path) != null) LuaNodeSource.capture(Node(
                type = NodeTypeId("raw.lua"), position = Vec2(40.0, 30.0 + index * 100.0), params = mapOf("code" to chunk.text),
            ), chunk.text)
            else if (function == null) LuaGraphParser().parseStatement(chunk.text, index) else LuaNodeSource.capture(Node(
                type = NodeTypeId("function.definition"), position = Vec2(40.0, 30.0 + index * 100.0),
                params = mapOf("functionId" to function.card.id, "symbol" to function.card.symbol, "code" to chunk.text),
            ), chunk.text)
        }
        val oldById = nodes(old).associateBy { it.id }
        val oldText = old.graph.nodes.associate { node -> node.id to
            (old.anchors.find { it.nodeId == node.id }?.text ?: runCatching { statementSource(node, old.graph) }.getOrElse { functionNodeSource(node) }) }
        val matches = mutableMapOf<Int, Node>()
        val available = old.graph.nodes.toMutableList()
        fun matchUnique(oldKey: (Node) -> String?, newKey: (Int) -> String?) {
            val groups = available.groupBy(oldKey)
            val incoming = parsed.indices.filterNot(matches::containsKey).groupBy(newKey)
            incoming.forEach { (key, indices) ->
                val candidates = groups[key].orEmpty()
                if (key != null && indices.size == 1 && candidates.size == 1) {
                    matches[indices.single()] = candidates.single(); available.remove(candidates.single())
                }
            }
        }
        matchUnique({ oldText[it.id]?.let(LuaSource::key)?.takeIf(String::isNotEmpty) }, { LuaSource.key(chunks[it].text) })
        matchUnique(::structuralKey, { structuralKey(parsed[it]) })
        // A single replacement between two stable neighbours is unambiguous, including a rename
        // or a changed raw block. Multiple candidates remain detached rather than guessing.
        val oldIndices = old.graph.nodes.mapIndexed { index, node -> node.id to index }.toMap()
        for (index in parsed.indices.filterNot(matches::containsKey)) {
            val previous = matches.keys.filter { it < index }.maxOrNull()
            val next = matches.keys.filter { it > index }.minOrNull()
            val left = previous?.let { oldIndices.getValue(matches.getValue(it).id) } ?: -1
            val right = next?.let { oldIndices.getValue(matches.getValue(it).id) } ?: old.graph.nodes.size
            val candidates = available.filter { oldIndices.getValue(it.id) > left && oldIndices.getValue(it.id) < right }
            val newCandidates = parsed.indices.filter { it !in matches && it > (previous ?: -1) && it < (next ?: parsed.size) }
            if (candidates.size == 1 && newCandidates.size == 1 &&
                (candidates.single().type == parsed[index].type || candidates.single().type.value == "raw.lua" || parsed[index].type.value == "raw.lua")) {
                matches[index] = candidates.single(); available.remove(candidates.single())
            }
        }
        val unchangedDataOwners = matches.filter { (index, node) ->
            LuaSource.key(chunks[index].text) == LuaSource.key(oldText.getValue(node.id)) && old.graph.dataConnections.any { it.to.nodeId == node.id }
        }.values.map { it.id }.toSet()
        val nodes = parsed.mapIndexed { index, node -> matches[index]?.let {
            if (it.id in unchangedDataOwners || it.type.value == "function.definition" &&
                LuaSource.key(chunks[index].text) == LuaSource.key(oldText.getValue(it.id))) LuaNodeSource.capture(it, chunks[index].text)
            else node.copy(id = it.id, position = it.position)
        } ?: node }
        val retainedDependencies = mutableSetOf<UUID>()
        fun retainInputs(id: UUID) {
            old.graph.dataConnections.filter { it.to.nodeId == id }.forEach { edge ->
                if (retainedDependencies.add(edge.from.nodeId)) retainInputs(edge.from.nodeId)
            }
        }
        unchangedDataOwners.forEach(::retainInputs)
        val allNodes = nodes + old.graph.nodes.filter {
            it.id in retainedDependencies && it.id !in nodes.map { n -> n.id }.toSet() &&
                registry.resolve(it)?.pins?.none { pin -> pin is ExecPin } == true
        }
        val retained = (allNodes + functionScan.cards.flatMap { it.graph.nodes }).map { it.id }.toSet()
        val newById = (allNodes + functionScan.cards.flatMap { it.graph.nodes }).associateBy { it.id }
        val recordings = old.recordings.mapNotNull { (id, values) -> newById[id]?.let { node ->
            // Dynamic calls acquire their pins during project relinking. A raw recovery
            // block has only lifecycle points, so keep its other settings detached.
            id to values.filterKeys { node.type.value != "raw.lua" || it in dataPoints(node) }
        } }.toMap().filterValues { it.isNotEmpty() }
        val lost = old.recordings.mapNotNull { (id, recording) ->
            val removed = recording - recordings[id].orEmpty().keys
            oldById[id]?.takeIf { removed.isNotEmpty() }?.let { DetachedMetadata(oldNode = it,
                source = oldText[id] ?: functionNodeSource(it), recordings = removed) }
        }
        val importedGraph = NodeGraph(allNodes, nodes.zipWithNext { a, b -> ExecEdge(PinRef(a.id, "next"), PinRef(b.id, "in")) },
            old.graph.dataConnections.filter { it.from.nodeId in retainedDependencies && it.from.nodeId in retained && it.to.nodeId in retained })
        return old.copy(
            source = source,
            graph = if (old.graph.nodes.isEmpty()) GraphAutoLayout.arrange(importedGraph) else importedGraph,
            anchors = nodes.mapIndexed { i, node -> SourceAnchor(node.id, chunks[i].text) },
            recordings = recordings,
            detached = old.detached + lost,
            functionCards = functionScan.cards,
        )
    }

    fun editGraph(old: ProjectDocument, requestedGraph: NodeGraph, registry: NodeTypeRegistry = NodeTypeRegistry(functionCards = old.functionCards)): ProjectDocument {
        val graph = requestedGraph.copy(nodes = requestedGraph.nodes.map { node ->
            if (node.type.value == "variable.set" && requestedGraph.dataConnections.any { it.to == PinRef(node.id, "value") }) node.copy(params = node.params - "rawValue") else node
        })
        require(GraphValidator.isSafeToStore(graph)) { "Graph überschreitet Größenlimits oder enthält ungültige Daten" }
        if (old.graph.copy(nodes = old.graph.nodes.map { it.copy(position = Vec2(0.0, 0.0)) }) ==
            graph.copy(nodes = graph.nodes.map { it.copy(position = Vec2(0.0, 0.0)) })) return old.copy(graph = graph)
        // An unfinished node or wire remains an editable draft. Generate again once its
        // semantic errors have been repaired, while retaining the existing source meanwhile.
        if (!GraphValidator.isValid(graph, registry)) return graphDraft(old, graph)
        val before = old.graph.nodes.associateBy { it.id }
        val after = graph.nodes.associateBy { it.id }
        val sameTopology = old.graph.execConnections == graph.execConnections && old.graph.dataConnections == graph.dataConnections && before.keys == after.keys
        val linear = linearOrder(graph)?.takeIf { graph.dataConnections.isEmpty() && it.all { n -> n.type.value in setOf("variable.set", "function.call", "raw.lua") } }
        var emittedAnchors: List<SourceAnchor>? = null
        val source = if (sameTopology && old.anchors.map { it.nodeId }.toSet() == before.keys && graph.dataConnections.isEmpty()) {
            emittedAnchors = old.anchors.map { anchor ->
                val node = after.getValue(anchor.nodeId)
                val text = if (before[node.id]?.params == node.params && before[node.id]?.type == node.type) anchor.text
                    else if (node.type.value == "raw.lua") node.params["code"]?.toString().orEmpty()
                    else if (node.type.value == "function.definition") node.params["code"]?.toString().orEmpty()
                    else replacement(anchor.text, LuaCodeGenerator(registry).generate(NodeGraph(listOf(node.copy(params = node.params.filterKeys { !it.startsWith("lua.") })))).trimEnd())
                anchor.copy(text = text)
            }
            emittedAnchors.joinToString("") { it.text }
        } else if (linear != null) {
            val oldText = old.anchors.associate { it.nodeId to it.text }
            emittedAnchors = linear.map { node ->
                val previous = before[node.id]
                var text = if (previous?.params == node.params && previous.type == node.type && oldText[node.id] != null) oldText.getValue(node.id)
                    else LuaCodeGenerator(registry).generate(NodeGraph(listOf(node)))
                if (!text.endsWith("\n")) text += "\n"
                SourceAnchor(node.id, text)
            }
            emittedAnchors.joinToString("") { it.text }
        } else {
            fun sameInputs(id: UUID, visiting: Set<UUID> = emptySet()): Boolean {
                if (id in visiting) return false
                val oldEdges = old.graph.dataConnections.filter { it.to.nodeId == id }
                val newEdges = graph.dataConnections.filter { it.to.nodeId == id }
                return oldEdges == newEdges && newEdges.all { edge ->
                    before[edge.from.nodeId] == after[edge.from.nodeId] && sameInputs(edge.from.nodeId, visiting + id)
                }
            }
            val preserved = old.anchors.filter { a ->
                val aNode = before[a.nodeId]; val bNode = after[a.nodeId]
                aNode != null && bNode != null && aNode.params == bNode.params && aNode.type == bNode.type &&
                    sameInputs(a.nodeId)
            }.associate { it.nodeId to it.text }
            LuaCodeGenerator(registry).generate(graph, preserved)
        }
        require(source.length <= ProjectLimits.MAX_SOURCE) { "Lua-Datei überschreitet 65.536 Zeichen" }
        val functionCards = if (LuaSource.syntaxError(source, old.path) == null)
            LuaFunctionCards.scan(old.id, old.path, source, old.functionCards).cards
            else LuaFunctionCards.recoverBodies(source, updatedFunctionBodies(old, source), old)
        val retained = after.keys + functionCards.flatMap { it.graph.nodes }.map { it.id }
        val detached = old.recordings.filterKeys { it !in retained }.mapNotNull { (id, settings) ->
            before[id]?.let { DetachedMetadata(oldNode = it, source = old.anchors.find { a -> a.nodeId == id }?.text.orEmpty(), recordings = settings) }
        }
        return old.copy(source = source, graph = graph, anchors = emittedAnchors.orEmpty(),
            recordings = old.recordings.filterKeys { it in retained }, detached = old.detached + detached, functionCards = functionCards)
    }

    fun editFunctionGraph(
        old: ProjectDocument,
        cardId: UUID,
        requestedGraph: NodeGraph,
        registry: NodeTypeRegistry = NodeTypeRegistry(functionCards = old.functionCards),
    ): ProjectDocument {
        val card = old.functionCards.single { it.id == cardId }
        require(GraphValidator.isSafeToStore(requestedGraph)) { "Funktionsgraph überschreitet Größenlimits oder enthält ungültige Daten" }
        for (type in listOf("function.input", "function.output")) {
            val boundary = requestedGraph.nodes.singleOrNull { it.type.value == type }
            require(boundary != null && boundary.params["functionId"]?.toString() == cardId.toString()) {
                "Jede Methodenkarte benötigt genau einen Karten-Eingang und einen Karten-Ausgang"
            }
        }
        fun withoutLayout(graph: NodeGraph) = graph.copy(nodes = graph.nodes.map { it.copy(position = Vec2(0.0, 0.0)) })
        if (withoutLayout(card.graph) == withoutLayout(requestedGraph)) return old.copy(
            functionCards = old.functionCards.map { if (it.id == cardId) it.copy(graph = requestedGraph) else it },
        )
        if (!GraphValidator.isValid(requestedGraph, registry)) {
            val retained = requestedGraph.nodes.map { it.id }.toSet()
            val removed = old.recordings.filterKeys { id -> card.graph.nodes.any { it.id == id } && id !in retained }
                .map { (id, values) -> DetachedMetadata(oldNode = card.graph.nodes.single { it.id == id },
                    source = functionNodeSource(card.graph.nodes.single { it.id == id }), recordings = values) }
            return old.copy(functionCards = old.functionCards.map { if (it.id == cardId) it.copy(graph = requestedGraph) else it },
                recordings = old.recordings - removed.map { it.oldNode.id }.toSet(), detached = old.detached + removed)
        }
        val source = LuaFunctionCards.replaceBody(old, cardId, requestedGraph, registry)
        require(source.length <= ProjectLimits.MAX_SOURCE) { "Lua-Datei überschreitet 65.536 Zeichen" }
        val reparsed = editLua(old, source)
        val parsed = reparsed.functionCards.single { it.id == cardId }
        val requestedIds = requestedGraph.nodes.map { it.id }.toSet()
        val oldById = card.graph.nodes.associateBy { it.id }
        val removed = old.recordings.filterKeys { it in oldById && it !in requestedIds }.map { (id, values) ->
            DetachedMetadata(oldNode = oldById.getValue(id), source = functionNodeSource(oldById.getValue(id)), recordings = values)
        }
        // The editable graph can contain expression nodes that have no separate Lua statement.
        // Retain it as the authoring model; reparsing updates enclosing definitions and source spans.
        val retainedIds = reparsed.graph.nodes.map { it.id }.toSet() + requestedIds +
            reparsed.functionCards.filterNot { it.id == cardId }.flatMap { it.graph.nodes }.map { it.id }
        return reparsed.copy(
            functionCards = reparsed.functionCards.map { if (it.id == cardId) parsed.copy(graph = requestedGraph) else it },
            recordings = (reparsed.recordings + old.recordings.filterKeys { it in requestedIds }).filterKeys { it in retainedIds },
            detached = (reparsed.detached + removed).distinctBy { it.oldNode.id }
                .filterNot { it.oldNode.id in requestedIds },
        )
    }

    private fun graphDraft(old: ProjectDocument, graph: NodeGraph): ProjectDocument {
        val retained = (graph.nodes + old.functionCards.flatMap { it.graph.nodes }).map { it.id }.toSet()
        val removed = old.recordings.filterKeys { it !in retained }.mapNotNull { (id, settings) ->
            old.graph.nodes.find { it.id == id }?.let { node -> DetachedMetadata(oldNode = node,
                source = old.anchors.find { it.nodeId == id }?.text.orEmpty(), recordings = settings) }
        }
        return old.copy(graph = graph, anchors = emptyList(),
            recordings = old.recordings.filterKeys { it in retained }, detached = old.detached + removed)
    }

    private fun updatedFunctionBodies(old: ProjectDocument, source: String): List<FunctionCardDefinition> {
        var start = 0
        while (start < minOf(old.source.length, source.length) && old.source[start] == source[start]) start++
        var suffix = 0
        while (suffix < minOf(old.source.length, source.length) - start &&
            old.source[old.source.lastIndex - suffix] == source[source.lastIndex - suffix]) suffix++
        // Early schema-three saves have no body offsets. Recover only their ranges;
        // their persisted authoring graphs and socket metadata remain authoritative.
        val rangedCards = if (old.functionCards.any { it.bodyStart < 0 } && LuaSource.syntaxError(old.source, old.path) == null) {
            val scanned = LuaFunctionCards.scan(old.id, old.path, old.source, old.functionCards).cards.associateBy { it.id }
            old.functionCards.map { card -> scanned[card.id]?.let { card.copy(bodyStart = it.bodyStart, bodyEnd = it.bodyEnd) } ?: card }
        } else old.functionCards
        return shiftedFunctionBodies(rangedCards, start, old.source.length - suffix, source.length - start - suffix)
    }

    private fun shiftedFunctionBodies(cards: List<FunctionCardDefinition>, start: Int, end: Int, length: Int): List<FunctionCardDefinition> {
        val delta = length - (end - start)
        return cards.map { card -> when {
            card.bodyStart < 0 || card.bodyEnd < card.bodyStart -> card
            start >= card.bodyStart && end <= card.bodyEnd -> card.copy(bodyEnd = card.bodyEnd + delta)
            end <= card.bodyStart -> card.copy(bodyStart = card.bodyStart + delta, bodyEnd = card.bodyEnd + delta)
            start >= card.bodyEnd -> card
            else -> card.copy(bodyStart = -1, bodyEnd = -1)
        } }
    }

    fun editFunctionCard(old: ProjectDocument, card: FunctionCardDefinition): ProjectDocument {
        require(old.functionCards.any { it.id == card.id })
        require(card.displayName.isNotBlank() && card.displayName.length <= 120)
        require((card.parameters + card.returns).all { it.displayName.isNotBlank() && it.displayName.length <= 80 })
        require(card.events.all { it.name.isNotBlank() && it.displayName.isNotBlank() })
        return old.copy(functionCards = old.functionCards.map { if (it.id == card.id) card else it })
    }

    private fun statementSource(node: Node, graph: NodeGraph): String {
        val dataNodes = graph.nodes.filter { n -> n.id != node.id && registry.resolve(n)?.pins.orEmpty().none { it is ExecPin } }
        val ids = (dataNodes.map { it.id } + node.id).toSet()
        return LuaCodeGenerator(registry).generate(NodeGraph(dataNodes + node, dataConnections = graph.dataConnections.filter { it.from.nodeId in ids && it.to.nodeId in ids }))
    }

    fun linearOrder(graph: NodeGraph): List<Node>? {
        if (graph.execConnections.any { it.from.pinId != "next" || it.to.pinId != "in" }) return null
        if (graph.execConnections.groupBy { it.from.nodeId }.any { it.value.size > 1 }) return null
        val nodes = graph.nodes.associateBy { it.id }
        val incoming = graph.execConnections.map { it.to.nodeId }.toSet()
        val result = mutableListOf<Node>()
        val visited = mutableSetOf<UUID>()
        for (root in graph.nodes.filter { it.id !in incoming }) {
            var node: Node? = root
            while (node != null) {
                if (!visited.add(node.id)) return null
                result += node
                val currentId = node.id
                val next = graph.execConnections.find { it.from.nodeId == currentId }?.to?.nodeId
                node = nodes[next]
            }
        }
        return result.takeIf { it.size == graph.nodes.size }
    }

    private fun replacement(original: String, code: String): String {
        val significant = LuaSource.tokens(original).filterNot { it.trivia }
        if (significant.isEmpty()) return code + "\n" + original
        return original.substring(0, significant.first().start) + code + original.substring(significant.last().end)
    }

    fun record(
        document: ProjectDocument,
        nodeId: UUID,
        point: String,
        recording: Recording,
        registry: NodeTypeRegistry = NodeTypeRegistry(functionCards = document.functionCards),
    ): ProjectDocument {
        val node = nodes(document).single { it.id == nodeId }
        require(point in dataPoints(node, registry))
        val values = document.recordings[nodeId].orEmpty() + (point to recording)
        return document.copy(recordings = document.recordings + (nodeId to values))
    }

    fun reattach(
        document: ProjectDocument,
        detachedId: UUID,
        targetId: UUID,
        registry: NodeTypeRegistry = NodeTypeRegistry(functionCards = document.functionCards),
    ): ProjectDocument {
        val entry = document.detached.single { it.id == detachedId }
        val target = nodes(document).single { it.id == targetId }
        require(entry.recordings.keys.all { it in dataPoints(target, registry) }) { "Datenpunkte passen nicht zum Zielknoten" }
        require(entry.recordings.keys.none { it in document.recordings[targetId].orEmpty() }) { "Ziel besitzt bereits Einstellungen für diese Datenpunkte" }
        return document.copy(recordings = document.recordings + (targetId to (document.recordings[targetId].orEmpty() + entry.recordings)),
            detached = document.detached.filterNot { it.id == detachedId })
    }

    fun issues(document: ProjectDocument, registry: NodeTypeRegistry = NodeTypeRegistry(functionCards = document.functionCards)): List<ProjectIssue> = buildList {
        LuaSource.syntaxError(document.source, document.path)?.let { message ->
            val line = Regex(""":(\d+):""").find(message)?.groupValues?.get(1)?.toIntOrNull()
            val offset = line?.let { document.source.lineSequence().take(it - 1).sumOf { text -> text.length + 1 } }
            var end = 0
            val node = document.anchors.find { anchor -> end += anchor.text.length; offset != null && offset < end }?.nodeId
            add(ProjectIssue(ProjectIssue.Kind.LUA, document.id, node, message))
        }
        GraphValidator.problems(document.graph, registry).forEach { problem -> add(ProjectIssue(ProjectIssue.Kind.GRAPH, document.id, problem.nodeId, problem.message)) }
        document.graph.nodes.filter { it.type.value == "function.external" && "unresolvedFunctionId" in it.params }.forEach { node ->
            add(ProjectIssue(ProjectIssue.Kind.METADATA, document.id, node.id, "Funktionsaufruf nicht aufgelöst: ${node.params["callSymbol"] ?: "unbekannt"}"))
        }
        document.functionCards.forEach { card ->
            GraphValidator.problems(card.graph, registry).forEach { problem ->
                add(ProjectIssue(ProjectIssue.Kind.GRAPH, document.id, problem.nodeId, "${card.qualifiedName}: ${problem.message}"))
            }
            card.graph.nodes.filter { it.type.value == "function.external" && "unresolvedFunctionId" in it.params }.forEach { node ->
                add(ProjectIssue(ProjectIssue.Kind.METADATA, document.id, node.id, "${card.qualifiedName}: Aufruf nicht aufgelöst: ${node.params["callSymbol"] ?: "unbekannt"}"))
            }
        }
        document.detached.forEach { add(ProjectIssue(ProjectIssue.Kind.METADATA, document.id, it.oldNode.id, "Aufzeichnung neu zuordnen: ${it.source.take(70).replace('\n', ' ')}")) }
    }
}

object ProjectLimits {
    const val MAX_SOURCE = 65_536
    const val MAX_FILES = 32
    const val MAX_VERSIONS = 64
    const val MAX_BYTES = 800_000 // below the clientbound custom-payload limit, including history
    fun validPath(path: String) = path.length in 1..160 && path.endsWith(".lua") &&
        path.split('/').all { it.isNotBlank() && it != "." && it != ".." && Regex("[A-Za-z0-9_.-]+").matches(it) }
}

object LuaProjectImporter {
    fun import(name: String, sources: Map<String, String>, entrypoint: String): LuaProject {
        require(sources.size in 1..ProjectLimits.MAX_FILES) { "Ein Projekt benötigt 1–32 Lua-Dateien" }
        require(entrypoint in sources) { "Einstiegsskript fehlt" }
        require(sources.keys.all(ProjectLimits::validPath)) { "Ungültiger Lua-Dateipfad" }
        val documents = sources.entries.sortedBy { it.key }.map { (path, source) ->
            require(source.length <= ProjectLimits.MAX_SOURCE) { "$path überschreitet 65.536 Zeichen" }
            ProjectDocuments.editLua(ProjectDocument(path = path), source)
        }
        val entryId = documents.single { it.path == entrypoint }.id
        return FunctionCardProject.relink(LuaProject(name = name, files = ProjectFiles(documents, entryId)))
    }
}
