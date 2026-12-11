package dev.teutonstudio.ccvisual.runtime

import dev.teutonstudio.ccvisual.project.LuaProject

/** Invalid saved drafts never replace the last executable deployment. */
class ProjectPublication {
    data class State(val bundle: ProjectBundle? = null, val savedRevision: Int? = null, val error: String? = null)

    val mount = ProjectMount()
    @Volatile var state = State()
        private set

    fun publish(project: LuaProject, beforePublish: (ProjectBundle) -> Unit = {}): Boolean {
        val next = runCatching { ProjectBundle.create(project).also(beforePublish) }
        val bundle = next.getOrNull()
        if (bundle == null) {
            state = state.copy(savedRevision = project.revision,
                error = next.exceptionOrNull()?.message?.take(500) ?: "Projekt konnte nicht veröffentlicht werden")
            return false
        }
        mount.publish(bundle)
        state = State(bundle, project.revision)
        return true
    }

    fun restore(bundle: ProjectBundle) {
        mount.publish(bundle)
        state = State(bundle, bundle.revision)
    }

    fun fail(message: String) { state = state.copy(error = message.take(500)) }
}
