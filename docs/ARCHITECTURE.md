# Architecture

DexterCopy is a JavaFX desktop application with a deliberately boring, layered
core. The UI knows how to ask questions; the engine knows how to move bytes.
Nothing in the engine depends on JavaFX, which keeps it testable and lets a
future CLI reuse it unchanged.

```
        ┌─────────────────────────────────────────────┐
        │  ui        MainView, SourceEntry            │  JavaFX only
        └───────────────┬─────────────────────────────┘
                        │ CopyOptions, CopyPlan, listeners
        ┌───────────────▼─────────────────────────────┐
        │  engine    Planner ──► CopyPlan             │  plain Java
        │            CopyEngine ──► NioCopyEngine     │  (no JavaFX)
        │            PathUtils, Checksums, Formats    │
        └─────────────────────────────────────────────┘
```

## Package layout

| Package | Responsibility |
| --- | --- |
| `cm.odigital.dextercopy` | `Launcher` (entry point) and `DexterCopyApp` (JavaFX `Application`) |
| `cm.odigital.dextercopy.ui` | Window layout, dialogs, drag & drop, progress display |
| `cm.odigital.dextercopy.engine` | Planning, transfer, verification, formatting |

## The job lifecycle

1. **Collect** – the user adds files and folders; each becomes a `SourceEntry`
   in the table. Folders are kept as folders (they are expanded later), so the
   selection stays cheap even when it points at a 2 TB tree.
2. **Plan** – `Planner.plan(sources, destination, options)` walks the sources on
   a background thread and returns a `CopyPlan`: one `CopyItem` per file
   (`source`, `target`, `size`), the list of directories to create, warnings for
   anything it had to skip, and the total byte count.
3. **Execute** – `NioCopyEngine.execute(plan, options, listener, token)` creates
   the directory tree, then hands one file at a time to a pool of workers.
4. **Report** – a `CopyResult` carries counts, bytes, elapsed time and a list of
   `FileFailure`s. `ProgressListener` callbacks keep the UI live during the job.

Planning first is what makes a *real* progress bar possible: without a byte
total, an ETA is a guess.

## Exclusions

`ExclusionRules` compiles each line of the exclusions box into a regex once, at
job start:

* no slash in the pattern -> matched against the **file/folder name**, at any depth;
* slash in the pattern -> matched against the **path relative to the source**,
  where `**` spans directories and a trailing `/**` also matches the folder itself;
* `CASE_INSENSITIVE` on Windows, case-sensitive elsewhere.

The planner consults the rules in `preVisitDirectory` (excluded folder ->
`SKIP_SUBTREE`, so its contents are never read) and in `visitFile`. Excluded
entries are recorded in the plan instead of being dropped silently, which is what
lets the preview show them and the log count them.

Patterns are persisted by `settings.UserSettings` as plain text:
`%APPDATA%\DexterCopy\exclusions.txt` on Windows, `~/.dextercopy/exclusions.txt`
elsewhere.

## Preview

`PreviewDialog` renders a `CopyPlan` that was built by the same `Planner` the
job uses, and its "Start" button calls back into the UI with that very plan
(`MainView.startWithPlan`). Consequences worth knowing:

* the preview cannot drift from the job - there is a single plan object;
* planning runs on the `dextercopy-preview` thread, so a 2 TB tree does not
  freeze the window;
* row rendering is capped at 3 000 entries while the counts stay exact.

## Threading model

| Thread | Does |
| --- | --- |
| JavaFX application thread | All UI mutation. Never touches the file system for more than a dialog. |
| `dextercopy-job` | Runs `Planner` then `CopyEngine.execute`, i.e. the whole job. |
| `dextercopy-worker-N` | One per configured worker; copies files. Daemon threads. |

Rules that keep this honest:

* Worker threads never touch JavaFX nodes. `ProgressListener` implementations in
  the UI marshal through `Platform.runLater`.
* The UI polls an `AtomicLong` byte counter with an `AnimationTimer` instead of
  pushing one `runLater` per chunk — 8 MiB chunks at 3 GB/s would otherwise
  flood the event queue.
* Cancellation is a single `AtomicBoolean` checked between chunks.

## Plan model

```
CopyPlan
├── destination            Path
├── items                  List<CopyItem>   (source, target, size, skipped)
├── directories            List<Path>       (created before any file moves)
├── sourceDirectories      List<Path>       (pruned after a MOVE)
├── warnings               List<String>     (missing sources, links, unreadable files)
└── totalBytes             long             (skipped items excluded)
```

Invariants enforced by `Planner`:

* Duplicate selections are collapsed; a source nested inside another selected
  folder is dropped (otherwise its files would be copied twice).
* The destination may not live inside a source folder — that would make the walk
  copy its own output.
* A file whose target equals its source is skipped, not copied onto itself.
* Entries matching an `ExclusionRules` pattern are never planned at all: a
  matching folder is not even walked, and a matching file is only recorded in
  `CopyPlan.getExcluded()`.
* With `ConflictPolicy.RENAME`, new names are allocated *sequentially during
  planning*, so two workers can never choose the same `report (2).pdf`.

## Transfer strategy

`NioCopyEngine` transfers each file with `FileChannel.transferTo`, looping until
the expected byte count is reached:

```
while (position < size) {
    if (cancelled) throw CancelledTransfer;
    long written = in.transferTo(position, min(bufferSize, size - position), out);
    position += written;   // counted, reported
}
```

* `transferTo` moves data inside the kernel (sendfile-style), avoiding a
  user-space copy per buffer.
* Chunk size defaults to 8 MiB; a handful of syscalls per gigabyte.
* If a filesystem reports 0 bytes twice in a row (some virtual/special files
  do), the engine falls back to an explicit `ByteBuffer` read/write loop rather
  than spinning.
* A partially written destination is deleted on cancellation or error, so a
  failed file never looks complete.
* One retry, 250 ms apart, covers the common "antivirus locked the file for a
  moment" case.

### MOVE fast path

When the mode is MOVE and source and destination share a volume root
(`C:\`, `D:\`, `/`), the engine uses `Files.move`, which is a rename: no data is
copied at all. If the rename fails (cross-volume, locked target, permissions),
it silently falls back to copy → verify → delete. After the job, emptied source
folders are removed bottom-up; folders that still hold skipped files survive
because `Files.delete` refuses non-empty directories.

### Sequential vs parallel

Workers only help when per-file latency dominates — thousands of small files.
For a single 50 GB file the transfer is bound by the device and a second worker
buys nothing. The default worker count is `min(8, cores)`, clamped to `[2, 8]`,
and can be overridden in the UI from 1 to 32.

## Windows specifics

* **Long paths.** `PathUtils.io(Path)` returns the absolute path with the
  `\\?\` prefix (or `\\?\UNC\` for shares) once it passes 240 characters. Java's
  NIO does not add that prefix for every call, and without it a deep
  `node_modules` tree fails with "The system cannot find the path specified".
  All engine I/O goes through this helper.
* **Case-insensitive comparisons.** `PathUtils.key` lowercases paths on Windows,
  so `C:\Data\a.txt` and `c:\data\A.TXT` are recognised as the same file.
* **Timestamps.** `Files.setLastModifiedTime` copies the modification time; ACLs
  and alternate data streams are *not* copied (see Limitations).

## Verification

`Checksums.sha256` streams a file in 1 MiB chunks — one pass, no `byte[]` of the
whole file. With "Verify" enabled the engine hashes both sides after the copy
and fails the item on mismatch, before the source is deleted in MOVE mode.
Verification roughly halves throughput; it is off by default.

## Extensibility

`CopyEngine` is the seam. A `RobocopyEngine` (`robocopy /MIR /MT:32`) could be
added behind the same interface and selected by a preference, with no UI rewrite:
the interface takes a `CopyPlan`, a listener and a token and returns a
`CopyResult`.

## Limitations (today)

* ACLs, file ownership and alternate data streams are not preserved.
* Hard links are copied as independent files.
* Symbolic links are skipped (and reported) rather than recreated.
* Sparse files lose their sparseness.
* Only one job runs at a time; there is no queue.
