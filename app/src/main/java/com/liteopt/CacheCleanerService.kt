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
        private var currentStep = 0 // 0 = buscando Almacenamiento, 1 = buscando Borrar caché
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
        return super.onUnbind(intent)
    }

    fun startCleaning(context: Context) {
        if (isCleaning) {
            stopCleaning()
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
        Toast.makeText(context, "🧹 Iniciando limpieza en ${queue.size} apps...", Toast.LENGTH_SHORT).show()
        processNextApp()
    }

    fun stopCleaning() {
