package dev.teutonstudio.ccvisual.client.creative

import dev.teutonstudio.ccvisual.CCVisual
import dev.teutonstudio.ccvisual.mixin.client.CreativeModeInventoryScreenAccessor
import dev.teutonstudio.ccvisual.mixin.client.CreativeModeTabAccessor
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.ItemStack
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.ModList
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.ScreenEvent
import kotlin.math.roundToInt

@EventBusSubscriber(modid = CCVisual.MOD_ID, value = [net.neoforged.api.distmarker.Dist.CLIENT])
object ComputerCraftCreativeSections {
    private const val COLUMNS = 9
    private const val VISIBLE_ROWS = 5
    private const val BANNER_WIDTH = 162
    private const val BANNER_HEIGHT = 18
    private val tabId = ResourceLocation.fromNamespaceAndPath("computercraft", "tab")
    private val sectionRows = linkedMapOf<Section, Int>()

    fun arrange(tab: CreativeModeTab) {
        if (BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab) != tabId) return
        val remaining = tab.displayItems.filterNot(ItemStack::isEmpty).toMutableList()
        val arranged = mutableListOf<ItemStack>()
        sectionRows.clear()
        SECTIONS.forEach { section ->
            if (section.requiredMods.isNotEmpty() && section.requiredMods.none(ModList.get()::isLoaded)) return@forEach
            val items = remaining.filter { BuiltInRegistries.ITEM.getKey(it.item).namespace in section.namespaces }
            remaining.removeAll(items.toSet())
            appendSection(arranged, section, items)
        }
        // Preserve contributions from unknown add-ons instead of silently hiding them.
        if (remaining.isNotEmpty()) appendItems(arranged, remaining)
        (tab as CreativeModeTabAccessor).ccvisual_setDisplayItems(arranged)
    }

    @SubscribeEvent
    fun renderSections(event: ScreenEvent.Render.Post) {
        val screen = event.screen as? CreativeModeInventoryScreen ?: return
        val tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(tabId) ?: return
        if (screen.menu.items != tab.displayItems.toList()) return
        val scroll = (screen as CreativeModeInventoryScreenAccessor).ccvisual_getScrollOffset()
        val rows = (Mth.positiveCeilDiv(screen.menu.items.size, COLUMNS) - VISIBLE_ROWS).coerceAtLeast(0)
        val currentRow = (scroll * rows).roundToInt().coerceAtLeast(0)
        val left = screen.guiLeft + 8
        val top = screen.guiTop + 17
        sectionRows.forEach { (section, absoluteRow) ->
            val visibleRow = absoluteRow - currentRow
            if (visibleRow !in 0 until VISIBLE_ROWS) return@forEach
            val y = top + visibleRow * BANNER_HEIGHT
            event.guiGraphics.fill(left, y, left + BANNER_WIDTH, y + BANNER_HEIGHT, section.background)
            event.guiGraphics.fill(left, y, left + 3, y + BANNER_HEIGHT, section.accent)
            event.guiGraphics.drawString(screen.minecraft!!.font, Component.literal(section.title), left + 7, y + 5, 0xffffffff.toInt(), true)
        }
    }

    private fun appendSection(target: MutableList<ItemStack>, section: Section, items: List<ItemStack>) {
        if (items.isEmpty()) return
        sectionRows[section] = target.size / COLUMNS
        repeat(COLUMNS) { target += ItemStack.EMPTY }
        appendItems(target, items)
    }

    private fun appendItems(target: MutableList<ItemStack>, items: List<ItemStack>) {
        target += items
        while (target.size % COLUMNS != 0) target += ItemStack.EMPTY
    }

    private data class Section(
        val title: String,
        val namespaces: Set<String>,
        val requiredMods: Set<String> = emptySet(),
        val background: Int,
        val accent: Int,
    )

    private val SECTIONS = listOf(
        Section("CC: Tweaked", setOf("computercraft"), background = 0xff30214b.toInt(), accent = 0xffd6b5ff.toInt()),
        Section("CC: Visual", setOf(CCVisual.MOD_ID), background = 0xff1f4b59.toInt(), accent = 0xff79d7ee.toInt()),
        Section("CC: Terminals", setOf("cc_terminals", "ccterminals"), setOf("cc_terminals", "ccterminals"), 0xff3d3820.toInt(), 0xffffdf6d.toInt()),
        Section("CC: Androids", setOf("cc_androids"), setOf("cc_androids"), 0xff29442c.toInt(), 0xff86e38d.toInt()),
        Section("CC: C Bridge", setOf("cc_c_bridge", "cccbridge", "cbridge"), setOf("cc_c_bridge", "cccbridge", "cbridge"), 0xff4b2525.toInt(), 0xffff8a8a.toInt()),
    )
}
