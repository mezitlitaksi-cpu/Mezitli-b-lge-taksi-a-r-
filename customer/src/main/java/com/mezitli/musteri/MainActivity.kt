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
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.MapEventsOverlay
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
    private var settingDestinationProgrammatically = false
    private lateinit var mapView: MapView
    private lateinit var locationOverlay: MyLocationNewOverlay
    private lateinit var rideStatusLabel: TextView
    private lateinit var cancelRideButton: Button
    private var pickupLocation: Location? = null
    private var rideListener: ListenerRegistration? = null
    private var currentRideId: String? = null
    private var driverMarker: Marker? = null
    private var pickupMarker: Marker? = null
    private var destinationMarker: Marker? = null
    private var mapSelectionMode = "destination"
    private var routeLine: Polyline? = null
    private var nightMapMode = false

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
    // New Yandex Go-inspired rider home: map-first, compact top controls and a focused booking dock.
    private fun buildScreen() {
        Configuration.getInstance().userAgentValue = packageName
        val accent = Color.rgb(0, 157, 145)
        val ink = Color.rgb(24, 31, 38)
        val secondary = Color.rgb(113, 124, 133)
        val surface = Color.WHITE
        val mapBackdrop = Color.rgb(239, 244, 244)
        nightMapMode = getSharedPreferences("map_theme", MODE_PRIVATE).getBoolean("night", false)

        window.statusBarColor = surface
        window.navigationBarColor = surface
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR

        val root = FrameLayout(this).apply { setBackgroundColor(mapBackdrop) }
        mapView = MapView(this).apply {
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(15.2)
            controller.setCenter(GeoPoint(36.745, 34.535))
        }
        applyMapTheme()
        locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView)
        locationOverlay.setDirectionArrow(createBlueDirectionArrow(), createBlueDirectionArrow())
        mapView.overlays.add(0, object : Overlay() {
            private val shade = Paint().apply { color = Color.argb(105, 10, 16, 24) }
            override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
                if (!shadow && nightMapMode) canvas.drawRect(0f, 0f, map.width.toFloat(), map.height.toFloat(), shade)
            }
        })
        mapView.overlays.add(locationOverlay)
        mapView.overlays.add(MapEventsOverlay(this, object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(point: GeoPoint): Boolean {
                placeMapSelection(point)
                return true
            }
            override fun longPressHelper(point: GeoPoint): Boolean {
                placeMapSelection(point)
                return true
            }
        }))
        mapView.overlays.add(CopyrightOverlay(this).apply {
            setCopyrightNotice("© OpenStreetMap contributors")
            setTextColor(Color.DKGRAY)
            setAlignBottom(true)
            setAlignRight(false)
        })
        root.addView(mapView, FrameLayout.LayoutParams(-1, -1))

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = rounded(surface, 20)
            elevation = dp(8).toFloat()
        }
        val brandMark = TextView(this).apply {
            text = "M"
            textSize = 19f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(25, 118, 255), accent)
            ).apply { cornerRadius = dp(15).toFloat() }
        }
        topBar.addView(brandMark, LinearLayout.LayoutParams(dp(42), dp(42)))
        val brandText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        brandText.addView(label("Mezitli Bölge Taksi", 15f, ink, true))
        brandText.addView(label("MERSİN  •  7/24", 9f, secondary, true).apply {
            letterSpacing = .10f
            setPadding(0, dp(2), 0, 0)
        })
        topBar.addView(brandText, LinearLayout.LayoutParams(0, -2, 1f))
        val mapThemeButton = Button(this).apply {
            text = if (nightMapMode) "☀" else "☾"
            textSize = 17f
            isAllCaps = false
            setTextColor(ink)
            background = rounded(Color.rgb(239, 244, 244), 13)
            setOnClickListener {
                nightMapMode = !nightMapMode
                getSharedPreferences("map_theme", MODE_PRIVATE).edit().putBoolean("night", nightMapMode).apply()
                applyMapTheme()
                text = if (nightMapMode) "☀" else "☾"
            }
        }
        topBar.addView(mapThemeButton, LinearLayout.LayoutParams(dp(40), dp(38)).apply { rightMargin = dp(5) })
        topBar.addView(label("7/24", 11f, accent, true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(230, 247, 245), 13)
        }, LinearLayout.LayoutParams(dp(48), dp(34)))
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(12), dp(10), dp(12), 0)
        })

        val areaChip = label("●  MEZİTLİ VE ÇEVRESİ", 10f, ink, true).apply {
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(surface, 16)
            elevation = dp(5).toFloat()
        }
        root.addView(areaChip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(76)
        })

        val locateButton = TextView(this).apply {
            text = "⌖"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(ink)
            background = rounded(surface, 18)
            elevation = dp(8).toFloat()
            setOnClickListener { getMyLocation() }
            contentDescription = "Konumuma git"
        }
        root.addView(locateButton, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, dp(16), dp(378))
        })

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(13), dp(18), dp(15))
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadii = floatArrayOf(dp(25).toFloat(), dp(25).toFloat(), dp(25).toFloat(),
                    dp(25).toFloat(), 0f, 0f, 0f, 0f)
            }
            elevation = dp(18).toFloat()
        }
        val dockHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val handle = View(this).apply { background = rounded(Color.rgb(214, 222, 225), 4) }
        dockHeader.addView(handle, LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_VERTICAL
            rightMargin = dp(11)
        })
        dockHeader.addView(label("Yolculuğunu başlat", 19f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        dockHeader.addView(label("GÜVENLİ YOLCULUK", 8f, accent, true).apply {
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = rounded(Color.rgb(231, 247, 245), 10)
        })
        dock.addView(dockHeader)
        dock.addView(label("Nereye gitmek istersin?", 12f, secondary, false).apply {
            setPadding(0, dp(7), 0, dp(11))
        })

        val routeBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(8), dp(13), dp(8))
            background = rounded(Color.rgb(246, 248, 249), 16)
        }
        val pickupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
            isClickable = true
            isFocusable = true
            setOnClickListener { getMyLocation() }
        }
        pickupRow.addView(label("●", 15f, accent, true))
        locationLabel = label("Alış konumun belirleniyor", 13f, ink, true).apply {
            setPadding(dp(10), dp(5), 0, dp(5))
        }
        pickupRow.addView(locationLabel, LinearLayout.LayoutParams(0, -2, 1f))
        pickupRow.addView(label("HARİTADAN SEÇ", 9f, accent, true).apply {
            setOnClickListener {
                mapSelectionMode = "pickup"
                rideStatusLabel.text = "Alış noktası için haritaya dokun."
                locationLabel.text = "Haritadan alış noktası seçiliyor..."
            }
        })
        routeBox.addView(pickupRow)

        val separator = View(this).apply { setBackgroundColor(Color.rgb(225, 231, 233)) }
        routeBox.addView(separator, LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(5)
            bottomMargin = dp(5)
        })
        val destinationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        destinationRow.addView(label("●", 15f, Color.rgb(235, 137, 65), true))
        destination = EditText(this).apply {
            hint = "Varış adresini yaz"
            setHintTextColor(Color.rgb(142, 151, 158))
            setTextColor(ink)
            textSize = 14f
            isSingleLine = true
            background = null
            setPadding(dp(10), dp(9), 0, dp(9))
        }
        destination.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!settingDestinationProgrammatically && destinationCoordinates != null) {
                    destinationCoordinates = null
                    destinationMarker?.let { mapView.overlays.remove(it) }
                    destinationMarker = null
                    estimatedFare = null
                    estimatedDistanceKm = null
                    estimatedDestination = null
                    fareLabel.text = "Ücret ve mesafe için rotanı hesapla"
                    mapView.invalidate()
                }
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        destinationRow.addView(destination, LinearLayout.LayoutParams(0, -2, 1f))
        destinationRow.setOnClickListener {
            mapSelectionMode = "destination"
            rideStatusLabel.text = "Varış noktası için haritaya dokun."
        }
        routeBox.addView(destinationRow)
        dock.addView(routeBox)

        val detailsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded(Color.rgb(246, 248, 249), 14)
        }
        detailsRow.addView(label("☎", 16f, secondary, true))
        customerPhone = EditText(this).apply {
            hint = "Telefon numaran"
            setHintTextColor(Color.rgb(142, 151, 158))
            setTextColor(ink)
            textSize = 13f
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            background = null
            setPadding(dp(9), dp(8), 0, dp(8))
        }
        detailsRow.addView(customerPhone, LinearLayout.LayoutParams(0, -2, 1f))
        dock.addView(detailsRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
        })

        val fareRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fareLabel = label("Ücret ve mesafe için rotanı hesapla", 11f, secondary, true)
        fareRow.addView(fareLabel, LinearLayout.LayoutParams(0, -2, 1f))
        val calculate = TextView(this).apply {
            text = "ÜCRETİ HESAPLA"
            textSize = 9f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(accent)
            setPadding(dp(9), dp(8), dp(9), dp(8))
            setOnClickListener { calculateFare(Button(this@MainActivity)) }
        }
        fareRow.addView(calculate)
        dock.addView(fareRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(7)
            bottomMargin = dp(5)
        })

        val call = Button(this).apply {
            text = "TAKSİ ÇAĞIR  →"
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = rounded(accent, 15)
            setOnClickListener { requestTaxi() }
        }
        dock.addView(call, LinearLayout.LayoutParams(-1, dp(51)))

        rideStatusLabel = label("Güvenli bağlantı hazırlanıyor...", 10f, secondary, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, 0)
        }
        dock.addView(rideStatusLabel)
        cancelRideButton = Button(this).apply {
            text = "YOLCULUĞU İPTAL ET"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(195, 64, 68), 12)
            visibility = View.GONE
            setOnClickListener { confirmCustomerCancellation() }
        }
        dock.addView(cancelRideButton, LinearLayout.LayoutParams(-1, dp(40)).apply {
            topMargin = dp(7)
        })

        val dockScroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(dock)
        }
        root.addView(dockScroll, FrameLayout.LayoutParams(-1, dp(365), Gravity.BOTTOM).apply {
            setMargins(0, 0, 0, 0)
        })
        setContentView(root)
    }

    private fun placeMapSelection(point: GeoPoint) {
        if (currentRideId != null) {
            rideStatusLabel.text = "Aktif yolculukta adres değiştirilemez."
            return
        }
        val isPickup = mapSelectionMode == "pickup"
        val marker = Marker(mapView).apply {
            position = point
            title = if (isPickup) "Alış noktası" else "Varış noktası"
            snippet = "Adres alınıyor..."
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon = BitmapDrawable(resources, createMapPin(if (isPickup) Color.rgb(0, 157, 145) else Color.rgb(235, 137, 65)))
        }
        if (isPickup) {
            pickupMarker?.let { mapView.overlays.remove(it) }
            pickupMarker = marker
            val location = Location("map-selection").apply {
                latitude = point.latitude
                longitude = point.longitude
                accuracy = 25f
                time = System.currentTimeMillis()
            }
            pickupLocation = location
            locationLabel.text = String.format(Locale.getDefault(), "Haritadan seçildi • %.5f, %.5f", point.latitude, point.longitude)
            mapSelectionMode = "destination"
            rideStatusLabel.text = "Alış noktası seçildi. Şimdi varış için haritaya dokun."
        } else {
            destinationMarker?.let { mapView.overlays.remove(it) }
            destinationMarker = marker
            destinationCoordinates = Pair(point.latitude, point.longitude)
            settingDestinationProgrammatically = true
            destination.setText(String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude))
            settingDestinationProgrammatically = false
            estimatedFare = null
            estimatedDistanceKm = null
            fareLabel.text = "Ücret ve mesafe için rotanı hesapla"
            rideStatusLabel.text = "Varış noktası seçildi. Adres adı alınıyor..."
        }
        mapView.overlays.add(marker)
        mapView.controller.animateTo(point)
        mapView.invalidate()
        Thread {
            try {
                val query = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=${point.latitude}&lon=${point.longitude}"
                val connection = (URL(query).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0")
                }
                val body = try { connection.inputStream.bufferedReader().use { it.readText() } } finally { connection.disconnect() }
                val address = org.json.JSONObject(body).optString("display_name").substringBefore(", Mersin").ifBlank {
                    org.json.JSONObject(body).optString("display_name")
                }
                runOnUiThread {
                    marker.snippet = address
                    if (isPickup && pickupMarker === marker) {
                        locationLabel.text = address.ifBlank { "Haritadan seçilen alış noktası" }
                    } else if (!isPickup && destinationMarker === marker) {
                        settingDestinationProgrammatically = true
                        destination.setText(address.ifBlank { String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude) })
                        settingDestinationProgrammatically = false
                        rideStatusLabel.text = "Varış adresi haritadan seçildi. Ücreti hesaplayabilirsin."
                    }
                    mapView.invalidate()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isPickup && destinationMarker === marker) {
                        rideStatusLabel.text = "Konum seçildi. Adres adı alınamadı; koordinatla devam edebilirsin."
                    }
                }
            }
        }.start()
    }

    private fun createMapPin(color: Int): Bitmap {
        val size = dp(42)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        val cx = size / 2f
        canvas.drawCircle(cx, size * .38f, size * .28f, paint)
        val path = Path().apply {
            moveTo(cx - size * .19f, size * .52f)
            lineTo(cx, size * .98f)
            lineTo(cx + size * .19f, size * .52f)
            close()
        }
        canvas.drawPath(path, paint)
        val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE; style = Paint.Style.FILL }
        canvas.drawCircle(cx, size * .38f, size * .09f, inner)
        return bitmap
    }

    private fun applyMapTheme() {
        // CARTO now requires an API key; use public OpenStreetMap tiles.
        mapView.setTileSource(XYTileSource("OpenStreetMap", 0, 19, 256, ".png", arrayOf("https://tile.openstreetmap.org/")))
        mapView.invalidate()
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
                // Use the exact map pin when selected; otherwise geocode the typed address.
                val pinnedDestination = destinationCoordinates
                val destLat: Double
                val destLon: Double
                if (pinnedDestination != null) {
                    destLat = pinnedDestination.first
                    destLon = pinnedDestination.second
                } else {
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
                    destLat = place.getString("lat").toDouble()
                    destLon = place.getString("lon").toDouble()
                }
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
                    drawRoadRoute(pickup.latitude, pickup.longitude, destLat, destLon)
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
                            routeLine?.let { mapView.overlays.remove(it) }
                            routeLine = null
                            rideListener?.remove()
                        }
                        "cancelled" -> {
                            rideStatusLabel.text = "Yolculuk iptal edildi."
                            cancelRideButton.visibility = View.GONE
                            currentRideId = null
                            driverMarker?.let { mapView.overlays.remove(it) }
                            driverMarker = null
                            routeLine?.let { mapView.overlays.remove(it) }
                            routeLine = null
                            mapView.invalidate()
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

    // Draw the actual road route returned by OSRM, not a straight-line approximation.
    private fun drawRoadRoute(startLat: Double, startLon: Double, endLat: Double, endLon: Double) {
        Thread {
            try {
                val url = "https://router.project-osrm.org/route/v1/driving/$startLon,$startLat;$endLon,$endLat?overview=full&geometries=geojson"
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0")
                }
                val body = try { connection.inputStream.bufferedReader().use { it.readText() } } finally { connection.disconnect() }
                val root = org.json.JSONObject(body)
                val routes = root.optJSONArray("routes") ?: return@Thread
                if (routes.length() == 0) return@Thread
                val coordinates = routes.getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
                val points = ArrayList<GeoPoint>(coordinates.length())
                for (i in 0 until coordinates.length()) {
                    val pair = coordinates.getJSONArray(i)
                    points.add(GeoPoint(pair.getDouble(1), pair.getDouble(0)))
                }
                runOnUiThread {
                    routeLine?.let { mapView.overlays.remove(it) }
                    val line = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.rgb(0, 205, 190)
                        outlinePaint.strokeWidth = dp(6).toFloat()
                        outlinePaint.isAntiAlias = true
                    }
                    routeLine = line
                    mapView.overlays.add(line)
                    mapView.invalidate()
                }
            } catch (_: Exception) { }
        }.start()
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
            mapView.controller.setZoom(16.5)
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
