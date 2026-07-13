package dev.teutonstudio.ccvisual.registry

import dev.teutonstudio.ccvisual.CCVisual
import dev.teutonstudio.ccvisual.world.block.ScriptComputerBlock
import dev.teutonstudio.ccvisual.world.block.ScriptComputerPartBlock
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.PushReaction
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.registries.DeferredBlock
import net.neoforged.neoforge.registries.DeferredRegister

object ModBlocks {
    private val blocks = DeferredRegister.createBlocks(CCVisual.MOD_ID)

    val SCRIPT_COMPUTER: DeferredBlock<ScriptComputerBlock> = blocks.registerBlock(
        "script_computer",
        ::ScriptComputerBlock,
        BlockBehaviour.Properties.of()
            .mapColor(DyeColor.YELLOW)
            .strength(3.5f, 6.0f)
            .sound(SoundType.METAL)
            .requiresCorrectToolForDrops()
            .pushReaction(PushReaction.BLOCK)
            .noOcclusion()
            .dynamicShape(),
    )

    val SCRIPT_COMPUTER_PART: DeferredBlock<ScriptComputerPartBlock> = blocks.registerBlock(
        "script_computer_part",
        ::ScriptComputerPartBlock,
        BlockBehaviour.Properties.of()
            .strength(3.5f, 6.0f)
            .sound(SoundType.METAL)
            .pushReaction(PushReaction.BLOCK)
            .noOcclusion()
            .noLootTable()
            .dynamicShape(),
    )

    fun register(modBus: IEventBus) = blocks.register(modBus)
}
