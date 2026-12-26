package com.example

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager

class CalculadoraApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var activeActivities = 0

            override fun onActivityStarted(activity: Activity) {
                activeActivities++
                isAppInForeground = activeActivities > 0
            }

            override fun onActivityStopped(activity: Activity) {
                activeActivities = kotlin.math.max(0, activeActivities - 1)
                isAppInForeground = activeActivities > 0
            }

            override fun onActivityResumed(activity: Activity) {
                isAppInForeground = true
            }

            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        // Set global uncaught exception handler to prevent hard crashes and log issues safely
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            android.util.Log.e("CalculadoraApp", "FATAL UNCAUGHT EXCEPTION in thread ${thread.name}: ${throwable.message}", throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }

        // Warm up database and preferences singletons safely
        try {
            AppDatabase.getDatabase(this)
            PreferencesManager.getInstance(this)
        } catch (e: Throwable) {
            android.util.Log.e("CalculadoraApp", "Error warming up services: ${e.message}", e)
        }

        // Inicializar motor de mapas MapLibre de forma segura
        try {
            org.maplibre.android.MapLibre.getInstance(this)
        } catch (e: Throwable) {
            android.util.Log.e("CalculadoraApp", "Error inicializando MapLibre: ${e.message}", e)
        }

        // Diagnóstico: habilita la traza del ciclo de una oferta desde el arranque.
        try {
            com.example.hub.diagnostics.HubTrace.init(this)
            com.example.hub.diagnostics.HubTrace.mark(
                "APP_START",
                null,
                "file" to com.example.hub.diagnostics.HubTrace.filePath(this)
            )
            com.example.hub.diagnostics.Stage0Diagnostics.init(this)
            com.example.hub.diagnostics.AccessibilityHealthMonitor.init(this)
        } catch (_: Throwable) {}
    }

    companion object {
        lateinit var instance: CalculadoraApp
            private set

        @Volatile
        var isAppInForeground: Boolean = false
            private set

        fun getAppContext(): Context = instance.applicationContext
    }
}
