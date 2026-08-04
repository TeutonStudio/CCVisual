---
name: testing
description: Select and run the appropriate CCVisual unit, game, client and dedicated-server checks and report evidence honestly.
---

# Testing

Choose the smallest test that proves the behaviour, then run broader gates before completion.

## Unit tests

Use for graph invariants, parser/codegen round trips, snippets, validation and pure state transitions.

```text
./gradlew test
```

## Build gate

```text
./gradlew clean build
```

## Minecraft runtime checks

Use the configured runs when the change touches registries, blocks, resources, sides or runtime integration:

```text
./gradlew runServer
./gradlew runClient
./gradlew runGameTestServer
```

Do not report an interactive client check unless it was actually observed. Dedicated-server startup is mandatory for changes that may load client classes from common code. Rendering and input changes require a manual client scenario documented in the completion report.

Never delete or weaken a failing test without explaining why its asserted behaviour is no longer required.
