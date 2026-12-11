package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.runtime.ProjectBundle
import dev.teutonstudio.ccvisual.runtime.ProjectBundleCodec
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.saveddata.SavedData
import java.util.UUID

/** Encoded storage also preserves an unreadable/future schema verbatim instead of resetting a world. */
class ProjectSavedData(private var encoded: CompoundTag, private var published: CompoundTag? = null) : SavedData() {
    fun read(): LuaProject = ProjectCodec.decode(encoded.copy())
    fun readPublished(): ProjectBundle? = published?.let { ProjectBundleCodec.decode(it.copy()) }
    fun writePublished(bundle: ProjectBundle) {
        val current = read()
        require(bundle.id == current.id && bundle.revision <= current.revision) { "Veröffentlichung gehört nicht zum gespeicherten Projekt" }
        val next = ProjectBundleCodec.encode(bundle)
        if (next != published) { published = next; setDirty() }
    }
    fun commit(baseRevision: Int, draft: LuaProject, versionName: String?): LuaProject {
        val current = read()
        require(current.id == draft.id && baseRevision == current.revision) { "Konflikt: Serverstand wurde geändert. Lokaler Entwurf bleibt erhalten." }
        require(current.revision < Int.MAX_VALUE) { "Revisionslimit erreicht" }
        // Version history and revision are exclusively assigned by the server.
        var next = draft.copy(revision = current.revision + 1, versions = current.versions)
        if (versionName != null) next = ProjectOperations.version(next, versionName, System.currentTimeMillis())
        ProjectCodec.validate(next)
        encoded = ProjectCodec.encode(next)
        setDirty()
        return ProjectCodec.copy(next)
    }
    override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
        tag.put("project", encoded.copy())
        published?.let { tag.put("published", it.copy()) }
        return tag
    }
    companion object {
        fun open(level: ServerLevel, id: UUID, legacy: NodeGraph?): ProjectSavedData =
            level.server.overworld().dataStorage.computeIfAbsent(Factory(
                { ProjectSavedData(ProjectCodec.encode(LuaProject.create(id = id, graph = legacy))).also { it.setDirty() } },
                { tag, _ -> ProjectSavedData(tag.getCompound("project").copy(),
                    if (tag.contains("published")) tag.getCompound("published").copy() else null) },
            ), "ccvisual_project_$id")
    }
}
