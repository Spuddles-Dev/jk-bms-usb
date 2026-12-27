from contextlib import contextmanager
import argparse
import hmac
import json
import os
import re
import sqlite3
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

MAX_BODY = 65536
MAX_EVENTS = 16
CODES = {'APP_START', 'APP_STOP', 'SCREEN', 'CONNECTION', 'USB_ERROR', 'WRITE_START',
         'WRITE_VERIFIED', 'WRITE_FAILED', 'STORAGE_ERROR', 'LOG_DROPPED', 'HEARTBEAT', 'CRASH'}
FIELDS = {'id', 'installation', 'timestamp', 'elapsedMs', 'appVersion', 'api', 'event',
          'operation', 'exception', 'stack', 'value'}


def validate_event(event):
    if not isinstance(event, dict) or set(event) - FIELDS:
        raise ValueError('Unsupported event fields')
    for name in ('id', 'installation'):
        if not isinstance(event.get(name), str) or not re.fullmatch(r'[0-9a-f-]{36}', event[name]):
            raise ValueError('Invalid identifier')
    if event.get('event') not in CODES:
        raise ValueError('Unknown event')
    for name in ('timestamp', 'elapsedMs', 'api'):
        if type(event.get(name)) is not int or not 0 <= event[name] <= 2**63 - 1:
            raise ValueError('Invalid numeric metadata')
    if not isinstance(event.get('appVersion'), str) or not re.fullmatch(r'[0-9A-Za-z._+-]{1,32}', event['appVersion']):
        raise ValueError('Invalid app version')
    if 'operation' in event and not re.fullmatch(r'[A-Z0-9_]{1,48}', str(event['operation'])):
        raise ValueError('Invalid operation')
    if 'exception' in event and not re.fullmatch(r'[A-Za-z0-9_.$]{1,160}', str(event['exception'])):
        raise ValueError('Invalid exception type')
    if 'value' in event and (type(event['value']) is not int or not 0 <= event['value'] <= 2**63 - 1):
        raise ValueError('Invalid count')
    stack = event.get('stack', [])
    if not isinstance(stack, list) or len(stack) > 12 or any(
        not isinstance(frame, str) or not re.fullmatch(r'[A-Za-z0-9_.$(): -]{1,200}', frame) for frame in stack
    ):
        raise ValueError('Invalid stack frames')
    if len(json.dumps(event).encode()) > 4096:
        raise ValueError('Event too large')


class Store:
    def __init__(self, path, retention_seconds=7 * 86400, max_rows=5000):
        self.path = str(path)
        self.retention = retention_seconds
        self.max_rows = max_rows
        self.lock = threading.Lock()
        if retention_seconds <= 0 or max_rows <= 0:
            raise ValueError('Retention limits must be positive')
        with self.connect() as db:
            db.execute('PRAGMA journal_mode=WAL')
            db.execute('CREATE TABLE IF NOT EXISTS events (id TEXT PRIMARY KEY, received REAL NOT NULL, payload TEXT NOT NULL)')
            db.execute('CREATE INDEX IF NOT EXISTS events_received ON events(received)')
        self.prune()

    @contextmanager
    def connect(self):
        db = sqlite3.connect(self.path, timeout=10)
        try:
            with db:
                yield db
        finally:
            db.close()

    def _prune(self, db):
        db.execute('DELETE FROM events WHERE received < ?', (time.time() - self.retention,))
        db.execute('DELETE FROM events WHERE id IN (SELECT id FROM events ORDER BY received DESC, id DESC LIMIT -1 OFFSET ?)',
                   (self.max_rows,))

    def prune(self):
        with self.lock, self.connect() as db:
            self._prune(db)

    def insert(self, events):
        for event in events:
            validate_event(event)
        with self.lock, self.connect() as db:
            for event in events:
                db.execute('INSERT OR IGNORE INTO events VALUES (?, ?, ?)',
                           (event['id'], time.time(), json.dumps(event, separators=(',', ':'))))
            self._prune(db)
        return [event['id'] for event in events]

    def read(self, since, limit):
        with self.lock, self.connect() as db:
            self._prune(db)
            return [dict(received=row[0], **json.loads(row[1])) for row in db.execute(
                'SELECT received, payload FROM events WHERE received > ? ORDER BY received DESC, id DESC LIMIT ?', (since, limit))]


class Receiver(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, address, store, write_token, read_token):
        if min(len(write_token), len(read_token)) < 32 or write_token == read_token:
            raise ValueError('Distinct read/write tokens of at least 32 characters are required')
        self.store, self.write_token, self.read_token = store, write_token, read_token
        self.slots = threading.BoundedSemaphore(8)
        super().__init__(address, Handler)

    def handle_error(self, request, client_address):
        print("Diagnostic request failed", flush=True)

    def process_request(self, request, client_address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except BaseException:
            self.slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self.slots.release()


class Handler(BaseHTTPRequestHandler):
    server_version = 'Diagnostics'
    sys_version = ''

    def setup(self):
        super().setup()
        self.connection.settimeout(10)

    def log_message(self, *_):
        pass

    def respond(self, status, content):
        body = json.dumps(content, separators=(',', ':')).encode()
        self.send_response(status)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        self.end_headers()
        self.wfile.write(body)

    def authorized(self, token):
        supplied = self.headers.get('Authorization', '')
        return hmac.compare_digest(supplied.encode(), ('Bearer ' + token).encode())

    def do_GET(self):
        target = urlsplit(self.path)
        if target.path == '/health':
            self.respond(200, {'status': 'ok'})
        elif target.path == '/events':
            if not self.authorized(self.server.read_token):
                self.respond(401, {'error': 'Unauthorized'})
                return
            try:
                query = parse_qs(target.query)
                since = float(query.get('since', ['0'])[0])
                limit = int(query.get('limit', ['100'])[0])
                if not 0 <= since < 2**63 or not 1 <= limit <= 500:
                    raise ValueError()
                self.respond(200, {'events': self.server.store.read(since, limit)})
            except (ValueError, sqlite3.Error):
                self.respond(400, {'error': 'Invalid query or unavailable storage'})
        else:
            self.respond(404, {'error': 'Not found'})

    def do_POST(self):
        if self.path != '/v1/events':
            self.respond(404, {'error': 'Not found'})
            return
        if not self.authorized(self.server.write_token):
            self.respond(401, {'error': 'Unauthorized'})
            return
        try:
            length = int(self.headers.get('Content-Length', '-1'))
            if not 0 < length <= MAX_BODY or self.headers.get('Transfer-Encoding'):
                self.respond(413, {'error': 'Invalid body size'})
                return
            if self.headers.get('Content-Type', '').split(';')[0] != 'application/json':
                self.respond(415, {'error': 'JSON required'})
                return
            raw = self.rfile.read(length)
            if len(raw) != length:
                raise ValueError('Incomplete body')
            body = json.loads(raw)
            if not isinstance(body, dict) or set(body) != {'events'}:
                raise ValueError('Invalid envelope')
            events = body['events']
            if not isinstance(events, list) or not 1 <= len(events) <= MAX_EVENTS:
                raise ValueError('Invalid event count')
            self.respond(202, {'accepted': self.server.store.insert(events)})
        except (ValueError, UnicodeError, TypeError):
            self.respond(400, {'error': 'Invalid diagnostic report'})
        except sqlite3.Error:
            self.respond(503, {'error': 'Storage unavailable'})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--bind', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8765)
    parser.add_argument('--database', required=True)
    args = parser.parse_args()
    os.umask(0o077)
    Path(args.database).parent.mkdir(parents=True, exist_ok=True)
    store = Store(args.database)
    server = Receiver((args.bind, args.port), store, os.environ['DIAGNOSTICS_WRITE_TOKEN'], os.environ['DIAGNOSTICS_READ_TOKEN'])
    server.timeout = 60
    try:
        while True:
            server.handle_request()
            store.prune()
    finally:
        server.server_close()


if __name__ == '__main__':
    main()
