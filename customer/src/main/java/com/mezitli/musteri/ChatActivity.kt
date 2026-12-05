package com.mezitlibolgetaksi.musteri

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

class ChatActivity : Activity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private val db by lazy { FirebaseFirestore.getInstance() }
    private var listener: ListenerRegistration? = null
    private lateinit var messages: LinearLayout
    private lateinit var input: EditText
    private lateinit var scroll: ScrollView
    private var rideId: String = ""
    private val gold = Color.rgb(246, 190, 79)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rideId = intent.getStringExtra("rideId").orEmpty()
        if (rideId.isBlank() || FirebaseAuth.getInstance().currentUser == null) {
            Toast.makeText(this, "Mesajlaşma oturumu bulunamadı.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        window.statusBarColor = Color.rgb(12, 16, 22)
        window.navigationBarColor = Color.rgb(12, 16, 22)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(Color.rgb(12, 16, 22))
        }
        val heading = TextView(this).apply {
            text = "YOLCULUK MESAJLARI"
            textSize = 18f
            setTextColor(gold)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        root.addView(heading)
        scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.rgb(20, 26, 34))
        }
        messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
        }
        scroll.addView(messages)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        input = EditText(this).apply {
            hint = "Mesajını yaz..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            textSize = 15f
            maxLines = 4
            background = GradientDrawable().apply {
                setColor(Color.rgb(35, 43, 54))
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val send = Button(this).apply {
            text = "GÖNDER"
            isAllCaps = false
            setTextColor(Color.rgb(20, 24, 30))
            background = GradientDrawable().apply {
                setColor(gold)
                cornerRadius = dp(13).toFloat()
            }
            setOnClickListener { sendMessage() }
        }
        composer.addView(send, LinearLayout.LayoutParams(dp(104), dp(50)).apply {
            marginStart = dp(8)
        })
        root.addView(composer)
        setContentView(root)
        observeMessages()
    }

    private fun observeMessages() {
        listener?.remove()
        listener = db.collection("rideRequests").document(rideId)
            .collection("messages").orderBy("createdAt")
            .addSnapshotListener(this) { snapshot, error ->
                if (error != null) {
                    Toast.makeText(this, "Mesajlar yüklenemedi: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                    return@addSnapshotListener
                }
                val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@addSnapshotListener
                messages.removeAllViews()
                snapshot?.documents?.forEach { doc ->
                    val sender = doc.getString("senderId").orEmpty()
                    val body = doc.getString("text").orEmpty()
                    if (body.isBlank()) return@forEach
                    val mine = sender == uid
                    val bubble = TextView(this).apply {
                        text = body
                        textSize = 15f
                        setTextColor(Color.WHITE)
                        setPadding(dp(13), dp(10), dp(13), dp(10))
                        background = GradientDrawable().apply {
                            setColor(if (mine) Color.rgb(35, 104, 84) else Color.rgb(48, 57, 69))
                            cornerRadius = dp(15).toFloat()
                        }
                    }
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = if (mine) Gravity.END else Gravity.START
                        setPadding(0, dp(4), 0, dp(4))
                        addView(bubble, LinearLayout.LayoutParams(-2, -2).apply {
                            width = (resources.displayMetrics.widthPixels * .76f).toInt()
                        })
                    }
                    messages.addView(row)
                }
                scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
            }
    }

    private fun sendMessage() {
        val body = input.text.toString().trim()
        if (body.isBlank()) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        input.isEnabled = false
        val data = hashMapOf<String, Any>(
            "senderId" to uid,
            "text" to body,
            "createdAt" to FieldValue.serverTimestamp()
        )
        db.collection("rideRequests").document(rideId).collection("messages")
            .add(data)
            .addOnSuccessListener {
                input.text.clear()
                input.isEnabled = true
                input.requestFocus()
            }
            .addOnFailureListener { error ->
                input.isEnabled = true
                Toast.makeText(this, "Mesaj gönderilemedi: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            }
    }

    override fun onDestroy() {
        listener?.remove()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
