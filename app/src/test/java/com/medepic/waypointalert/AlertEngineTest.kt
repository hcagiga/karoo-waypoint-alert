package com.medepic.waypointalert
import org.junit.Test
import org.junit.Assert.*
class AlertEngineTest {
    @Test fun alertOnlyOnceWithin100m() {
        val e = AlertEngine()
        val p = Waypoint("1", "Fuente", 1000.0)
        assertNull(e.next("route", 899.0, listOf(p)))
        val a = e.next("route", 900.0, listOf(p))!!
        assertEquals(100.0, a.remaining, 0.001)
        e.markAlerted(p)
        assertNull(e.next("route", 950.0, listOf(p)))
        assertNotNull(e.next("other", 950.0, listOf(p)))
    }
    @Test fun passedPointIgnored() {
        assertNull(AlertEngine().next("r", 1020.0, listOf(Waypoint("1", "Fuente", 1000.0))))
    }
}
