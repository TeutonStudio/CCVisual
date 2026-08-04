---
name: kotlin-neoforge
description: Implement CCVisual production code in Kotlin while respecting NeoForge lifecycle, sides, registries, networking and existing architecture.
---

# Kotlin NeoForge Implementation

- Use Kotlin for production code and keep Java interoperability explicit.
- Follow the existing deferred-register pattern.
- Keep client-only imports below client packages or guarded client setup.
- Treat the server as authoritative for graph persistence and multiplayer-visible changes.
- Validate packet size, identifiers, revisions and permissions before applying changes.
- Apply world mutations on the game thread.
- Avoid per-tick work when an event, dirty flag or revision can be used.
- Use `object` only for true singletons and lifecycle-safe registries.
- Do not launch coroutines that outlive the Minecraft object or mutate world state off-thread.
- Preserve raw Lua for unsupported syntax and maintain round-trip behaviour.
- Keep the script-computer multiblock anchor as the owner; part blocks delegate interaction and removal.
- Add or update tests with the implementation.
