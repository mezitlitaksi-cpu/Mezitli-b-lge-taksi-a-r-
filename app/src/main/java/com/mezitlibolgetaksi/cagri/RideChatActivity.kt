package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import java.util.Locale

class RideChatActivity : Activity() {
    companion object {
        const val EXTRA_RIDE_ID = "ride_chat_id"
        const val EXTRA_ROLE = "ride_chat_role"
        const val EXTRA_PEER_NAME = "ride_chat_peer_name"
    }

    private val navy = Color.rgb(10, 22, 38)
    private val surface = Color.rgb(19, 37, 59)
    private val blue = Color.rgb(25, 118, 255)
    private val white = Color.WHITE
    private val muted = Color.rgb(172, 193, 218)

    private lateinit var messageList: LinearLayout
    private lateinit var messageScroll: ScrollView
    private lateinit var composer: EditText
    private lateinit var sendButton: Button
    private lateinit var statusLabel: TextView
    private var messageListener: ListenerRegistration? = null
    private var rideListener: ListenerRegistration? = null
    private var canSend = false
    private var rideId = ""
    private var role = ""
    private var myUid = ""
    private var messageAnnouncementTts: TextToSpeech? = null
    private var messageAnnouncementReady = false
    private var initialMessagesLoaded = false
    private var lastMessageAnnouncementAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = navy
        window.navigationBarColor = navy
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        rideId = intent.getStringExtra(EXTRA_RIDE_ID).orEmpty()
        role = intent.getStringExtra(EXTRA_ROLE).orEmpty()
        myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (rideId.isBlank() || myUid.isBlank() || role !in listOf("driver", "passenger")) {
            finish()
            return
        }

        buildChatScreen()
        messageAnnouncementTts = TextToSpeech(this) { status ->
            messageAnnouncementReady = status == TextToSpeech.SUCCESS &&
                (messageAnnouncementTts?.setLanguage(Locale("tr", "TR"))
                    ?: TextToSpeech.LANG_MISSING_DATA) >= TextToSpeech.LANG_AVAILABLE
        }
        val db = FirebaseFirestore.getInstance()
        val rideRef = db.collection("rideRequests").document(rideId)

        rideListener = rideRef.addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null || !snapshot.exists()) {
                statusLabel.text = "Yolculuk bilgisi alınamadı."
                canSend = false
                updateComposerState()
                return@addSnapshotListener
            }
            val customerId = snapshot.getString("customerId").orEmpty()
            val driverId = snapshot.getString("driverId").orEmpty()
            val isParticipant = if (role == "driver") driverId == myUid else customerId == myUid
            if (!isParticipant) {
                statusLabel.text = "Bu sohbet bu hesaba ait değil."
                canSend = false
                updateComposerState()
                composer.isEnabled = false
                finish()
                return@addSnapshotListener
            }
            val rideStatus = snapshot.getString("status").orEmpty()
            canSend = rideStatus in listOf("accepted", "arrived", "inProgress")
            statusLabel.text = when (rideStatus) {
                "accepted" -> "Sürücü ve yolcu arasında güvenli sohbet"
                "arrived" -> "Sürücü alış noktasında · Sohbet açık"
                "inProgress" -> "Yolculuk devam ediyor · Sohbet açık"
                "completed" -> "Yolculuk tamamlandı · Sohbet geçmişi"
                "cancelled" -> "Yolculuk iptal edildi · Sohbet geçmişi"
                else -> "Sohbet şu anda kapalı"
            }
            updateComposerState()
        }

        messageListener = rideRef.collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limitToLast(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    statusLabel.text = "Mesajlar alınamadı. Bağlantıyı kontrol edin."
                    return@addSnapshotListener
                }
                // İlk yüklemede eski mesajlar seslendirilmez; yalnızca sonradan gelen
                // karşı taraf mesajları, içerik okunmadan kısa bir sesli uyarı verir.
                if (!initialMessagesLoaded) {
                    initialMessagesLoaded = true
                } else {
                    snapshot?.documentChanges
                        ?.filter { it.type == com.google.firebase.firestore.DocumentChange.Type.ADDED }
                        ?.forEach { change ->
                            val senderId = change.document.getString("senderId").orEmpty()
                            val incomingText = change.document.getString("text").orEmpty()
                            if (senderId.isNotBlank() && senderId != myUid && incomingText.isNotBlank()) {
                                announceNewMessage()
                            }
                        }
                }
                messageList.removeAllViews()
                snapshot?.documents?.forEach { document ->
                    val text = document.getString("text").orEmpty()
                    val senderId = document.getString("senderId").orEmpty()
                    if (text.isNotBlank()) addMessageBubble(text, senderId == myUid)
                }
                messageScroll.post { messageScroll.fullScroll(ScrollView.FOCUS_DOWN) }
            }
    }

    private fun buildChatScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(10))
            setBackgroundColor(navy)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(9))
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 34f
            setTextColor(white)
            gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(42), dp(48)))
        val titleBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(TextView(this).apply {
            text = intent.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank {
                if (role == "driver") "Yolcu" else "MERSİGO Sürücü"
            }
            textSize = 17f
            setTextColor(white)
            typeface = Typeface.create("sans-serif-bold", Typeface.BOLD)
        })
        statusLabel = TextView(this).apply {
            text = "Güvenli sohbet hazırlanıyor..."
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(3), 0, 0)
        }
        titleBlock.addView(statusLabel)
        header.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(header)

        messageScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            background = rounded(surface, 18)
            setPadding(dp(9), dp(10), dp(9), dp(10))
        }
        messageList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        messageScroll.addView(messageList, android.widget.FrameLayout.LayoutParams(-1, -2))
        root.addView(messageScroll, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(4)
            bottomMargin = dp(10)
        })

        val composerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        composer = EditText(this).apply {
            hint = "Mesajını yaz..."
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            maxLines = 4
            minLines = 1
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            filters = arrayOf(InputFilter.LengthFilter(1000))
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = rounded(surface, 14)
        }
        composerRow.addView(composer, LinearLayout.LayoutParams(0, -2, 1f))
        sendButton = Button(this).apply {
            text = "GÖNDER"
            textSize = 11f
            isAllCaps = false
            setTextColor(white)
            typeface = Typeface.create("sans-serif-bold", Typeface.BOLD)
            background = rounded(blue, 13)
            setOnClickListener { sendMessage() }
        }
        composerRow.addView(sendButton, LinearLayout.LayoutParams(dp(88), dp(48)).apply {
            leftMargin = dp(7)
        })
        root.addView(composerRow)
        setContentView(root)
    }

    private fun sendMessage() {
        val message = composer.text.toString().trim()
        if (message.isBlank() || !canSend || myUid.isBlank()) return
        sendButton.isEnabled = false
        val senderName = if (role == "driver") "Sürücü" else "Yolcu"
        FirebaseFirestore.getInstance()
            .collection("rideRequests").document(rideId)
            .collection("messages")
            .add(
                mapOf(
                    "senderId" to myUid,
                    "senderRole" to role,
                    "senderName" to senderName,
                    "text" to message,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            .addOnSuccessListener {
                composer.setText("")
                updateComposerState()
            }
            .addOnFailureListener { error ->
                statusLabel.text = "Mesaj gönderilemedi: ${error.localizedMessage ?: "Bağlantıyı kontrol edin"}"
                updateComposerState()
            }
    }

    private fun announceNewMessage() {
        if (!messageAnnouncementReady) return
        val now = System.currentTimeMillis()
        if (now - lastMessageAnnouncementAt < 1200L) return
        lastMessageAnnouncementAt = now
        // Mesajın metni hiçbir zaman TTS'e verilmez.
        messageAnnouncementTts?.speak(
            "Yeni mesajınız var.",
            TextToSpeech.QUEUE_ADD,
            null,
            "mersigo_new_message_$now"
        )
    }

    private fun updateComposerState() {
        if (!::composer.isInitialized) return
        composer.isEnabled = canSend
        sendButton.isEnabled = canSend
        composer.alpha = if (canSend) 1f else 0.55f
        sendButton.alpha = if (canSend) 1f else 0.55f
    }

    private fun addMessageBubble(message: String, mine: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (mine) Gravity.END else Gravity.START
            setPadding(dp(3), dp(2), dp(3), dp(2))
        }
        val bubble = TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(white)
            maxWidth = dp(280)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(
                if (mine) Color.rgb(25, 104, 220) else Color.rgb(38, 57, 79),
                15
            )
        }
        row.addView(bubble, LinearLayout.LayoutParams(-2, -2))
        messageList.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(5)
        })
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        messageListener?.remove()
        rideListener?.remove()
        messageAnnouncementTts?.stop()
        messageAnnouncementTts?.shutdown()
        messageAnnouncementTts = null
        super.onDestroy()
    }
}
