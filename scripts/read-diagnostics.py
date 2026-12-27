import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import time
from urllib.request import Request, urlopen

parser = argparse.ArgumentParser(description='Read recent JK-BMS reports using the private receiver read key.')
parser.add_argument('--hours', type=float, default=24)
parser.add_argument('--limit', type=int, default=100)
parser.add_argument('--json', action='store_true')
args = parser.parse_args()
if not 0 < args.hours <= 168 or not 1 <= args.limit <= 500:
    parser.error('hours must be between 0 and 168; limit must be between 1 and 500')
config = Path.home() / '.config/jk-bms-diagnostics/receiver.env'
values = dict(line.split('=', 1) for line in config.read_text().splitlines() if '=' in line)
since = max(0, time.time() - args.hours * 3600)
request = Request(f'https://spud-pi.tail8373d0.ts.net:8443/events?since={since}&limit={args.limit}',
                  headers={'Authorization': 'Bearer ' + values['DIAGNOSTICS_READ_TOKEN']})
with urlopen(request, timeout=20) as response:
    events = json.load(response)['events']
if args.json:
    print(json.dumps(events, indent=2))
else:
    for item in events:
        received = datetime.fromtimestamp(item['received'], timezone.utc).isoformat(timespec='seconds')
        print(f"{received} {item['event']} {item.get('operation', '')} "
              f"api={item['api']} version={item['appVersion']} install={item['installation'][:8]} "
              f"{item.get('exception', '')}")
        for frame in item.get('stack', []):
            print('  ' + frame)
    print(f'{len(events)} recent reports (newest first, maximum {args.limit}).')
