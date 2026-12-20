"""Local Quest download queue. Never persist URLs, credentials or page titles."""
import hmac
import json
from pathlib import Path
import queue
import shutil
import socketserver
import subprocess
import sys
import threading
import time
from urllib.parse import urlsplit
import uuid

from video_library import Library, QUEST, notify_quest
import usb_bridge

HERE = Path(__file__).resolve().parent
LOCAL = HERE.parents[1] / 'Quest-Local'
VIDEOS = LOCAL / 'Videos'
RESERVE = 4 * 1024**3
PORT = 49179


def valid_source(url):
    if not isinstance(url, str) or len(url) > 8192 or any(ord(c) < 33 for c in url):
        return False
    try:
        parts = urlsplit(url)
        return bool(parts.scheme == 'https' and parts.hostname and not parts.username
                    and not parts.password and parts.port in (None, 443) and '\\' not in url)
    except ValueError:
        return False


def options(request):
    request = {'foreground': 0, **request}
    limits = {'height': (0, 1080, 1440, 2160), 'up': range(3), 'depth': range(3),
              'strength': range(5, 601, 5), 'foreground': range(0, 501, 5), 'pop': range(-100, 101, 5)}
    if any(type(request.get(k)) is not int or request[k] not in allowed
           for k, allowed in limits.items()):
        raise ValueError('invalid options')
    return {k: request[k] for k in limits}


class Jobs:
    def __init__(self, folder):
        self.folder = folder
        folder.mkdir(parents=True, exist_ok=True)
        self.lock = threading.Lock()
        self.pending = queue.Queue(maxsize=8)
        self.library = Library(folder)
        self.jobs = {}
        self.active = {}

    def handle(self, request):
        action = request.get('action')
        if action == 'list':
            with self.lock:
                items = [self.library.status(k, self.jobs) for k in reversed(self.library.items)]
            return dict(state='ok', items=items)
        key = str(uuid.UUID(request['id']))
        with self.lock:
            if action not in ('status', 'cancel', 'add'):
                return self.library.command(action, key, self.jobs, self.active)
            previous = self.jobs.get(key)
            if action in ('status', 'cancel'):
                if action == 'status' and key in self.library.items:
                    return self.library.status(key, self.jobs)
                if not previous:
                    return {'state': 'missing'}
                if action == 'cancel' and key in self.active:
                    self.active[key]['cancel'].set()
                return previous.copy()
            if action != 'add' or not valid_source(request.get('url')):
                return {'state': 'failed'}
            if previous:
                return previous.copy()
            if self.pending.full() or any(v['url'] == request['url'] for v in self.active.values()):
                return {'state': 'busy'}
            if shutil.disk_usage(self.folder).free <= RESERVE:
                return {'state': 'space'}
            mode = request.get('mode', QUEST)
            if type(mode) is not int or mode not in (0, 1, 2):
                raise ValueError
            config = options(request)
            if key in self.library.items:
                return dict(state='busy')
            folder = self.library.create(key, mode)
            self.active[key] = dict(url=request['url'], settings=config, folder=folder, cancel=threading.Event())
            self.jobs[key] = {'state': 'queued'}
            self.pending.put_nowait(key)
            return self.jobs[key].copy()

    def transfers(self):
        while True:
            time.sleep(3)
            try:
                with self.lock:
                    key = self.library.next_copy(self.active)
                if key:
                    notify_quest(key)
            except (OSError, ValueError, subprocess.SubprocessError):
                continue

    def run(self):
        while True:
            key = self.pending.get()
            state = 'failed'
            try:
                state = self.process(key, self.active[key])
            except Exception:
                pass  # Avoid echoing provider URLs from errors.
            finally:
                with self.lock:
                    self.active.pop(key)
                    self.jobs[key] = {'state': state}
                    if len(self.jobs) > 128:
                        self.jobs.pop(next(iter(self.jobs)))
                self.pending.task_done()

    def process(self, key, job):
        if job['cancel'].is_set():
            return 'cancelled'
        target = job['folder']
        (target / 'preset.json').write_text(json.dumps(job['settings'], indent=2))
        command = [sys.executable, '-I', '-u', '-c',
                   "import sys,runpy;sys.path.insert(0,sys.argv[1]);runpy.run_module('offline_worker',run_name='__main__')",
                   str(HERE), str(target)]
        flags = getattr(subprocess, 'CREATE_NO_WINDOW', 0)
        final = 'failed'
        with subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.DEVNULL,
                              stderr=subprocess.DEVNULL, creationflags=flags) as child:
            child.stdin.write(json.dumps({'url': job['url'], **job['settings']}).encode() + b'\n')
            child.stdin.close()
            while child.poll() is None:
                if job['cancel'].is_set():
                    (target / '.cancel').touch()
                try:
                    status = json.loads((target / '.state').read_text())
                    if status['state'] in ('download', 'render', 'done', 'cancelled', 'space', 'failed'):
                        final = status['state']
                        with self.lock:
                            self.jobs[key] = status
                except (ValueError, KeyError, OSError):
                    pass
                time.sleep(.35)
            try:
                final = json.loads((target / '.state').read_text())['state']
            except (ValueError, KeyError, OSError):
                pass
            return final if final in ('done', 'cancelled', 'space') else 'failed'


class Handler(socketserver.StreamRequestHandler):
    def handle(self):
        self.connection.settimeout(4)
        try:
            request = json.loads(self.rfile.readline(16384))
            if not isinstance(request, dict) or not hmac.compare_digest(self.server.key, request.get('key', '')):
                return
            if request.get('action') == 'read':
                key = str(uuid.UUID(request['id']))
                offset, size = request['offset'], request['length']
                if type(offset) is not int or type(size) is not int or offset < 0 or not 0 < size <= 8388608:
                    return
                with self.server.jobs.lock:
                    if key in self.server.jobs.active:
                        return
                    file = self.server.jobs.library.final(key).open('rb')
                with file:
                    file.seek(offset)
                    self.wfile.write(file.read(size))
                return
            result = self.server.jobs.handle(request)
            self.wfile.write(json.dumps(result).encode() + b'\n')
        except (ValueError, TypeError, KeyError, OSError, AttributeError):
            return


def main():
    key = (LOCAL / 'cinema.key').read_text().strip()
    if len(key) != 64:
        raise ValueError('Run the pairing script')
    with socketserver.ThreadingTCPServer(('127.0.0.1', PORT), Handler) as server:
        server.key = key
        usb_bridge.watch("wolvic_offline", PORT)
        server.jobs = Jobs(VIDEOS)
        threading.Thread(target=server.jobs.run, daemon=True).start()
        threading.Thread(target=server.jobs.transfers, daemon=True).start()
        print('Offline queue ready', flush=True)
        server.serve_forever()


if __name__ == '__main__':
    main()
