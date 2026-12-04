# Changelog

All notable changes to this project. Format loosely follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions use
[Semantic Versioning](https://semver.org/).

## [1.1.0] - 2026-12-03

### Added
- **Robocopy backend** (`engine/RobocopyEngine`, `engine/robocopy/*`): native
  `robocopy /MT` for Windows, with a unit-tested command builder, `/XF` / `/XD`
  translation of the exclusion patterns, per-file output parsing and a
  cancellation watcher. Selected automatically when available.
- **`EngineSelector`**: Automatic / Java NIO / Robocopy, with an explicit
  fallback reason logged when Robocopy cannot be used.
- **Settings** (`settings/Settings`): engine, workers, buffer, verification,
  timestamps, default conflict policy, open-on-finish, exclusions and their lock,
  persisted as a properties file, with migration from the old `exclusions.txt`.
- **Settings menu and dialog** (`ui/SettingsDialog`): menu bar, tabs
  (Performance / Behaviour / Exclusions / About), Save and Cancel.
- **Exclusion editor** (`ui/ExclusionEditor`): list-based editing, quick-add
  presets, live pattern tester using `ExclusionRules.matchedPattern`, a global
  lock, and an in-app guide (`ui/ExclusionGuideDialog`).
- Engine, logging and status improvements in the main window; the window now
  shows which engine and settings a job will use.

### Changed
- **Java engine tuning**: worker pool capped at 4 when the average file exceeds
  64 MB, no per-file `createDirectories` (the planner pre-creates the tree, with
  a retry on `NoSuchFileException`).
- Resources moved to a conventional layout: `resources/cm/odigital/dextercopy/css/app.css`.
- Version bumped to 1.1.0; `javafx:jlink` image configuration added to the POM.

## [Unreleased]

### Added
- **Exclusion rules**: user-defined glob patterns (`*.tmp`, `Thumbs.db`,
  `node_modules`, `**/build/**`, `src/generated/**`) for files and folders that
  are never copied or moved. Matching folders are skipped entirely; excluded
  files survive a MOVE. Patterns persist in
  `%APPDATA%\DexterCopy\exclusions.txt` (`~/.dextercopy/exclusions.txt`).
- **Preview**: scans the selection and shows every entry with its action
  (Copy / Move / Skip with reason / Excluded), the byte total, folder count and
  planning notes. "Start" runs the displayed plan, so preview and job cannot
  disagree and the tree is scanned once.
- Application logo: `assets/logo.png` master artwork, rounded transparent
  `logo-512/256/128.png`, a multi-resolution `assets/logo.ico` and a window /
  taskbar icon bundled as `cm/odigital/dextercopy/icon.png`.
- `docs/ROADMAP.md`: Robocopy backend, resume, per-item rows, presets, queue, CLI, native packaging.

## [1.0.0] - 2026-12-03

First working version. Replaces the empty IntelliJ JavaFX scaffold.

### Added
- **Engine** (`cm.odigital.dextercopy.engine`, no JavaFX dependency):
  - `Planner` walks the selection once and produces a `CopyPlan` with one
    `CopyItem` per file, the directory list, warnings and a byte total.
  - `NioCopyEngine` transfers with `FileChannel.transferTo` in configurable
    chunks over a pool of 1-32 workers, with a buffered fallback for
    filesystems that stall.
  - Conflict policies: overwrite, skip, keep both (unique `name (2).ext`).
  - MOVE uses a rename when source and destination share a volume, otherwise
    copy + verify + delete, then prunes emptied source folders.
  - Optional SHA-256 verification, modification-time preservation, one retry
    for transient locks, cancellation that removes partial files.
  - Windows long paths via the `\\?\` prefix; case-insensitive path keys.
- **UI** (`cm.odigital.dextercopy.ui`):
  - Sources table with add files / add folder / remove / clear and drag & drop.
  - Destination picker, copy/move switch, conflict policy, workers, buffer,
    verification and timestamp options.
  - Progress bar, live speed, ETA, per-file log, Start / Cancel / Open
    destination.
  - The job runs on its own thread; worker callbacks never touch JavaFX nodes.
- **Tests**: 19 JUnit 5 tests over a real temporary directory (copy, move,
  conflicts, attributes, verification, planning guards, formatting).
- **CI**: GitHub Actions compiles and tests every push with JDK 21.
- Branding assets and a README section describing where each one is used.
- Documentation: `README.md`, `docs/ARCHITECTURE.md`, `docs/USER_GUIDE.md`,
  `docs/ROADMAP.md`.

### Fixed
- `pom.xml` targeted Java 8 (`source`/`target`) while every dependency and
  `module-info.java` required Java 21, so the project could not compile.
  Now `maven-compiler-plugin` uses `<release>21</release`.
- `javafx-maven-plugin` pointed at the wizard's `HelloApplication`; it now runs
  `cm.odigital.dextercopy.Launcher`.
- The jar manifest had no `Main-Class`; it now declares the launcher.

### Removed
- Wizard leftovers: `HelloApplication`, `HelloController`, `hello-view.fxml`.
- Unused dependencies: ControlsFX, FormsFX, ValidatorFX, Ikonli, BootstrapFX,
  TilesFX, FXGL, `javafx-web`, `javafx-swing`, `javafx-media`.
- `.idea/` IDE metadata is no longer tracked.

### Changed
- `.gitignore` rewritten for Maven/IntelliJ/macOS/Windows build output.
- `module-info.java` now requires only `javafx.controls` and `java.desktop`.
