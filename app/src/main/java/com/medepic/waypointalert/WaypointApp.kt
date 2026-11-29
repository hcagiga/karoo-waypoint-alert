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
    private val engine = AlertEngine()
    private var route: OnNavigationState.NavigationState.NavigatingRoute? = null
    private var routeKey = ""
    private var geometry = emptyList<GeoPoint>()
    private var globals = emptyList<Symbol.POI>()
    private var points = emptyList<Waypoint>()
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
                    recording = event is RideState.Recording
                    if (event is RideState.Idle) { engine.reset(); next = "—" }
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
                        engine.reset()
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
        val local = active.pois
        val ids = local.map { it.id }.toSet()
        points = (local + globals.filter { it.id !in ids }).flatMap { poi ->
            val isLocal = poi.id in ids
            val name = poi.name?.takeIf { it.isNotBlank() } ?: "Punto de interés"
            val native = if (isLocal && !active.reversed) poi.distancesAlongRoute.filter { it.isFinite() && it in 0.0..active.routeDistance } else emptyList()
            if (native.isNotEmpty()) native.mapIndexed { i, d -> Waypoint("${poi.id}:$i", name, d) }
            else {
                val projection = RouteGeometry.project(GeoPoint(poi.lat, poi.lng), geometry)
                if (projection != null && projection.offset <= 60.0) listOf(Waypoint("${poi.id}:0", name, projection.along))
                else emptyList()
            }
        }
        if (local.isNotEmpty()) log("POI sin distancia SDK: ${local.count { it.distancesAlongRoute.isEmpty() }}")
    }

    private fun evaluate() {
        val now = SystemClock.elapsedRealtime()
        val active = route
        val gps = location?.takeIf { now - locationAt < 10000 }?.let { RouteGeometry.project(it, geometry) }
        val sdk = remaining?.takeIf { now - streamAt < 10000 && it.isFinite() && active != null && it in 0.0..(active.routeDistance + 50) }
        val progress = if (active != null && sdk != null && onRoute != 0.0 && (gps == null || gps.offset <= 80)) active.routeDistance - sdk
            else gps?.takeIf { it.offset <= 60 }?.along
        progressText = progress?.let { "${it.roundToInt()} m (${if (sdk != null && onRoute != 0.0 && (gps == null || gps.offset <= 80)) "SDK" else "GPS"})" } ?: "—"
        next = if (progress != null) points.filter { it.position >= progress - 15 }.minByOrNull { it.position }?.let { "${it.name} · ${(it.position - progress).roundToInt()} m" } ?: "Ninguno" else "—"
        reason = when {
            !recording -> "Esperando grabación"
            active == null -> "Sin ruta activa"
            active.rejoinPolyline != null || active.rejoinDistance != null -> "Regresando a la ruta"
            points.isEmpty() -> "Sin POI utilizables"
            progress == null -> "Sin progreso fiable"
            else -> "Vigilando"
        }
        if (recording && now - lastSample >= 5000) {
            lastSample = now
            log("$reason · POI ${points.size} · $progressText · $next · $stream")
        }
        if (reason != "Vigilando" || progress == null || now - lastAlert < 5000) return
        val threshold = prefs.getInt("distance", 50)
        val approach = engine.next(routeKey, progress, points, threshold) ?: return
        val detail = if (approach.remaining <= 0) "Has llegado" else "A ${approach.remaining.roundToInt()} m"
        val sent = visual(approach.waypoint.name, detail)
        log("AVISO ${approach.waypoint.name} · $detail · visual=$sent")
        if (sent) {
            engine.markAlerted(approach.waypoint)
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
