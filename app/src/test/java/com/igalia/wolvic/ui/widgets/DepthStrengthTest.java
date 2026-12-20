package com.igalia.wolvic.ui.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class DepthStrengthTest {
    @Test public void presetsPreserveOldDisparities() {
        assertEquals(.006f, DepthStrength.shift(DepthStrength.SUBTLE), 1e-7f);
        assertEquals(.012f, DepthStrength.shift(DepthStrength.STANDARD), 1e-7f);
        assertEquals(.024f, DepthStrength.shift(DepthStrength.STRONG), 1e-7f);
    }

    @Test public void everySliderPositionRoundTripsAndIncreasesShift() {
        float previous = 0;
        for (int i = 0; i <= DepthStrength.MAX_PROGRESS; ++i) {
            int value = DepthStrength.percent(i);
            assertEquals(i, DepthStrength.progress(value));
            assertEquals((i + 1) * 5, value);
            assertTrue(DepthStrength.shift(value) > previous);
            previous = DepthStrength.shift(value);
        }
        assertEquals(.072f, previous, 1e-7f);
    }

    @Test public void invalidPreferencesStayWithinSliderBounds() {
        assertEquals(5, DepthStrength.percent(DepthStrength.progress(-500)));
        assertEquals(600, DepthStrength.percent(DepthStrength.progress(999)));
    }
}
