# Release Process

## Versioning

Use semantic versioning for the mod. The artefact should expose the mod ID, loader/Minecraft line and mod version where the build configuration permits it.

## Release prerequisites

- The target commit is reviewed and linked issues are resolved.
- `docs/CURRENT_STATE.md` and the version matrix are current.
- Unit tests and clean build pass.
- Datagen output is current when applicable.
- Dedicated server starts successfully.
- Client starts successfully and affected interactive scenarios are verified.
- Required and changed optional compatibility combinations are checked.
- Saved-data migrations are tested when formats changed.
- Changelog entries describe user-visible changes and breaking changes.

## Release sequence

1. Set the intended mod version.
2. Run the complete validation matrix.
3. Build the final JAR from a clean checkout.
4. Inspect the JAR metadata and included resources.
5. Record checksums.
6. Create an annotated tag and GitHub release.
7. Publish to external mod platforms only when explicitly requested and credentials are available through protected secrets.
8. Update `docs/CURRENT_STATE.md` for the next development cycle.

## Prohibitions

- Do not release from a dirty working tree.
- Do not silently change Minecraft, NeoForge, Kotlin or KFF versions during release preparation.
- Do not claim compatibility with a modpack profile that was not tested.
- Do not publish secrets, local paths, run logs or development configuration.
