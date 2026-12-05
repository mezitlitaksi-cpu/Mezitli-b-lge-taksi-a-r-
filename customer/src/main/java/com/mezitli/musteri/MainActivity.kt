package com.mezitlibolgetaksi.musteri

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.ktx.Firebase
import com.google.firebase.remoteconfig.ktx.remoteConfig
import com.google.firebase.remoteconfig.ktx.remoteConfigSettings

class MainActivity : Activity() {
    private val bg = Color.rgb(12, 16, 22)
    private val panel = Color.rgb(25, 31, 40)
    private val field = Color.rgb(38, 45, 55)
    private val gold = Color.rgb(246, 190, 79)
    private val muted = Color.rgb(165, 174, 186)
    private lateinit var locationLabel: TextView
    private lateinit var destination: EditText
    private lateinit var mapView: MapView
    private lateinit var locationOverlay: MyLocationNewOverlay
    private lateinit var rideStatusLabel: TextView
    private var pickupLocation: Location? = null
    private var rideListener: ListenerRegistration? = null
    private var currentRideId: String? = null
    private var driverMarker: Marker? = null
    private var latestDriverLatitude: Double? = null
    private var latestDriverLongitude: Double? = null
    private lateinit var driverActions: LinearLayout
    private lateinit var phoneButton: Button
    private var businessPhone: String = ""

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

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
        driverMarker?.let { mapView.overlays.remove(it) }
        driverMarker = null
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        buildScreen()
        loadBusinessPhone()
        ensureCustomerSession()
    }

    // Uber-style map-first home: the map fills the screen and the ride controls float above it.
    private fun buildScreen() {
        Configuration.getInstance().userAgentValue = packageName

        val root = FrameLayout(this).apply { setBackgroundColor(bg) }

        mapView = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(14.5)
            controller.setCenter(GeoPoint(36.745, 34.535))
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView)
        locationOverlay.setDirectionArrow(createBlueDirectionArrow(), createBlueDirectionArrow())
        mapView.overlays.add(locationOverlay)
        root.addView(mapView)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(11), dp(15), dp(11))
            background = rounded(Color.rgb(20, 26, 34), 18)
            elevation = dp(7).toFloat()
        }
        val brandColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandColumn.addView(label("MERSİN BÖLGE TAKSİ", 16f, Color.WHITE, true))
        brandColumn.addView(label("Güvenli yolculuk, kolay ulaşım", 11f, muted, false).apply {
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(brandColumn, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(label("●  7/24", 11f, Color.rgb(133, 222, 164), true).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = rounded(Color.rgb(32, 63, 49), 30)
        })
        val languageButton = Button(this).apply {
            text = "🌐"
            textSize = 16f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(42, 50, 62), 12)
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { dilSeciminiGoster() }
        }
        header.addView(languageButton, LinearLayout.LayoutParams(dp(48), dp(42)).apply {
            marginStart = dp(8)
        })
        val headerParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
        headerParams.setMargins(dp(14), dp(12), dp(14), 0)
        root.addView(header, headerParams)

        val locateButton = TextView(this).apply {
            text = "⌖"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(29, 36, 46), 30)
            elevation = dp(8).toFloat()
            setOnClickListener { getMyLocation() }
        }
        val locateParams = FrameLayout.LayoutParams(dp(52), dp(52), Gravity.END or Gravity.BOTTOM)
        locateParams.setMargins(0, 0, dp(18), dp(330))
        root.addView(locateButton, locateParams)

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(17), dp(18), dp(16))
            background = rounded(panel, 25)
            elevation = dp(12).toFloat()
        }
        val handle = View(this).apply {
            background = rounded(Color.rgb(91, 101, 114), 10)
        }
        val handleParams = LinearLayout.LayoutParams(dp(42), dp(4))
        handleParams.gravity = Gravity.CENTER
        sheet.addView(handle, handleParams)

        sheet.addView(label("Nereye gitmek istersin?", 21f, Color.WHITE, true).apply {
            setPadding(0, dp(12), 0, dp(12))
        })

        val pickupCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = rounded(field, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener { getMyLocation() }
        }
        pickupCard.addView(label("●  ALINACAĞIN KONUM", 10f, Color.rgb(128, 211, 158), true))
        locationLabel = label("Konumunu belirlemek için dokun", 14f, Color.WHITE, true).apply {
            setPadding(dp(17), dp(5), 0, 0)
        }
        pickupCard.addView(locationLabel)
        sheet.addView(pickupCard, LinearLayout.LayoutParams(-1, -2))

        sheet.addView(space(9))
        val destinationCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(9), dp(13), dp(7))
            background = rounded(field, 14)
        }
        destinationCard.addView(label("●  GİDECEĞİN YER", 10f, gold, true))
        destination = EditText(this).apply {
            hint = "Adres veya yer adı yaz"
            setHintTextColor(Color.rgb(142, 151, 163))
            setTextColor(Color.WHITE)
            textSize = 15f
            isSingleLine = true
            background = null
            setPadding(dp(17), dp(4), 0, dp(2))
        }
        destinationCard.addView(destination)
        sheet.addView(destinationCard, LinearLayout.LayoutParams(-1, -2))

        sheet.addView(space(11))
        val call = Button(this).apply {
            text = "TAKSİ ÇAĞIR   ›"
            textSize = 15f
            letterSpacing = .04f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.rgb(25, 27, 30))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(255, 215, 132), gold, Color.rgb(221, 157, 54))
            ).apply { cornerRadius = dp(15).toFloat() }
            isAllCaps = false
            setOnClickListener { requestTaxi() }
        }
        sheet.addView(call, LinearLayout.LayoutParams(-1, dp(52)))

        driverActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        phoneButton = Button(this).apply {
            text = "TELEFONLA ARA"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { openBusinessDialer() }
        }
        val navigationButton = Button(this).apply {
            text = "SÜRÜCÜYE NAVİGASYON"
            isAllCaps = false
            setOnClickListener { navigateToDriver() }
        }
        val chatButton = Button(this).apply {
            text = "MESAJLAŞ"
            isAllCaps = false
            setOnClickListener {
                val rideId = currentRideId
                if (rideId.isNullOrBlank()) {
                    Toast.makeText(this@MainActivity, "Önce sürücü çağrını kabul etmeli.", Toast.LENGTH_SHORT).show()
                } else {
                    startActivity(Intent(this@MainActivity, ChatActivity::class.java).putExtra("rideId", rideId))
                }
            }
        }
        phoneButton.text = "İŞLETMEYİ ARA"
        driverActions.addView(phoneButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        driverActions.addView(navigationButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        driverActions.addView(chatButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        sheet.addView(driverActions)

        rideStatusLabel = label("Bağlantı hazırlanıyor...", 12f, muted, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        sheet.addView(rideStatusLabel)

        val sheetParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        sheetParams.setMargins(dp(12), 0, dp(12), dp(12))
        root.addView(sheet, sheetParams)

        setContentView(root)
    }

    private fun dilSeciminiGoster() {
        val selected = AppLanguage.codes.indexOf(AppLanguage.current(this)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Uygulama dili")
            .setSingleChoiceItems(AppLanguage.names, selected) { dialog, which ->
                AppLanguage.save(this, AppLanguage.codes[which])
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("İPTAL", null)
            .show()
    }

    private fun ensureCustomerSession() {
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser != null) {
            rideStatusLabel.text = "Bağlantı hazır • Taksi çağırabilirsin"
            return
        }
        auth.signInAnonymously()
            .addOnSuccessListener { rideStatusLabel.text = "Güvenli bağlantı hazır • Taksi çağırabilirsin" }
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
            rideStatusLabel.text = "Önce konumunu belirlemelisin."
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
                    val rideStatus = snapshot.getString("status")
                    when (rideStatus) {
                        "pending" -> rideStatusLabel.text = "Yakındaki sürücüler aranıyor..."
                        "accepted" -> rideStatusLabel.text = "Taksi kabul edildi. Sürücün yola çıkıyor."
                        "arrived" -> rideStatusLabel.text = "Sürücün geldi."
                        "inProgress" -> rideStatusLabel.text = "Yolculuğun başladı."
                        "completed" -> {
                            rideStatusLabel.text = "Yolculuk tamamlandı."
                            currentRideId = null
                            driverMarker?.let { mapView.overlays.remove(it) }
                            driverMarker = null
                            latestDriverLatitude = null
                            latestDriverLongitude = null
                            driverActions.visibility = View.GONE
                            rideListener?.remove()
                        }
                        "cancelled" -> {
                            rideStatusLabel.text = "Çağrı iptal edildi."
                            currentRideId = null
                            driverMarker?.let { mapView.overlays.remove(it) }
                            driverMarker = null
                            rideListener?.remove()
                        }
                    }
                    if (rideStatus in listOf("accepted", "arrived", "inProgress")) {
                        driverActions.visibility = View.VISIBLE
                        updateDriverMarker(snapshot.get("driverLocation") as? Map<*, *>)
                    } else {
                        driverActions.visibility = View.GONE
                    }
                }
            }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Çağrı gönderilemedi: ${error.localizedMessage ?: "Bağlantını kontrol et"}"
            }
    }

    private fun updateDriverMarker(location: Map<*, *>?) {
        val latitude = (location?.get("latitude") as? Number)?.toDouble() ?: return
        val longitude = (location?.get("longitude") as? Number)?.toDouble() ?: return
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return

        latestDriverLatitude = latitude
        latestDriverLongitude = longitude
        val point = GeoPoint(latitude, longitude)
        val marker = driverMarker ?: Marker(mapView).also { newMarker ->
            newMarker.title = "Sürücünüz"
            newMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            newMarker.icon = BitmapDrawable(resources, createBlueDirectionArrow())
            mapView.overlays.add(newMarker)
            driverMarker = newMarker
        }
        marker.position = point
        mapView.invalidate()
    }

    private fun loadBusinessPhone() {
        val remoteConfig = Firebase.remoteConfig
        // İlk yayınlanan işletme numarasını hemen alabilmek için kurulum sırasında önbelleği bekletme.
        val settings = remoteConfigSettings { minimumFetchIntervalInSeconds = 0 }
        remoteConfig.setConfigSettingsAsync(settings).addOnCompleteListener(this) { settingsTask ->
            if (!settingsTask.isSuccessful) {
                rideStatusLabel.text = "Telefon ayarı yüklenemedi: Firebase ayarlarını kontrol et."
                return@addOnCompleteListener
            }
            remoteConfig.setDefaultsAsync(mapOf("business_phone" to "")).addOnCompleteListener(this) { defaultsTask ->
                if (!defaultsTask.isSuccessful) {
                    rideStatusLabel.text = "Telefon ayarı hazırlanamadı."
                    return@addOnCompleteListener
                }
                remoteConfig.fetchAndActivate().addOnCompleteListener(this) { task ->
                    if (task.isSuccessful) {
                        businessPhone = remoteConfig.getString("business_phone").trim()
                        phoneButton.isEnabled = businessPhone.isNotBlank()
                        if (businessPhone.isBlank()) {
                            rideStatusLabel.text = "İşletme telefonu Firebase'de boş. business_phone değerini kontrol et."
                        }
                    } else {
                        phoneButton.isEnabled = false
                        rideStatusLabel.text = "İşletme telefonu alınamadı: ${task.exception?.localizedMessage ?: "Bağlantıyı kontrol et"}"
                    }
                }
            }
        }
    }

    private fun openBusinessDialer() {
        if (businessPhone.isBlank()) {
            Toast.makeText(this, "İşletme telefonu henüz ayarlanmamış.", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$businessPhone"))
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Telefon uygulaması açılamadı.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun navigateToDriver() {
        val latitude = latestDriverLatitude
        val longitude = latestDriverLongitude
        if (latitude == null || longitude == null) {
            Toast.makeText(this, "Sürücünün konumu henüz alınmadı.", Toast.LENGTH_SHORT).show()
            return
        }
        val navigationIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$latitude,$longitude"))
            .setPackage("com.google.android.apps.maps")
        try {
            startActivity(navigationIntent)
        } catch (_: Exception) {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$latitude,$longitude"))
            try {
                startActivity(browserIntent)
            } catch (_: Exception) {
                Toast.makeText(this, "Navigasyon açılamadı.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // High-contrast blue navigation arrow, clearly visible on the light OSM map.
    private fun createBlueDirectionArrow(): Bitmap {
        val size = dp(48)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = size / 48f
        canvas.save()
        canvas.scale(scale, scale)

        val arrow = Path().apply {
            moveTo(24f, 3f)
            lineTo(43f, 43f)
            lineTo(24f, 33f)
            lineTo(5f, 43f)
            close()
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(25, 118, 255)
            style = Paint.Style.FILL
        }
        canvas.drawPath(arrow, outline)
        canvas.drawPath(arrow, fill)
        canvas.restore()
        return bitmap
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
