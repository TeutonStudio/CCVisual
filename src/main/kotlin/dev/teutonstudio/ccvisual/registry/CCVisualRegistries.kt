package dev.teutonstudio.ccvisual.registry

import net.neoforged.bus.api.IEventBus

object CCVisualRegistries {
    fun register(modBus: IEventBus) {
        ModBlocks.register(modBus)
        ModItems.register(modBus)
        ModBlockEntityTypes.register(modBus)
    }
}
