package com.liteopt

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class CacheCleanerService : AccessibilityService() {

    companion object {
        var instance: CacheCleanerService? = null
        var isCleaning = false
        private val queue = ArrayDeque<String>()
        private var cleanedCount = 0
        private var currentStep = 0
    }

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var floatingView: LinearLayout? = null

    private val stepTimeoutRunnable = Runnable {
        if (isCleaning) {
            processNextApp()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hideFloatingButton()
        instance = null
        isCleaning = false
        handler.removeCallbacks(stepTimeoutRunnable)
        return super.onUnbind(intent)
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

    fun showFloatingButton() {
        if (floatingView != null) {
            Toast.makeText(this, "El botón flotante ya está activo", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            windowManager = wm

            val bg = GradientDrawable().apply {
                setColor(Color.parseColor("#F0181818"))
                cornerRadius = dp(24f).toFloat()
                setStroke(dp(2f), Color.parseColor("#00E676"))
            }

            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = bg
                setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            }

            val handleDrag = TextView(this).apply {
                text = "⠿"
                textSize = 18f
                setTextColor(Color.LTGRAY)
                setPadding(dp(4f), dp(4f), dp(10f), dp(4f))
            }

            val btnRam = TextView(this).apply {
                text = "⚡ RAM"
                textSize = 14f
                setTextColor(Color.parseColor("#00E676"))
                setPadding(dp(8f), dp(6f), dp(12f), dp(6f))
                setOnClickListener {
                    val msg = FloatingService.cleanRam(this@CacheCleanerService)
                    Toast.makeText(this@CacheCleanerService, msg, Toast.LENGTH_SHORT).show()
                }
            }

            val btnCache = TextView(this).apply {
                text = "🧹"
                textSize = 16f
                setPadding(dp(8f), dp(6f), dp(6f), dp(6f))
                setOnClickListener { startCleaning(this@CacheCleanerService) }
            }

            container.addView(handleDrag)
            container.addView(btnRam)
            container.addView(btnCache)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(16f)
                y = dp(140f)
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
            Toast.makeText(this, "✅ Botón flotante activado", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Error overlay: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun hideFloatingButton() {
        floatingView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {}
        }
        floatingView = null
    }

    fun startCleaning(context: Context) {
        if (isCleaning) {
            stopCleaning()
            Toast.makeText(context, "⏹ Limpieza detenida", Toast.LENGTH_SHORT).show()
            return
        }

        val pm = context.packageManager
        val apps = pm.getInstalledApplications(0)
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != context.packageName }
            .map { it.packageName }

        if (apps.isEmpty()) {
            Toast.makeText(context, "No hay apps de usuario para limpiar", Toast.LENGTH_SHORT).show()
            return
        }

        queue.clear()
        queue.addAll(apps)
        cleanedCount = 0
        isCleaning = true
        Toast.makeText(context, "🧹 Limpiando caché de ${queue.size} apps...", Toast.LENGTH_SHORT).show()
        processNextApp()
    }

    fun stopCleaning() {
        isCleaning = false
        queue.clear()
        handler.removeCallbacks(stepTimeoutRunnable)
    }

    private fun processNextApp() {
        handler.removeCallbacks(stepTimeoutRunnable)
        if (!isCleaning || queue.isEmpty()) {
            isCleaning = false
            Toast.makeText(this, "✅ Caché limpiada en $cleanedCount apps", Toast.LENGTH_LONG).show()
            performGlobalAction(GLOBAL_ACTION_HOME)
            return
        }

        val pkg = queue.removeFirst()
        currentStep = 0

        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$pkg")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)

        handler.postDelayed(stepTimeoutRunnable, 2500)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isCleaning) return
        val root = rootInActiveWindow ?: return

        if (currentStep == 0) {
            val clicked = clickNodeMatching(root, listOf("almacenamiento", "storage"))
            if (clicked == ClickResult.CLICKED) {
                currentStep = 1
                handler.removeCallbacks(stepTimeoutRunnable)
                handler.postDelayed(stepTimeoutRunnable, 2000)
            }
        } else if (currentStep == 1) {
            val result = clickNodeMatching(
                root,
                listOf("borrar caché", "borrar memoria caché", "limpiar caché", "clear cache"),
                exclude = listOf("datos", "data", "almacenamiento", "storage")
            )
            when (result) {
                ClickResult.CLICKED -> {
                    cleanedCount++
                    handler.removeCallbacks(stepTimeoutRunnable)
                    handler.postDelayed({ processNextApp() }, 350)
                }
                ClickResult.DISABLED -> {
                    handler.removeCallbacks(stepTimeoutRunnable)
                    handler.postDelayed({ processNextApp() }, 150)
                }
                ClickResult.NOT_FOUND -> Unit
            }
        }
    }

    private enum class ClickResult { CLICKED, DISABLED, NOT_FOUND }

    private fun clickNodeMatching(
        node: AccessibilityNodeInfo?,
        keywords: List<String>,
        exclude: List<String> = emptyList()
    ): ClickResult {
        if (node == null) return ClickResult.NOT_FOUND

        val text = node.text?.toString()?.lowercase() ?: ""
        if (text.isNotEmpty()) {
            val matches = keywords.any { text.contains(it) }
            val excluded = exclude.any { text.contains(it) }
            if (matches && !excluded) {
                var clickable: AccessibilityNodeInfo? = node
                while (clickable != null && !clickable.isClickable) {
                    clickable = clickable.parent
                }
                if (clickable != null) {
                    if (!clickable.isEnabled || !node.isEnabled) {
                        return ClickResult.DISABLED
                    }
                    clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return ClickResult.CLICKED
                }
            }
        }

        for (i in 0 until node.childCount) {
            val res = clickNodeMatching(node.getChild(i), keywords, exclude)
            if (res != ClickResult.NOT_FOUND) return res
        }
        return ClickResult.NOT_FOUND
    }

    override fun onInterrupt() {
        stopCleaning()
        hideFloatingButton()
    }
}
