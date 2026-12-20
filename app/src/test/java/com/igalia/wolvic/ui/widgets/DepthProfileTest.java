package com.igalia.wolvic.ui.widgets;

import org.junit.Test;
import static org.junit.Assert.*;

public class DepthProfileTest {
    @Test public void neutralPlaneMatchesOriginalAndPositivePopAdvancesScene() {
        assertEquals(.5f, DepthProfile.convergence(0), .00001f);
        assertEquals(.1f, DepthProfile.convergence(110), .00001f);
        assertEquals(.9f, DepthProfile.convergence(-110), .00001f);
        for (int p = -100; p < 100; ++p) {
            assertTrue(DepthProfile.convergence(p + 1) < DepthProfile.convergence(p));
        }
    }

    @Test public void wireProfilesMatchDepthModelPatchGrid() {
        int[][] dimensions = {{392,224}, {518,294}, {686,392}, {896,504}};
        assertEquals(dimensions.length, DepthProfile.WIDTHS.length);
        for (int i = 0; i < dimensions.length; i++) {
            DepthProfile profile = new DepthProfile(i,
                    DepthProfile.EDGES | DepthProfile.STABILIZE | DepthProfile.BASE, 2);
            assertEquals(7, profile.flags);
            assertEquals(dimensions[i][0], profile.width);
            assertEquals(dimensions[i][1], profile.height);
            assertEquals(0, profile.width % 14);
            assertEquals(0, profile.height % 14);
        }
    }
}
