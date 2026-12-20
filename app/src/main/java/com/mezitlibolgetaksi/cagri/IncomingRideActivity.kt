package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Locale

class IncomingRideActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var remainingSeconds = 30
    private lateinit var countdown: TextView
    private lateinit var acceptButton: TextView
    private var rideId: String = ""
    private var accepting = false

    private val countdownTask = object : Runnable {
        override fun run() {
            if (isFinishing) return
            remainingSeconds--
            if (remainingSeconds <= 0) {
                closeRideAlert()
                return
            }
            if (::countdown.isInitialized) countdown.text = "ÇAĞRI SÜRESİ  •  00:%02d".format(remainingSeconds)
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.rgb(8, 18, 32)
        window.navigationBarColor = Color.rgb(8, 18, 32)

        rideId = intent.getStringExtra(EXTRA_RIDE_ID).orEmpty()
        if (rideId.isBlank()) {
            finish()
            return
        }
        renderLoading()
        loadRide()
        handler.postDelayed(countdownTask, 1000L)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int, stroke: Int = Color.TRANSPARENT) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create(
                if (bold) "sans-serif-bold" else "sans-serif-medium",
                if (bold) Typeface.BOLD else Typeface.NORMAL
            )
            includeFontPadding = false
        }

    private fun renderLoading() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(28), dp(24), dp(28))
            setBackgroundColor(Color.rgb(246, 248, 251))
        }
        root.addView(label("MERSİGO", 15f, Color.rgb(255, 195, 65), true).apply {
            letterSpacing = .18f
            gravity = Gravity.CENTER
        })
        root.addView(label("YENİ YOLCULUK ÇAĞRISI", 23f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(20))
        })
        root.addView(label("Yolculuk bilgileri alınıyor…", 15f, Color.rgb(198, 213, 231)).apply {
            gravity = Gravity.CENTER
        })
        setContentView(root)
    }

    private fun loadRide() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            closeRideAlert()
            return
        }
        val db = FirebaseFirestore.getInstance()
        db.collection("drivers").document(uid).get()
            .addOnSuccessListener { driver ->
                if (!driver.exists() || driver.getBoolean("isOnline") != true ||
                    driver.getString("approvalStatus") != "approved") {
                    closeRideAlert()
                    return@addOnSuccessListener
                }
                db.collection("rideRequests").document(rideId).get()
                    .addOnSuccessListener { ride ->
                        val target = ride.getString("targetDriverId")
                        if (!ride.exists() || ride.getString("status") != "pending" ||
                            (!target.isNullOrBlank() && target != uid)) {
                            closeRideAlert()
                            return@addOnSuccessListener
                        }
                        renderRide(ride, uid)
                    }
                    .addOnFailureListener { closeRideAlert() }
            }
            .addOnFailureListener { closeRideAlert() }
    }

    private fun renderRide(ride: com.google.firebase.firestore.DocumentSnapshot, uid: String) {
        val pickup = ride.get("pickup") as? Map<*, *>
        val pickupAddress = ride.getString("pickupAddress")
            ?: pickup?.get("address") as? String
            ?: listOfNotNull(pickup?.get("latitude"), pickup?.get("longitude"))
                .takeIf { it.isNotEmpty() }?.joinToString(", ")
            ?: "Alış konumu haritada gösterilecek"
        val destination = ride.getString("destination")?.takeIf { it.isNotBlank() } ?: "Varış noktası belirtilmedi"
        val customer = ride.getString("customerName")?.takeIf { it.isNotBlank() } ?: "Yolcu"
        val fare = (ride.get("estimatedFare") as? Number)?.toLong()
        val distance = (ride.get("distanceKm") as? Number)?.toDouble()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(26), dp(22), dp(26))
            setBackgroundColor(Color.rgb(8, 18, 32))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(20))
            background = rounded(Color.WHITE, 22, Color.rgb(229, 235, 242))
            elevation = dp(14).toFloat()
        }
        card.addView(label("MERSİGO  ·  YENİ ÇAĞRI", 11f, Color.rgb(119, 133, 151), true).apply {
            gravity = Gravity.CENTER
            letterSpacing = .12f
        })
        card.addView(label("Yeni yolculuk talebi", 24f, Color.rgb(28, 40, 56), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(6))
        })
        card.addView(label(customer, 14f, Color.rgb(105, 119, 137)).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        })
        addLocation(card, "ALIŞ NOKTASI", pickupAddress, Color.rgb(69, 205, 154))
        val divider = View(this).apply { setBackgroundColor(Color.rgb(232, 237, 243)) }
        card.addView(divider, LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(15); bottomMargin = dp(15)
        })
        addLocation(card, "VARIŞ NOKTASI", destination, Color.rgb(255, 198, 70))
        val details = buildList {
            if (distance != null && distance > 0) add("%.1f km".format(Locale("tr", "TR"), distance))
            if (fare != null) add("%,d TL".format(Locale("tr", "TR"), fare))
        }.joinToString("  •  ")
        if (details.isNotBlank()) {
            card.addView(label(details, 17f, Color.rgb(28, 40, 56), true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(20), 0, dp(4))
            })
        }
        countdown = label("ÇAĞRI SÜRESİ  ·  00:30", 12f, Color.rgb(105, 119, 137), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(15))
        }
        card.addView(countdown)
        acceptButton = label("YOLCULUĞU KABUL ET", 16f, Color.rgb(31, 43, 58), true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(18), dp(12), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(255, 214, 112), Color.rgb(255, 194, 75))
            ).apply {
                cornerRadius = dp(14).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { acceptRide(uid) }
        }
        card.addView(acceptButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(card, LinearLayout.LayoutParams(-1, -2))
        root.addView(label("Çağrı süresi dolduğunda pencere kapanır.", 12f, Color.rgb(119, 133, 151)).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        })
        setContentView(root)
    }

    private fun addLocation(parent: LinearLayout, heading: String, address: String, accent: Int) {
        parent.addView(label(heading, 10f, accent, true).apply { letterSpacing = .12f })
        parent.addView(label(address, 16f, Color.rgb(35, 48, 65), true).apply {
            setPadding(0, dp(7), 0, 0)
            maxLines = 3
        })
    }

    private fun acceptRide(uid: String) {
        if (accepting) return
        accepting = true
        acceptButton.isEnabled = false
        acceptButton.alpha = .65f
        acceptButton.text = "ÇAĞRI KONTROL EDİLİYOR…"
        val db = FirebaseFirestore.getInstance()
        db.collection("drivers").document(uid).get()
            .addOnSuccessListener { driver ->
                if (!driver.exists() || driver.getBoolean("isOnline") != true ||
                    driver.getString("approvalStatus") != "approved") {
                    showUnavailable()
                    return@addOnSuccessListener
                }
                val rideRef = db.collection("rideRequests").document(rideId)
                rideRef.get().addOnSuccessListener { ride ->
                    val target = ride.getString("targetDriverId")
                    if (!ride.exists() || ride.getString("status") != "pending" ||
                        (!target.isNullOrBlank() && target != uid)) {
                        showUnavailable()
                        return@addOnSuccessListener
                    }
                    rideRef.update(
                        mapOf(
                            "driverId" to uid,
                            "status" to "accepted",
                            "acceptedAt" to FieldValue.serverTimestamp()
                        )
                    ).addOnSuccessListener {
                        handler.removeCallbacks(countdownTask)
                        getSystemService(NotificationManager::class.java).cancel(rideId.hashCode())
                        startActivity(Intent(this, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(EXTRA_ACCEPTED_RIDE_ID, rideId)
                        })
                        finish()
                    }.addOnFailureListener { showUnavailable() }
                }.addOnFailureListener { showUnavailable() }
            }
            .addOnFailureListener { showUnavailable() }
    }

    private fun showUnavailable() {
        if (isFinishing) return
        accepting = false
        if (::acceptButton.isInitialized) {
            acceptButton.isEnabled = false
            acceptButton.text = "BU ÇAĞRI ARTIK UYGUN DEĞİL"
        }
        handler.postDelayed({ closeRideAlert() }, 1300L)
    }

    private fun closeRideAlert() {
        handler.removeCallbacks(countdownTask)
        getSystemService(NotificationManager::class.java).cancel(rideId.hashCode())
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RIDE_ID = "mersigo.extra.RIDE_ID"
        const val EXTRA_ACCEPTED_RIDE_ID = "mersigo.extra.ACCEPTED_RIDE_ID"
    }
}
