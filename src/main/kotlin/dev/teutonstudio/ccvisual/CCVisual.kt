package dev.teutonstudio.ccvisual

import com.mojang.logging.LogUtils
import dev.teutonstudio.ccvisual.registry.CCVisualRegistries
import dev.teutonstudio.ccvisual.registry.ModItems
import dev.teutonstudio.ccvisual.network.GraphNetwork
import dev.teutonstudio.ccvisual.runtime.CCVisualRuntime
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.CreativeModeTab
import net.neoforged.fml.ModLoadingContext
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent

@Mod(CCVisual.MOD_ID)
object CCVisual {
    const val MOD_ID = "ccvisual"

    private val logger = LogUtils.getLogger()

    init {
        val modBus = requireNotNull(ModLoadingContext.get().activeContainer.eventBus) {
            "CCVisual mod event bus is unavailable"
        }
        CCVisualRegistries.register(modBus)
        modBus.addListener(::addCreativeTabEntries)
        modBus.addListener(GraphNetwork::register)
        modBus.addListener(CCVisualRuntime::register)
        modBus.addListener(CCVisualRuntime::setup)
        logger.info("CCVisual geladen")
    }

    private fun addCreativeTabEntries(event: BuildCreativeModeTabContentsEvent) {
        if (event.tabKey == COMPUTERCRAFT_TAB) {
            event.accept(ModItems.SCRIPT_COMPUTER.get())
        }
    }

    private val COMPUTERCRAFT_TAB: ResourceKey<CreativeModeTab> = ResourceKey.create(
        Registries.CREATIVE_MODE_TAB,
        ResourceLocation.fromNamespaceAndPath("computercraft", "tab"),
    )
}
