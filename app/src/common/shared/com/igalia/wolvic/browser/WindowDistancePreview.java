package com.igalia.wolvic.browser;

public final class WindowDistancePreview {
    private final float value;
    private final long deadline;

    public WindowDistancePreview(float value, long now, long duration) {
        this.value = value;
        deadline = now + duration;
    }

    public float value() {
        return value;
    }

    public boolean canConfirm(long now) {
        return now < deadline;
    }
}
