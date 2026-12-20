"""Disk-backed index for generated Wolvic jobs. Never accept a file path from a client."""
import json
import os
from pathlib import Path
import re
import subprocess
import time
import uuid

PC, QUEST, STREAM = 0, 1, 2
MEDIA = re.compile(r'(Original\.(mp4|mkv|webm|mov|m4v|ts)|Cinema\.(2D|SBS)\.mkv)', re.I)
FOLDER = re.compile(r'\d{8}-\d{6}-[a-f0-9]{8}')


def write_record(folder, record):
    tmp = folder / '.library.tmp'
    tmp.write_text(json.dumps(record), encoding='utf8')
    tmp.replace(folder / '.library')


def media(folder):
    return [p for p in folder.iterdir() if MEDIA.fullmatch(p.name)
            and p.is_file() and p.resolve().parent == folder.resolve() and not p.is_symlink()]


class Library:
    def __init__(self, folder):
        self.items = {}
        self.folder = folder
        self.last = {}
        for path in sorted(folder.iterdir()):
            if not FOLDER.fullmatch(path.name) or not path.is_dir() or path.resolve().parent != folder.resolve():
                continue
            try:
                if (path / '.library').exists():
                    record = json.loads((path / '.library').read_text())
                    key = str(uuid.UUID(record['id']))
                elif (path / 'preset.json').is_file() and media(path):
                    key = str(uuid.uuid4())
                    record = dict(id=key, mode=PC, copy=False)
                    write_record(path, record)
                else:
                    continue
                self.items[key] = (path, record)
            except (OSError, KeyError, ValueError, TypeError):
                continue

    def create(self, key, mode):
        name = time.strftime('%Y%m%d-%H%M%S-') + key[:8]
        path = self.folder / name
        path.mkdir()
        record = dict(id=key, mode=mode, copy=mode == QUEST)
        write_record(path, record)
        self.items[key] = (path, record)
        return path

    def final(self, key):
        folder, _ = self.items[key]
        if folder.resolve().parent != self.folder.resolve():
            raise ValueError
        files = media(folder)
        if not files:
            raise FileNotFoundError
        return max(files, key=lambda p: p.name.startswith('Cinema.'))

    def status(self, key, jobs):
        folder, record = self.items[key]
        status = jobs.get(key)
        if not status:
            try:
                status = json.loads((folder / '.state').read_text())
                if status['state'] not in ('done', 'space', 'failed', 'cancelled'):
                    status = {'state': 'failed'}
            except (ValueError, KeyError, OSError):
                status = {'state': 'failed'}
        info = dict(status, id=key, name=folder.name, mode=record['mode'])
        if status['state'] == 'failed':
            try:
                code = (folder / '.error').read_text(encoding='ascii').strip()
                if code == 'DownloadError':
                    code = 'download'
                if code in ('access', 'expired', 'network', 'unsupported', 'download'):
                    info['reason'] = code
            except (OSError, UnicodeError):
                pass
        if status['state'] in ('done', 'failed', 'cancelled', 'space'):
            try:
                path = self.final(key)
                info.update(size=path.stat().st_size, ext=path.suffix[1:], sbs='.SBS.' in path.name)
                if record['copy'] and status['state'] == 'done':
                    info['transfer'] = record.get('transfer', 'pending')
                if record.get('copied'):
                    info['copied'] = True
            except OSError:
                if status['state'] == 'done':
                    info['state'] = 'missing'
        return info

    def command(self, action, key, jobs, active):
        if key not in self.items:
            return dict(state='missing')
        path, record = self.items[key]
        if action == 'info':
            return self.status(key, jobs)
        if key in active:
            return dict(state='busy')
        if action == 'delete':
            if record.get('transfer') == 'copying' and time.monotonic() - self.last.get(key, 0) < 60:
                return dict(state='busy')
            if path.resolve().parent != self.folder.resolve():
                raise ValueError
            for file in media(path):
                file.unlink()
            for name in ('.state', '.cancel', '.error', 'preset.json', '.library'):
                (path / name).unlink(missing_ok=True)
            try:
                path.rmdir()
            except OSError:
                pass  # Leave unrelated files alone.
            del self.items[key]
            jobs.pop(key, None)
            return dict(state='deleted')
        if action == 'copy':
            self.final(key)
            record.update(copy=True, copied=False, transfer='pending')
            self.last.pop(key, None)
        elif action in ('copied', 'local_removed'):
            record.update(copy=False, copied=action == 'copied')
            record.pop('transfer', None)
        elif action in ('copying', 'full', 'retry') and record['copy']:
            record['transfer'] = action
            self.last[key] = time.monotonic()
        else:
            return dict(state='failed')
        write_record(path, record)
        return dict(state='ok')

    def next_copy(self, active):
        for key, (_, record) in self.items.items():
            if not record['copy'] or key in active or record.get('transfer') == 'full':
                continue
            if time.monotonic() - self.last.get(key, -100) < 45:
                continue
            try:
                if record.get('transfer') is None and self.status(key, {})['state'] != 'done':
                    continue
                self.final(key)
            except OSError:
                continue
            self.last[key] = time.monotonic()
            return key
        return None


def notify_quest(key):
    # The paired app owns the MediaStore entry, so no broad storage grant is needed.
    device = os.environ.get('WOLVIC_SERIAL')
    if not device:
        return
    adb = [os.environ.get('WOLVIC_ADB', 'adb'), '-s', device]
    def run(*args):
        return subprocess.run(adb + list(args), timeout=12, capture_output=True, check=True,
                              creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0)).stdout
    if b'localabstract:wolvic_offline tcp:49179' not in run('reverse', '--list'):
        run('reverse', 'localabstract:wolvic_offline', 'tcp:49179')
    run('shell', 'am', 'broadcast', '--user', '0', '-n',
        'com.igalia.wolvic.dev/com.igalia.wolvic.ui.widgets.CinemaTransferReceiver',
        '--es', 'id', key)
