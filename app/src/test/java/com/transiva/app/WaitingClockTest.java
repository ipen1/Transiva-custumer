package com.transiva.app;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class WaitingClockTest {
    @Test public void freeCountdownFlipsAtDeadline() {
        assertEquals("Gratis  00:01", WaitingClock.text(299, 300));
        assertEquals("Berbayar  00:00", WaitingClock.text(300, 300));
        assertEquals("Berbayar  00:01", WaitingClock.text(301, 300));
        assertEquals("Berbayar  00:00", WaitingClock.text(0, 0));
    }

    @Test public void wrongDeviceClockFallsBackToServer() {
        assertEquals(1_002_250, WaitingClock.referenceMillis(1_002_250, 1_000));
        assertEquals(1_000_000, WaitingClock.referenceMillis(1_060_000, 1_000));
        assertEquals(1_000_000, WaitingClock.referenceMillis(940_000, 1_000));
    }
}
