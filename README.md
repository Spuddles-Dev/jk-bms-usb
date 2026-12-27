# JK-BMS USB

Android app for real-time monitoring and configuration of **JK-B2A20S20P Battery Management Systems** over USB-OTG serial. Built with Kotlin and Jetpack Compose.

A full replacement for the official JK-BMS Android app — no Bluetooth, no cloud, no vendor lock-in. Just a USB serial cable and your phone.

## Features

**Live Monitoring**
- Per-cell voltages (up to 32 cells) with visual bars and delta highlighting
- Pack voltage, current, power
- State of charge (SOC%), state of health (SOH%), cycle count
- MOS temperature + up to 5 battery temperature probes
- Capacity tracking: remaining, full, and cycle capacity in Ah
- Real-time status: charging, discharging, balancing, heating indicators
- Active alarm count at a glance
- Stale data indicator when connection is lagging ("STALE" badge + elapsed timestamp)

**Configuration**
- Edit configuration fields with exact decimal input, archived ranges, and protection/recovery validation
- Preserve untouched wire values and multiplex switch bits; enable flags remain read-only
- Review exact changes, detect external edits, and reset drafts
- Serialize baseline check, write, expected-code ACK, and full readback comparison
- Write layout and ACK semantics still require physical BMS validation

**Diagnostics**
- Device info: all 45 fields — hardware/software version, serial number, manufacture date, BLE credentials, protocol versions, trigger settings
- Fault history with per-record details (voltage, current, temperatures, cell data)
- 20 fault codes mapped to human-readable names
- System log viewer with structured alarm log parsing

**Data Logging & Export**
- Room history for runtime samples, changed snapshots and deduplicated faults
- 7-day auto-cleanup of runtime data
- Export to CSV or JSON with time range selection
- Share via Android share intent

**Error Recovery**
- Session-owned USB hotplug handling and automatic reconnect only for a unique, readable adapter serial number and port; otherwise select the adapter again
- Circuit breaker: 5 consecutive failures → 2-second pause → retry
- Explicit Android USB permission grant/deny handling, real disconnect, and serialized polling/refresh/write transactions
- Buffered frame recovery after noise, partial reads, and unrelated responses

**Hardware Support**
- Works with common USB-serial adapters: FTDI, CP210x, CH340/CH341, PL2303, CDC/ACM
- 115200 baud, 8N1 — matches the JK-BMS P5 connector UART

## Screenshots

| Connection | Dashboard | Cells |
|---|---|---|
| *USB device picker* | *Live telemetry overview* | *Per-cell voltage bars* |

| Settings | Device Info | Faults |
|---|---|---|
| *BMS configuration read/write* | *Hardware identification* | *Fault history records* |

> Screenshots to be added after hardware testing.

## Getting Started

### Prerequisites

- Android device with **USB-OTG** support and a USB-OTG adapter cable
- USB-serial adapter (FTDI, CP210x, CH340, PL2303, or CDC/ACM)
- JK-B2A20S20P BMS with P5 connector access
- Android Studio (for building from source), or download a pre-built APK from [Releases](../../releases)

### Building from Source

```bash
# Clone
git clone https://github.com/<user>/jk-bms-usb.git
cd jk-bms-usb/JkBmsApp

# Set your Android SDK path
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

# Build and install
./gradlew installDebug
```

Requires JDK 21 (any vendor) and Android SDK 36. Java/Kotlin compilation targets Java 17. The complete Gradle 8.13 wrapper is included and verifies the distribution checksum. On Windows, use `.\gradlew.bat` in place of `./gradlew`.

### Connecting

1. Connect the USB-serial adapter to the BMS P5 connector:
   - GND → GND
   - Adapter TX → BMS RX
   - Adapter RX → BMS TX
2. Plug the adapter into your phone via USB-OTG
3. Open the app and tap **Scan** to discover USB devices
4. Select your adapter and tap **Connect**; allow USB access when Android prompts.
5. Use **Disconnect** to stop polling and close the port before returning to device selection.

## Architecture

```
┌─────────────────────────────────────────┐
│  UI Layer (Jetpack Compose + Material3) │
│  7 screens: Connection, Dashboard,      │
│  Cells, Settings, DeviceInfo, Faults,   │
│  Logs                                   │
├─────────────────────────────────────────┤
│  ViewModel Layer (@HiltViewModel)       │
│  StateFlow for reactive state,          │
│  SharedFlow for one-shot events         │
├─────────────────────────────────────────┤
│  Repository Layer                       │
│  BmsRepository (connection facade)      │
│  DataLogRepository (Room auto-logging)  │
├─────────────────────────────────────────┤
│  Connection Layer (BmsConnection)       │
│  Poll cycle, query/write, circuit       │
│  breaker, auto-log to DB                │
├──────────────┬──────────────────────────┤
│  Protocol    │  USB Serial              │
│  Frame       │  (mik3y                  │
│  encode/     │   usb-serial-for-        │
│  decode/     │   android v3.8.1)        │
│  parse +     │  UsbEventReceiver        │
│  validate    │  (attach/detach)         │
├──────────────┴──────────────────────────┤
│  Data Layer                             │
│  Room DB (5 entities, 6 DAOs)           │
│  CSV/JSON export + FileProvider share   │
└─────────────────────────────────────────┘
```

- **Dependency Injection**: Hilt 2.54 with KSP
- **Navigation**: Single-activity, Navigation Compose with 7 routes, 5-tab bottom nav
- **Database**: Room 2.6.1 — bounded history with age and row limits
- **Export**: CSV and JSON formatters, Android share intent via FileProvider
- **Async**: Kotlin coroutines — `Dispatchers.IO` for serial I/O, `Dispatchers.Main` for UI
- **Protocol**: Pure Kotlin, no Android dependencies — testable with synthetic byte arrays

## Protocol

The JK-BMS serial protocol was reverse-engineered from `protocore.dll` v4.13.1 and decrypted protocol definition files. The complete 606-line specification is in [`protocol-complete.md`](protocol-complete.md).

Key facts:
- Every frame is exactly **300 bytes**: `55 AA EB 90` header + frame code + counter + 293-byte data payload + sum8 checksum
- Query protocol: host sends all-zeros frame with desired frame code, BMS responds with data
- All multi-byte values are **little-endian** with numeric scale factors (0.001 for mV/mA, 0.1 for temperature)
- Frame codes: `0x01` config read, `0x02` runtime data, `0x03` device info, `0x04` config write, `0x05` system log, `0x06` faults
- Polling cycle: Runtime → Config → DeviceInfo → Faults, 100ms gap between queries

## Testing

```bash
cd JkBmsApp

# Run all unit tests
./gradlew test

# Run a single test class
./gradlew testDebugUnitTest --tests "com.horse.jk_bms.protocol.ChecksumTest"

# Run a specific test method
./gradlew testDebugUnitTest --tests "com.horse.jk_bms.protocol.ChecksumTest.testCalculateValidFrame"

# Check Android API compatibility and both APK variants
./gradlew lintDebug assembleDebug assembleRelease

# Run persistence compatibility tests (requires device/emulator)
./gradlew connectedDebugAndroidTest
```

The JVM suite also covers framed streams, session cancellation/concurrency, USB resource cleanup, and settings lifecycle. Robolectric tests simulate permission callbacks and receiver ownership on API 21, 25, and 35; physical USB behavior remains unverified.

The original parser/encoder suite uses synthetic byte arrays and contains 267 tests across nine files, covering `Checksum`, `FrameEncoder`, `FrameDecoder`, `FieldDecoder`, `FieldEncoder`, `ConfigParser`, `RuntimeDataParser`, `DeviceInfoParser`, and `FaultInfoParser`.

## Tech Stack

| Component | Technology |
|---|---|
| Language | Kotlin 2.1 |
| UI | Jetpack Compose + Material3 |
| DI | Hilt 2.54 (KSP) |
| Navigation | Navigation Compose 2.8.5 |
| USB Serial | [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) v3.8.1 |
| Database | Room 2.6.1 (KSP) |
| Export | CSV + JSON with FileProvider |
| Async | Kotlin Coroutines + Flow |
| Min SDK | 21 (Android 5.0) |
| Target SDK | 36 |

## Project Status

**Linux and Windows CI passed alongside API 21, 25 and 35 emulator tests. Configuration safeguards use archived schemas. Hardware write compatibility remains unverified.** See [the development plan](docs/development-plan-2026-09-10.md) for confirmed defects and acceptance criteria.

- [x] Protocol engine (encode/decode/parse all 6 frame types)
- [x] USB serial layer with multi-chip adapter support
- [x] Connection and polling state machine
- [x] All 7 UI screens with live data binding
- [x] Configuration read/write with inline editing and validation
- [x] Original protocol tests (267 tests, nine files), plus session/framing/platform/lifecycle coverage
- [x] Room database for data logging (5 entities, 7-day auto-cleanup)
- [x] CSV/JSON data export with Android share intent
- [x] Error recovery (auto-reconnect, circuit breaker, stale data indicator)
- [x] UI polish (5-tab nav, full device info, fault names, structured logs)
- [ ] Hardware validation against real BMS
- [x] Instrumented persistence tests and CI matrix for API 21, 25, and 35
- [x] Release ProGuard file supplied; custom keep rules require R8/runtime evidence
- [x] USB permission/session ownership, serialized exchanges, buffered framing, and monotonic stale status
- [x] Archived configuration schema/validation, exact encoding, draft handling, and readback comparison
- [ ] Hardware-confirmed write layout, ACK semantics, and controlled configuration change

## Contributing

Contributions welcome. From `JkBmsApp/`, run `./gradlew test lintDebug assembleDebug assembleRelease` before submitting PRs. Run `./gradlew connectedDebugAndroidTest` on API 21, 25, and 35 for persistence changes. GitHub Actions defines Linux/Windows build checks and the emulator matrix, retaining reports and debug APKs for 14 days. Release assembly produces an unsigned APK; it does not verify runtime behavior. See [AGENTS.md](AGENTS.md) for contributor guidance.

## License

This project is provided as-is for educational and personal use. The JK-BMS protocol was reverse-engineered independently and is not affiliated with or endorsed by the BMS manufacturer.

## Saved history and system logs in 1.1

Choose **Export saved history** on the connection screen, or use the dashboard export button. Runtime ranges cover the last 1, 6, 24 or 72 hours. Fault exports cover all retained faults. Both include every saved session and device. Choose a trusted recipient for exported history. Cancel stops an active export. Retry is available after a failure.

CSV and JSON now share one schema. Existing importers should update their column names. Each row includes an increasing database ID, a UTC timestamp with milliseconds, session and device identifiers, and unit suffixes such as `_v`, `_a`, `_ah`, `_c` and `_pct`. `active_cells` counts positive voltages. `max_volt_cell` is a separate index. Runtime wire bits are ordered from cell 1 through 32 and enable flags are Base64. Unknown legacy fields are empty in CSV and null in JSON. The timestamp records observation on the phone. Faults also carry their original RTC count, source index and local reset epoch where known.

The exporter reads 256 rows per page in ID order. It excludes later inserts and aborts if cleanup removes unread records. Identity backfill may still update a row before it is read. Completed exports use unique names in the private cache. The next export removes files older than a day. Android may evict cache files earlier.

Opening **Logs** requests the current system log once per screen entry. Use **Refresh** after an error or to check for newer entries. The Cells screen shows raw wire and capability flags. Faults show both the reported count and how many fit in the frame.

The v3 migration clears saved Bluetooth and settings passwords. The app masks these fields, saves blank values for new snapshots and disables Android app backup. This does not change passwords on the BMS.

## Automatic diagnostic reporting

The configured individual-user build sends technical errors and usage events to the authenticated HTTPS receiver on DeskyTop. Reports exclude battery settings, credentials, serial numbers, exception messages, and protocol payloads. Collection can be disabled in Connection or Settings. See [receiver operations](diagnostics_server/README.md) for building the configured APK, reading recent reports, retention, and server availability requirements. Standard builds without private environment configuration remain local-only.

Persistence uses Room schema v3 with upgrades from v1 and v2, session/device identity, change-only snapshots, session-scoped fault deduplication, and age/row retention across all five tables. A bounded logging worker keeps database delays off the USB transaction path; the dashboard reports incomplete logging and dropped batches. See [validation status](JkBmsApp/BUILD_STATUS.md) for evidence and remaining hardware checks.
