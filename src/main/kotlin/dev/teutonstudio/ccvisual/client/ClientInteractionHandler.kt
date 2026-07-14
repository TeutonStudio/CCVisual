package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.CCVisual
import dev.teutonstudio.ccvisual.world.block.ScriptComputerBlock
import dev.teutonstudio.ccvisual.world.block.ScriptComputerPartBlock
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent

@EventBusSubscriber(modid = CCVisual.MOD_ID, value = [Dist.CLIENT])
object ClientInteractionHandler {
    @SubscribeEvent
    fun rightClick(event: PlayerInteractEvent.RightClickBlock) {
        if (!event.level.isClientSide) return
        // Sneak-use belongs to the held item (for example a CC:Tweaked wired/wireless modem)
        // and must not be intercepted by opening the editor screen.
        if (event.entity.isSecondaryUseActive) return
        val state = event.level.getBlockState(event.pos)
        val anchor = when (state.block) {
            is ScriptComputerBlock -> event.pos
            is ScriptComputerPartBlock -> ScriptComputerPartBlock.anchorPos(event.pos, state)
            else -> return
        }
        val entity = event.level.getBlockEntity(anchor) as? ScriptComputerBlockEntity ?: return
        Minecraft.getInstance().setScreen(EditorScreen(entity))
    }
}
