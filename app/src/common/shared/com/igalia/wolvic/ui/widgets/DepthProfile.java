package com.igalia.wolvic.ui.widgets;

final class DepthProfile {
    static final int EDGES = 1, STABILIZE = 2, BASE = 4;
    static final int[] WIDTHS = {392, 518, 686, 896};
    private static final int[] HEIGHTS = {224, 294, 392, 504};
    final int index, width, height, flags, quality;

    DepthProfile(int index, int flags, int quality) {
        this.index = index;
        width = WIDTHS[index];
        height = HEIGHTS[index];
        this.flags = flags;
        this.quality = quality;
    }

    static float convergence(int pop) {
        return .5f - Math.max(-100, Math.min(100, pop)) * .004f;
    }
}
