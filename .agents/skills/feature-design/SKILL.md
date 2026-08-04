---
name: feature-design
description: Design non-trivial CCVisual features before implementation, including state ownership, data flow, compatibility and validation.
---

# Feature Design

For a non-trivial feature, define:

- user-visible behaviour and acceptance criteria;
- non-goals;
- affected graph, UI, block, registry and resource components;
- server-authoritative state and client presentation state;
- persistence format and migration needs;
- network messages, validation and thread hand-off;
- CC:Tweaked interaction and optional-mod boundaries;
- API surface and backwards compatibility;
- automated and manual tests.

Prefer extending existing structures:

- `NodeGraph` and pin model for graph data;
- `NodeTypeRegistry` for node definitions;
- snippet catalogue for reusable graph groups;
- existing Lua code generator and conservative parser;
- `ScriptComputerBlockEntity` for anchor-owned persistent state;
- current editor and canvas for client interaction.

Write an execution plan when required by `AGENTS.md`.
