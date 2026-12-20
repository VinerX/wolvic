import unittest

import numpy as np
from refine import Refiner, guided


class RefinementTests(unittest.TestCase):
    def setUp(self):
        self.depth = np.zeros((56, 112), np.float32)
        self.depth[:, 56:] = 1
        self.gray = (self.depth * 255).astype(np.uint8)
        self.rgb = np.repeat(self.gray[:, :, None], 3, axis=2)

    def test_guided_preserves_boundary(self):
        result = guided(self.gray, self.depth)
        self.assertLess(result[:, 55].max(), .02)
        self.assertGreater(result[:, 56].min(), .98)

    def test_still_region_stabilizes_and_motion_rejects_history(self):
        ref = Refiner(True, True)
        ref.encode(self.depth, self.rgb)
        changed = self.depth.copy()
        changed[10:30, 10:30] = .05
        changed[10:30, 32:52] = .05
        rgb = self.rgb.copy()
        rgb[10:30, 32:52] = 100
        out = ref.encode(changed, rgb)
        self.assertLess(out[20, 20], out[20, 42])
        self.assertEqual(out[20, 42], 12)

    def test_cut_forgets_both_range_and_history(self):
        ref = Refiner(True, True)
        ref.encode(self.depth, self.rgb)
        new = 1 - self.depth
        rgb = 255 - self.rgb
        np.testing.assert_array_equal(ref.encode(new, rgb), Refiner(True, True).encode(new, rgb))

    def test_flat_input_is_finite_and_stable(self):
        ref = Refiner(False, True)
        for _ in range(2):
            self.assertFalse(ref.encode(np.ones_like(self.depth), self.rgb).any())


if __name__ == '__main__':
    unittest.main()
