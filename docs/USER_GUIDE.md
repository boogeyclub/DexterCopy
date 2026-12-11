# DexterCopy - user guide

DexterCopy copies or moves **any number of files and folders** into **one
destination folder**, in parallel, with a real progress bar, an ETA and a
per-file log.

## Requirements

* Windows 10 or 11 (it also runs on macOS and Linux, but Windows is the target)
* Java 21 or newer
* No installation: it runs from the project folder with Maven (below)

## Starting the app

```bat
mvnw.cmd clean javafx:run
```

On Linux or macOS:

```bash
./mvnw clean javafx:run
```

## Quick start

1. **Add sources.** Click *Add files...*, *Add folder...*, or simply **drag and
   drop** files and folders onto the window. Repeat as often as you like; the
   list can hold hundreds of entries.
2. **Pick the destination.** Click *Browse...* or type a path. The folder is
   created if it does not exist.
3. **Choose Copy or Move.**
4. **Optional: press Preview** to see the exact plan (see below).
5. **Press Start.** The status bar switches to *Scanning sources...* while the
   tree is measured, then to *Copying...* with a live byte count, speed and ETA.
6. **Cancel** at any time. The file currently being written is removed and no
   partial file is left behind.

## Settings

**Edit -> Settings...** (or the button in *This job*) holds everything that is
not per-job:

| Tab | Contents |
| --- | --- |
| **Performance** | Engine (Automatic / Java NIO / Robocopy), parallel workers, buffer size, SHA-256 verification, timestamps |
| **Behaviour** | Default conflict policy, open the destination when a job finishes |
| **Exclusions** | The rule editor - see below |
| **About** | Version and where the settings file lives |

Settings are written to `%APPDATA%\DexterCopy\settings.properties`
(`~/.dextercopy/settings.properties` elsewhere) when you press Save. Cancel
discards everything, including half-typed patterns.

"Automatic" uses Robocopy on Windows when it can express your exclusion
patterns, and the Java engine otherwise; the log always records which engine ran
and why it fell back.

## Previewing a job

**Preview** scans the selection without touching the disk and shows one row per
entry:

| Action column | Meaning |
| --- | --- |
| `Copy` / `Move` | The file will be transferred to the destination shown. |
| `Skip (already exists)` | The conflict policy will leave the existing file alone. |
| `Excluded` | The entry matched one of your exclusion patterns. |

The header summarises files, bytes, folders, skips and exclusions; notes at the
bottom list anything that looked odd (missing source, unreadable file, symbolic
link). Pressing **Start copying / Start moving** runs *that* plan, so what you
saw is exactly what happens, and the tree is not scanned a second time.

Large selections show the first 3 000 rows; the counts always cover everything.

## Exclusions

Exclusions live in **Settings -> Exclusions**. You do not have to type syntax
from memory:

* **Quick add** checkboxes for the usual suspects (`*.tmp`, `Thumbs.db`,
  `node_modules`, `**/build/**`, `.git`, ...).
* **Add** your own pattern; **Remove** the selected one.
* **Pattern guide** opens a one-page reference - names versus paths, wildcards,
  what a MOVE does with excluded files.
* **Does a path match?** - paste any path and it tells you which rule matched.
* **Lock exclusions globally** makes the list read-only so every job uses it and
  nobody can change it by accident on a shared machine.

Rules apply to every copy and move.

| Pattern | Excludes |
| --- | --- |
| `*.tmp` | every file ending in `.tmp`, at any depth |
| `Thumbs.db` | that file name, at any depth |
| `node_modules` | that folder at any depth, including its contents |
| `**/build/**` | any `build` folder and everything below it |
| `src/generated/**` | only below `src/generated` of the folder being copied |
| `# comment` | ignored line |

Notes:

* A pattern **without a slash** matches a file or folder *name* anywhere.
* A pattern **with a slash** matches the path relative to the folder being
  copied.
* Matching is case-insensitive on Windows, case-sensitive elsewhere.
* Excluding a folder skips the whole subtree, so nothing inside is even read.
* A MOVE leaves excluded files (and their folders) in place - nothing is
  deleted that was not transferred.
* Explicitly selected single files are filtered too; the preview and the log say
  so, which is why "always excluded" really means always.

Patterns live in `%APPDATA%\DexterCopy\exclusions.txt`
(`~/.dextercopy/exclusions.txt` on macOS/Linux) and can be edited by hand.

## What ends up where

Each source keeps its own name inside the destination:

```
Sources:  C:\Photos\2024\          Destination: D:\Backup\
          C:\Docs\report.pdf
Result:   D:\Backup\2024\...       (folder copied with its own name)
          D:\Backup\report.pdf
```

Folders are copied with their structure, including empty sub-folders.

## Options

| Option | Meaning |
| --- | --- |
| **Mode: Copy** | Duplicates the sources, originals stay. |
| **Mode: Move** | Same volume: an instant rename. Different volume: copy, verify (if enabled), then delete the original. Emptied source folders are removed. |
| **On conflict: Overwrite** | Replace an existing file with the same name. |
| **On conflict: Skip** | Leave the existing file; the source is listed as skipped in the log. |
| **On conflict: Keep both** | Copy under a free name: `report (2).pdf`. |
| **Workers** | Parallel copy threads (1-32). Default is `min(8, CPU cores)`, at least 2. More helps with thousands of small files; 2-4 is usually best on a mechanical disk. |
| **Buffer (MB)** | Size of each transfer chunk. 8 MB is a good default; larger helps on very fast NVMe pairs, smaller reduces memory use. |
| **Verify with SHA-256** | Hashes source and destination after the copy and fails the file on mismatch. Roughly halves throughput; use it for archival jobs. |
| **Keep modification time** | Copies the last-modified timestamp to the destination. On by default. |

## Performance notes

* The bottleneck is the device, not the app: SATA SSD ≈ 550 MB/s, NVMe ≈ 3-7 GB/s.
  A copy of one large file cannot exceed the slower side.
* **Many small files** are latency-bound. Raise *Workers* to 8-16 and expect a
  large improvement over Explorer.
* **One huge file** will not get faster with more workers; raise *Buffer* instead.
* Copying from one physical disk to another is much faster than copying between
  two folders on the same disk (the head has to move back and forth).
* A **Move** inside one volume is a rename - instant, regardless of size.

## Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| "The destination folder is inside the source folder" | You picked a destination under the folder being copied. Choose a folder outside it. |
| A deep `node_modules` tree fails with "cannot find the path" | Long paths. DexterCopy adds the `\\?\` prefix automatically; if a tool downstream still complains, enable *LongPathsEnabled* in Windows. |
| A few files fail with "Access is denied" | The file is open in another program, or the target is read-only. Close the program, or run DexterCopy with sufficient rights. |
| A few files fail with "being used by another process" | Antivirus scanning. The engine already retries once after 250 ms; add an exclusion if it persists. |
| Verification fails for a file | The copy was corrupted (bad cable, failing disk, full target). The file is reported, not silently accepted. |
| Progress looks stuck on one file | Correct behaviour for a single large file; the byte counter still advances. |

## What DexterCopy does *not* do (yet)

* ACLs, ownership and alternate data streams are not preserved.
* Symbolic links are skipped and reported, not recreated.
* Hard links become independent files; sparse files lose their sparseness.
* One job at a time; there is no queue.
* No scheduled or unattended mode - yet (see `docs/ROADMAP.md`).
