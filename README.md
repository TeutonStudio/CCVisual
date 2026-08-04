# CCVisual

CCVisual is a NeoForge mod for Minecraft 1.21.1 written in Kotlin. It provides the foundation for visual programming tools around CC:Tweaked, centred on an in-world script computer with Lua and node-graph representations.

## Current capabilities

- Kotlin/NeoForge mod foundation with Kotlin for Forge
- required CC:Tweaked integration
- oriented multiblock script computer with anchor and delegated part blocks
- graph, node, edge and typed-pin model
- built-in node registry and reusable snippets
- reflection of methods from concrete CC:Tweaked peripherals
- Lua code generation and conservative lossless Lua import
- editor modes with multiline Lua editing and graph canvas interactions
- creative-tab integration for the CC ecosystem

The server-authoritative persistence and synchronisation of the complete graph, live network discovery, edge creation and in-world screen rendering are still incomplete. See `docs/CURRENT_STATE.md` for the canonical status.

## Development

Java 21 is required.

```text
./gradlew test
./gradlew build
./gradlew runClient
./gradlew runServer
```

The supported dependency combination is documented in `docs/platform/VERSION_MATRIX.md`.

## Agent-assisted workflow

The repository contains project-local agent instructions and specialised skills so a coding agent can work from the project directory without relying on previous chat context.

Start with:

- `AGENTS.md` for mandatory project rules;
- `.agents/skills/task-router/SKILL.md` for task classification and agent selection;
- `.agents/PLANS.md` for complex implementation plans;
- `docs/PROJECT.md`, `docs/CURRENT_STATE.md` and `docs/ARCHITECTURE.md` for project context;
- `docs/TESTING.md` for required validation.

A typical request can be phrased as:

```text
Implement issue 42. Select the required repository skills, create an execution plan when required, preserve existing behaviour, run the applicable checks and prepare a focused commit.
```

## Repository documentation

- `PROJECT_NOTES.md`: historical research and early implementation notes
- `PROJECT_STATUS.md`: previous status document retained for history
- `docs/CURRENT_STATE.md`: canonical current status
- `docs/ARCHITECTURE.md`: responsibilities and target data flow
- `docs/compatibility/MOD_COMPATIBILITY.md`: dependency and integration status
- `docs/RELEASE_PROCESS.md`: release gates

## License

The project currently remains All Rights Reserved until a final licence is selected.
