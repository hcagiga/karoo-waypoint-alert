package com.medepic.waypointalert

import kotlin.math.*

fun geoDistance(a: GeoPoint, b: GeoPoint): Double {
    val p = Math.toRadians(a.lat)
    val q = Math.toRadians(b.lat)
    val h = sin((q - p) / 2).pow(2) + cos(p) * cos(q) * sin(Math.toRadians(b.lng - a.lng) / 2).pow(2)
    return 12742000 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/** Keep all candidate segments, not only the geographically closest one. */
class ContinuousRouteTracker {
    private var last: Projection? = null
    fun reset() { last = null }
    fun update(point: GeoPoint, route: List<GeoPoint>, seconds: Double, moved: Double, sdk: Double?): Projection? {
        val options = projections(point, route).filter { it.offset <= 60 }
        val previous = last
        val chosen = if (previous == null) {
            val nearest = options.minOfOrNull { it.offset } ?: return null
            val plausible = options.filter { it.offset <= nearest + 12 }
            // SDK is a weak initial hint only; never let it move an established position.
            plausible.minByOrNull { it.offset + if (sdk != null && sdk >= 0) min(abs(it.along - sdk), 100.0) * 0.05 else it.along * 0.0001 }
        } else {
            val reach = max(25.0, min(moved * 2 + 20, seconds * 25 + 25))
            options.filter { it.along >= previous.along - reach && it.along <= previous.along + reach }
                .minByOrNull { it.offset + abs(it.along - previous.along) * 0.30 }
        }
        if (chosen != null) last = chosen
        return chosen
    }

    companion object {
        fun projections(point: GeoPoint, route: List<GeoPoint>): List<Projection> {
            val result = mutableListOf<Projection>()
            val scale = 111195.0
            val lonScale = scale * cos(Math.toRadians(point.lat))
            var cumulative = 0.0
            for (i in 1 until route.size) {
                val a = route[i - 1]; val b = route[i]
                val ax = (a.lng - point.lng) * lonScale
                val ay = (a.lat - point.lat) * scale
                val dx = (b.lng - a.lng) * lonScale
                val dy = (b.lat - a.lat) * scale
                val localLength = hypot(dx, dy)
                val length = geoDistance(a, b)
                if (localLength < 0.001) continue
                val t = (-(ax * dx + ay * dy) / (localLength * localLength)).coerceIn(0.0, 1.0)
                val offset = hypot(ax + t * dx, ay + t * dy)
                if (offset <= 60.0) result.add(Projection(cumulative + t * length, offset))
                cumulative += length
            }
            return result
        }
    }
}

data class PhysicalWaypoint(val id: String, val key: String, val name: String, val geo: GeoPoint, val along: List<Double>)
data class PhysicalApproach(val point: PhysicalWaypoint, val direct: Double, val along: Double?, val distance: Double, val source: String)

class PhysicalAlertEngine {
    private val alerted = mutableSetOf<String>()
    fun reset() = alerted.clear()
    fun restore(keys: Set<String>) { alerted.addAll(keys) }
    fun snapshot(): Set<String> = alerted.toSet()
    private fun seen(p: PhysicalWaypoint) = p.key in alerted || "id:${p.id}" in alerted
    fun mark(p: PhysicalWaypoint) { alerted.add(p.key); alerted.add("id:${p.id}") }

    private fun measures(points: List<PhysicalWaypoint>, gps: GeoPoint, progress: Double?): List<PhysicalApproach> =
        points.filterNot { seen(it) }.map { p ->
            val direct = geoDistance(gps, p.geo)
            val along = progress?.let { v -> p.along.map { it - v }.filter { it >= -15 }.minByOrNull { abs(it) } }
            PhysicalApproach(p, direct, along, along?.coerceAtLeast(0.0) ?: direct, "ruta")
        }
    fun closest(points: List<PhysicalWaypoint>, gps: GeoPoint, progress: Double?, threshold: Int): PhysicalApproach? =
        measures(points, gps, progress).minByOrNull { it.direct }

    fun next(points: List<PhysicalWaypoint>, gps: GeoPoint, progress: Double?, threshold: Int): PhysicalApproach? {
        return measures(points, gps, progress).mapNotNull { a ->
            when {
                // Arrival fallback is deliberately small: parallel paths can otherwise cause early alerts.
                a.direct <= 12 -> a.copy(distance = a.direct, source = "GPS llegada")
                threshold == 0 -> null
                a.along != null && a.along in 0.0..threshold.toDouble() && a.direct <= threshold + 15 ->
                    a.copy(distance = max(a.direct, a.along), source = "ruta + GPS").takeIf { it.distance <= threshold }
                else -> null
            }
        }.minByOrNull { it.distance }
    }
}
