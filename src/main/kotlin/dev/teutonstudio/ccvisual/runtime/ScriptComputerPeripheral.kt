package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.lua.LuaException
import dan200.computercraft.api.lua.LuaFunction
import dan200.computercraft.api.peripheral.IComputerAccess
import dan200.computercraft.api.peripheral.IPeripheral
import dev.teutonstudio.ccvisual.project.LuaProject
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import java.util.IdentityHashMap

/** CC executes every launcher itself, on its normal interruptible computer thread. */
class ScriptComputerPeripheral(private val entity: ScriptComputerBlockEntity) : IPeripheral {
    val publication = ProjectPublication()
    private val attachments = IdentityHashMap<IComputerAccess, String?>()

    internal fun visiblePeripherals(): Map<String, IPeripheral> {
        val computers = synchronized(attachments) { attachments.keys.toList() }
        return buildMap {
            computers.forEach { computer ->
                runCatching { computer.availablePeripherals }.getOrNull()?.forEach { (name, peripheral) ->
                    put("${computer.id}:$name", peripheral)
                }
            }
        }
    }

    override fun getType() = "ccvisual"
    override fun getTarget(): Any = entity
    override fun equals(other: IPeripheral?): Boolean = other is ScriptComputerPeripheral && other.entity === entity

    override fun attach(computer: IComputerAccess) = synchronized(attachments) {
        if (attachments.containsKey(computer)) return@synchronized
        val name = computer.attachmentName.replace(Regex("[^A-Za-z0-9_.-]"), "_")
        val base = "ccvisual_$name"
        var path: String? = null
        for (attempt in 0..63) {
            path = computer.mount(if (attempt == 0) base else "${base}_$attempt", publication.mount, "ccvisual")
            if (path != null) break
        }
        attachments[computer] = path
    }

    override fun detach(computer: IComputerAccess) = synchronized(attachments) {
        // CC automatically unmounts a peripheral's mounts during detachment.
        attachments.remove(computer)
        Unit
    }

    /** Called only after the authoritative server save or from BlockEntity.onLoad. */
    fun publish(project: LuaProject, beforePublish: (ProjectBundle) -> Unit = {}): Boolean {
        val success = publication.publish(project, beforePublish)
        val state = publication.state
        synchronized(attachments) {
            attachments.keys.forEach { computer ->
                runCatching { computer.queueEvent("ccvisual_project", computer.attachmentName,
                    state.bundle?.revision, state.error) }
            }
        }
        return success
    }

    @LuaFunction
    fun getMountPath(computer: IComputerAccess): String = synchronized(attachments) {
        attachments[computer] ?: throw LuaException("Kein freier Mountpfad; Dateien ccvisual_* prüfen und Computer neu verbinden")
    }

    @LuaFunction
    fun getLauncherPath(computer: IComputerAccess): String = "${getMountPath(computer)}/${ProjectBundle.LAUNCHER}"

    @LuaFunction
    fun getStatus(computer: IComputerAccess): Map<String, Any> {
        val state = publication.state
        return buildMap {
            put("state", if (state.error != null) "error" else if (state.bundle != null) "ready" else "unpublished")
            put("mounted", synchronized(attachments) { attachments[computer] != null })
            put("readOnly", true)
            state.savedRevision?.let { put("savedRevision", it) }
            state.error?.let { put("error", it) }
            state.bundle?.let { bundle ->
                put("projectId", bundle.id.toString()); put("name", bundle.name)
                put("publishedRevision", bundle.revision); put("entrypoint", bundle.entrypoint)
                put("files", bundle.sourcePaths)
            }
        }
    }

    /** Refresh from saved world data. This compiles syntax only; it never runs project Lua. */
    @LuaFunction(mainThread = true)
    fun deploy(computer: IComputerAccess): String {
        if (entity.isRemoved || !entity.runtimeAvailable) throw LuaException("Skriptcomputer nicht mehr verfügbar")
        val project = try { entity.project().read() } catch (exception: Exception) {
            publication.fail(exception.message ?: "Projekt konnte nicht gelesen werden")
            throw LuaException(publication.state.error ?: "Projekt konnte nicht gelesen werden")
        }
        if (!entity.publish(project)) throw LuaException(publication.state.error ?: "Projekt konnte nicht veröffentlicht werden")
        return getLauncherPath(computer)
    }
}
