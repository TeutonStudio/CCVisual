---
name: datagen
description: Add or update CCVisual generated resources without creating conflicting hand-written copies.
---

# Data Generation

Use datagen for resources that NeoForge can generate reliably, including blockstates, models, recipes, loot tables, tags, language providers and advancements.

Workflow:

1. Inspect whether the resource is currently handwritten or generated.
2. Choose one source of truth; do not maintain both.
3. Run the data configuration.
4. Review generated output for namespace, paths and accidental deletions.
5. Run the build and check the working tree for stale generated files.

Commands:

```text
./gradlew runData
./gradlew build
```

Preserve the supplied script-computer model where datagen cannot represent the authored geometry without loss. Document such exceptions.
