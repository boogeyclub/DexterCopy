# Releasing

The Windows installer cannot be built on Linux or macOS: `jpackage --type exe`
needs WiX and the Windows JavaFX natives. Releases are therefore built by
`.github/workflows/release-windows.yml` on a `windows-latest` runner.

## Cut a release

1. **Bump the version** in `pom.xml` (`<version>`), and in
   `ui/SettingsDialog` (About tab) and `README.md` if they mention it.
2. **Write the notes** in `docs/releases/v<version>.md` - the workflow does not
   read them automatically, so paste them into the release afterwards with
   `gh release edit`.
3. **Update `CHANGELOG.md`** with the new version section.
4. Commit, then tag and push:

   ```bash
   git tag -a v1.1.0 -m "DexterCopy 1.1.0"
   git push origin v1.1.0
   ```

5. The workflow builds and publishes the release with two assets:
   `DexterCopy-<version>.exe` (installer) and
   `DexterCopy-<version>-windows-x64-portable.zip` (no-install build).
6. Polish the release text:

   ```bash
   gh release edit v1.1.0 --notes-file docs/releases/v1.1.0.md
   ```

## Manual run

`Actions -> release-windows -> Run workflow` with a version input builds the
installer without publishing a release; the files are attached to the run as
artefacts.

## What the workflow does

| Step | Purpose |
| --- | --- |
| `mvn package` | compiles and runs the test suite |
| `dependency:copy-dependencies` | collects the JavaFX jars **with the Windows classifier** |
| `jpackage --type exe` | installer with Start-menu entry, shortcut, choosable folder, bundled runtime |
| `jpackage --type app-image` + zip | portable build |
| `gh release create` | publishes both files on the tag |

## Code signing

The installer is currently unsigned, so SmartScreen warns on first run. To sign
it, add a certificate as repository secrets and pass `--win-*` signing options to
`jpackage`, or sign the produced `.exe` with `signtool` before publishing.
