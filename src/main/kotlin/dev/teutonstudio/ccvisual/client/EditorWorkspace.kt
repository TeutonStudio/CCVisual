package dev.teutonstudio.ccvisual.client

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.math.Axis
import dan200.computercraft.client.gui.GuiSprites
import dan200.computercraft.shared.computer.core.ComputerFamily
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Renderable
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.narration.NarratableEntry
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.opengl.GL11

internal enum class Workspace(val label: String, val symbol: String) {
    PROJECT("Projektübersicht", "Ü"), GRAPH("Graph", "G"), LUA("Lua", "L"),
    FILES("Dateien", "D"), PACKAGE("Graphpaket", "P"), VERSIONS("Versionen", "V"),
    TRANSFER("Transfer", "T"),
}

internal data class WorkspaceBounds(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right get() = x + width
    val bottom get() = y + height

    fun contains(px: Double, py: Double) = px >= x && px < right && py >= y && py < bottom

    fun modal() = WorkspaceBounds(
        x + ((width - 510) / 2).coerceAtLeast(0),
        y + ((height - 350) / 2).coerceAtLeast(0),
        width.coerceAtMost(510), height.coerceAtMost(350),
    )
}

internal class EditorWorkspaceLayout(screenWidth: Int, screenHeight: Int) {
    private val margin = if (screenWidth >= 280) 24 else 19
    val frame = WorkspaceBounds(margin, 24, (screenWidth - margin * 2).coerceAtLeast(24), (screenHeight - 33).coerceAtLeast(40))
    val inner = WorkspaceBounds(frame.x + 12, frame.y + 12, frame.width - 24, frame.height - 24)
    val toolbarY = inner.y
    val statusY = inner.bottom - 12
    val content = WorkspaceBounds(inner.x, inner.y + 24, inner.width, (statusY - inner.y - 25).coerceAtLeast(25))
    val overlayInspector get() = content.width < 465
    val inspectorWidth get() = (content.width * 0.39).toInt().coerceIn(145, 300).coerceAtMost(content.width)

    fun draw(g: GuiGraphics) {
        g.fill(0, 0, g.guiWidth(), g.guiHeight(), EditorTheme.BACKDROP)
        g.blitSprite(GuiSprites.getComputerTextures(ComputerFamily.ADVANCED).border(), frame.x, frame.y, frame.width, frame.height)
        g.fill(inner.x, inner.y, inner.right, inner.bottom, EditorTheme.BACKGROUND)
        g.fill(inner.x, statusY - 1, inner.right, statusY, EditorTheme.BORDER)
    }
}

internal enum class TabEdge { LEFT, RIGHT, TOP }

internal class WorkspaceTab(
    x: Int, y: Int, label: String, private val symbol: String, private val edge: TabEdge,
    private val selected: () -> Boolean = { false }, action: () -> Unit,
) : Button(x, y, if (edge == TabEdge.TOP) 22 else 17, if (edge == TabEdge.TOP) 17 else 22,
    Component.literal(label), { action() }, DEFAULT_NARRATION) {
    init { tooltip = Tooltip.create(message) }

    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, delta: Float) {
        val sprite = GuiSprites.getComputerTextures(ComputerFamily.ADVANCED).sidebar()
        if (sprite == null) EditorTheme.bevel(g, x, y, width, height, EditorTheme.RAISED)
        else if (edge == TabEdge.LEFT) g.blitSprite(sprite, x, y, width, height)
        else {
            g.flush()
            val cull = GL11.glIsEnabled(GL11.GL_CULL_FACE)
            RenderSystem.disableCull()
            val pose = g.pose()
            pose.pushPose()
            try {
                pose.translate((x + width).toFloat(), y.toFloat(), 0f)
                if (edge == TabEdge.TOP) {
                    pose.mulPose(Axis.ZP.rotationDegrees(90f))
                    g.blitSprite(sprite, 0, 0, height, width)
                } else {
                    pose.scale(-1f, 1f, 1f)
                    g.blitSprite(sprite, 0, 0, width, height)
                }
                g.flush()
            } finally {
                pose.popPose()
                if (cull) RenderSystem.enableCull()
            }
        }
        val font = Minecraft.getInstance().font
        val marked = selected()
        val color = when {
            !active -> EditorTheme.DISABLED
            isHoveredOrFocused -> EditorTheme.TEXT
            marked -> EditorTheme.TEXT
            else -> 0xff333126.toInt()
        }
        g.drawString(font, symbol, x + (width - font.width(symbol)) / 2, y + (height - 8) / 2, color, false)
        if (marked) when (edge) {
            TabEdge.TOP -> g.fill(x + 5, y + height - 2, x + width - 5, y + height, EditorTheme.ACCENT)
            TabEdge.LEFT -> g.fill(x + width - 2, y + 4, x + width, y + height - 4, EditorTheme.ACCENT)
            TabEdge.RIGHT -> g.fill(x, y + 4, x + 2, y + height - 4, EditorTheme.ACCENT)
        }
        if (isFocused && active) g.renderOutline(x, y, width, height, EditorTheme.TEXT)
    }
}

/** A local layout and its own focus chain, hosted inside the one Minecraft editor screen. */
internal abstract class WorkspacePage(protected val editor: EditorScreen, title: String) : Screen(Component.literal(title)) {
    internal var bounds = WorkspaceBounds(0, 0, 0, 0)
        private set
    internal open val capturesPointer: Boolean get() = isDragging
    internal open val menuOpen: Boolean get() = false
    internal open val status: String get() = ""

    internal fun mount(client: Minecraft, area: WorkspaceBounds) {
        minecraft = client
        font = client.font
        width = area.width
        height = area.height
        bounds = area
        focused = null
        isDragging = false
        clearWidgets()
        init()
    }

    protected final override fun <T> addRenderableWidget(widget: T): T where T : GuiEventListener, T : Renderable, T : NarratableEntry {
        if (widget is AbstractWidget) widget.setPosition(bounds.x + widget.x, bounds.y + widget.y)
        return super.addRenderableWidget(widget)
    }

    protected fun <T> addPlacedWidget(widget: T): T where T : GuiEventListener, T : Renderable, T : NarratableEntry =
        super.addRenderableWidget(widget)

    protected fun localDrawing(g: GuiGraphics, draw: () -> Unit) {
        g.pose().pushPose()
        g.pose().translate(bounds.x.toFloat(), bounds.y.toFloat(), 0f)
        try { draw() } finally { g.pose().popPose() }
    }

    internal open fun flushEdits() {}
    internal open fun renderMenus(g: GuiGraphics, mx: Int, my: Int) {}
    override fun onClose() = editor.backFrom(this)
    override fun isPauseScreen() = false
    final override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) = Unit
}
