package com.medepic.waypointalert

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*
import android.view.Gravity
import android.graphics.Color

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val monitor get() = (application as WaypointApp).monitor
    private lateinit var diagnostic: TextView
    private lateinit var history: TextView
    private val refresh = object : Runnable {
        override fun run() {
            diagnostic.text = monitor.status()
            history.text = monitor.prefs.getString("log", "Sin registros")
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
            setBackgroundColor(Color.WHITE)
        }
        fun line(value: String, size: Float = 16f) = TextView(this).apply {
            text = value; textSize = size; setTextColor(Color.BLACK); setPadding(4, 8, 4, 8)
        }
        fun button(label: String, action: () -> Unit) = Button(this).apply { text = label; setOnClickListener { action() } }
        layout.addView(ImageView(this).apply { setImageResource(R.drawable.waypoint_logo); layoutParams = LinearLayout.LayoutParams(72, 72).apply { gravity = Gravity.CENTER_HORIZONTAL } })
        layout.addView(line("Waypoint Alert · v0.1.4", 20f))
        layout.addView(line("Distancia de aviso"))
        val group = RadioGroup(this)
        for (d in listOf(0, 50, 100, 300)) {
            group.addView(RadioButton(this).apply { id = d + 1000; text = "$d m"; setTextColor(Color.BLACK) })
        }
        group.check(monitor.prefs.getInt("distance", 50) + 1000)
        group.setOnCheckedChangeListener { _, id -> monitor.prefs.edit().putInt("distance", id - 1000).apply() }
        layout.addView(group)
        layout.addView(Switch(this).apply {
            text = "Aviso sonoro"; setTextColor(Color.BLACK)
            isChecked = monitor.prefs.getBoolean("sound", true)
            setOnCheckedChangeListener { _, checked -> monitor.prefs.edit().putBoolean("sound", checked).apply() }
        })
        layout.addView(line("Diagnóstico", 20f))
        diagnostic = line("")
        layout.addView(diagnostic)
        layout.addView(button("Probar aviso visual (3 s)") {
            handler.postDelayed({ monitor.testVisual() }, 3000)
            finish()
        })
        layout.addView(button("Probar sonido") {
            monitor.testSound()
        })
        layout.addView(line("Registro de actividad", 18f))
        layout.addView(button("Borrar registro") { monitor.prefs.edit().remove("log").apply() })
        history = line("", 12f)
        layout.addView(history)
        layout.addView(button("Cerrar") { finish() })
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    override fun onResume() { super.onResume(); handler.post(refresh) }
    override fun onPause() { handler.removeCallbacks(refresh); super.onPause() }
}
