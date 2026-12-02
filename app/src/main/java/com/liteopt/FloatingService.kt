package com.liteopt

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class FloatingService : Service() {

    private var windowManager: WindowManager? = null
    private var floatingView: LinearLayout? = null

    companion object {
        fun cleanRam(context: Context): String {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val beforeInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(beforeInfo)

            val foregroundPkg = getForegroundPackage(context)
            val packages = context.packageManager.getInstalledApplications(0)
            var killedCount = 0

            for (app in packages) {
                val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (!isSystem && app.packageName != context.packageName && app.packageName != foregroundPkg) {
                    am.killBackgroundProcesses(app.packageName)
                    killedCount++
                }
            }

            System.gc()

            val afterInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(afterInfo)
            val freedMb = ((afterInfo.availMem - beforeInfo.availMem) / (1024 * 1024)).coerceAtLeast(0)
            val freeNowMb = afterInfo.availMem / (1024 * 1024)

            return "⚡ +${freedMb}MB liberados | Libre: ${freeNowMb}MB ($killedCount apps)"
        }

        private fun getForegroundPackage(context: Context): String? {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60_000, now)
            return stats?.maxByOrNull { it.lastTimeUsed }?.packageName
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForegroundNotification()
            if (floatingView == null) {
                createFloatingWidget()
                Toast.makeText(this, "✅ Botón flotante activado", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Error botón flotante: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_STICKY
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

    private fun startForegroundNotification() {
        val channelId = "lite_opt_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Lite Optimizer",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("LiteOpt activo")
            .setContentText("Botón flotante listo sobre tus juegos")
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    private fun createFloatingWidget() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#E61A1A1A"))
            cornerRadius = dp(24f).toFloat()
            setStroke(dp(1.5f), Color.parseColor("#00E676"))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        }

        val handleDrag = TextView(this).apply {
            text = "⠿"
            textSize = 18f
            setTextColor(Color.LTGRAY)
            setPadding(dp(4f), dp(4f), dp(8f), dp(4f))
        }

        val btnRam = TextView(this).apply {
            text = "⚡ RAM"
            textSize = 14f
            setTextColor(Color.parseColor("#00E676"))
            setPadding(dp(8f), dp(6f), dp(12f), dp(6f))
            setOnClickListener {
                val msg = cleanRam(this@FloatingService)
                Toast.makeText(this@FloatingService, msg, Toast.LENGTH_SHORT).show()
            }
        }

        val btnCache = TextView(this).apply {
            text = "🧹"
            textSize = 16f
            setPadding(dp(8f), dp(6f), dp(6f), dp(6f))
            setOnClickListener {
                val cleaner = CacheCleanerService.instance
                if (cleaner != null) {
                    cleaner.startCleaning(this@FloatingService)
                } else {
                    Toast.makeText(
                        this@FloatingService,
                        "Activa LiteOpt en Accesibilidad para limpieza automática",
                        Toast.LENGTH_LONG
                    ).show()
                    val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(i)
                }
            }
        }

        container.addView(handleDrag)
        container.addView(btnRam)
        container.addView(btnCache)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16f)
            y = dp(120f)
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        handleDrag.setOnTouchListener { _: View, event: MotionEvent ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    wm.updateViewLayout(container, params)
                    true
                }
                else -> false
            }
        }

        wm.addView(container, params)
        floatingView = container
    }

    override fun onDestroy() {
        super.onDestroy()
        floatingView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {}
        }
        floatingView = null
    }
}
