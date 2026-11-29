package com.medepic.waypointalert

import io.hammerhead.karooext.extension.KarooExtension
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.MapEffect

class WaypointExtension : KarooExtension("waypoint-alert-v2", "0.1.3") {
    override fun onCreate() {
        super.onCreate()
        (application as WaypointApp).monitor.log("Servicio de extensión iniciado")
    }
    override fun startMap(emitter: Emitter<MapEffect>) {
        (application as WaypointApp).monitor.log("Mapa de navegación activo")
    }
    override fun onDestroy() {
        (application as WaypointApp).monitor.log("Servicio de extensión detenido")
        super.onDestroy()
    }
}
