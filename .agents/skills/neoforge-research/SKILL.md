---
name: neoforge-research
description: Resolve version-specific NeoForge, Minecraft, Kotlin for Forge and CC:Tweaked API questions using primary sources and record the result.
---

# NeoForge Research

Use this skill when an API, loader behaviour, side rule or version migration is uncertain.

1. Confirm the exact versions in `docs/platform/VERSION_MATRIX.md`.
2. Prefer official NeoForge documentation, source JARs, Minecraft sources, Kotlin for Forge metadata and CC:Tweaked API documentation.
3. Distinguish verified facts from inference.
4. Record reusable findings under `docs/research/` with:
   - question;
   - source or inspected class;
   - verified behaviour;
   - applicable versions;
   - versions to which it must not be copied without rechecking;
   - implementation consequence;
   - validating test.
5. Never change a dependency version merely because a newer one exists.
