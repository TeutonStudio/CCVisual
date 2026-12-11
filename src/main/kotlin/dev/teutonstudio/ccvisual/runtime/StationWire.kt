package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.ComputerCraftAPI
import dan200.computercraft.api.network.wired.WiredElement
import dan200.computercraft.api.network.wired.WiredElementCapability
import dan200.computercraft.api.network.wired.WiredNetworkChange
import dan200.computercraft.api.network.wired.WiredNode
import dan200.computercraft.api.peripheral.IPeripheral
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import java.util.concurrent.ConcurrentHashMap

/** Wired modems attach to the same CC network node as a standard wired device. */
internal class StationWire(private val station: ScriptComputerBlockEntity) : WiredElement {
    private val peers = ConcurrentHashMap<String, IPeripheral>()
    private var wiredNode: WiredNode? = null

    override fun getNode(): WiredNode = wiredNode ?: ComputerCraftAPI.createWiredNodeForElement(this).also { wiredNode = it }
    override fun getLevel() = requireNotNull(station.level)
    override fun getPosition() = station.blockPos.center
    override fun getSenderID() = "ccvisual"

    override fun networkChanged(change: WiredNetworkChange) {
        change.peripheralsRemoved().forEach { (name, peripheral) -> peers.remove(name, peripheral) }
        peers.putAll(change.peripheralsAdded())
    }

    fun peripherals(): Map<String, IPeripheral> = peers.toMap()

    fun connect() {
        val level = station.level as? ServerLevel ?: return
        Direction.entries.forEach { side ->
            val adjacent = station.blockPos.relative(side)
            if (level.chunkSource.hasChunk(adjacent.x shr 4, adjacent.z shr 4)) {
                level.getCapability(WiredElementCapability.get(), adjacent, side.opposite)?.let { node.connectTo(it.node) }
            }
        }
    }

    fun disconnect() {
        wiredNode?.remove()
        peers.clear()
        wiredNode = null
    }
}
