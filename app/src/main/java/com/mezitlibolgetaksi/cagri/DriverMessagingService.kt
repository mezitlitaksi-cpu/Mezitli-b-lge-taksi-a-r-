package com.mezitlibolgetaksi.cagri

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class DriverMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance().collection("drivers").document(uid).update(
            mapOf(
                "fcmTokens" to FieldValue.arrayUnion(token),
                "fcmTokenUpdatedAt" to FieldValue.serverTimestamp()
            )
        )
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        // FirebaseMessagingService bu metodu kendi arka plan iş parçacığında çalıştırır.
        // Bildirim, gecikmeden kullanıcıya gösterilir; çağrı kabul ekranı güncel durumu ayrıca doğrular.
        try {
            handleIncomingMessage(message)
        } catch (_: Exception) {
            message.data["rideId"]?.let { rideId ->
                getSystemService(NotificationManager::class.java).cancel(rideId.hashCode())
            }
        }
    }

    private fun handleIncomingMessage(message: RemoteMessage) {
        if (message.data["action"] == "chatMessage") {
            showChatNotification(message.data["rideId"].orEmpty(), message.data["messageId"].orEmpty())
            return
        }
        val rideId = message.data["rideId"] ?: return
        val manager = getSystemService(NotificationManager::class.java)

        // Sunucu çağrıları yalnızca çevrimiçi ve onaylı sürücülere yönlendirir.
        // FCM'nin kısa çalışma süresini tüketmemek için bildirim önce gösterilir.
        if (message.data["action"] == "cancelRide") {
            manager.cancel(rideId.hashCode())
            showRideNotification(
                "⚠ YOLCU YOLCULUĞU İPTAL ETTİ",
                "Müşteri taksi çağrısını iptal etti. Eski yolculuk kartını kapatabilirsin.",
                rideId,
                false
            )
            return
        }

        val title = message.data["title"] ?: "Yeni taksi çağrısı"
        val body = message.data["body"] ?: "Yeni müşteri çağrısı var."
        showRideNotification(title, body, rideId)
    }

    private fun showChatNotification(rideId: String, messageId: String) {
        if (rideId.isBlank() || messageId.isBlank()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NotificationManager::class.java)
        val channelId = "mersigo_chat_messages_v1"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(NotificationChannel(
                channelId, "Yolculuk mesajları", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Yolcu ve sürücü arasındaki yeni mesaj bildirimleri"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 140, 80, 140)
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), null)
            })
        }
        val openChat = PendingIntent.getActivity(
            this, messageId.hashCode(),
            Intent(this, ChatActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("rideId", rideId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("MERSİGO • Yeni mesaj")
            .setContentText("Yolcunuzdan yeni bir mesajınız var.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(openChat)
            .build()
        manager.notify(messageId.hashCode(), notification)
    }

    private fun showRideNotification(title: String, body: String, rideId: String?, isIncomingRide: Boolean = true) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(CHANNEL_ID) == null) {
            val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "Yeni müşteri çağrıları", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Yeni taksi çağrıları için yumuşak sesli ve kısa titreşimli bildirim"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 180, 90, 180)
                setSound(sound, attrs)
            })
        }
        val targetActivity = if (isIncomingRide) IncomingRideActivity::class.java else MainActivity::class.java
        val openApp = PendingIntent.getActivity(
            this, rideId?.hashCode() ?: 0,
            Intent(this, targetActivity).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (isIncomingRide && rideId != null) putExtra(IncomingRideActivity.EXTRA_RIDE_ID, rideId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(0xFFFFB52E.toInt())
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .setOngoing(isIncomingRide)
            .setAutoCancel(!isIncomingRide)
            .setFullScreenIntent(if (isIncomingRide) openApp else null, isIncomingRide)
            .setTimeoutAfter(60_000L)
            .build()
        manager.notify(rideId?.hashCode() ?: System.currentTimeMillis().toInt(), notification)
    }

    companion object {
        private const val CHANNEL_ID = "mersigo_ride_alerts_v6"
    }
}
