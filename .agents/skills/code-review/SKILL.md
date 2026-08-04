---
name: code-review
description: Review CCVisual changes for functional regressions, NeoForge lifecycle mistakes, side violations, data loss and missing verification.
---

# Code Review

Review the diff independently from the implementation narrative.

Check:

- common code importing or loading client-only classes;
- registry creation or access at the wrong lifecycle phase;
- block-part behaviour diverging from the anchor;
- graph revisions, persistence and update tags losing data;
- client state being mistaken for authoritative state;
- packets lacking validation or thread scheduling;
- parser changes discarding unsupported Lua;
- mixins targeting unstable names without tests or documentation;
- optional-mod classes loading unconditionally;
- unbounded per-tick work, allocations or network traffic;
- missing models, blockstates, translations, loot, tags or metadata;
- public API or saved-data changes without migration notes;
- acceptance criteria not demonstrated by tests.

Classify findings as blocking, important or advisory. Do not approve merely because the build passed.
