---
name: repository-analysis
description: Inspect CCVisual architecture and existing implementations before proposing or changing code.
---

# Repository Analysis

Inspect before editing:

- `CCVisual.kt` and registry objects;
- script-computer anchor, part blocks and block entity;
- graph model, node registry, snippets, Lua parser and generator;
- client editor, canvas, interaction hooks and mixins;
- resources, templates and tests;
- active plans and project status.

Produce a compact analysis containing:

- the current execution path relevant to the task;
- existing abstractions that must be reused;
- the likely root cause for bugs;
- client/server and persistence implications;
- tests that already cover the area;
- files likely to change.

Do not modify code during the analysis phase. Do not create a second registry, graph model, parser or state container when an existing one can be extended.
