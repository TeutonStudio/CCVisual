# Architecture

## Package responsibilities

### Root and registries

`CCVisual.kt` owns mod initialisation and event registration. Registry objects under `registry/` are the only normal registration path for blocks, items and block entities.

### World model

`world/block/ScriptComputerBlock.kt` is the multiblock anchor. `ScriptComputerPartBlock.kt` reserves neighbouring cells and delegates interaction and removal to the anchor. `ScriptComputerBlockEntity.kt` owns persistent device identity, revisions and representation state.

The anchor, not an arbitrary part block or screen instance, is the domain owner of the script computer.

### Graph domain

The `graph/` package contains graph entities, typed pins, node definitions, snippets, peripheral-derived nodes, Lua parsing and Lua generation.

Rules:

- Graph code should remain independent of rendering where practical.
- Unsupported Lua must survive import/export through raw nodes or equivalent lossless representation.
- Node identifiers and revisions must remain stable across save/load and synchronisation.
- Validation belongs at graph mutation boundaries, not only in widgets.

### Client

The `client/` package owns editor screens, widgets, canvas state and client interaction. Client state may preview or stage edits but must not silently become authoritative persistent state.

Mixins under `mixin/client/` are client-only and must remain isolated from dedicated-server class loading.

### Resources

Assets and data live under `src/main/resources`. Generated resources belong under `src/generated/resources`. Handwritten complex models may remain handwritten when generation would lose authored geometry.

## Target data flow

```text
Player input
  -> client editor command
  -> validated network request
  -> server locates script-computer anchor
  -> permission and revision validation
  -> graph mutation
  -> block entity marked dirty
  -> revision increment
  -> authoritative update broadcast
  -> clients update presentation state
```

## Persistence direction

The complete graph should be serialised by a versioned codec or equivalent explicit format owned by the server-side block entity or a dedicated saved-data service referenced by the stable graph UUID. The chosen owner must be documented before implementation.

Persistence changes require:

- format version;
- migration or backwards-compatible defaults;
- malformed-data handling;
- save/load tests;
- multiplayer synchronisation tests.

## Networking direction

Prefer intent-based graph operations over replacing an unrestricted graph blob for every interaction. Every request must include enough identity and revision information to reject stale or misdirected edits. Large payloads require explicit size limits.

## Compatibility boundaries

CC:Tweaked is required. Integrations with other CC ecosystem mods should live in dedicated compatibility packages and load only when their mod is present.

## Public API

Nothing is public merely because Kotlin marks it `public` by default. A deliberate public API should be placed under a future `api/` package and documented. Until then, internal classes may change without compatibility guarantees, subject to save-data constraints.
