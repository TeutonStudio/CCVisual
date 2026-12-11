package dev.teutonstudio.ccvisual.project

import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import java.util.UUID

/** Items carry a world-local project reference; all project contents remain in world SavedData. */
object ProjectItemReference {
    const val KEY = "ccvisualProjectId"

    fun encode(id: UUID): CompoundTag = CompoundTag().also { it.putUUID(KEY, id) }
    fun decode(tag: CompoundTag): UUID? = if (tag.hasUUID(KEY)) tag.getUUID(KEY) else null
    fun read(stack: ItemStack): UUID? = decode(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag())
}
