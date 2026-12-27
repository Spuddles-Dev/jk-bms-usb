# JK-BMS diagnostic receiver

The individual-user app sends technical reports to **https://spud-pi.tail8373d0.ts.net:8443/v1/events**. The receiver is running on spud-pi behind Tailscale Funnel HTTPS. The phone does not need Tailscale installed. Keep the Pi powered and connected. The desktop can sleep. On the Pi, systemd restarts the receiver after failures and user lingering allows it to run without a login.

## Build and read reports

Run from the repository root on the configured development host. The private build embeds the Pi endpoint. Keep the APK out of public releases.

```bash
python3 scripts/build-diagnostics-app.py
python3 scripts/read-diagnostics.py --hours 24 --limit 100
python3 scripts/read-diagnostics.py --hours 168 --limit 500 --json
```

The previous desktop APK needs an update to work independently of DeskyTop. Install the Pi build over the previous signed preview 2 using the same key. The desktop runs `jk-bms-legacy-relay.service` for earlier clients, forwarding loopback port 8765 over SSH to the Pi while the desktop is online.

For debug builds install `JkBmsApp/app/build/outputs/apk/debug/app-debug.apk`. The build helper loads only the upload key into the APK. Ordinary Gradle builds without `JK_BMS_DIAGNOSTICS_URL` and `JK_BMS_DIAGNOSTICS_TOKEN` retain reports locally and do not upload. The read command returns newest reports first, capped at the requested limit; it is an inspection command, not a continuously running alert service.

Reports include random installation ID, app version, Android API, screen/connection state, USB and storage error classes, app stack frames, write outcomes, and a USB request-count heartbeat. Crash reports are stored synchronously and retried on a later run. Exception messages, battery readings, settings, passwords, serial numbers, and raw protocol payloads are excluded. `INSTRUMENTATION_TEST` and `SERVER_SETUP` identify synthetic checks.

The visible **Diagnostics** switch disables collection and clears queued reports. Delivery is best effort: offline reports are retried through WorkManager, and Android background restrictions may delay uploads. An already transmitted report cannot be recalled. This does not guarantee capture of process kills, native crashes, or power loss, and does not keep USB monitoring alive after process termination.

## Service and access

Check the Pi from the development host. Port 443 remains private. Only port 8443 serves diagnostics through Funnel.

```bash
ssh fmb-pi 'systemctl --user status jk-bms-diagnostics.service --no-pager'
ssh fmb-pi 'journalctl -t jk-bms-monitor -n 20 --no-pager'
ssh fmb-pi 'tailscale funnel status'
curl --fail https://spud-pi.tail8373d0.ts.net:8443/health
python3 -m unittest discover -s diagnostics_server -v
```

On the Pi install `receiver.py` as `~/.local/bin/jk-bms-receiver.py` and the receiver unit as `~/.config/systemd/user/jk-bms-diagnostics.service`. Enable it with `systemctl --user enable --now jk-bms-diagnostics`. The Funnel target is `http://127.0.0.1:8765` on HTTPS port 8443. Credentials are in `~/.config/jk-bms-diagnostics/receiver.env` (mode 0600). Never commit or print that file. Distinct read/write bearer keys prevent the APK's upload key from reading reports. An APK upload key can be extracted, so it is not proof of report authenticity. Rotate the write key by updating both the Pi and development host private files, restarting the service, and rebuilding/reinstalling the app. Rotate the read key independently and update the monitor token before restarting both services.

SQLite storage is `~/.local/share/jk-bms-diagnostics/events.db`. Reports expire after seven days or 5,000 rows, whichever limit is reached first. The phone journal holds at most 256 reports for seven days, with 4 KiB per report. Requests are bounded to 64 KiB and 16 events; duplicate IDs are idempotent. The receiver validates allowed fields and records no HTTP access logs. Reports are not a backup of battery history.

`GET /health` is public. `POST /v1/events` requires the write key and returns accepted IDs. `GET /events?since=<Unix-seconds>&limit=100` requires the read key and returns newest server-received reports first (maximum 500). HTTPS certificate validation stays enabled. Keep release APKs and their matching R8 mapping files together. Signed preview 2 was tested on API 35.

## Older Android TLS support

Diagnostic connections use the bundled [official ISRG Root X1 certificate](https://letsencrypt.org/certificates/) because the Android 5 system trust store does not contain it. SHA-256 fingerprint: `96BCEC06264976F37460779ACF28C5A7CFE8A3C0AAE11A8FFCEE05C0BDDF08C6`. This trust store applies only to diagnostic HTTPS connections; standard chain and hostname validation remain enabled. The receiver must use a chain to this root; switching certificate authorities requires an app update. Review the root before its 2030 expiry.

## Continuous Raspberry Pi monitoring

The user service polls the receiver locally on the Pi every 10 seconds. The service retries failed requests with up to 60 seconds between attempts. A 20-second request timeout prevents a stalled connection from blocking subsequent polls. The service itself has no runtime limit.

From the development host, follow errors or all reports. Press Ctrl+C to exit the viewer. Monitoring continues on the Pi.

```bash
ssh -t fmb-pi 'journalctl -t jk-bms-monitor -p err -f'
ssh -t fmb-pi 'journalctl -t jk-bms-monitor -f'
ssh fmb-pi 'systemctl --user status jk-bms-monitor --no-pager'
```

The Pi logs crashes, USB errors, storage errors, failed writes, dropped samples and monitor failures at error priority. PI_MONITOR_TEST marks a synthetic check. The Pi journal follows system retention and may clear on reboot. The monitor saves its cursor under ~/.local/state/jk-bms-monitor and warns if a backlog reaches the receiver's 500-report response limit. Older reports can be missed after long outages.

To redeploy, install monitor.py as ~/.local/bin/jk-bms-monitor.py and jk-bms-monitor.service under ~/.config/systemd/user/ on the Pi. Store only the receiver's read token in ~/.config/jk-bms-monitor/read-token with mode 0600 under a private directory. Run systemctl --user daemon-reload and systemctl --user enable --now jk-bms-monitor, then restart the unit after changes. Keep user lingering enabled for unattended startup.
