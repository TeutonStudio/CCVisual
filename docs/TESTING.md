# Testing

## Validation levels

### Fast local check

```text
./gradlew test
./gradlew build
```

Use this during implementation and for pull requests that only affect pure graph logic or documentation.

### Runtime check

Run when touching registries, blocks, block entities, resources, event handlers, mixins, sides or CC:Tweaked integration:

```text
./gradlew runServer
./gradlew runClient
```

The server must reach `Done` without client-class loading failures. A client startup check should reach the main menu. Interactive behaviour must be described and observed separately.

### Game tests

Use `runGameTestServer` for deterministic Minecraft-world behaviour such as multiblock placement/removal, persistence, block interaction and server-side graph operations.

```text
./gradlew runGameTestServer
```

If the repository has no applicable GameTests, state that rather than presenting an empty test run as proof.

### Datagen

```text
./gradlew runData
./gradlew build
```

Review generated changes. Generated caches and run directories must not be committed.

## Required tests by change type

| Change | Minimum evidence |
| --- | --- |
| Documentation/agent rules | Diff review; no runtime claim |
| Pure graph/parser/codegen | Unit tests and build |
| Registry/resource/block change | Build, server startup, client startup |
| Persistence/networking | Unit tests, save/load or GameTests, server startup, multiplayer-oriented manual scenario |
| Rendering/input/mixin | Build, server startup, interactive client scenario |
| Platform migration | Full build, tests, datagen, client, server and integration checks |

## Completion report

List exact commands and results. Separate historical repository evidence from checks executed for the current change. Do not use phrases such as “all tests passed” when only compilation was run.
