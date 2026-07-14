package dev.teutonstudio.ccvisual.mixin.client

import net.minecraft.client.gui.components.MultiLineEditBox
import net.minecraft.client.gui.components.MultilineTextField
import org.spongepowered.asm.mixin.Mixin
import org.spongepowered.asm.mixin.gen.Accessor

@Mixin(MultiLineEditBox::class)
interface MultiLineEditBoxAccessor {
    @Accessor("textField")
    fun ccvisual_textField(): MultilineTextField
}
