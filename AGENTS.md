# CCVisual Agent Instructions

CCVisual is a NeoForge mod for Minecraft 1.21.1 written in Kotlin. Preserve existing mod behaviour unless the task explicitly changes it.

## Required context

Before changing code, read in this order:

1. `docs/PROJECT.md`
2. `docs/CURRENT_STATE.md`
3. `docs/ARCHITECTURE.md`
4. `docs/platform/VERSION_MATRIX.md`
5. `docs/TESTING.md`
6. relevant source files, tests, plans and compatibility notes

Use `.agents/skills/task-router/SKILL.md` first. It selects the specialised skills needed for the task.

## Planning rule

Create or update an execution plan under `docs/plans/active/` when work affects more than one subsystem, changes persistence or networking, adds a public API, changes platform versions, introduces compatibility code, or cannot be completed and verified in one focused change. Follow `.agents/PLANS.md`.

## Technical rules

- Production code is Kotlin. Java is allowed only when a tool or API requires it.
- Keep Minecraft, NeoForge, Kotlin, Kotlin for Forge and CC:Tweaked versions coupled as documented in the version matrix.
- Never update platform versions as a side effect of feature work.
- Keep common, client and server responsibilities separated. Common code must not reference client-only classes.
- The server is authoritative for persistent gameplay state and multiplayer-visible graph state.
- Validate network payloads and schedule world mutations onto the correct game thread.
- Reuse the existing registry, graph, parser, code generator and multiblock structures instead of creating parallel abstractions.
- Preserve unknown Lua through the existing lossless raw-Lua fallback unless a task explicitly replaces the parser strategy.
- Generated resources must not be hand-maintained in parallel with datagen.
- Do not weaken tests merely to make a build green.

## Git rules

- One logical change per commit.
- Do not overwrite unrelated changes.
- Do not push, merge or publish a release unless the user explicitly requests it.
- Agent-system changes should be separate from gameplay changes.
- Link implementation commits and pull requests to their issue when one exists.

## Required completion evidence

Report:

- changed behaviour and files,
- commands actually executed,
- tests that passed,
- tests that could not be run and why,
- known limitations,
- documentation updated.

A successful compilation alone is not proof that a Minecraft mod works.

## Code review rules

Review diffs for dedicated-server class-loading failures, registry timing, invalid world access, unsafe threading, unvalidated packets, persistence migration gaps, accidental public API changes, excessive tick work, resource omissions, compatibility hard links and missing tests.
