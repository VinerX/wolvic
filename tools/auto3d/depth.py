"""Local Depth Anything V2 inference. No dynamic model code or network access."""
from pathlib import Path
import hashlib
import time

import cv2
import numpy as np
import torch
from transformers import DepthAnythingForDepthEstimation

ROOT = Path(__file__).resolve().parents[2]
MODEL = Path(__file__).resolve().parent / 'model'
HASH = '3152477ce0d8d6978d76b995120de97cb5b928701fd0f817769f59e249a16b70'


class Depth:
    def __init__(self, base=False):
        folder = MODEL / 'base' if base else MODEL
        if base and hashlib.sha256((folder / 'config.json').read_bytes()).hexdigest() != (
                '1f616484953fbbddcc14da69ab81ef834fd58c11be04fa2f2eecf5696b2f7389'):
            raise ValueError("Unexpected Base configuration")
        expected = '9996d15c334d264cfcc29f4318d7d3789a006ecc444782c2fb82f7eaa1acb8bf' if base else HASH
        if hashlib.sha256((folder / 'model.safetensors').read_bytes()).hexdigest() != expected:
            raise ValueError("Unexpected depth model weights")
        self.model = DepthAnythingForDepthEstimation.from_pretrained(
            folder, local_files_only=True, use_safetensors=True, dtype=torch.float16
        ).to('cuda').eval()
        self.graph = None
        self.mean = torch.tensor([.485, .456, .406], device='cuda', dtype=torch.float16)
        self.std = torch.tensor([.229, .224, .225], device='cuda', dtype=torch.float16)

    @torch.inference_mode()
    def predict(self, rgb):
        if self.graph is None or self.input.shape != rgb.shape:
            self.graph = None
            self.input = torch.empty(rgb.shape, dtype=torch.uint8, device='cuda')
            self.input.copy_(torch.from_numpy(rgb))
            stream = torch.cuda.Stream()
            stream.wait_stream(torch.cuda.current_stream())
            with torch.cuda.stream(stream):
                for _ in range(4):
                    self.forward()
            torch.cuda.current_stream().wait_stream(stream)
            self.graph = torch.cuda.CUDAGraph()
            with torch.cuda.graph(self.graph, stream=stream):
                self.output = self.forward()
        self.input.copy_(torch.from_numpy(rgb))
        self.graph.replay()
        return self.output.cpu().numpy()

    def forward(self):
        x = self.input.half()
        x = ((x / 255 - self.mean) / self.std).permute(2, 0, 1).unsqueeze(0)
        raw = self.model(pixel_values=x).predicted_depth[0].float()
        return raw


def benchmark():
    print(torch.cuda.get_device_name(), flush=True)
    net = Depth()
    video = cv2.VideoCapture(str(ROOT / 'build/quest-review/marker.mp4'))
    frames = []
    for _ in range(120):
        ok, bgr = video.read()
        if not ok:
            raise ValueError('Missing benchmark clip')
        frames.append(cv2.resize(cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB), (518, 291)))
    video.release()
    for size in [(518, 294), (392, 224), (294, 168)]:
        durations = []
        torch.cuda.reset_peak_memory_stats()
        for i, frame in enumerate(frames):
            t = time.perf_counter()
            result = net.predict(cv2.resize(frame, size))
            if i >= 20:
                durations.append(1000 * (time.perf_counter()-t))
            assert np.isfinite(result).all() and np.ptp(result) > 0
        print(size, "median/p95 ms", np.percentile(durations,[50,95]), "fps", 1000/np.mean(durations),
              "peak allocated MiB",torch.cuda.max_memory_allocated()//2**20,flush=True)


if __name__ == '__main__':
    benchmark()
