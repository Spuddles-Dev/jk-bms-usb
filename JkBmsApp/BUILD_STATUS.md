# Build and Validation Status

## Reproducible setup

Use JDK 21 (any vendor), Android SDK platform 36, and Build Tools 35.0.0. Set `JAVA_HOME` to the JDK and configure `sdk.dir` in the ignored `local.properties`, or set `ANDROID_HOME`. Compilation targets Java 17; minimum Android API is 21.

The complete Gradle 8.13 wrapper is included. Its distribution SHA-256 is pinned in `gradle/wrapper/gradle-wrapper.properties`; the JAR is explicitly allowed by `.gitignore`. Git attributes preserve LF for the executable Linux launcher and CRLF for Windows.

Run from `JkBmsApp/`:

```bash
./gradlew test lintDebug assembleDebug assembleRelease --max-workers=2 --console=plain
./gradlew connectedDebugAndroidTest --max-workers=2 --console=plain
```

On Windows, substitute `.\gradlew.bat`. Device tests require a running emulator/device; test API 21, 25, and 35. The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Release assembly is unsigned and does not establish runtime correctness.

## Automated checks

`.github/workflows/android.yml` defines Linux and Windows unit-test, lint, debug and minified-release checks, plus emulator tests on API 21, 25, and 35. Reports and debug APKs are retained for 14 days. Pushes and pull requests trigger the workflow.

The six instrumented converter tests cover all byte values, padding, long unwrapped output, frame-sized arrays, existing SQLite text values, and invalid padding. Encoding uses [`android.util.Base64.NO_WRAP`](https://developer.android.com/reference/android/util/Base64#NO_WRAP) to retain the legacy standard alphabet and padding on API 21–25. No database migration is needed for this codec change.

The native suite also checks receiver registration/cleanup, activity recreation, invalid settings text, exact confirmation rendering, and duplicate-write prevention. JVM tests include fake-transport concurrency/cancellation and resource cleanup, plus Robolectric permission callbacks and receiver/navigation lifecycle on API 21, 25, and 35. Configuration JVM tests cover exact golden frames, all numeric field limits, malformed/unrelated ACKs, readback mismatch, stale baselines, array snapshot ownership, and raw draft reconciliation. Simulated USB permission results do not replace physical adapter tests.

The release ProGuard file is intentionally empty: Android defaults and dependency consumer rules apply. Add targeted rules only when R8 or release runtime tests demonstrate a need.

## Validation record

Validated on Linux with Debian OpenJDK 21, Gradle 8.13, and SDK 36:

| Check | Result |
|---|---|
| Debug unit tests | 378 passed, no failures/errors/skips |
| Release unit tests | 378 passed, no failures/errors/skips |
| `lintDebug` | Passed; zero errors, 25 warnings, no hints |
| Debug and minified release assembly | Passed; release APK unsigned |
| Instrumentation APK assembly | Passed |
| API 21 / Android 5.0.2 emulator | 27 native tests passed |
| API 25 / Android 7.1.1 emulator | 27 native tests passed |
| API 35 / Android 15 emulator | 27 native tests passed |
| Clean Linux source copy (phase 1) | Unit tests, lint, debug and release assembly passed before session changes |
| Workflow and launcher checks | actionlint 1.7.12, `sh -n`, and `git diff --check` passed |

The phase-1 clean source copy contained only tracked/unignored source files, no `local.properties` or prior build outputs; it used `ANDROID_HOME` and the shared Gradle dependency cache. The wrapper JAR matches Gradle's published SHA-256 `81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f`.

Phase-3 device reports are retained under the ignored `app/build/reports/configuration/api21/`, `api25/`, and `api35/` directories. The two settings tests were rerun successfully on all three APIs after the signed-temperature keyboard adjustment; those reports are under each API directory’s `final-settings-tests/`. Earlier session reports remain under `app/build/reports/session/`. Native API 35 settings screenshots are retained under `app/build/reports/configuration/api35/screenshots/`; they were visually checked for empty/error input and exact confirmation values. Lint warnings cover dependency and SDK updates, the application icon, a KTX preference and DataExtractionRules. The latter still requests a legacy backup setting. The packaged manifest was inspected with aapt and contains allowBackup=false, fullBackupContent=false and dataExtractionRules for Android 12 and later. The unused Compose clock state was replaced with observed monotonic session age. No lint baseline or suppression was introduced for Base64.

[Hosted run 52105749985](https://github.com/Spuddles-Dev/jk-bms-usb/actions/runs/52105749985) passed on Linux, Windows and all three emulator versions. The private HTTPS test skips on hosted runners because the receiver credentials stay on the configured host. Physical USB/BMS tests remain outstanding. See `../docs/development-plan-2026-09-10.md` for the implemented session/configuration safeguards and remaining hardware and export work.

## Phase 4 and diagnostics validation — 13 September 2026

Configured builds use `python3 scripts/build-diagnostics-app.py test lintDebug assembleDebug assembleRelease assembleDebugAndroidTest` from the repository root; this loads the upload key without displaying it. Use the same helper with `connectedDebugAndroidTest` for native HTTPS validation. Ordinary CI builds skip the live receiver test when no endpoint/key is configured.

The native suite now includes v1-to-v2 migration preserving every legacy column, repeated/concurrent fault windows, identity backfill and device changes, RTC epochs, exact wire-value snapshots, five-table retention and rollback, failed-insert recovery, and real HTTPS delivery. Phase 4 reports are in `app/build/reports/persistence/api21/`, `api25/`, and `api35/`. The two settings tests also passed in a separate API 35 run; screenshots in `app/build/reports/persistence/screenshots/` were visually checked for the diagnostics switch, readable notice, invalid input, and confirmation dialog. Server-side readback confirms synthetic `INSTRUMENTATION_TEST` reports from each API. Android 5 initially failed certificate validation; adding the official ISRG Root X1 to the diagnostic-only trust store resolved it without disabling chain or hostname checks.

JVM additions cover bounded/offline journals, exact acknowledgement before deletion, crash delegation, exclusion of sensitive text, retained obfuscated stack frames, and nonblocking storage failure recovery. The Python receiver's seven tests pass, including read/write separation, rejected fields, atomic batches, idempotency, retention, and newest-first reads. The public HTTPS health check and authenticated report-reading command pass. `git diff --check` and a scan for private keys in tracked/unignored source pass.

The configured debug APK is ready for installation. Remote reports are best effort and require an online receiver; no continuous alerting or automatic fix deployment is configured. Physical USB/BMS behavior remains unverified. See [receiver operations](../diagnostics_server/README.md).

## Version 1.1 software validation

The configured debug APK has version code 2. Install it from the repository root with `adb install -r JkBmsApp/app/build/outputs/apk/debug/app-debug.apk` on a device with a compatible signing key. Its SHA-256 is `d466d8cd53d2b82c63093d281836722aeb982a66a6c71299c696b42a8aeb95cc`. Rebuilding may change the checksum.

The native suite covers Room v1/v2 upgrades to v3, historical null fields, credential removal, export retries, repeated sharing, malformed records, temporary file cleanup, duplicate timestamps and disabled reporting. JVM fake-transport tests cover Logs loading, error, retry, disconnect and serialized polling. See `app/build/reports/completion/` for device reports, screenshots and the locally test-signed minified build with matching mapping. Keep configured APKs private because they contain the upload credential.

A separate test app on API 25 opened JSON and CSV through temporary URI grants after a minified upgrade over a synthetic v2 database. Verified the diagnostics switch stayed off across force-stop and restart. Checked its accessibility label, 160% text size and landscape rotation with the JSON selection retained. On API 35 three reports queued in airplane mode and cleared after reconnect. The authenticated reader confirmed delivery. The release worker initially sent obfuscated connection labels. Explicit names restored DISCONNECTED in server readback.

### Synthetic export measurements

The large fixture represents 72 hours at 400 ms per sample. The test reads each runtime ID back in order. Pass `-e historyRows 648000` to AndroidJUnitRunner for `DataLogRepositoryTest#testSyntheticHistory` on an isolated emulator. The default is 1,024 rows. Metrics use the HistoryTest logcat tag.

| Emulator and rows | Format | Seconds | File bytes | Largest sampled heap, MiB | Concurrent writes | Longest write gap, ms |
|---|---|---:|---:|---:|---:|---:|
| API 21, 50,000 | CSV | 5.06 | 9,589,287 | 12.4 | 47 | 137 |
| API 21, 50,000 | JSON | 4.26 | 30,838,895 | 11.7 | 41 | 145 |
| API 21, 648,000 | CSV | 67.66 | 124,953,288 | 52.9 | 633 | 248 |
| API 21, 648,000 | JSON | 59.44 | 400,352,896 | 17.9 | 562 | 210 |
| API 35, 648,000 | CSV | 110.02 | 124,953,288 | 44.4 | 1,068 | 483 |
| API 35, 648,000 | JSON | 222.86 | 400,352,896 | 11.6 | 2,136 | 1,094 |

API 21 included 50,000 synthetic faults in each format and concurrent inserts in the selected date range. API 35 used concurrent inserts outside the selected date range. Measurements sample process heap after simulated writes at roughly 100 ms intervals. They do not capture exact peaks, actual USB polling latency or sustained phone performance. No run exhausted memory. A blocked output path and malformed stored data simulated export failures. Actual disk exhaustion and live screen-reader use remain unverified.
