# Performance

Copy speed is decided by the slowest device in the chain, but *reaching* that
limit is entirely a software problem. This document explains what DexterCopy
does about it, what to change when a job feels slow, and what cannot be fixed in
software.

## The two engines

| Engine | When | Why |
| --- | --- | --- |
| **Robocopy /MT** (default on Windows) | `robocopy.exe` exists and every exclusion pattern can be expressed as `/XF` / `/XD` | Native Win32 copy, several threads inside one process, retries and long paths built in. Fastest for trees of many small files. |
| **Java NIO** (`transferTo`) | Everywhere else, or when forced in Settings | Portable, gives exact per-file progress, verification and cancellation. |

Settings -> Performance -> *Transfer engine* selects `Automatic`, `Java NIO` or
`Robocopy`. Automatic picks Robocopy on Windows and falls back to the Java engine
when Robocopy is absent or when a pattern such as `src/*/gen/**` has no `/XD`
equivalent - never silently ignoring an exclusion.

## What actually makes it fast

**Kernel-side copies.** The Java engine uses
`FileChannel.transferTo(position, chunk, out)` in a loop instead of reading into a
`byte[]` and writing it back. On Linux/macOS this becomes `sendfile`/`copy_file_range`;
on Windows the JDK still uses an internal buffer, but the copy never round-trips
through Java objects.

**Fewer syscalls.** Chunks default to 8 MiB, so a 4 GB file costs ~500
`transferTo` calls instead of millions of `read`/`write` pairs.

**No per-file directory creation.** The planner creates the whole directory tree
once, up front. The copy loop only opens two file handles per file; if a folder
somehow vanished in between, the write is retried once after re-creating it.

**Parallelism where it pays.** A pool of workers (default `min(8, cores)`).
Many small files are dominated by per-file latency, so workers help a lot. When
the average file is larger than 64 MB the engine caps the pool at 4 workers,
because past that the disk head and the page cache thrash instead of streaming.

**Instant moves.** A MOVE inside one volume is `Files.move`, i.e. a rename: no
bytes are copied at all. Cross-volume moves fall back to copy + delete.

**Skip the frills.** No `fsync` per file (that would serialise the whole queue),
no checksum unless asked, timestamps copied with one `setLastModifiedTime` call.

**Verification is opt-in.** SHA-256 reads both files again: excellent for
archives, roughly half the speed. It is off by default for a reason.

## Tuning

| Symptom | Change |
| --- | --- |
| Thousands of small files, one disk | Workers 8-16; this is where parallel copying wins big |
| A few very large files | Buffer 32-64 MB, workers 2-4. More workers will not help. |
| Copying to a USB stick or spinning disk | Workers 2-4, smaller buffer. The device is the limit. |
| SATA SSD pair | Expect ~400-500 MB/s. Above that, something is wrong. |
| NVMe pair | Expect 2-6 GB/s for large files; small files will always be slower. |
| `robocopy` exit code 8 or 16 in the log | Some files were locked or unreadable; the log lists them |

Rules of thumb:

* Copying between two folders **on the same disk** is much slower than to
  another disk: the head has to move back and forth.
* Antivirus scanning doubles the work. Excluding the destination folder from
  real-time scanning is the single biggest non-hardware win.
* Never compare "GB/s" with "files/s" workloads - they are different problems.

## What software cannot fix

* One huge file on one disk is a sequential read plus a sequential write; no
  amount of threading changes that.
* Sparse files lose their sparseness (all zeros are written).
* Symbolic links are skipped rather than recreated.
* ACLs, ownership and alternate data streams are not preserved by the Java
  engine; Robocopy preserves them because Windows does it natively.

## Measuring honestly

1. Use a cold source (or at least the same cache state) for each variant.
2. Copy at least 2 GB or 5 000 files; small samples measure the cache.
3. Watch the average speed reported in the status bar, not the peak.
4. Try the same job with Settings -> Engine = Java NIO and = Robocopy, and keep
   the log lines (`Engine: ...`) as your record.

Both engines log the engine actually used, plus a note when a fallback happened.
