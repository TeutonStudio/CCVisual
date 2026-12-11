package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.filesystem.Mount
import dan200.computercraft.api.filesystem.MountConstants
import dan200.computercraft.api.filesystem.WritableMount
import dan200.computercraft.api.peripheral.IComputerAccess
import dan200.computercraft.api.peripheral.IPeripheral
import dan200.computercraft.api.peripheral.PeripheralCapability
import dan200.computercraft.api.peripheral.WorkMonitor
import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity
import dan200.computercraft.shared.computer.core.ServerComputer
import dan200.computercraft.shared.peripheral.diskdrive.DiskDriveBlockEntity
import dev.teutonstudio.ccvisual.graphpack.GraphPack
import dev.teutonstudio.ccvisual.world.block.ScriptComputerPartBlock
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.core.Direction
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.entity.BlockEntity
import java.nio.ByteBuffer
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit

/** Only a server-side editor action can request a writable mount. */
internal object MediaTransfer {
    private data class Target(val label: String, val block: BlockEntity, val disk: ItemStack? = null)
    private data class Selection(
        val station: ScriptComputerBlockEntity, val revision: Int, val available: Map<UUID, Target>, val deadline: Long,
    )
    private val selections = WeakHashMap<ServerPlayer, Selection>()

    fun list(station: ScriptComputerBlockEntity, player: ServerPlayer, revision: Int): CompoundTag {
        val targets = discover(station, player).take(64).associateBy { UUID.randomUUID() }
        val selection = Selection(station, revision, targets, System.nanoTime() + TimeUnit.MINUTES.toNanos(2))
        selections[player] = selection
        return CompoundTag().apply {
            put("entries", ListTag().apply {
                targets.forEach { (id, target) ->
                    add(CompoundTag().apply { putUUID("id", id); putString("label", target.label.take(180)) })
                }
            })
        }
    }

    fun write(station: ScriptComputerBlockEntity, player: ServerPlayer, revision: Int, id: UUID, directory: String): String {
        val lease = selections[player]
        require(lease != null && lease.station === station && lease.revision == revision && System.nanoTime() < lease.deadline) {
            "Zielliste und gespeicherte Revision aktualisieren"
        }
        val target = lease.available[id] ?: error("Transferziel fehlt")
        require(discover(station, player).any { it.block === target.block && it.disk === target.disk }) {
            "Laufwerk, Diskette oder Computer wurde getrennt oder gewechselt"
        }
        val publication = station.peripheral.publication.state
        val bundle = publication.bundle
        require(bundle != null && bundle.revision == revision && publication.error == null) {
            "Diese Revision zuerst gültig speichern"
        }
        require(GraphPack.safePath(directory) && '/' !in directory && directory.length <= 64 && directory != "rom") {
            "Einen neuen Verzeichnisnamen mit Buchstaben, Zahlen, Punkt, Bindestrich oder Unterstrich eingeben"
        }
        when (val block = target.block) {
            is DiskDriveBlockEntity -> writeToDisk(block.peripheral(), directory, bundle)
            is AbstractComputerBlockEntity -> {
                val computer = block.serverComputer ?: block.createServerComputer()
                val mount = ComputerStorage.rootMount(computer)
                writeBundle(mount, directory, bundle.binaryFiles())
            }
            else -> error("Der Zieltyp unterstützt keinen Dateitransfer")
        }
        selections.remove(player)
        return "Geschrieben: $directory/run.lua · Revision $revision"
    }

    private fun discover(station: ScriptComputerBlockEntity, player: ServerPlayer): List<Target> {
        val level = station.level as? ServerLevel ?: return emptyList()
        val nearby = linkedMapOf<String, IPeripheral>()
        for (x in -1..1) for (y in 0..2) for (z in -1..1) {
            val part = station.blockPos.offset(x, y, z)
            if (!level.chunkSource.hasChunk(part.x shr 4, part.z shr 4)) continue
            val state = level.getBlockState(part)
            if (part != station.blockPos && (state.block !is ScriptComputerPartBlock ||
                    ScriptComputerPartBlock.anchorPos(part, state) != station.blockPos)) continue
            for (side in Direction.entries) {
                val pos = part.relative(side)
                if (!level.chunkSource.hasChunk(pos.x shr 4, pos.z shr 4)) continue
                val peripheral = level.getCapability(PeripheralCapability.get(), pos, side.opposite) ?: continue
                nearby["Direkt · ${pos.toShortString()}"] = peripheral
            }
        }
        station.wire.connect()
        val wired = station.wire.peripherals() + station.peripheral.visiblePeripherals()
        val owners = listOf(station) + (nearby.values + wired.values).mapNotNull { it.target as? AbstractComputerBlockEntity }
        val wireless = TeutonLinkTransfer.peripherals(owners.distinct())
        val choices = nearby + wired.mapKeys { "Kabel · ${it.key}" } + wireless.mapKeys { "Peripheral Link · ${it.key}" }
        return choices.mapNotNull { (route, peripheral) ->
            val block = peripheral.target as? BlockEntity ?: return@mapNotNull null
            val pos = block.blockPos
            if (block.isRemoved || block.level !== level || !level.chunkSource.hasChunk(pos.x shr 4, pos.z shr 4) || !level.mayInteract(player, pos) ||
                level.getBlockEntity(pos) !== block || player.isSpectator) return@mapNotNull null
            when (block) {
                is DiskDriveBlockEntity -> block.getItem(0).takeUnless(ItemStack::isEmpty)?.let {
                    Target("$route · ${it.hoverName.string}", block, it)
                }
                is AbstractComputerBlockEntity -> block.takeIf { !it.isAdminOnly || player.hasPermissions(2) }?.let {
                    val id = it.computerID.takeIf { number -> number >= 0 }?.let { number -> "#$number" } ?: "neu"
                    Target("$route · Computer $id${it.label?.let { label -> " · $label" }.orEmpty()}", block)
                }
                else -> null
            }
        }.distinctBy { it.block }
    }

    private fun writeToDisk(peripheral: IPeripheral, directory: String, bundle: ProjectBundle) {
        val attachment = DiskAttachment()
        try {
            peripheral.attach(attachment)
            val mount = attachment.mount ?: error("Im Laufwerk steckt keine beschreibbare Datendiskette")
            writeBundle(mount, directory, bundle.binaryFiles())
        } finally {
            peripheral.detach(attachment)
        }
    }

    internal fun writeBundle(mount: WritableMount, directory: String, files: Map<String, ByteArray>) {
        require(GraphPack.safePath(directory) && '/' !in directory && directory != "rom") { "Ungültiges Zielverzeichnis" }
        require(files.isNotEmpty() && files.keys.all(GraphPack::safePath)) { "Ungültige Lua-Dateipfade" }
        synchronized(mount) {
            require(!mount.isReadOnly("") && !mount.exists(directory)) { "Ziel ist schreibgeschützt oder existiert bereits: $directory" }
            val folders = files.keys.flatMap { GraphPack.pathPrefixes(it).toList() }.toSortedSet()
            val block = MountConstants.MINIMUM_FILE_SIZE
            val required = files.values.sumOf { maxOf(block, it.size.toLong()) } + (folders.size + 1) * block
            require(required <= mount.remainingSpace) { "Zu wenig freier Speicher. Benötigt: $required Byte" }
            val temporary = "ccvisual-transfer-${UUID.randomUUID()}"
            require(!mount.exists(temporary))
            try {
                mount.makeDirectory(temporary)
                folders.forEach { mount.makeDirectory("$temporary/$it") }
                files.forEach { (path, data) ->
                    mount.openFile("$temporary/$path", MountConstants.WRITE_OPTIONS).use { channel ->
                        val buffer = ByteBuffer.wrap(data)
                        while (buffer.hasRemaining()) check(channel.write(buffer) > 0) { "Datei konnte nicht vollständig geschrieben werden" }
                    }
                }
                require(!mount.exists(directory)) { "Zielverzeichnis existiert bereits: $directory" }
                mount.rename(temporary, directory)
            } catch (failure: Exception) {
                runCatching { if (mount.exists(temporary)) mount.delete(temporary) }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
        }
    }

    private class DiskAttachment : IComputerAccess {
        var mount: WritableMount? = null
            private set
        override fun mount(desired: String, mount: Mount, drive: String) = desired
        override fun mountWritable(desired: String, mount: WritableMount, drive: String): String {
            this.mount = mount
            return desired
        }
        override fun unmount(path: String?) { mount = null }
        override fun getID() = -1
        override fun queueEvent(event: String, vararg args: Any?) = Unit
        override fun getAttachmentName() = "ccvisual_transfer"
        override fun getAvailablePeripherals(): Map<String, IPeripheral> = emptyMap()
        override fun getAvailablePeripheral(name: String): IPeripheral? = null
        override fun getMainThreadMonitor() = object : WorkMonitor {
            override fun canWork() = true
            override fun shouldWork() = true
            override fun trackWork(time: Long, unit: TimeUnit) = Unit
        }
    }

    /** Reuse the running CC computer's quota/accounting mount, including after a reboot. */
    private object ComputerStorage {
        private val computerField by lazy { ServerComputer::class.java.getDeclaredField("computer").apply { trySetAccessible() } }
        private val executorField by lazy { computerField.type.getDeclaredField("executor").apply { trySetAccessible() } }
        private val root by lazy { executorField.type.getDeclaredMethod("getRootMount").apply { trySetAccessible() } }

        fun rootMount(computer: ServerComputer): WritableMount {
            val executor = executorField.get(computerField.get(computer))
            return synchronized(executor) { root.invoke(executor) as? WritableMount ?: error("Computerspeicher ist nicht verfügbar") }
        }
    }
}
