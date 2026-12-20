"""One local, fixed-size stream. No frame logging or disk writes."""
import socket
import time
from contextlib import closing

import cv2
import numpy as np
from depth import Depth

W, H = 392, 224
PORT = 49178
HELLO = b'W3D1'


class Range:
    def __init__(self):
        self.bounds = None

    def encode(self, depth):
        limits = np.percentile(depth[::4, ::4], [3, 97]).astype(np.float32)
        if self.bounds is None or np.max(abs(limits-self.bounds)) > np.ptp(limits)*.6:
            self.bounds = limits
        else:
            self.bounds += .15*(limits-self.bounds)
        low, high = self.bounds
        normalized = (depth-low) / max(high-low, .001)
        return cv2.GaussianBlur(np.clip(normalized*255, 0, 255).astype(np.uint8), (5, 5), 1.1)


def serve(conn, net):
    conn.settimeout(4)
    conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    frame = bytearray(W*H*4)
    limits = Range()
    times = []
    with conn.makefile('rb') as src:
        if src.read(4) != HELLO:
            return
        conn.sendall(HELLO)
        while src.readinto(frame) == len(frame):
            start = time.perf_counter()
            rgb = cv2.cvtColor(np.frombuffer(frame, np.uint8).reshape(H,W,4), cv2.COLOR_RGBA2RGB)
            data = limits.encode(net.predict(rgb))
            times.append(1000*(time.perf_counter()-start))
            conn.sendall(data)
            if len(times) == 60:
                print('60 frames, server median/p95 ms', np.percentile(times, [50,95]).round(2),
                      'last depth std', round(float(data.std()), 2), flush=True)
                times.clear()


def main():
    net = Depth()
    net.predict(np.zeros((H, W, 3), np.uint8))
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', PORT))
        sock.listen(1)
        print('Ready on local USB bridge', PORT, flush=True)
        while True:
            conn, _ = sock.accept()
            with closing(conn):
                try:
                    serve(conn, net)
                except OSError as exc:
                    print('Stream closed', exc.errno, flush=True)


if __name__ == '__main__':
    main()
