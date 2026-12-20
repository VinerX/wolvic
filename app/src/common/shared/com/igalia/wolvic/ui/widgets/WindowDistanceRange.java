package com.igalia.wolvic.ui.widgets;

public final class WindowDistanceRange {
    public final float near, far;
    private final float grabNear, grabFar;

    WindowDistanceRange(float near, float far, float grabNear, float grabFar) {
        this.near = near;
        this.far = far;
        this.grabNear = grabNear;
        this.grabFar = grabFar;
    }

    public float meters(float value) {
        return near + value * (far - near);
    }

    public float parse(String input) {
        float distance = Float.parseFloat(input.trim().replace(',', '.'));
        if (!(distance >= near && distance <= far)) throw new NumberFormatException(input);
        return (distance - near) / (far - near);
    }

    public float move(float value, float deltaMeters) {
        // A manual setting beyond the grab limits can move back without snapping.
        float current = meters(value);
        float min = Math.min(grabNear, current);
        float max = Math.max(grabFar, current);
        float next = Math.max(min, Math.min(max, current + deltaMeters));
        return next == current ? value : (next - near) / (far - near);
    }
}
