package dev.teutonstudio.ccvisual

import com.mojang.logging.LogUtils
import net.neoforged.fml.common.Mod

@Mod(CCVisual.MOD_ID)
object CCVisual {
    const val MOD_ID = "ccvisual"

    private val logger = LogUtils.getLogger()

    init {
        logger.info("CCVisual geladen")
    }
}
