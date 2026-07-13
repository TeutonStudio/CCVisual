package dev.teutonstudio.ccvisual.registry

import dev.teutonstudio.ccvisual.CCVisual
import net.minecraft.world.item.BlockItem
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.registries.DeferredItem
import net.neoforged.neoforge.registries.DeferredRegister

object ModItems {
    private val items = DeferredRegister.createItems(CCVisual.MOD_ID)

    val SCRIPT_COMPUTER: DeferredItem<BlockItem> = items.registerSimpleBlockItem(ModBlocks.SCRIPT_COMPUTER)

    fun register(modBus: IEventBus) = items.register(modBus)
}
