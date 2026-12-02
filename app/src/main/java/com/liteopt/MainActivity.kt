package com.liteopt

import android.app.Activity
import android.app.ActivityManager
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var ramText: TextView
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "Lite Game Optimizer"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        ramText = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#80CBC4"))
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 12)
        }

        statusText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 28)
        }

        val btnRamNow = Button(this).apply {
            text = "⚡ Limpiar RAM Ahora"
            setOnClickListener {
                if (!hasUsageStatsPermission()) {
                    Toast.makeText(this@MainActivity, "Activa 'Acceso de uso' primero", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    return@setOnClickListener
                }
                val msg = FloatingService.cleanRam(this@MainActivity)
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                updateStatus()
            }
        }

        val btnCache = Button(this).apply {
            text = "🧹 Limpiar Caché Automático"
            setOnClickListener {
                val cleaner = CacheCleanerService.instance
                if (cleaner != null) {
                    cleaner.startCleaning(this@MainActivity)
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "Primero activa 'LiteOpt' en Accesibilidad",
                        Toast.LENGTH_LONG
                    ).show()
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }
        }

        val btnStart = Button(this).apply {
            text = "Activar Botón Flotante"
            setOnClickListener { checkPermissionsAndStart() }
        }

        val btnStop = Button(this).apply {
            text = "Desactivar Botón Flotante"
            setOnClickListener {
                CacheCleanerService.instance?.hideFloatingButton()
                stopService(Intent(this@MainActivity, FloatingService::class.java))
                Toast.makeText(this@MainActivity, "Botón flotante desactivado", Toast.LENGTH_SHORT).show()
            }
        }

        val btnAccessibility = Button(this).apply {
            text = "Activar Permiso Accesibilidad (Caché Auto)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnUsage = Button(this).apply {
            text = "Permiso de Uso (No cerrar tu juego)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }

        layout.addView(title)
        layout.addView(ramText)
        layout.addView(statusText)
        layout.addView(btnRamNow)
        layout.addView(btnCache)
        layout.addView(btnStart)
        layout.addView(btnStop)
        layout.addView(btnAccessibility)
        layout.addView(btnUsage)

        setContentView(layout)
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024 * 1024)
        val totalMb = info.totalMem / (1024 * 1024)
        ramText.text = "RAM libre: $availMb MB / $totalMb MB"

        val overlayOk = if (Settings.canDrawOverlays(this)) "✅" else "❌"
        val usageOk = if (hasUsageStatsPermission()) "✅" else "❌"
        val accOk = if (CacheCleanerService.instance != null) "✅" else "❌"
        statusText.text = "Flotante: $overlayOk  |  Uso: $usageOk  |  Caché Auto: $accOk"
    }

    private fun checkPermissionsAndStart() {
        if (!hasUsageStatsPermission()) {
            Toast.makeText(this, "Activa 'Acceso de uso' para LiteOpt", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            return
        }

        // Si Accesibilidad está activa, usa overlay de accesibilidad (infalible sobre juegos)
        val cleaner = CacheCleanerService.instance
        if (cleaner != null) {
            stopService(Intent(this, FloatingService::class.java))
            cleaner.showFloatingButton()
            return
        }

        // Respaldo con FloatingService normal
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Activa 'Mostrar sobre otras apps' para LiteOpt", Toast.LENGTH_LONG).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 100)
        }

        try {
            val serviceIntent = Intent(this, FloatingService::class.java)
            val component = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            if (component == null) {
                Toast.makeText(this, "Error: FloatingService no está en AndroidManifest.xml", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Error al iniciar: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }
}
