package com.mezitlibolgetaksi.cagri

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Temporary diagnostics for the V14 startup ANR investigation.
 * Logs stage markers and long main-thread stalls; it does not change app behavior.
 */
internal object StartupDiagnostics {
    private const val TAG = "MERSIGO_STARTUP_DIAG"
    private val handler = Handler(Looper.getMainLooper())
    private var lastBeat = 0L
    private var startedAt = 0L
    private var running = false

    private val heartbeat = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            val gap = now - lastBeat
            if (lastBeat != 0L && gap >= 1200L) {
                Log.e(TAG, "MAIN_THREAD_STALL gapMs=$gap sinceStartMs=${now - startedAt}")
            }
            lastBeat = now
            handler.postDelayed(this, 400L)
        }
    }

    fun begin() {
        if (running) return
        running = true
        startedAt = SystemClock.elapsedRealtime()
        lastBeat = startedAt
        Log.i(TAG, "START")
        handler.postDelayed(heartbeat, 400L)
    }

    fun mark(stage: String) {
        val elapsed = if (startedAt == 0L) -1L else SystemClock.elapsedRealtime() - startedAt
        Log.i(TAG, "STAGE elapsedMs=$elapsed name=$stage")
    }

    fun finish() {
        mark("activity_onDestroy")
        running = false
        handler.removeCallbacks(heartbeat)
    }
}
