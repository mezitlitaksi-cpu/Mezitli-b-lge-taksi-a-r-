package com.mezitlibolgetaksi.musteri

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

class MainActivity : Activity() {
    private val bg = Color.rgb(12, 15, 20)
    private val panel = Color.rgb(25, 30, 38)
    private val gold = Color.rgb(238, 184, 75)
    private val muted = Color.rgb(157, 166, 178)
    private lateinit var locationLabel: TextView
    private lateinit var destination: EditText
    private lateinit var mapView: MapView
    private lateinit var locationOverlay: MyLocationNewOverlay
    private lateinit var rideStatusLabel: TextView
    private var pickupLocation: Location? = null
    private var rideListener: ListenerRegistration? = null
    private var currentRideId: String? = null

    override fun onResume() {
        super.onResume()
        if (::mapView.isInitialized) mapView.onResume()
        if (::locationOverlay.isInitialized && hasLocationPermission()) locationOverlay.enableMyLocation()
    }

    override fun onPause() {
        if (::locationOverlay.isInitialized) locationOverlay.disableMyLocation()
        if (::mapView.isInitialized) mapView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::locationOverlay.isInitialized) locationOverlay.disableMyLocation()
        if (::mapView.isInitialized) mapView.onDetach()
        rideListener?.remove()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        buildScreen()
        ensureCustomerSession()
    }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(20), dp(18), dp(20), dp(24))
        }
        val scroll = ScrollView(this).apply { addView(page) }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = TextView(this).apply {
            text = "MEZİTLİ  /  BÖLGE TAKSİ"
            textSize = 13f
            letterSpacing = .13f
            setTextColor(gold)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val spacer = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        val status = TextView(this).apply {
            text = "●  7/24"
            textSize = 11f
            setTextColor(Color.rgb(119, 204, 151))
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(Color.rgb(27, 54, 43), 30)
        }
        header.addView(brand)
        header.addView(spacer)
        header.addView(status)
        page.addView(header)

        page.addView(label("Gideceğin yere", 29f, Color.WHITE, true).apply {
            setPadding(0, dp(28), 0, dp(3))
        })
        page.addView(label("Taksi çağırmak artık çok kolay.", 14f, muted, false))
        page.addView(space(18))

        Configuration.getInstance().userAgentValue = packageName
        mapView = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(14.0)
            controller.setCenter(GeoPoint(36.745, 34.535))
            layoutParams = LinearLayout.LayoutParams(-1, dp(218))
            background = rounded(Color.rgb(30, 39, 47), 22)
            clipToOutline = true
        }
        locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView)
        mapView.overlays.add(locationOverlay)
        page.addView(mapView)
        page.addView(space(12))

        val locCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = rounded(panel, 16)
        }
        locCard.addView(label("ALINACAĞIN KONUM", 10f, muted, true))
        locationLabel = label("Konum henüz alınmadı", 15f, Color.WHITE, true).apply {
            setPadding(0, dp(7), 0, 0)
        }
        locCard.addView(locationLabel)
        val locButton = TextView(this).apply {
            text = "⌖   KONUMUMU BUL"
            textSize = 12f
            setTextColor(gold)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(13), 0, 0)
            setOnClickListener { getMyLocation() }
        }
        locCard.addView(locButton)
        page.addView(locCard)

        page.addView(space(14))
        val destCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(10))
            background = rounded(panel, 16)
        }
        destCard.addView(label("GİDECEĞİN YER", 10f, muted, true))
        destination = EditText(this).apply {
            hint = "Adres veya yer adı yaz"
            setHintTextColor(Color.rgb(115, 125, 138))
            setTextColor(Color.WHITE)
            textSize = 15f
            isSingleLine = true
            background = null
            setPadding(0, dp(7), 0, dp(5))
        }
        destCard.addView(destination)
        page.addView(destCard)
        page.addView(space(20))

        val call = Button(this).apply {
            text = "TAKSİ ÇAĞIR     ›"
            textSize = 16f
            letterSpacing = .06f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.rgb(24, 25, 27))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(255, 211, 116), gold, Color.rgb(211, 148, 45))
            ).apply { cornerRadius = dp(17).toFloat() }
            isAllCaps = false
            setPadding(0, dp(9), 0, dp(9))
            setOnClickListener { requestTaxi() }
        }
        page.addView(call, LinearLayout.LayoutParams(-1, dp(58)))
        page.addView(space(13))

        page.addView(label("GÜVENLİ • HIZLI • YAKININDA", 10f, muted, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = .12f
        })
        page.addView(space(22))
        page.addView(label("Çağrı durumun", 18f, Color.WHITE, true))
        rideStatusLabel = label("Hesap bağlantısı hazırlanıyor...", 13f, muted, false).apply {
            setPadding(0, dp(6), 0, 0)
        }
        page.addView(rideStatusLabel)

        setContentView(scroll)
    }

    private fun ensureCustomerSession() {
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser != null) {
            rideStatusLabel.text = "Firebase bağlantısı hazır."
            return
        }
        auth.signInAnonymously()
            .addOnSuccessListener { rideStatusLabel.text = "Güvenli müşteri oturumu açıldı." }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Bağlantı kurulamadı: ${error.localizedMessage ?: "Tekrar deneyin"}"
            }
    }

    private fun requestTaxi() {
        val address = destination.text.toString().trim()
        if (address.isEmpty()) {
            destination.error = "Lütfen gideceğin yeri yaz"
            destination.requestFocus()
            return
        }
        val pickup = pickupLocation
        if (pickup == null) {
            rideStatusLabel.text = "Önce konumunu bulmalısın."
            getMyLocation()
            return
        }
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            rideStatusLabel.text = "Güvenli bağlantı hazırlanıyor. Biraz sonra tekrar dene."
            ensureCustomerSession()
            return
        }
        if (currentRideId != null) {
            rideStatusLabel.text = "Zaten açık bir taksi çağrın var."
            return
        }
        rideStatusLabel.text = "Taksi çağrısı gönderiliyor..."
        val data = hashMapOf<String, Any?>(
            "customerId" to user.uid,
            "pickup" to mapOf("latitude" to pickup.latitude, "longitude" to pickup.longitude),
            "destination" to address,
            "status" to "pending",
            "driverId" to null,
            "createdAt" to FieldValue.serverTimestamp()
        )
        FirebaseFirestore.getInstance().collection("rideRequests").add(data)
            .addOnSuccessListener { document ->
                currentRideId = document.id
                rideStatusLabel.text = "Taksi aranıyor. Sürücü yanıtı bekleniyor..."
                rideListener?.remove()
                rideListener = document.addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        rideStatusLabel.text = "Çağrı durumu alınamadı: ${error.localizedMessage}"
                        return@addSnapshotListener
                    }
                    if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
                    when (snapshot.getString("status")) {
                        "pending" -> rideStatusLabel.text = "Yakındaki sürücüler aranıyor..."
                        "accepted" -> rideStatusLabel.text = "Taksi kabul edildi. Sürücün yola çıkıyor."
                        "arrived" -> rideStatusLabel.text = "Sürücün geldi."
                        "inProgress" -> rideStatusLabel.text = "Yolculuğun başladı."
                        "completed" -> {
                            rideStatusLabel.text = "Yolculuk tamamlandı."
                            currentRideId = null
                            rideListener?.remove()
                        }
                        "cancelled" -> {
                            rideStatusLabel.text = "Çağrı iptal edildi."
                            currentRideId = null
                            rideListener?.remove()
                        }
                    }
                }
            }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Çağrı gönderilemedi: ${error.localizedMessage ?: "Bağlantını kontrol et"}"
            }
    }

    private fun hasLocationPermission(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun getMyLocation() {
        if (!hasLocationPermission()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 41)
            return
        }
        try {
            locationOverlay.enableMyLocation()
            locationLabel.text = "Konum aranıyor..."
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = manager.getProviders(true)
            var best: Location? = null
            for (provider in providers) {
                val candidate = manager.getLastKnownLocation(provider) ?: continue
                if (best == null || candidate.accuracy < best!!.accuracy) best = candidate
            }
            if (best != null) {
                pickupLocation = best
                locationLabel.text = String.format(Locale.getDefault(), "Konum alındı  •  %.5f, %.5f", best!!.latitude, best!!.longitude)
                mapView.controller.animateTo(GeoPoint(best!!.latitude, best!!.longitude))
                mapView.controller.setZoom(17.0)
            } else {
                locationLabel.text = "Konum bulunamadı. GPS'i açıp tekrar dene."
            }
        } catch (_: SecurityException) {
            Toast.makeText(this, "Konum izni gerekli", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            locationLabel.text = "Konum şu anda alınamadı."
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) getMyLocation()
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun space(height: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

}