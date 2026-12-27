> Historical branch notes. Check [build status](../JkBmsApp/BUILD_STATUS.md) for the integrated monitoring preview. Earlier test counts and checklists apply only to the development branch.

# Software completion plan

Version 1.1 implements the five software batches. See [validation results](../JkBmsApp/BUILD_STATUS.md) for measured limits and remaining checks. Unchecked items have partial evidence or require publication.

The [original audit](development-plan-2026-09-10.md) tracks findings F01–F16. Phases 1–4 have a [recorded validation baseline](../JkBmsApp/BUILD_STATUS.md) of 376 JVM tests per variant, 21 tests per configured emulator and seven receiver tests. Keep the existing changes together in a recoverable checkpoint before implementation. Exclude credentials, generated builds and report databases.

Work through the batches in order. Record results, unresolved failures and artifact paths in BUILD_STATUS.md after each batch. Keep synthetic fixtures clearly labelled.

## 1. Complete System Logs and runtime diagnostics (F15)

- [x] Connect the Logs screen and its viewmodel to the existing repository refresh through BmsConnection. Request once per screen entry and allow manual retry. Coalesce duplicate taps and ignore late results after disconnect or session replacement.
- [x] Show loading, empty, populated, failed and disconnected states. Test each with a fake transport, including rotation during a request and concurrent polling. Assert one transaction at a time.
- [x] Preserve `cellWireResStat` and runtime `enableFlags` from parser through model, local storage and display. Keep unknown bits intact. Export the Room v3 schema and verify v1 → v3 and v2 → v3 upgrades. Represent unavailable historical values explicitly. Keep these fields out of remote reports.
- [x] Exercise advertised fault counts of 0, 12, 13 and 255. Bound reads to available records and expose mismatches without inventing events.

## 2. Make exports accurate and repeatable (F14)

- [x] In ExportViewModel and ExportDialog, consume completion once, prevent duplicate submissions and retain a visible failure with retry. Test two successful exports in one dashboard session, cancellation, rotation and failure followed by success.
- [x] Align CSV and JSON field meanings. Include UTC timestamps with milliseconds, explicit units, session and device identifiers, and fault index/epoch where known. Document schema changes. Exclude credentials.
- [x] Derive `active_cells` from stored voltages using the model’s positive-voltage rule. Verify a fixture with 16 active cells and highest voltage at cell 3 exports 16. Parse both formats independently and check escaping, legacy rows, empty datasets and locale changes.
- [x] Generate distinct filenames and share with the corresponding MIME type and temporary read access. Verify a receiving test app can open the file.

## 3. Bound export memory and test prolonged use

- [x] Replace full-history lists and complete output strings in DataExporter with bounded Room pages and incremental writers. Freeze an upper ID at export start, use stable ordering and define how concurrent retention is handled. Publish only completed files and remove partial files on cancellation or failure.
- [x] Seed 72 hours of synthetic runtime and fault history at the expected polling cadence. Export each format while new rows arrive. Compare IDs and counts against the intended snapshot, including duplicate timestamps. Measure peak heap, elapsed time, file size and polling gaps on an emulator.
- [ ] Compare with a smaller dataset using the same page size. Require bounded memory, no missing or repeated rows, no out-of-memory errors and continued polling. Inject low storage, interrupted writes and restart. Verify recovery and successful retry.

## 4. Exercise failures, privacy and usability

- [x] Simulate permission denial, unplug, reconnect, corrupt/late frames, stale telemetry and failed write verification. Confirm prior-device values clear and no unverified write reports success. Use fake transport only for writes.
- [ ] Test diagnostics opt-out during queued uploads, restart while disabled, offline recovery, receiver downtime and rejected acknowledgements. Confirm reports contain no sensitive fixture values. Check the receiver with synthetic events and separate read/write credentials.
- [ ] Review persisted credentials, backup exclusions, masking and export cache cleanup. Verify on small screens, large fonts, rotation and screen reader navigation. Save screenshots of changed flows.

## 5. Validate the release candidate

- [x] From JkBmsApp run `./gradlew test lintDebug assembleDebug assembleRelease` and `./gradlew connectedDebugAndroidTest` on API 21, 25 and 35. From the repository root run `python3 -m unittest discover -s diagnostics_server -v`. Investigate new warnings and record skips.
- [x] Sign a minified build with a local test key and smoke-test startup, migration, navigation, sharing and worker execution on emulators. Keep its R8 mapping. Verify the configured build separately using the [receiver guide](../diagnostics_server/README.md) and confirm server readback.
- [x] Run the existing Linux and Windows GitHub workflow once the changes are published. Record any unavailable hosted checks as pending. Keep private reporting keys out of CI artifacts.
- [x] Rebuild the configured APK last, record its version and checksum, and update installation instructions and known limitations.

## Physical acceptance still required

Keep real USB permission and hotplug behavior, adapter compatibility, firmware-specific frame layouts, ACK and counter semantics, fault identity across resets, controlled write/readback and sustained phone performance open. Emulator results establish software behavior under simulated conditions. They cannot establish safe configuration writes on a physical BMS.
