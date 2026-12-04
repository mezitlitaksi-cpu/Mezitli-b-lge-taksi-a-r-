package com.mezitlibolgetaksi.cagri

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.InCallService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class CallService : InCallService() {

    private var currentRecordId: Long = 0L

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            CallState.callStatus = when (state) {
                Call.STATE_RINGING -> "Gelen çağrı"
                Call.STATE_ACTIVE -> "Görüşme devam ediyor"
                Call.STATE_DIALING -> "Aranıyor"
                Call.STATE_DISCONNECTED -> "Çağrı sona erdi"
                else -> "Çağrı durumu değişti"
            }
            CallState.onChanged?.invoke()
            if (state == Call.STATE_RINGING) {
                gelenAramaBildirimi()
                cagriEkraniniOneGetir()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        bildirimKanaliOlustur()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)

        CallState.activeCall = call
        currentRecordId = System.currentTimeMillis()
        val arayanNumara = call.details.handle?.schemeSpecificPart ?: ""
        CallHistory.start(
            this,
            currentRecordId,
            arayanNumara,
            if (call.state == Call.STATE_RINGING) "Gelen arama" else "Giden arama"
        )
        CallState.callerNumber = arayanNumara
        CallState.callStatus = if (call.state == Call.STATE_RINGING) {
            "Gelen çağrı"
        } else {
            "Çağrı devam ediyor"
        }

        call.registerCallback(callback)
        CallState.onChanged?.invoke()

        if (call.state == Call.STATE_RINGING) {
            gelenAramaBildirimi()
            cagriEkraniniOneGetir()
        }
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        NotificationManagerCompat.from(this).cancel(CALL_NOTIFICATION_ID)

        if (currentRecordId != 0L) {
            CallHistory.finish(this, currentRecordId, "Tamamlandı")
            currentRecordId = 0L
        }

        if (CallState.activeCall === call) {
            CallState.activeCall = null
            CallState.callerNumber = ""
            CallState.callStatus = "Çağrı sona erdi"
            CallState.onChanged?.invoke()
        }

        super.onCallRemoved(call)
    }

    private fun bildirimKanaliOlustur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CALL_CHANNEL_ID,
                "Gelen aramalar",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Mezitli Bölge Taksi gelen arama bildirimi"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun cagriEkraniniOneGetir() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            // Android arka plan açılışını engellerse tam ekran çağrı bildirimi yedek yöntemdir.
        }
    }

    private fun gelenAramaBildirimi() {
        val ekranIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val ekranPendingIntent = PendingIntent.getActivity(
            this,
            7001,
            ekranIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val numara = CallState.callerNumber.ifBlank { "Bilinmeyen numara" }
        val notification = NotificationCompat.Builder(this, CALL_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle("Mezitli Bölge Taksi")
            .setContentText("Gelen arama: $numara")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(ekranPendingIntent)
            .setFullScreenIntent(ekranPendingIntent, true)
            .build()

        try {
            NotificationManagerCompat.from(this)
                .notify(CALL_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Android 13 bildirim izni verilmemişse sistem bildirimi engeller.
        }
    }

    companion object {
        private const val CALL_CHANNEL_ID = "mezitli_incoming_calls"
        private const val CALL_NOTIFICATION_ID = 7001
    }
}
