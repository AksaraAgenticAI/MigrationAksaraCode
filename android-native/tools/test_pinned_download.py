import io
import unittest
import urllib.error
from unittest import mock

import pinned_download


class PinnedDownloadTest(unittest.TestCase):
    def run_fetch(self, results):
        waits = []
        with mock.patch("urllib.request.urlopen", side_effect=results) as opened:
            try:
                value = pinned_download.fetch("https://example.invalid/a", 1, lambda r: r.read(), waits.append)
            except Exception as error:
                value = error
        return value, opened.call_count, waits

    def failure(self, code):
        return urllib.error.HTTPError("https://example.invalid/a", code, "error", {}, None)

    def test_a_gateway_timeout_or_lost_connection_is_retried(self):
        value, calls, waits = self.run_fetch([self.failure(504), ConnectionResetError(), io.BytesIO(b"ok")])
        self.assertEqual((value, calls, waits), (b"ok", 3, [5, 15]))

    def test_a_missing_file_fails_at_once(self):
        value, calls, waits = self.run_fetch([self.failure(404)])
        self.assertEqual((value.code, calls, waits), (404, 1, []))

    def test_retries_end(self):
        value, calls, waits = self.run_fetch([self.failure(503)] * 9)
        self.assertEqual((value.code, calls, waits), (503, 4, [5, 15, 45]))


if __name__ == "__main__":
    unittest.main()
