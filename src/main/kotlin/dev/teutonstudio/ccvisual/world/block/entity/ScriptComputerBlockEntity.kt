package dev.teutonstudio.ccvisual.world.block.entity

import dev.teutonstudio.ccvisual.graph.GraphNbtCodec
import dev.teutonstudio.ccvisual.graph.NodeGraph
import dev.teutonstudio.ccvisual.project.ProjectSavedData
import dev.teutonstudio.ccvisual.project.LuaProject
import dev.teutonstudio.ccvisual.registry.ModBlockEntityTypes
import dev.teutonstudio.ccvisual.runtime.ScriptComputerPeripheral
import dev.teutonstudio.ccvisual.runtime.StationWire
import dev.teutonstudio.ccvisual.world.block.ScriptComputerPartBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import java.util.UUID

class ScriptComputerBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(ModBlockEntityTypes.SCRIPT_COMPUTER.get(), pos, state) {
    val peripheral = ScriptComputerPeripheral(this)
    internal val wire = StationWire(this)
    var runtimeAvailable = false
        private set

    fun publish(project: LuaProject): Boolean = peripheral.publish(project) { project().writePublished(it) }

    override fun onLoad() {
        super.onLoad()
        if (level is ServerLevel) {
            runtimeAvailable = true
            // New block placement may bind an item reference after onLoad. Do not allocate an
            // empty project before setPlacedBy has had the opportunity to restore that reference.
            if (projectId != null || legacyGraph != null) restoreRuntime()
            invalidateRuntimeCapabilities()
        }
    }

    fun bindProjectReference(id: UUID) {
        check(level is ServerLevel) { "Projektreferenz benötigt Server" }
        check(projectId == null || projectId == id) { "Skriptcomputer besitzt bereits ein anderes Projekt" }
        projectId = id
        setChanged()
        restoreRuntime()
        invalidateRuntimeCapabilities()
    }

    private fun restoreRuntime() {
        runCatching {
            val store = project()
            runCatching { store.readPublished()?.let(peripheral.publication::restore) }
                .onFailure { peripheral.publication.fail(it.message ?: "Veröffentlichung konnte nicht geladen werden") }
            publish(store.read())
        }.onFailure {
            peripheral.publication.fail(it.message ?: "Projekt konnte nicht geladen werden")
        }
    }

    override fun setRemoved() {
        runtimeAvailable = false
        wire.disconnect()
        super.setRemoved()
        invalidateRuntimeCapabilities()
    }

    override fun onChunkUnloaded() {
        runtimeAvailable = false
        wire.disconnect()
        super.onChunkUnloaded()
        invalidateRuntimeCapabilities()
    }

    private fun invalidateRuntimeCapabilities() {
        val serverLevel = level as? ServerLevel ?: return
        serverLevel.invalidateCapabilities(worldPosition)
        for (x in -1..1) for (y in 0..2) for (z in -1..1) {
            val pos = worldPosition.offset(x, y, z)
            if (!serverLevel.chunkSource.hasChunk(pos.x shr 4, pos.z shr 4)) continue
            val state = serverLevel.getBlockState(pos)
            if (state.block is ScriptComputerPartBlock && ScriptComputerPartBlock.anchorPos(pos, state) == worldPosition)
                serverLevel.invalidateCapabilities(pos)
        }
    }

    var projectId: UUID? = null
        private set
    private var legacyGraph: NodeGraph? = null
    private var legacyRevision = 0

    fun project(): ProjectSavedData {
        val serverLevel = level as? ServerLevel ?: error("Projektzugriff benötigt Server")
        val id = projectId ?: UUID.randomUUID().also { projectId = it; setChanged() }
        val store = ProjectSavedData.open(serverLevel, id, legacyGraph)
        store.read() // Do not discard legacy data until migration was successfully read.
        if (legacyGraph != null) { legacyGraph = null; setChanged() }
        serverLevel.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
        return store
    }
    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        projectId = when {
            tag.hasUUID("projectId") -> tag.getUUID("projectId")
            tag.hasUUID("nodeGraphId") -> tag.getUUID("nodeGraphId")
            else -> null
        }
        legacyRevision = tag.getInt("nodeGraphRevision")
        legacyGraph = if (tag.contains("nodeGraph")) requireNotNull(GraphNbtCodec.decode(tag.getCompound("nodeGraph"))) { "Ungültiger Legacy-Graph; Migration abgebrochen" } else null
    }
    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        projectId?.let { tag.putUUID("projectId", it) }
        // Keep a legacy source until first successful lazy migration, including unopened chunks.
        legacyGraph?.let { tag.put("nodeGraph", GraphNbtCodec.encode(it)); tag.putInt("nodeGraphRevision", legacyRevision) }
    }
    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)
    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = CompoundTag().also { tag -> projectId?.let { tag.putUUID("projectId", it) } }
}
