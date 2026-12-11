package dev.teutonstudio.ccvisual.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

/** Shared visual language for the graph, its controls and the project dialogs. */
internal object EditorTheme {
    val BACKDROP = 0xff111111.toInt()
    val BACKGROUND = 0xff151515.toInt()
    val PANEL = 0xff262626.toInt()
    val RAISED = 0xff484848.toInt()
    val BORDER = 0xff545454.toInt()
    val TEXT = 0xfff0f0f0.toInt()
    val MUTED = 0xffb3b3b3.toInt()
    val DISABLED = 0xff777777.toInt()
    val ACCENT = 0xfff2d96b.toInt()
    val SELECTED = 0xff514b32.toInt()
    val ACTION = 0xff8ed17a.toInt()
    val WARNING = 0xfff28b82.toInt()
    private val EDGE_LIGHT = 0xff9a9a9a.toInt()
    private val EDGE_DARK = 0xff111111.toInt()

    fun bevel(g: GuiGraphics, x: Int, y: Int, width: Int, height: Int, color: Int, inset: Boolean = false) {
        if (width < 3 || height < 3) return
        val top = if (inset) EDGE_DARK else EDGE_LIGHT
        val bottom = if (inset) EDGE_LIGHT else EDGE_DARK
        g.fill(x, y, x + width, y + height, color)
        g.fill(x, y, x + width, y + 1, top)
        g.fill(x, y + 1, x + 1, y + height - 1, top)
        g.fill(x, y + height - 1, x + width, y + height, bottom)
        g.fill(x + width - 1, y + 1, x + width, y + height, bottom)
    }

    fun text(font: Font, value: String, width: Int): String =
        if (font.width(value) <= width) value else font.plainSubstrByWidth(value, (width - font.width("…")).coerceAtLeast(0)) + "…"
}

internal class EditorButton(
    x: Int, y: Int, width: Int, label: String, action: () -> Unit, var selected: Boolean = false,
    private val symbol: String? = null, private val primary: Boolean = false, height: Int = 20,
) : Button(x, y, width, height, Component.literal(label), { action() }, DEFAULT_NARRATION) {
    init {
        if (symbol != null || Minecraft.getInstance().font.width(label) > width - 10) tooltip = Tooltip.create(message)
    }

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val focused = isHoveredOrFocused && active
        val fill = when {
            !active -> EditorTheme.PANEL
            selected -> EditorTheme.SELECTED
            focused -> 0xff656565.toInt()
            else -> EditorTheme.RAISED
        }
        EditorTheme.bevel(g, x, y, width, height, fill, selected)
        if (active && (selected || primary)) {
            g.fill(x + 2, y + height - 2, x + width - 2, y + height - 1,
                if (primary) EditorTheme.ACTION else EditorTheme.ACCENT)
        }
        if (focused) g.renderOutline(x, y, width, height, EditorTheme.TEXT)
        val font = Minecraft.getInstance().font
        val label = EditorTheme.text(font, symbol ?: message.string, (width - 6).coerceAtLeast(0))
        g.drawString(font, label, x + (width - font.width(label)) / 2, y + (height - 8) / 2,
            if (active) EditorTheme.TEXT else EditorTheme.DISABLED, false)
    }
}

/** One popup implementation for finite choices, toolbar actions and the node catalog. */
internal class EditorMenu {
    data class Entry(val label: String, val action: () -> Unit, val enabled: Boolean = true, val selected: Boolean = false)

    var isOpen = false
        private set
    private var entries = emptyList<Entry>()
    private var searchable = false
    private var query = ""
    private var left = 0
    private var top = 0
    private var width = 180
    private var rows = 1
    private var scroll = 0
    private var cursor = 0
    private val header get() = if (searchable) 25 else 0
    private val filtered get() = if (query.isBlank()) entries else {
        val words = query.trim().split(Regex("\\s+"))
        entries.filter { entry -> words.all { entry.label.contains(it, ignoreCase = true) } }
    }
    private val height get() = header + rows * ROW_HEIGHT + 6

    fun open(anchorX: Int, anchorY: Int, width: Int, entries: List<Entry>, screenWidth: Int, screenHeight: Int, searchable: Boolean = false) {
        this.entries = entries
        this.searchable = searchable
        query = ""
        this.width = width.coerceAtMost((screenWidth - 8).coerceAtLeast(32))
        rows = entries.size.coerceAtLeast(1).coerceAtMost(minOf(12, ((screenHeight - 16 - header) / ROW_HEIGHT).coerceAtLeast(1)))
        left = anchorX.coerceIn(4, (screenWidth - this.width - 4).coerceAtLeast(4))
        top = anchorY.coerceIn(4, (screenHeight - height - 4).coerceAtLeast(4))
        cursor = entries.indexOfFirst { it.selected && it.enabled }.takeIf { it >= 0 }
            ?: entries.indexOfFirst { it.enabled }.coerceAtLeast(0)
        scroll = (cursor - rows + 1).coerceAtLeast(0)
        isOpen = true
    }

    fun close() { isOpen = false }

    fun render(g: GuiGraphics, font: Font, mouseX: Int, mouseY: Int) {
        if (!isOpen) return
        val items = filtered
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 500f)
        g.fill(left + 3, top + 3, left + width + 3, top + height + 3, 0x99000000.toInt())
        g.fill(left, top, left + width, top + height, EditorTheme.BORDER)
        g.fill(left + 1, top + 1, left + width - 1, top + height - 1, EditorTheme.PANEL)
        if (searchable) {
            g.fill(left + 4, top + 4, left + width - 4, top + 23, EditorTheme.BACKGROUND)
            g.drawString(font, EditorTheme.text(font, if (query.isEmpty()) "Suchen …" else "$query│", width - 18),
                left + 8, top + 9, if (query.isEmpty()) EditorTheme.MUTED else EditorTheme.TEXT, false)
        }
        if (items.isEmpty()) g.drawString(font, "Keine Treffer", left + 9, top + header + 8, EditorTheme.MUTED, false)
        items.drop(scroll).take(rows).forEachIndexed { row, entry ->
            val index = row + scroll
            val rowY = top + header + 3 + row * ROW_HEIGHT
            val hovered = mouseX in left until left + width && mouseY in rowY until rowY + ROW_HEIGHT
            if (entry.enabled && (hovered || index == cursor)) g.fill(left + 3, rowY, left + width - 3, rowY + ROW_HEIGHT, EditorTheme.SELECTED)
            if (entry.selected) g.drawString(font, "•", left + 7, rowY + 6, EditorTheme.ACCENT, false)
            g.drawString(font, EditorTheme.text(font, entry.label, width - 30), left + 18, rowY + 6,
                if (entry.enabled) EditorTheme.TEXT else EditorTheme.MUTED, false)
        }
        if (items.size > rows) {
            val track = rows * ROW_HEIGHT
            val thumb = (track * rows / items.size).coerceAtLeast(8)
            val thumbY = top + header + 3 + (track - thumb) * scroll / (items.size - rows)
            g.fill(left + width - 4, thumbY, left + width - 2, thumbY + thumb, EditorTheme.ACCENT)
        }
        g.pose().popPose()
    }

    /** An outside click dismisses and is consumed, so it cannot also edit the graph. */
    fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (!isOpen) return false
        if (mx < left || mx >= left + width || my < top || my >= top + height) { close(); return true }
        if (button != 0) { close(); return true }
        if (my >= top + header + 3) {
            val row = ((my - top - header - 3) / ROW_HEIGHT).toInt()
            if (row in 0 until rows) filtered.getOrNull(scroll + row)?.takeIf { it.enabled }?.let { entry ->
                close()
                entry.action()
            }
        }
        return true
    }

    fun mouseScrolled(scrollY: Double): Boolean {
        if (!isOpen) return false
        scroll = (scroll - scrollY.toInt() * 3).coerceIn(0, (filtered.size - rows).coerceAtLeast(0))
        return true
    }

    fun keyPressed(key: Int): Boolean {
        if (!isOpen) return false
        val items = filtered
        when (key) {
            GLFW.GLFW_KEY_ESCAPE -> close()
            GLFW.GLFW_KEY_BACKSPACE -> if (searchable && query.isNotEmpty()) { query = query.dropLast(1); resetFilter() }
            GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_UP -> {
                if (items.isNotEmpty()) {
                    val step = if (key == GLFW.GLFW_KEY_DOWN) 1 else -1
                    var next = cursor
                    for (attempt in items.indices) {
                        next = Math.floorMod(next + step, items.size)
                        if (items[next].enabled) { cursor = next; break }
                    }
                    if (cursor < scroll) scroll = cursor
                    if (cursor >= scroll + rows) scroll = cursor - rows + 1
                }
            }
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> items.getOrNull(cursor)?.takeIf { it.enabled }?.let { close(); it.action() }
            GLFW.GLFW_KEY_HOME -> { cursor = items.indexOfFirst { it.enabled }.coerceAtLeast(0); scroll = 0 }
            GLFW.GLFW_KEY_END -> {
                cursor = items.indexOfLast { it.enabled }.coerceAtLeast(0)
                scroll = (cursor - rows + 1).coerceAtLeast(0)
            }
            GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_KEY_PAGE_DOWN -> {
                val step = if (key == GLFW.GLFW_KEY_PAGE_DOWN) 1 else -1
                var next = (cursor + step * rows).coerceIn(0, (items.size - 1).coerceAtLeast(0))
                while (next in items.indices && !items[next].enabled) next += step
                if (next in items.indices) cursor = next
                scroll = (cursor - rows + 1).coerceIn(0, (items.size - rows).coerceAtLeast(0))
            }
        }
        return true
    }

    fun charTyped(char: Char): Boolean {
        if (!isOpen) return false
        if (searchable && !char.isISOControl() && query.length < 80) { query += char; resetFilter() }
        return true
    }

    private fun resetFilter() { scroll = 0; cursor = filtered.indexOfFirst { it.enabled }.coerceAtLeast(0) }

    companion object { private const val ROW_HEIGHT = 22 }
}
