import unittest
from unittest.mock import patch

import monitor


def sample(identifier, received, event='SCREEN'):
    return dict(id=identifier, received=received, event=event, installation='12345678', api=35, appVersion='test')


@patch('monitor.report')
class MonitorTest(unittest.TestCase):
    def test_shared_timestamp_and_restart(self, report):
        first = sample('a', 10)
        cursor = monitor.process([first], {'received': 0, 'ids': []})
        report.reset_mock()
        second = sample('b', 10, 'USB_ERROR')
        cursor = monitor.process([second, first], cursor)
        monitor.process([second, first], cursor)
        report.assert_called_once()
        self.assertEqual(3, report.call_args.args[0])
        self.assertIn('USB_ERROR', report.call_args.args[1])

    def test_replay_in_order_and_keep_cursor_when_empty(self, report):
        cursor = monitor.process([sample('b', 12, 'CRASH'), sample('a', 10)], {'received': 0, 'ids': []})
        self.assertEqual([6, 3], [call.args[0] for call in report.call_args_list])
        self.assertEqual({'received': 12, 'ids': ['b']}, monitor.process([], cursor))
