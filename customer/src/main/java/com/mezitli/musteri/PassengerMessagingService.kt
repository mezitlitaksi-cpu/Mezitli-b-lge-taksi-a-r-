package com.mersigo.yolcu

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

class PassengerMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        saveToken(uid, token)
    }

    private fun saveToken(uid: String, token: String) {
        if (token.isBlank()) return
        FirebaseFirestore.getInstance().collection("users").document(uid).set(
            mapOf(
                "fcmTokens" to FieldValue.arrayUnion(token),
                "fcmTokenUpdatedAt" to FieldValue.serverTimestamp()
            ),
            com.google.firebase.firestore.SetOptions.merge()
        )
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (message.data["action"] != "chatMessage") return
        val rideId = message.data["rideId"].orEmpty()
        val messageId = message.data["messageId"].orEmpty()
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
                description = "Sürücü ve yolcu arasındaki yeni mesaj bildirimleri"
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
                putExtra(RideChatActivity.EXTRA_ROLE, "passenger")
                putExtra(RideChatActivity.EXTRA_PEER_NAME, "MERSİGO Sürücü")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("MERSİGO • Yeni mesaj")
            .setContentText("Sürücünüzden yeni bir mesajınız var.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openChat)
            .build()
        manager.notify(messageId.hashCode(), notification)
    }
}
