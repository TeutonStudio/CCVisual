# CCVisual

CCVisual ist eine visuelle Programmierumgebung für **Minecraft 1.21.1**, **NeoForge** und **CC:Tweaked**. Der Skriptcomputer speichert Graphen und ihre Versionen in der Welt. Die Programme laufen in CraftOS auf dem angeschlossenen CC:Tweaked-Computer. Diese Anleitung beschreibt den Quellstand **0.2.1**. [Repository und Installation](https://github.com/TeutonStudio/CCVisual)

## Ein Programm ausführen

1. Einen Skriptcomputer platzieren und rechts anklicken. **+ → Aus Vorlage hinzufügen** öffnet die Projektvorlagen. Mit **+ → Neue Funktion** lassen sich eigene Funktionskarten anlegen.
2. **Speichern / Strg+S** veröffentlicht die gültigen Lua-Dateien am Skriptcomputer. Einen CC:Tweaked-Computer daneben platzieren und im Terminal ausführen:

   ```lua
   local p = peripheral.find("ccvisual")
   shell.run(p.getLauncherPath())
   ```

3. Für einen anderen Zielcomputer stehen **Transfer → Ziele aktualisieren** und der **Lua-Installer** zur Verfügung. Beim übertragenen Projekt beginnt der Einstieg mit `shell.run("verzeichnis/run.lua")`. [Ausführung und Transfer im Detail](https://github.com/TeutonStudio/CCVisual#vom-graphen-zum-laufenden-programm)

## GraphStudio-Pakete importieren

1. In GraphStudio **Graphpaket für CCVisual** wählen. Am Skriptcomputer **+ → Graphpaket importieren** öffnen und die Datei auswählen. Die Vorschau zeigt Einstiegspfad, Startart und Laufzeitanforderungen.
2. **Als Entwurf übernehmen** wählen. Im Reiter **Graphpaket** lassen sich unter anderem Verbindungen, Knotenpositionen und feste Lua-Werte editieren. **Prüfen** kompiliert das Paket. **Strg+S** veröffentlicht die gültigen Lua-Dateien.
3. Der Editor liest Graphpacks der Versionen 1 und 2. Die für Aeroworks vorgesehenen neuen typisierten Knoten verwenden Version 2. [GraphStudio-Handbuch](https://github.com/TeutonStudio/Copycat-Architecture/wiki/Graphstudio#cc-aeroworks-und-pult-demos)

## CC-Aeroworks 1.6.0

Mit CC-Aeroworks **1.6.0** stehen dessen Pult-, Display-, Kanal-, Telemetrie- und Ereignisknoten in der CCVisual-Palette zur Verfügung. Die Datenanschlüsse unterstützen Handles, optionale Argumente und mehrere Rückgabewerte. Ein schreibender Knoten gehört in den Ablauf. Mehrere Datenleitungen können seine gespeicherten Rückgaben verwenden.

**42 aufs Pult** wurde als direkter Lua-Export und als in CCVisual veröffentlichter Graphpack-Lua-Stand am verkabelten und am eingebetteten Pult ausgeführt. Eine als **Display-Handler** gekennzeichnete Datei wie `touch-test.lua` gehört an ein erweitertes Display am eingebetteten Computer. [Pult-Anleitung, Spieltest und Screenshots](https://github.com/TeutonStudio/CC-Aeroworks/wiki/GraphStudio-und-CCVisual)
