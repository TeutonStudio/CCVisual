package dev.teutonstudio.ccvisual.mixin.client

import net.minecraft.client.gui.components.MultilineTextField
import org.spongepowered.asm.mixin.Mixin
import org.spongepowered.asm.mixin.gen.Accessor

@Mixin(MultilineTextField::class)
interface MultilineTextFieldAccessor {
    @Accessor("selectCursor")
    fun ccvisual_selectCursor(): Int
}
