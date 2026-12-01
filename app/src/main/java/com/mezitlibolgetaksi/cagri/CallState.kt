package com.mezitlibolgetaksi.cagri

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.InCallService

class CallService : InCallService() {

    companion object {
        private const val CHANNEL_ID = "mezitli_gelen_cagri"
        private const val NOTIFICATION_ID = 592
    }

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
                bildirimGoster()
            }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)

        CallState.activeCall = call
        CallState.callerNumber =
            call.details.handle?.schemeSpecificPart ?: ""

        CallState.callStatus = "Gelen çağrı"

        call.registerCallback(callback)
        CallState.onChanged?.invoke()

        if (call.state == Call.STATE_RINGING) {
            bildirimGoster()
        }
    }

    private fun bildirimKanaliOlustur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager =
                getSystemService(Context.NOTIFICATION_SERVICE)
                    as NotificationManager

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Gelen Taksi Çağrıları",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Mezitli Bölge Taksi gelen çağrıları"
                lockscreenVisibility =
                    Notification.VISIBILITY_PUBLIC
            }

            manager.createNotificationChannel(channel)
        }
    }

    private fun bildirimGoster() {
        try {
            bildirimKanaliOlustur()

            val intent = Intent(this, MainActivity::class.java).apply {
                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }

            val pendingIntent = PendingIntent.getActivity(
                this,
                592,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
            )

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }

            val notification = builder
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setContentTitle("MEZİTLİ BÖLGE TAKSİ")
                .setContentText("Gelen çağrı - Dokun ve aç")
                .setCategory(Notification.CATEGORY_CALL)
                .setPriority(Notification.PRIORITY_MAX)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setFullScreenIntent(pendingIntent, true)
                .setContentIntent(pendingIntent)
                .build()

            val manager =
                getSystemService(Context.NOTIFICATION_SERVICE)
                    as NotificationManager

            manager.notify(NOTIFICATION_ID, notification)

        } catch (e: Exception) {
            CallState.callStatus = "Çağrı bildirimi oluşturulamadı"
            CallState.onChanged?.invoke()
        }
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)

        if (CallState.activeCall == call) {
            CallState.activeCall = null
            CallState.callerNumber = ""
            CallState.callStatus = "Çağrı sona erdi"

            val manager =
                getSystemService(Context.NOTIFICATION_SERVICE)
                    as NotificationManager

            manager.cancel(NOTIFICATION_ID)
        }

        CallState.onChanged?.invoke()
        super.onCallRemoved(call)
    }
}
