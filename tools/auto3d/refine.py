"""Per-stream normalization, luminance-guided refinement and motion-gated history."""
import cv2
import numpy as np


def guided(gray, depth):
    def mean(x):
        return cv2.boxFilter(x, -1, (5, 5))

    guide = gray.astype(np.float32) / 255
    g, d = mean(guide), mean(depth)
    a = (mean(guide * depth) - g * d) / (mean(guide * guide) - g * g + .002)
    return mean(a) * guide + mean(d - a * g)


class Refiner:
    def __init__(self, edges, stabilize):
        self.edges, self.stabilize = edges, stabilize
        self.bounds = self.history = self.gray = None

    def encode(self, depth, rgb):
        gray = cv2.cvtColor(rgb, cv2.COLOR_RGB2GRAY)
        limits = np.percentile(depth[::4, ::4], [3, 97]).astype(np.float32)
        cut = (self.bounds is None or np.max(abs(limits-self.bounds)) > np.ptp(limits)*.6
               or cv2.mean(cv2.absdiff(gray, self.gray))[0] > 45)
        if cut:
            self.bounds = limits
        else:
            self.bounds += .15 * (limits - self.bounds)
        low, high = self.bounds
        z = np.clip((depth - low) / max(high - low, .001), 0, 1)
        if self.edges:
            z = guided(gray, z)
        else:
            z = cv2.GaussianBlur(z, (5, 5), 1.1)
        if self.stabilize and not cut:
            # Reject moving boundaries and large depth changes instead of trailing them.
            change = cv2.dilate(cv2.absdiff(gray, self.gray), None)
            weight = np.maximum(0, 1 - change.astype(np.float32) / 32)
            weight *= np.maximum(0, 1 - np.abs(z - self.history) / .12)
            z += .65 * weight * (self.history - z)
        self.gray, self.history = gray, z
        return np.clip(z * 255, 0, 255).astype(np.uint8)
