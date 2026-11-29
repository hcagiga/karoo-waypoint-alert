package com.medepic.waypointalert

import kotlin.math.*

data class GeoPoint(val lat: Double, val lng: Double)
data class Projection(val along: Double, val offset: Double)

object RouteGeometry {
    fun decode(encoded: String): List<GeoPoint> {
        var i = 0
        var lat = 0
        var lng = 0
        fun part(): Int {
            var value = 0
            var shift = 0
            while (true) {
                require(i < encoded.length && shift <= 30)
                val b = encoded[i++].code - 63
                require(b in 0..63)
                value = value or ((b and 31) shl shift)
                if (b < 32) break
                shift += 5
            }
            return if (value and 1 != 0) (value shr 1).inv() else value shr 1
        }
        val points = mutableListOf<GeoPoint>()
        while (i < encoded.length) {
            lat += part()
            lng += part()
            points.add(GeoPoint(lat / 1e5, lng / 1e5))
        }
        return points
    }

    fun project(point: GeoPoint, route: List<GeoPoint>): Projection? {
        if (route.size < 2) return null
        val scale = 111195.0
        val lonScale = scale * cos(Math.toRadians(point.lat))
        var cumulative = 0.0
        var best: Projection? = null
        for (i in 1 until route.size) {
            val a = route[i - 1]
            val b = route[i]
            val ax = (a.lng - point.lng) * lonScale
            val ay = (a.lat - point.lat) * scale
            val dx = (b.lng - a.lng) * lonScale
            val dy = (b.lat - a.lat) * scale
            val length = hypot(dx, dy)
            if (length < 0.001) continue
            val t = (-(ax * dx + ay * dy) / (length * length)).coerceIn(0.0, 1.0)
            val offset = hypot(ax + t * dx, ay + t * dy)
            if (best == null || offset < best.offset) best = Projection(cumulative + t * length, offset)
            cumulative += length
        }
        return best
    }
}
