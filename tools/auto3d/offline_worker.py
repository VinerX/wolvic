"""One isolated queue job. Input is supplied via stdin, never on a command line."""
import ipaddress
import json
import os
from pathlib import Path
import shutil
import sys
import tempfile
import time

from offline import RESERVE, valid_source, options


downloading = False


class Cancelled(Exception):
    pass


class LowSpace(Exception):
    pass


class Progress:
    def __init__(self, folder):
        self.folder = folder
        self.last = None
        self.checked = 0

    def __call__(self, state, progress=-1):
        if state in ('render', 'download'):
            now = time.monotonic()
            if now - self.checked > .15:
                self.checked = now
                if (self.folder / '.cancel').exists():
                    raise Cancelled
                if shutil.disk_usage(self.folder).free < RESERVE:
                    raise LowSpace
        value = (state, progress)
        if value != self.last:
            self.last = value
            (self.folder / '.state').write_text(json.dumps(dict(state=state, progress=progress)))


def public_only(event, args):
    # This hook is confined to the dedicated job process, including redirects and fragments.
    if event == 'socket.connect':
        address = args[1]
        if not isinstance(address, tuple) or address[1] not in (80, 443):
            raise PermissionError
        ip = ipaddress.ip_address(address[0])
        ip = getattr(ip, 'ipv4_mapped', None) or ip
        if not ip.is_global or ip.is_multicast:
            raise PermissionError
    if event == 'subprocess.Popen' and downloading:
        raise PermissionError('External downloaders disabled')


def failure_code(error):
    # Never persist raw downloader messages, which can include signed URLs.
    if type(error).__name__ != 'DownloadError':
        return 'processing'
    message = str(error).lower()
    for code, patterns in (
        ('access', ('http error 403', 'http error 401', 'sign in', 'login required')),
        ('expired', ('http error 404', 'http error 410')),
        ('network', ('timed out', 'getaddrinfo', 'connection reset', 'certificate verify failed')),
        ('unsupported', ('unsupported url', 'no video formats', 'requested format is not available')),
    ):
        if any(pattern in message for pattern in patterns):
            return code
    return 'download'


def fetch(url, folder, progress):
    import yt_dlp
    from yt_dlp.globals import plugin_dirs
    plugin_dirs.value = []

    def report(info):
        total = info.get('total_bytes') or info.get('total_bytes_estimate')
        done = info.get('downloaded_bytes') or 0
        if total and total - done > shutil.disk_usage(folder).free - RESERVE:
            raise LowSpace
        progress('download', min(99, int(100 * done / total)) if total else -1)

    def select(info, *, incomplete=False):
        if info.get('is_live') or info.get('has_drm'):
            return 'unsupported'
        return None

    params = {
        'noprogress': True,
        'outtmpl': str(folder / 'source.%(autonumber)s.%(ext)s'), 'quiet': True, 'no_warnings': True,
        'noplaylist': True, 'playlistend': 1, 'cachedir': False, 'proxy': '',
        'socket_timeout': 12, 'retries': 2, 'fragment_retries': 2,
        'skip_unavailable_fragments': False, 'external_downloader': {'default': 'native'},
        'js_runtimes': {}, 'remote_components': [], 'match_filter': select,
        'fixup': 'never', 'progress_hooks': [report], 'ffmpeg_location': str(folder / 'disabled'),
        'format': 'best[protocol~="^(https?|m3u8_native|http_dash_segments)$"]/(bestvideo,bestaudio)',
    }
    progress('download')
    with yt_dlp.YoutubeDL(params) as ydl:
        result = ydl.extract_info(url, download=True)
        if not result or result.get('is_live') or result.get('has_drm'):
            raise ValueError('unsupported media')
    paths = [p for p in folder.glob('source.*') if p.suffix.lower() in (
        '.mp4', '.mkv', '.webm', '.mov', '.m4v', '.ts', '.m4a', '.opus', '.aac', '.ogg')]
    if len(paths) == 1:
        return paths[0]
    if len(paths) == 2:
        from offline_render import combine
        return combine(paths, folder / 'merged.mkv', progress)
    raise ValueError('unavailable stream')


def run(folder, request, progress, download=fetch):
    config = options(request)
    if not valid_source(request['url']):
        raise ValueError
    with tempfile.TemporaryDirectory(dir=folder) as temp:
        temp = Path(temp)
        global downloading
        downloading = True
        try:
            source = download(request['url'], temp, progress)
        finally:
            downloading = False
        from offline_render import open_local
        with open_local(source) as video:
            if not video.streams.video:
                raise ValueError
        original = folder / ('Original' + source.suffix)
        source.rename(original)
        if config['height'] or config['up'] or config['depth']:
            progress('render', 0)
            from offline_render import render
            output = temp / 'render.mkv'
            render(original, output, config, progress)
            output.rename(folder / ('Cinema.SBS.mkv' if config['depth'] else 'Cinema.2D.mkv'))
    progress('done')


if __name__ == '__main__':
    os.environ['HF_HUB_OFFLINE'] = '1'
    folder = Path(sys.argv[2])
    progress = Progress(folder)
    try:
        # Preload media libraries before restricting subprocess creation.
        import av
        import yt_dlp
        from yt_dlp.globals import plugin_dirs
        plugin_dirs.value = []
        sys.addaudithook(public_only)
        run(folder, json.loads(sys.stdin.readline()), progress)
    except Cancelled:
        progress('cancelled')
    except LowSpace:
        progress('space')
    except Exception as error:
        (folder / '.error').write_text(failure_code(error))
        progress('failed')
