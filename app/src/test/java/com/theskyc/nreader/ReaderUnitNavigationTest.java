package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ReaderUnitNavigationTest {
    @Test
    public void movesToPreviousAndNextUnitsWithinDirectoryBounds() {
        assertEquals(0, ReaderActivity.adjacentUnitIndex(1, 3, -1));
        assertEquals(2, ReaderActivity.adjacentUnitIndex(1, 3, 1));
        assertEquals(-1, ReaderActivity.adjacentUnitIndex(0, 3, -1));
        assertEquals(-1, ReaderActivity.adjacentUnitIndex(2, 3, 1));
    }
}
