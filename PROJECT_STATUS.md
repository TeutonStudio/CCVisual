# CCVisual: Projektkern und Editor

Stand: 2026-11-04

Minecraft 1.21.1 / NeoForge 21.1.235 / Kotlin 2.3.0 / CC:Tweaked 1.120.0, Java 21.

## Modulare Copycat-Knoten (04.11.2026)

- 30 zusätzliche Knoten für Copycat-Formen und Gebäude: Quellen, Vereinigung/Schnittmenge/Differenz/XOR, Drehungen, Formdokumente, Flächen, Anordnungen, Segmente, Räume, Stockwerke, Dächer und JSON-Ausgabe.
- Eigene Datentypen für die Bauelemente sowie Ganzzahl-Literal und Zahl-zu-Ganzzahl-Konvertierung. Segmente reihen besitzt Segment- und Ganzzahl-Eingang sowie Segment-Ausgang; Richtung und Maße sind verkabelbar. Ganzzahlen dürfen an Zahleneingänge, normale Zahlenausgänge benötigen die ausdrückliche Konvertierung für Ganzzahleingänge. Unzulässige Festwerte und fehlende Bauelemente werden im Graphen gemeldet; dynamische Fehler enthalten Knotennamen und ID.
- Reihungen funktionieren für 1 bis 128 Wiederholungen in drei Richtungen. Der Export erzeugt verschachtelte Muster mit höchstens 16 Eingängen je Architect-Knoten und führt gleiche Teilgraphen zusammen. Ausdehnung, Zellzahl und Architect-Knotengrenzen werden geprüft.
- Zwei bearbeitbare Vorlagen im Dateimenü: Copycat-Form und Copycat-Gebäude. Die Vorlagenauswahl verwendet bei geringer Fensterhöhe ein suchbares Dropdown. Der Inspektor bietet Typprüfung, feste Werte, Auswahlfelder und Dokumentation zum ausgewählten Knoten.
- Portables Lua erzeugt Formschema 3 und Gebäudeschema 2 einschließlich Gebäudegraphschema 1. Architect übernimmt Geometrieberechnung und Bauplanung; gespeicherte Formreferenzen müssen in seiner Bibliothek vorhanden sein. Dachparameter werden in die dort bereits ausführbare Copycat-Dachdarstellung übertragen.

Prüfungen: Cobalt-Ausführung der erzeugten Programme, Typ- und Eingabeprüfung, Wiederholungsgrenzen, Materialgruppen, Unicode/JSON, unveränderliche Komposition, Graph-/Projekt-NBT, Lua-Roundtrip und vollständiger Mod-Build. Die optionalen Tests in devtests/copycat-contract.gradle prüfen den tatsächlichen lokalen Architect-Compiler einschließlich Formausschnitt, Bauplan, optionalen Boden-/Deckenflächen, Segmentanordnung, Dach und Keller. Der echte Minecraft-Clienttest in devtests/copycat-ui.gradle meldet COPYCAT_UI_SUCCESS für Ganzzahlvalidierung, verbundene Eingänge, Inspector-Änderungen/Lua, Knotensuche, Speicherung und kompakte Vorlagenauswahl. Beide Prüfquellen bleiben aus regulären Mod-Builds ausgeschlossen.

- [Segment- und Ganzzahleingang](docs/screenshots/copycat/01-segment-und-ganzzahl.png)
- [Ganzzahl im Inspektor](docs/screenshots/copycat/02-ganzzahl-inspektor.png)
- [Copycat-Knotensuche](docs/screenshots/copycat/03-knotensuche.png)
- [Formgraph](docs/screenshots/copycat/04-copycat-form.png)
- [Kompakte Vorlagenauswahl](docs/screenshots/copycat/05-kompakte-vorlagen.png)

## Graphkorrektur und Mausbedienung (29.10.2026)

Lua-Syntaxfehler sperren den Graphen und die Knotenpalette nicht mehr. Fehlerhafte Abschnitte erscheinen als bearbeitbare Lua-Codeknoten. Auch Graphen mit noch offenen Parameter- oder Verbindungsfehlern bleiben bearbeitbar und speicherbar; die Diagnose bleibt unter „Prüfen“ verfügbar. Größen- und Formatgrenzen gelten weiterhin, und die Laufzeit übernimmt ausschließlich gültige Projekte. Funktionskörper behalten bei ungültigem Lua ihren Bezug zur Quelle für spätere Reparaturen.

Der Editor leitet Mausbewegungen an die nativen Kategorie-Untermenüs weiter. Akzeptierte Canvas-Kommandos verwenden die bestehenden nativen Modelle weiter; ein verzögertes automatisches Einpassen überschreibt den Ausschnitt nicht mehr. Doppelklick-Aktionen erfolgen erst nach dem Loslassen ohne Ziehbewegung. Aktive Mausgesten behalten ihre Ereignisse auch bei einem Fokuswechsel; Serverstände und notwendige Neuaufbauten warten bis zum Ende der Geste.

Prüfung: `./gradlew --offline test build` erfolgreich: 153 Tests, davon 152 bestanden und ein optionaler Heli-Importtest ohne Quelldaten übersprungen. Die realen Clienttests `editor-ui`, `kilagraph-ui` und `repair-drag-ui` melden jeweils Erfolg. Sie prüfen Kategorie-Untermenüs bis zum tatsächlichen Einfügen, native Verbindungen, wiederholtes Ziehen über gerenderte Frames, Kameraerhalt, verzögerte Serverstände mit Konflikterkennung und Reparatur eines Lua-Syntaxfehlers im Knoteninspektor. Die reguläre Mod-JAR enthält keine UI-Test-Hooks.

## Ausbau zur visuellen Minecraft-Programmierumgebung (28.10.2026)

Dieser Abschnitt beschreibt den aktuellen Stand und ersetzt die älteren Einschränkungen zu Ausführung, Export und Editorbedienung weiter unten.

- 30 zusätzliche typisierte Bausteine für Ereignisse, Timer, Redstone, Terminal, Logik, Text und Tabellen sowie deutsche Bezeichnungen und verwendbare Standardwerte. Effektbehaftete Ergebnisse wie Ereignisse, Eingaben, Timer-IDs, Tabellen und Peripheral-Rückgaben werden im Ablauf einmal ermittelt; mehrere Datenkabel verwenden denselben Wert. Die Validierung erkennt fehlerhafte Parameter und Ereignisdaten, deren Ausführung nicht vor dem Verbraucher liegt.
- **Datei → Aus Vorlage hinzufügen** erzeugt vier vollständig bearbeitbare Graphen: Hallo Minecraft, Redstone-Takt, Ereignisreaktion und Redstone-Schalter. Vorlagen legen eine zusätzliche Datei an und können als Einstieg gewählt werden. Vorhandene Knoten, Dateien und Layouts bleiben erhalten.
- **Datei → Neue Funktion** erzeugt lokale Funktionen mit Parametern, Rückgaben und expliziten Kartengrenzen. Ihre Aufrufe stehen in der Palette; Parameter und Rückgaben können über Datenverbindungen oder feste Inspektorwerte gesetzt werden. Neue Rückgaben sind zunächst vom Typ `ANY` und lassen sich im Funktionsinspektor typisieren.
- Projektweites Rückgängig/Wiederholen mit maximal 100 Schritten und Erhalt aktueller Serverrevisionen und Versionen; während Speicherung und Konflikt gesperrt. Mehrfachauswahl, interne Zwischenablage und Duplizieren erhalten die internen Ablauf-/Datenverbindungen und vergeben neue Knoten-IDs. Strg+P durchsucht Dateien/Funktionen/Gruppen, Strg+F die aktuellen Knoten. Eine Hilfe erklärt Arbeitsablauf und Tastenkürzel.
- Der Skriptcomputer stellt an allen Multiblock-Teilen das CC:Tweaked-Peripheral `ccvisual` bereit. Ein angeschlossener echter CC-Computer erhält einen schreibgeschützten Mount mit Projektquellen und `run.lua`. `getStatus()` zeigt gespeicherte und veröffentlichte Revision, Dateien und Fehler; `getLauncherPath()` gibt den Startpfad zurück, `deploy()` aktualisiert explizit. Speichern veröffentlicht gültige Quellen automatisch. Änderungen melden das Ereignis `ccvisual_project` mit Anschlussname, veröffentlichter Revision und gegebenenfalls Fehler.
- Laufzeit ausschließlich in CC:Tweaked: `local p = peripheral.find("ccvisual"); shell.run(p.getLauncherPath())`. Ein Lauf verwendet eine isolierte Umgebung, einen eigenen `require`-Cache und feste Projektquellen. Auch später geladene Module mischen keine Revisionen. Externe CC-ROM-Bibliotheken bleiben verfügbar. Der letzte gültige Laufzeitstand wird getrennt vom Entwurf gespeichert und übersteht fehlerhafte Entwürfe und Weltneustarts.
- **Datei → Export / Ausführen** kopiert einen Offline-Lua-Installer für alle Dateien einschließlich verschachtelter Module. Er schreibt ausschließlich in ein neues Zielverzeichnis und liefert denselben Launcher wie der direkte Mount.
- Survival-Rezept aus drei Glasscheiben, vier Eisenbarren, einem fortschrittlichen CC-Computer und Redstone; Rezeptfreischaltung beim Erhalt des CC-Computers. Abbau und Wiederaufstellen innerhalb derselben Welt bewahren die Projektzuordnung im Item. Die Inhalte und Versionen verbleiben in den Weltdaten.

Die normale Projektgrenze von 800 kB einschließlich Historie bleibt bestehen. Zusätzlich darf eine gespeicherte Veröffentlichung maximal 800 kB Quellen/Manifest enthalten; sie enthält keine Graphen oder Historie. Laufende Programme starten nach Änderungen nicht automatisch neu. Lua-Laufzeitfehler erscheinen im CC-Terminal; Aufzeichnungspunkte sind weiterhin IDE-Metadaten und noch kein Debugger mit Haltepunkten oder Live-Wertanzeige. Ein isolierter Zwei-Client-Test und ein vollständiger Spielwelt-End-to-End-Test mit verkabelten Modems bleiben offen.

Prüfung: `./gradlew test build --offline` erfolgreich: 138 Tests, davon 137 bestanden und ein optionaler Heli-Import ohne Quelldaten übersprungen. Der opt-in Clienttest `./gradlew -I devtests/orchestrator-ui.gradle runClient --offline` meldet `ORCHESTRATOR_UI_SUCCESS`: Vorlagenauswahl, Graphbearbeitung, Einstiegsskript, Undo/Redo, Mehrfachauswahl, Duplizieren mit Verbindungen, Funktionsanlage, Kartengrenzen, Installerkopie und kompakte Ansichten werden über die echten Minecraft-Widgets geprüft. Laufzeit-/Exporttests führen generiertes Lua mit Cobalt und dem tatsächlichen `cc.require`-Modul aus. Ein separater Dedicated Server startet mit Rezepten, Loot und Capabilities bis `Done` und speichert alle Dimensionen beim Herunterfahren. Testklassen des Entwicklungsclients sind aus dem Mod-JAR ausgeschlossen.

- [Visueller Einstieg](docs/screenshots/orchestrator/02-hello-graph.png)
- [Neue Funktionskarte](docs/screenshots/orchestrator/05-function-graph.png)
- [Ausführung und Export](docs/screenshots/orchestrator/06-export.png)
- [Kompakte Exportansicht](docs/screenshots/orchestrator/07-compact-export.png)

## Implementiert

- Vorhandener mehrteiliger Skriptcomputer samt Modell, Kollisionsformen und Interaktionsweiterleitung.
- Pro Computer ein benanntes Lua-Projekt mit stabiler Projekt-ID, Arbeitsrevision, mehreren Lua-Dateien, Dateibaum und wählbarem Einstiegsskript. Dateien können angelegt, umbenannt und gelöscht werden; Einstiegsskript und letzte Datei sind vor versehentlichem Löschen geschützt.
- Gemeinsamer Arbeitsstand für Lua und Graph. Änderungen und Ansichtswechsel erzeugen keine benannten Versionen. Speichern erfolgt explizit über die Schaltfläche oder Strg+S.
- Cobalt-Syntaxprüfung ohne Ausführung. Fehlerhafte Lua-Entwürfe bleiben bearbeitbar und speicherbar; fehlerhafte Abschnitte werden in Lua-Codeknoten dargestellt und lassen sich im Graphen korrigieren. Eindeutige Knotenidentitäten und Aufzeichnungseinstellungen bleiben erhalten; nicht mehr passende Datenpunkte werden zur manuellen Zuordnung aufbewahrt.
- Verlustfreier Lua-Import mit Quellhüllen: Zuweisungen, Aufrufe, Rückgaben sowie Bedingungen und Schleifen werden strukturiert dargestellt; weitere Lua-Syntax bleibt in editierbaren Codeknoten erhalten. Unveränderte Strings, Kommentare, Leerraum und Blockgrenzen bleiben erhalten.
- Echter KilaGraph-Canvas mit typisierten Anschlüssen, Methodenein-/ausgängen und bearbeitbaren Methodengraphen. Skripte und benutzerdefinierte Gruppen bilden eine frei verschachtelbare Kartenhierarchie unabhängig von Dateipfaden und Lua-Gültigkeitsbereichen.
- Stabile Knotenidentität durch eindeutige Quelltextzuordnung, eindeutige Anweisungsmerkmale und einzelne Ersetzungen zwischen stabilen Nachbarn. Eindeutig verschobene Abschnitte behalten IDs und Positionen. Mehrdeutige/entfernte Aufzeichnungseinstellungen werden mit altem Knoten und Codebezug zur manuellen Zuordnung erhalten.
- Knoteninspektor mit editierbaren Eigenschaften, sichtbaren Ein-/Ausgabedatenpunkten und getrennten Log-/Debugschaltern pro Datenpunkt. Bei Codeknoten: Eintritt, Abschluss und Fehler. Aufzeichnungseinstellungen sind reine IDE-Metadaten und werden nicht in normalen Lua-Quelltext geschrieben.
- Getrennte Lua-, Graph- und Zuordnungsdiagnostik mit Datei-/Knotenbezug.
- Benannte, unveränderliche Projektversionen mit allen Dateien, Layouts und Aufzeichnungseinstellungen. Text-/Metadatenvergleich und explizite Wiederherstellung als noch ungespeicherter Arbeitsstand.
- Serverautoritative Projekte in den Overworld-Weltdaten (`data/ccvisual_project_<UUID>.dat`). BlockEntities speichern Projektreferenzen und bis zur erfolgreichen Migration gegebenenfalls den Legacy-Graphen.
- Versionierter NBT-Projektcodec (Schema 3 mit Migration von Schema 1/2), einschließlich Kartenhierarchie und vollständigen bearbeitbaren Methodengraphen. Lange Unicode-Texte werden in Stücke zerlegt, um die NBT-UTF-Grenze nicht zu überschreiten.
- Projektprotokoll Version 2: Lesen, Arbeitsstand speichern, Version anlegen. Projekt-ID und Basisrevision werden geprüft; Historie und neue Revisionen bestimmt ausschließlich der Server.
- Konflikte überschreiben keine lokalen Entwürfe. Vergleich, explizite Übernahme des Serverstands oder erneutes Anwenden des Entwurfs auf die aktuelle Revision sind im Editor erreichbar. Änderungen während einer laufenden Speicherung bleiben erhalten.

## Bedienung

1. Skriptcomputer rechts anklicken. Über **Datei ▾** Skripte öffnen, anlegen, umbenennen und verwalten sowie das Einstiegsskript wählen.
2. In **Lua** oder **Graph** bearbeiten. **Skriptkarte ▾** öffnet Projektkarten, Skriptgraph, Definitionsübersicht oder eine Funktion direkt. Rechtsklick öffnet KilaGraphs Kontextmenü, **+ Knoten ▾** die Knotensuche; die Palette erlaubt Klick und Ziehen. Doppelklick öffnet Karten, **Inspektor** deren Eigenschaften und Aufzeichnung. **↑ Karten** navigiert nach außen. **Datei → Kartenhierarchie verwalten** bietet Gruppen, Verschieben und Umbenennen. **Ansicht ▾** enthält Einpassen, Anordnen und Funktionsanschlüsse.
3. **Prüfen** zeigt Syntax-, Graph- und offene Zuordnungsprobleme. Unter **Zuordnen** im Inspektor können erhaltene Aufzeichnungen einem Zielknoten zugeordnet werden; bestehende Einstellungen werden dabei nicht überschrieben.
4. **Speichern** / **Strg+S** überträgt den Arbeitsstand. Der Pfeil neben **Speichern** bietet zusätzlich einen benannten Schnappschuss.
5. **Versionen** zeigt Quelltext, Vergleich und Wiederherstellung. **Laden** verlangt die explizite Ersetzung des aktuellen Entwurfs; anschließend muss gespeichert werden.

Ungespeicherte Entwürfe bleiben beim Schließen und Wiederöffnen desselben geladenen Computers im Client erhalten. Sie sind nicht über einen vollständigen Client-Neustart hinweg persistent. Für dauerhafte Aufbewahrung speichern.

## Grenzen der ersten Etappe

- Maximal 32 Lua-Dateien mit je 65.536 Zeichen, 64 feste Versionen und insgesamt 800 kB NBT-Projektdaten einschließlich Historie. Überschreitungen werden abgelehnt, vorhandene Stände nicht gekürzt. Für weitere Projekte einen weiteren Skriptcomputer verwenden.
- Nicht jede Lua-Struktur wird zu einzelnen Kontroll-/Ausdrucksknoten rekonstruiert. Bei uneindeutigen Umbauten muss die IDE-Metadatenzuordnung manuell repariert werden. Codeknoten bieten noch keine frei gewählten internen Variablen als Datenpunkte.
- Aufzeichnungsschalter konfigurieren zukünftige Instrumentierung; aktuell werden keine Laufzeitlogs erzeugt.
- Noch keine ausführende CC-Laufzeit im Skriptcomputer, Exportvarianten Normal/Log/Debug, Geräteübertragung, Modem-/Disketten-Testkreisläufe, GitHub-Synchronisierung, Monitor-Touchspiegelung oder zusätzliche Lua-Grafik-/Schriftbibliothek.
- Projektcodec und Netzwerkprotokoll sind bewusst versioniert; künftige Schemas werden nicht still als leere Projekte geöffnet.

## Prüfung

`./gradlew test build` ist mit Java 21 erfolgreich: 35 Tests, keine Fehler. Ein separater Dedicated Server in `/tmp` startet bis `Done` und wurde mit regulärem Speicher-Shutdown beendet.

Automatisierte Tests decken Quelltext-/Metadatenerhalt, mehrdeutige Zuordnung und Reparatur, ungültige Lua-Entwürfe, Ausdrucksverbindungen, Dateiverwaltung, Versionen und Wiederherstellung, NBT-Disk-Roundtrip, Unicode, Legacy-Graphübernahme, Paketcodec und konkurrierende Editorstände ab.

Der reale Entwicklungsclient wurde gestartet; Lua-Ansicht und Syntaxsperre wurden im Spiel angesehen. Die automatisierte native Maussteuerung unter Wayland war unzuverlässig. Eine vollständige interaktive Prüfung aller Dialoge und ein echter Zwei-Client-Netzwerktest sind deshalb noch offen; die Konfliktfälle sind durch automatisierte Session-/Server-Speichertests abgedeckt.

## Zahlen-, Vektor- und Matrizenrechner (18.10.2026)

Die Palette enthält unter **Mathematik** `math.number`, `math.vector` und `math.matrix`. Alle drei sind reine Datenknoten. Im Knoteninspektor unter **Eigenschaften** schalten die Schaltflächen Operation, Dimension und den angezeigten Eingang weiter. Zahlen werden direkt eingegeben; Vektoren zeigen Komponentenfelder und Matrizen ein quadratisches Raster. Verbundene Eingänge behalten ihre Festwerte, verwenden zur Ausführung aber die Verbindung.

`NodeTypeRegistry.resolve(node)` liefert für Canvas, Inspektor, Validierung, Projektmetadaten und Generator die dynamische Definition aus `MathNodes`. Die bestehenden Definitionen einschließlich `operator.binary` bleiben verfügbar. Flache Parameter heißen `operation`, `dimension`, `a`/`b`/`scalar`, `a_1` oder `a_1_1` usw. Das vorhandene Speicherformat bleibt bestehen. Nicht verwendete Komponenten bleiben für spätere Wechsel erhalten; neu hinzukommende Komponenten starten bei null. Nicht mehr passende Datenverbindungen werden entfernt und im Inspektor genannt. Bei einem Dimensionswechsel, der die aktuelle Operation ausschließt, wird Addition gewählt.

Lua verwendet numerische Arrays und verschachtelte Arrays. Die benötigte Rechenhilfe wird einmal je Datei vorangestellt. Dynamische Typ-/Dimensionsfehler und ungültige Rechenoperationen melden Rechner, Knoten-ID und gegebenenfalls Eingang. Determinante und Inverse verwenden Eliminierung mit partieller Pivotisierung; die Singularitätsschwelle beträgt `max(abs(A[i][j])) * n * 2.220446049250313e-16`. Numerisch singuläre Matrizen führen bei beiden Operationen zu einem Fehler. Die Normierung skaliert vor dem Quadrieren, um Über-/Unterlauf zu vermeiden. Handgeschriebenes Lua wird weiterhin erhalten; eine Rekonstruktion von Rechenknoten daraus findet nicht statt.

Prüfung: `./gradlew test build --offline` erfolgreich, **48 Tests ohne Fehler**. Cobalt führt jede Operation aus, einschließlich aller unterstützten Dimensionen, wechselnder Ergebnistypen, gemeinsamer Datenabhängigkeiten, Pivottausch, dynamischer Fehler, Singularität und skalenabhängiger Toleranz. Weitere Tests prüfen bekannte Dimensionskonflikte, fehlerhafte Komponenten, Operations-/Dimensionswechsel, flache NBT-Parameter, Verbindungen, Projektversionen und Wiederherstellung. Die bestehenden Graph-/Projekttests bestehen weiterhin.

Der reproduzierbare Entwicklungsclient-Test läuft mit `./gradlew -I devtests/math-ui.gradle runClient --offline`. Er bedient die echten Canvas- und Inspektorwidgets im Minecraft-Renderloop mit einem Testprojekt, prüft zwei Datenverbindungen, Operationswechsel, entfernte Verbindungen, das 4×4-Raster, ungültige Eingaben sowie NBT-Speichern/Laden und Wiederöffnen derselben Editorsitzung. Er beendet den Client danach selbst. Seine Quellen sind aus regulären Mod-Builds ausgeschlossen; die Laufartefakte liegen in `build/math-ui`. Ein Server ist für diesen UI-Test nicht erforderlich.

Aktuelle Screenshots des erfolgreichen Clientlaufs bei 1440×900, GUI-Skalierung 2:

- [Alle drei Rechner, Mathematik-Palette und Verkabelung](docs/screenshots/math/01-calculators-wired.png)
- [Zahlenrechner: Operationswechsel und fester Zahlenwert](docs/screenshots/math/02-number-inspector.png)
- [Vektorrechner: Komponenten und Meldung zur entfernten Verbindung](docs/screenshots/math/03-vector-operation-change.png)
- [Matrizenrechner: 4×4-Zahlenraster](docs/screenshots/math/04-matrix-grid-4x4.png)
- [Ungültige Zahl mit Bezug auf Knoten, Eingang und Komponente](docs/screenshots/math/05-invalid-number.png)
- [Wieder geöffnete Matrix nach NBT-Speicherung und Projektversion](docs/screenshots/math/06-reopened-matrix.png)

## Semantische Lua-Funktionskarten (23.10.2026)

- Alle benannten, lokalen, methodischen, verschachtelten, einzeiligen und direkt an Variablen gebundenen Funktionen werden projektweit katalogisiert. Jede Definition besitzt eine stabile UUID, deutsche Anzeige-/Pin-Namen, den unveränderten Lua-Namen, Parameter, Mehrfachrückgaben, Typableitung und einen eigenen Funktionsgraphen.
- Aufrufstellen sind eigene Karteninstanzen. `require`-Aliase, Konstruktorzuweisungen und spätere Methodenaufrufe werden aufgelöst; implizites `self` und erkennbare Variablenübergaben erzeugen Datenkanten. Fehlende frühere Definitionen bleiben als Projektproblem sichtbar.
- Bedingungen und Schleifen erscheinen als kompakte Ablaufknoten; der vollständige Restkörper bleibt als Raw-Lua-Abschnitt und parallel als bytegetreuer Lua-Text erhalten. Verankerte Aufrufänderungen schreiben nur in den betroffenen Funktionsbereich zurück.
- Kontrollfluss ist weiß, Eventfluss violett und nur innerhalb desselben `FlowKind` verbindbar. Datenpins verwenden ihre Typfarben. `os.pullEvent`, `os.pullEventRaw` und `os.queueEvent` erzeugen korrigierbare Event-Pins. Anzeigenamen, Pin-Namen, Typüberschreibungen und manuelle Events sind im Funktionsinspektor editierbar.
- **Definitionen** zeigt je ausgewählter Lua-Datei wirklich alle Karten, einschließlich lokaler und verschachtelter Funktionen, in einer schreibgeschützten Übersicht. Doppelklick öffnet die Funktionsansicht; Breadcrumb und **Hauptgraph** führen zurück. **Anordnen** setzt ein deterministisches Links-nach-rechts-Layout, **Einpassen** zentriert den gesamten Graphen. Große Funktionsgraphen öffnen für die Prüfung automatisch an einem lesbaren Startpunkt; Karten und Schrift skalieren gemeinsam. Kartenbreiten passen sich zwischen 160 und 260 Pixeln an.
- Schema 2 speichert abgeleitete Aufrufdaten und gültige Quellanker kompakt und rekonstruiert sie aus der Lua-Quelle. Der reale Heli-Import umfasst 17 Laufzeitdateien und exakt 149 stabile Karten; Installer und `tests/` bleiben außen vor. Das NBT-Projekt benötigt 671.262 Byte und bleibt damit unter dem bestehenden 800-kB-Limit.

Verifikation: `./gradlew build` erfolgreich; 60 reguläre Tests laufen (ein Heli-Test ohne konfiguriertes Quellverzeichnis übersprungen), der reale Heli-Abnahmetest läuft mit `HELI_SOURCE_DIR=…` zusätzlich erfolgreich. Der automatisierte NeoForge-Clienttest `./gradlew -I devtests/heli-functions-ui.gradle runClient` rendert und prüft Definitionsübersicht, `C:update`, `I:output` und `U.render` und beendet sich selbst.

- [Heli-Definitionskarten](docs/screenshots/heli/01-heli-definitionskarten.png)
- [`C:update` – Flugregelung](docs/screenshots/heli/02-control-graph.png)
- [`I:output` – typisierte Aufrufkarte](docs/screenshots/heli/03-io-graph.png)
- [`U.render` – Raw Lua und Schleifenfluss](docs/screenshots/heli/04-ui-graph.png)

## Integrierte Editorbedienung (27.10.2026)

- Gemeinsame Farben, Konturen, Auswahlzustände und Menüs für Toolbar, Graph und Projekt-/Inspektordialoge. Die Werkzeugleiste bricht bei schmalen Fenstern um; Dateibaum, Menüs und große Eingaberaster bleiben per Scrollen beziehungsweise Seiten erreichbar. Zoom und Ausschnitt bleiben bei Rückkehr und Fensteränderungen erhalten.
- Einfügen per Rechtsklick mit Suche am angeklickten Ort, über **+ Knoten** oder durch Klick/Ziehen in der klappbaren Palette. Alle drei Wege verwenden `NodeTypeRegistry.creatable()`; abgeleitete Lua-Strukturknoten werden nicht als frei erstellbar angeboten. Rechts-/Mitteldrag verschiebt den Ausschnitt, Mausrad zoomt am Mauspunkt, Entf löscht den ausgewählten Knoten. Rechtsklick auf einen verbundenen Eingang trennt die Verbindung.
- Echte Dropdowns für Operation, Dimension, Eingang, Datentyp, Ereignisrichtung, Wahrheitswert, Operator und Peripheral-Seite. Enter übernimmt einzeilige Textdialoge, Strg+Enter mehrzeilige. Escape schließt zuerst das Menü oder bricht die laufende Verbindung ab.
- Graph und Inspektor verwenden denselben aktuellen Haupt-/Funktionsgraph, dieselbe Projektregistry und dieselben Knoten-IDs. Aufzeichnungspunkte enthalten auch dynamische Funktionsanschlüsse. Einstellungen bleiben beim Layouten, Speichern und Wiederöffnen erhalten; entfallene Anschlüsse bleiben zur Neuzuordnung erhalten.
- Importierte Funktionskörper erlauben Layout, Aufrufeigenschaften und Aufzeichnung. Knoten-/Kantenstruktur und nicht rückschreibbare Eigenschaften werden sichtbar über Lua bearbeitet; das Modell weist entsprechende Graphänderungen zurück, statt reine Metadaten mit abweichendem Lua-Verhalten zu speichern.

Prüfung: `./gradlew test build --offline -Pkotlin.incremental=false` erfolgreich (66 Tests, keine Fehler, ein optionaler Heli-Importtest ohne Quellverzeichnis übersprungen). Der reale Rechner-Clienttest meldet `MATH_UI_SUCCESS`. Der neue opt-in Clienttest `./gradlew -I devtests/editor-ui.gradle runClient --offline` meldet `EDITOR_UI_SUCCESS`: Rechtsklicksuche und Einfügen, direkte Dropdownauswahl, Escape, Rechtsdrag über Screen-Ereignisse, Ausschnittserhalt, Funktionsknoten/Inspektor-Identität, dynamische Aufzeichnung, Codec-Roundtrip, Löschen sowie kompakte Ansicht bei GUI-Skalierung 4 sind geprüft. Beide Clienttests bleiben aus regulären Mod-Builds ausgeschlossen.

Der zusätzliche Heli-Importtest mit lokalem `HELI_SOURCE_DIR` ist ebenfalls erfolgreich: 17 Dateien, 149 Funktionskarten, 671.262 Byte Projektdaten. Regressionstests prüfen außerdem die Ablehnung nicht rückschreibbarer Funktionsgraphänderungen und den Erhalt von Aufzeichnungen nach dem Entfernen ihrer Funktionsdefinition.

- [Rechtsklick-Knotensuche](docs/screenshots/editor/02-rechtsklick-suche.png)
- [Direkte Operationsauswahl](docs/screenshots/editor/04-operation-dropdown.png)
- [Funktionsknoten und seine Aufzeichnungspunkte](docs/screenshots/editor/06-inspektor-gleicher-knoten.png)
- [Kompakte Ansicht mit sichtbarer Auswahl](docs/screenshots/editor/07-kompakte-ansicht.png)

## KilaGraph und verschachtelte Karten (27.10.2026)

Dieser Abschnitt ersetzt die früheren Einschränkungen zur schreibgeschützten Funktionsstruktur und das abgeleitete Schema-2-Speichermodell.

- `NodeGraphCanvas` projiziert das gespeicherte Graphmodell auf den echten `KGGraphView`. Auswahl, Verschieben, Zoom, Kontextmenüs und Verkabelung laufen durch KilaGraph; jede Änderung wird wieder mit der Lua-Registry validiert. Domain-Pin-IDs werden für die nativen Ports reversibel kodiert. KilaGraph 21.1.0.16 und LDLib2 2.2.44 einschließlich ihrer Laufzeitbibliotheken sind im Mod-JAR enthalten.
- Eine Skriptkarte enthält ihren ausführbaren Lua-Graphen und die eigenen Methodenkarten. Jede Funktion erhält eine stabile Karte, einschließlich lokaler, verschachtelter und anonymer Funktionen. Methodenkörper besitzen echte Anweisungsknoten und explizite `function.input`/`function.output`-Grenzen mit Parameter-/Rückgabeanschlüssen. Einfügen, Löschen, Eigenschaften und neue Verbindungen schreiben den betroffenen Funktionskörper zurück, ohne seine Deklaration oder den umgebenden Closure-Bereich zu verlieren.
- `LuaNodeSource` erhält unveränderte Kommentare, Leerraum, Zeilenenden und Quellhüllen auch im eigenständigen Graphmodell. Bedingungen und Schleifen sind verzweigte Ablaufgraphen. Lua ohne eigenen semantischen Knotentyp bleibt als bearbeitbarer Codeknoten erhalten; die vollständige Darstellung setzt keine Rekonstruktion jedes Ausdrucks als Einzelknoten voraus. Unterstützt wird der CC:Tweaked-/Cobalt-Lua-Dialekt. Ungültige Textentwürfe bleiben wie bisher speicherbar und sperren die Graphbearbeitung bis zur Korrektur.
- Verdrahtete Ausgaben von ausführbaren Aufrufknoten werden einmal ausgewertet und über vorhandene Ergebnisvariablen oder lokale temporäre Variablen weitergegeben. Mehrfachrückgaben und explizit verdrahtete Methodenempfänger behalten ihre Bedeutung. Unveränderte Ausdrucksteilgraphen bleiben bei späteren Lua-Textänderungen erhalten.
- `ProjectCardHierarchy` organisiert Skripte und weitere Gruppen unabhängig von Dateipfaden und Lua-Gültigkeitsbereichen. Gruppen dürfen sich beliebig tief innerhalb des Ressourcenlimits von 256 Gruppen verschachteln; Hierarchiezyklen und verwaiste Zuordnungen werden abgelehnt. Gruppen lassen sich auflösen, wobei ihre Inhalte eine Ebene nach außen wandern. Kartenpositionen und Hierarchie gehören zu jedem Versionssnapshot. Die Gruppenansicht ist eine Navigationsansicht mit verschiebbaren Karten. Ihre Lua-Ansicht liefert ein kopierbares Paket aus verschachtelten Tabellen und Skriptfunktionen; sie startet Skripte erst beim Aufruf von `run(...)`.
- Schema 3 speichert vollständige Methodengraphen einschließlich benutzerdefinierter Ausdrucksknoten, Grenz-IDs und Verbindungen verlustfrei komprimiert. Bisherige unkomprimierte Graphdaten und Schemas 1/2 bleiben lesbar. Komprimierte NBT-Daten werden beim Lesen und Schreiben mit gemeinsamen Größen- und Allokationsbudgets geprüft (4 MiB je Graph, 16 MiB je Projekt samt Historie); das bisherige 800-kB-Übertragungslimit bleibt bestehen. Numerische Graphparameter behalten ihren konkreten Typ beim Speichern.

Prüfung: `HELI_SOURCE_DIR=/tmp/heli-graph-source/HeliSteuerungSkriptPack ./gradlew --offline test build` erfolgreich: **102 Tests, keine Fehler und keine übersprungenen Tests**. Der reale Import umfasst weiterhin 17 Dateien und 149 benannte Funktionen, zusätzlich jetzt 24 anonyme Funktionen, insgesamt **173 Karten**. Das vollständige Projektformat benötigt **556.825 Byte**. Ausführungstests mit Cobalt prüfen insbesondere einmalige Aufrufauswertung, getrennte Rückgabewerte und Closure-Erhalt.

Der separate native Clienttest `./gradlew --offline -I devtests/kilagraph-ui.gradle runClient` prüft reale KilaGraph-Widgets, typisierte Methodensockets, Daten-/Kontrollverbindungen, Verschieben, Kartenaktivierung, Kontextmenü, Knotensuche, Löschen und Ausschnittserhalt. Der Clienttest `devtests/card-hierarchy-ui.gradle` meldet `HIERARCHY_UI_SUCCESS`: Gruppen-/Skript-/Methodennavigation, Grenzknoten, Rückweg, Dateimanager, Inspektor, Gruppenanlage, Verschieben, Auflösen und die kopierbare Lua-Paketansicht wurden geprüft. Die Test-Hooks werden nicht in das Mod-JAR aufgenommen. Frühere Screenshots und UI-Hooks dokumentieren den damaligen Canvas; die neuen KilaGraph-Screenshots liegen unter `docs/screenshots/kilagraph`.


## Rechte Inspektorspalte und Peripheral-Spitznamen (29.10.2026)

- Die bisherige rechte Knotenpalette ist ins native Rechtsklickmenü verschoben: **Knoten hinzufügen** enthält Kategorien, **Knoten suchen …** öffnet die Suche und fügt am ursprünglichen Klickpunkt ein. **+ Knoten**, Leertaste und Einfg bleiben als Suchzugänge erhalten.
- Der Inspektor steht dauerhaft rechts neben dem Graphen, bis zu 300 Pixel breit wie im Mathematik-Atlas. Er folgt derselben Knotenauswahl und zeigt Eigenschaften, Aufzeichnung und Zuordnungen. Zahlen-/Vektor-/Matrixwerte aktualisieren Graph und Lua direkt; Tab und Umschalt+Tab wechseln die Felder. Kurze Ansichten scrollen, schmale Aufzeichnungszeilen und Seitenaktionen werden untereinander dargestellt.
- Tastatur- und Mausfokus trennen Inspektoreingaben von Graphaktionen. Auswahlwechsel ersetzen nur die Inspektor-Controls; der Canvas und sein Ausschnitt bleiben erhalten. Projektfehler öffnen den Inspektor ebenfalls in der Spalte. Der frühere separate Knoteninspektor wurde entfernt.
- **Gerät per Spitzname** ergänzt den bisherigen Seitenadapter mit `Spitzname: String → Peripheral`. Die optionale native API `ccvisual.peripherals` löst aktuelle TeutonLib-Quellnamen des ausführenden Computers zur stabilen Peripheral-Adresse auf. Leere, fehlende und mehrdeutige Spitznamen erzeugen Lua-Fehler. Auch exportierte Programme mit diesem Knoten benötigen CCVisual und TeutonLib zur Laufzeit.
- Kontrollfluss verwendet ausdrücklich Weiß; Boolean bleibt Rot. Dadurch hängen die Farben nicht mehr vom gleichfarbigen LDLib-Fallback ab.

Der neue opt-in Clienttest `./gradlew --offline -I devtests/sidebar-ui.gradle runClient` meldet `SIDEBAR_UI_SUCCESS`: echte Knotenauswahl, direkte Werte-/Lua-Aktualisierung, wiederholte Feldklicks, Feldwechsel, Tab-Navigation, Toolbar-Fokus, Dropdown/Escape, Aufzeichnung/Codec, leere Auswahl, GUI-Skalierung 4 und Kontextsuche. Die bisherigen KilaGraph- und Rechner-Clienttests sind ebenfalls erfolgreich und auf die neue Oberfläche angepasst. Die zusätzlichen Peripheral-Tests prüfen Auflösung, Fehlerfälle, verbundene Stringeingänge, Lua-Ausführung und Persistenz im Skript- und Methodengraphen. Der bisherige Editor-Clienttest meldet ebenfalls `EDITOR_UI_SUCCESS`. Der abschließende reguläre Lauf `./gradlew test build --offline -Pkotlin.incremental=false` ist erfolgreich: 147 Tests, davon 146 bestanden und ein optionaler Heli-Importtest ohne Quellverzeichnis übersprungen. Die Mod-JAR enthält keine UI-Test-Hooks.

- [Inspektorspalte mit direkter Zahleneingabe](docs/screenshots/sidebar/02-live-number-properties.png)
- [Operationsauswahl in der Spalte](docs/screenshots/sidebar/03-operation-dropdown.png)
- [Kompakte, scrollbare Ansicht](docs/screenshots/sidebar/07-compact-inspector.png)
- [Knoten hinzufügen und suchen im Rechtsklickmenü](docs/screenshots/sidebar/08-context-node-catalog.png)
