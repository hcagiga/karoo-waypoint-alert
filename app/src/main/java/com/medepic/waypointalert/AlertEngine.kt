package com.medepic.waypointalert

data class Waypoint(val id: String, val name: String, val position: Double)
data class Approach(val waypoint: Waypoint, val remaining: Double)

/** Pure route-distance logic; independent of Android and Karoo. */
class AlertEngine {
    private val alerted = mutableSetOf<String>()
    private var routeKey: String? = null
    fun reset() { alerted.clear(); routeKey = null }
    fun next(key: String, progress: Double, points: List<Waypoint>, threshold: Int = 50): Approach? {
        if (routeKey != key) { reset(); routeKey = key }
        if (!progress.isFinite()) return null
        return points.asSequence()
            .filter { it.id !in alerted && it.position.isFinite() }
            .map { Approach(it, it.position - progress) }
            .filter { it.remaining in -15.0..threshold.toDouble() }
            .sortedBy { kotlin.math.abs(it.remaining) }
            .firstOrNull()
    }
    fun markAlerted(point: Waypoint) { alerted.add(point.id) }
}
