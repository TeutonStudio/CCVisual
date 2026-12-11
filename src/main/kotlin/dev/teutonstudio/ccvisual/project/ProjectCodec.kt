package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.GraphNbtCodec
import dev.teutonstudio.ccvisual.graph.GraphValidator
import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.graph.FunctionCardProject
import dev.teutonstudio.ccvisual.graphpack.GraphPack
import net.minecraft.nbt.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Shared, versioned project format for worlds, transport and future exports. Unknown schemas fail closed. */
object ProjectCodec {
    const val SCHEMA = 4
    const val MAX_PACKAGE_PROJECT_BYTES = 32 * 1024 * 1024
    internal const val MAX_GRAPH_BYTES = 4 * 1024 * 1024
    internal const val MAX_PROJECT_GRAPH_BYTES = 16 * 1024 * 1024

    /** A fresh budget is shared by every graph, detached node and version of one project. */
    private class GraphBudget {
        private var expanded = 0L
        private var allocated = 0L
        fun accountExpanded(bytes: Int) {
            expanded += bytes
            require(expanded <= MAX_PROJECT_GRAPH_BYTES) { "Entpackte Projektgraphen überschreiten 16 MiB" }
        }
        fun parse(bytes: ByteArray): CompoundTag {
            require(bytes.size <= MAX_GRAPH_BYTES) { "Entpackter Graph überschreitet 4 MiB" }
            val accounter = NbtAccounter.create(minOf(MAX_GRAPH_BYTES.toLong(), MAX_PROJECT_GRAPH_BYTES - allocated))
            val input = DataInputStream(ByteArrayInputStream(bytes))
            val graph = NbtIo.read(input, accounter)
            require(input.available() == 0) { "Zusätzliche Daten nach dem Graphen" }
            allocated += accounter.usage
            return graph
        }
    }

    private class GraphBuffer : ByteArrayOutputStream() {
        override fun write(value: Int) {
            require(count < MAX_GRAPH_BYTES) { "Entpackter Graph überschreitet 4 MiB" }
            super.write(value)
        }
        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            require(count.toLong() + length <= MAX_GRAPH_BYTES) { "Entpackter Graph überschreitet 4 MiB" }
            super.write(bytes, offset, length)
        }
    }

    private fun graph(graph: NodeGraph, budget: GraphBudget): ByteArrayTag {
        try {
            val bytes = GraphBuffer()
            NbtIo.write(GraphNbtCodec.encode(graph), DataOutputStream(bytes))
            val raw = bytes.toByteArray()
            budget.accountExpanded(raw.size)
            // Enforce the same NBT allocation limits while saving and reopening.
            budget.parse(raw)
            val compressed = ByteArrayOutputStream()
            GZIPOutputStream(compressed).use { it.write(raw) }
            require(compressed.size() <= ProjectLimits.MAX_BYTES) { "Komprimierter Graph ist zu groß" }
            return ByteArrayTag(compressed.toByteArray())
        } catch (e: Exception) {
            throw IllegalArgumentException("Graph konnte nicht sicher gespeichert werden: ${e.message}", e)
        }
    }

    private fun readGraph(tag: CompoundTag, key: String, budget: GraphBudget): NodeGraph {
        try {
            val stored = tag.get(key)
            val decoded = when (stored) {
                is CompoundTag -> {
                    // Schemas one/two and early schema-three saves used ordinary graph compounds.
                    val bytes = GraphBuffer()
                    NbtIo.write(stored, DataOutputStream(bytes))
                    val raw = bytes.toByteArray()
                    budget.accountExpanded(raw.size)
                    budget.parse(raw)
                }
                is ByteArrayTag -> {
                    val compressed = stored.asByteArray
                    require(compressed.isNotEmpty() && compressed.size <= ProjectLimits.MAX_BYTES) { "Ungültiger komprimierter Graph" }
                    val bytes = ByteArrayOutputStream()
                    GZIPInputStream(ByteArrayInputStream(compressed)).use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(bytes.size().toLong() + count <= MAX_GRAPH_BYTES) { "Entpackter Graph überschreitet 4 MiB" }
                            budget.accountExpanded(count)
                            bytes.write(buffer, 0, count)
                        }
                    }
                    budget.parse(bytes.toByteArray())
                }
                else -> throw IllegalArgumentException("Fehlender oder ungültiger Graph: $key")
            }
            return requireNotNull(GraphNbtCodec.decode(decoded)) { "Ungültiger Graph: $key" }
        } catch (e: Exception) {
            throw IllegalArgumentException("Graph konnte nicht sicher gelesen werden: ${e.message}", e)
        }
    }
    private fun putText(tag: CompoundTag, key: String, value: String) {
        tag.put(key, ListTag().also { list -> value.chunked(8_000).forEach { list.add(StringTag.valueOf(it)) } })
    }
    private fun text(tag: CompoundTag, key: String): String {
        require(tag.contains(key, Tag.TAG_LIST.toInt())) { "Fehlender Text: $key" }
        val raw = tag.get(key) as ListTag
        require(raw.isEmpty() || raw.elementType.toInt() == Tag.TAG_STRING.toInt()) { "Ungültiger Text: $key" }
        val list = tag.getList(key, Tag.TAG_STRING.toInt())
        require(list.size <= 9) { "Text zu groß" }
        return (0 until list.size).joinToString("") { list.getString(it) }.also { require(it.length <= ProjectLimits.MAX_SOURCE) }
    }
    private fun tags(items: List<CompoundTag>) = ListTag().also { it.addAll(items) }
    private fun list(tag: CompoundTag, key: String, limit: Int): List<CompoundTag> {
        require(tag.contains(key, Tag.TAG_LIST.toInt())) { "Fehlende Liste: $key" }
        val raw = tag.get(key) as ListTag
        require(raw.size <= limit && (raw.isEmpty() || raw.elementType.toInt() == Tag.TAG_COMPOUND.toInt())) { "Ungültige Liste: $key" }
        return List(raw.size) { raw.getCompound(it) }
    }
    private fun uuid(tag: CompoundTag, key: String): UUID { require(tag.hasUUID(key)); return tag.getUUID(key) }
    private fun recording(values: Map<String, Recording>) = tags(values.map { (point, value) -> CompoundTag().also {
        it.putString("point", point); it.putBoolean("log", value.log); it.putBoolean("debug", value.debug)
    } })
    private fun readRecording(tag: CompoundTag): Map<String, Recording> {
        val rows = list(tag, "points", 64)
        require(rows.map { it.getString("point") }.distinct().size == rows.size)
        return rows.associate { it.getString("point") to Recording(it.getBoolean("log"), it.getBoolean("debug")) }
    }
    private fun document(doc: ProjectDocument, budget: GraphBudget) = CompoundTag().also { tag ->
        tag.putUUID("id", doc.id); tag.putString("path", doc.path); putText(tag, "source", doc.source)
        tag.put("graph", graph(doc.graph, budget))
        val chunks = if (LuaSource.syntaxError(doc.source, doc.path) == null) LuaSource.chunks(doc.source) else emptyList()
        val derivedAnchors = chunks.size == doc.anchors.size && chunks.map { it.text } == doc.anchors.map { it.text }
        tag.putBoolean("anchorsDerived", derivedAnchors)
        tag.put("anchors", tags(doc.anchors.map { a -> CompoundTag().also {
            it.putUUID("node", a.nodeId); if (!derivedAnchors) putText(it, "text", a.text)
        } }))
        tag.put("recordings", tags(doc.recordings.map { (id, values) -> CompoundTag().also { it.putUUID("node", id); it.put("points", recording(values)) } }))
        tag.put("detached", tags(doc.detached.map { a -> CompoundTag().also {
            it.putUUID("id", a.id); it.put("node", graph(NodeGraph(listOf(a.oldNode)), budget))
            putText(it, "source", a.source); it.put("points", recording(a.recordings))
        } }))
        tag.put("functions", tags(doc.functionCards.map { function(it, budget) }))
    }
    private fun socket(socket: dev.teutonstudio.ccvisual.graph.FunctionSocket) = CompoundTag().also { tag ->
        tag.putString("id", socket.id); tag.putString("code", socket.codeName); tag.putString("display", socket.displayName)
        tag.putString("inferred", socket.inferredType.name)
        socket.typeOverride?.let { tag.putString("override", it.name) }
    }
    private fun readSocket(tag: CompoundTag) = dev.teutonstudio.ccvisual.graph.FunctionSocket(
        tag.getString("id"), tag.getString("code"), tag.getString("display"),
        dev.teutonstudio.ccvisual.graph.DataType.valueOf(tag.getString("inferred")),
        tag.getString("override").takeIf(String::isNotEmpty)?.let(dev.teutonstudio.ccvisual.graph.DataType::valueOf),
    )
    private fun event(event: dev.teutonstudio.ccvisual.graph.FunctionEvent) = CompoundTag().also { tag ->
        tag.putString("id", event.id); tag.putString("name", event.name); tag.putString("display", event.displayName)
        tag.putString("direction", event.direction.name); tag.putBoolean("manual", event.manual); tag.putBoolean("enabled", event.enabled)
    }
    private fun readEvent(tag: CompoundTag) = dev.teutonstudio.ccvisual.graph.FunctionEvent(
        tag.getString("id"), tag.getString("name"), tag.getString("display"),
        dev.teutonstudio.ccvisual.graph.PinDirection.valueOf(tag.getString("direction")), tag.getBoolean("manual"), tag.getBoolean("enabled"),
    )
    private fun function(card: dev.teutonstudio.ccvisual.graph.FunctionCardDefinition, budget: GraphBudget) = CompoundTag().also { tag ->
        tag.putUUID("id", card.id); tag.putString("path", card.path); tag.putString("symbol", card.symbol)
        tag.putString("qualified", card.qualifiedName); tag.putString("display", card.displayName); tag.putString("key", card.sourceKey)
        tag.putInt("bodyStart", card.bodyStart); tag.putInt("bodyEnd", card.bodyEnd)
        card.parentId?.let { tag.putUUID("parent", it) }
        tag.put("parameters", tags(card.parameters.map(::socket))); tag.put("returns", tags(card.returns.map(::socket)))
        tag.put("events", tags(card.events.map(::event)))
        // Card graphs are user-editable models, including boundaries, expressions and data edges.
        // Schema three persists them in full; source rescanning is only a legacy migration.
        tag.put("graph", graph(card.graph, budget))
    }
    private fun readFunction(tag: CompoundTag, budget: GraphBudget) = dev.teutonstudio.ccvisual.graph.FunctionCardDefinition(
        uuid(tag, "id"), tag.getString("path"), tag.getString("symbol"), tag.getString("qualified"), tag.getString("display"),
        list(tag, "parameters", 512).map(::readSocket), list(tag, "returns", 512).map(::readSocket),
        list(tag, "events", 128).map(::readEvent), readGraph(tag, "graph", budget), tag.getString("key"),
        if (tag.hasUUID("parent")) tag.getUUID("parent") else null,
        if (tag.contains("bodyStart", Tag.TAG_INT.toInt())) tag.getInt("bodyStart") else -1,
        if (tag.contains("bodyEnd", Tag.TAG_INT.toInt())) tag.getInt("bodyEnd") else -1,
    )
    private fun readDocument(tag: CompoundTag, schema: Int, budget: GraphBudget): ProjectDocument {
        val graph = readGraph(tag, "graph", budget)
        val recordings = list(tag, "recordings", GraphValidator.MAX_NODES)
        require(recordings.map { uuid(it, "node") }.distinct().size == recordings.size)
        val source = text(tag, "source")
        val anchorTags = list(tag, "anchors", GraphValidator.MAX_NODES)
        val anchors = if (tag.getBoolean("anchorsDerived")) {
            val chunks = LuaSource.chunks(source)
            if (chunks.size == anchorTags.size) anchorTags.mapIndexed { index, anchor -> SourceAnchor(uuid(anchor, "node"), chunks[index].text) }
            else emptyList()
        } else anchorTags.map { SourceAnchor(uuid(it, "node"), text(it, "text")) }
        val document = ProjectDocument(uuid(tag, "id"), tag.getString("path"), source, graph,
            anchors,
            recordings.associate { uuid(it, "node") to readRecording(it) },
            list(tag, "detached", GraphValidator.MAX_NODES).map {
                DetachedMetadata(uuid(it, "id"), readGraph(it, "node", budget).nodes.single(), text(it, "source"), readRecording(it))
            },
            if (schema >= 2) list(tag, "functions", GraphValidator.MAX_NODES).map { readFunction(it, budget) } else emptyList())
        if (schema != 2 || document.functionCards.isEmpty()) return document
        val migrated = document.copy(functionCards = dev.teutonstudio.ccvisual.graph.LuaFunctionCards.scan(
            document.id, document.path, document.source, document.functionCards).cards)
        val retained = (migrated.graph.nodes + migrated.functionCards.flatMap { it.graph.nodes }).map { it.id }.toSet()
        val previous = (document.graph.nodes + document.functionCards.flatMap { it.graph.nodes }).associateBy { it.id }
        val detached = document.recordings.filterKeys { it !in retained }.map { (id, points) ->
            val node = requireNotNull(previous[id]) { "Aufzeichnung verweist auf unbekannten Altknoten" }
            val sourceText = document.anchors.firstOrNull { it.nodeId == id }?.text
                ?: node.params["code"]?.toString()
                ?: node.params["callSymbol"]?.let { "$it(${node.params["rawArguments"]?.toString().orEmpty()})" }
                ?: node.params["label"]?.toString().orEmpty()
            DetachedMetadata(oldNode = node, source = sourceText, recordings = points)
        }
        return migrated.copy(recordings = document.recordings.filterKeys { it in retained }, detached = document.detached + detached)

    }
    private fun files(files: ProjectFiles, budget: GraphBudget) = CompoundTag().also { tag ->
        tag.putUUID("entrypoint", files.entrypoint); tag.put("documents", tags(files.documents.map { document(it, budget) }))
        tag.put("cardGroups", tags(files.cardGroups.map { group -> CompoundTag().also {
            it.putUUID("id", group.id); it.putString("name", group.name)
            group.parentId?.let { parent -> it.putUUID("parent", parent) }
            group.position?.let { position -> it.putDouble("x", position.x); it.putDouble("y", position.y) }
        } }))
        tag.put("documentGroups", tags(files.documentGroups.map { (document, group) -> CompoundTag().also {
            it.putUUID("document", document); it.putUUID("group", group)
        } }))
        files.graphPack?.let { tag.putByteArray("graphPack", it.archive()) }
        tag.put("cardPositions", tags(files.cardPositions.map { (document, position) -> CompoundTag().also {
            it.putUUID("document", document); it.putDouble("x", position.x); it.putDouble("y", position.y)
        } }))
    }
    private fun readFiles(tag: CompoundTag, schema: Int, budget: GraphBudget): ProjectFiles {
        val documents = list(tag, "documents", ProjectLimits.MAX_FILES).map { readDocument(it, schema, budget) }
        if (schema < 3) return ProjectFiles(documents, uuid(tag, "entrypoint"))
        val groups = list(tag, "cardGroups", ProjectCardHierarchy.MAX_GROUPS).map {
            val hasX = it.contains("x", Tag.TAG_DOUBLE.toInt()); val hasY = it.contains("y", Tag.TAG_DOUBLE.toInt())
            require(hasX == hasY && it.contains("x") == hasX && it.contains("y") == hasY) { "Unvollständige Kartenposition" }
            require(!it.contains("parent") || it.hasUUID("parent")) { "Ungültige übergeordnete Kartengruppe" }
            CardGroup(uuid(it, "id"), it.getString("name"),
                if (it.hasUUID("parent")) uuid(it, "parent") else null,
                if (hasX) dev.teutonstudio.ccvisual.graph.Vec2(it.getDouble("x"), it.getDouble("y")) else null)
        }
        val assignments = list(tag, "documentGroups", ProjectLimits.MAX_FILES)
        require(assignments.map { uuid(it, "document") }.distinct().size == assignments.size) { "Mehrfach zugeordnetes Skript" }
        val positions = list(tag, "cardPositions", ProjectLimits.MAX_FILES)
        require(positions.map { uuid(it, "document") }.distinct().size == positions.size) { "Mehrfache Kartenposition" }
        require(positions.all { it.contains("x", Tag.TAG_DOUBLE.toInt()) && it.contains("y", Tag.TAG_DOUBLE.toInt()) }) { "Fehlende Kartenposition" }
        return ProjectFiles(documents, uuid(tag, "entrypoint"), groups,
            assignments.associate { uuid(it, "document") to uuid(it, "group") },
            positions.associate { uuid(it, "document") to dev.teutonstudio.ccvisual.graph.Vec2(it.getDouble("x"), it.getDouble("y")) },
            tag.getByteArray("graphPack").takeIf { schema >= 4 && tag.contains("graphPack", Tag.TAG_BYTE_ARRAY.toInt()) }?.let(GraphPack::decode))
    }
    fun encode(project: LuaProject): CompoundTag {
        val budget = GraphBudget()
        return CompoundTag().also { tag ->
            tag.putInt("schema", SCHEMA); tag.putUUID("id", project.id); tag.putString("name", project.name); tag.putInt("revision", project.revision)
            tag.put("files", files(project.files, budget))
            tag.put("versions", tags(project.versions.map { version -> CompoundTag().also {
                it.putUUID("id", version.id); it.putString("name", version.name); it.putLong("createdAt", version.createdAt); it.put("files", files(version.files, budget))
            } }))
        }
    }
    fun decode(tag: CompoundTag): LuaProject = run {
        val schema = tag.getInt("schema")
        require(schema in 1..SCHEMA) { "Unbekanntes Projektformat" }
        val budget = GraphBudget()
        val raw = LuaProject(uuid(tag, "id"), tag.getString("name"), tag.getInt("revision"), readFiles(tag.getCompound("files"), schema, budget),
            list(tag, "versions", ProjectLimits.MAX_VERSIONS).map { ProjectVersion(uuid(it, "id"), it.getString("name"), it.getLong("createdAt"), readFiles(it.getCompound("files"), schema, budget)) })
        val project = if (schema == 1) migrate(raw) else FunctionCardProject.relink(raw)
        validate(project)
        project
    }
    private fun migrate(project: LuaProject): LuaProject {
        fun migrateFiles(files: ProjectFiles) = files.copy(documents = files.documents.map { document ->
            ProjectDocuments.editLua(document.copy(anchors = emptyList()), document.source)
        })
        return FunctionCardProject.relink(project.copy(files = migrateFiles(project.files),
            versions = project.versions.map { it.copy(files = migrateFiles(it.files)) }))
    }
    fun copy(project: LuaProject): LuaProject = decode(encode(project))
    fun validate(project: LuaProject) {
        require(project.name.isNotBlank() && project.name.length <= 120 && project.revision >= 0) { "Ungültiger Projektname oder Revision" }
        require(project.versions.size <= ProjectLimits.MAX_VERSIONS && project.versions.map { it.id }.distinct().size == project.versions.size)
        validateFiles(project.files)
        project.versions.forEach { require(it.name.isNotBlank() && it.name.length <= 120); validateFiles(it.files) }
        val nativeProject = project.copy(files = project.files.copy(graphPack = null),
            versions = project.versions.map { it.copy(files = it.files.copy(graphPack = null)) })
        val bytes = ByteArrayOutputStream()
        NbtIo.write(encode(nativeProject), DataOutputStream(bytes))
        require(bytes.size() <= ProjectLimits.MAX_BYTES) { "Lua-Projekt einschließlich Historie überschreitet 800 kB" }
        val packageBytes = (listOf(project.files) + project.versions.map { it.files })
            .sumOf { it.graphPack?.archiveSize?.toLong() ?: 0L }
        require(packageBytes + bytes.size() <= MAX_PACKAGE_PROJECT_BYTES) { "Graphpakete einschließlich Historie überschreiten 32 MiB" }
    }
    private fun validateFiles(files: ProjectFiles) {
        ProjectCardHierarchy.validate(files)
        require(files.documents.size in 1..ProjectLimits.MAX_FILES) { "Ein Projekt benötigt 1–32 Dateien" }
        require(files.documents.map { it.id }.distinct().size == files.documents.size)
        require(files.documents.map { it.path }.distinct().size == files.documents.size) { "Dateipfade müssen eindeutig sein" }
        require(files.documents.none { a -> files.documents.any { b -> a.id != b.id && a.path.startsWith("${b.path}/") } }) { "Datei kann kein Verzeichnis sein" }
        require(files.documents.any { it.id == files.entrypoint }) { "Einstiegsskript fehlt" }
        files.documents.forEach { doc ->
            require(ProjectLimits.validPath(doc.path)) { "Ungültiger Lua-Dateipfad" }
            val registry = dev.teutonstudio.ccvisual.graph.NodeTypeRegistry(functionCards = files.documents.flatMap { it.functionCards })
            require(doc.source.length <= ProjectLimits.MAX_SOURCE && GraphValidator.isSafeToStore(doc.graph)) { "Datei oder Graph zu groß/ungültig" }
            require(doc.functionCards.size <= GraphValidator.MAX_NODES && doc.functionCards.map { it.id }.distinct().size == doc.functionCards.size)
            doc.functionCards.forEach { card ->
                require(card.path == doc.path && card.symbol.isNotBlank() && card.displayName.isNotBlank())
                require(GraphValidator.isSafeToStore(card.graph)) { "Funktionsgraph zu groß oder nicht speicherbar: ${card.qualifiedName}" }
                require(card.bodyStart == -1 && card.bodyEnd == -1 || card.bodyStart >= 0 && card.bodyEnd in card.bodyStart..doc.source.length) {
                    "Ungültiger Funktionsquellbereich: ${card.qualifiedName}"
                }
                require((card.parameters + card.returns).map { it.id }.distinct().size == card.parameters.size + card.returns.size)
                require(card.events.map { it.id }.distinct().size == card.events.size)
            }
            val ids = doc.graph.nodes.map { it.id }.toSet()
            val recordedNodes = doc.graph.nodes + doc.functionCards.flatMap { it.graph.nodes }
            require(recordedNodes.map { it.id }.distinct().size == recordedNodes.size) { "Knoten-IDs müssen pro Datei eindeutig sein" }
            val nodesById = recordedNodes.associateBy { it.id }
            require(doc.anchors.size <= GraphValidator.MAX_NODES && doc.anchors.map { it.nodeId }.distinct().size == doc.anchors.size)
            require(doc.anchors.all { it.nodeId in ids && it.text.length <= ProjectLimits.MAX_SOURCE })
            require(doc.recordings.keys.all { it in nodesById })
            doc.recordings.forEach { (id, values) -> require(values.keys.all { it in ProjectDocuments.dataPoints(nodesById.getValue(id), registry) }) }
            require(doc.detached.size <= GraphValidator.MAX_NODES && doc.detached.map { it.id }.distinct().size == doc.detached.size)
            doc.detached.forEach { a ->
                require(a.source.length <= ProjectLimits.MAX_SOURCE && GraphValidator.isSafeToStore(NodeGraph(listOf(a.oldNode))))
                // A detached snapshot can outlive the definition of its dynamic pins.
                // Validate its bounded metadata here; reattach checks the actual target pins.
                require(a.recordings.size <= 64 && a.recordings.keys.all { it.isNotBlank() && it.length <= GraphValidator.MAX_PARAM_KEY_LENGTH })
            }
        }
    }
}
