# CCVisual Project Notes

Dieses Dokument haelt Versionsentscheidungen, offene Designfragen und Hinweise fuer folgende Phasen fest.

## Phase 0: Versionsentscheidungen (2026-07-13)

### Kotlin for Forge

- Entscheidung: `thedarkcolour:kotlinforforge-neoforge:5.11.0`.
- Loader-Bereich in `neoforge.mods.toml`: `[5,)`.
- Lokale Fundstelle: `TerrArchitecture v7/minecraft/mods/kotlinforforge-5.11.0-all.jar` und die identische Server-JAR unter `TerrArchitecture v7/server/mods/`. Damit entspricht die Build-Abhaengigkeit der im VoxelTeuton-Pack installierten KFF-Version.
- Gegenprobe: `META-INF/jarjar/metadata.json` in der lokalen JAR nennt KFF-Komponenten 5.11.0 und Kotlin 2.3.0. Das offizielle Maven-POM unter <https://thedarkcolour.github.io/KotlinForForge/thedarkcolour/kotlinforforge-neoforge/5.11.0/kotlinforforge-neoforge-5.11.0.pom> bestaetigt dieselben Versionen.

### Kotlin-Compiler

- Entscheidung: Kotlin-Gradle-Plugin `org.jetbrains.kotlin.jvm` 2.3.0.
- Fundstelle: Das offizielle KFF-5.11.0-POM deklariert `kotlin-stdlib`, `kotlin-reflect`, `kotlin-stdlib-jdk7` und `kotlin-stdlib-jdk8` jeweils in Version 2.3.0. Die eingebettete `META-INF/jarjar/metadata.json` der lokal installierten KFF-JAR bestaetigt dies.
- Konsequenz: Keine unabhaengige Aktualisierung des Kotlin-Plugins; KFF und Compiler bleiben gekoppelt.

### CC:Tweaked API

- Entscheidung: `cc.tweaked:cc-tweaked-1.21.1-forge-api:1.120.0` als `compileOnly`; Laufzeitbereich `[1.120.0,1.121.0)`.
- Fundstelle: Der lokale Client-Mods-Ordner von `TerrArchitecture v7` enthaelt `cc-tweaked-1.21.1-forge-1.120.0.jar`. <https://maven.squiddev.cc/cc/tweaked/cc-tweaked-1.21.1-forge-api/maven-metadata.xml> listet 1.120.0, und die offizielle 1.21.x-Javadoc verwendet `cc-tweaked-1.21.1-forge-api:1.120.0`: <https://tweaked.cc/mc-1.21.x/javadoc/>.
- Konsequenz: Build-API und aktuelle Pack-Laufzeit sind auf 1.120.0 vereinheitlicht.

### Minecraft, NeoForge und Mappings

- Minecraft: 1.21.1.
- NeoForge: 21.1.235. Fundstelle: offizielles Maven-Metadata <https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml>; 21.1.235 ist dort fuer die 1.21.1-Linie vorhanden (Abruf 2026-07-13).
- Parchment: 2024.11.17 fuer Minecraft 1.21.1, entsprechend der Projektvorgabe und MDK-Vorlage.

## Offene Designfragen

- Entschieden: CC:Tweaked ist ab dem Skriptcomputer eine harte Laufzeitabhaengigkeit. Das Blockmodell referenziert die Advanced-Computer- und Advanced-Monitor-Texturen aus CC:Tweaked 1.120.0.
- Die Lizenz bleibt vorlaeufig `All Rights Reserved`, bis Alex eine andere Lizenz festlegt.

## Merkposten fuer die naechste Phase

- Das NodeGraph-Datenmodell muss Code-Snippets als wiederverwendbare Node-Gruppen abbilden koennen.
- Das NodeGraph-Datenmodell muss integrierte API-Dokumentation pro Node vorsehen.
- In Phase 0 werden weder Block-/BlockEntity-, GUI-, NodeGraph-, Lua-Codegen-/Parser- noch Export-Funktionen implementiert.

## Phase-0-Verifikation (2026-07-13)

- `./gradlew clean build`: erfolgreich mit NeoForge 21.1.235; das erzeugte JAR enthaelt nur die Kotlin-Modklasse und `META-INF/neoforge.mods.toml`.
- `./gradlew dependencies --configuration compileClasspath`: KFF 5.11.0 und alle Kotlin-Stdlib-Module werden einheitlich auf 2.3.0 aufgeloest; CC:Tweaked `forge-api` 1.120.0 ist vorhanden.
- `./gradlew runClient`: erfolgreicher Start bis ins Hauptmenue ohne Crash-Report. Das Log bestaetigt `Kotlin For Forge Enabled!`, den Kotlin-Modcontainer fuer `dev.teutonstudio.ccvisual.CCVisual`, `CCVisual geladen` und den Ressourcen-Namespace `mod/ccvisual`.

## Skriptcomputer-Grundlage (2026-07-13)

- Registriert sind `ccvisual:script_computer` als Block und BlockItem sowie ein gleichnamiger BlockEntity-Typ.
- Das gelieferte Blockbench-Modell wurde in ein gueltiges 1.21.1-Blockmodell ueberfuehrt. Die nicht unterstuetzte 50-Grad-Rotation wurde auf den groessten zulaessigen Vanilla-Wert 45 Grad korrigiert.
- Computer und Bildschirm verwenden Texturen aus CC:Tweaked 1.120.0; `computercraft` ist deshalb nicht mehr optional.
- Das Modell besitzt vier horizontale Ausrichtungen, eine zur 3x3-Ausdehnung passende abgestufte Kollisions-/Interaktionsform und eine Platzierungspruefung auf freien Raum. Unsichtbare Strukturteile reservieren danach alle betroffenen Zellen und leiten Abbau sowie Interaktion an den Anker weiter.
- Die BlockEntity speichert und synchronisiert eine stabile NodeGraph-ID plus monotone Revision. Das eigentliche NodeGraph-Datenmodell und die GUI sind weiterhin nicht implementiert.
- Client- und Dedicated-Server-Smoke-Tests starten mit CC:Tweaked 1.120.0 erfolgreich; der Server erreicht den Zustand `Done`.

## Phase 2: P0-Selbstinspektion (2026-07-14)

### Off-Screen-GUI-Rendering

- `GuiGraphics` besitzt keinen eigenen Framebuffer und keinen RenderTarget-Parameter. Seine Zeichenoperationen laufen ueber den uebergebenen `MultiBufferSource.BufferSource` und damit gegen den aktuell gebundenen OpenGL-Framebuffer; `GuiGraphics.flush()` schliesst dessen Batches ab.
- Die belastbare 1.21.1-Pipeline ist deshalb: `TextureTarget` auf dem Render-Thread anlegen, `bindWrite(true)`, einen `GuiGraphics(Minecraft, minecraft.renderBuffers().bufferSource())` erzeugen, Inhalt zeichnen und `flush()`, danach zwingend `minecraft.mainRenderTarget.bindWrite(true)` zum Wiederherstellen. Das Color-Attachment des Targets kann anschliessend als Textur auf der Bildschirmgeometrie verwendet werden. Target-Groesse und GUI-Pose muessen die gewuenschte virtuelle Aufloesung selbst abbilden, weil `GuiGraphics.guiWidth/guiHeight` weiterhin die Fenstergroesse melden.
- Lokale Quellen: `build/moddev/artifacts/neoforge-21.1.235-sources.jar`, insbesondere `GuiGraphics.java`, `RenderTarget.java`, `TextureTarget.java`. Vanillas `Minecraft.grabPanoramixScreenshot` ist die Referenz fuer den Lebenszyklus (`TextureTarget`, `bindWrite(true)`, `destroyBuffers`, Wiederbinden des Haupttargets), rendert dort allerdings Weltinhalt statt Widgets. Eine fertige Vanilla-Referenz, die einen kompletten `Screen` in eine Textur rendert, ist in den 1.21.1-Quellen nicht vorhanden.

### Mehrzeilen-Editor

- Bestaetigt: `net.minecraft.client.gui.components.MultiLineEditBox` ist in Minecraft 1.21.1 vorhanden. Der oeffentliche Konstruktor sowie `setValue`, `getValue`, `setValueListener` und `setCharacterLimit` sind direkt nutzbar. Der Lua-Modus verwendet diese Klasse.
- Quelle: dieselbe lokale NeoForge/Minecraft-Quellen-JAR, `net/minecraft/client/gui/components/MultiLineEditBox.java`.

### Annotation-Discovery

- `ModList.get().getAllScanData()` sammelt laut NeoForge/FML-4.0.42-Quellcode die Scan-Ergebnisse der unterschiedlichen Owning Files aus der vollstaendigen sortierten Modliste. Die Infrastruktur kann Annotationen damit grundsaetzlich ueber alle geladenen Mod-JARs liefern, nicht nur aus CCVisual.
- Das reicht trotzdem nicht fuer einen verlaesslichen CC:Tweaked-Peripheral-Katalog: `@LuaFunction` sitzt oft auf konkreten Laufzeitklassen, dynamische Peripherals koennen `IDynamicPeripheral` verwenden, und Scan-Daten liefern weder konkrete Instanzen noch deren Netzwerkseite/Identitaet. Deshalb wird Option B (Reflection an der konkreten `IPeripheral`-Instanz) zuerst umgesetzt. Option A bleibt bewusst zurueckgestellt, bis Instanz-Discovery und dynamische Methoden stabil sind.
- Quellen: FML `ModList.java` (`getAllScanData`: distinct Owning Files -> `IModFile.getScanResult`) und `ModFileScanData`; CC:Tweaked Core API 1.120.0, `LuaFunction.java` und `IPeripheral.java`.

### Vorhandenes Graph-Modell

- Unter `src/main` existierten vor Phase 2 keine NodeGraph-, Node-, Pin-, Registry-, Snippet-, Codegen- oder Parser-Klassen. Die einzige Vorarbeit war die persistente UUID-/Revisionsreferenz in `ScriptComputerBlockEntity`; das Phase-2-Modell wird daher einmalig neu angelegt und nicht parallel zu Altklassen aufgebaut.

## Phase-2-Zwischenstand und offene Integrationspunkte (2026-07-14)

- Implementiert und build-verifiziert sind Graph-/Pin-Modell, Built-in-Registry, Snippet-Katalog, konkrete `IPeripheral`-Reflection, Lua-Codegen, konservativer verlustfreier Lua-Import, persistenter/synchronisierter `representationMode`, vier Dialogmodi mit `MultiLineEditBox` sowie ein Pan-/Zoom-/Drag-Canvas.
- Der Parser bildet derzeit einfache Zuweisungen und Funktionsaufrufe strukturiert ab. Kontrollbloecke und sonstige Syntax werden entsprechend der Fallback-Regel als Raw-Lua erhalten. Eine Cobalt/LuaJ-AST-Abhaengigkeit war im bestehenden Projekt und in den Phase-0-Notizen nicht tatsaechlich ausgewaehlt; eine vollstaendige strukturierte Rekonstruktion von If/While bleibt deshalb offen.
- Noch nicht abgeschlossen: serverautoritative Speicherung/Netzwerkuebertragung des eigentlichen `NodeGraph`, Klick-Ziehen zum Erzeugen neuer Edges, Live-Abfrage wirklich angeschlossener Peripherie am CC-Netzwerk, der BlockEntityRenderer samt Off-Screen-Textur-Quad sowie ein interaktiver Client-Smoke-Test. Der aktuelle Dialogzustand ist nur clientlokal; damit ist die Gesamt-Definition-of-Done noch nicht erreicht.
- Verifikation: `./gradlew build` und die Unit-Tests sind erfolgreich. `runServer` erreicht mit CC:Tweaked den Zustand `Done`; Client-/Weltanzeige-Smoke-Test steht wegen der genannten offenen Renderer-/Netzwerkpunkte aus.

## Phase 2b: P0-Selbstinspektion (2026-07-14)

### Ist-Zustand der Graph-Speicherung

- Vor Phase 2b speichert `ScriptComputerBlockEntity` ausschliesslich `nodeGraphId`, `nodeGraphRevision` und `representationMode` in NBT und im BlockEntity-Update-Tag.
- Der eigentliche Inhalt entsteht in `EditorScreen` als `NodeGraph()` und lebt nur im Client-Screen. Node-Positionen, importierter Lua-Inhalt und Edges gehen beim Schliessen beziehungsweise erneuten Oeffnen verloren. Es existiert weder ein serverseitiger Graph-Speicher noch ein Payload fuer Graph-Aenderungen. Das ist die Kernluecke dieser Phase.

### NeoForge-Networking in der verwendeten Version

- Gegen `build/moddev/artifacts/neoforge-21.1.235-sources.jar` geprueft: Payloads implementieren `CustomPacketPayload`, werden ueber `RegisterPayloadHandlersEvent` und einen versionierten `PayloadRegistrar` mit `playToServer`/`playToClient` registriert und verwenden einen `StreamCodec` fuer `RegistryFriendlyByteBuf`.
- Handler erhalten `IPayloadContext`; dessen `player()` liefert den Absender und `reply(...)` antwortet auf die aktuelle Verbindung. `PacketDistributor.sendToServer(...)` versendet Client-Intents, `sendToPlayersTrackingChunk(...)` verteilt den autoritativen Stand an beobachtende Clients.
- Quellen: `net/minecraft/network/protocol/common/custom/CustomPacketPayload.java`, `net/neoforged/neoforge/network/event/RegisterPayloadHandlersEvent.java`, `network/registration/PayloadRegistrar.java`, `network/handling/IPayloadContext.java` und `network/PacketDistributor.java` aus der genannten lokalen 21.1.235-Quellen-JAR.

### Synchronisationsentscheidung

- Phase 2b verwendet vollstaendige Graph-Snapshots statt Diffs. Jeder Client-Intent traegt Graph-ID und Basisrevision; nur der Server validiert und erhoeht die Revision. Bei Annahme oder Ablehnung wird der kanonische Snapshot zurueckgesendet, sodass optimistische Client-Aenderungen bestaetigt oder zurueckgenommen werden koennen.
- Fuer Skriptgraphen mit begrenzter Node-/Edge-Anzahl ist dies einfacher, deterministischer und robuster gegen Paketverlust, Versionsunterschiede und konkurrierende Bearbeitung. Auf Diffs wird erst umgestellt, falls reale Messungen problematische Payloadgroessen zeigen.

## Phase-2b-Ergebnis (2026-07-14)

- Der kanonische `NodeGraph` liegt jetzt in `ScriptComputerBlockEntity`, wird zusammen mit UUID, Revision und Darstellungsmodus in NBT gespeichert und ueber den BlockEntity-Update-Tag an neu hinzukommende beziehungsweise erneut verbindende Clients uebertragen.
- Graph-Aenderungen werden als vollstaendige, revisionsgebundene Intents an den Server gesendet. Der Server prueft Reichweite, Graph-ID, Basisrevision, Groessenlimits, Node-/Pin-Referenzen, Richtungen und Datentypen. Angenommene Aenderungen erhoehen die Revision und werden als Snapshot an Chunk-Beobachter verteilt; Ablehnungen antworten dem Absender mit dem kanonischen Snapshot.
- Der Canvas rendert die Pins aus der `NodeTypeRegistry`, erlaubt typgeprueftes Ziehen von Output nach Input, zeigt die temporaere Verbindung und Konflikte an und entfernt eingehende Verbindungen per Rechtsklick. Optimistische Aenderungen werden bei Serverablehnung sichtbar zurueckgenommen.
- Weiterhin absichtlich offen fuer Folgeprompts: die Live-Abfrage tatsaechlich angeschlossener CC:Tweaked-Peripherie und der In-World-BlockEntityRenderer mit Off-Screen-Textur. Die bereits vorhandene Reflection erzeugt Typdefinitionen nur aus einer ihr uebergebenen `IPeripheral`-Instanz; sie sucht noch nicht selbst im Netzwerk.
- Automatisch verifiziert: Unit-Tests einschliesslich eines strukturell ungueltigen Graphpakets, `./gradlew build`, Dedicated-Server-Start bis `Done` sowie Client-Start, integrierter Server und lokaler Login ohne Payload-/Subscriber-Crash. Ein echter Zwei-Client-Test sowie ein interaktiver Neustartnachweis mit zuvor editiertem Graph benoetigen weiterhin eine manuelle Spielsession.

## Phase 2c: Moduskorrektur und Lua-Editor (2026-07-14)

### Korrigiertes Modusmodell

- Die bisherige Beschreibung mit vier Dialogmodi war falsch. Der Dialog ist immer ein Editor und bietet nur die beiden Repräsentationen `NodeGraph` und `Lua`; einen davon unabhängigen View/Edit-Umschalter gibt es nicht.
- Das spätere In-World-Display ist immer reine, nicht interaktive Anzeige. Es besitzt keinen eigenen Modusschalter und folgt dem persistenten `representationMode`, den der Dialog beim Wechsel zwischen NodeGraph und Lua setzt.
- `Esc` beziehungsweise `Ctrl+Q` schliesst und verwirft nicht gespeicherte Lua-Änderungen. `Ctrl+S` parst und speichert, ohne den Editor zu schliessen: Der vorhandene `LuaGraphParser` rekonstruiert den kanonischen NodeGraph und erhält nicht strukturiert abbildbare Abschnitte als Raw-Lua-Nodes.

### MultilineTextField-Trade-off

- `MultilineTextField` kapselt Cursor, Auswahl, Zwischenablage, Tastaturnavigation und Umbruch grundsätzlich wiederverwendbar. Die Render-Schicht ist jedoch enger gekoppelt als zunächst angenommen: `MultiLineEditBox.textField` ist privat und `MultilineTextField.StringView` geschützt. Direktes Ableiten erlaubt daher weder Zugriff auf Cursor/Auswahl noch auf die berechneten Anzeigezeilen.
- Gewählt wurde Variante (a): `LuaEditorWidget` erweitert `MultiLineEditBox`, behält dessen Eingabe- und Scrollverhalten und ersetzt nur `renderContents`. Zwei schmale clientseitige Mixin-Accessors legen die interne Textfeldreferenz und den primitiven Auswahlcursor frei; die Anzeigezeilen werden mit demselben Vanilla-`StringSplitter` rekonstruiert. Das ist weniger duplizierter und updateempfindlicher Eingabecode als Variante (b), ein vollständiger eigener Widget-Nachbau direkt auf `MultilineTextField`.
- Variante (b) wäre erst sinnvoll, wenn horizontales Scrollen, Autovervollständigung oder weitere IDE-Funktionen eine grundsätzlich andere Layout-/Eingabeschicht erfordern. Dann müssten Fokus, Maus-Selektion, Scroll-to-cursor, Narration und Cursor-/Auswahl-Rendering selbst gepflegt werden.

### Token-Kategorien

- Mindestumfang der tokenbasierten Färbung: alle Lua-Schlüsselwörter einschließlich Literale (`true`, `false`, `nil`), einfache und doppelte Strings, einzeilige `--`-Kommentare, mehrzeilige `--[[...]]`-Kommentare und Zahlenliterale. Die Implementierung ist bewusst ein leichter Zeichen-Tokenizer und kein Parser oder Language Server.
- Sinnvolle spätere Zusatzkategorie: bekannte CC:Tweaked-Namen wie `peripheral`, `term`, `fs`, `redstone`, `http`, `os`, `turtle`, `commands`, `settings`, `window`, `paintutils`, `textutils`, `keys`, `colors`/`colours` und `parallel`. Diese API-Färbung ist nur kosmetisch und darf unbekannte Peripheral-Methoden nicht als Fehler markieren.
