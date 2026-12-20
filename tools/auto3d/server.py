"""One local stream. Fixed profiles, no frame logging or disk writes."""
import socket
import time
from contextlib import closing

import cv2
import numpy as np
from depth import Depth
from refine import Refiner
import usb_bridge

SIZES = ((392, 224), (518, 294), (686, 392), (896, 504))
EDGES, STABILIZE, BASE = 1, 2, 4
PORT = 49178
HELLO = b'W3D2'


class Models:
    def __init__(self):
        self.depth = {False: Depth()}

    def prepare(self, size, flags):
        base = bool(flags & BASE)
        if base not in self.depth:
            self.depth[base] = Depth(base=True)
        net = self.depth[base]
        w, h = size
        net.predict(np.zeros((h, w, 3), np.uint8))
        return net


def serve(conn, models):
    conn.settimeout(8)
    conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    with conn.makefile('rb') as src:
        hello = src.read(4)
        if hello not in (b'W3D1', HELLO):
            return
        conn.sendall(hello)
        profile, flags = 0, 0
        if hello == HELLO:
            request = src.read(2)
            if len(request) != 2:
                return
            profile, flags = request
            if profile >= len(SIZES) or flags & ~7:
                return
        size = SIZES[profile]
        net = models.prepare(size, flags)
        if hello == HELLO:
            conn.sendall(b'OK')
        w, h = size
        frame = np.empty((h, w, 4), np.uint8)
        refine = Refiner(flags & EDGES, flags & STABILIZE)
        times = []
        while src.readinto(frame) == frame.nbytes:
            start = time.perf_counter()
            rgb = cv2.cvtColor(frame, cv2.COLOR_RGBA2RGB)
            data = refine.encode(net.predict(rgb), rgb)
            conn.sendall(data)
            times.append(1000*(time.perf_counter()-start))
            if len(times) == 60:
                print('60 frames, server median/p95 ms', np.percentile(times, [50,95]).round(2),
                      'last depth std', round(float(data.std()), 2), flush=True)
                times.clear()


def main():
    models = Models()
    models.prepare(SIZES[1], EDGES | STABILIZE)
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', PORT))
        sock.listen(1)
        usb_bridge.watch("wolvic_auto3d", PORT)
        print('Ready on local USB bridge', PORT, flush=True)
        while True:
            conn, _ = sock.accept()
            with closing(conn):
                try:
                    serve(conn, models)
                except (OSError, ValueError, RuntimeError, ImportError, cv2.error) as exc:
                    print('Stream closed', type(exc).__name__, flush=True)


if __name__ == '__main__':
    main()
