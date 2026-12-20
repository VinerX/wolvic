"""Optional slow 720p to 1080p neural path. Only local, pinned weights."""
import hashlib
from pathlib import Path

import cv2
import torch


class Upscaler:
    def __init__(self, path):
        import spandrel
        if not path or hashlib.sha256(Path(path).read_bytes()).hexdigest() != (
                'b8a8376811077954d82ca3fcf476f1ac3da3e8a68a4f4d71363008000a18b75d'):
            raise ValueError('Set WOLVIC_UPSCALER to the verified realesr-animevideov3.pth')
        state = torch.load(path, map_location='cpu', weights_only=True)
        self.model = spandrel.ModelLoader().load_from_state_dict(state).eval().cuda().half()
        self.model.model.to(memory_format=torch.channels_last)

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
