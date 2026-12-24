package com.transiva.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class SmartRideDisplayPolicyTest {
    @Test public void longLandmarkStreetLocalityIsShortenedForDisplay(){
        assertEquals("Dekat Narasa parimo, Sumber Sari",SmartRideDisplayPolicy.address("Dekat Narasa parimo, Jalan Trans Sulawesi, Sumber Sari"));
        assertEquals("Dekat Aneka Soppeng, Dolago",SmartRideDisplayPolicy.address("Dekat Aneka Soppeng, Jl. Trans Sulawesi, Dolago"));
    }
    @Test public void shortAndPlainAddressesRemain(){
        assertEquals("Masari, Parigi Selatan",SmartRideDisplayPolicy.address("Masari, Parigi Selatan"));
        assertEquals("Dolago",SmartRideDisplayPolicy.address("Dolago"));
        assertEquals("",SmartRideDisplayPolicy.address(null));
    }
    @Test public void plusCodeUsesReadablePlace(){
        assertEquals("Toboli",SmartRideDisplayPolicy.address("6QX4+X2, Toboli, Parigi Moutong"));
    }
    @Test public void overlappingAndSeparatedMarkers(){
        assertTrue(SmartRideDisplayPolicy.overlaps(100,100,100,100,1));
        assertTrue(SmartRideDisplayPolicy.overlaps(101,76,100,100,1));
        assertFalse(SmartRideDisplayPolicy.overlaps(140,100,100,100,1));
        assertFalse(SmartRideDisplayPolicy.overlaps(100,130,100,100,1));
        assertTrue(SmartRideDisplayPolicy.overlaps(140,100,100,100,2));
    }
}
