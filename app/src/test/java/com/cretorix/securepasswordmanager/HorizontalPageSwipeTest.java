package com.cretorix.securepasswordmanager;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class HorizontalPageSwipeTest {
    @Test
    public void requiresPredominantlyHorizontalMovementOfMinimumDistance() {
        assertEquals(-1, HorizontalPageSwipe.direction(-48, 0, 48));
        assertEquals(1, HorizontalPageSwipe.direction(90, 20, 48));
        assertEquals(0, HorizontalPageSwipe.direction(47, 0, 48));
        assertEquals(0, HorizontalPageSwipe.direction(60, 40, 48));
        assertEquals(0, HorizontalPageSwipe.direction(-30, 100, 48));
    }
}
