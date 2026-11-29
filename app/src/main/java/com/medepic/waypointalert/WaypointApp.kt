package com.medepic.waypointalert

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class WaypointApp : Application() {
    lateinit var monitor: WaypointMonitor
        private set
    override fun onCreate() {
        super.onCreate()
        monitor = WaypointMonitor(this)
        monitor.start()
    }
}

class WaypointMonitor(private val context: Context) {
    val prefs = context.getSharedPreferences("waypoint", Context.MODE_PRIVATE)
    private val system = KarooSystemService(context)
    private val handler = Handler(Looper.getMainLooper())
    private val engine = PhysicalAlertEngine()
    private val tracker = ContinuousRouteTracker()
    private var matched: Projection? = null
    private var lastGpsMatchAt = -1L
    private var previousGps: GeoPoint? = null
    private var rideActive = false
    private var route: OnNavigationState.NavigationState.NavigatingRoute? = null
    private var routeKey = ""
    private var geometry = emptyList<GeoPoint>()
    private var globals = emptyList<Symbol.POI>()
    private var points = emptyList<PhysicalWaypoint>()
    private var remaining: Double? = null
    private var onRoute: Double? = null
    private var streamAt = 0L
    private var location: GeoPoint? = null
    private var locationAt = 0L
    private var recording = false
    private var lastAlert = -5000L
    private var lastSample = -5000L
    private var ride = "Sin datos"
    private var nav = "Sin datos"
    private var stream = "Sin datos"
    private var reason = "Iniciando"
    private var next = "—"
    private var progressText = "—"
    private var connection = "Conectando"
    private var started = false
    private var retrying = false

    fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val previous = prefs.getString("log", "") ?: ""
        val lines = ("$time $message\n" + previous).lines().take(100).joinToString("\n")
        prefs.edit().putString("log", lines).apply()
    }

    fun status(): String = "Conexión: $connection\nActividad: $ride\nNavegación: $nav\nRuta: ${route?.name ?: "—"}\nPOI ruta: ${route?.pois?.size ?: 0} · Globales: ${globals.size}\nPuntos utilizables: ${points.size}\nGPS: ${if (location != null) "Recibido" else "Sin datos"}\nDistancia SDK: $stream\nProgreso: $progressText\nPróximo: $next\nEstado: $reason"

    private fun error(label: String, message: String) {
        log("$label error: $message")
        if (!retrying) {
            retrying = true
            handler.postDelayed({
                retrying = false
                try { system.disconnect() } catch (_: Exception) {}
                started = false
                start()
            }, 10000)
        }
    }

    fun start() {
        if (started) return
        started = true
        connection = "Conectando"
        log("Monitor iniciado")
        try {
            system.connect { connected ->
                handler.post {
                    connection = if (connected) "Conectado" else "Desconectado"
                    log("SDK $connection")
                }
            }
            system.addConsumer<RideState>(onError = { msg -> handler.post { error("Actividad", msg) } }) { event ->
                handler.post {
                    ride = event.javaClass.simpleName
                    recording = event is RideState.Recording || (event is RideState.Paused && event.auto)
                    if (event is RideState.Idle) {
                        if (rideActive) {
                            engine.reset()
                            prefs.edit().remove("alerted").apply()
                        }
                        rideActive = false
                        tracker.reset()
                        matched = null
                        previousGps = null
                        lastGpsMatchAt = -1L
                        next = "—"
                    } else if (event is RideState.Recording || event is RideState.Paused) {
                        if (!rideActive) {
                            rideActive = true
                            engine.restore(prefs.getStringSet("alerted", emptySet()) ?: emptySet())
                        }
                    }
                    log("Actividad: $ride")
                    evaluate()
                }
            }
            system.addConsumer<OnNavigationState>(onError = { msg -> handler.post { error("Ruta", msg) } }) { event ->
                handler.post {
                    nav = event.state.javaClass.simpleName
                    val active = event.state as? OnNavigationState.NavigationState.NavigatingRoute
                    val key = active?.let { "${it.name}:${it.routePolyline.hashCode()}:${it.reversed}" } ?: ""
                    if (key != routeKey) {
                        routeKey = key
                        tracker.reset()
                        matched = null
                        previousGps = null
                        lastGpsMatchAt = -1L
                        remaining = null
                        streamAt = 0
                        geometry = try {
                            active?.let { RouteGeometry.decode(it.routePolyline).let { line -> if (it.reversed) line.reversed() else line } } ?: emptyList()
                        } catch (e: Exception) { log("Geometría: ${e.message}"); emptyList() }
                    }
                    route = active
                    rebuild()
                    log("Ruta: $nav · ${active?.name ?: "—"} · POI ${active?.pois?.size ?: 0} · utilizables ${points.size}")
                    evaluate()
                }
            }
            system.addConsumer<OnGlobalPOIs>(onError = { msg -> handler.post { log("POI globales error: $msg") } }) { event ->
                handler.post { globals = event.pois; rebuild(); log("POI globales: ${globals.size} · utilizables ${points.size}"); evaluate() }
            }
            system.addConsumer<OnLocationChanged>(onError = { msg -> handler.post { error("GPS", msg) } }) { event ->
                handler.post {
                    location = GeoPoint(event.lat, event.lng)
                    locationAt = SystemClock.elapsedRealtime()
                    evaluate()
                }
            }
            system.addConsumer<OnStreamState>(
                OnStreamState.StartStreaming(DataType.Type.DISTANCE_TO_DESTINATION),
                onError = { msg -> handler.post { log("Distancia SDK error: $msg"); remaining = null } }
            ) { event ->
                handler.post {
                    val values = (event.state as? StreamState.Streaming)?.dataPoint?.values
                    remaining = values?.get(DataType.Field.DISTANCE_TO_DESTINATION)
                    onRoute = values?.get(DataType.Field.ON_ROUTE)
                    streamAt = SystemClock.elapsedRealtime()
                    stream = "${remaining?.roundToInt() ?: "—"} m · ON_ROUTE=$onRoute"
                    evaluate()
                }
            }
        } catch (e: Exception) { error("Inicio", e.message ?: "desconocido") }
    }

    private fun rebuild() {
        val active = route ?: run { points = emptyList(); return }
        val candidates = mutableListOf<PhysicalWaypoint>()
        fun add(poi: Symbol.POI, local: Boolean) {
            val position = GeoPoint(poi.lat, poi.lng)
            if (!position.lat.isFinite() || !position.lng.isFinite()) return
            val name = poi.name?.takeIf { it.isNotBlank() } ?: "Punto de interés"
            val projections = ContinuousRouteTracker.projections(position, geometry)
            val nearby = projections.filter { it.offset <= 60.0 }
            if (!local && nearby.isEmpty()) return
            val offsets = nearby.sortedBy { it.offset }.fold(mutableListOf<Double>()) { acc, p ->
                if (acc.none { kotlin.math.abs(it - p.along) < 30 }) acc.add(p.along)
                acc
            }
            val key = "${name.trim().lowercase(Locale.ROOT)}:${(position.lat * 100000).roundToInt()}:${(position.lng * 100000).roundToInt()}"
            val existing = candidates.indexOfFirst { it.id == poi.id || (it.name.equals(name, true) && geoDistance(it.geo, position) <= 12) }
            if (existing < 0) candidates.add(PhysicalWaypoint(poi.id, key, name, position, offsets.sorted()))
        }
        active.pois.forEach { add(it, true) }
        globals.forEach { add(it, false) }
        points = candidates
        log("POI físicos: ${points.size} · " + points.joinToString { "${it.name} [${it.along.size} tramos]" })
    }

    private fun evaluate() {
        val now = SystemClock.elapsedRealtime()
        val active = route
        val current = location?.takeIf { now - locationAt < 10000 }
        val sdkProgress = remaining?.takeIf { it.isFinite() && active != null && now - streamAt < 10000 && onRoute == 1.0 && it in 0.0..active.routeDistance }?.let { active!!.routeDistance - it }
        if (current != null && locationAt != lastGpsMatchAt && active != null && rideActive) {
            val elapsed = if (lastGpsMatchAt < 0) 0.0 else (locationAt - lastGpsMatchAt).coerceAtLeast(0) / 1000.0
            val moved = previousGps?.let { geoDistance(it, current) } ?: 0.0
            matched = tracker.update(current, geometry, elapsed, moved, sdkProgress)
            previousGps = current
            lastGpsMatchAt = locationAt
        }
        val progress = matched?.along
        progressText = progress?.let { "${it.roundToInt()} m (GPS continuo)" } ?: "—"
        val threshold = prefs.getInt("distance", 50)
        val candidate = if (current != null) engine.closest(points, current, progress, threshold) else null
        next = candidate?.let { "${it.point.name} · directa ${it.direct.roundToInt()} m · ruta ${it.along?.roundToInt() ?: "—"} m" } ?: "Ninguno pendiente"
        reason = when {
            !recording -> "Esperando grabación"
            active == null -> "Sin ruta activa"
            points.isEmpty() -> "Sin POI utilizables"
            current == null -> "Sin GPS reciente"
            else -> "Vigilando"
        }
        if (recording && now - lastSample >= 5000) {
            lastSample = now
            log("$reason · POI ${points.size} · $progressText · SDK ${sdkProgress?.roundToInt() ?: "—"} · $next")
        }
        if (reason != "Vigilando" || current == null) return
        val approach = engine.next(points, current, progress, threshold) ?: return
        // Allow consecutive nearby points; do not skip a point during the previous alert.
        if (now - lastAlert < 1000) return
        val detail = if (approach.distance <= 12 && threshold == 0) "Has llegado" else "A ${approach.distance.roundToInt()} m"
        val sent = visual(approach.point.name, detail)
        log("AVISO ${approach.point.name} · $detail · directa ${approach.direct.roundToInt()} · ruta ${approach.along?.roundToInt() ?: "—"} · ${approach.source} · visual=$sent")
        if (sent) {
            engine.mark(approach.point)
            prefs.edit().putStringSet("alerted", engine.snapshot()).apply()
            lastAlert = now
            if (prefs.getBoolean("sound", true)) log("Sonido enviado: ${sound()}")
        }
    }

    fun visual(title: String = "Waypoint Alert", detail: String = "Prueba visual"): Boolean = try {
        system.dispatch(InRideAlert(id = "waypoint-${SystemClock.elapsedRealtime()}", icon = R.drawable.waypoint_logo, title = title, detail = detail, autoDismissMs = 5000L, backgroundColor = R.color.alert_background, textColor = R.color.alert_text))
    } catch (e: Exception) { log("Error visual: ${e.message}"); false }

    fun sound(): Boolean = try {
        system.dispatch(PlayBeepPattern(listOf(PlayBeepPattern.Tone(2500, 250), PlayBeepPattern.Tone(null, 150), PlayBeepPattern.Tone(2800, 250))))
    } catch (e: Exception) { log("Error sonido: ${e.message}"); false }

    fun testVisual() { log("Prueba visual enviada: ${visual()}") }
    fun testSound() { log("Prueba sonora enviada: ${sound()}") }
}
