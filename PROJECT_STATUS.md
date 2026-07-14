# CCVisual: Aktueller Projektzustand

Stand: 2026-07-13

## Plattform und Toolchain

- Minecraft 1.21.1 mit NeoForge 21.1.235 und ModDevGradle 2.0.141.
- Kotlin for Forge 5.11.0 mit Kotlin 2.3.0.
- CC:Tweaked 1.120.0 ist Compile- und harte Laufzeitgrundlage.
- Mod-ID `ccvisual`, Package-Root `dev.teutonstudio.ccvisual`, Projektversion 0.1.0.

## Implementiert

- Kotlin-Mod-Einstiegspunkt und zentrale DeferredRegister-Struktur.
- Block `ccvisual:script_computer`, zugehoeriges BlockItem und BlockEntity-Typ.
- Eintrag im Creative-Tab fuer Funktionsbloecke.
- Horizontale Ausrichtung bei Platzierung sowie Rotation und Spiegelung des Blockstates.
- Blockmodell aus dem gelieferten Blockbench-Entwurf mit Advanced-Computer- und Advanced-Monitor-Texturen von CC:Tweaked.
- Abgestufte Kollisions-, Auswahl- und Interaktionsform fuer Computer, Halter und geneigte 3x3-Bildschirmflaeche.
- Platzierung wird verweigert, wenn der benoetigte 3x3x3-Bauraum bereits belegt ist.
- Interne unsichtbare Strukturteile reservieren den Bauraum dauerhaft, stellen den Kollisionsausschnitt jeder Nachbarzelle bereit und leiten Interaktion sowie Abbau an den Ankerblock weiter.
- Eisenwerkzeug-Anforderung, Pickaxe-Tag, Loot-Tabelle und deutsche/englische Namen.
- Persistente und zum Client synchronisierte BlockEntity-Grundlage mit NodeGraph-UUID und Revisionsnummer.
- Rechtsklick initialisiert serverseitig die stabile NodeGraph-Referenz und reserviert den Interaktionspfad fuer die spaetere GUI.

## Modellanpassung

Der Entwurf enthielt eine Elementrotation von 50 Grad. Das Vanilla-Blockmodellformat von Minecraft 1.21.1 akzeptiert fuer Elemente nur feste Winkel bis 45 Grad. Die Bildschirmplatte wird deshalb mit 45 Grad gerendert. Die Kollisionsform folgt dieser korrigierten Geometrie in mehreren AABB-Stufen und wird fuer alle vier Blickrichtungen rotiert.

Das Modell ragt wie entworfen ueber den Ankerblock hinaus und beansprucht etwa 3x3 Bloecke Grundflaeche sowie drei Bloecke Hoehe. Ein kontrolliertes Multiblock-Parts-System reserviert diesen Raum. Beim Entfernen eines Teils wird der gesamte Skriptcomputer abgebaut; beim Entfernen des Ankers werden alle Teile rueckstandsfrei entfernt. Kolben koennen die Struktur nicht verschieben.

## Verifiziert

- `./gradlew clean build` ist erfolgreich.
- Der Entwicklungsclient startet mit CC:Tweaked 1.120.0, KFF 5.11.0 und CCVisual 0.1.0.
- CCVisual und CC:Tweaked werden als gueltige Mods erkannt; der ResourceManager laedt `mod/computercraft` und `mod/ccvisual`.
- Im Client-Log gibt es keine fehlenden CCVisual-Modelle, fehlenden Texturen, Registry-Fehler oder Crash-Reports.
- Der dedizierte Entwicklungsserver startet mit denselben Modversionen bis `Done`; damit ist die gemeinsame Registry-/BlockEntity-Basis frei von Client-only-Klassen.

## Noch offen

- NodeGraph-Datenmodell mit wiederverwendbaren Code-Snippet-Gruppen.
- Integrierte API-Dokumentation pro Node.
- Menu-/Screen-Registrierung und die eigentliche NodeGraph-Oberflaeche.
- Netzwerkprotokoll fuer NodeGraph-Aenderungen und Mehrspieler-Synchronisierung oberhalb der vorhandenen BlockEntity-Referenz.
- CC:Tweaked-Computer-/Peripheral-Anbindung und Lua-Codegenerierung.
- Rezept und finale Balancing-Werte.
- Endgueltige Projektlizenz; aktuell gilt `All Rights Reserved`.

## Phase-2-Zwischenstand (2026-07-14)

- Graphmodell, Pin-Typsystem, NodeTypeRegistry, Snippet-Katalog und `@LuaFunction`-Reflection sind implementiert.
- Lua-Codegen und toleranter Raw-Lua-Fallback besitzen gruene Tests fuer If/Else, While, Zuweisung, Peripheral- und Snippet-Aufruf.
- `representationMode` (`LUA`/`NODEGRAPH`) ist persistent und im BlockEntity-Update-Tag synchronisiert.
- Der Clientdialog bietet vier Modi; Lua nutzt `MultiLineEditBox`, der Graph-Canvas Pan/Zoom/Node-Drag und rendert vorhandene Verbindungen.
- Phase 2b ergaenzt serverautoritative Graph-NBT-Persistenz, revisionsgebundene Intent-/Snapshot-Payloads, defensive Validierung sowie typgeprueftes Erstellen und Entfernen von Verbindungen im Canvas.
- Noch offen fuer Phase-2-Gesamt-DoD: echte Netzwerk-Peripheral-Abfrage, Off-Screen-BlockEntityRenderer, Zwei-Client-Synchronisation und interaktiver Persistenztest ueber einen Serverneustart.
