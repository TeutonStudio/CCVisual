package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.ComputerCraftAPI
import dan200.computercraft.api.peripheral.PeripheralCapability
import dan200.computercraft.api.network.wired.WiredElementCapability
import dev.teutonstudio.ccvisual.registry.ModBlockEntityTypes
import dev.teutonstudio.ccvisual.registry.ModBlocks
import dev.teutonstudio.ccvisual.world.block.ScriptComputerPartBlock
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent

object CCVisualRuntime {
    fun setup(event: FMLCommonSetupEvent) {
        event.enqueueWork {
            ComputerCraftAPI.registerAPIFactory { PeripheralNicknameApi(it) }
            TeutonLinkTransfer.register()
        }
    }

    fun register(event: RegisterCapabilitiesEvent) {
        event.registerBlockEntity(WiredElementCapability.get(), ModBlockEntityTypes.SCRIPT_COMPUTER.get()) { entity, _ ->
            entity.wire.takeIf { entity.runtimeAvailable && !entity.isRemoved }
        }
        event.registerBlockEntity(PeripheralCapability.get(), ModBlockEntityTypes.SCRIPT_COMPUTER.get()) { entity, _ ->
            if (entity.runtimeAvailable && !entity.isRemoved) entity.peripheral else null
        }
        // The visible workstation occupies multiple blocks. Every part exposes its anchor's peripheral.
        event.registerBlock(PeripheralCapability.get(), { level, pos, state, _, _ ->
            val anchor = ScriptComputerPartBlock.anchorPos(pos, state)
            if (!level.isClientSide && level.chunkSource.hasChunk(anchor.x shr 4, anchor.z shr 4))
                (level.getBlockEntity(anchor) as? ScriptComputerBlockEntity)?.takeIf { it.runtimeAvailable && !it.isRemoved }?.peripheral else null
        }, ModBlocks.SCRIPT_COMPUTER_PART.get())
    }
}
