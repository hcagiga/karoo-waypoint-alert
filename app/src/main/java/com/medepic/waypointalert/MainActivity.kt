package com.medepic.waypointalert

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.view.Gravity
import android.graphics.Color

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
            setBackgroundColor(Color.WHITE)
        }
        fun line(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            setPadding(0, 8, 0, 8)
        }
        layout.addView(line("Waypoint Alert", 24f))
        layout.addView(line("v0.1.1 · Instalada", 18f))
        layout.addView(line("Avisos a 50 m\nDoble pitido · 5 segundos", 16f))
        layout.addView(line("Inicia una actividad con una ruta y activa la extensión en el Karoo.", 14f))
        layout.addView(Button(this).apply { text = "Cerrar"; setOnClickListener { finish() } })
        setContentView(layout)
    }
}
