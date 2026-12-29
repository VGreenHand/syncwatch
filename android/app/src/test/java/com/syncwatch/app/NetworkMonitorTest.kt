package com.syncwatch.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkMonitorTest {

    @Test
    fun describeTransportsCoversAllCombinations() {
        assertEquals("none", describeTransports(false, false, false, false, false))
        assertEquals("wifi", describeTransports(true, false, false, false, true))
        assertEquals("cellular", describeTransports(false, true, false, false, true))
        assertEquals("ethernet", describeTransports(false, false, true, false, true))
        assertEquals("vpn+wifi", describeTransports(true, false, false, true, true))
        assertEquals("vpn+cellular", describeTransports(false, true, false, true, true))
        assertEquals("vpn", describeTransports(false, false, false, true, true))
        assertEquals("other", describeTransports(false, false, false, false, true))
    }

    @Test
    fun stateTrackerDeduplicatesAndEmitsTransitions() {
        val tracker = NetworkStateTracker()
        assertEquals("init=wifi", tracker.onState("wifi"))
        assertNull(tracker.onState("wifi"))
        assertEquals("wifi -> cellular", tracker.onState("cellular"))
        assertNull(tracker.onState("cellular"))
        assertEquals("cellular -> none", tracker.onState("none"))
        assertEquals("none -> wifi", tracker.onState("wifi"))
    }
}
