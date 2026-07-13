package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.CCVisual
import dev.teutonstudio.ccvisual.world.block.ScriptComputerBlock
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
        if (!event.level.isClientSide || event.level.getBlockState(event.pos).block !is ScriptComputerBlock) return
        val entity = event.level.getBlockEntity(event.pos) as? ScriptComputerBlockEntity ?: return
        Minecraft.getInstance().setScreen(EditorScreen(entity))
    }
}
