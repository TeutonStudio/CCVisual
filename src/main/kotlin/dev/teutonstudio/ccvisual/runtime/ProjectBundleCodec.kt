package dev.teutonstudio.ccvisual.runtime

import dev.teutonstudio.ccvisual.project.ProjectLimits
import dev.teutonstudio.ccvisual.graphpack.GraphPack
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import java.io.DataOutputStream
import java.io.OutputStream

/** Separate deployment storage: only executable sources, never graphs, recordings or history. */
object ProjectBundleCodec {
    private const val SCHEMA = 1

    fun encode(bundle: ProjectBundle): CompoundTag = CompoundTag().also { tag ->
        tag.putInt("schema", SCHEMA)
        if (bundle.graphPack) tag.putBoolean("graphPack", true)
        if (bundle.resources.isNotEmpty()) tag.put("resources", ListTag().also { assets ->
            bundle.resources.forEach { (path, content) -> assets.add(CompoundTag().also { asset ->
                asset.putString("path", path)
                asset.putByteArray("content", content)
            }) }
        })
        tag.putUUID("id", bundle.id); tag.putString("name", bundle.name)
        tag.putInt("revision", bundle.revision); tag.putString("entrypoint", bundle.entrypoint)
        tag.put("sources", ListTag().also { files ->
            bundle.sourcePaths.forEach { path -> files.add(CompoundTag().also { file ->
                file.putString("path", path)
                file.put("source", ListTag().also { chunks ->
                    bundle.files.getValue("${ProjectBundle.SOURCE_DIRECTORY}/$path").chunked(8_000)
                        .forEach { chunks.add(StringTag.valueOf(it)) }
                })
            }) }
        })
        checkSize(tag)
    }

    fun decode(tag: CompoundTag): ProjectBundle {
        checkSize(tag)
        require(tag.getInt("schema") == SCHEMA && tag.hasUUID("id")) { "Unbekanntes Veröffentlichungsformat" }
        require(tag.contains("sources", Tag.TAG_LIST.toInt())) { "Veröffentlichte Quellen fehlen" }
        val isPack = tag.getBoolean("graphPack")
        val maxFiles = if (isPack) GraphPack.MAX_FILES else ProjectLimits.MAX_FILES
        val maxSource = if (isPack) GraphPack.MAX_FILE_SIZE else ProjectLimits.MAX_SOURCE
        val files = tag.get("sources") as ListTag
        require(files.size in 1..maxFiles && files.elementType.toInt() == Tag.TAG_COMPOUND.toInt()) { "Ungültige veröffentlichte Dateien" }
        val sources = linkedMapOf<String, String>()
        for (index in 0 until files.size) {
            val file = files.getCompound(index)
            val path = file.getString("path")
            require(path !in sources && file.contains("source", Tag.TAG_LIST.toInt())) { "Doppelte oder fehlende veröffentlichte Quelle" }
            val chunks = file.get("source") as ListTag
            require(chunks.size <= (maxSource + 7999) / 8000 && (chunks.isEmpty() || chunks.elementType.toInt() == Tag.TAG_STRING.toInt())) { "Ungültige veröffentlichte Quelle" }
            val source = (0 until chunks.size).joinToString("") { chunks.getString(it) }
            require(source.length <= maxSource) { "Veröffentlichte Quelle ist zu groß" }
            sources[path] = source
        }
        val resourceTags = tag.getList("resources", Tag.TAG_COMPOUND.toInt())
        require(resourceTags.size + files.size <= maxFiles && (resourceTags.isEmpty() || isPack)) { "Ungültige Projektressourcen" }
        val resources = linkedMapOf<String, ByteArray>()
        resourceTags.forEach { element ->
            val resource = element as CompoundTag
            val path = resource.getString("path")
            require(path !in resources && resource.contains("content", Tag.TAG_BYTE_ARRAY.toInt())) { "Ungültige Projektressource" }
            resources[path] = resource.getByteArray("content")
        }
        return ProjectBundle.fromSources(tag.getUUID("id"), tag.getString("name"), tag.getInt("revision"), tag.getString("entrypoint"), sources, resources, isPack)
    }

    private fun checkSize(tag: CompoundTag) {
        val counter = object : OutputStream() {
            private var count = 0L
            private fun account(length: Int) {
                count += length
                val limit = if (tag.getBoolean("graphPack")) ProjectBundle.MAX_PACKAGE_BYTES else ProjectLimits.MAX_BYTES
                require(count <= limit) { "Veröffentlichtes Projekt überschreitet das Größenlimit" }
            }
            override fun write(value: Int) = account(1)
            override fun write(bytes: ByteArray, offset: Int, length: Int) = account(length)
        }
        NbtIo.write(tag, DataOutputStream(counter))
    }
}
