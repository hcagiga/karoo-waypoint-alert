package com.medepic.waypointalert
import org.junit.Test
import org.junit.Assert.*
class RouteGeometryTest {
    @Test fun decodeKnownPolyline() {
        val points = RouteGeometry.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, points.size)
        assertEquals(38.5, points.first().lat, 0.00001)
        assertEquals(-120.2, points.first().lng, 0.00001)
    }
    @Test fun projectOntoLine() {
        val p = RouteGeometry.project(GeoPoint(0.0001, 0.0005), listOf(GeoPoint(0.0, 0.0), GeoPoint(0.0, 0.001)))!!
        assertEquals(55.6, p.along, 0.2)
        assertEquals(11.1, p.offset, 0.2)
    }
}
