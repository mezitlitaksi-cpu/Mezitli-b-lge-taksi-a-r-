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
        val rideId = message.data["rideId"] ?: return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run {
            getSystemService(NotificationManager::class.java).cancel(rideId.hashCode())
            return
        }

        // FCM may have been queued while the driver was online and delivered
        // after they switched offline. Re-check the driver's live Firestore
        // status before showing ANY ride-related alert.
        FirebaseFirestore.getInstance().collection("drivers").document(uid)
            .get()
            .addOnSuccessListener { driver ->
                val manager = getSystemService(NotificationManager::class.java)
                if (!driver.exists() ||
                    driver.getBoolean("isOnline") != true ||
                    driver.getString("approvalStatus") != "approved") {
                    manager.cancel(rideId.hashCode())
                    return@addOnSuccessListener
                }

                if (message.data["action"] == "cancelRide") {
                    // Re-read online status immediately before showing any alert.
                    FirebaseFirestore.getInstance().collection("drivers").document(uid)
                        .get()
                        .addOnSuccessListener { latestDriver ->
                            if (latestDriver.getBoolean("isOnline") == true &&
                                latestDriver.getString("approvalStatus") == "approved") {
                                manager.cancel(rideId.hashCode())
                                showRideNotification(
                                    "⚠ YOLCU YOLCULUĞU İPTAL ETTİ",
                                    "Müşteri taksi çağrısını iptal etti. Eski yolculuk kartını kapatabilirsin.",
                                    rideId
                                )
                            } else {
                                manager.cancel(rideId.hashCode())
                            }
                        }
                        .addOnFailureListener { manager.cancel(rideId.hashCode()) }
                    return@addOnSuccessListener
                }

                val title = message.data["title"] ?: "Yeni taksi çağrısı"
                val body = message.data["body"] ?: "Yeni müşteri çağrısı var."

                // FCM delivery may be delayed. Confirm the ride is still pending,
                // then re-read online status immediately before showing the alert.
                FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
                    .get()
                    .addOnSuccessListener { ride ->
                        if (!ride.exists() || ride.getString("status") != "pending") {
                            manager.cancel(rideId.hashCode())
                            return@addOnSuccessListener
                        }
                        FirebaseFirestore.getInstance().collection("drivers").document(uid)
                            .get()
                            .addOnSuccessListener { latestDriver ->
                                if (latestDriver.getBoolean("isOnline") == true &&
                                    latestDriver.getString("approvalStatus") == "approved") {
                                    showRideNotification(title, body, rideId)
                                } else {
                                    manager.cancel(rideId.hashCode())
                                }
                            }
                            .addOnFailureListener { manager.cancel(rideId.hashCode()) }
                    }
                    .addOnFailureListener {
                        // If status cannot be verified, never show a possibly stale call.
                        manager.cancel(rideId.hashCode())
                    }
            }
            .addOnFailureListener {
                // If online status cannot be verified, suppress the notification.
                getSystemService(NotificationManager::class.java).cancel(rideId.hashCode())
            }
    }

    private fun showRideNotification(title: String, body: String, rideId: String?) {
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
        val openApp = PendingIntent.getActivity(
            this, rideId?.hashCode() ?: 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("openIncomingRide", true)
                putExtra("incomingRideId", rideId)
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
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .setFullScreenIntent(openApp, true)
            .build()
        manager.notify(rideId?.hashCode() ?: System.currentTimeMillis().toInt(), notification)
    }

    companion object {
        private const val CHANNEL_ID = "mezitli_new_ride_alerts_v4"
    }
}
