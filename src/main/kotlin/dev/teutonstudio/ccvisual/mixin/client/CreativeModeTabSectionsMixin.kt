package dev.teutonstudio.ccvisual.mixin.client

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod
import com.llamalad7.mixinextras.injector.wrapoperation.Operation
import dev.teutonstudio.ccvisual.client.creative.ComputerCraftCreativeSections
import net.minecraft.world.item.CreativeModeTab
import org.spongepowered.asm.mixin.Mixin

@Mixin(CreativeModeTab::class)
abstract class CreativeModeTabSectionsMixin {
    @WrapMethod(method = ["buildContents"])
    private fun arrangeSections(parameters: CreativeModeTab.ItemDisplayParameters, original: Operation<Void>) {
        original.call(parameters)
        ComputerCraftCreativeSections.arrange(this as CreativeModeTab)
    }
}
