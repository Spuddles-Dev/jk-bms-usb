"""Follow the JK-BMS receiver continuously using only its read credential."""
from datetime import datetime, timezone
from http.client import HTTPException
import json
from pathlib import Path
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen

URL = 'http://127.0.0.1:8765/events'
ERRORS = {'CRASH', 'USB_ERROR', 'WRITE_FAILED', 'STORAGE_ERROR', 'LOG_DROPPED'}
LIMIT = 500


def fetch(token, since):
    request = Request(f'{URL}?since={since}&limit={LIMIT}',
                      headers={'Authorization': 'Bearer ' + token})
    with urlopen(request, timeout=20) as response:
        return json.load(response)['events']


def report(priority, message):
    print(f'<{priority}>{message}', flush=True)


def process(events, cursor):
    if len(events) == LIMIT:
        report(4, 'Receiver returned 500 events. Older reports may be missing.')
    seen = set(cursor['ids'])
    for item in reversed(events):
        if item['id'] in seen:
            continue
        priority = 3 if item['event'] in ERRORS else 6
        received = datetime.fromtimestamp(item['received'], timezone.utc).isoformat(timespec='seconds')
        report(priority, f"{received} {item['event']} {item.get('operation', '')} "
               f"api={item['api']} version={item['appVersion']} install={item['installation'][:8]} "
               f"{item.get('exception', '')}")
        for frame in item.get('stack', []):
            report(priority, '  ' + frame)
    if not events:
        return cursor
    latest = events[0]['received']
    return {'received': latest, 'ids': [e['id'] for e in events if e['received'] == latest]}


def main():
    token = (Path.home() / '.config/jk-bms-monitor/read-token').read_text().strip()
    path = Path.home() / '.local/state/jk-bms-monitor/cursor.json'
    path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    cursor = json.loads(path.read_text()) if path.exists() else {'received': 0, 'ids': []}
    online = None
    delay = 10
    while True:
        try:
            events = fetch(token, max(0, cursor['received'] - 0.000001))
            if online is not True:
                report(6, 'Receiver connected. Checking every 10 seconds.')
            online = True
            delay = 10
            updated = process(events, cursor)
            if updated != cursor:
                temporary = path.with_suffix('.tmp')
                temporary.write_text(json.dumps(updated))
                temporary.replace(path)
                cursor = updated
        except (OSError, HTTPException, ValueError, KeyError) as error:
            if online is not False:
                reason = f'HTTP {error.code}' if isinstance(error, HTTPError) else type(error).__name__
                report(3, f'Monitor failed ({reason}). Retrying automatically.')
            online = False
            delay = min(delay * 2, 60)
        time.sleep(delay)


if __name__ == '__main__':
    main()
