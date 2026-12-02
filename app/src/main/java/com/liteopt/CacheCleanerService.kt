package com.liteopt

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

class CacheCleanerService : AccessibilityService() {

    companion object {
        var instance: CacheCleanerService? = null
        var isCleaning = false
        private val queue = ArrayDeque<String>()
        private var cleanedCount = 0
        private var currentStep = 0 // 0 = buscar Almacenamiento, 1 = buscar Borrar caché
    }

    private val handler = Handler(Looper.getMainLooper())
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
        instance = null
        isCleaning = false
        handler.removeCallbacks(stepTimeoutRunnable)
        return super.onUnbind(intent)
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

        // Si en 2.5 segundos no pudo avanzar con esa app, pasa a la siguiente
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
                    // Ya tenía 0 B de caché, pasar rápido a la siguiente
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
    }
}
