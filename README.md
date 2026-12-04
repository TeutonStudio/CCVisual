# CCVisual

CCVisual ist ein NeoForge-Mod fuer Minecraft 1.21.1 und bildet die Grundlage fuer visuelle Entwicklungswerkzeuge rund um CC: Tweaked.

Phase 0 enthaelt ausschliesslich das ModDevGradle-/Kotlin-Projektgeruest und eine leere Mod-Einstiegsklasse. Fachlogik folgt in spaeteren Phasen.

Lua-Graphen für CC:Tweaked lassen sich im gemeinsamen Browsereditor bearbeiten und als Lua exportieren. Die Lua-Erzeugung ist experimentell. [GraphStudio öffnen](https://teutonstudio.github.io/.github/copycat/?editor=graph) · [GraphStudio im Organisationsrepo](https://github.com/TeutonStudio/.github/tree/main/graphstudio)

## Entwicklung

Voraussetzung ist Java 21.

```text
./gradlew build
./gradlew runClient
```

Versionsentscheidungen und offene Fragen stehen in `PROJECT_NOTES.md`.
