<p align="center">
  <img src="assets/logo-256.png" width="128" alt="DexterCopy logo">
</p>

# DexterCopy

A high-speed file and folder **copy / move** utility for Windows, with a native
desktop UI: pick any number of sources, pick one destination folder, press Start.

[![build](https://github.com/boogeyclub/DexterCopy/actions/workflows/build.yml/badge.svg)](https://github.com/boogeyclub/DexterCopy/actions/workflows/build.yml)

## Why another copy tool?

Because Explorer gives you one progress bar, no queue, no verification, and no
control over how hard it works the disk. DexterCopy is built around four ideas:

* **Plan first, then transfer.** The whole selection is measured before anything
  moves, which is what makes a real progress bar and a real ETA possible.
* **Move bytes in the kernel.** `FileChannel.transferTo` instead of a Java
  byte-by-byte loop: a handful of syscalls per gigabyte.
* **Parallelism where it pays.** A pool of workers for trees full of small
  files; a rename for same-volume moves, which is instant.
* **Never lie about results.** Every skipped or failed file is listed with the
  reason the OS gave.

## Features

- **Two engines**: native **Robocopy /MT** on Windows (fastest for many small files) and a portable **Java NIO** engine, chosen automatically
- **Preview** the exact plan - every copy, skip and exclusion - before a byte moves, and start from it
- **Settings** in a real menu (engine, workers, buffer, verification, timestamps, finish behaviour)
- **Exclusion rules** with presets, a live pattern tester, an in-app guide and a global lock
- Multiple sources: files, folders, or any mix, added with dialogs or drag & drop
- One destination folder; structure and empty sub-folders preserved
- **Copy** or **Move** (same volume = instant rename, otherwise copy + delete)
- **Preview** the exact plan - every copy, skip and exclusion - before a byte moves, and start from it
- Conflict policies: overwrite, skip, or keep both (`report (2).pdf`)
- **Always-exclude rules** (`*.tmp`, `Thumbs.db`, `node_modules`, `**/build/**`), saved per user
- Parallel workers (1-32) and configurable transfer buffer (1-64 MB)
- Optional SHA-256 verification and modification-time preservation
- Live byte count, throughput, ETA, per-file log, cancellation that leaves no
  partial files behind
- Windows long paths (`\\?\`) handled automatically
- One retry for briefly locked files (antivirus, open documents)

## Releases

Each `v*` tag is built on a Windows runner by
`.github/workflows/release-windows.yml` and published as a GitHub release with:

* `DexterCopy-<version>-1.exe` - installer (Start-menu entry, desktop shortcut,
  choosable install folder, bundled Java runtime)
* `DexterCopy-<version>-windows-x64-portable.zip` - unzip and run, no install

Pushing a tag is all it takes: `git tag v1.1.0 && git push origin v1.1.0`.

## Requirements

- JDK 21 (the Maven wrapper is bundled; Maven itself is not required)
- Windows 10/11 for the intended experience - it also runs on macOS and Linux

## Build and run

```bat
mvnw.cmd clean package
mvnw.cmd javafx:run
```

macOS / Linux:

```bash
./mvnw clean package
./mvnw javafx:run
```

Tests (41 of them, no display required):

```bash
./mvnw test
```

Self-contained runtime image (no Java needed on the target machine):

```bash
./mvnw javafx:jlink
./target/image/bin/dextercopy
```

Installer on Windows (after a jlink image exists):

```bat
jpackage --type msi --name DexterCopy --input target\image --main-jar app\DexterCopy.jar ^
         --icon assets\logo.ico --win-shortcut --win-menu
```

## Using it

1. Add sources (*Add files...*, *Add folder...*, or drag & drop).
2. Choose the destination with *Browse...*.
3. Pick Copy or Move, and the conflict policy.
4. Press **Preview** to see exactly what will happen, or **Start** to go straight
   to work. Watch bytes, speed and ETA; press **Cancel** any time.

```text
Sources:  C:\Photos\2024\        Destination: D:\Backup\
          C:\Docs\report.pdf
Result:   D:\Backup\2024\...     D:\Backup\report.pdf
```

Full instructions, options and troubleshooting: **[docs/USER_GUIDE.md](docs/USER_GUIDE.md)**.

## Performance expectations

| Situation | What helps |
| --- | --- |
| One huge file | Larger buffer; the device is the limit (SATA SSD ~550 MB/s, NVMe 3-7 GB/s) |
| Thousands of small files | More workers (8-16); per-file latency dominates |
| Move inside one volume | Nothing to tune - it is a rename, effectively instant |
| Cross-volume move | Same as copy, plus verification if enabled |

## Project layout

```
DexterCopy/
├── pom.xml                      Maven build, Java 21, JavaFX 21
├── mvnw, mvnw.cmd               wrapper - no local Maven needed
├── assets/                      logo, icon, multi-resolution .ico
├── docs/                        architecture, user guide, performance, roadmap
└── src/
    ├── main/java/cm/odigital/dextercopy/
    │   ├── Launcher.java        main() -> Application.launch
    │   ├── DexterCopyApp.java   Application: window, stylesheet, icon
    │   ├── ui/                  MainView, PreviewDialog, SettingsDialog,
    │   │                        ExclusionEditor, ExclusionGuideDialog
    │   ├── settings/            Settings (properties file, defaults, migration)
    │   └── engine/              no JavaFX at all
    │       ├── Planner.java     selection -> CopyPlan (items, dirs, totals)
    │       ├── CopyEngine.java  pluggable backend interface
    │       ├── EngineSelector.java      automatic backend choice
    │       ├── NioCopyEngine.java       transferTo + worker pool
    │       ├── RobocopyEngine.java      native robocopy /MT
    │       ├── robocopy/                command builder, exclusions, output parser
    │       ├── ExclusionRules.java      glob patterns
    │       └── PathUtils.java, Checksums.java, Formats.java
    ├── main/resources/cm/odigital/dextercopy/
    │   ├── css/app.css          stylesheet
    │   └── icon.png             window / taskbar icon
    └── test/java/...            28 JUnit 5 tests, no display needed
```

## Documentation

| Document | Contents |
| --- | --- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Layers, threading model, transfer strategy, limitations |
| [docs/USER_GUIDE.md](docs/USER_GUIDE.md) | How to use it, every option, troubleshooting |
| [docs/PERFORMANCE.md](docs/PERFORMANCE.md) | How speed is achieved, tuning per workload, honest limits |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Resume, queue, CLI, packaging |
| [CHANGELOG.md](CHANGELOG.md) | What changed and when |

## Branding

| File | Use |
| --- | --- |
| `assets/logo.png` | Master artwork, 1024 x 1024, white background |
| `assets/logo-512.png`, `logo-256.png`, `logo-128.png` | Rounded, transparent PNGs for docs, stores and README |
| `assets/logo.ico` | Multi-resolution Windows icon (16, 24, 32, 48, 64, 128, 256) |
| `src/main/resources/cm/odigital/dextercopy/icon.png` | Window, taskbar and Alt-Tab icon loaded by `DexterCopyApp` |

The mark is a D built from two overlapping documents, a circular transfer arrow
and three speed streaks - copy, move, speed.

## Status

Working desktop application: UI, engine, planning, verification and tests are in
place. Not yet: ACL/ADS preservation, symlink recreation, resume, job queue.
There is no licence file yet - add one before publishing binaries.

## Licence

Not specified yet.
