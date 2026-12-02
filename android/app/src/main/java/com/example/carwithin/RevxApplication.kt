package com.example.carwithin

import android.app.Application
import android.os.Build
import android.util.Log
import java.io.IOException

class RevxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val directory = noBackupFilesDir
        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (originalHandler != null) {
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    val stack = error.stackTrace.take(12).joinToString(" ← ")
                    val cause = error.cause?.javaClass?.name
                    DiagnosticJournal.recordCrash(directory, "${error.javaClass.name}${cause?.let { " · 原因 $it" }.orEmpty()} · $stack")
                } catch (failure: IOException) {
                    Log.w("CarWithin", "无法保留崩溃日志", failure)
                } finally {
                    originalHandler.uncaughtException(thread, error)
                }
            }
        }
        try {
            DiagnosticJournal.startRun(directory, "App 启动 · ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" +
                " · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
        } catch (failure: IOException) {
            Log.w("CarWithin", "无法启动诊断记录", failure)
        }
    }
}
