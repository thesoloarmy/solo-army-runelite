package com.soloarmy.bingo;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;

/** Request coordination only; no HTTP calls or RuneLite client required. */
public class ManualRefreshTest
{
    @Test
    public void manualClickWaitsForAnyOlderRequestToFinish()
    {
        AtomicBoolean pending = new AtomicBoolean(true);
        assertFalse(RequestSafety.consumeManualRefresh(pending, true, false, false));
        assertFalse(RequestSafety.consumeManualRefresh(pending, false, true, false));
        assertFalse(RequestSafety.consumeManualRefresh(pending, false, false, true));
        assertTrue(pending.get());
        assertTrue(RequestSafety.consumeManualRefresh(pending, false, false, false));
        assertFalse(pending.get());
    }

    @Test
    public void repeatedClicksCoalesceIntoOneFollowup()
    {
        AtomicBoolean pending = new AtomicBoolean(false);
        pending.set(true);
        pending.set(true);
        pending.set(true);
        assertFalse(RequestSafety.consumeManualRefresh(pending, true, true, false));
        assertTrue(RequestSafety.consumeManualRefresh(pending, false, false, false));
        assertFalse(RequestSafety.consumeManualRefresh(pending, false, false, false));
    }

    @Test
    public void clearedPendingRefreshDoesNotRunAfterLogout()
    {
        AtomicBoolean pending = new AtomicBoolean(true);
        pending.set(false);
        assertFalse(RequestSafety.consumeManualRefresh(pending, false, false, false));
    }
}
