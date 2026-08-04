---
name: compatibility
description: Design and verify CCVisual integrations with CC:Tweaked and optional ComputerCraft ecosystem mods without unsafe hard references.
---

# Compatibility

- CC:Tweaked (`computercraft`) is a required dependency for the current mod.
- Other ecosystem mods remain optional unless the project explicitly changes that contract.
- Put optional integration code in a dedicated compatibility package.
- Check mod presence before loading classes from optional dependencies.
- Avoid signatures, constants and annotations that force optional classes to load from common entry points.
- Record tested versions and limitations in `docs/compatibility/MOD_COMPATIBILITY.md`.
- Test the mod alone with required dependencies and again with each changed optional integration.
- Preserve unknown add-on items and methods instead of silently filtering them out.
