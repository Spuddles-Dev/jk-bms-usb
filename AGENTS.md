# Repository Guidelines

## Project Structure & Module Organization

`JkBmsApp/` contains the Kotlin Android application. Sources live in `app/src/main/java/com/horse/jk_bms/`: `protocol/` and `model/` hold Android-independent parsing and data types; `usb/`, `connection/`, and `repository/` manage transport; `data/` handles Room persistence and exports; `viewmodel/`, `ui/`, and `di/` provide presentation and dependency injection. Android resources are in `app/src/main/res/`; unit tests mirror source packages under `app/src/test/java/`.

Consult `protocol-complete.md` for protocol details, `archive/` for historical references, and `docs/` for the development plan and audit. Read `JkBmsApp/AGENTS.md` before editing app code; use `JkBmsApp/BUILD_STATUS.md` for current validation results.

## Build, Test, and Development Commands

Run commands from `JkBmsApp/`. Configure `local.properties` with `sdk.dir=/path/to/Android/Sdk` and install SDK 36. The daemon requires JDK 21 from any vendor; compilation targets Java 17.

```bash
./gradlew assembleDebug          # Build debug APK
./gradlew installDebug           # Install on a connected Android device
./gradlew test                   # Run unit tests
./gradlew testDebugUnitTest --tests 'com.horse.jk_bms.protocol.ChecksumTest'
./gradlew lintDebug              # Check Android compatibility and correctness
./gradlew assembleRelease        # Check minified release build
```

The complete Gradle 8.13 wrapper includes distribution checksum verification. Use `.\gradlew.bat` on Windows. CI checks both operating systems and retains reports and debug APKs. See `JkBmsApp/BUILD_STATUS.md` for validation results.

## Coding Style & Naming Conventions

Use four spaces, same-line opening braces, explicit imports, and a 120-character soft limit. Use PascalCase for classes and composables, camelCase for functions/properties, and UPPER_SNAKE_CASE for constants. No ktlint or detekt is configured. Keep protocol code Android-independent; validate buffer lengths before parsing. Route serial traffic through `BmsConnection`; preserve one transaction per session. Propagate coroutine cancellation. Use `Result<T>` for fallible operations, `StateFlow` for state, and `SharedFlow` for events.

## Testing Guidelines

Use JUnit 4; MockK, coroutine-test, Turbine, and Robolectric are available. Name classes `<ClassUnderTest>Test` and methods `test<Feature><Scenario>`. Exercise protocol changes with synthetic byte arrays, including malformed inputs and boundary values. No coverage threshold is configured. Run `./gradlew connectedDebugAndroidTest` for persistence compatibility on API 21, 25, and 35. Physical USB/BMS validation remains outstanding; distinguish it from automated tests.

## Commit & Pull Request Guidelines

Follow history’s `feat:`, `fix:`, and `docs:` prefixes with concise, imperative summaries. Keep changes focused. PRs should explain behavior changes, link relevant issues, report checks and blockers, and include screenshots for UI changes. Keep SDK paths, credentials, and generated artifacts uncommitted.
