package dev.teutonstudio.ccvisual.graphpack

import dev.teutonstudio.ccvisual.graph.AeroworksCatalog
import dev.teutonstudio.ccvisual.project.LuaProject
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.internal.Streams
import com.google.gson.stream.JsonReader
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel

/** A graph package is stored with the draft and each named version. Cards are decoded on demand. */
class GraphPack private constructor(
    private val zip: ByteArray,
    private val reader: ZipFile,
    private val entries: Map<String, ZipArchiveEntry>,
    private val manifest: JsonObject,
    private val edits: Map<String, ByteArray> = emptyMap(),
    private val index: Map<String, Card> = index(manifest),
    private val bucketCache: MutableMap<String, ByteArray> = LinkedHashMap(16, 0.75f, true),
) {
    data class Card(val id: String, val path: String, val name: String, val file: String?, val offset: Int, val length: Int?)

    val name: String = manifest.string("name")
    val root: String = manifest.string("root")
    val entrypoint: String = manifest.string("entrypoint")
    val cards: Map<String, Card> get() = index
    private val files: List<String> = manifest.array("files").map { it.asString }
    val schema: Int = manifest.get("schema").asInt
    val startMode: String? = manifest.optionalString("startMode")
    val requirements: List<String> = manifest.array("requirements").map { it.asString }

    init {
        require(startMode == null || schema == 2 && startMode in setOf("program", "display-handler")) { "Ungültige Lua-Startart" }
        require(name.isNotBlank() && name.length <= 120 && root in cards) { "Ungültige Einstiegskarte im Graphpaket" }
        require(entrypoint.endsWith(".lua") && safePath(entrypoint)) { "Ungültiger Lua-Einstiegspfad" }
        require(cards.size in 1..MAX_CARDS && files.size <= MAX_FILES && requirements.size <= 256) { "Graphpaket überschreitet die Anzahl erlaubter Karten oder Dateien" }
        require(cards.values.all { it.id.length in 1..512 && it.name.length <= 256 && it.path.startsWith("cards/") && it.path in entries }) {
            "Eine Graphkarte fehlt oder ist ungültig"
        }
        require(cards.values.all { card ->
            val size = entries.getValue(card.path).size
            card.offset >= 0 && (card.length?.let { it > 0 && card.offset.toLong() + it <= size } ?: (card.offset == 0))
        }) { "Ungültiger Kartenbereich im Graphpaket" }
        require(files.distinct().size == files.size && files.all { safePath(it) && "files/$it" in entries }) { "Ungültige Paketdatei" }
        val paths = (files + cards.values.mapNotNull(Card::file)).toSet()
        require(paths.all(::safePath) && paths.none { path -> pathPrefixes(path).any(paths::contains) }) { "Datei und Verzeichnispfad kollidieren" }
        val outputPaths = cards.values.mapNotNull(Card::file)
        require(outputPaths.all { it.endsWith(".lua") } && outputPaths.distinct().size == outputPaths.size) { "Doppelte oder ungültige Lua-Datei" }
        require(entrypoint in paths) { "Lua-Einstieg fehlt im Graphpaket" }
        require(entries.keys == (setOf(MANIFEST) + cards.values.map { it.path } + files.map { "files/$it" }).toSet()) {
            "Das Paket enthält nicht deklarierte Einträge"
        }
    }

    private fun readCard(id: String): JsonObject = parse(cardData(cards[id] ?: error("Graphreferenz fehlt: $id")))

    private fun cardData(card: Card): ByteArray = edits[card.id] ?: if (card.length == null) {
        entryData(card.path)
    } else {
        val bucket = synchronized(bucketCache) {
            bucketCache.getOrPut(card.path) { entryData(card.path) }.also {
                if (bucketCache.size > 12) bucketCache.remove(bucketCache.keys.first())
            }
        }
        bucket.copyOfRange(card.offset, card.offset + card.length)
    }

    internal fun graphCard(id: String): PackCard = PackCard.decode(id, readCard(id), cards.keys)
    private fun entryData(path: String) = readEntry(reader, entries.getValue(path))

    private val archiveData: ByteArray by lazy {
        if (edits.isEmpty()) zip else rebuildArchive()
    }

    private fun rebuildArchive(): ByteArray {
        val changes = linkedMapOf<String, ByteArray>()
        val newManifest = manifest.deepCopy()
        val descriptors = newManifest.array("cards").associateBy { it.asJsonObject.string("id") }
        val changedPaths = edits.keys.mapTo(mutableSetOf()) { cards.getValue(it).path }
        cards.values.filter { it.path in changedPaths }.groupBy(Card::path).forEach { (path, group) ->
            val body = ByteArrayOutputStream()
            group.forEach { card ->
                val data = cardData(card)
                val entry = descriptors.getValue(card.id).asJsonObject
                entry.addProperty("offset", body.size())
                entry.addProperty("length", data.size)
                body.write(data)
            }
            changes[path] = body.toByteArray()
        }
        changes[MANIFEST] = gson.toJson(newManifest).encodeToByteArray()
        val expanded = entries.values.sumOf { entry -> changes[entry.name]?.size?.toLong() ?: entry.size }
        require(expanded <= MAX_EXPANDED && changes.values.all { it.size <= MAX_FILE_SIZE }) { "Entpacktes Graphpaket ist zu groß" }
        val bytes = ByteArrayOutputStream()
        ZipArchiveOutputStream(bytes).use { output ->
            reader.copyRawEntries(output) { it.name !in changes }
            changes.forEach { (name, data) ->
                output.putArchiveEntry(ZipArchiveEntry(name).apply { time = 0 })
                output.write(data)
                output.closeArchiveEntry()
            }
        }
        require(bytes.size() <= MAX_ARCHIVE) { "Graphpaket ist zu groß" }
        return bytes.toByteArray()
    }

    val archiveSize: Int get() = archiveData.size
    fun importInto(project: LuaProject): LuaProject {
        graphCard(root)
        return project.copy(files = project.files.copy(graphPack = this))
    }

    fun archive() = archiveData.copyOf()

    internal fun withCard(card: PackCard): GraphPack {
        val updated = gson.toJson(card.encode(readCard(card.id))).encodeToByteArray()
        require(updated.size <= MAX_FILE_SIZE) { "Graphkarte ist zu groß" }
        return GraphPack(zip, reader, entries, manifest, edits + (card.id to updated), index, bucketCache)
    }

    internal fun sources(catalog: AeroworksCatalog = AeroworksCatalog.installed): Map<String, String> {
        val compiler = PackCompiler(this, catalog)
        val result = files.filter { it.endsWith(".lua") }.associateWith { utf8(entryData("files/$it")) }.toMutableMap()
        cards.values.forEach { card -> card.file?.let { result[it] = compiler.compile(card.id) } }
        return result
    }

    internal fun resources(): Map<String, ByteArray> =
        files.filterNot { it.endsWith(".lua") }.associateWith { entryData("files/$it") }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GraphPack) return false
        if (zip === other.zip) return edits.keys == other.edits.keys && edits.all { (key, bytes) -> bytes.contentEquals(other.edits[key]) }
        return archiveData.contentEquals(other.archiveData)
    }
    override fun hashCode() = archiveData.contentHashCode()

    companion object {
        const val MAX_ARCHIVE = 24 * 1024 * 1024
        const val MAX_EXPANDED = 192 * 1024 * 1024
        const val MAX_CARDS = 32_000
        const val MAX_FILES = 1024
        const val MAX_FILE_SIZE = 4 * 1024 * 1024
        private const val MANIFEST = "manifest.json"
        private val gson = Gson()

        private fun index(manifest: JsonObject): Map<String, Card> = manifest.array("cards").map { item ->
            val card = item.asJsonObject
            Card(card.string("id"), card.string("path"), card.string("name"), card.optionalString("file"),
                card.get("offset")?.asInt ?: 0, card.get("length")?.asInt)
        }.associateByUnique(Card::id)

        fun read(path: Path): GraphPack {
            require(Files.isRegularFile(path) && Files.size(path) <= MAX_ARCHIVE) { "Ungültige oder zu große Graphpaket-Datei" }
            return decode(Files.newInputStream(path).use { it.readNBytes(MAX_ARCHIVE + 1) })
        }

        fun decode(archive: ByteArray): GraphPack {
            require(archive.size in 1..MAX_ARCHIVE) { "Ungültige oder zu große Graphpaket-Datei" }
            val data = archive.copyOf()
            // The archive remains in memory. Individual graph cards are inflated only when opened.
            val zip = ZipFile.builder().setSeekableByteChannel(SeekableInMemoryByteChannel(data)).get()
            try {
                val entries = linkedMapOf<String, ZipArchiveEntry>()
                var expanded = 0L
                val iterator = zip.entries
                while (iterator.hasMoreElements()) {
                    val entry = iterator.nextElement()
                    require(!entry.isDirectory && !entry.isUnixSymlink && safePath(entry.name) && entry.name !in entries) {
                        "Ungültiger oder doppelter ZIP-Pfad"
                    }
                    require(entries.size < MAX_CARDS + MAX_FILES + 1) { "Zu viele ZIP-Einträge" }
                    require(entry.size in 0..MAX_FILE_SIZE.toLong() && entry.compressedSize in 0..data.size.toLong() &&
                        entry.method in setOf(0, 8) && zip.canReadEntryData(entry)) { "Ungültige ZIP-Dateigröße oder Kompression" }
                    expanded += entry.size
                    require(expanded <= MAX_EXPANDED) { "Entpacktes Graphpaket ist zu groß" }
                    entries[entry.name] = entry
                }
                val manifest = readManifest(readEntry(zip, entries[MANIFEST] ?: error("Graphpaket ohne manifest.json")))
                return GraphPack(data, zip, entries, manifest)
            } catch (problem: Exception) {
                zip.close()
                throw problem
            }
        }

        private fun readEntry(zip: ZipFile, entry: ZipArchiveEntry): ByteArray {
            val size = entry.size.toInt()
            val bytes = zip.getInputStream(entry).use { it.readNBytes(size + 1) }
            require(bytes.size == size && CRC32().also { it.update(bytes) }.value == entry.crc) { "Beschädigter ZIP-Eintrag: ${entry.name}" }
            return bytes
        }

        private fun readManifest(bytes: ByteArray): JsonObject {
            val manifest = parse(bytes)
            require(manifest.string("format") == "graphstudio.graphpack" && manifest.get("schema").asString in setOf("1", "2")) {
                "Unbekanntes Graphpaketformat"
            }
            return manifest
        }

        internal fun safePath(path: String) = path.length in 1..240 && path.split('/').all {
            it.isNotEmpty() && it != "." && it != ".." && it.all { c -> c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "_.-" }
        }

        internal fun pathPrefixes(path: String): Sequence<String> = path.indices.asSequence()
            .filter { path[it] == '/' }.map { path.substring(0, it) }

        private fun utf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()

        private fun parse(bytes: ByteArray): JsonObject {
            val reader = JsonReader(utf8(bytes).reader()).apply { isLenient = false }
            val value = Streams.parse(reader).asJsonObject
            require(reader.peek() == com.google.gson.stream.JsonToken.END_DOCUMENT) { "Zusätzliche Daten nach Paket-JSON" }
            return value
        }
    }
}

internal fun JsonObject.string(key: String) = getAsJsonPrimitive(key)?.takeIf { it.isString }?.asString ?: error("Textfeld fehlt: $key")
internal fun JsonObject.optionalString(key: String) = get(key)?.takeUnless { it.isJsonNull }?.asString
internal fun JsonObject.array(key: String) = getAsJsonArray(key) ?: error("Liste fehlt: $key")
internal fun <T, K> List<T>.associateByUnique(key: (T) -> K): Map<K, T> =
    associateBy(key).also { require(it.size == size) { "Eine ID wurde mehrfach vergeben" } }
