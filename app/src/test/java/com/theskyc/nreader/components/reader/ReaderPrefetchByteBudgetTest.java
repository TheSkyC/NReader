package com.theskyc.nreader.components.reader;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class ReaderPrefetchByteBudgetTest {
    @Test public void concurrentReservationsRespectLimitAndReturnUnusedBytes() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(10);
        assertEquals(6, budget.reserveBytes(6));
        assertEquals(4, budget.reserveBytes(6));
        assertEquals(0, budget.reserveBytes(1));
        budget.finishRead(4, 2);
        assertEquals(2, budget.reserveBytes(6));
        budget.setLimit(5);
        assertEquals(0, budget.reserveBytes(1));
        budget.finishRead(6, 1);
        budget.finishRead(2, 0);
        assertEquals(3, budget.consumedBytes());
        assertEquals(2, budget.reserveBytes(3));
        budget.finishRead(2, 0);
        budget.close();
    }

    @Test public void consumedBytesAccumulateAcrossLimitChangesAndCloseTheSession() {
        ReaderPrefetchByteBudget budget = new ReaderPrefetchByteBudget(16);
        String token = budget.token();
        assertSame(budget, ReaderPrefetchByteBudget.find(token));
        assertEquals(16, budget.remainingBytes());

        budget.recordConsumed(6);
        budget.setLimit(8);
        assertEquals(2, budget.remainingBytes());
        budget.setLimit(32);
        assertEquals(26, budget.remainingBytes());
        assertEquals(6, budget.consumedBytes());

        budget.close();
        assertEquals(0, budget.remainingBytes());
        assertNull(ReaderPrefetchByteBudget.find(token));
    }
}
