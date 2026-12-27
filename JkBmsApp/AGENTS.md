# AGENTS.md — JK-BMS Android App

Android app (Kotlin + Jetpack Compose) communicating with a JK-B2A20S20P BMS over USB-OTG serial (115200 baud, 8N1). All source under `JkBmsApp/`. Run all commands from `JkBmsApp/`.

## Build & Test Commands

```bash
# Build debug APK
.\gradlew assembleDebug          # Windows
./gradlew assembleDebug          # Unix/macOS

# Install on connected device
.\gradlew installDebug

# Run all unit tests
.\gradlew test

# Run a single test class
.\gradlew.bat testDebugUnitTest --tests "com.horse.jk_bms.protocol.ChecksumTest"

# Run a single test method
.\gradlew.bat testDebugUnitTest --tests "com.horse.jk_bms.protocol.ChecksumTest.testCalculateValidFrame"

# Instrumented tests (requires device/emulator)
.\gradlew connectedAndroidTest

# Clean
.\gradlew clean
```

Requires JDK 21 (any vendor), SDK 36, and `local.properties` with `sdk.dir=<Android-SDK-path>` (not committed).
APK output: `app/build/outputs/apk/debug/app-debug.apk`

No ktlint or detekt is configured. Run `./gradlew test lintDebug assembleDebug assembleRelease`; run `./gradlew connectedDebugAndroidTest` on API 21, 25, and 35 for persistence compatibility. CI defines Linux and Windows checks.

## Project Structure

```
app/src/main/java/com/horse/jk_bms/
├── protocol/          # Wire protocol engine (pure Kotlin, no Android deps)
│   ├── BmsConstants.kt, FrameCode.kt, Checksum.kt
│   ├── FrameEncoder.kt, FrameDecoder.kt
│   ├── FieldEncoder.kt, FieldDecoder.kt
│   ├── ConfigSchema.kt, ConfigFieldValidator.kt # Exact wire units, separate layouts and validation
│   └── RuntimeDataParser, ConfigParser, DeviceInfoParser, FaultInfoParser, SystemLogParser
├── model/             # Data classes: BmsRuntimeData, BmsConfig, BmsDeviceInfo, BmsFaultAndLog
├── usb/               # SerialTransport, UsbSerialManager, UsbPermissionManager, UsbEventReceiver
├── connection/        # BmsConnection — session lifecycle, serialized exchanges, polling, stale state, logging
├── data/
│   ├── local/         # Room database: JkBmsDatabase, entities, DAOs, TypeConverters
│   ├── repository/    # DataLogRepository — session identity, deduplication, bounded retention
│   └── export/        # ExportRows, DataExporter (+ FileProvider share)
├── diagnostics/       # Bounded private journal, safe event schema, HTTPS WorkManager delivery
├── repository/        # BmsRepository — facade over BmsConnection for ViewModels
├── di/                # Hilt modules: UsbModule, DatabaseModule
├── viewmodel/         # @HiltViewModel, expose StateFlow (7 VMs)
└── ui/                # Compose screens (7 screens)
    ├── theme/         # Color.kt, Theme.kt (Material3 dynamic colors)
    ├── navigation/    # Screen sealed class (7 routes), AppNavHost
    └── screen/        # Per-feature Compose screens
```

Tests mirror source packages under `app/src/test/java/com/horse/jk_bms/`. The original parser/encoder suite has 267 tests; additional suites cover framed streams, sessions, platform behavior, and viewmodels.

## Architecture

Clean layered architecture — each layer only depends on layers below:
`protocol/` + `usb/` → `connection/` → `repository/` → `viewmodel/` → `ui/`

- **DI**: Hilt with KSP. `@HiltAndroidApp` on `JkBmsApp.kt`, `@AndroidEntryPoint` on `MainActivity`, `@HiltViewModel` on all VMs.
- **Navigation**: Single `MainActivity` → `AppNavHost` → 7 `Screen` routes via navigation-compose.
- **State**: `StateFlow<T>` for VM state, `SharedFlow<T>` for one-shot events.
- **Async**: `Dispatchers.IO` for transport and closing ports, `Dispatchers.Main` for permission dialogs/UI. Cancellation must propagate; shutdown joins cancelled session work before closing the port.
- **Ownership**: `BmsConnection` owns hotplug collection beyond navigation and creates a child scope and transaction mutex per connection. Route all polls, refreshes, and writes through that mutex.
- **Reception**: `FramedExchange` uses a monotonic deadline and bounded `FrameStreamDecoder`; do not assume echoed counters.
- **Reconnect**: Require a unique matching readable adapter serial number and port. Manual disconnect clears reconnect intent.
- **Database**: Room schema v3 with exported migration fixtures, session/device identity, change-only snapshots and session-scoped fault deduplication. A bounded worker logs independently of USB; age/row retention runs every five minutes.
- **Export**: CSV + JSON formatters, FileProvider share intent.

## Code Style

### Naming
- **Classes/Interfaces**: PascalCase (`BmsRuntimeData`, `FrameDecoder`)
- **Functions/Variables**: camelCase (`decode()`, `frameCode`)
- **Constants**: `const val` in `object`, UPPER_SNAKE_CASE (`FRAME_SIZE`, `HEADER_MAGIC`)
- **Composables**: PascalCase (`DashboardScreen()`, `StatusRow()`)
- **Test methods**: `test<Feature><Scenario>` (`testValidFrame`, `testInvalidChecksum`)

### Formatting
- 4-space indent, no tabs
- 120-char soft line limit
- K&R braces (opening brace on same line)
- Single blank line between top-level declarations

### Imports
- **No wildcard imports** — always import specific types
- Remove unused imports

### Types & Patterns
- `Result<T>` for failable operations
- `StateFlow<T>` for reactive state in ViewModels/Connection layer
- `SharedFlow<T>` for events
- `data class` for all models, `sealed class` for limited hierarchies
- `object` for singletons and utilities (`Checksum`, `FieldDecoder`, `BmsConstants`)
- Prefer explicit types over inference when it aids readability

### Error Handling
- `Result<T>` for success/failure returns
- `require()` for precondition checks (`require(data.size >= 293)`)
- Return early on errors (`if (!valid) return null`)
- Graceful degradation — never crash on protocol errors
- Emit errors via `SharedFlow` in connection/VM layers
- Circuit breaker in polling: 5 consecutive failures → 2s pause → retry

### Comments
- Do not add comments unless explicitly asked
- Exception: scale factor inline comments (`* 0.001f // mV`) and protocol offset references

## Protocol Reference

Full spec: `../protocol-complete.md`

- Every frame is exactly **300 bytes**: `55 AA EB 90` header (4B) + frame code (1B) + counter (1B) + data (293B) + sum8 checksum (1B)
- Host sends all-zeros 300-byte query → BMS responds with data frame of same frame code
- Config write: frame code `0x04`; require reviewed baseline, complete validation, and matching readback. ACK payload stays opaque; format and counter semantics require hardware evidence.
- Read/write tails differ: discharge undertemperature at read 290–291, write 281–282. Never copy read enable flags into writes. Preserve raw integer units when copying parsed configurations.
- All multi-byte values are **little-endian** with scale factors (0.001 for mV/mA, 0.1 for deci-degrees)
- Frame codes: `0x01`=config read, `0x02`=runtime, `0x03`=device info, `0x04`=config write, `0x05`=sys log, `0x06`=faults
- Polling cycle: Runtime → Config → DeviceInfo → Faults, 100ms gap between queries
- Counter increments per sent frame, wraps at 255

### Protocol/Field Decoding Conventions
- Always validate byte array length before parsing
- Use `FieldDecoder` helpers: `readU8()`, `readU16()`, `readU32()`, `readI32()`, `readF32()`
- Apply scale factors immediately when reading (`* 0.001f // mV`)
- Parse all fields even if currently unused — return complete data class instances, never partial

## Testing Conventions

- Protocol tests use synthetic byte arrays — no mocking needed for pure parsing logic
- Use JUnit 4 (`org.junit.Test`), MockK, kotlinx-coroutines-test, Turbine, and Robolectric for Android permission/lifecycle behavior
- Test location mirrors source: `app/src/test/java/com/horse/jk_bms/...`
- Test class naming: `<ClassUnderTest>Test` (`ChecksumTest`, `FrameDecoderTest`)
- Additional suites live in `connection/`, `usb/`, and `viewmodel/`; device tests in `app/src/androidTest/` cover persistence and native lifecycle.
- Original protocol tests: ChecksumTest, FrameDecoderTest, FrameEncoderTest, FieldDecoderTest, FieldEncoderTest, ConfigParserTest, RuntimeDataParserTest, DeviceInfoParserTest, FaultInfoParserTest

## Dependencies (key)

- Kotlin 2.1.0, Compose BOM 2024.12.01, Material3
- Hilt 2.54 (KSP), Room 2.6.1 (KSP)
- mik3y/usb-serial-for-android v3.8.1 (JitPack)
- Navigation Compose 2.8.5
