"""Keep a local Quest service reachable across ADB transport changes."""
import os
import subprocess
import threading
import time


def ensure_reverse(adb, serial, endpoint, port):
    def reverse(*args):
        return subprocess.run(
            [adb, '-s', serial, 'reverse', *args], capture_output=True, check=True,
            timeout=5, creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0)
        ).stdout

    source = 'localabstract:' + endpoint
    target = 'tcp:' + str(port)
    for line in reverse('--list').decode().splitlines():
        fields = line.split()
        if len(fields) >= 2 and fields[-2] == source:
            # Leave existing mappings alone, including ones configured by the user.
            return fields[-1] == target
    reverse('--no-rebind', source, target)
    return True


def maintain(adb, serial, endpoint, port, alive=lambda: True):
    connected = True
    while alive():
        try:
            ready = ensure_reverse(adb, serial, endpoint, port)
        except (OSError, subprocess.SubprocessError, UnicodeError):
            ready = False
        if ready != connected:
            print(endpoint, 'USB ready' if ready else 'waiting for USB', flush=True)
            connected = ready
        time.sleep(3)


def watch(endpoint, port):
    serial = os.environ.get('WOLVIC_SERIAL')
    if serial:
        adb = os.environ.get('WOLVIC_ADB', 'adb')
        threading.Thread(target=maintain, args=(adb, serial, endpoint, port),
                         name=endpoint, daemon=True).start()
