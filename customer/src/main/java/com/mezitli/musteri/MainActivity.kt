package com.mezitlibolgetaksi.musteri

import android.Manifest
import android.app.Activity
import android.content.Context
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
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.ceil
import org.json.JSONArray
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

class MainActivity : Activity() {
    private val bg = Color.rgb(12, 16, 22)
    private val panel = Color.rgb(25, 31, 40)
    private val field = Color.rgb(38, 45, 55)
    private val gold = Color.rgb(246, 190, 79)
    private val muted = Color.rgb(165, 174, 186)
    private lateinit var locationLabel: TextView
    private lateinit var destination: EditText
    private lateinit var customerPhone: EditText
    private lateinit var fareLabel: TextView
    private var estimatedFare: Int? = null
    private var estimatedDistanceKm: Double? = null
    private var estimatedDestination: String? = null
    private var destinationCoordinates: Pair<Double, Double>? = null
    private lateinit var mapView: MapView
    private lateinit var locationOverlay: MyLocationNewOverlay
    private lateinit var rideStatusLabel: TextView
    private lateinit var cancelRideButton: Button
    private var pickupLocation: Location? = null
    private var rideListener: ListenerRegistration? = null
    private var currentRideId: String? = null
    private var driverMarker: Marker? = null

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
        ensureCustomerSession()
    }

    // Uber-style map-first home: the map fills the screen and the ride controls float above it.
    // Fresh map-first rider experience: bright, minimal and teal-accented.
    private fun buildScreen() {
        Configuration.getInstance().userAgentValue = packageName
        val teal = Color.rgb(0, 166, 153)
        val ink = Color.rgb(24, 39, 51)
        val mutedText = Color.rgb(111, 128, 139)
        val canvas = Color.rgb(245, 249, 249)
        window.statusBarColor = canvas
        window.navigationBarColor = Color.WHITE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR

        val root = FrameLayout(this).apply { setBackgroundColor(canvas) }
        mapView = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(15.0)
            controller.setCenter(GeoPoint(36.745, 34.535))
        }
        locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView)
        locationOverlay.setDirectionArrow(createBlueDirectionArrow(), createBlueDirectionArrow())
        mapView.overlays.add(locationOverlay)
        root.addView(mapView, FrameLayout.LayoutParams(-1, -1))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(Color.WHITE, 22)
            elevation = dp(9).toFloat()
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("MersinDri Rider", 18f, ink, true))
        brand.addView(label("MERSİN'DE YOLCULUĞUN KOLAY HALİ", 9f, mutedText, true).apply {
            letterSpacing = .08f
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(label("7/24", 11f, teal, true).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.rgb(230, 247, 245), 18)
        })
        root.addView(header, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(14), dp(12), dp(14), 0)
        })

        val mapPill = label("●  ALIŞ NOKTASI", 10f, teal, true).apply {
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(Color.WHITE, 18)
            elevation = dp(5).toFloat()
        }
        root.addView(mapPill, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(82)
        })
        val locateButton = TextView(this).apply {
            text = "⌖"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(ink)
            background = rounded(Color.WHITE, 28)
            elevation = dp(8).toFloat()
            setOnClickListener { getMyLocation() }
            contentDescription = "Konumuma git"
        }
        root.addView(locateButton, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, dp(18), dp(500))
        })

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(19), dp(15), dp(19), dp(17))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadii = floatArrayOf(dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(),
                    dp(28).toFloat(), 0f, 0f, 0f, 0f)
            }
            elevation = dp(18).toFloat()
        }
        val handle = View(this).apply { background = rounded(Color.rgb(216, 226, 228), 6) }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(42), dp(4)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(14)
        })
        sheet.addView(label("Nereye gidelim?", 23f, ink, true))
        sheet.addView(label("Alış noktanı ve varış adresini belirle.", 12f, mutedText, false).apply {
            setPadding(0, dp(4), 0, dp(15))
        })

        val routeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.rgb(246, 249, 250), 18)
        }
        val pickupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pickupRow.addView(label("●", 16f, teal, true))
        val pickupColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, 0, 0)
        }
        pickupColumn.addView(label("ALIŞ NOKTASI", 9f, mutedText, true))
        locationLabel = label("Konumunu belirlemek için dokun", 13f, ink, true).apply {
            setPadding(0, dp(3), 0, 0)
        }
        pickupColumn.addView(locationLabel)
        pickupRow.addView(pickupColumn, LinearLayout.LayoutParams(0, -2, 1f))
        pickupRow.setOnClickListener { getMyLocation() }
        routeCard.addView(pickupRow)
        val routeLine = View(this).apply { setBackgroundColor(Color.rgb(215, 226, 228)) }
        routeCard.addView(routeLine, LinearLayout.LayoutParams(dp(1), dp(18)).apply {
            leftMargin = dp(7)
            topMargin = dp(5)
            bottomMargin = dp(5)
        })
        val destinationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        destinationRow.addView(label("●", 16f, Color.rgb(235, 139, 62), true))
        destination = EditText(this).apply {
            hint = "Varış adresi"
            setHintTextColor(Color.rgb(145, 159, 166))
            setTextColor(ink)
            textSize = 15f
            isSingleLine = true
            background = null
            setPadding(dp(11), dp(7), 0, dp(7))
        }
        destinationRow.addView(destination, LinearLayout.LayoutParams(0, -2, 1f))
        routeCard.addView(destinationRow)
        sheet.addView(routeCard, LinearLayout.LayoutParams(-1, -2))

        val phoneRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(3), dp(14), dp(3))
            background = rounded(Color.rgb(246, 249, 250), 15)
        }
        phoneRow.addView(label("☎", 17f, teal, true))
        customerPhone = EditText(this).apply {
            hint = "Telefon numaran"
            setHintTextColor(Color.rgb(145, 159, 166))
            setTextColor(ink)
            textSize = 14f
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            background = null
            setPadding(dp(11), dp(10), 0, dp(10))
        }
        phoneRow.addView(customerPhone, LinearLayout.LayoutParams(0, -2, 1f))
        sheet.addView(phoneRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(9)
        })

        fareLabel = label("Ücretini yolculuk öncesi öğren", 12f, teal, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(7))
        }
        sheet.addView(fareLabel)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val calculateFareButton = Button(this).apply {
            text = "ÜCRETİ HESAPLA"
            textSize = 11f
            isAllCaps = false
            setTextColor(teal)
            background = rounded(Color.rgb(230, 247, 245), 14)
            setOnClickListener { calculateFare(this) }
        }
        actions.addView(calculateFareButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            rightMargin = dp(8)
        })
        val call = Button(this).apply {
            text = "TAKSİ ÇAĞIR  →"
            textSize = 13f
            letterSpacing = .01f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = rounded(teal, 14)
            isAllCaps = false
            setOnClickListener { requestTaxi() }
        }
        actions.addView(call, LinearLayout.LayoutParams(0, dp(48), 1.35f))
        sheet.addView(actions)

        rideStatusLabel = label("Güvenli bağlantı hazırlanıyor...", 11f, mutedText, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(9), 0, 0)
        }
        sheet.addView(rideStatusLabel)
        cancelRideButton = Button(this).apply {
            text = "YOLCULUĞU İPTAL ET"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(195, 64, 68), 13)
            visibility = View.GONE
            setOnClickListener { confirmCustomerCancellation() }
        }
        sheet.addView(cancelRideButton, LinearLayout.LayoutParams(-1, dp(42)).apply {
            topMargin = dp(8)
        })

        val sheetScroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(sheet)
        }
        root.addView(sheetScroll, FrameLayout.LayoutParams(-1, dp(468), Gravity.BOTTOM).apply {
            setMargins(dp(9), 0, dp(9), dp(8))
        })
        setContentView(root)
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

    private fun calculateFare(button: Button) {
        val address = destination.text.toString().trim()
        val pickup = pickupLocation
        if (address.isBlank()) {
            destination.error = "Önce varış adresini yaz"
            return
        }
        if (pickup == null) {
            rideStatusLabel.text = "Önce alış konumunu belirle."
            getMyLocation()
            return
        }
        button.isEnabled = false
        fareLabel.text = "Rota ve ücret hesaplanıyor..."
        Thread {
            try {
                // Keep destination searches focused on the Mezitli / central Mersin service area.
                // viewbox biases local results without changing any fare, route, or ride workflow.
                val localSearch = "$address, Mersin, Türkiye"
                val encoded = URLEncoder.encode(localSearch, "UTF-8")
                val geoUrl = "https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=5&countrycodes=tr&viewbox=34.25,36.95,34.85,36.55"
                val geo = (URL(geoUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 12000
                    setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0")
                }
                val geoText = try { geo.inputStream.bufferedReader().use { it.readText() } } finally { geo.disconnect() }
                val places = JSONArray(geoText)
                if (places.length() == 0) throw IllegalStateException("Varış adresi bulunamadı.")
                val place = places.getJSONObject(0)
                val destLat = place.getString("lat").toDouble()
                val destLon = place.getString("lon").toDouble()
                val routeUrl = "https://router.project-osrm.org/route/v1/driving/${pickup.longitude},${pickup.latitude};$destLon,$destLat?overview=false"
                val routeConn = (URL(routeUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0")
                }
                val routeText = try { routeConn.inputStream.bufferedReader().use { it.readText() } } finally { routeConn.disconnect() }
                val route = org.json.JSONObject(routeText)
                val routes = route.optJSONArray("routes")
                if (route.optString("code") != "Ok" || routes == null || routes.length() == 0) {
                    throw IllegalStateException("Araç güzergâhı bulunamadı.")
                }
                val km = routes.getJSONObject(0).getDouble("distance") / 1000.0
                // Kullanıcının onayladığı tarife: 3 km'ye kadar 230 TL; daha uzun mesafede açılış + km.
                val fare = if (km <= 3.0) 230 else 50 + ceil(km).toInt() * 60
                runOnUiThread {
                    estimatedDistanceKm = km
                    estimatedFare = fare
                    estimatedDestination = address
                    destinationCoordinates = Pair(destLat, destLon)
                    fareLabel.text = String.format(Locale.getDefault(), "Tahmini %.1f km  •  %d TL", km, fare)
                    button.isEnabled = true
                    rideStatusLabel.text = "Ücret hesaplandı. Taksi çağırabilirsin."
                }
            } catch (e: Exception) {
                runOnUiThread {
                    estimatedFare = null
                    estimatedDistanceKm = null
                    destinationCoordinates = null
                    fareLabel.text = "Ücret hesaplanamadı. Adresi kontrol et."
                    rideStatusLabel.text = e.localizedMessage ?: "Rota servisine ulaşılamadı."
                    button.isEnabled = true
                }
            }
        }.start()
    }

    private fun requestTaxi() {
        val address = destination.text.toString().trim()
        if (address.isEmpty()) {
            destination.error = "Lütfen gideceğin yeri yaz"
            destination.requestFocus()
            return
        }
        val phone = customerPhone.text.toString().trim()
        if (phone.filter { it.isDigit() }.length < 10) {
            customerPhone.error = "Geçerli telefon numaranı yaz"
            customerPhone.requestFocus()
            return
        }
        if (estimatedFare == null || estimatedDestination != address || destinationCoordinates == null) {
            rideStatusLabel.text = "Önce bu varış adresi için ücret hesapla."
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
            "destinationLocation" to mapOf(
                "latitude" to destinationCoordinates!!.first,
                "longitude" to destinationCoordinates!!.second
            ),
            "customerPhone" to phone,
            "distanceKm" to estimatedDistanceKm!!,
            "estimatedFare" to estimatedFare!!,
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
                        "pending" -> {
                            rideStatusLabel.text = "Yakındaki sürücüler aranıyor..."
                            cancelRideButton.visibility = View.VISIBLE
                        }
                        "accepted" -> {
                            rideStatusLabel.text = "Taksi kabul edildi. Sürücün yola çıkıyor."
                            cancelRideButton.visibility = View.VISIBLE
                        }
                        "arrived" -> {
                            rideStatusLabel.text = "Sürücün geldi."
                            cancelRideButton.visibility = View.VISIBLE
                        }
                        "inProgress" -> {
                            rideStatusLabel.text = "Yolculuğun başladı."
                            cancelRideButton.visibility = View.VISIBLE
                        }
                        "completed" -> {
                            rideStatusLabel.text = "Yolculuk tamamlandı."
                            cancelRideButton.visibility = View.GONE
                            currentRideId = null
                            driverMarker?.let { mapView.overlays.remove(it) }
                            driverMarker = null
                            rideListener?.remove()
                        }
                        "cancelled" -> {
                            rideStatusLabel.text = "Yolculuk iptal edildi."
                            cancelRideButton.visibility = View.GONE
                            currentRideId = null
                            driverMarker?.let { mapView.overlays.remove(it) }
                            driverMarker = null
                            rideListener?.remove()
                        }
                    }
                    if (rideStatus in listOf("accepted", "arrived", "inProgress")) {
                        updateDriverMarker(snapshot.get("driverLocation") as? Map<*, *>)
                    }
                }
            }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Çağrı gönderilemedi: ${error.localizedMessage ?: "Bağlantını kontrol et"}"
            }
    }

    private fun confirmCustomerCancellation() {
        val rideId = currentRideId ?: return
        android.app.AlertDialog.Builder(this)
            .setTitle("Yolculuğu iptal et")
            .setMessage("Taksi çağrısını veya devam eden yolculuğu iptal etmek istiyor musun?")
            .setNegativeButton("GERİ DÖN", null)
            .setPositiveButton("EVET, İPTAL ET") { _, _ ->
                cancelRideButton.isEnabled = false
                rideStatusLabel.text = "Yolculuk iptal ediliyor..."
                FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
                    .update(
                        mapOf(
                            "status" to "cancelled",
                            "cancelledAt" to FieldValue.serverTimestamp(),
                            "cancelledBy" to "customer"
                        )
                    )
                    .addOnSuccessListener {
                        rideStatusLabel.text = "Yolculuk iptal edildi."
                        cancelRideButton.visibility = View.GONE
                    }
                    .addOnFailureListener { error ->
                        cancelRideButton.isEnabled = true
                        rideStatusLabel.text = "İptal edilemedi: " + (error.localizedMessage ?: "Tekrar deneyin")
                    }
            }
            .show()
    }

    private fun updateDriverMarker(location: Map<*, *>?) {
        val latitude = (location?.get("latitude") as? Number)?.toDouble() ?: return
        val longitude = (location?.get("longitude") as? Number)?.toDouble() ?: return
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return

        val point = GeoPoint(latitude, longitude)
        val isFirstDriverPosition = driverMarker == null
        val marker = driverMarker ?: Marker(mapView).also { newMarker ->
            newMarker.title = "Sürücünüz"
            newMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            newMarker.icon = BitmapDrawable(resources, createBlueDirectionArrow())
            mapView.overlays.add(newMarker)
            driverMarker = newMarker
        }
        marker.position = point
        // Center the map on the driver's first received position so the marker is visible.
        if (isFirstDriverPosition) {
            mapView.controller.animateTo(point)
        }
        mapView.invalidate()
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
