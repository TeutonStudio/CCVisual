@file:Suppress("NULLABILITY_MISMATCH_BASED_ON_JAVA_ANNOTATIONS")

package dev.teutonstudio.ccvisual.registry

import dev.teutonstudio.ccvisual.CCVisual
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.core.registries.Registries
import net.minecraft.world.level.block.entity.BlockEntityType
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import java.util.function.Supplier

object ModBlockEntityTypes {
    private val blockEntityTypes = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CCVisual.MOD_ID)

    val SCRIPT_COMPUTER: DeferredHolder<BlockEntityType<*>, BlockEntityType<ScriptComputerBlockEntity>> =
        blockEntityTypes.register("script_computer", Supplier {
            BlockEntityType.Builder.of(::ScriptComputerBlockEntity, ModBlocks.SCRIPT_COMPUTER.get()).build(null)
        })

    fun register(modBus: IEventBus) = blockEntityTypes.register(modBus)
}
