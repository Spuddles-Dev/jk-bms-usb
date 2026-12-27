import os
from pathlib import Path
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
config = Path.home() / '.config/jk-bms-diagnostics/receiver.env'
values = dict(line.split('=', 1) for line in config.read_text().splitlines() if '=' in line)
env = dict(os.environ)
env['JK_BMS_DIAGNOSTICS_TOKEN'] = values['DIAGNOSTICS_WRITE_TOKEN']
env['JK_BMS_DIAGNOSTICS_URL'] = 'https://spud-pi.tail8373d0.ts.net:8443/v1/events'
result = subprocess.run(['./gradlew', *(sys.argv[1:] or ['assembleDebug']), '--max-workers=2', '--console=plain'],
                        cwd=root / 'JkBmsApp', env=env)
raise SystemExit(result.returncode)
