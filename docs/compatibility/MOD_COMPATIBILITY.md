# Mod Compatibility

## Required dependency

### CC:Tweaked

- NeoForge mod ID: `computercraft`
- Tested project version: 1.120.0 for Minecraft 1.21.1
- Status: required
- Usage: runtime textures, peripheral API, Lua method discovery and target execution environment
- Constraint: compile API and runtime version must remain aligned

## Optional ecosystem integrations

The creative-tab grouping recognises namespaces or mod IDs associated with CC: Terminals, CC: Androids and CC: C Bridge. These are presentation-level accommodations, not guarantees of full functional integration.

For every future optional integration, record:

```text
Mod:
Mod ID:
Tested version:
CCVisual packages:
Required or optional:
Supported behaviour:
Known limitations:
Automated checks:
Manual scenario:
Last verified commit/date:
```

## Loading rules

- Optional-mod classes must not appear in unconditional common entry points.
- Check mod presence before initialising an integration.
- Keep each integration in a dedicated package.
- Unknown add-ons and peripheral methods should remain visible or preserved where possible.
- Absence of an optional mod must not prevent CCVisual from loading with CC:Tweaked alone.
