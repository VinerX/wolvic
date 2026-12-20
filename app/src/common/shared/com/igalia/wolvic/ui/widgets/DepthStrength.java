package com.igalia.wolvic.ui.widgets;

final class DepthStrength {
    static final int SUBTLE = 50;
    static final int STANDARD = 100;
    static final int STRONG = 200;
    static final int STEP = 5;
    static final int MAX_PERCENT = 600;
    static final int MAX_FOREGROUND = 500;
    static final int MAX_PROGRESS = MAX_PERCENT / STEP - 1;
    private static final float STANDARD_SHIFT = .012f;

    private DepthStrength() {}

    static int progress(int percent) {
        return Math.max(0, Math.min(MAX_PROGRESS, Math.round(percent / (float) STEP) - 1));
    }

    static int percent(int progress) {
        return (Math.max(0, Math.min(MAX_PROGRESS, progress)) + 1) * STEP;
    }

    static float shift(int value) {
        int bounded = Math.max(STEP, Math.min(MAX_PERCENT, value));
        return STANDARD_SHIFT * (bounded / (float) STANDARD);
    }
}
