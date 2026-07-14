package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.mixin.client.MultiLineEditBoxAccessor
import dev.teutonstudio.ccvisual.mixin.client.MultilineTextFieldAccessor
import net.minecraft.Util
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.MultiLineEditBox
import net.minecraft.client.renderer.RenderType
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style

class LuaEditorWidget(
    private val editorFont: Font, x: Int, y: Int, width: Int, height: Int,
) : MultiLineEditBox(editorFont, x + GUTTER_WIDTH, y, width - GUTTER_WIDTH, height, Component.literal("Lua"), Component.literal("Lua code")) {
    private data class Line(val start: Int, val end: Int, val number: Int, val firstWrap: Boolean)

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(x - GUTTER_WIDTH, y, x, y + height, 0xff17191d.toInt())
        super.renderWidget(g, mouseX, mouseY, partialTick)
        g.enableScissor(x - GUTTER_WIDTH, y + 1, x, y + height - 1)
        val scroll = scrollAmount().toInt()
        displayLines(value).forEachIndexed { index, line ->
            if (line.firstWrap) {
                val label = line.number.toString()
                g.drawString(editorFont, label, x - 6 - editorFont.width(label), y + 4 + index * LINE_HEIGHT - scroll, 0xff6f7782.toInt(), false)
            }
        }
        g.disableScissor()
    }

    override fun renderContents(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val source = value
        val field = (this as MultiLineEditBoxAccessor).ccvisual_textField()
        val lines = displayLines(source)
        val tokens = LuaTokenizer.tokenize(source)
        val cursor = field.cursor()
        val blink = isFocused && (Util.getMillis() / 300L) % 2L == 0L
        val selectionCursor = (field as MultilineTextFieldAccessor).ccvisual_selectCursor()
        val selectionStart = minOf(cursor, selectionCursor)
        val selectionEnd = maxOf(cursor, selectionCursor)
        val baseX = x + innerPadding()

        lines.forEachIndexed { index, line ->
            val lineY = y + innerPadding() + index * LINE_HEIGHT
            if (!withinContentAreaTopBottom(lineY, lineY + LINE_HEIGHT)) return@forEachIndexed
            if (selectionStart < line.end && selectionEnd > line.start) {
                val from = maxOf(selectionStart, line.start)
                val to = minOf(selectionEnd, line.end)
                val left = baseX + editorFont.width(source.substring(line.start, from))
                val right = baseX + editorFont.width(source.substring(line.start, to))
                g.fill(RenderType.guiTextHighlight(), left, lineY, right, lineY + LINE_HEIGHT, 0xff0000ff.toInt())
            }
            var position = line.start
            tokens.filter { it.end > line.start && it.start < line.end }.forEach { token ->
                val tokenStart = maxOf(token.start, line.start)
                val tokenEnd = minOf(token.end, line.end)
                if (position < tokenStart) drawSegment(g, source, position, tokenStart, line.start, baseX, lineY, TEXT)
                drawSegment(g, source, tokenStart, tokenEnd, line.start, baseX, lineY, color(token.kind))
                position = maxOf(position, tokenEnd)
            }
            if (position < line.end) drawSegment(g, source, position, line.end, line.start, baseX, lineY, TEXT)
            if (blink && cursor in line.start..line.end) {
                val cursorX = baseX + editorFont.width(source.substring(line.start, cursor))
                g.fill(cursorX, lineY - 1, cursorX + 1, lineY + LINE_HEIGHT, 0xffd8dee9.toInt())
            }
        }
    }

    private fun drawSegment(g: GuiGraphics, source: String, from: Int, to: Int, lineStart: Int, baseX: Int, y: Int, color: Int) {
        if (from >= to) return
        val drawX = baseX + editorFont.width(source.substring(lineStart, from))
        g.drawString(editorFont, source.substring(from, to), drawX, y, color, false)
    }

    private fun displayLines(source: String): List<Line> {
        val result = mutableListOf<Line>()
        var number = 1
        editorFont.splitter.splitLines(source, width - totalInnerPadding(), Style.EMPTY, false) { _, begin, end ->
            val first = begin == 0 || source.getOrNull(begin - 1) == '\n'
            if (first && result.isNotEmpty()) number++
            result += Line(begin, end, number, first)
        }
        if (result.isEmpty()) result += Line(0, 0, 1, true)
        if (source.endsWith('\n')) result += Line(source.length, source.length, number + 1, true)
        return result
    }

    private fun color(kind: LuaTokenizer.Kind) = when (kind) {
        LuaTokenizer.Kind.KEYWORD -> 0xffc586c0.toInt()
        LuaTokenizer.Kind.STRING -> 0xffce9178.toInt()
        LuaTokenizer.Kind.COMMENT -> 0xff6a9955.toInt()
        LuaTokenizer.Kind.NUMBER -> 0xffb5cea8.toInt()
    }

    companion object {
        private const val GUTTER_WIDTH = 34
        private const val LINE_HEIGHT = 9
        private val TEXT = 0xffd4d4d4.toInt()
    }
}
