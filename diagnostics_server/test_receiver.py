import http.client
import json
import tempfile
import threading
import time
import unittest
import uuid
from pathlib import Path
from receiver import Receiver, Store

WRITE = 'w' * 40
READ = 'r' * 40


def event(**changes):
    return dict(id=str(uuid.uuid4()), installation=str(uuid.uuid4()), timestamp=1, elapsedMs=1,
                api=21, appVersion='1.0', event='USB_ERROR', **changes)


class ReceiverTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.store = Store(Path(self.directory.name) / 'events.db', max_rows=3)
        self.server = Receiver(('127.0.0.1', 0), self.store, WRITE, READ)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()
        self.directory.cleanup()

    def request(self, path, method='GET', token=None, body=None):
        connection = http.client.HTTPConnection('127.0.0.1', self.server.server_port, timeout=5)
        headers = {'Content-Type': 'application/json'}
        if token:
            headers['Authorization'] = 'Bearer ' + token
        connection.request(method, path, json.dumps(body) if body is not None else None, headers)
        response = connection.getresponse()
        result = response.status, json.loads(response.read())
        connection.close()
        return result

    def test_authentication_separates_upload_and_read_access(self):
        self.assertEqual(200, self.request('/health')[0])
        for token in (None, READ):
            self.assertEqual(401, self.request('/v1/events', 'POST', token, {'events': [event()]})[0])
        self.assertEqual(401, self.request('/events', token=WRITE)[0])
        self.assertEqual(200, self.request('/events', token=READ)[0])

    def test_retries_are_idempotent_and_events_are_readable(self):
        item = event(operation='CONFIG_READ', exception='java.io.IOException', stack=['com.horse.Read.run(Read.kt:12)'])
        for _ in range(2):
            code, body = self.request('/v1/events', 'POST', WRITE, {'events': [item]})
            self.assertEqual(202, code)
            self.assertEqual([item['id']], body['accepted'])
        _, body = self.request('/events', token=READ)
        self.assertEqual(1, len(body['events']))
        self.assertEqual(item['id'], body['events'][0]['id'])

    def test_payload_allowlist_rejects_battery_values_and_exception_messages(self):
        for extra in ({'password': 'secret'}, {'message': 'device serial'}, {'voltage': 3.3}):
            item = event()
            item.update(extra)
            self.assertEqual(400, self.request('/v1/events', 'POST', WRITE, {'events': [item]})[0])
        self.assertEqual([], self.store.read(0, 10))

    def test_batch_validation_is_atomic(self):
        self.assertEqual(400, self.request('/v1/events', 'POST', WRITE, {'events': [event(), {}]})[0])
        self.assertEqual([], self.store.read(0, 10))

    def test_retention_and_row_cap_survive_restart(self):
        for _ in range(5):
            self.store.insert([event()])
        self.assertEqual(3, len(self.store.read(0, 10)))
        with self.store.connect() as db:
            db.execute('UPDATE events SET received = ?', (time.time() - 8 * 86400,))
        restarted = Store(self.store.path)
        self.assertEqual([], restarted.read(0, 10))

    def test_invalid_envelopes_and_limits(self):
        for body in ([], {}, {'events': []}, {'events': [event()] * 17}):
            self.assertEqual(400, self.request('/v1/events', 'POST', WRITE, body)[0])
        self.assertEqual(400, self.request('/events?limit=99999', token=READ)[0])
        self.assertEqual(404, self.request('/unknown')[0])

    def test_reads_return_newest_events_first_with_a_limit(self):
        older, newer = event(), event()
        self.store.insert([older, newer])
        with self.store.connect() as db:
            db.execute('UPDATE events SET received = ? WHERE id = ?', (time.time() - 60, older['id']))
        _, body = self.request('/events?limit=1', token=READ)
        self.assertEqual([newer['id']], [item['id'] for item in body['events']])


if __name__ == '__main__':
    unittest.main()
