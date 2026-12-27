package com.transiva.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class CustomerVisualPerformanceV90Test {
    private static final long MB=1024L*1024L;
    @Test public void imeAndSystemBarsAreNotAddedTwice() {
        assertEquals(240, CustomerVisualPerformanceV90.bottomInset(false,false,31,240));
        assertEquals(31, CustomerVisualPerformanceV90.bottomInset(false,false,31,0));
        assertEquals(0, CustomerVisualPerformanceV90.bottomInset(true,false,31,240));
    }
    @Test public void floatingMapOwnsItsBarPadding() {
        assertEquals(0, CustomerVisualPerformanceV90.bottomInset(false,true,31,0));
        assertEquals(240, CustomerVisualPerformanceV90.bottomInset(false,true,31,240));
    }
    @Test public void imageBudgetsAreBoundedAndBucketed() {
        assertEquals(256, CustomerVisualPerformanceV90.imageEdge(141,190,true,256*MB));
        assertEquals(512, CustomerVisualPerformanceV90.imageEdge(400,300,true,256*MB));
        assertEquals(512, CustomerVisualPerformanceV90.imageEdge(800,800,true,128*MB));
        assertEquals(1024, CustomerVisualPerformanceV90.imageEdge(0,0,true,256*MB));
        assertEquals(2048, CustomerVisualPerformanceV90.imageEdge(100,100,false,256*MB));
    }
    @Test public void cachePressureDoesNotTouchRouting() {
        assertEquals(2048, CustomerVisualPerformanceV90.cacheKilobytes(16*MB));
        assertEquals(24576, CustomerVisualPerformanceV90.cacheKilobytes(1024*MB));
        assertEquals(4096, CustomerVisualPerformanceV90.retainedCacheKilobytes(8192,false));
        assertEquals(2048, CustomerVisualPerformanceV90.retainedCacheKilobytes(8192,true));
        assertEquals(32, CustomerVisualPerformanceV90.markerCacheLimit(128*MB));
        assertEquals(64, CustomerVisualPerformanceV90.markerCacheLimit(256*MB));
    }
}
