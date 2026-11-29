package com.medepic.waypointalert
import org.junit.Test
import org.junit.Assert.*
class AlertEngineTest {
    @Test fun alertOnlyOnceWithin50m() {
        val e = AlertEngine()
        val p = Waypoint("1", "Fuente", 1000.0)
        assertNull(e.next("route", 949.0, listOf(p)))
        val a = e.next("route", 950.0, listOf(p))!!
        assertEquals(50.0, a.remaining, 0.001)
        e.markAlerted(p)
        assertNull(e.next("route", 950.0, listOf(p)))
        assertNotNull(e.next("other", 950.0, listOf(p)))
    }
    @Test fun configurableDistance() {
        val p = Waypoint("1", "Fuente", 1000.0)
        assertNull(AlertEngine().next("r", 699.0, listOf(p), 300))
        assertNotNull(AlertEngine().next("r", 700.0, listOf(p), 300))
        assertNotNull(AlertEngine().next("r", 900.0, listOf(p), 100))
        assertNull(AlertEngine().next("r", 999.0, listOf(p), 0))
        assertNotNull(AlertEngine().next("r", 1000.0, listOf(p), 0))
    }
    @Test fun passedPointIgnored() {
        assertNull(AlertEngine().next("r", 1020.0, listOf(Waypoint("1", "Fuente", 1000.0))))
    }
}
