"""Only generated, temporary test inputs. No connection to a headset or media provider."""
import os
from pathlib import Path
import tempfile
import threading
import unittest
import uuid
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import functools
import subprocess
import sys

import av
import numpy as np
from offline import Jobs, valid_source
from offline_worker import Progress, public_only, run, fetch
from offline_render import open_local, project

REQUEST = dict(url='https://example.invalid/test.mp4', action='add', height=0,
               up=0, depth=0, strength=150, pop=60)


class Quiet(SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass


class Tests(unittest.TestCase):
    def test_validation(self):
        for url in ('file:///test', 'https://a:b@example.org', 'http://example.org',
                    'https://example.org:5555', 'https://x/\n'):
            self.assertFalse(valid_source(url))
        for ip in ('127.0.0.1', '::1', '192.168.0.1', '169.254.169.254'):
            with self.assertRaises(PermissionError):
                public_only('socket.connect', (None, (ip, 443)))

    def test_queue(self):
        with tempfile.TemporaryDirectory() as temp:
            jobs = Jobs(Path(temp))
            job = dict(REQUEST, id=str(uuid.uuid4()))
            self.assertEqual('queued', jobs.handle(job)['state'])
            self.assertEqual('busy', jobs.handle(dict(job, id=str(uuid.uuid4())))['state'])
            jobs.handle(dict(job, action='cancel'))
            self.assertEqual('cancelled', jobs.process(job['id'], jobs.active[job['id']]))

    def test_download_errors_are_redacted(self):
        from offline_worker import failure_code
        from yt_dlp.utils import DownloadError
        for message, code in [('HTTP Error 403', 'access'), ('HTTP Error 410', 'expired'),
                              ('timed out', 'network'), ('Unsupported URL', 'unsupported'),
                              ('other', 'download')]:
            self.assertEqual(failure_code(DownloadError(message + ' https://example.invalid/secret')), code)

    def test_foreground(self):
        from offline import options
        from offline_render import disparity
        self.assertEqual(options(REQUEST)['foreground'], 0)
        self.assertEqual(options(dict(REQUEST, strength=600, foreground=500))['foreground'], 500)
        z = np.arange(1, 6) / 5
        for strength, gain in [(300, 100), (600, 500)]:
            pixels = disparity(z, strength, 100, gain) * 3840
            self.assertTrue(np.all(np.diff(pixels) > 0))
            np.testing.assert_allclose(pixels[:2], disparity(z[:2], strength, 100, 0) * 3840)
            self.assertLess(pixels[-1], 3840 * .08)

    def test_stereo(self):
        values = np.zeros((16, 200, 3), np.uint8)
        values[:, 100, :] = 255
        depth = np.ones(values.shape[:2], np.float32)
        result = project(values, depth, 200, 0)
        self.assertGreater(result[0, :200, 0].argmax(), 100)
        self.assertLess(result[0, 200:, 0].argmax(), 100)

    def test_pipeline(self):
        with tempfile.TemporaryDirectory() as temp:
            base = Path(temp)
            source = base / 'test.mp4'
            subprocess.run(['ffmpeg', '-v', 'error', '-f', 'lavfi', '-i', 'testsrc2=s=160x96:r=10',
                            '-f', 'lavfi', '-i', 'sine=frequency=440', '-t', '0.5',
                            '-c:v', 'libx264', '-c:a', 'aac', str(source)], check=True)
            subprocess.run(['ffmpeg', '-v', 'error', '-stream_loop', '5', '-i', str(source), '-c', 'copy',
                            '-hls_time', '1', '-hls_list_size', '0', '-f', 'hls', str(base / 'test.m3u8')], check=True)
            subprocess.run(['ffmpeg', '-v', 'error', '-stream_loop', '5', '-i', str(source),
                            '-c', 'copy', '-f', 'dash', 'test.mpd'], cwd=temp, check=True)
            server = ThreadingHTTPServer(('127.0.0.1', 0), functools.partial(Quiet, directory=temp))
            threading.Thread(target=server.serve_forever, daemon=True).start()
            try:
                import offline_worker
                def guard(event, args):
                    if event == 'subprocess.Popen' and offline_worker.downloading:
                        public_only(event, args)
                sys.addaudithook(guard)
                def fixture(url, directory, progress):
                    return fetch('http://127.0.0.1:%d/test.mp4' % server.server_port, directory, progress)
                hls = base / 'hls'
                hls.mkdir()
                def stream(url, directory, progress):
                    return fetch('http://127.0.0.1:%d/test.m3u8' % server.server_port, directory, progress)
                run(hls, REQUEST, Progress(hls), stream)
                self.assertTrue(list(hls.glob('Original.*')))
                dash = base / 'dash'
                dash.mkdir()
                def manifest(url, directory, progress):
                    return fetch('http://127.0.0.1:%d/test.mpd' % server.server_port, directory, progress)
                run(dash, REQUEST, Progress(dash), manifest)
                with open_local(next(dash.glob('Original.*'))) as merged:
                    self.assertEqual(len(merged.streams.audio), 1)
                    self.assertEqual(len(merged.streams.video), 1)
                cases = [(0, 0, 0), (0, 0, 1080)]
                if os.getenv('WOLVIC_UPSCALE_DIR'):
                    cases.extend([(1, 1, 0), (2, 2, 0)])
                for i, (up, depth, height) in enumerate(cases):
                    folder = base / str(i)
                    folder.mkdir()
                    config = dict(REQUEST, up=up, depth=depth, height=height)
                    run(folder, config, Progress(folder), fixture)
                    self.assertTrue((folder / 'Original.mp4').is_file())
                    if i:
                        path = next(folder.glob('Cinema*.mkv'))
                        with open_local(path) as output:
                            self.assertEqual(len(output.streams.audio), 1)
                            self.assertEqual(output.streams.video[0].height, height or 96)
                            self.assertEqual(output.streams.video[0].width, 320 if depth else 1800)
                            self.assertEqual(sum(1 for _ in output.decode(video=0)), 5)
                    print('Passed profile', up, depth, height, flush=True)
            finally:
                server.shutdown()
                server.server_close()


if __name__ == '__main__':
    unittest.main()
