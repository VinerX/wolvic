"""Run a deterministic stream check against the local USB server with no headset attached."""
import socket
import time
import numpy as np


def main():
    x = np.arange(392, dtype=np.uint8)[None, :]
    y = np.arange(224, dtype=np.uint8)[:, None]
    pixels = np.full((224, 392, 4), 255, np.uint8)
    pixels[:, :, 0] = x
    pixels[:, :, 1] = y
    pixels[:, :, 2] = x + y
    samples = []
    with socket.create_connection(('127.0.0.1', 49178), timeout=3) as sock:
        sock.sendall(b'W3D1')
        with sock.makefile('rb') as src:
            assert src.read(4) == b'W3D1'
            for i in range(65):
                pixels[55:155, 80:210, :3] = 220 if i % 2 else 30
                start = time.perf_counter()
                sock.sendall(pixels)
                depth = np.frombuffer(src.read(392*224), np.uint8)
                samples.append(1000*(time.perf_counter()-start))
                assert depth.size == 392*224 and np.ptp(depth) > 10
                if i > 0:
                    assert not np.array_equal(depth, previous), 'Depth frozen'
                previous = depth
    print('Local round trip median/p95 ms', np.percentile(samples[5:], [50, 95]))


if __name__ == '__main__':
    main()
