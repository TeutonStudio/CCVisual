package dev.teutonstudio.ccvisual.graph

/** Typed building blocks for programs authored without writing Lua. */
object StandardNodes {
    private fun input(id: String, title: String, type: DataType) = DataPin(id, title, PinDirection.INPUT, type)
    private fun output(id: String, title: String, type: DataType) = DataPin(id, title, PinDirection.OUTPUT, type)
    private val flow = listOf(ExecPin("in", "Eingang", PinDirection.INPUT), ExecPin("next", "Weiter", PinDirection.OUTPUT))
    private fun node(id: String, title: String, category: String, pins: List<Pin>, defaults: Map<String, Any> = emptyMap(), documentation: String) =
        NodeTypeDefinition(NodeTypeId(id), title, category, pins, "", documentation, defaults)

    private val definitions = listOf(
        node("control.forever", "Endlosschleife", "Ablauf", flow + ExecPin("body", "Wiederholen", PinDirection.OUTPUT),
            documentation = "Wiederholt den Ablauf. In jedem Durchlauf auf ein Ereignis warten oder eine Pause einfügen, damit der Computer andere Aufgaben ausführen kann."),
        node("control.repeat", "Wiederholen", "Ablauf", flow + listOf(input("count", "Anzahl", DataType.NUMBER), ExecPin("body", "Durchlauf", PinDirection.OUTPUT)), mapOf("count" to 10.0),
            "Führt den Ablauf die angegebene Anzahl aus. Die Anzahl wird zu Beginn einmal ausgewertet; Nachkommastellen werden abgerundet."),
        node("control.sleep", "Warten", "Ablauf", flow + input("seconds", "Sekunden", DataType.NUMBER), mapOf("seconds" to 1.0),
            "Pausiert diesen Ablauf für die angegebene Zeit. Andere parallele Programme können weiterlaufen."),
        node("terminal.print", "Text ausgeben", "Terminal", flow + input("value", "Text / Wert", DataType.ANY), mapOf("value" to "Hallo Minecraft!"),
            "Gibt einen Wert auf dem Computerbildschirm aus und beginnt eine neue Zeile."),
        node("terminal.write", "Text schreiben", "Terminal", flow + input("value", "Text / Wert", DataType.ANY), mapOf("value" to ""),
            "Schreibt einen Wert ohne Zeilenumbruch auf den Computerbildschirm."),
        node("terminal.read", "Texteingabe", "Terminal", flow + output("text", "Eingegebener Text", DataType.STRING),
            documentation = "Wartet auf eine mit Enter abgeschlossene Eingabe. Den Text im nachfolgenden Ablauf verwenden."),
        node("terminal.clear", "Bildschirm leeren", "Terminal", flow,
            documentation = "Leert den Bildschirm und setzt den Cursor auf die erste Zeile und Spalte."),
        node("event.wait", "Ereignis abwarten", "Ereignisse", flow + input("filter", "Ereignis (leer = alle)", DataType.STRING) +
            output("event", "Ereignisname", DataType.STRING) + (1..5).map { output("arg$it", "Argument $it", DataType.ANY) }, mapOf("filter" to ""),
            "Wartet auf ein ComputerCraft-Ereignis, z. B. redstone, timer oder monitor_touch. Leer empfängt alle Ereignisse. Strg+T beendet das Programm weiterhin."),
        node("cc_device.names", "Erreichbare Peripherals", "Peripherie", listOf(output("names", "Adressen", DataType.TABLE)),
            documentation = "Liest alle vom ausführenden Computer sichtbaren Peripheral-Adressen. Peripheral Link verwendet die von TeutonLib bereitgestellte peripheral-API."),
        node("cc_device.methods", "Peripheral-Methoden", "Peripherie",
            listOf(input("address", "Peripheral-Adresse", DataType.STRING), output("methods", "Methodennamen", DataType.TABLE)), mapOf("address" to "back"),
            "Liest die tatsächliche CC-Methodenliste einschließlich dynamischer und über Peripheral Link freigegebener Methoden."),
        node("cc_device.invoke", "CC-Erweiterung aufrufen", "Peripherie", flow,
            mapOf("receiver" to "peripheral", "address" to "back", "api" to "", "method" to "getName", "argumentCount" to 0, "returnCount" to 1),
            "Ruft eine Peripheral-Methode, einen TeutonLib-Spitznamen oder eine globale beziehungsweise per require geladene Lua-API auf. Argumente und Rückgaben lassen sich im Inspektor einstellen."),
        node("timer.start", "Timer starten", "Ereignisse", flow + listOf(input("seconds", "Sekunden", DataType.NUMBER), output("timer", "Timer-ID", DataType.NUMBER)), mapOf("seconds" to 1.0),
            "Startet einen einmaligen Timer und liefert seine ID. Timer abwarten wartet gezielt auf diese ID."),
        node("timer.wait", "Timer abwarten", "Ereignisse", flow + input("timer", "Timer-ID", DataType.NUMBER), mapOf("timer" to 0.0),
            "Wartet auf genau diese Timer-ID; Ereignisse anderer Timer beenden das Warten nicht."),
        node("timer.cancel", "Timer abbrechen", "Ereignisse", flow + input("timer", "Timer-ID", DataType.NUMBER), mapOf("timer" to 0.0),
            "Bricht einen zuvor gestarteten Timer ab."),
        node("redstone.get_input", "Redstone-Eingang", "Redstone", listOf(input("side", "Seite", DataType.STRING), output("value", "Signal an", DataType.BOOLEAN)), mapOf("side" to "back"),
            "Liest, ob auf dieser Seite ein Redstone-Signal anliegt. Seiten: front, back, left, right, top, bottom."),
        node("redstone.get_analog_input", "Redstone-Signalstärke", "Redstone", listOf(input("side", "Seite", DataType.STRING), output("value", "Stärke 0–15", DataType.NUMBER)), mapOf("side" to "back"),
            "Liest die Redstone-Eingangsstärke von 0 bis 15."),
        node("redstone.set_output", "Redstone-Ausgang setzen", "Redstone", flow + listOf(input("side", "Seite", DataType.STRING), input("powered", "Signal an", DataType.BOOLEAN)), mapOf("side" to "back", "powered" to true),
            "Schaltet einen Redstone-Ausgang ein oder aus."),
        node("redstone.set_analog_output", "Redstone-Stärke setzen", "Redstone", flow + listOf(input("side", "Seite", DataType.STRING), input("strength", "Stärke 0–15", DataType.NUMBER)), mapOf("side" to "back", "strength" to 15.0),
            "Setzt die Redstone-Ausgangsstärke auf eine ganze Zahl zwischen 0 und 15."),
        node("logic.compare", "Werte vergleichen", "Logik", listOf(input("left", "Links", DataType.ANY), input("right", "Rechts", DataType.ANY), output("result", "Ergebnis", DataType.BOOLEAN)), mapOf("left" to 0.0, "right" to 0.0, "operator" to "=="),
            "Vergleicht zwei Werte mit ==, ~=, <, <=, > oder >=. Größenvergleiche benötigen zwei Zahlen oder zwei Texte."),
        node("logic.and", "Und", "Logik", listOf(input("a", "A", DataType.BOOLEAN), input("b", "B", DataType.BOOLEAN), output("result", "Beide wahr", DataType.BOOLEAN)), mapOf("a" to false, "b" to false),
            "Wahr, wenn beide Eingänge wahr sind."),
        node("logic.or", "Oder", "Logik", listOf(input("a", "A", DataType.BOOLEAN), input("b", "B", DataType.BOOLEAN), output("result", "Mindestens einer wahr", DataType.BOOLEAN)), mapOf("a" to false, "b" to false),
            "Wahr, wenn mindestens ein Eingang wahr ist."),
        node("logic.not", "Nicht", "Logik", listOf(input("value", "Wert", DataType.BOOLEAN), output("result", "Umgekehrt", DataType.BOOLEAN)), mapOf("value" to false),
            "Kehrt einen Wahrheitswert um."),
        node("string.concat", "Texte verbinden", "Text", listOf(input("a", "Text A", DataType.ANY), input("b", "Text B", DataType.ANY), output("result", "Text", DataType.STRING)), mapOf("a" to "", "b" to ""),
            "Wandelt beide Werte in Text um und hängt sie aneinander."),
        node("string.length", "Textlänge", "Text", listOf(input("text", "Text", DataType.STRING), output("result", "Länge", DataType.NUMBER)), mapOf("text" to ""),
            "Liefert die Länge des Textes in Bytes, entsprechend Lua string.len."),
        node("string.contains", "Text enthält", "Text", listOf(input("text", "Text", DataType.STRING), input("search", "Gesuchter Text", DataType.STRING), output("result", "Gefunden", DataType.BOOLEAN)), mapOf("text" to "", "search" to ""),
            "Prüft, ob der gesuchte Text enthalten ist. Sonderzeichen werden als normaler Text behandelt, nicht als Lua-Suchmuster."),
        node("value.to_string", "Als Text", "Werte", listOf(input("value", "Wert", DataType.ANY), output("result", "Text", DataType.STRING)), mapOf("value" to ""),
            "Wandelt einen beliebigen Wert mit tostring in Text um."),
        node("value.to_number", "Als Zahl", "Werte", listOf(input("value", "Wert / Text", DataType.ANY), output("result", "Zahl oder nil", DataType.NUMBER)), mapOf("value" to "0"),
            "Liest eine Zahl aus einem Wert. Nicht lesbare Zahlen ergeben nil; bei Benutzereingaben vor der Rechnung prüfen."),
        node("literal.nil", "Kein Wert (nil)", "Werte", listOf(output("value", "nil", DataType.NIL)),
            documentation = "Ein fehlender Wert. Kann z. B. mit Werte vergleichen auf == nil geprüft werden."),
        node("table.create", "Tabelle erstellen", "Tabellen", flow + output("table", "Tabelle", DataType.TABLE),
            documentation = "Erstellt bei jeder Ausführung eine neue leere Tabelle. Mehrere Datenkabel greifen auf dieselbe Tabelle zu."),
        node("table.get", "Tabellenwert lesen", "Tabellen", listOf(input("table", "Tabelle", DataType.TABLE), input("key", "Schlüssel / Index", DataType.ANY), output("value", "Wert", DataType.ANY)), mapOf("key" to 1.0),
            "Liest einen Wert aus einer Tabelle. Lua-Listen beginnen bei Index 1. Fehlende Schlüssel ergeben nil."),
        node("table.set", "Tabellenwert setzen", "Tabellen", flow + listOf(input("table", "Tabelle", DataType.TABLE), input("key", "Schlüssel / Index", DataType.ANY), input("value", "Wert", DataType.ANY)), mapOf("key" to 1.0, "value" to ""),
            "Schreibt einen Wert in die Tabelle. nil entfernt den Schlüssel."),
        node("table.insert", "An Liste anhängen", "Tabellen", flow + listOf(input("table", "Liste", DataType.TABLE), input("value", "Wert", DataType.ANY)), mapOf("value" to ""),
            "Hängt einen Wert an das Ende einer lückenlosen Lua-Liste an."),
        node("table.length", "Listenlänge", "Tabellen", listOf(input("table", "Liste", DataType.TABLE), output("result", "Anzahl", DataType.NUMBER)),
            documentation = "Liefert die Länge einer lückenlosen Lua-Liste. Für Tabellen mit Textschlüsseln ist dies keine Anzahl der Schlüssel."),
    ).associateBy { it.id }

    fun definitions(): List<NodeTypeDefinition> = definitions.values.toList()
    fun definition(node: Node): NodeTypeDefinition? {
        val definition = definitions[node.type] ?: return null
        if (node.type.value != "cc_device.invoke") return definition
        val receiver = node.params["receiver"]?.toString() ?: "peripheral"
        val arguments = (node.params["argumentCount"] as? Number)?.toInt()?.coerceIn(0, 16) ?: 0
        val results = (node.params["returnCount"] as? Number)?.toInt()?.coerceIn(1, 8) ?: 1
        val pins = buildList {
            addAll(flow)
            if (receiver in setOf("peripheral", "nickname")) add(input("address", if (receiver == "nickname") "Spitzname" else "Peripheral-Adresse", DataType.STRING))
            repeat(arguments) { add(input("arg.$it", "Argument ${it + 1}", DataType.ANY)) }
            repeat(results) { add(output("result.$it", "Ergebnis ${it + 1}", DataType.ANY)) }
        }
        return definition.copy(pins = pins)
    }
    fun isEffect(node: Node): Boolean = definition(node)?.pins?.any { it is ExecPin && it.direction == PinDirection.INPUT } == true
    fun outputs(node: Node): List<DataPin> = definition(node)?.pins.orEmpty().filterIsInstance<DataPin>().filter { it.direction == PinDirection.OUTPUT }

    /** Call expressions here may have effects, and must be emitted exactly once on execution. */
    fun call(node: Node, input: (String) -> String): String? = when (node.type.value) {
        "control.sleep" -> "sleep(${input("seconds")})"
        "terminal.print" -> "print(${input("value")})"
        "terminal.write" -> "write(tostring(${input("value")}))"
        "terminal.read" -> "read()"
        "cc_device.invoke" -> {
            val name = node.params["method"]?.toString() ?: "getName"
            val receiver = node.params["receiver"]?.toString() ?: "peripheral"
            val arguments = definition(node)!!.pins.filterIsInstance<DataPin>()
                .filter { it.direction == PinDirection.INPUT && it.id.startsWith("arg.") }.map { input(it.id) }
            val method = dev.teutonstudio.ccvisual.runtime.ProjectBundle.luaString(name)
            when (receiver) {
                "global" -> "_G[${input("api")}][$method](${arguments.joinToString(", ")})"
                "module" -> "require(${input("api")})[$method](${arguments.joinToString(", ")})"
                else -> {
                    val raw = input("address")
                    val address = if (receiver == "nickname") "require(\"ccvisual.peripherals\").resolveNickname($raw)" else raw
                    "peripheral.call(${(listOf(address, method) + arguments).joinToString(", ")})"
                }
            }
        }
        "event.wait" -> "os.pullEvent((function(filter) return filter ~= \"\" and filter or nil end)(${input("filter")}))"
        "timer.start" -> "os.startTimer(${input("seconds")})"
        "timer.cancel" -> "os.cancelTimer(${input("timer")})"
        "redstone.set_output" -> "redstone.setOutput(${input("side")}, ${input("powered")})"
        "redstone.set_analog_output" -> "redstone.setAnalogOutput(${input("side")}, ${input("strength")})"
        "table.create" -> "{}"
        "table.insert" -> "table.insert(${input("table")}, ${input("value")})"
        else -> null
    }

    fun expression(node: Node, input: (String) -> String): String? = when (node.type.value) {
        "cc_device.names" -> "peripheral.getNames()"
        "cc_device.methods" -> "peripheral.getMethods(${input("address")})"
        "redstone.get_input" -> "redstone.getInput(${input("side")})"
        "redstone.get_analog_input" -> "redstone.getAnalogInput(${input("side")})"
        "logic.compare" -> "(${input("left")} ${node.params["operator"] ?: "=="} ${input("right")})"
        "logic.and" -> "(${input("a")} and ${input("b")})"
        "logic.or" -> "(${input("a")} or ${input("b")})"
        "logic.not" -> "(not ${input("value")})"
        "string.concat" -> "(tostring(${input("a")}) .. tostring(${input("b")}))"
        "string.length" -> "string.len(${input("text")})"
        "string.contains" -> "(string.find(${input("text")}, ${input("search")}, 1, true) ~= nil)"
        "value.to_string" -> "tostring(${input("value")})"
        "value.to_number" -> "tonumber(${input("value")})"
        "literal.nil" -> "nil"
        "table.get" -> "(${input("table")})[${input("key")}]"
        "table.length" -> "(#(${input("table")}))"
        else -> null
    }

    fun problems(node: Node): List<String> {
        val definition = definition(node) ?: return emptyList()
        return buildList {
            definition.pins.filterIsInstance<DataPin>().filter { it.direction == PinDirection.INPUT }.forEach { pin ->
                val value = node.params[pin.id] ?: return@forEach
                val valid = when (pin.dataType) {
                    DataType.NUMBER -> value is Number && value.toDouble().isFinite()
                    DataType.BOOLEAN -> value is Boolean
                    DataType.STRING -> value is String
                    else -> true
                }
                if (!valid) add("${pin.title}: ${when (pin.dataType) { DataType.NUMBER -> "endliche Zahl"; DataType.BOOLEAN -> "Wahrheitswert"; else -> "Text" }} erwartet")
            }
            if (node.type.value == "cc_device.invoke") {
                val receiver = node.params["receiver"] ?: "peripheral"
                if (receiver !in setOf("peripheral", "nickname", "global", "module")) add("Ungültige CC-Aufrufart")
                if ((node.params["method"] ?: "getName").toString().isBlank()) add("Lua-Methode fehlt")
                if (receiver in setOf("global", "module") && node.params["api"]?.toString().isNullOrBlank()) add("Lua-API fehlt")
            }
            if (node.type.value == "logic.compare" && (node.params["operator"] ?: "==") !in setOf("==", "~=", "<", "<=", ">", ">=")) add("Ungültiger Vergleichsoperator")
            if (node.type.value.startsWith("redstone.")) {
                val side = node.params["side"]
                if (side != null && side !in setOf("front", "back", "left", "right", "top", "bottom")) add("Ungültige Redstone-Seite; front, back, left, right, top oder bottom wählen")
                val strength = node.params["strength"] as? Number
                if (strength != null && (strength.toDouble() !in 0.0..15.0 || strength.toDouble() % 1.0 != 0.0)) add("Redstone-Stärke muss eine ganze Zahl von 0 bis 15 sein")
            }
            if (node.type.value in setOf("timer.start", "control.sleep") && (node.params["seconds"] as? Number)?.toDouble()?.let { it < 0 } == true) add("Wartezeit darf nicht negativ sein")
            if (node.type.value == "control.repeat" && (node.params["count"] as? Number)?.toDouble()?.let { it < 0 } == true) add("Wiederholungsanzahl darf nicht negativ sein")
        }
    }
}
