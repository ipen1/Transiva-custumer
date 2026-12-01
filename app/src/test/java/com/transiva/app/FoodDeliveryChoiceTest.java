package com.transiva.app;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FoodDeliveryChoiceTest {
    @Test public void groupedDeliveryUsesTheSupportedStoreRange() {
        assertFalse(FoodDeliveryChoice.supportsGroup(0));
        assertFalse(FoodDeliveryChoice.supportsGroup(1));
        assertTrue(FoodDeliveryChoice.supportsGroup(2));
        assertTrue(FoodDeliveryChoice.supportsGroup(3));
        assertTrue(FoodDeliveryChoice.supportsGroup(4));
        assertFalse(FoodDeliveryChoice.supportsGroup(5));
    }
}
