# CCVisual

CCVisual ist eine visuelle Programmierumgebung für Minecraft 1.21.1, NeoForge und CC:Tweaked. Das Ziel ist die Rolle von [Orchestrator für Godot](https://github.com/CraterCrash/godot-orchestrator): Programme aus typisierten Knoten bauen, wiederverwendbare Funktionen erstellen und sie direkt in der Spielwelt einsetzen.

### CC-Aeroworks 1.6.0

Mit CC-Aeroworks 1.6.0 erscheinen Pult-, Telemetrie-, Display- und Ereignisknoten in der CCVisual-Palette. Verbindet ein schreibender Knoten seine Rückgaben mit mehreren Verbrauchern, führt die Ablaufverbindung den Aufruf einmal aus und stellt dieselben Rückgaben bereit.

**Datei → Graphpaket importieren** öffnet GraphStudio-Pakete der Versionen 1 und 2. Die Importansicht nennt erforderliche Mods. Bei **Display-Handler** die Lua-Datei am Pult als Anzeige-Handler binden.

## Arbeitsbereich des Skriptcomputers

Der Reiter oben öffnet die Projektkarten. Links liegen **Graph**, **Lua**, **Dateien**, **Graphpaket**, **Versionen** und **Transfer**. Rechts öffnen sich **Inspektor**, **Projektprüfung** und das Menü **+ (Neu / Import)**. Die gemeinsamen Werkzeuge zum Suchen, Einpassen, Rückgängigmachen und Speichern bleiben am oberen Rand. Die Statuszeile zeigt die Revision und meldet das Ergebnis der aktuellen Aktion.

[Graphpaket im Editor](docs/screenshots/workspace/graphpaket.png) · [Kompakter Inspektor](docs/screenshots/workspace/inspektor-kompakt.png) · [Kompakter Transfer](docs/screenshots/workspace/transfer-kompakt.png)

## Vom Graphen zum laufenden Programm

1. Einen Skriptcomputer platzieren und rechts anklicken. **+ → Aus Vorlage hinzufügen** legt einen bearbeitbaren Graphen an: Hallo Minecraft, Redstone-Takt, Ereignisreaktion oder Redstone-Schalter. Vorhandene Dateien bleiben erhalten.
2. **Rechtsklick → Knoten hinzufügen** öffnet die Kategorien; **Knoten suchen …** und **Einfg** öffnen die Suche. Weiße Anschlüsse verbinden den Ablauf, rote Anschlüsse Wahrheitswerte und die weiteren Typfarben die übrigen Daten. Der rechte **Inspektor** folgt der Auswahl und bearbeitet feste Eingangswerte und Eigenschaften direkt neben dem Graphen. **+ → Neue Funktion** erzeugt eine lokale Funktion mit Parametern, Rückgaben und eigenem Graphen; ihre Aufrufknoten erscheinen im Knotenmenü.
3. **Speichern / Strg+S** veröffentlicht den gültigen Lua-Stand am Skriptcomputer. Einen echten CC:Tweaked-Computer direkt daneben stellen. Auf dessen Lua-Konsole ausführen:

   ```lua
   local p = peripheral.find("ccvisual")
   shell.run(p.getLauncherPath())
   ```

   Das Programm läuft in CC:Tweakeds regulärer Laufzeit. Redstone-Seiten und Peripheral-Zugriffe beziehen sich auf den ausführenden CC-Computer. Nach Änderungen speichern und erneut starten. Strg+T beendet ein laufendes Programm im CC-Terminal.
4. **Transfer → Lua-Installer kopieren** kopiert alternativ einen vollständigen Offline-Installer einschließlich Unterverzeichnissen, Modulen und Launcher. Als `install.lua` auf einem CC-Computer speichern und ausführen. Der Installer verlangt ein neues Zielverzeichnis und überschreibt keine bestehenden Projekte.

Fehlerhafte Lua- und Graphentwürfe bleiben bearbeitbar und speicherbar. Lua-Syntaxfehler lassen sich in den Codeknoten korrigieren. **Projektprüfung** zeigt die offenen Probleme. Der zuletzt gültig veröffentlichte Laufzeitstand bleibt verfügbar. Ein laufendes Programm verwendet einen festen Quellstand. Änderungen gelten beim nächsten Start. Laufzeitfehler erscheinen im CC-Terminal.

Der Skriptcomputer lässt sich im Survival-Modus aus drei Glasscheiben, vier Eisenbarren, einem fortschrittlichen CC-Computer und Redstone herstellen. Beim Abbau und Umstellen innerhalb derselben Welt bleiben Projekt und Versionen über die im Item gespeicherte Projektzuordnung erhalten.

## GraphStudio-Pakete und Lua-Transfer

[GraphStudio öffnen](https://teutonstudio.github.io/.github/copycat/?editor=graph) · [GraphStudio im Organisationsrepo](https://github.com/TeutonStudio/.github/tree/main/graphstudio)

1. In GraphStudio eine Skriptkarte öffnen und **Graphpaket für CCVisual** exportieren. Die Datei enthält die Karte, die verwendeten Graphversionen, benötigte Knotendefinitionen und die Lua-Dateien des Quellprojekts. Benötigte Minecraft-Mods erscheinen als Laufzeitanforderungen.
2. Am Programmiercomputer **Graphpaket** oder **+ → Graphpaket importieren** öffnen und die `.graphpack`-Datei auf das Fenster ziehen oder ihren lokalen Dateipfad eingeben. Nach der Vorschau das Paket als Entwurf übernehmen. Im Reiter **Graphpaket** öffnen sich referenzierte Karten per Doppelklick. Anschlüsse, Knotenpositionen und feste Lua-Werte lassen sich im Editor bearbeiten. **Prüfen** kompiliert das Paket. **Strg+S** speichert es und veröffentlicht die gültigen Lua-Dateien.
3. **Transfer → Ziele aktualisieren** listet erreichbare Datendisketten und CC-Computer. Ziel und neues Verzeichnis wählen, anschließend die gespeicherte Revision schreiben. Auf dem Zielcomputer mit `shell.run("verzeichnis/run.lua")` starten. Bei Disketten den tatsächlichen Mountpfad voranstellen, etwa `disk/verzeichnis/run.lua`.

Für Funktransfer zuerst den Programmiercomputer mit dem **TeutonLib Peripheral Link** als Ziel auswählen. Anschließend den Link an das Laufwerk oder den CC-Computer setzen. Die Verbindung erscheint mit ihrem Spitznamen in der Zielliste. Ein Laufwerk kann auch angrenzend oder über ein CC-Kabel mit aktivierten kabelgebundenen Modems erreicht werden. Das Ziel braucht ausreichend Speicher für Lua-Module und Ressourcen. Der Transfer legt ein neues Verzeichnis an und startet kein Programm automatisch.

**Erreichbare Peripherals**, **Peripheral-Methoden** und **CC-Erweiterung aufrufen** verwenden die Schnittstellen des ausführenden Computers. Aufrufe lassen sich über Adressen, TeutonLib-Spitznamen, globale APIs und Lua-Module konfigurieren. Die vollständige Methodensignatur kommt aus dem jeweiligen Add-on.

## Visuell arbeiten

Neben Bedingungen, Schleifen, Variablen, Funktionen und Zahlen-/Vektor-/Matrizenrechnern gibt es direkt konfigurierbare Knoten für CC-Ereignisse, Timer, Redstone, Terminal, Logik, Vergleiche, Strings und Tabellen. Ereignis- und Timerergebnisse werden je Ablauf einmal ermittelt und können über mehrere Datenanschlüsse weiterverwendet werden.

Die Kategorien **Copycats** und **Copycat-Gebäude** enthalten modulare Form- und Gebäudeknoten: Copycat-Quellen, Mengenoperationen und Drehungen sowie Flächen, Segmentanordnungen, Segmente, Räume, Stockwerke und Dächer. Maße, Anzahl, Orientierung und Materialien haben eigene Dateneingänge. **Segmente reihen** besitzt die Anschlüsse **Segment + Anzahl (Ganzzahl) → Segment** und lässt sich mit **Segmente verbinden** verschachteln. Die Richtung kann horizontal, vertikal oder in die Tiefe gewählt werden.

**Ganzzahl** liefert einen ganzzahligen Wert; **Zahl zu Ganzzahl** wandelt Berechnungsergebnisse mit wählbarer Rundung um. Ganzzahlen lassen sich auch an normale Zahleneingänge anschließen. Ein normaler Zahlenausgang benötigt vor einem Ganzzahleingang die ausdrückliche Umwandlung. Feste Ganzzahlwerte im Inspektor und dynamische Werte zur Laufzeit werden auf Nachkommastellen und zulässige Grenzen geprüft.

Unter **+ → Aus Vorlage hinzufügen** zeigen **Copycat-Form** und **Copycat-Gebäude** vollständige, bearbeitbare Beispiele. Im Gebäudebeispiel ist ein Ganzzahlknoten mit der Anzahl von **Segmente reihen** verbunden. Verbundene Eingänge zeigen ihre Verbindung im Inspektor; zum Bearbeiten eines Festwerts zuerst die Verbindung lösen. Die Hilfe zum ausgewählten Knoten steht als Tooltip an der Knotenauswahl im Inspektor.

**Copycat-Form als JSON** und **Gebäude als JSON** liefern Text für den Import in Copycat Architect. Die Ausgabe verwendet dessen Formschema 3 beziehungsweise Gebäudeschema 2 mit Gebäudegraphschema 1. Gemeinsame Teilgraphen werden beim Export zusammengeführt. Architect übernimmt Geometrieprüfung und Bauplanung; vom Gebäudeknoten referenzierte Formen wie full@1 müssen in seiner Bibliothek vorhanden sein. Gebäudematerialien lassen sich pro Rolle mit **Gebäudematerial zuweisen** setzen, weitere Ober- und Kellergeschosse mit **Stockwerk einsetzen** ergänzen. Die Lua-Hilfsfunktionen sind in der erzeugten Datei enthalten und werden mit dem Projekt exportiert.

Neben **Gerät verbinden** (`Seite: String → Peripheral`) gibt es **Gerät per Spitzname** (`Spitzname: String → Peripheral`). Der neue Knoten löst eindeutige TeutonLib-Quellnamen des ausführenden Computers auf. Auch exportierte Programme mit diesem Knoten benötigen CCVisual und TeutonLib in der Minecraft-Instanz; unbekannte und mehrfach vergebene Spitznamen melden einen Lua-Fehler.

**Strg+Z / Strg+Y** machen Projektänderungen rückgängig beziehungsweise wiederholen sie. Im Graphen kopieren **Strg+C / Strg+V** ausgewählte Knoten mit ihren internen Verbindungen; **Strg+D** dupliziert sie und **Strg+A** wählt alle Knoten aus. Die Bearbeitungshistorie ist lokal und wird bei expliziter Übernahme beziehungsweise Neuaufsetzen eines Serverkonflikts zurückgesetzt.

Der Projekteditor verwendet den echten **KilaGraph**-Canvas. Jede Lua-Datei ist eine Skriptkarte mit eigenen Methodenkarten, einschließlich lokaler, verschachtelter und anonymer Funktionen. Methodenkarten besitzen explizite Karten-Eingangs- und Karten-Ausgangsknoten mit typisierten Parameter- und Rückgabeanschlüssen. Knoten, Verbindungen und Eigenschaften lassen sich bearbeiten und wieder als Lua ausgeben. Unveränderte Kommentare, Leerraum und Lua-Konstrukte bleiben erhalten; Syntax ohne eigenen Knotentyp liegt in bearbeitbaren Lua-Codeknoten. Unterstützt wird der Lua-Dialekt von CC:Tweaked/Cobalt.

Über **Dateien → Kartenhierarchie** lassen sich Skripte und Gruppen frei verschachteln, verschieben und umbenennen. Diese Ordnung ist unabhängig von Dateipfaden und Lua-Gültigkeitsbereichen. Ein Doppelklick öffnet eine Gruppe, Skript- oder Methodenkarte. **↑ Karten** führt zurück. Das Titelmenü der Projektübersicht öffnet **Gruppenansicht als Lua-Paket**, wo sich das Paket mit getrennten Skriptfunktionen kopieren lässt.

KilaGraph bietet Auswahl, Pan/Zoom, Verkabelung und ein Rechtsklickmenü mit Knotenkategorien und Suche. Die rechte Spalte zeigt Eigenschaften, Aufzeichnungspunkte und offene Zuordnungen des ausgewählten Knotens. Der **Inspektor** öffnet die rechte Spalte. Enter öffnet sie und setzt den Fokus auf die Eingabe. In schmalen Ansichten liegt der scrollbare Inspektor über dem Graphen. **Einpassen** zentriert die Karten. Projekte, Kartenpositionen und vollständige Methodengraphen werden serverseitig gespeichert und in benannten Versionen erhalten. KilaGraph und LDLib2 sind im Mod-JAR enthalten. Der genaue Stand und die Grenzen stehen in `PROJECT_STATUS.md`.

## Entwicklung

Voraussetzung ist Java 21.

```text
./gradlew build
./gradlew runClient
```

Versionsentscheidungen und offene Fragen stehen in `PROJECT_NOTES.md`.
