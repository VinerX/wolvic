package com.igalia.wolvic.ui.widgets;

import com.igalia.wolvic.browser.WindowDistancePreview;
import org.junit.Test;
import static org.junit.Assert.*;

public class WindowDistanceTest {
    private final WindowDistanceRange range = new WindowDistanceRange(0.2f, 40f, 1f, 17f);

    @Test public void acceptsDecimalSeparatorsAndEndpoints() {
        assertEquals(0f, range.parse("0,2"), 0f);
        assertEquals(1f, range.parse("40"), 0f);
        assertEquals(4.2f, range.meters(range.parse("4.2")), 0.00001f);
    }

    @Test public void rejectsUnsafeInput() {
        for (String value : new String[]{"", "0", "-1", "40.01", "NaN", "Infinity", "1.2.3"}) {
            assertThrows(NumberFormatException.class, () -> range.parse(value));
        }
    }

    @Test public void manualDistanceDoesNotSnap() {
        assertEquals(24.5f, range.meters(range.move(range.parse("25"), -0.5f)), 0.00001f);
        assertEquals(0.4f, range.meters(range.move(range.parse("0.3"), 0.1f)), 0.00001f);
    }

    @Test public void controllerStopsAtGrabLimits() {
        assertEquals(1f, range.meters(range.move(range.parse("4"), -50f)), 0.00001f);
        assertEquals(17f, range.meters(range.move(range.parse("4"), 50f)), 0.00001f);
    }

    @Test public void delayedConfirmationCannotSave() {
        WindowDistancePreview preview = new WindowDistancePreview(0.8f, 1234, 10000);
        assertTrue(preview.canConfirm(11233));
        assertFalse(preview.canConfirm(11234));
        assertFalse(preview.canConfirm(18000));
    }
}
