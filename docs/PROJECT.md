# CCVisual Project

## Purpose

CCVisual is a NeoForge mod that provides visual development tools for CC:Tweaked. Its central device is a multiblock script computer with a node-graph editor and Lua representation.

## Product direction

The project should allow players to:

- build programs visually from typed nodes and connections;
- inspect CC:Tweaked peripheral methods and expose them as nodes;
- switch between graph and Lua representations without silently losing unsupported Lua;
- save reusable node groups as snippets;
- edit the program through the in-world script computer;
- eventually persist and synchronise graph state authoritatively on the server.

## Current scope

The current repository contains the Kotlin/NeoForge mod, the script-computer block and multiblock parts, registry infrastructure, graph and pin models, node definitions, snippets, CC:Tweaked method reflection, Lua code generation, conservative Lua import, editor modes, graph canvas and creative-tab integration.

## Design priorities

1. Preserve user code and graph data.
2. Keep server and client responsibilities explicit.
3. Prefer consistent domain models over duplicate convenience layers.
4. Keep the supported platform combination reproducible.
5. Treat dedicated-server compatibility as a normal requirement, not an optional ritual.
6. Keep optional ecosystem integrations isolated.

## Non-goals for the current line

- supporting multiple Minecraft versions in one source set;
- replacing CC:Tweaked;
- silently translating every Lua construct into a graph;
- allowing client-local graph state to become authoritative;
- introducing a shared runtime core mod before multiple projects need stable shared code.

## Canonical documents

- Current implementation: `docs/CURRENT_STATE.md`
- Architecture: `docs/ARCHITECTURE.md`
- Versions: `docs/platform/VERSION_MATRIX.md`
- Validation: `docs/TESTING.md`
- Compatibility: `docs/compatibility/MOD_COMPATIBILITY.md`
- Historical research and early decisions: `PROJECT_NOTES.md`
