"""Offline tiled enhancement and local benchmark. Only local, pinned weights."""
import hashlib
from pathlib import Path

import numpy as np
import cv2
import torch


class Upscaler:
    def __init__(self, path):
        import spandrel
        expected = {
            'realesr-animevideov3.pth': 'b8a8376811077954d82ca3fcf476f1ac3da3e8a68a4f4d71363008000a18b75d',
            'RealESRGAN_x2plus.pth': '49fafd45f8fd7aa8d31ab2a22d14d91b536c34494a5cfe31eb5d89c2fa266abb',
        }
        if not path or hashlib.sha256(Path(path).read_bytes()).hexdigest() != expected.get(Path(path).name):
            raise ValueError('Missing or unexpected local upscaler')
        state = torch.load(path, map_location='cpu', weights_only=True)
        self.model = spandrel.ModelLoader().load_from_state_dict(state).eval().cuda().half()
        self.model.model.to(memory_format=torch.channels_last)

    @torch.inference_mode()
    def enhance(self, rgb, size):
        # Overlap tiles to avoid hard cut lines and bound GPU memory at high resolutions.
        height, width = rgb.shape[:2]
        out_w, out_h = size
        result = np.empty((out_h, out_w, 3), np.uint8)
        tile, margin = 512, 32
        for y in range(0, height, tile):
            for x in range(0, width, tile):
                top, left = max(0, y - margin), max(0, x - margin)
                bottom, right = min(height, y + tile), min(width, x + tile)
                patch = rgb[top:bottom + margin, left:right + margin]
                data = torch.from_numpy(patch).to(device='cuda', dtype=torch.float16) / 255
                pred = self.model(data.permute(2, 0, 1).unsqueeze(0))
                s = self.model.scale
                pred = pred[:, :, (y-top)*s:(bottom-top)*s, (x-left)*s:(right-left)*s]
                a, b = round(y*out_h/height), round(bottom*out_h/height)
                c, d = round(x*out_w/width), round(right*out_w/width)
                if a == b or c == d:
                    continue
                resized = torch.nn.functional.interpolate(pred, size=(b-a, d-c), mode='area')
                result[a:b, c:d] = resized[0].permute(1, 2, 0).mul(255).clamp(0, 255).byte().cpu().numpy()
        return result

    @torch.inference_mode()
    def jpeg(self, rgb):
        x = torch.from_numpy(rgb).to(device='cuda', dtype=torch.float16) / 255
        y = self.model(x.permute(2, 0, 1).unsqueeze(0))
        out = torch.nn.functional.interpolate(y, size=(1080, 1920), mode='area')
        pixels = out[0].permute(1, 2, 0).mul(255).clamp(0, 255).byte().cpu().numpy()
        ok, data = cv2.imencode('.jpg', cv2.cvtColor(pixels, cv2.COLOR_RGB2BGR),
                                [cv2.IMWRITE_JPEG_QUALITY, 94])
        if not ok:
            raise ValueError('JPEG encoding failed')
        return data
