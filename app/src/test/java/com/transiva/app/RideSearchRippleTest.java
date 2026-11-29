package com.transiva.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class RideSearchRippleTest {
    @Test public void waitsTwoSecondsThenStartsOnePulsePerSecondThreeTimes() {
        for (int cycle = 0; cycle < 3; cycle++) {
            long offset = cycle * 5000L;
            for (int ms = 0; ms < 2000; ms++) {
                assertEquals(-1, RideSearchDroneView.rippleAge(offset + ms));
            }
            for (int pulse = 0; pulse < 3; pulse++) {
                long start = offset + 2000L + pulse * 1000L;
                assertEquals(0, RideSearchDroneView.rippleAge(start));
                assertEquals(500, RideSearchDroneView.rippleAge(start + 500));
                assertEquals(999, RideSearchDroneView.rippleAge(start + 999));
            }
        }
    }
}
