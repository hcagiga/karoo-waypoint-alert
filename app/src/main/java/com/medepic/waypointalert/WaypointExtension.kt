package com.medepic.waypointalert

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.extension.KarooExtension
import io.hammerhead.karooext.models.*
import kotlin.math.roundToInt

class WaypointExtension : KarooExtension("waypoint-alert-v2", "0.1.2") {
    private val system by lazy { KarooSystemService(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val engine = AlertEngine()
    private var route: OnNavigationState.NavigationState.NavigatingRoute? = null
    private var recording = false
    private var lastAlert = -5000L
    private val consumers = mutableListOf<String>()

    override fun onCreate() {
        super.onCreate()
        system.connect { }
        consumers += system.addConsumer { event: RideState ->
            handler.post {
                recording = event is RideState.Recording
                if (event is RideState.Idle) engine.reset()
            }
        }
        consumers += system.addConsumer { event: OnNavigationState ->
            handler.post {
                route = event.state as? OnNavigationState.NavigationState.NavigatingRoute
                if (route == null) engine.reset()
            }
        }
        consumers += system.addConsumer<OnStreamState>(
            OnStreamState.StartStreaming(DataType.Type.DISTANCE_TO_DESTINATION)
        ) { event ->
            val values = (event.state as? StreamState.Streaming)?.dataPoint?.values
            handler.post { if (values != null) process(values) }
        }
    }

    private fun process(values: Map<String, Double>) {
        val active = route ?: return
        if (!recording || active.rejoinPolyline != null) return
        if (values[DataType.Field.ON_ROUTE] != 1.0) return
        val remaining = values[DataType.Field.DISTANCE_TO_DESTINATION] ?: return
        if (!remaining.isFinite() || remaining < 0 || remaining > active.routeDistance + 50) return
        val progress = active.routeDistance - remaining
        val key = "${active.name}:${active.routePolyline.hashCode()}:${active.reversed}"
        val points = active.pois.flatMap { poi ->
            poi.distancesAlongRoute.map { distance ->
                Waypoint(poi.id, poi.name?.takeIf { it.isNotBlank() } ?: "Punto de interés", distance)
            }
        }
        if (SystemClock.elapsedRealtime() - lastAlert < 5000) return
        val approach = engine.next(key, progress, points) ?: return
        val detail = if (approach.remaining <= 0) "Has llegado" else "A ${approach.remaining.roundToInt()} m"
        val sent = system.dispatch(InRideAlert(
            id = "waypoint-${approach.waypoint.id}",
            icon = R.drawable.ic_waypoint,
            title = approach.waypoint.name,
            detail = detail,
            autoDismissMs = 5000L,
            backgroundColor = R.color.alert_background,
            textColor = R.color.alert_text
        ))
        if (sent) {
            engine.markAlerted(approach.waypoint)
            lastAlert = SystemClock.elapsedRealtime()
            system.dispatch(PlayBeepPattern(listOf(
                PlayBeepPattern.Tone(1000, 180),
                PlayBeepPattern.Tone(null, 100),
                PlayBeepPattern.Tone(1500, 230)
            )))
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        consumers.forEach { system.removeConsumer(it) }
        system.disconnect()
        super.onDestroy()
    }
}
