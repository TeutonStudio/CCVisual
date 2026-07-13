package dev.teutonstudio.ccvisual

import com.mojang.logging.LogUtils
import dev.teutonstudio.ccvisual.registry.CCVisualRegistries
import dev.teutonstudio.ccvisual.registry.ModItems
import net.minecraft.world.item.CreativeModeTabs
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
        logger.info("CCVisual geladen")
    }

    private fun addCreativeTabEntries(event: BuildCreativeModeTabContentsEvent) {
        if (event.tabKey == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(ModItems.SCRIPT_COMPUTER.get())
        }
    }
}
