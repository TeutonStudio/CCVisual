# Supported Version Matrix

## Active line

| Component | Version | Status |
| --- | --- | --- |
| Minecraft | 1.21.1 | Supported |
| NeoForge | 21.1.235 | Supported |
| ModDevGradle | 2.0.141 | Supported |
| Java toolchain | 21 | Supported |
| Kotlin JVM plugin | 2.3.0 | Coupled to KFF |
| Kotlin for Forge | 5.11.0 | Supported |
| CC:Tweaked API/runtime | 1.120.0 | Required |
| Parchment mappings | 2024.11.17 for 1.21.1 | Supported |

## Coupling rules

- Kotlin and Kotlin for Forge are upgraded together after dependency-resolution and runtime verification.
- Minecraft and NeoForge are migrated in a dedicated branch and plan.
- CC:Tweaked compile API and local runtime versions must match.
- Loader dependency ranges in `neoforge.mods.toml` must agree with this matrix.
- A version is not marked supported merely because Gradle resolves it.

## Required verification for matrix changes

- dependency report;
- clean build and unit tests;
- datagen when mappings or resource APIs changed;
- client startup;
- dedicated-server startup;
- GameTests where applicable;
- CC:Tweaked integration scenario;
- update of compatibility notes and migration plan.

## Historical evidence

`PROJECT_NOTES.md` records the research and successful checks used to select the current combination. Re-run the checks for every version-changing commit.
