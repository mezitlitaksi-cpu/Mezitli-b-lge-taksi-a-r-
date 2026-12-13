package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Temporary V14 diagnostic crash recorder.
 * Writes uncaught exceptions to app-private storage and offers the report on next launch.
 */
internal object CrashDiagnostics {
    private const val FILE_NAME = "mersigo_last_crash.txt"
    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
            val appContext = context.applicationContext
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    val writer = StringWriter()
                    error.printStackTrace(PrintWriter(writer))
                    val report = buildString {
                        appendLine("MERSIGO CRASH REPORT")
                        appendLine("package=${appContext.packageName}")
                        appendLine("thread=${thread.name}")
                        appendLine("time=${java.util.Date()}")
                        appendLine()
                        append(writer.toString())
                    }
                    File(appContext.filesDir, FILE_NAME).writeText(report)
                } catch (_: Throwable) {
                    // Never prevent Android's normal crash handling.
                }
                previous?.uncaughtException(thread, error)
                    ?: android.os.Process.killProcess(android.os.Process.myPid()).also {
                        kotlin.system.exitProcess(10)
                    }
            }
        }
    }

    fun showPending(activity: Activity) {
        Handler(Looper.getMainLooper()).postDelayed({
            if (activity.isFinishing || activity.isDestroyed) return@postDelayed
            val file = File(activity.filesDir, FILE_NAME)
            if (!file.isFile) return@postDelayed
            val report = try { file.readText() } catch (_: Exception) { "Hata kaydı okunamadı." }
            AlertDialog.Builder(activity)
                .setTitle("Önceki açılışta uygulama kapandı")
                .setMessage("Bu hata kaydını geliştiriciye gönderin. Kayıt, uygulamanın neden kapandığını gösterir.\n\n" + report.take(9000))
                .setPositiveButton("HATA KAYDINI PAYLAŞ") { _, _ ->
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "MERSİGO sürücü çökme kaydı")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    try {
                        activity.startActivity(Intent.createChooser(share, "Hata kaydını gönder"))
                    } catch (_: Exception) { }
                }
                .setNeutralButton("KAYDI SİL") { _, _ -> file.delete() }
                .setNegativeButton("KAPAT", null)
                .show()
        }, 1200L)
    }
}
