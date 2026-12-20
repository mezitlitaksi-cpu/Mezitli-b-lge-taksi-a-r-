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
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.TimeUnit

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
        // Firestore kontrollerini tamamlamadan geri dönme; aksi halde servis erken bitebilir.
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
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run {
            manager.cancel(rideId.hashCode())
            return
        }

        // Yeni çağrı bildirimi yalnızca hedeflenen sürücüye gösterilir.
        // İptal bildirimi ise mevcut yolculuğun sürücüsüne yönelik ayrı akıştır.
        val targetDriverId = message.data["targetDriverId"]
        if (message.data["action"] != "cancelRide" &&
            !targetDriverId.isNullOrBlank() && targetDriverId != uid) {
            manager.cancel(rideId.hashCode())
            return
        }

        val driverRef = FirebaseFirestore.getInstance().collection("drivers").document(uid)

        // FCM, sürücü çevrimdışına geçtikten sonra ulaşmış olabilir.
        val driver = Tasks.await(driverRef.get(), 4, TimeUnit.SECONDS)
        if (!driver.exists() ||
            driver.getBoolean("isOnline") != true ||
            driver.getString("approvalStatus") != "approved") {
            manager.cancel(rideId.hashCode())
            return
        }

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

        // Bildirimi göstermeden önce çağrının hâlâ beklemede olduğunu doğrula.
        val ride = Tasks.await(
            FirebaseFirestore.getInstance().collection("rideRequests").document(rideId).get(),
            4,
            TimeUnit.SECONDS
        )
        if (!ride.exists() || ride.getString("status") != "pending") {
            manager.cancel(rideId.hashCode())
            return
        }
        val onlineSince = driver.getTimestamp("onlineSince")
        val createdAt = ride.getTimestamp("createdAt")
        if (onlineSince == null || createdAt == null || createdAt.toDate().time < onlineSince.toDate().time) {
            manager.cancel(rideId.hashCode())
            return
        }

        // Son kontrolde sürücünün çevrimiçi ve onaylı kalmış olması gerekir.
        val latestDriver = Tasks.await(driverRef.get(), 4, TimeUnit.SECONDS)
        val latestOnlineSince = latestDriver.getTimestamp("onlineSince")
        val latestRideCreatedAt = ride.getTimestamp("createdAt")
        if (latestDriver.getBoolean("isOnline") == true &&
            latestDriver.getString("approvalStatus") == "approved" &&
            latestOnlineSince != null && latestRideCreatedAt != null &&
            latestRideCreatedAt.toDate().time >= latestOnlineSince.toDate().time) {
            val title = message.data["title"] ?: "Yeni taksi çağrısı"
            val body = message.data["body"] ?: "Yeni müşteri çağrısı var."
            showRideNotification(title, body, rideId)
        } else {
            manager.cancel(rideId.hashCode())
        }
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
            val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            manager.createNotificationChannel(NotificationChannel(
                channelId, "Yolculuk mesajları", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Yolcu ve sürücü arasındaki yeni mesaj bildirimleri"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 140, 80, 140)
                setSound(sound, attrs)
            })
        }

        val openChat = PendingIntent.getActivity(
            this, messageId.hashCode(),
            Intent(this, RideChatActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(RideChatActivity.EXTRA_RIDE_ID, rideId)
                putExtra(RideChatActivity.EXTRA_ROLE, "driver")
                putExtra(RideChatActivity.EXTRA_PEER_NAME, "Yolcu")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("MERSİGO • Yeni mesaj")
            .setContentText("Yolcunuzdan yeni bir mesajınız var.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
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
                description = "Yeni taksi çağrıları için sesli ve titreşimli bildirim"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 700, 300, 700, 300, 1200)
                setSound(sound, attrs)
            })
        }
        val targetActivity = if (isIncomingRide && !rideId.isNullOrBlank()) {
            IncomingRideActivity::class.java
        } else {
            MainActivity::class.java
        }
        val openApp = PendingIntent.getActivity(
            this, rideId?.hashCode() ?: 0,
            Intent(this, targetActivity).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (isIncomingRide && !rideId.isNullOrBlank()) {
                    putExtra(IncomingRideActivity.EXTRA_RIDE_ID, rideId)
                }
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
        private const val CHANNEL_ID = "mersigo_fullscreen_ride_alerts_v6"
    }
}
