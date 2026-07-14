# CCVisual

CCVisual ist ein NeoForge-Mod fuer Minecraft 1.21.1 und bildet die Grundlage fuer visuelle Entwicklungswerkzeuge rund um CC: Tweaked.

Implementiert sind inzwischen der mehrteilige Skriptcomputer mit persistenter BlockEntity sowie das NodeGraph-Datenmodell, Lua-Codegen/-Import und ein vier Modi umfassender Editor. Der genaue Implementierungs- und Verifikationsstand steht in `PROJECT_STATUS.md`.

## Entwicklung

Voraussetzung ist Java 21.

```text
./gradlew build
./gradlew runClient
```

Versionsentscheidungen und offene Fragen stehen in `PROJECT_NOTES.md`.
