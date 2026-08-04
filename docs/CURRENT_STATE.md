# Current State

Status date: 2026-08-04

This document is the canonical concise project state. `PROJECT_NOTES.md` remains the detailed historical research log.

## Platform

- Minecraft 1.21.1
- NeoForge 21.1.235
- ModDevGradle 2.0.141
- Java 21
- Kotlin 2.3.0
- Kotlin for Forge 5.11.0
- CC:Tweaked 1.120.0 as required runtime dependency
- Mod ID: `ccvisual`
- Package root: `dev.teutonstudio.ccvisual`

## Implemented

- Kotlin mod entry point and deferred registries.
- `script_computer` block, block item and block entity.
- Oriented multiblock construction with invisible part blocks, delegated interaction and coordinated removal.
- Block model, blockstates, loot, tool tags and German/English names.
- Stable graph UUID, monotonic revision and persistent/synchronised representation mode in the block entity.
- Graph, node, edge and typed pin model.
- Built-in node type registry and reusable snippet catalogue.
- Reflection of methods from concrete CC:Tweaked peripheral instances.
- Lua code generation.
- Conservative Lua import that structures supported statements and preserves unsupported syntax as raw Lua.
- Unit tests for Lua round-trip behaviour.
- Client editor with four modes, multiline Lua editing, graph canvas, pan, zoom, node dragging and connection rendering.
- Creative-tab placement and client mixins for visual section grouping.

## Verified historically

The repository notes record successful clean builds, unit tests, client startup and dedicated-server startup for the documented platform combination. These are historical results, not proof for future commits.

## Known incomplete areas

- The full `NodeGraph` payload is not yet stored and synchronised authoritatively by the server.
- Edge creation by click-and-drag is incomplete.
- Peripheral discovery does not yet represent the actual live CC network comprehensively.
- The in-world display renderer and off-screen GUI texture pipeline are incomplete.
- The editor remains partly client-local and is not yet a complete multiplayer workflow.
- Complex Lua control structures are preserved but not fully reconstructed as structured nodes.
- Interactive client verification is still required for rendering and input work.
- Recipe, balancing and final licensing remain open.

## Immediate architectural priority

Complete server-owned graph persistence and revisioned synchronisation before expanding the editor with large new feature sets. Otherwise the UI would become impressively capable at editing state that the server does not actually own, which is a rather Minecraft-specific form of administrative fiction.
