# Roadmap

Ordered by value per unit of risk. Nothing here is promised; it is a map, not a
contract.

## Next

1. **Robocopy backend** - `RobocopyEngine implements CopyEngine` running
   `robocopy /E /MT:32 /R:1 /W:1`, parsed for progress. On Windows this is the
   fastest option for bulk trees and brings long-path, ACL and retry handling
   for free. It fits behind the existing interface with no UI rewrite.
2. **Per-item progress rows** - turn the log into a table with one row per file
   (status, size, speed, error) instead of plain text.
3. **Resume** - remember a job's plan and skip files whose size and timestamp
   already match, so an interrupted copy can be continued.
4. **Presets** - save mode + options per destination (for example "archive:
   verify on, timestamps on, workers 4").

## Later

5. **ACL and alternate data stream preservation** via `AclFileAttributeView`
   and, for ADS, a small JNA call.
6. **Pause/resume** rather than cancel only.
7. **Queue of jobs**, so several transfers can be lined up.
8. **CLI mode** (`dextercopy copy src... dst --move --verify`) sharing the engine.
9. **Native packaging** with `jpackage` - an `.msi` with a bundled runtime, so no
   Java installation is needed.
