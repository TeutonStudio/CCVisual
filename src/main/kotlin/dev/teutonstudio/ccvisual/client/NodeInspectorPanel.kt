package dev.teutonstudio.ccvisual.client

import dev.teutonstudio.ccvisual.graph.*
import dev.teutonstudio.ccvisual.project.*
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Checkbox
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import java.util.UUID

/** Persistent property editor for the selected live graph node. */
internal class NodeInspectorPanel(private val editor: EditorScreen) : AbstractWidget(0, 0, 1, 1, Component.literal("Inspektor")) {
    private val font get() = Minecraft.getInstance().font
    private val widgets = mutableListOf<AbstractWidget>()
    private val menu = EditorMenu()
    private var feedback = ""
    private var focusedControl: AbstractWidget? = null
    private var dragging = false
    private var scroll = 0
    private val contentHeight get() = height.coerceAtLeast(300)
    private var observed: List<Any?> = emptyList()
    private var observedNode: UUID? = null
    val isMenuOpen get() = menu.isOpen
    val hasTextFocus get() = focusedControl is EditBox && focusedControl?.isFocused == true
    internal fun controls(): List<AbstractWidget> = widgets.toList()
    private fun state(): List<Any?> = listOf(editor.session.selectedDocument, editor.session.selectedFunction,
        editor.session.selectedNode, editor.currentGraph(), editor.doc()?.recordings, editor.doc()?.detached)
    private fun rememberState() { observed = state(); observedNode = editor.session.selectedNode }
    fun setBounds(left: Int, top: Int, panelWidth: Int, panelHeight: Int) {
        x = left; y = top; width = panelWidth; height = panelHeight
        scroll = scroll.coerceIn(0, contentHeight - height)
        init()
    }
    fun syncSelection() {
        if (observed != state() && (!hasTextFocus || observedNode != editor.session.selectedNode)) {
            if (observedNode != editor.session.selectedNode) { page = 0; mathInput = 0; scroll = 0 }
            init()
        }
    }
    fun focusFirstField() {
        widgets.firstOrNull { it is EditBox && it.active }?.let { focusControl(it) }
    }
    private fun clearWidgets() { widgets.clear() }
    private fun <T : AbstractWidget> addRenderableWidget(widget: T): T {
        widget.x += x; widget.y += y - scroll
        widgets.add(widget)
        return widget
    }
    private fun button(label: String, x: Int, y: Int, w: Int, selected: Boolean = false, action: () -> Unit): Button =
        addRenderableWidget(EditorButton(x, y, w.coerceAtLeast(20), label, {
            try { action() } catch (e: IllegalArgumentException) { feedback = e.message ?: "Ungültige Eingabe" }
        }, selected))
    private fun dropdown(label: String, x: Int, y: Int, w: Int, searchable: Boolean = false,
                         entries: () -> List<EditorMenu.Entry>): Button = button("$label ▾", x, y, w) {
        val options = entries().map { entry -> entry.copy(action = {
            try { entry.action() } catch (e: IllegalArgumentException) { feedback = e.message ?: "Ungültige Eingabe" }
        }) }
        val window = Minecraft.getInstance().window
        menu.open(this.x + x, this.y + y - scroll + 21,
            maxOf(w, options.maxOfOrNull { font.width(it.label) + 32 } ?: w), options,
            window.guiScaledWidth, window.guiScaledHeight, searchable)
    }
    fun renderMenus(g: GuiGraphics, mouseX: Int, mouseY: Int) { menu.render(g, font, mouseX, mouseY) }
    fun closeMenus() { menu.close() }
    override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(x, y, x + width, y + height, EditorTheme.PANEL)
        g.fill(x, y, x + 1, y + height, EditorTheme.BORDER)
        g.enableScissor(x + 1, y, x + width, y + height)
        g.drawString(font, "INSPEKTOR", x + 8, y + 10 - scroll, EditorTheme.TEXT, false)
        widgets.forEach { it.render(g, mouseX, mouseY, partialTick) }
        renderDetails(g)
        if (feedback.isNotBlank()) g.drawWordWrap(font, Component.literal(feedback), x + 8,
            y + contentHeight - (if (width < 230) 80 else 54) - scroll, width - 16, EditorTheme.MUTED)
        g.disableScissor()
        if (contentHeight > height) {
            val thumb = (height * height / contentHeight).coerceAtLeast(12)
            val thumbY = y + (height - thumb) * scroll / (contentHeight - height)
            g.fill(x + width - 3, thumbY, x + width - 1, thumbY + thumb, EditorTheme.ACCENT)
        }
    }
    private fun focusControl(control: AbstractWidget?) {
        focusedControl?.isFocused = false
        focusedControl = control
        control?.isFocused = true
        if (control != null) {
            val next = when {
                control.y < y -> scroll + control.y - y
                control.y + control.height > y + height -> scroll + control.y + control.height - y - height
                else -> scroll
            }.coerceIn(0, contentHeight - height)
            moveScroll(next)
        }
    }
    private fun moveScroll(next: Int) {
        val shift = scroll - next
        scroll = next
        widgets.forEach { it.y += shift }
    }
    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (menu.isOpen) return menu.mouseClicked(mx, my, button)
        if (!isMouseOver(mx, my)) return false
        val control = widgets.lastOrNull { it.visible && it.isMouseOver(mx, my) }
        focusControl(control)
        dragging = button == 0 && control?.mouseClicked(mx, my, button) == true
        return true
    }
    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean =
        menu.isOpen || dragging && focusedControl?.mouseDragged(mx, my, button, dx, dy) == true
    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        if (menu.isOpen) return true
        val handled = focusedControl?.mouseReleased(mx, my, button) == true
        dragging = false
        return handled || isMouseOver(mx, my)
    }
    override fun mouseScrolled(mx: Double, my: Double, scrollX: Double, scrollY: Double): Boolean {
        if (menu.isOpen) return menu.mouseScrolled(scrollY)
        if (!isMouseOver(mx, my)) return false
        val next = (scroll - (scrollY * 24).toInt()).coerceIn(0, contentHeight - height)
        moveScroll(next)
        return true
    }
    override fun keyPressed(key: Int, scan: Int, modifiers: Int): Boolean = when {
        menu.isOpen -> menu.keyPressed(key)
        key == GLFW.GLFW_KEY_TAB -> {
            val candidates = widgets.filter { it.active && it.visible }
            if (candidates.isNotEmpty()) {
                val index = candidates.indexOf(focusedControl)
                val step = if (modifiers and GLFW.GLFW_MOD_SHIFT != 0) -1 else 1
                focusControl(candidates[Math.floorMod(index + step, candidates.size)])
            }
            true
        }
        focusedControl?.keyPressed(key, scan, modifiers) == true -> true
        hasTextFocus && key in setOf(GLFW.GLFW_KEY_DELETE, GLFW.GLFW_KEY_BACKSPACE, GLFW.GLFW_KEY_SPACE,
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_F, GLFW.GLFW_KEY_INSERT) -> true
        else -> false
    }
    override fun charTyped(char: Char, modifiers: Int): Boolean =
        if (menu.isOpen) menu.charTyped(char) else focusedControl?.charTyped(char, modifiers) == true
    override fun setFocused(focused: Boolean) {
        super.setFocused(focused)
        if (!focused) { focusControl(null); dragging = false }
    }
    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
    private var tab = 1
    private var mathInput = 0
    private val mathLabels = mutableListOf<Triple<String, Int, Int>>()
    private var page = 0
    private var pageCount = 1
    fun init() {
        menu.close()
        focusedControl = null
        rememberState()
        clearWidgets()
        mathLabels.clear()
        feedback = ""
        pageCount = 1
        val doc = editor.doc() ?: return
        val graph = editor.currentGraph() ?: return
        val registry = editor.registry()
        val nodes = graph.nodes
        val index = nodes.indexOfFirst { it.id == editor.session.selectedNode }
        val node = nodes.getOrNull(index)
        val selectedTitle = node?.let { registry.resolve(it)?.title ?: it.type.value } ?: "Kein Knoten"
        dropdown("${index + 1}/${nodes.size} · $selectedTitle", 8, 32, width - 16, searchable = true) {
            nodes.mapIndexed { i, candidate -> EditorMenu.Entry("${i + 1} · ${registry.resolve(candidate)?.title ?: candidate.type.value} · ${candidate.id.toString().take(8)}", {
                editor.selectNode(candidate.id); page = 0; mathInput = 0; init()
            }, selected = candidate.id == node?.id) }
        }.also { selector ->
            selector.active = nodes.isNotEmpty()
            node?.let(registry::resolve)?.documentation?.takeIf(String::isNotBlank)?.let {
                selector.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal(it))
            }
        }
        if (editor.session.hierarchyOverview) {
            button("Kartenhierarchie verwalten", 8, 62, width - 16) { editor.show(CardHierarchyScreen(editor)) }
            return
        }
        if (editor.session.definitionOverview) {
            button("Funktionsanschlüsse bearbeiten", 8, 62, width - 16) {
                editor.session.selectedFunction = node?.id
                editor.session.definitionOverview = false
                editor.show(FunctionCardScreen(editor))
            }.active = node != null
            return
        }
        val tabWidth = (width - 24) / 3
        listOf("Aufzeichnung", "Eigenschaften", "Zuordnen").forEachIndexed { i, label ->
            button(label, 8 + i * (tabWidth + 4), 57, tabWidth, selected = tab == i) { tab = i; page = 0; init() }
        }
        if (node == null) { feedback = "Knoten auswählen, um Eigenschaften zu bearbeiten"; return }
        val rows = ((contentHeight - if (width < 230) 188 else 164) / 24).coerceAtLeast(1)
        fun paginate(size: Int, visibleRows: Int = rows) {
            pageCount = ((size + visibleRows - 1) / visibleRows).coerceAtLeast(1)
            page = page.coerceIn(0, pageCount - 1)
        }
        when (tab) {
            0 -> {
                val points = ProjectDocuments.dataPoints(node, registry)
                val stacked = width < 250
                val rowHeight = if (stacked) 46 else 24
                val recordingRows = ((contentHeight - if (width < 230) 188 else 164) / rowHeight).coerceAtLeast(1)
                paginate(points.size, recordingRows)
                points.drop(page * recordingRows).take(recordingRows).forEachIndexed { i, point ->
                    val recording = doc.recordings[node.id]?.get(point) ?: Recording()
                    val y = 100 + i * rowHeight
                    val pin = registry.resolve(node)?.pins?.filterIsInstance<DataPin>()?.find { it.id == point }
                    val label = if (pin == null) when (point) { "enter" -> "Knoten betreten"; "complete" -> "Knoten abgeschlossen"; "error" -> "Fehler"; else -> point }
                        else "${if (pin.direction == PinDirection.INPUT) "Eingang" else "Ausgang"}: ${pin.title} (${pin.dataType})"
                    button(label, 8, y, if (stacked) width - 16 else width - 176) { }.active = false
                    addRenderableWidget(Checkbox.builder(Component.literal("Log"), font).pos(if (stacked) 8 else width - 160, y + if (stacked) 22 else 0).selected(recording.log).onValueChange { _, value ->
                        val current = requireNotNull(editor.doc())
                        editor.edit(ProjectDocuments.record(current, node.id, point, current.recordings[node.id]?.get(point).orEmpty().copy(log = value), editor.registry()))
                    }.build())
                    addRenderableWidget(Checkbox.builder(Component.literal("Debug"), font).pos(if (stacked) width / 2 else width - 88, y + if (stacked) 22 else 0).selected(recording.debug).onValueChange { _, value ->
                        val current = requireNotNull(editor.doc())
                        editor.edit(ProjectDocuments.record(current, node.id, point, current.recordings[node.id]?.get(point).orEmpty().copy(debug = value), editor.registry()))
                    }.build())
                }
            }
            1 -> if (MathNodes.kind(node) != null) mathFields(node) else {
                val calledCard = registry.card(node)
                val defaults: Map<String, Any> = when {
                    calledCard != null -> mapOf("callSymbol" to calledCard.symbol, "rawArguments" to "")
                    else -> when (node.type.value) {
                        "variable.set" -> mapOf("name" to "value", "rawValue" to "nil")
                        "variable.get" -> mapOf("name" to "value")
                        "function.call" -> mapOf("function" to "print", "rawArguments" to "")
                        "function.external" -> mapOf("callSymbol" to "print", "rawArguments" to "")
                        "raw.lua" -> mapOf("code" to "")
                        "raw.section" -> mapOf("code" to "")
                        "function.return" -> mapOf("rawValues" to "")
                        "function.definition" -> mapOf("code" to "")
                        "operator.binary" -> mapOf("operator" to "+")
                        "literal.number" -> mapOf("value" to 0.0)
                        "literal.boolean" -> mapOf("value" to false)
                        "literal.string" -> mapOf("value" to "")
                        "peripheral.wrap" -> mapOf("side" to "back")
                        else -> emptyMap()
                    }
                }
                val aero = registry.aeroworks.function(node.type.value.removePrefix(AeroworksCatalog.PREFIX))
                val pinDefaults = registry.resolve(node)?.pins.orEmpty().filterIsInstance<DataPin>()
                    .filterNot { it.id == "arg.self" || aero != null && it.id == "handle" }
                    .filter { it.direction == PinDirection.INPUT }.associate { pin ->
                        val optional = pin.id.removePrefix("arg.").toIntOrNull()?.let { aero?.arguments?.getOrNull(it)?.optional } == true
                        pin.id to if (optional) "" else when (pin.dataType) { DataType.BOOLEAN -> false; DataType.NUMBER -> 0.0; DataType.INTEGER -> 0; else -> "" }
                    }
                val connectedInputs = graph.dataConnections.filter { it.to.nodeId == node.id }.map { it.to.pinId }.toSet()
                val definition = registry.resolve(node)
                val params = (pinDefaults + definition?.defaultParams.orEmpty() + defaults + node.params)
                    .filterKeys { key ->
                        !key.startsWith("lua.") && key !in setOf("sourceKey", "sourceOffset", "functionId", "unresolvedFunctionId", "branchCount", "blockKind") &&
                            (key != "value" || node.type.value != "variable.set" || "rawValue" !in defaults + node.params)
                    }.toList()
                paginate(params.size)
                if (params.isEmpty()) feedback = "Dieser Knoten besitzt keine Textparameter"
                params.drop(page * rows).take(rows).forEachIndexed { i, (key, value) ->
                    val y = 100 + i * 24
                    val connected = key in connectedInputs || key == "rawValue" && node.type.value == "variable.set" && "value" in connectedInputs
                    val title = definition?.pins?.filterIsInstance<DataPin>()?.find { it.id == key }?.title ?: when (key) {
                        "operator" -> "Operator"
                        "name" -> "Name"
                        "side" -> "Seite"
                        "nickname" -> "Spitzname"
                        else -> key
                    }
                    val label = "$title: ${value.toString().replace('\n', ' ').take(70)}${if (connected) " · verbunden" else ""}"
                    fun update(parsed: Any) {
                        val current = requireNotNull(editor.currentGraph())
                        editor.editCurrentGraph(current.copy(nodes = current.nodes.map {
                            if (it.id == node.id) it.copy(params = it.params + (key to parsed)) else it
                        }))
                    }
                    val choices: List<Any>? = when {
                        CopycatNodes.choices(node, key) != null -> CopycatNodes.choices(node, key)
                        aero != null && key.removePrefix("arg.").toIntOrNull()?.let { aero.arguments.getOrNull(it)?.let { field -> field.optional && field.type == "boolean" } } == true -> listOf("", false, true)
                        value is Boolean -> listOf(false, true)
                        node.type.value == "operator.binary" && key == "operator" -> listOf("+", "-", "*", "/", "%", "^", "..", "==", "~=", "<", "<=", ">", ">=", "and", "or")
                        node.type.value == "logic.compare" && key == "operator" -> listOf("==", "~=", "<", "<=", ">", ">=")
                        node.type.value == "cc_device.invoke" && key == "argumentCount" -> (0..16).toList()
                        node.type.value == "cc_device.invoke" && key == "returnCount" -> (1..8).toList()
                        node.type.value == "cc_device.invoke" && key == "receiver" -> listOf("peripheral", "nickname", "global", "module")
                        (node.type.value == "peripheral.wrap" || node.type.value.startsWith("redstone.")) && key == "side" -> listOf("front", "back", "left", "right", "top", "bottom")
                        else -> null
                    }
                    val control = if (choices != null) dropdown(label, 8, y, width - 16) {
                        choices.map { choice -> EditorMenu.Entry(choice.toString(), { update(choice); init() }, selected = choice == value) }
                    } else button(label, 8, y, width - 16) {
                        editor.show(TextInputScreen(editor, "${registry.resolve(node)?.title ?: node.type.value}: $key", value.toString(),
                            multiline = key in setOf("code", "rawArguments", "rawValue") || value is String && '\n' in value) { text ->
                            val pin = definition?.pins?.filterIsInstance<DataPin>()?.find { it.id == key }
                            val parsed: Any = when {
                                aero != null && pin?.luaTypes?.let { DataType.INTEGER in it && DataType.STRING in it } == true -> text.toIntOrNull() ?: text
                                aero != null && pin?.luaTypes?.let { DataType.NUMBER in it || DataType.INTEGER in it } == true && text.isBlank() -> ""
                                aero != null && pin?.luaTypes?.contains(DataType.NUMBER) == true && text.toDoubleOrNull()?.isFinite() == true -> text.toDouble()
                                aero != null && pin?.luaTypes?.contains(DataType.INTEGER) == true && text.toIntOrNull() != null -> text.toInt()
                                else -> when (value) {
                                    is Number -> {
                                        val number = requireNotNull(text.toDoubleOrNull()?.takeIf { it.isFinite() }) { "Endliche Zahl erwartet" }
                                        val integer = pin?.dataType == DataType.INTEGER
                                        require(!integer || number % 1.0 == 0.0 && number in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()) { "Ganzzahl erwartet" }
                                        if (integer) number.toInt() else number
                                    }
                                    is UUID -> UUID.fromString(text)
                                    else -> text
                                }
                            }
                            update(parsed)
                        })
                    }
                    val inputPin = definition?.pins?.filterIsInstance<DataPin>()?.find { it.id == key && it.direction == PinDirection.INPUT }
                    val requiresConnection = inputPin?.dataType in setOf(DataType.PERIPHERAL_HANDLE, DataType.VECTOR, DataType.MATRIX) || aero == null && inputPin?.dataType == DataType.TABLE || inputPin?.dataType?.let(CopycatNodes::requiresConnection) == true
                    control.active = !connected && !requiresConnection && key !in setOf("functionId", "symbol", "functionSource", "label") &&
                        (!key.startsWith("result.") && !key.startsWith("arg.") || inputPin != null)
                    if (requiresConnection) control.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal("Diesen Eingang mit einem passenden Datenknoten verbinden."))
                }
            }
            2 -> {
                paginate(doc.detached.size)
                doc.detached.drop(page * rows).take(rows).forEachIndexed { i, entry ->
                    button("Zu diesem Knoten: ${entry.source.replace('\n', ' ').take(65)}", 8, 100 + i * 24, width - 16) {
                        editor.edit(ProjectDocuments.reattach(requireNotNull(editor.doc()), entry.id, node.id, editor.registry())); init(); feedback = "Aufzeichnung zugeordnet"
                    }
                }
                if (doc.detached.isEmpty()) feedback = "Keine offenen Zuordnungen"
            }
        }
        val pagerY = contentHeight - if (width < 230) 51 else 27
        button("‹", 8, pagerY, 25) { page--; init() }.active = page > 0
        button("${page + 1}/$pageCount", 37, pagerY, 44) { }.active = false
        button("›", 85, pagerY, 25) { page++; init() }.active = page + 1 < pageCount
        dropdown("Aktionen", if (width < 230) 8 else width - 116, contentHeight - 27, if (width < 230) width - 16 else 108) {
            buildList {
                add(EditorMenu.Entry("Knoten löschen", {
                    val current = requireNotNull(editor.currentGraph())
                    val changed = current.copy(nodes = current.nodes.filterNot { it.id == node.id },
                        execConnections = current.execConnections.filterNot { it.from.nodeId == node.id || it.to.nodeId == node.id },
                        dataConnections = current.dataConnections.filterNot { it.from.nodeId == node.id || it.to.nodeId == node.id })
                    editor.editCurrentGraph(changed); editor.selectNode(null); init()
                }, enabled = node.type.value !in setOf("function.input", "function.output")))
                add(EditorMenu.Entry("Aufzeichnung zurücksetzen", {
                    val current = requireNotNull(editor.doc())
                    editor.edit(current.copy(recordings = current.recordings - node.id)); init()
                }, enabled = doc.recordings[node.id]?.values?.any { it.log || it.debug } == true))
                if (editor.card() != null) {
                    add(EditorMenu.Entry("Funktionsquelle bearbeiten", {
                        val card = requireNotNull(editor.card())
                        val original = LuaFunctionCards.functionSource(requireNotNull(editor.doc()), card.id).orEmpty()
                        editor.show(TextInputScreen(editor, "Lua-Funktion: ${card.symbol}", original, multiline = true) { replacement ->
                            val current = requireNotNull(editor.doc())
                            editor.edit(ProjectDocuments.editLua(current, LuaFunctionCards.replaceFunction(current, card.id, replacement)))
                        })
                    }))
                    add(EditorMenu.Entry("Funktionsanschlüsse", { editor.show(FunctionCardScreen(editor)) }))
                }
            }
        }
    }
    private fun mathFields(node: Node) {
        fun change(params: Map<String, Any>) {
            val current = requireNotNull(editor.currentGraph())
            val live = current.nodes.single { it.id == node.id }
            val result = MathNodes.change(current, live, params, editor.registry())
            editor.editCurrentGraph(result.graph)
            init()
            feedback = if (result.removed.isEmpty()) "Einstellungen übernommen" else
                "${result.removed.size} Verbindung(en) entfernt: " + result.removed.joinToString { "${it.to.nodeId.toString().take(8)} / ${it.to.pinId}" }
        }
        val ops = MathNodes.operations(node)
        dropdown("Operation: ${MathNodes.operationTitles[MathNodes.operation(node)]}", 8, 100, if (MathNodes.kind(node) == "number") width - 16 else (width - 24) / 2) {
            ops.map { operation -> EditorMenu.Entry(MathNodes.operationTitles[operation] ?: operation,
                { page = 0; change(mapOf("operation" to operation)) }, selected = MathNodes.operation(node) == operation) }
        }
        if (MathNodes.kind(node) != "number") dropdown("Dimension: ${MathNodes.dimension(node)}", width / 2, 100, width / 2 - 8) {
            val dimensions = if (MathNodes.kind(node) == "vector") listOf(2, 3) else listOf(2, 3, 4)
            dimensions.map { dimension -> EditorMenu.Entry(dimension.toString(),
                { page = 0; change(mapOf("dimension" to dimension)) }, selected = MathNodes.dimension(node) == dimension) }
        }
        val inputs = MathNodes.inputs(node)
        mathInput = mathInput.coerceIn(0, inputs.lastIndex)
        val pin = inputs[mathInput]
        val connected = editor.currentGraph()!!.dataConnections.any { it.to == PinRef(node.id, pin.id) }
        dropdown("Eingang ${pin.title} (${pin.dataType}) · ${if (connected) "verbunden" else "Festwert"}", 8, 125, width - 16) {
            inputs.mapIndexed { index, input -> EditorMenu.Entry("${input.title} (${input.dataType})", {
                mathInput = index; page = 0; init()
            }, selected = index == mathInput) }
        }
        val columns = when (pin.dataType) { DataType.VECTOR, DataType.MATRIX -> pin.dimension!!; else -> 1 }
        val cellWidth = ((width - 24) / columns).coerceAtLeast(30)
        val keys = MathNodes.keys(pin)
        val matrixRows = (keys.size + columns - 1) / columns
        val visibleRows = ((contentHeight - if (width < 230) 238 else 214) / 34).coerceAtLeast(1)
        pageCount = ((matrixRows + visibleRows - 1) / visibleRows).coerceAtLeast(1)
        page = page.coerceIn(0, pageCount - 1)
        val invalid = mutableSetOf<String>()
        keys.withIndex().drop(page * visibleRows * columns).take(visibleRows * columns).forEach { (index, key) ->
            val row = index / columns; val col = index % columns
            val x = 8 + col * cellWidth; val y = 165 + (row - page * visibleRows) * 34
            val label = when (pin.dataType) { DataType.VECTOR -> listOf("X", "Y", "Z")[col]; DataType.MATRIX -> "${row + 1},${col + 1}"; else -> pin.title }
            mathLabels += Triple(label, x, y - 11)
            addRenderableWidget(EditBox(font, x, y, cellWidth - 6, 20, Component.literal("${node.id} / ${pin.id} / $label")).also { field ->
                field.setMaxLength(40)
                field.value = (node.params[key] ?: 0.0).toString()
                field.setResponder { text ->
                    val number = text.toDoubleOrNull()?.takeIf { it.isFinite() }
                    if (number == null) {
                        invalid += key; field.setTextColor(0xffff7777.toInt())
                        feedback = "Eingang ${pin.id} [$label]: endliche Zahl erwartet"
                    } else {
                        invalid -= key; field.setTextColor(EditorTheme.TEXT)
                        val current = requireNotNull(editor.currentGraph())
                        editor.editCurrentGraph(current.copy(nodes = current.nodes.map {
                            if (it.id == node.id) it.copy(params = it.params + (key to number)) else it
                        }))
                        rememberState()
                        if (invalid.isEmpty()) feedback = if (connected) "Festwert übernommen; Verbindung hat Vorrang" else "Festwert übernommen"
                    }
                }
            })
        }
    }
    private fun renderDetails(g: GuiGraphics) {
        mathLabels.forEach { (label, x, y) -> g.drawString(font, label, this.x + x, this.y + y - scroll, EditorTheme.MUTED, false) }
        val doc = editor.doc()
        val node = editor.currentGraph()?.nodes?.find { it.id == editor.session.selectedNode }
        val context = editor.card()?.qualifiedName?.let { " · $it" }.orEmpty()
        g.drawString(font, font.plainSubstrByWidth("${doc?.path}$context · ${node?.id?.toString()?.take(8) ?: "—"}", width - 16), x + 8, y + 84 - scroll, EditorTheme.ACCENT, false)
    }
    private fun Recording?.orEmpty() = this ?: Recording()
}
