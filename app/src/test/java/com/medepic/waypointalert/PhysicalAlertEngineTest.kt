package com.medepic.waypointalert
import org.junit.Test
import org.junit.Assert.*
class PhysicalAlertEngineTest {
    private val p = PhysicalWaypoint("a", "alejandra", "Alejandra", GeoPoint(0.0,0.0), listOf(287.0,1235.0))
    @Test fun noDuplicateAfterProgressJump() {
        val e = PhysicalAlertEngine()
        val gps = GeoPoint(0.0,0.00025)
        assertNotNull(e.next(listOf(p),gps,245.0,50))
        e.mark(p)
        assertNull(e.next(listOf(p),gps,1203.0,50))
        assertNull(e.next(listOf(p.copy(id="other")),gps,245.0,50))
        val restored = PhysicalAlertEngine()
        restored.restore(e.snapshot())
        assertNull(restored.next(listOf(p),gps,245.0,50))
    }
    @Test fun sendaArrivalDespiteWrongRouteDistance() {
        val s = p.copy(id="s",key="senda",name="Senda",along=listOf(547.0))
        assertEquals("GPS llegada",PhysicalAlertEngine().next(listOf(s),GeoPoint(0.0,0.00003),494.0,50)!!.source)
    }
    @Test fun nearbyParallelPathDoesNotAlertAt50m() {
        assertNull(PhysicalAlertEngine().next(listOf(p),GeoPoint(0.0,0.00025),800.0,50))
    }
    @Test fun zeroDistanceRequiresArrival() {
        assertNull(PhysicalAlertEngine().next(listOf(p),GeoPoint(0.0,0.00025),287.0,0))
        assertNotNull(PhysicalAlertEngine().next(listOf(p),GeoPoint(0.0,0.00003),200.0,0))
    }
    @Test fun rejectsJumpOnOutAndBack() {
        val line = listOf(GeoPoint(0.0,0.0),GeoPoint(0.0,0.01),GeoPoint(0.0,0.0))
        val t = ContinuousRouteTracker()
        val first = t.update(GeoPoint(0.0,0.002),line,0.0,0.0,222.0)!!
        val second = t.update(GeoPoint(0.0,0.00205),line,5.0,5.0,2000.0)!!
        assertTrue(second.along < 300)
        assertTrue(kotlin.math.abs(second.along-first.along)<25)
    }
}
