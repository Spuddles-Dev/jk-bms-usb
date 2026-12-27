# JK-BMS diagnostic receiver

The individual-user app sends technical reports to **https://deskytop-1.tail8373d0.ts.net/v1/events**. The receiver is running on DeskyTop behind Tailscale Funnel HTTPS. The phone does not need Tailscale installed. Keep this computer powered, awake, and connected; systemd restarts the receiver after failures and user lingering allows it to run without a login.

## Build and read reports

Run from the repository root on the configured host:

```bash
python3 scripts/build-diagnostics-app.py
python3 scripts/read-diagnostics.py --hours 24 --limit 100
python3 scripts/read-diagnostics.py --hours 168 --limit 500 --json
```

Install `JkBmsApp/app/build/outputs/apk/debug/app-debug.apk`. The build helper loads only the upload key into the APK. Ordinary Gradle builds without `JK_BMS_DIAGNOSTICS_URL` and `JK_BMS_DIAGNOSTICS_TOKEN` retain reports locally and do not upload. The read command returns newest reports first, capped at the requested limit; it is an inspection command, not a continuously running alert service.

Reports include random installation ID, app version, Android API, screen/connection state, USB and storage error classes, app stack frames, write outcomes, and a USB request-count heartbeat. Crash reports are stored synchronously and retried on a later run. Exception messages, battery readings, settings, passwords, serial numbers, and raw protocol payloads are excluded. `INSTRUMENTATION_TEST` and `SERVER_SETUP` identify synthetic checks.

The visible **Diagnostics** switch disables collection and clears queued reports. Delivery is best effort: offline reports are retried through WorkManager, and Android background restrictions may delay uploads. An already transmitted report cannot be recalled. This does not guarantee capture of process kills, native crashes, or power loss, and does not keep USB monitoring alive after process termination.

## Service and access

```bash
systemctl --user status jk-bms-diagnostics.service
systemctl --user restart jk-bms-diagnostics.service
journalctl --user -u jk-bms-diagnostics.service --since today
tailscale funnel status
curl --fail https://deskytop-1.tail8373d0.ts.net/health
python3 -m unittest discover -s diagnostics_server -v
```

The unit is `~/.config/systemd/user/jk-bms-diagnostics.service`; source runs directly from this checkout. Credentials are in `~/.config/jk-bms-diagnostics/receiver.env` (mode 0600). Never commit or print that file. Distinct read/write bearer keys prevent the APK's upload key from reading reports. An APK upload key can be extracted, so it is not proof of report authenticity. Rotate the write key by updating the private file, restarting the service, and rebuilding/reinstalling the app. Rotate the read key independently.

SQLite storage is `~/.local/share/jk-bms-diagnostics/events.db`. Reports expire after seven days or 5,000 rows, whichever limit is reached first. The phone journal holds at most 256 reports for seven days, with 4 KiB per report. Requests are bounded to 64 KiB and 16 events; duplicate IDs are idempotent. The receiver validates allowed fields and records no HTTP access logs. Reports are not a backup of battery history.

`GET /health` is public. `POST /v1/events` requires the write key and returns accepted IDs. `GET /events?since=<Unix-seconds>&limit=100` requires the read key and returns newest server-received reports first (maximum 500). HTTPS certificate validation stays enabled. Keep release APKs and their matching R8 mapping files together; minified release runtime validation remains outstanding.

## Older Android TLS support

Diagnostic connections use the bundled [official ISRG Root X1 certificate](https://letsencrypt.org/certificates/) because the Android 5 system trust store does not contain it. SHA-256 fingerprint: `96BCEC06264976F37460779ACF28C5A7CFE8A3C0AAE11A8FFCEE05C0BDDF08C6`. This trust store applies only to diagnostic HTTPS connections; standard chain and hostname validation remain enabled. The receiver must use a chain to this root; switching certificate authorities requires an app update. Review the root before its 2030 expiry.
