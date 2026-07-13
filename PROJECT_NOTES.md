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

- Entscheidung fuer das vorgegebene Ziel-Pack: `cc.tweaked:cc-tweaked-1.21.1-forge-api:1.119.0` als `compileOnly`.
- Fundstelle: <https://maven.squiddev.cc/cc/tweaked/cc-tweaked-1.21.1-forge-api/maven-metadata.xml> listet 1.119.0. Die heruntergeladene API-JAR enthaelt die erwarteten Klassen unter `dan200/computercraft/api/`. Die offizielle 1.21.x-Javadoc verwendet weiterhin den Artefaktnamen `forge-api`, auch fuer NeoForge: <https://tweaked.cc/mc-1.21.x/javadoc/>.
- Pack-Abweichung: Der am 2026-07-13 lokal auffindbare Client-Mods-Ordner von `TerrArchitecture v7` enthaelt bereits `cc-tweaked-1.21.1-forge-1.120.0.jar`, waehrend die Vorgabe dieses Projekts explizit 1.119.0 festlegt. Vor Einbau ins Pack muss entweder die Laufzeit wieder auf 1.119.0 vereinheitlicht oder diese Build-Entscheidung bewusst auf 1.120.0 aktualisiert werden. Gemischte Versionen sind nicht als freigegebener Zustand zu behandeln.

### Minecraft, NeoForge und Mappings

- Minecraft: 1.21.1.
- NeoForge: 21.1.235. Fundstelle: offizielles Maven-Metadata <https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml>; 21.1.235 ist dort fuer die 1.21.1-Linie vorhanden (Abruf 2026-07-13).
- Parchment: 2024.11.17 fuer Minecraft 1.21.1, entsprechend der Projektvorgabe und MDK-Vorlage.

## Offene Designfragen

- CC:Tweaked ist in Phase 0 eine weiche Abhaengigkeit, da die leere Mod-Klasse noch keine CC-API zur Laufzeit aufruft. Sobald CCVisual zwingend API-Funktionen registriert oder verwendet, muss entschieden werden, ob `cctweaked` zu einer harten Abhaengigkeit wird.
- Die Lizenz bleibt vorlaeufig `All Rights Reserved`, bis Alex eine andere Lizenz festlegt.

## Merkposten fuer die naechste Phase

- Das NodeGraph-Datenmodell muss Code-Snippets als wiederverwendbare Node-Gruppen abbilden koennen.
- Das NodeGraph-Datenmodell muss integrierte API-Dokumentation pro Node vorsehen.
- In Phase 0 werden weder Block-/BlockEntity-, GUI-, NodeGraph-, Lua-Codegen-/Parser- noch Export-Funktionen implementiert.

## Phase-0-Verifikation (2026-07-13)

- `./gradlew clean build`: erfolgreich mit NeoForge 21.1.235; das erzeugte JAR enthaelt nur die Kotlin-Modklasse und `META-INF/neoforge.mods.toml`.
- `./gradlew dependencies --configuration compileClasspath`: KFF 5.11.0 und alle Kotlin-Stdlib-Module werden einheitlich auf 2.3.0 aufgeloest; CC:Tweaked `forge-api` 1.119.0 ist vorhanden.
- `./gradlew runClient`: erfolgreicher Start bis ins Hauptmenue ohne Crash-Report. Das Log bestaetigt `Kotlin For Forge Enabled!`, den Kotlin-Modcontainer fuer `dev.teutonstudio.ccvisual.CCVisual`, `CCVisual geladen` und den Ressourcen-Namespace `mod/ccvisual`.
