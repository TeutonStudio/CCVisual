---
name: migration
description: Migrate CCVisual between Minecraft, NeoForge, Kotlin or Kotlin for Forge versions without mixing migration work with gameplay changes.
---

# Platform Migration

1. Create a dedicated migration branch and execution plan.
2. Update `VERSION_MATRIX.md` with the proposed target and mark it unverified.
3. Inspect the relevant NeoForge primer, source changes, Kotlin for Forge metadata and CC:Tweaked compatibility.
4. Repair dependency resolution and compilation before changing gameplay behaviour.
5. Update registries, resources, mappings, networking and tests in separate logical steps.
6. Run unit tests, datagen, client startup, dedicated-server startup and integration checks.
7. Document source-format or world-data migration.
8. Mark the matrix supported only after all required checks pass.

Do not combine a platform migration with unrelated features. Maintain the current 1.21.1 line until a replacement line is explicitly accepted.
