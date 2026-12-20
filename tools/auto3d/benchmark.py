"""Synthetic loopback test. Does not read media or use the headset."""
import socket
import threading
import time
import numpy as np
from server import Models, SIZES, HELLO, BASE, EDGES, STABILIZE, serve


def run(models, index, flags, count=35):
    w, h = SIZES[index]
    frame = np.random.default_rng(42).integers(0, 256, (h, w, 4), dtype=np.uint8)
    with socket.socket() as listener:
        listener.bind(('127.0.0.1', 0))
        listener.listen()
        with socket.create_connection(listener.getsockname(), timeout=60) as client:
            conn, _ = listener.accept()
            with conn, client.makefile('rb') as reply:
                thread = threading.Thread(target=serve, args=(conn, models), daemon=True)
                thread.start()
                client.sendall(HELLO + bytes([index, flags]))
                assert reply.read(6) == HELLO + b'OK'
                times = []
                for i in range(count):
                    frame[40:100, 50:120, :3] = 220 if i % 2 else 30
                    start = time.perf_counter()
                    client.sendall(frame)
                    data = reply.read(w*h)
                    assert len(data) == w*h and np.ptp(np.frombuffer(data, np.uint8)) > 10
                    if i:
                        assert previous != data
                    previous = data
                    times.append(1000*(time.perf_counter()-start))
                client.shutdown(socket.SHUT_WR)
                thread.join(5)
                assert not thread.is_alive()
                print(w, flags, 'median/p95 ms', np.percentile(times[5:], [50,95]), flush=True)


if __name__ == '__main__':
    import sys
    models = Models()
    filters = EDGES | STABILIZE
    for flag in ([filters, BASE | filters] if '--base' in sys.argv else [filters]):
        for index in range(len(SIZES)):
            run(models, index, flag)
    if '--upscale' in sys.argv:
        import os
        from upscale import Upscaler
        up = Upscaler(os.environ['WOLVIC_UPSCALER'])
        rgb = np.random.default_rng(42).integers(0, 256, (720, 1280, 3), dtype=np.uint8)
        times = []
        for i in range(12):
            start = time.perf_counter()
            data = up.jpeg(rgb)
            times.append(1000 * (time.perf_counter() - start))
            assert data.nbytes > 0
        print('PC only, 720p to 1080p JPEG median/p95 ms', np.percentile(times[5:], [50, 95]))
