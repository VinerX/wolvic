import json
from pathlib import Path
import socket
import socketserver
import tempfile
import threading
import unittest
import uuid

from offline import Jobs, Handler
from video_library import QUEST, PC, STREAM


class LibraryTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.jobs = Jobs(self.root)
        self.key = str(uuid.uuid4())

    def ready(self, mode=QUEST):
        folder = self.jobs.library.create(self.key, mode)
        (folder / 'Original.mp4').write_bytes(b'original')
        (folder / 'Cinema.SBS.mkv').write_bytes(b'rendered')
        (folder / '.state').write_text('{"state":"done"}')
        return folder

    def request(self, action):
        return self.jobs.handle(dict(action=action, id=self.key))

    def test_default_and_validation(self):
        opts = dict(action='add', url='https://example.invalid/a', id=self.key,
                    height=0, up=0, depth=0, strength=150, pop=60)
        with self.assertRaises(ValueError):
            self.jobs.handle(dict(opts, mode=100))
        self.jobs.handle(opts)
        self.assertEqual(self.request('list')['items'][0]['mode'], QUEST)
        self.assertIsNone(self.jobs.library.next_copy(self.jobs.active))

    def test_restart_and_transfer(self):
        self.ready()
        self.jobs = Jobs(self.root)
        self.assertEqual(self.jobs.library.next_copy({}), self.key)
        self.assertEqual(self.request('info')['transfer'], 'pending')
        self.assertTrue(self.request('info')['sbs'])
        self.request('full')
        self.assertIsNone(self.jobs.library.next_copy({}))
        self.request('copy')
        self.assertEqual(self.jobs.library.next_copy({}), self.key)
        self.request('copied')
        self.jobs = Jobs(self.root)
        self.assertIsNone(self.jobs.library.next_copy({}))
        self.assertTrue(self.request('info')['copied'])
        self.request('local_removed')
        self.assertIsNone(self.jobs.library.next_copy({}))

    def test_keep_local_and_targeted_delete(self):
        folder = self.ready(PC)
        self.assertIsNone(self.jobs.library.next_copy({}))
        unrelated = folder / 'other.txt'
        unrelated.write_text('keep')
        self.request('copy')
        self.request('copying')
        self.assertEqual('busy', self.request('delete')['state'])
        self.request('copied')
        self.assertEqual('deleted', self.request('delete')['state'])
        self.assertTrue(unrelated.exists())
        self.assertFalse((folder / 'Original.mp4').exists())
        self.assertFalse(self.request('list')['items'])

    def test_stream_and_range(self):
        self.ready(STREAM)
        self.assertIsNone(self.jobs.library.next_copy({}))
        with socketserver.ThreadingTCPServer(('127.0.0.1', 0), Handler) as server:
            server.jobs = self.jobs
            server.key = 'sample'
            threading.Thread(target=server.serve_forever, daemon=True).start()
            def get(offset, length, key='sample'):
                with socket.create_connection(server.server_address, timeout=3) as client:
                    request = dict(action='read', key=key, id=self.key, offset=offset, length=length)
                    client.sendall(json.dumps(request).encode() + b'\n')
                    return client.makefile('rb').read()
            try:
                self.assertEqual(get(3, 3), b'der')
                self.assertEqual(get(0, 3), b'ren')
                self.assertEqual(get(0, 8, 'bad'), b'')
                self.assertEqual(get(-1, 1), b'')
                self.assertEqual(get(0, 10000000), b'')
            finally:
                server.shutdown()


if __name__ == '__main__':
    unittest.main()
