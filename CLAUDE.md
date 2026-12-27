# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

Android app (Kotlin + Jetpack Compose) that communicates with a **JK-B2A20S20P BMS** over **USB-OTG serial** (115200 baud, 8N1). No Bluetooth. Full replacement for the official JK-BMS app.

All source lives under `JkBmsApp/`. Run all commands from `JkBmsApp/`.

## Build & Test

```bash
cd JkBmsApp

# Debug APK
.\gradlew assembleDebug        # Windows
./gradlew assembleDebug        # Unix/macOS

# Install on connected device
.\gradlew installDebug

# Unit tests (all)
.\gradlew test

# Single test class
.\gradlew.bat testDebugUnitTest --tests "com.horse.jk_bms.protocol.ChecksumTest"

# Single test method
.\gradlew.bat testDebugUnitTest --tests "com.horse.jk_bms.protocol.ChecksumTest.testCalculateValidFrame"

# Instrumented tests (requires device/emulator)
.\gradlew connectedAndroidTest

# Clean
.\gradlew clean
```

Requires JDK 21 (any vendor), SDK 36, and `JkBmsApp/local.properties` with `sdk.dir=<Android-SDK-path>` (not committed).

APK outputs: `app/build/outputs/apk/debug/app-debug.apk`

## Architecture

Clean layered architecture — each layer only depends on layers below it:

```
USB hardware
    └── usb/UsbSerialManager          — mik3y usb-serial-for-android, enumerate/connect/read/write
    └── usb/UsbEventReceiver          — BroadcastReceiver for USB attach/detach
    └── protocol/                     — pure Kotlin, no Android deps
         ├── FrameEncoder/Decoder     — 300-byte frame build/validate (header + code + counter + 293B data + sum8)
         ├── FieldDecoder/Encoder     — typed reads/writes (u8/u16/u32/i8/i16/i32/f32/arrays/bitmaps)
         ├── ConfigFieldValidator     — per-field min/max validation rules for config writes
         └── *Parser                  — RuntimeDataParser, ConfigParser, DeviceInfoParser, FaultInfoParser
    └── model/                        — pure data classes (BmsRuntimeData 69 fields, BmsConfig 49, BmsDeviceInfo 45)
    └── data/
         ├── local/                   — Room database, entities, DAOs, TypeConverters
         ├── repository/DataLogRepository — auto-logging to Room on each poll response
         └── export/                  — CsvFormatter, JsonFormatter, DataExporter
    └── connection/BmsConnection      — connect/disconnect, poll cycle, StateFlows, query+write, circuit breaker, auto-log
    └── repository/BmsRepository      — facade over BmsConnection for ViewModels
    └── viewmodel/                    — MVVM, @HiltViewModel, expose StateFlow
    └── ui/                           — Compose screens (connection, dashboard, cells, settings, device, faults, logs)
```

DI: Hilt with KSP (`@HiltAndroidApp` on `JkBmsApp.kt`, `@AndroidEntryPoint` on `MainActivity`, `@HiltViewModel` on all VMs).

Navigation: single `MainActivity` → `AppNavHost` → 7 `Screen` routes via `androidx.navigation:navigation-compose`.

## Protocol Facts

Full spec: `protocol-complete.md` (repo root).

- Every frame is exactly **300 bytes**: `55 AA EB 90` (4B magic) + frame code (1B) + counter (1B) + data (293B) + sum8 checksum (1B)
- Host sends all-zeros 300-byte query → BMS responds with same frame code
- Frame codes: `0x01`=config read, `0x02`=runtime, `0x03`=device info, `0x04`=config write, `0x05`=sys log, `0x06`=faults
- All multi-byte values are **little-endian** with scale factors (0.001 for mV/mA, 0.1 for deci-degrees)
- Polling cycle order: Runtime → Config → DeviceInfo → Faults, 100ms gap between queries
- Counter increments per sent frame, wraps at 255

## Current State

**Build baseline restored; runtime correctness work remains.** See `docs/development-plan-2026-09-10.md` and `JkBmsApp/BUILD_STATUS.md` for validation and outstanding defects.

**Implemented paths (see the audit for known defects):**
- Protocol engine (encode/decode/parse all 6 frame types)
- USB serial layer with multi-chip adapter support
- Session-owned permissions/hotplug, serialized exchanges, joined shutdown, and buffered framing
- All 7 UI screens with live data binding
- Configuration read/write with inline editable fields and validation
- Original protocol tests (267), plus session/framing/platform/lifecycle regression tests
- Room database with auto-logging (5 entities, 5 DAOs, TypeConverters, 7-day auto-cleanup)
- Data export (CSV + JSON) with Android share intent
- Error recovery: USB event receiver, reconnect for a unique readable adapter serial and port, circuit breaker (5 failures → 2s pause)
- Monotonic stale data indicator and observed elapsed-time label
- 5-tab bottom nav (Dashboard, Cells, Settings, Faults, Logs)
- Full device info display (all 45 fields)
- Fault code → human-readable name mapping (20 codes)
- Structured alarm log parsing in Logs screen

**Not done (priority order):**
1. Hardware testing (UART adapter not yet tested against real BMS)
2. Configuration validation, accurate encoding, ACK handling and readback
3. Persistence, monitoring and export fixes described in the development plan

## Code Conventions

- `Result<T>` for failable operations; `StateFlow<T>` for VM state; `SharedFlow<T>` for events
- Validate byte array length before any parsing; use `require()` for preconditions
- Apply scale factors immediately when reading fields (e.g., `* 0.001f // mV`)
- No wildcard imports; 4-space indent; 120-char soft line limit
- Test naming: `test<Feature><Scenario>` (e.g., `testInvalidChecksum`)
- Protocol tests use synthetic byte arrays — no mocking needed for pure parsing logic
