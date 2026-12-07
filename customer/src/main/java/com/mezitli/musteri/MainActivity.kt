package com.mersigo.yolcu

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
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
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ImageView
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
    private val muted = Color.rgb(220, 232, 247)
    private lateinit var locationLabel: TextView
    private lateinit var pickupAddress: EditText
    private lateinit var pickupSuggestions: LinearLayout
    private var settingPickupProgrammatically = false
    private lateinit var destination: EditText
    private lateinit var destinationSuggestions: LinearLayout
    private val addressSearchHandler = Handler(Looper.getMainLooper())
    private var addressSearchRunnable: Runnable? = null
    private var addressSearchGeneration = 0
    private lateinit var fareLabel: TextView
    private var estimatedFare: Int? = null
    private var estimatedDistanceKm: Double? = null
    private var estimatedDestination: String? = null
    private var fareCalculationInProgress = false
    private var destinationCoordinates: Pair<Double, Double>? = null
    private lateinit var stop1Address: EditText
    private lateinit var stop2Address: EditText
    private lateinit var stop1Suggestions: LinearLayout
    private lateinit var stop2Suggestions: LinearLayout
    private var settingStop1Programmatically = false
    private var settingStop2Programmatically = false
    private var stop1Coordinates: Pair<Double, Double>? = null
    private var stop2Coordinates: Pair<Double, Double>? = null
    private var stop1Marker: Marker? = null
    private var stop2Marker: Marker? = null
    private lateinit var passengerCountSpinner: android.widget.Spinner
    private var settingDestinationProgrammatically = false
    private lateinit var mapView: MapView
    private lateinit var locationOverlay: MyLocationNewOverlay
    private lateinit var rideStatusLabel: TextView
    private lateinit var cancelRideButton: Button
    private lateinit var callTaxiButton: Button
    private lateinit var driverInfoCard: LinearLayout
    private var pickupLocation: Location? = null
    private var rideListener: ListenerRegistration? = null
    private var publicDriverLocationsListener: ListenerRegistration? = null
    private val publicDriverMarkers = mutableMapOf<String, Marker>()
    private var selectedDriverId: String? = null
    private val publicDriverLocationTimes = mutableMapOf<String, Long>()
    private val driverMarkerExpiryHandler = Handler(Looper.getMainLooper())
    private var driverMarkerExpiryRunnable: Runnable? = null
    private var currentRideId: String? = null
    private var currentRideStatus: String? = null
    private var customerName: String = ""
    private var customerPhone: String = ""
    private lateinit var sharePhoneWithDriverCheck: android.widget.CheckBox
    private var lastDriverCancellationNotifiedId: String? = null
    private var lastDriverArrivalNotifiedId: String? = null
    private var driverMarker: Marker? = null
    private var pickupMarker: Marker? = null
    private var destinationMarker: Marker? = null
    private var mapSelectionMode = "destination"
    private var routeLine: Polyline? = null
    private var routeLineHalo: Polyline? = null
    // Separate live road path from the driver's current position to the passenger pickup.
    private var driverApproachRouteLine: Polyline? = null
    private var lastApproachRouteStartLat: Double? = null
    private var lastApproachRouteStartLon: Double? = null
    private var lastApproachRouteRequestAt = 0L
    private var approachRouteRequestId = 0
    private var nightMapMode = false

    override fun onResume() {
        super.onResume()
        if (::mapView.isInitialized) mapView.onResume()
        if (::locationOverlay.isInitialized && hasLocationPermission()) locationOverlay.enableMyLocation()
        startPublicDriverMapListener()
    }

    override fun onPause() {
        stopPublicDriverMapListener()
        if (::locationOverlay.isInitialized) locationOverlay.disableMyLocation()
        if (::mapView.isInitialized) mapView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::locationOverlay.isInitialized) locationOverlay.disableMyLocation()
        if (::mapView.isInitialized) mapView.onDetach()
        rideListener?.remove()
        stopPublicDriverMapListener()
        publicDriverMarkers.values.forEach { mapView.overlays.remove(it) }
        publicDriverMarkers.clear()
        publicDriverLocationTimes.clear()
        driverMarker?.let { mapView.overlays.remove(it) }
        driverMarker = null
        driverApproachRouteLine?.let { mapView.overlays.remove(it) }
        driverApproachRouteLine = null
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        buildScreen()
        ensureCustomerCancellationChannel()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 304)
        }
        ensureCustomerSession()
    }

    // Uber-style map-first home: the map fills the screen and the ride controls float above it.
    // Fresh map-first rider experience: bright, minimal and teal-accented.
    // New Yandex Go-inspired rider home: map-first, compact top controls and a focused booking dock.
    private fun buildScreen() {
        Configuration.getInstance().userAgentValue = packageName
        val accent = Color.rgb(255, 196, 45)
        val ink = Color.WHITE
        val secondary = Color.rgb(220, 232, 247)
        val surface = Color.rgb(16, 27, 43)
        val mapBackdrop = Color.rgb(8, 15, 28)
        nightMapMode = getSharedPreferences("map_theme", MODE_PRIVATE).getBoolean("night", true)

        window.statusBarColor = surface
        window.navigationBarColor = surface
        window.decorView.systemUiVisibility = 0

        val currentLanguage = getSharedPreferences("app_language", MODE_PRIVATE).getString("code", "tr") ?: "tr"
        val root = FrameLayout(this).apply {
            setBackgroundColor(mapBackdrop)
            layoutDirection = if (currentLanguage == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        mapView = MapView(this).apply {
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(15.2)
            controller.setCenter(GeoPoint(36.745, 34.535))
        }
        applyMapTheme()
        locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView)
        locationOverlay.setDirectionArrow(createRedDirectionArrow(), createRedDirectionArrow())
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
            setPadding(dp(15), dp(11), dp(15), dp(11))
            background = rounded(surface, 20)
            elevation = dp(8).toFloat()
        }
        val appLogo = ImageView(this).apply {
            setImageResource(R.drawable.ic_mersin_yolcu)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Mersigo Yolcu uygulama logosu"
        }
        topBar.addView(appLogo, LinearLayout.LayoutParams(dp(52), dp(52)).apply {
            rightMargin = dp(10)
        })
        val brandText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
        }
        brandText.addView(label("MERSIGO", 20f, Color.RED, true).apply {
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            letterSpacing = .08f
        })
        brandText.addView(label("YOLCU", 9f, Color.rgb(220, 232, 247), true).apply {
            letterSpacing = .16f
            setPadding(0, dp(2), 0, 0)
        })
        topBar.addView(brandText, LinearLayout.LayoutParams(0, -2, 1f))
        val mapThemeButton = Button(this).apply {
            text = if (nightMapMode) "☀" else "☾"
            textSize = 17f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(239, 244, 244), 13)
            setOnClickListener {
                nightMapMode = !nightMapMode
                getSharedPreferences("map_theme", MODE_PRIVATE).edit().putBoolean("night", nightMapMode).apply()
                applyMapTheme()
                text = if (nightMapMode) "☀" else "☾"
            }
        }
        topBar.addView(mapThemeButton, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(5) })
        topBar.addView(Button(this).apply {
            text = currentLanguage.uppercase(Locale.ROOT)
            textSize = 9f
            isAllCaps = false
            setTextColor(ink)
            background = rounded(Color.rgb(239, 244, 244), 13)
            setOnClickListener { showLanguagePicker() }
        }, LinearLayout.LayoutParams(dp(44), dp(42)).apply { rightMargin = dp(5) })
        topBar.addView(label("7/24", 11f, accent, true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(39, 67, 101), 13)
        }, LinearLayout.LayoutParams(dp(52), dp(38)))
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(6), dp(9), dp(6), 0)
        })

        val areaChip = label("●  MERSİN VE ÇEVRESİ", 10f, ink, true).apply {
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(surface, 16)
            elevation = dp(5).toFloat()
        }
        root.addView(areaChip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(104)
        })

        val locateButton = TextView(this).apply {
            text = "⌖"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(surface, 18)
            elevation = dp(8).toFloat()
            setOnClickListener { getMyLocation() }
            contentDescription = "Konumuma git"
        }
        root.addView(locateButton, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, dp(16), dp(444))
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
        val handle = View(this).apply { background = rounded(Color.rgb(75, 91, 112), 4) }
        dockHeader.addView(handle, LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_VERTICAL
            rightMargin = dp(11)
        })
        dockHeader.addView(label(textForLanguage("Yolculuğunu başlat", "Start your ride", "ابدأ رحلتك", "Начать поездку", "Fahrt starten"), 19f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        dockHeader.addView(label(textForLanguage("GÜVENLİ YOLCULUK", "SAFE RIDE", "رحلة آمنة", "БЕЗОПАСНАЯ ПОЕЗДКА", "SICHERE FAHRT"), 8f, accent, true).apply {
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = rounded(Color.rgb(39, 67, 101), 10)
        })
        dock.addView(dockHeader)
        dock.addView(label(textForLanguage("Nereye gitmek istersin?", "Where would you like to go?", "إلى أين تريد الذهاب؟", "Куда вы хотите поехать?", "Wohin möchtest du fahren?"), 12f, Color.rgb(220, 232, 247), false).apply {
            setPadding(0, dp(7), 0, dp(11))
        })

        val routeBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(8), dp(13), dp(8))
            background = rounded(Color.rgb(29, 42, 60), 16)
        }
        val pickupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        pickupRow.addView(label("●", 15f, accent, true))
        pickupAddress = EditText(this).apply {
            hint = textForLanguage("Alış adresini yaz veya öneriden seç", "Enter pickup address", "أدخل عنوان الالتقاط", "Введите адрес подачи", "Abholadresse eingeben")
            contentDescription = "Alış adresi yazma alanı"
            setHintTextColor(Color.rgb(220, 232, 247))
            setTextColor(Color.WHITE)
            textSize = 13f
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = null
            setPadding(dp(10), dp(9), dp(4), dp(9))
        }
        pickupRow.addView(pickupAddress, LinearLayout.LayoutParams(0, -2, 1f))
        pickupRow.addView(label("GPS", 9f, accent, true).apply {
            setPadding(dp(7), dp(8), dp(7), dp(8))
            setOnClickListener { getMyLocation() }
        })
        pickupRow.addView(label(textForLanguage("HARİTADAN SEÇ", "PICK ON MAP", "اختر من الخريطة", "ВЫБРАТЬ НА КАРТЕ", "AUF KARTE WÄHLEN"), 8f, accent, true).apply {
            setPadding(dp(5), dp(8), 0, dp(8))
            setOnClickListener {
                mapSelectionMode = "pickup"
                rideStatusLabel.text = "Alış noktası için haritaya dokun."
                locationLabel.text = "Haritadan alış noktası seçiliyor..."
            }
        })
        routeBox.addView(pickupRow)
        locationLabel = label(textForLanguage("GPS konumu veya yazdığın adres kullanılabilir.", "Use GPS or enter an address.", "يمكنك استخدام GPS أو إدخال عنوان.", "Используйте GPS или введите адрес.", "GPS oder Adresse verwenden."), 10f, secondary, false).apply {
            setPadding(dp(25), 0, 0, dp(3))
        }
        routeBox.addView(locationLabel)
        pickupSuggestions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(3), 0, dp(3))
        }
        routeBox.addView(pickupSuggestions, LinearLayout.LayoutParams(-1, -2))
        pickupAddress.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!settingPickupProgrammatically) {
                    pickupLocation = null
                    pickupMarker?.let { mapView.overlays.remove(it) }
                    pickupMarker = null
                    estimatedFare = null
                    estimatedDistanceKm = null
                    fareLabel.text = "Alış adresi seçilince ücret otomatik hesaplanır"
                    searchDestinationAddresses(s?.toString().orEmpty(), "pickup")
                }
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        val separator = View(this).apply { setBackgroundColor(Color.rgb(55, 69, 88)) }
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
            hint = textForLanguage("Gideceğin adresi yaz veya haritadan seç", "Enter destination address", "أدخل عنوان الوجهة", "Введите адрес назначения", "Zieladresse eingeben")
            contentDescription = "Varış adresi yazma alanı"
            setHintTextColor(Color.rgb(220, 232, 247))
            setTextColor(Color.WHITE)
            textSize = 14f
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            isFocusable = true
            isFocusableInTouchMode = true
            background = null
            setPadding(dp(10), dp(9), 0, dp(9))
        }
        destination.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!settingDestinationProgrammatically) {
                    if (!isChangingActiveRoute()) {
                        destinationCoordinates = null
                        destinationMarker?.let { mapView.overlays.remove(it) }
                        destinationMarker = null
                        estimatedFare = null
                        estimatedDistanceKm = null
                        estimatedDestination = null
                        fareLabel.text = "Adres seçilince ücret otomatik hesaplanır"
                        mapView.invalidate()
                    }
                    searchDestinationAddresses(s?.toString().orEmpty())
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

        fun addStopRow(number: Int): EditText {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(label("●", 14f, Color.rgb(135, 95, 190), true))
            val addressInput = EditText(this).apply {
                hint = "$number. durak adresini yaz veya ara"
                contentDescription = "$number. durak adres arama alanı"
                textSize = 13f
                isSingleLine = true
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                setTextColor(ink)
                setHintTextColor(secondary)
                background = null
                setPadding(dp(9), dp(8), dp(4), dp(8))
            }
            row.addView(addressInput, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(this).apply {
                text = "HARİTADAN SEÇ"
                textSize = 8f
                isAllCaps = false
                setOnClickListener {
                    mapSelectionMode = if (number == 1) "stop1" else "stop2"
                    rideStatusLabel.text = "$number. durak için haritada konum seç."
                }
            }, LinearLayout.LayoutParams(dp(90), dp(38)))
            routeBox.addView(row)
            val suggestions = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(dp(22), dp(2), 0, dp(3))
            }
            routeBox.addView(suggestions, LinearLayout.LayoutParams(-1, -2))
            addressInput.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val programmatic = if (number == 1) settingStop1Programmatically else settingStop2Programmatically
                    if (!programmatic) {
                        if (number == 1) {
                            stop1Coordinates = null
                            stop1Marker?.let { mapView.overlays.remove(it) }
                            stop1Marker = null
                        } else {
                            stop2Coordinates = null
                            stop2Marker?.let { mapView.overlays.remove(it) }
                            stop2Marker = null
                        }
                        estimatedFare = null
                        estimatedDistanceKm = null
                        fareLabel.text = "Durak adresleri seçilince ücret yeniden hesaplanır"
                        searchDestinationAddresses(s?.toString().orEmpty(), if (number == 1) "stop1" else "stop2")
                    }
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
            if (number == 1) stop1Suggestions = suggestions else stop2Suggestions = suggestions
            return addressInput
        }
        stop1Address = addStopRow(1)
        stop2Address = addStopRow(2)
        val passengerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        passengerRow.addView(label(textForLanguage("YOLCU SAYISI", "PASSENGERS", "عدد الركاب", "ПАССАЖИРЫ", "FAHRGÄSTE"), 10f, secondary, true), LinearLayout.LayoutParams(0, -2, 1f))
        passengerCountSpinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("1 kişi", "2 kişi"))
        }
        passengerRow.addView(passengerCountSpinner, LinearLayout.LayoutParams(dp(110), dp(42)))
        routeBox.addView(passengerRow)
        destinationSuggestions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(5), 0, dp(2))
        }
        routeBox.addView(destinationSuggestions, LinearLayout.LayoutParams(-1, -2))
        dock.addView(routeBox)

        sharePhoneWithDriverCheck = android.widget.CheckBox(this).apply {
            text = textForLanguage("Telefon numaramı bu yolculuk için sürücüyle paylaş", "Share my phone number with the driver", "مشاركة رقم هاتفي مع السائق", "Поделиться номером с водителем", "Telefonnummer mit Fahrer teilen")
            textSize = 12f
            setTextColor(secondary)
            isChecked = false
        }
        dock.addView(sharePhoneWithDriverCheck)
        dock.addView(label("Onay verirsen numaran yalnızca yolculuğu kabul eden sürücüye gösterilir.", 11f, secondary, false).apply {
            setPadding(dp(3), dp(2), dp(3), dp(2))
        })

        fareLabel = label("Alış ve varış noktalarını seçince ücret otomatik hesaplanır", 12f, secondary, true)
        dock.addView(fareLabel, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(9)
            bottomMargin = dp(7)
        })

        callTaxiButton = Button(this).apply {
            text = textForLanguage("TAKSİ ÇAĞIR  →", "REQUEST TAXI  →", "اطلب سيارة أجرة  ←", "ВЫЗВАТЬ ТАКСИ  →", "TAXI RUFEN  →")
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = rounded(accent, 15)
            setOnClickListener { requestTaxi() }
        }
        dock.addView(callTaxiButton, LinearLayout.LayoutParams(-1, dp(51)))

        rideStatusLabel = label("Güvenli bağlantı hazırlanıyor...", 10f, secondary, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, 0)
        }
        dock.addView(rideStatusLabel)
        driverInfoCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(Color.rgb(38, 45, 55), 16)
            visibility = View.GONE
        }
        val driverPhoto = ImageView(this).apply {
            setImageResource(R.drawable.driver_profile)
            scaleType = ImageView.ScaleType.CENTER_CROP
            adjustViewBounds = false
            setPadding(0, 0, 0, 0)
            background = rounded(Color.WHITE, 12)
            clipToOutline = true
            contentDescription = "Sürücü fotoğrafı"
        }
        driverInfoCard.addView(driverPhoto, LinearLayout.LayoutParams(dp(66), dp(66)))
        val driverDetails = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        driverDetails.addView(label("SÜRÜCÜNÜZ", 9f, gold, true))
        driverDetails.addView(label("ÜMİT ERBUĞA", 16f, Color.WHITE, true).apply {
            setPadding(0, dp(3), 0, dp(3))
        })
        driverDetails.addView(label("Plaka: 33 T 0592", 13f, muted, true))
        driverInfoCard.addView(driverDetails, LinearLayout.LayoutParams(0, -2, 1f))
        dock.addView(driverInfoCard, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(9)
        })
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
            setMargins(0, 0, 0, dp(78))
        })

        // Yolcu paneli: başlığa dokununca aç/kapat, yukarı-aşağı kaydırınca da boyutunu değiştir.
        var dockTouchStartY = 0f
        var dockExpanded = true
        dockHeader.minimumHeight = dp(40)
        fun setDockExpanded(expanded: Boolean) {
            dockExpanded = expanded
            val params = dockScroll.layoutParams as FrameLayout.LayoutParams
            params.height = dp(if (expanded) 365 else 76)
            dockScroll.layoutParams = params
            if (!expanded) dockScroll.smoothScrollTo(0, 0)
            dockScroll.requestLayout()
        }
        fun handleDockSwipe(event: android.view.MotionEvent): Boolean {
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dockTouchStartY = event.rawY
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val deltaY = event.rawY - dockTouchStartY
                    when {
                        deltaY > dp(45) -> setDockExpanded(false)
                        deltaY < -dp(45) -> setDockExpanded(true)
                        kotlin.math.abs(deltaY) < dp(12) -> setDockExpanded(!dockExpanded)
                    }
                }
            }
            return true
        }
        dockHeader.setOnTouchListener { _, event -> handleDockSwipe(event) }

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(6), dp(5), dp(6))
            setBackgroundColor(surface)
            elevation = dp(20).toFloat()
        }
        val cells = ArrayList<LinearLayout>()
        val tabs = listOf("Ana Sayfa", "Ücret", "Favoriler", "Hesap", "Yolculuk")
        val symbols = listOf("⌂", "₺", "♡", "●", "▣")
        fun openTab(index: Int) {
            cells.forEachIndexed { i, cell ->
                val selected = i == index
                cell.background = rounded(if (selected) Color.rgb(39, 55, 76) else Color.TRANSPARENT, 10)
                (cell.getChildAt(0) as TextView).setTextColor(if (selected) accent else secondary)
                (cell.getChildAt(1) as TextView).setTextColor(if (selected) accent else secondary)
            }
            when (index) {
                0 -> Toast.makeText(this, "Ana sayfa", Toast.LENGTH_SHORT).show()
                1 -> showPremiumMenuDialog(
                    "Ücret tarifesi",
                    "AÇILIŞ ÜCRETİ     50 TL\\n\\nKİLOMETRE ÜCRETİ     60 TL\\n\\nMİNİMUM ÜCRET     230 TL\\n3 km'ye kadar geçerlidir.\\n\\nKesin ücret, seçilen yolculuk rotasına göre hesaplanır."
                )
                2 -> {
                    val prefs = getSharedPreferences("mersigo_favorites", MODE_PRIVATE)
                    val saved = prefs.getStringSet("destinations", emptySet())?.toList()?.sorted().orEmpty()
                    showPremiumMenuChoices(
                        "Favori adresler",
                        "Kaydettiğin adreslerden birine dokunarak varış noktası olarak seçebilirsin.",
                        saved,
                        onSelected = { which ->
                            val address = saved[which]
                            settingDestinationProgrammatically = true
                            destination.setText(address)
                            settingDestinationProgrammatically = false
                            searchDestinationAddresses(address)
                        },
                        positiveLabel = "SEÇİLİ ADRESİ KAYDET",
                        onPositive = {
                            val address = destination.text.toString().trim()
                            if (address.length >= 3) {
                                prefs.edit().putStringSet("destinations", (saved + address).toSet()).apply()
                                Toast.makeText(this, "Favorilere eklendi.", Toast.LENGTH_SHORT).show()
                            } else Toast.makeText(this, "Önce varış adresi seç.", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
                3 -> {
                    val uid = FirebaseAuth.getInstance().currentUser?.uid
                    val message = "AD SOYAD\\n${customerName.ifBlank { "Henüz girilmedi" }}\\n\\nTELEFON\\n${customerPhone.ifBlank { "Henüz girilmedi" }}"
                    showPremiumMenuDialog(
                        "Hesabım",
                        message,
                        positiveLabel = "KAPAT",
                        neutralLabel = if (uid != null) "BİLGİLERİ DÜZENLE" else null,
                        onNeutral = if (uid != null) ({ showPassengerRegistration(uid, customerName, customerPhone) }) else null
                    )
                }
                4 -> {
                    val status = when (currentRideStatus) {
                        "requested" -> "Sürücü aranıyor."
                        "accepted" -> "Sürücü yolculuğu kabul etti."
                        "arrived" -> "Sürücü alış noktasında."
                        "inProgress" -> "Yolculuğun devam ediyor."
                        "completed" -> "Yolculuk tamamlandı."
                        "cancelled" -> "Yolculuk iptal edildi."
                        else -> "Şu anda aktif yolculuğun yok."
                    }
                    showPremiumMenuDialog("Yolculuklarım", status)
                }
            }
        }
        tabs.forEachIndexed { index, title ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(3), dp(2), dp(3))
                isClickable = true
                isFocusable = true
            }
            cell.addView(TextView(this).apply {
                text = symbols[index]
                textSize = 30f
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(if (index == 0) accent else secondary)
            }, LinearLayout.LayoutParams(-1, dp(35)))
            cell.addView(TextView(this).apply {
                text = title
                textSize = 13f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
                setTextColor(if (index == 0) accent else secondary)
            }, LinearLayout.LayoutParams(-1, dp(25)))
            cell.setOnClickListener { openTab(index) }
            cells.add(cell)
            bottomBar.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
        }
        root.addView(bottomBar, FrameLayout.LayoutParams(-1, dp(84), Gravity.BOTTOM))
        setContentView(root)
    }

    private fun startPublicDriverMapListener() {
        if (publicDriverLocationsListener != null || !::mapView.isInitialized || FirebaseAuth.getInstance().currentUser == null) return
        publicDriverLocationsListener = FirebaseFirestore.getInstance().collection("publicDriverLocations")
            .whereEqualTo("isOnline", true)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    rideStatusLabel.text = "Canlı taksi konumları alınamadı: " + error.localizedMessage
                    return@addSnapshotListener
                }
                val now = System.currentTimeMillis()
                val visibleIds = mutableSetOf<String>()
                snapshot?.documents.orEmpty().forEach { doc ->
                    val lat = (doc.get("latitude") as? Number)?.toDouble() ?: return@forEach
                    val lon = (doc.get("longitude") as? Number)?.toDouble() ?: return@forEach
                    val updatedAt = doc.getTimestamp("updatedAt")?.toDate()?.time ?: return@forEach
                    if (now - updatedAt > 90000L || lat !in -90.0..90.0 || lon !in -180.0..180.0) return@forEach
                    visibleIds.add(doc.id)
                    val marker = publicDriverMarkers[doc.id] ?: Marker(mapView).apply {
                        title = ""
                        snippet = ""
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = BitmapDrawable(resources, createYellowTaxiIcon())
                        setInfoWindow(null)
                        setOnMarkerClickListener { _, _ ->
                            // Taksi simgesi yalnızca haritada konum gösterir; çağrı otomatik yönlendirilir.
                            true
                        }
                        publicDriverMarkers[doc.id] = this
                        mapView.overlays.add(this)
                    }
                    marker.position = GeoPoint(lat, lon)
                    publicDriverLocationTimes[doc.id] = updatedAt
                }
                val removedIds = publicDriverMarkers.keys.filter { it !in visibleIds }
                removedIds.forEach { id ->
                    if (selectedDriverId == id) {
                        selectedDriverId = null
                        callTaxiButton.text = "TAKSİ ÇAĞIR  →"
                    }
                    publicDriverMarkers.remove(id)?.let { mapView.overlays.remove(it) }
                    publicDriverLocationTimes.remove(id)
                }
                mapView.invalidate()
            }
        scheduleDriverMarkerExpiry()
    }

    private fun stopPublicDriverMapListener() {
        publicDriverLocationsListener?.remove()
        publicDriverLocationsListener = null
        driverMarkerExpiryRunnable?.let { driverMarkerExpiryHandler.removeCallbacks(it) }
        driverMarkerExpiryRunnable = null
    }

    private fun scheduleDriverMarkerExpiry() {
        driverMarkerExpiryRunnable?.let { driverMarkerExpiryHandler.removeCallbacks(it) }
        val task = object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                val staleIds = publicDriverLocationTimes.filterValues { now - it > 90000L }.keys.toList()
                staleIds.forEach { id ->
                    publicDriverMarkers.remove(id)?.let { mapView.overlays.remove(it) }
                    publicDriverLocationTimes.remove(id)
                }
                if (::mapView.isInitialized) mapView.invalidate()
                if (publicDriverLocationsListener != null) driverMarkerExpiryHandler.postDelayed(this, 15000L)
            }
        }
        driverMarkerExpiryRunnable = task
        driverMarkerExpiryHandler.postDelayed(task, 15000L)
    }

    private fun createYellowTaxiIcon(): Bitmap {
        val bitmap = Bitmap.createBitmap(100, 76, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.rgb(255, 196, 35)
        canvas.drawRoundRect(12f, 28f, 88f, 58f, 10f, 10f, paint)
        canvas.drawRoundRect(29f, 13f, 72f, 39f, 8f, 8f, paint)
        paint.color = Color.rgb(35, 48, 63)
        canvas.drawRoundRect(34f, 18f, 48f, 34f, 3f, 3f, paint)
        canvas.drawRoundRect(52f, 18f, 67f, 34f, 3f, 3f, paint)
        paint.color = Color.BLACK
        canvas.drawCircle(29f, 58f, 9f, paint)
        canvas.drawCircle(71f, 58f, 9f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(29f, 58f, 4f, paint)
        canvas.drawCircle(71f, 58f, 4f, paint)
        paint.color = Color.rgb(35, 48, 63)
        paint.textSize = 10f
        paint.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        canvas.drawText("TAXI", 39f, 49f, paint)
        return bitmap
    }
    private fun placeMapSelection(point: GeoPoint) {
        if (isChangingActiveRoute()) {
            if (mapSelectionMode != "destination") {
                rideStatusLabel.text = "Yolculuk başladıktan sonra yalnızca varış noktası değiştirilebilir."
                return
            }
            proposeActiveRouteChange(
                String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude),
                point.latitude,
                point.longitude
            )
            return
        }
        if (currentRideId != null) {
            rideStatusLabel.text = "Aktif yolculukta alış noktası değiştirilemez."
            return
        }
        val isPickup = mapSelectionMode == "pickup"
        val isStop1 = mapSelectionMode == "stop1"
        val isStop2 = mapSelectionMode == "stop2"
        val marker = Marker(mapView).apply {
            position = point
            title = when { isPickup -> "Alış noktası"; isStop1 -> "1. durak"; isStop2 -> "2. durak"; else -> "Varış noktası" }
            snippet = "Adres alınıyor..."
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon = BitmapDrawable(resources, createMapPin(if (isPickup) Color.rgb(0, 157, 145) else if (isStop1 || isStop2) Color.rgb(135, 95, 190) else Color.rgb(235, 137, 65)))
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
            settingPickupProgrammatically = true
            pickupAddress.setText(String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude))
            settingPickupProgrammatically = false
            mapSelectionMode = "destination"
            rideStatusLabel.text = "Alış noktası seçildi. Şimdi varış için haritaya dokun."
        } else if (isStop1 || isStop2) {
            if (isStop1) {
                stop1Marker?.let { mapView.overlays.remove(it) }
                stop1Marker = marker
                stop1Coordinates = Pair(point.latitude, point.longitude)
                settingStop1Programmatically = true
                stop1Address.setText(String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude))
                settingStop1Programmatically = false
            } else {
                stop2Marker?.let { mapView.overlays.remove(it) }
                stop2Marker = marker
                stop2Coordinates = Pair(point.latitude, point.longitude)
                settingStop2Programmatically = true
                stop2Address.setText(String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude))
                settingStop2Programmatically = false
            }
            estimatedFare = null
            estimatedDistanceKm = null
            fareLabel.text = "Duraklar eklendi; toplam ücret hesaplanıyor..."
            mapSelectionMode = "destination"
            rideStatusLabel.text = if (isStop1) "1. durak seçildi. İkinci durağı da haritadan seç." else "2. durak seçildi. Son varış noktasını belirleyebilirsin."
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
        if (pickupLocation != null && destinationCoordinates != null) calculateFare()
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
                        settingPickupProgrammatically = true
                        pickupAddress.setText(address)
                        settingPickupProgrammatically = false
                    } else if (isStop1 && stop1Marker === marker) {
                        settingStop1Programmatically = true
                        stop1Address.setText(address.ifBlank { String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude) })
                        settingStop1Programmatically = false
                        rideStatusLabel.text = "1. durak adresi seçildi."
                    } else if (isStop2 && stop2Marker === marker) {
                        settingStop2Programmatically = true
                        stop2Address.setText(address.ifBlank { String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude) })
                        settingStop2Programmatically = false
                        rideStatusLabel.text = "2. durak adresi seçildi."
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

    private fun searchDestinationAddresses(rawQuery: String, target: String = "destination") {
        val query = rawQuery.trim()
        val suggestions = when (target) {
            "pickup" -> pickupSuggestions
            "stop1" -> stop1Suggestions
            "stop2" -> stop2Suggestions
            else -> destinationSuggestions
        }
        val inputText = when (target) {
            "pickup" -> pickupAddress
            "stop1" -> stop1Address
            "stop2" -> stop2Address
            else -> destination
        }
        addressSearchRunnable?.let { addressSearchHandler.removeCallbacks(it) }
        addressSearchGeneration++
        val generation = addressSearchGeneration
        suggestions.removeAllViews()
        if (query.length < 2) {
            suggestions.visibility = View.GONE
            return
        }

        val task = Runnable {
            suggestions.removeAllViews()
            val loading = label("Adresler aranıyor…", 12f, Color.rgb(113, 124, 133), false)
            loading.setPadding(dp(10), dp(10), dp(10), dp(10))
            suggestions.addView(loading)
            suggestions.visibility = View.VISIBLE

            Thread {
                try {
                    // Search the full country; map position is only a ranking bias, not a geographic limit.
                    val regionalQuery = query
                    val encoded = URLEncoder.encode(regionalQuery, "UTF-8")
                    val origin = pickupLocation
                    val mapCenter = mapView.mapCenter
                    val biasLat = origin?.latitude ?: mapCenter.latitude
                    val biasLon = origin?.longitude ?: mapCenter.longitude

                    // Photon supports geographic biasing; prefer the pickup/map area without
                    // excluding valid addresses elsewhere in Mersin.
                    val photonFeatures = try {
                        val url = "https://photon.komoot.io/api/?q=$encoded&limit=20&lang=tr&lat=$biasLat&lon=$biasLon&zoom=13"
                        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 10000
                            readTimeout = 10000
                            setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0 (customer address search)")
                            setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9")
                        }
                        val body = try {
                            if (connection.responseCode !in 200..299) throw java.io.IOException("Photon HTTP ${connection.responseCode}")
                            connection.inputStream.bufferedReader().use { it.readText() }
                        } finally { connection.disconnect() }
                        org.json.JSONObject(body).optJSONArray("features") ?: JSONArray()
                    } catch (_: Exception) { JSONArray() }

                    // Nominatim is used when Photon has no usable matches. The full regional
                    // context and Turkish language preference help resolve incomplete queries.
                    val features = if (photonFeatures.length() > 0) {
                        photonFeatures
                    } else {
                        val fallbackEncoded = URLEncoder.encode(regionalQuery, "UTF-8")
                        val fallbackUrl = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=15&countrycodes=tr&accept-language=tr&q=$fallbackEncoded"
                        val connection = (URL(fallbackUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 12000
                            readTimeout = 12000
                            setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0 (customer address search)")
                            setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9")
                        }
                        val body = try {
                            if (connection.responseCode !in 200..299) throw java.io.IOException("Nominatim HTTP ${connection.responseCode}")
                            connection.inputStream.bufferedReader().use { it.readText() }
                        } finally { connection.disconnect() }
                        val results = JSONArray(body)
                        val normalized = JSONArray()
                        for (i in 0 until results.length()) {
                            val item = results.optJSONObject(i) ?: continue
                            val lat = item.optDouble("lat", Double.NaN)
                            val lon = item.optDouble("lon", Double.NaN)
                            if (lat.isNaN() || lon.isNaN()) continue
                            val address = item.optJSONObject("address")
                            val properties = org.json.JSONObject()
                                .put("name", item.optString("name").ifBlank { item.optString("display_name") })
                                .put("street", address?.optString("road").orEmpty())
                                .put("housenumber", address?.optString("house_number").orEmpty())
                                .put("district", address?.optString("city_district").orEmpty().ifBlank { address?.optString("suburb").orEmpty() })
                                .put("city", address?.optString("city").orEmpty().ifBlank { address?.optString("town").orEmpty() })
                                .put("state", address?.optString("state").orEmpty())
                            val geometry = org.json.JSONObject().put("coordinates", JSONArray().put(lon).put(lat))
                            normalized.put(org.json.JSONObject().put("properties", properties).put("geometry", geometry))
                        }
                        normalized
                    }

                    runOnUiThread {
                        if (generation != addressSearchGeneration || inputText.text.toString().trim() != query) return@runOnUiThread
                        suggestions.removeAllViews()
                        val candidates = ArrayList<Triple<String, Double, Double>>()
                        for (i in 0 until features.length()) {
                            val feature = features.optJSONObject(i) ?: continue
                            val properties = feature.optJSONObject("properties") ?: continue
                            val geometry = feature.optJSONObject("geometry") ?: continue
                            val coords = geometry.optJSONArray("coordinates") ?: continue
                            if (coords.length() < 2) continue
                            val lon = coords.optDouble(0, Double.NaN)
                            val lat = coords.optDouble(1, Double.NaN)
                            if (lat.isNaN() || lon.isNaN()) continue

                            val name = properties.optString("name").trim()
                            val street = properties.optString("street").trim()
                            val house = properties.optString("housenumber").trim()
                            val neighbourhood = properties.optString("suburb").trim()
                                .ifBlank { properties.optString("locality").trim() }
                            val district = properties.optString("district").trim()
                            val city = properties.optString("city").trim()
                            val state = properties.optString("state").trim()
                            val streetLine = listOf(street, house).filter { it.isNotBlank() }.joinToString(" ")
                            val labelText = listOf(name, streetLine, neighbourhood, district, city, state)
                                .filter { it.isNotBlank() }
                                .distinctBy { it.lowercase(Locale.forLanguageTag("tr-TR")) }
                                .joinToString(", ")
                            if (labelText.isBlank()) continue
                            if (candidates.none { it.first.equals(labelText, true) }) {
                                candidates.add(Triple(labelText, lat, lon))
                            }
                        }

                        val sortOrigin = pickupLocation
                        candidates.sortBy { candidate ->
                            val result = FloatArray(1)
                            Location.distanceBetween(
                                sortOrigin?.latitude ?: biasLat,
                                sortOrigin?.longitude ?: biasLon,
                                candidate.second,
                                candidate.third,
                                result
                            )
                            result[0]
                        }

                        if (candidates.isEmpty()) {
                            val empty = label("Bu adres bulunamadı. Mahalle veya cadde adıyla tekrar deneyebilir ya da haritadan konum seçebilirsin.", 12f, Color.rgb(113, 124, 133), false)
                            empty.setPadding(dp(10), dp(10), dp(10), dp(10))
                            suggestions.addView(empty)
                        } else {
                            candidates.take(12).forEachIndexed { index, candidate ->
                                val option = TextView(this).apply {
                                    text = "📍  ${candidate.first}"
                                    textSize = 12f
                                    setTextColor(Color.rgb(24, 31, 38))
                                    setPadding(dp(10), dp(11), dp(10), dp(11))
                                    background = rounded(Color.WHITE, 9)
                                    isClickable = true
                                    isFocusable = true
                                    setOnClickListener {
                                        addressSearchGeneration++
                                        addressSearchRunnable?.let { pending -> addressSearchHandler.removeCallbacks(pending) }
                                        suggestions.visibility = View.GONE
                                        if (target == "pickup") {
                                            val location = Location("address-search").apply {
                                                latitude = candidate.second
                                                longitude = candidate.third
                                                accuracy = 30f
                                                time = System.currentTimeMillis()
                                            }
                                            pickupLocation = location
                                            settingPickupProgrammatically = true
                                            pickupAddress.setText(candidate.first)
                                            settingPickupProgrammatically = false
                                            locationLabel.text = candidate.first
                                            val point = GeoPoint(candidate.second, candidate.third)
                                            pickupMarker?.let { mapView.overlays.remove(it) }
                                            pickupMarker = Marker(mapView).apply {
                                                position = point
                                                title = "Alış noktası"
                                                snippet = candidate.first
                                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                                icon = BitmapDrawable(resources, createMapPin(Color.rgb(0, 157, 145)))
                                            }
                                            mapView.overlays.add(pickupMarker)
                                            mapView.controller.animateTo(point)
                                            mapView.invalidate()
                                            if (destinationCoordinates != null) calculateFare()
                                            else rideStatusLabel.text = "Alış adresi seçildi. Şimdi varış adresini belirle."
                                            return@setOnClickListener
                                        }
                                        if (target == "stop1" || target == "stop2") {
                                            val point = GeoPoint(candidate.second, candidate.third)
                                            val isFirstStop = target == "stop1"
                                            val newMarker = Marker(mapView).apply {
                                                position = point
                                                title = if (isFirstStop) "1. durak" else "2. durak"
                                                snippet = candidate.first
                                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                                icon = BitmapDrawable(resources, createMapPin(Color.rgb(135, 95, 190)))
                                            }
                                            if (isFirstStop) {
                                                stop1Marker?.let { mapView.overlays.remove(it) }
                                                stop1Marker = newMarker
                                                stop1Coordinates = Pair(candidate.second, candidate.third)
                                            } else {
                                                stop2Marker?.let { mapView.overlays.remove(it) }
                                                stop2Marker = newMarker
                                                stop2Coordinates = Pair(candidate.second, candidate.third)
                                            }
                                            if (isFirstStop) settingStop1Programmatically = true else settingStop2Programmatically = true
                                            inputText.setText(candidate.first)
                                            if (isFirstStop) settingStop1Programmatically = false else settingStop2Programmatically = false
                                            suggestions.visibility = View.GONE
                                            mapView.overlays.add(newMarker)
                                            mapView.controller.animateTo(point)
                                            mapView.invalidate()
                                            if (pickupLocation != null && destinationCoordinates != null &&
                                                stop1Coordinates != null && stop2Coordinates != null) {
                                                calculateFare()
                                            } else if ((stop1Coordinates == null) != (stop2Coordinates == null)) {
                                                fareLabel.text = "Ücreti hesaplamak için diğer durağı da seç."
                                            }
                                            rideStatusLabel.text = "${if (isFirstStop) "1." else "2."} durak adresi seçildi."
                                            return@setOnClickListener
                                        }
                                        if (isChangingActiveRoute()) {
                                            proposeActiveRouteChange(candidate.first, candidate.second, candidate.third)
                                            return@setOnClickListener
                                        }
                                        destinationCoordinates = Pair(candidate.second, candidate.third)
                                        val point = GeoPoint(candidate.second, candidate.third)
                                        destinationMarker?.let { mapView.overlays.remove(it) }
                                        destinationMarker = Marker(mapView).apply {
                                            position = point
                                            title = "Varış noktası"
                                            snippet = candidate.first
                                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                            icon = BitmapDrawable(resources, createMapPin(Color.rgb(235, 137, 65)))
                                        }
                                        mapView.overlays.add(destinationMarker)
                                        settingDestinationProgrammatically = true
                                        destination.setText(candidate.first)
                                        settingDestinationProgrammatically = false
                                        mapView.controller.animateTo(point)
                                        mapView.invalidate()
                                        estimatedFare = null
                                        estimatedDistanceKm = null
                                        estimatedDestination = null
                                        if (pickupLocation != null) calculateFare()
                                        else {
                                            fareLabel.text = "Varış seçildi. Alış konumun bekleniyor."
                                            rideStatusLabel.text = "Alış konumunu belirleyince ücret otomatik hesaplanacak."
                                        }
                                    }
                                }
                                suggestions.addView(option, LinearLayout.LayoutParams(-1, -2))
                                if (index < candidates.size - 1) {
                                    suggestions.addView(View(this).apply {
                                        setBackgroundColor(Color.rgb(228, 234, 236))
                                    }, LinearLayout.LayoutParams(-1, dp(1)))
                                }
                            }
                        }
                        suggestions.visibility = View.VISIBLE
                    }
                } catch (_: Exception) {
                    runOnUiThread {
                        if (generation == addressSearchGeneration) {
                            suggestions.removeAllViews()
                            val failed = label("Adres önerileri şu anda alınamadı. Haritadan konum seçebilirsin.", 11f, Color.rgb(113, 124, 133), false)
                            failed.setPadding(dp(10), dp(9), dp(10), dp(9))
                            suggestions.addView(failed)
                            suggestions.visibility = View.VISIBLE
                        }
                    }
                }
            }.start()
        }
        addressSearchRunnable = task
        addressSearchHandler.postDelayed(task, 650)
    }

    private fun createMapPin(color: Int): Bitmap {
        val size = dp(56)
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
        val existing = auth.currentUser
        if (existing != null) {
            startPublicDriverMapListener()
            loadPassengerProfile(existing.uid)
            return
        }
        auth.signInAnonymously()
            .addOnSuccessListener { result ->
                val uid = result.user?.uid ?: return@addOnSuccessListener
                startPublicDriverMapListener()
                loadPassengerProfile(uid)
            }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Bağlantı kurulamadı: ${error.localizedMessage ?: "Tekrar deneyin"}"
            }
    }

    private fun loadPassengerProfile(uid: String) {
        FirebaseFirestore.getInstance().collection("users").document(uid).get()
            .addOnSuccessListener { profile ->
                val savedName = profile.getString("displayName")?.trim().orEmpty()
                val savedPhone = profile.getString("phoneNumber")?.trim().orEmpty()
                if (savedName.isNotBlank() && savedPhone.matches(Regex("^05\\d{9}$"))) {
                    customerName = savedName
                    customerPhone = savedPhone
                    rideStatusLabel.text = "Merhaba $savedName • Taksi çağırabilirsin"
                    loadRatingSummary(uid) { average, count ->
                        if (count > 0) rideStatusLabel.text =
                            "Merhaba $savedName • Yolcu puanın: ★ %.1f (%d)".format(Locale.US, average, count)
                    }
                } else {
                    showPassengerRegistration(uid, savedName, savedPhone)
                }
            }
            .addOnFailureListener {
                rideStatusLabel.text = "Yolcu kaydı alınamadı. İnternet bağlantını kontrol et."
            }
    }

    private fun showPassengerRegistration(
        uid: String,
        previousName: String = "",
        previousPhone: String = ""
    ) {
        val nameInput = EditText(this).apply {
            hint = "Adın ve soyadın"
            setText(previousName)
            textSize = 16f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val phoneInput = EditText(this).apply {
            hint = "05XXXXXXXXX"
            setText(previousPhone)
            textSize = 16f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            filters = arrayOf(android.text.InputFilter.LengthFilter(11))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
            addView(TextView(this@MainActivity).apply {
                text = "Adını ve telefon numaranı gir. Telefon numaran yolcu profilinde gizli tutulur."
                textSize = 13f
                setTextColor(Color.rgb(205, 220, 239))
                setPadding(0, 0, 0, dp(10))
            })
            addView(nameInput, LinearLayout.LayoutParams(-1, dp(52)))
            addView(phoneInput, LinearLayout.LayoutParams(-1, dp(52)).apply {
                topMargin = dp(10)
            })
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Yolcu kaydı")
            .setView(panel)
            .setCancelable(false)
            .setPositiveButton("Kaydı tamamla", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val enteredName = nameInput.text.toString().trim().replace(Regex("\\s+"), " ")
                val enteredPhone = phoneInput.text.toString().filter { it.isDigit() }
                if (enteredName.length !in 2..60 || enteredName.split(" ").size < 2) {
                    nameInput.error = "Lütfen adını ve soyadını yaz"
                    return@setOnClickListener
                }
                if (!enteredPhone.matches(Regex("^05\\d{9}$"))) {
                    phoneInput.error = "Telefon numarası 05XXXXXXXXX biçiminde olmalı"
                    return@setOnClickListener
                }
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled = false
                val profileRef = FirebaseFirestore.getInstance().collection("users").document(uid)
                val profileData = mapOf(
                    "displayName" to enteredName,
                    "phoneNumber" to enteredPhone
                )
                // İşlemi transaction yerine tek profil okuması ve tek yazma ile tamamla.
                // Böylece transaction tekrar denemelerinin gereksiz istek üretmesi önlenir.
                profileRef.get()
                    .addOnSuccessListener { existingProfile ->
                        val saveTask = if (existingProfile.exists()) {
                            profileRef.update(profileData)
                        } else {
                            profileRef.set(
                                profileData + ("createdAt" to FieldValue.serverTimestamp())
                            )
                        }
                        saveTask
                            .addOnSuccessListener {
                                customerName = enteredName
                                customerPhone = enteredPhone
                                rideStatusLabel.text = "Merhaba $enteredName • Taksi çağırabilirsin"
                                dialog.dismiss()
                            }
                            .addOnFailureListener { error ->
                                android.util.Log.e("PassengerRegistration", "users/$uid save failed", error)
                                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled = true
                                phoneInput.error = "Kayıt hatası: ${error.localizedMessage ?: "Tekrar deneyin"}"
                            }
                    }
                    .addOnFailureListener { error ->
                        android.util.Log.e("PassengerRegistration", "users/$uid profile read failed", error)
                        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        phoneInput.error = "Kayıt hatası: ${error.localizedMessage ?: "Tekrar deneyin"}"
                    }
            }
        }
        dialog.show()
    }
    private fun isChangingActiveRoute(): Boolean =
        currentRideId != null && currentRideStatus == "inProgress"

    // Yolcu onay vermeden mevcut rota ve ücret Firestore'da değiştirilmez.
    private fun proposeActiveRouteChange(name: String, endLat: Double, endLon: Double) {
        val rideId = currentRideId ?: return
        if (!isChangingActiveRoute()) {
            rideStatusLabel.text = "Rota yalnızca yolculuk devam ederken değiştirilebilir."
            return
        }
        if (name.isBlank() || endLat !in -90.0..90.0 || endLon !in -180.0..180.0) {
            rideStatusLabel.text = "Geçerli bir varış noktası seç."
            return
        }
        rideStatusLabel.text = "Sürücünün konumuna göre yeni mesafe ve ücret hesaplanıyor..."
        val rideRef = FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
        rideRef.get().addOnSuccessListener { ride ->
            if (!ride.exists() || ride.getString("status") != "inProgress" ||
                ride.getString("customerId") != FirebaseAuth.getInstance().currentUser?.uid) {
                rideStatusLabel.text = "Yolculuk durumu değişti. Yeni rota gönderilemedi."
                return@addOnSuccessListener
            }
            val driverPoint = ride.get("driverLocation") as? Map<*, *>
            val startLat = (driverPoint?.get("latitude") as? Number)?.toDouble()
            val startLon = (driverPoint?.get("longitude") as? Number)?.toDouble()
            if (startLat == null || startLon == null) {
                rideStatusLabel.text = "Sürücünün güncel konumu alınamadı. Biraz sonra tekrar dene."
                return@addOnSuccessListener
            }
            Thread {
                try {
                    val routeUrl = "https://router.project-osrm.org/route/v1/driving/$startLon,$startLat;$endLon,$endLat?overview=false"
                    val connection = (URL(routeUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 15000
                        setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0")
                    }
                    val body = try {
                        if (connection.responseCode !in 200..299) throw java.io.IOException("Rota servisi yanıt vermedi.")
                        connection.inputStream.bufferedReader().use { it.readText() }
                    } finally { connection.disconnect() }
                    val root = org.json.JSONObject(body)
                    val routes = root.optJSONArray("routes")
                    if (root.optString("code") != "Ok" || routes == null || routes.length() == 0) {
                        throw IllegalStateException("Yeni güzergâh bulunamadı.")
                    }
                    val km = routes.getJSONObject(0).getDouble("distance") / 1000.0
                    val fare = if (km <= 3.0) 230 else ceil(50.0 + km * 60.0).toInt()
                    runOnUiThread {
                        if (!isChangingActiveRoute() || currentRideId != rideId) return@runOnUiThread
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Yeni rotayı onayla")
                            .setMessage(
                                "Yeni varış noktası:\n$name\n\n" +
                                    String.format(Locale.getDefault(), "Sürücünün konumundan mesafe: %.1f km\nYeni tahmini ücret: %d TL", km, fare) +
                                    "\n\nOnaylarsan sürücünün rotası ve ücreti güncellenecek."
                            )
                            .setNegativeButton("VAZGEÇ") { _, _ ->
                                rideRef.get().addOnSuccessListener { latest ->
                                    settingDestinationProgrammatically = true
                                    destination.setText(latest.getString("destination").orEmpty())
                                    settingDestinationProgrammatically = false
                                    rideStatusLabel.text = "Mevcut rota korundu."
                                }
                            }
                            .setPositiveButton("ROTAYI VE ÜCRETİ ONAYLA") { _, _ ->
                                rideRef.update(
                                    mapOf(
                                        "destination" to name,
                                        "destinationLocation" to mapOf("latitude" to endLat, "longitude" to endLon),
                                        "distanceKm" to km,
                                        "estimatedFare" to fare,
                                        "routeUpdatedAt" to FieldValue.serverTimestamp()
                                    )
                                ).addOnSuccessListener {
                                    destinationCoordinates = Pair(endLat, endLon)
                                    estimatedDistanceKm = km
                                    estimatedFare = fare
                                    estimatedDestination = name
                                    settingDestinationProgrammatically = true
                                    destination.setText(name)
                                    settingDestinationProgrammatically = false
                                    destinationMarker?.let { mapView.overlays.remove(it) }
                                    destinationMarker = Marker(mapView).apply {
                                        position = GeoPoint(endLat, endLon)
                                        title = "Yeni varış noktası"
                                        snippet = name
                                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                        icon = BitmapDrawable(resources, createMapPin(Color.rgb(235, 137, 65)))
                                    }
                                    mapView.overlays.add(destinationMarker)
                                    drawRoadRoute(startLat, startLon, endLat, endLon)
                                    fareLabel.text = String.format(Locale.getDefault(), "Yeni rota: %.1f km  •  %d TL", km, fare)
                                    rideStatusLabel.text = "Yeni rota ve ücret sürücüye gönderildi."
                                    mapView.invalidate()
                                }.addOnFailureListener { error ->
                                    rideStatusLabel.text = "Rota güncellenemedi: " + (error.localizedMessage ?: "Bağlantını kontrol et")
                                }
                            }
                            .show()
                    }
                } catch (error: Exception) {
                    runOnUiThread {
                        rideStatusLabel.text = error.localizedMessage ?: "Yeni rota hesaplanamadı."
                    }
                }
            }.start()
        }.addOnFailureListener { error ->
            rideStatusLabel.text = "Sürücü konumu alınamadı: " + (error.localizedMessage ?: "Tekrar dene")
        }
    }

    private fun calculateFare() {
        val pickup = pickupLocation ?: return
        val pinnedDestination = destinationCoordinates ?: return
        if (fareCalculationInProgress || currentRideId != null) return

        fareCalculationInProgress = true
        fareLabel.text = "Yol mesafesi ve ücret hesaplanıyor..."
        val startLat = pickup.latitude
        val startLon = pickup.longitude
        val endLat = pinnedDestination.first
        val endLon = pinnedDestination.second
        val stops = listOfNotNull(stop1Coordinates, stop2Coordinates)
        if ((stop1Coordinates == null) != (stop2Coordinates == null)) {
            fareCalculationInProgress = false
            fareLabel.text = "İki durak da seçilmeli veya ikisi de boş bırakılmalı."
            return
        }

        Thread {
            try {
                // OSRM calculates the full road distance through the selected stops in order.
                val routeCoordinates = mutableListOf("$startLon,$startLat")
                stops.forEach { routeCoordinates.add("${it.second},${it.first}") }
                routeCoordinates.add("$endLon,$endLat")
                val routeUrl = "https://router.project-osrm.org/route/v1/driving/${routeCoordinates.joinToString(";")}?overview=false"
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
                // Current tariff: up to 3 km is a fixed 230 TL; above 3 km is 50 TL + 60 TL/km.
                val fare = if (km <= 3.0) 230 else ceil(50.0 + km * 60.0).toInt()

                runOnUiThread {
                    fareCalculationInProgress = false
                    val currentPickup = pickupLocation
                    val currentDestination = destinationCoordinates
                    val sameRoute = currentPickup != null && currentDestination != null &&
                        currentPickup.latitude == startLat && currentPickup.longitude == startLon &&
                        currentDestination.first == endLat && currentDestination.second == endLon &&
                        stops == listOfNotNull(stop1Coordinates, stop2Coordinates)
                    if (!sameRoute) {
                        if (currentPickup != null && currentDestination != null) calculateFare()
                        return@runOnUiThread
                    }
                    estimatedDistanceKm = km
                    estimatedFare = fare
                    estimatedDestination = destination.text.toString().trim()
                    drawRoadRoute(startLat, startLon, endLat, endLon, true)
                    fareLabel.text = String.format(Locale.getDefault(), "Tahmini %.1f km  •  %d TL", km, fare)
                    rideStatusLabel.text = "Ücret otomatik hesaplandı. Taksi çağırabilirsin."
                }
            } catch (e: Exception) {
                runOnUiThread {
                    fareCalculationInProgress = false
                    estimatedFare = null
                    estimatedDistanceKm = null
                    estimatedDestination = null
                    fareLabel.text = "Ücret hesaplanamadı. Harita noktalarını tekrar seç."
                    rideStatusLabel.text = e.localizedMessage ?: "Rota servisine ulaşılamadı."
                }
            }
        }.start()
    }

    private fun requestTaxi() {
        // Yolcu haritadaki taksi simgesine dokunmak zorunda değildir.
        // Alış konumuna en yakın, konumu güncel ve çevrimiçi sürücü otomatik seçilir.
        val pickup = pickupLocation
        if (pickup == null) {
            rideStatusLabel.text = "Alış konumun belirleniyor. Konum iznini kontrol et."
            getMyLocation()
            return
        }
        if (currentRideId != null) {
            rideStatusLabel.text = "Zaten açık bir taksi çağrın var."
            return
        }
        rideStatusLabel.text = "Alış konumuna en yakın çevrimiçi taksi aranıyor..."
        FirebaseFirestore.getInstance().collection("publicDriverLocations")
            .whereEqualTo("isOnline", true)
            .get()
            .addOnSuccessListener { snapshot ->
                val now = System.currentTimeMillis()
                val nearestDriverId = snapshot.documents.mapNotNull { driver ->
                    val updatedAt = driver.getTimestamp("updatedAt")?.toDate()?.time ?: return@mapNotNull null
                    if (now - updatedAt > 90000L || updatedAt > now + 30000L) return@mapNotNull null
                    val lat = (driver.get("latitude") as? Number)?.toDouble() ?: return@mapNotNull null
                    val lon = (driver.get("longitude") as? Number)?.toDouble() ?: return@mapNotNull null
                    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
                    val distance = FloatArray(1)
                    Location.distanceBetween(pickup.latitude, pickup.longitude, lat, lon, distance)
                    driver.id to distance[0]
                }.minByOrNull { it.second }?.first

                if (nearestDriverId == null) {
                    rideStatusLabel.text = "Şu anda konumu güncel çevrimiçi taksi bulunamadı. Biraz sonra tekrar dene."
                    return@addOnSuccessListener
                }
                selectedDriverId = nearestDriverId
                createTaxiRequest(nearestDriverId)
            }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Çevrimiçi taksiler kontrol edilemedi: ${error.localizedMessage}"
            }
    }

    private fun createTaxiRequest(selectedDriver: String) {
        val address = destination.text.toString().trim()
        if (address.isEmpty()) {
            destination.error = "Lütfen gideceğin yeri yaz"
            destination.requestFocus()
            return
        }
        if (estimatedFare == null || destinationCoordinates == null || estimatedDistanceKm == null) {
            rideStatusLabel.text = "Alış ve varış noktalarını haritadan seç; ücret otomatik hesaplansın."
            return
        }
        if ((stop1Coordinates == null) != (stop2Coordinates == null)) {
            rideStatusLabel.text = "Lütfen hem 1. hem 2. durağı seç veya ikisini de boş bırak."
            return
        }
        val pickup = pickupLocation
        if (pickup == null) {
            rideStatusLabel.text = "Önce konumunu belirlemelisin."
            getMyLocation()
            return
        }
        val user = FirebaseAuth.getInstance().currentUser
        if (customerName.isBlank()) {
            rideStatusLabel.text = "Önce yolcu kaydını tamamlamalısın."
            if (user != null) loadPassengerProfile(user.uid) else ensureCustomerSession()
            return
        }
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
        val sharePhone = sharePhoneWithDriverCheck.isChecked &&
            customerPhone.matches(Regex("^05\\d{9}$"))
        val data = hashMapOf<String, Any?>(
            "customerId" to user.uid,
            "customerName" to customerName,
            "pickup" to mapOf("latitude" to pickup.latitude, "longitude" to pickup.longitude),
            "destination" to address,
            "destinationLocation" to mapOf(
                "latitude" to destinationCoordinates!!.first,
                "longitude" to destinationCoordinates!!.second
            ),
            "distanceKm" to estimatedDistanceKm!!,
            "estimatedFare" to estimatedFare!!,
            "status" to "pending",
            "driverId" to null,
            "targetDriverId" to selectedDriver,
            "createdAt" to FieldValue.serverTimestamp()
        )
        // Older deployed Firestore rules reject the new consent field when sharing is off.
        data["passengerCount"] = if (passengerCountSpinner.selectedItemPosition == 1) 2 else 1
        if (stop1Coordinates != null && stop2Coordinates != null) {
            data["stop1"] = stop1Address.text.toString().trim()
            data["stop1Location"] = mapOf("latitude" to stop1Coordinates!!.first, "longitude" to stop1Coordinates!!.second)
            data["stop2"] = stop2Address.text.toString().trim()
            data["stop2Location"] = mapOf("latitude" to stop2Coordinates!!.first, "longitude" to stop2Coordinates!!.second)
            data["currentStopIndex"] = 0
        }
        if (sharePhone) data["phoneSharingConsent"] = true
        val db = FirebaseFirestore.getInstance()
        val rideRef = db.collection("rideRequests").document()
        val batch = db.batch()
        batch.set(rideRef, data)
        if (sharePhone) {
            batch.set(db.collection("rideContacts").document(rideRef.id), mapOf(
                "customerId" to user.uid,
                "phoneNumber" to customerPhone
            ))
        }
        batch.commit()
            .addOnSuccessListener {
                currentRideId = rideRef.id
                rideStatusLabel.text = "Taksi aranıyor. Sürücü yanıtı bekleniyor..."
                rideListener?.remove()
                rideListener = rideRef.addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        rideStatusLabel.text = "Çağrı durumu alınamadı: ${error.localizedMessage}"
                        return@addSnapshotListener
                    }
                    if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
                    val rideStatus = snapshot.getString("status")
                    currentRideStatus = rideStatus
                    when (rideStatus) {
                        "pending" -> {
                            driverInfoCard.visibility = View.GONE
                            rideStatusLabel.text = "Yakındaki sürücüler aranıyor..."
                            cancelRideButton.visibility = View.VISIBLE
                        }
                        "accepted" -> {
                            driverInfoCard.visibility = View.VISIBLE
                            rideStatusLabel.text = "Taksi kabul edildi. Sürücün yola çıkıyor."
                            cancelRideButton.visibility = View.VISIBLE
                        }
                        "arrived" -> {
                            driverInfoCard.visibility = View.VISIBLE
                            if (lastDriverArrivalNotifiedId != snapshot.id) {
                                lastDriverArrivalNotifiedId = snapshot.id
                                showDriverArrivedNotification(snapshot.id)
                            }
                            rideStatusLabel.text = "Taksin geldi! Seni bekliyor."
                            cancelRideButton.visibility = View.VISIBLE
                        }
                        "inProgress" -> {
                            driverInfoCard.visibility = View.VISIBLE
                            rideStatusLabel.text = "Yolculuğun başladı."
                            cancelRideButton.visibility = View.VISIBLE
                        }
                        "completed" -> {
                            val completedRideId = snapshot.id
                            val driverId = snapshot.getString("driverId").orEmpty()
                            if (driverId.isNotBlank()) showRideRatingPrompt(completedRideId, driverId, "driver")
                            val finalFare = (snapshot.get("finalFare") as? Number)?.toInt()
                            val finalDistance = (snapshot.get("actualDistanceKm") as? Number)?.toDouble()
                            val completedMessage = if (finalFare != null) {
                                "Yolculuk tamamlandı. Kesin ücret: $finalFare TL" +
                                    (if (finalDistance != null) " • Gerçek mesafe: %.2f km".format(Locale("tr", "TR"), finalDistance) else "")
                            } else "Yolculuk tamamlandı."
                            clearCancelledRideUi(completedMessage)
                        }
                        "cancelled" -> {
                            val cancelledBy = snapshot.getString("cancelledBy")
                            val rejectedByDriver = snapshot.getTimestamp("rejectedAt") != null
                            if (cancelledBy == "driver" && lastDriverCancellationNotifiedId != snapshot.id) {
                                lastDriverCancellationNotifiedId = snapshot.id
                                showDriverCancellationNotification(snapshot.id, rejectedByDriver)
                                android.app.AlertDialog.Builder(this)
                                    .setTitle(
                                        if (rejectedByDriver) "⚠ SÜRÜCÜ ÇAĞRIYI REDDETTİ"
                                        else "⚠ SÜRÜCÜ YOLCULUĞU İPTAL ETTİ"
                                    )
                                    .setMessage(
                                        if (rejectedByDriver) "Sürücü şu an çağrını kabul edemedi. Yeni bir taksi çağırabilirsin."
                                        else "Sürücü yolculuğu iptal etti. Yeni bir taksi çağırabilirsin."
                                    )
                                    .setCancelable(false)
                                    .setPositiveButton("TAMAM", null)
                                    .show()
                            }
                            clearCancelledRideUi(
                                if (rejectedByDriver) "Sürücü çağrıyı reddetti. Yeni taksi çağırabilirsin."
                                else "Yolculuk iptal edildi. Yeni çağrı oluşturabilirsin."
                            )
                        }
                    }
                    if (rideStatus in listOf("accepted", "arrived", "inProgress")) {
                        updateDriverMarker(
                            snapshot.get("driverLocation") as? Map<*, *>,
                            snapshot.get("pickup") as? Map<*, *>,
                            rideStatus == "accepted"
                        )
                    }
                }
            }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Çağrı gönderilemedi: ${error.localizedMessage ?: "Bağlantını kontrol et"}"
            }
    }

    private fun ensureCustomerCancellationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val audio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val manager = getSystemService(NotificationManager::class.java)

        val rejectedChannel = NotificationChannel(
            "driver_rejected_custom_v1",
            "Sürücü çağrıyı reddetti",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sürücü çağrıyı kabul edemediğinde özel kısa uyarı sesi"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 120, 250)
            setSound(Uri.parse("android.resource://$packageName/${R.raw.driver_rejected}"), audio)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        val cancelledChannel = NotificationChannel(
            "driver_cancelled_custom_v1",
            "Sürücü yolculuğu iptal etti",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sürücü yolculuğu iptal ettiğinde özel uyarı sesi"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 150, 350, 150, 350)
            setSound(Uri.parse("android.resource://$packageName/${R.raw.driver_cancelled}"), audio)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        val arrivedChannel = NotificationChannel(
            "driver_arrived_custom_v1",
            "Taksi adrese ulaştı",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Taksi müşteri alış adresine ulaştığında sesli uyarı"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 300)
            setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI, audio)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannels(listOf(rejectedChannel, cancelledChannel, arrivedChannel))
    }

    private fun showDriverArrivedNotification(rideId: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return

        val openApp = PendingIntent.getActivity(
            this,
            rideId.hashCode() xor 0x415252,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val message = "Taksin alış adresine ulaştı. Sürücün seni bekliyor."
        val notification = NotificationCompat.Builder(this, "driver_arrived_custom_v1")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("TAKSİN GELDİ")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setVisibility(android.app.Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(rideId.hashCode() xor 0x415252, notification)
    }

    private fun showDriverCancellationNotification(rideId: String, rejected: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return
        val openApp = PendingIntent.getActivity(
            this,
            rideId.hashCode() xor 0x445256,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (rejected) "⚠ SÜRÜCÜ ÇAĞRIYI REDDETTİ" else "⚠ SÜRÜCÜ YOLCULUĞU İPTAL ETTİ"
        val message = if (rejected) {
            "Sürücü şu an çağrını kabul edemedi. Yeni taksi çağırabilirsin."
        } else {
            "Sürücü yolculuğu iptal etti. Yeni taksi çağırabilirsin."
        }
        val channelId = if (rejected) "driver_rejected_custom_v1" else "driver_cancelled_custom_v1"
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(rideId.hashCode() xor 0x445256, notification)
    }

    private fun showRideRatingPrompt(rideId: String, rateeId: String, rateeRole: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val ratingRef = FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
            .collection("ratings").document(uid)
        ratingRef.get().addOnCompleteListener { task ->
            if (task.isSuccessful && task.result?.exists() == true) return@addOnCompleteListener

            val accent = Color.rgb(255, 196, 45)
            val surface = Color.rgb(16, 27, 43)
            val tile = Color.rgb(29, 42, 60)
            val softText = Color.rgb(210, 222, 238)
            val form = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(16), dp(18), dp(12))
                background = rounded(surface, 20)
            }
            form.addView(TextView(this).apply {
                text = "YOLCULUK DEĞERLENDİRMESİ"
                textSize = 10f
                letterSpacing = .14f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(accent)
            })
            form.addView(TextView(this).apply {
                text = "Sürücünü değerlendir ⭐"
                textSize = 21f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(0, dp(5), 0, dp(3))
            })
            form.addView(TextView(this).apply {
                text = "Sürücü deneyimini 1–5 yıldız arasında puanla.\nGörüşün diğer kullanıcıların doğru seçim yapmasına yardımcı olur."
                textSize = 12f
                setTextColor(softText)
                setPadding(0, 0, 0, dp(12))
            })
            form.addView(TextView(this).apply {
                text = "PUANIN"
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(softText)
                setPadding(0, dp(3), 0, dp(5))
            })

            var selectedStars = 5
            val starRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(5), dp(7), dp(5), dp(7))
                background = rounded(tile, 14)
            }
            val starViews = mutableListOf<TextView>()
            fun refreshStars() {
                starViews.forEachIndexed { index, view ->
                    val active = index < selectedStars
                    view.setTextColor(if (active) accent else Color.rgb(111, 128, 150))
                    view.background = rounded(if (index + 1 == selectedStars) Color.rgb(67, 57, 31) else Color.TRANSPARENT, 10)
                }
            }
            (1..5).forEach { value ->
                val star = TextView(this).apply {
                    text = "★"
                    textSize = 29f
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    contentDescription = "$value yıldız"
                    setOnClickListener {
                        selectedStars = value
                        refreshStars()
                    }
                }
                starViews.add(star)
                starRow.addView(star, LinearLayout.LayoutParams(0, dp(48), 1f))
            }
            form.addView(starRow)
            refreshStars()

            form.addView(TextView(this).apply {
                text = "Neyi beğendin? (İsteğe bağlı)"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(0, dp(14), 0, dp(7))
            })
            val tagOptions = listOf("Dakik", "Güvenli sürüş", "Nazik", "Temiz araç", "İyi iletişim")
            val selectedTags = mutableSetOf<String>()
            tagOptions.forEach { tag ->
                val check = android.widget.CheckBox(this).apply {
                    text = tag
                    textSize = 14f
                    minHeight = dp(48)
                    setTextColor(Color.WHITE)
                    buttonTintList = android.content.res.ColorStateList.valueOf(accent)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    background = rounded(tile, 12)
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) selectedTags.add(tag) else selectedTags.remove(tag)
                    }
                }
                form.addView(check, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(6)
                })
            }

            form.addView(TextView(this).apply {
                text = "EK NOT"
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(softText)
                setPadding(0, dp(9), 0, dp(5))
            })
            val comment = EditText(this).apply {
                hint = "Yorumunu yazabilirsin (isteğe bağlı)"
                textSize = 13f
                setTextColor(Color.WHITE)
                setHintTextColor(Color.rgb(157, 171, 190))
                maxLines = 3
                minLines = 2
                gravity = Gravity.TOP
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = rounded(tile, 12)
            }
            form.addView(comment, LinearLayout.LayoutParams(-1, -2))

            val dialog = android.app.AlertDialog.Builder(this)
                .setView(form)
                .setNegativeButton("ŞİMDİ DEĞİL", null)
                .setPositiveButton("PUANI GÖNDER", null)
                .create()
            dialog.setOnShowListener {
                dialog.window?.setBackgroundDrawable(rounded(surface, 22))
                dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), -2)
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).apply {
                    setTextColor(accent)
                    typeface = Typeface.DEFAULT_BOLD
                    setOnClickListener {
                        isEnabled = false
                        val data = hashMapOf<String, Any>(
                            "raterId" to uid, "rateeId" to rateeId, "raterRole" to "passenger", "rateeRole" to rateeRole,
                            "stars" to selectedStars, "tags" to selectedTags.toList(),
                            "comment" to comment.text.toString().trim().take(300),
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                        ratingRef.set(data).addOnSuccessListener {
                            dialog.dismiss()
                            loadRatingSummary(uid) { average, count -> rideStatusLabel.text = "Yolculuk tamamlandı. Profil puanın: ★ %.1f (%d değerlendirme)".format(Locale.US, average, count) }
                        }.addOnFailureListener { error ->
                            isEnabled = true
                            rideStatusLabel.text = "Puan kaydedilemedi: ${error.localizedMessage ?: "Bağlantıyı kontrol et"}"
                        }
                    }
                }
                dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).setTextColor(softText)
            }
            dialog.show()
        }
    }

    private fun loadRatingSummary(uid: String, onLoaded: (Double, Int) -> Unit) {
        FirebaseFirestore.getInstance().collectionGroup("ratings")
            .whereEqualTo("rateeId", uid).get()
            .addOnSuccessListener { result ->
                val values = result.documents.mapNotNull { (it.getLong("stars"))?.toInt() }
                    .filter { it in 1..5 }
                val average = if (values.isEmpty()) 0.0 else values.average()
                onLoaded(average, values.size)
            }
            .addOnFailureListener { onLoaded(0.0, 0) }
    }

    private fun clearCancelledRideUi(message: String) {
        driverInfoCard.visibility = View.GONE
        currentRideId = null
        currentRideStatus = null
        selectedDriverId = null
        if (::callTaxiButton.isInitialized) callTaxiButton.text = "TAKSİ ÇAĞIR  →"
        cancelRideButton.visibility = View.GONE
        cancelRideButton.isEnabled = true
        rideListener?.remove()
        rideListener = null

        driverMarker?.let { mapView.overlays.remove(it) }
        driverMarker = null
        routeLine?.let { mapView.overlays.remove(it) }
        routeLine = null
        driverApproachRouteLine?.let { mapView.overlays.remove(it) }
        driverApproachRouteLine = null
        approachRouteRequestId++
        lastApproachRouteStartLat = null
        lastApproachRouteStartLon = null
        lastApproachRouteRequestAt = 0L
        destinationMarker?.let { mapView.overlays.remove(it) }
        destinationMarker = null
        stop1Marker?.let { mapView.overlays.remove(it) }
        stop2Marker?.let { mapView.overlays.remove(it) }
        stop1Marker = null
        stop2Marker = null
        stop1Coordinates = null
        stop2Coordinates = null
        stop1Address.setText("")
        stop2Address.setText("")
        passengerCountSpinner.setSelection(0)
        destinationCoordinates = null
        estimatedFare = null
        estimatedDistanceKm = null
        estimatedDestination = null
        fareCalculationInProgress = false

        settingDestinationProgrammatically = true
        destination.setText("")
        settingDestinationProgrammatically = false
        destinationSuggestions.removeAllViews()
        fareLabel.text = "Alış ve varış noktalarını seçince ücret otomatik hesaplanır"
        mapSelectionMode = "destination"
        rideStatusLabel.text = message
        mapView.invalidate()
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
                        clearCancelledRideUi("Yolculuk iptal edildi. Yeni çağrı oluşturabilirsin.")
                    }
                    .addOnFailureListener { error ->
                        cancelRideButton.isEnabled = true
                        rideStatusLabel.text = "İptal edilemedi: " + (error.localizedMessage ?: "Tekrar deneyin")
                    }
            }
            .show()
    }

    // Draw the OSRM road route with a rounded, high-contrast halo and teal center line.
    private fun drawRoadRoute(startLat: Double, startLon: Double, endLat: Double, endLon: Double, throughStops: Boolean = false) {
        Thread {
            try {
                val routeCoordinates = mutableListOf("$startLon,$startLat")
                if (throughStops) {
                    stop1Coordinates?.let { routeCoordinates.add("${it.second},${it.first}") }
                    stop2Coordinates?.let { routeCoordinates.add("${it.second},${it.first}") }
                }
                routeCoordinates.add("$endLon,$endLat")
                val url = "https://router.project-osrm.org/route/v1/driving/${routeCoordinates.joinToString(";")}?overview=full&geometries=geojson"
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
                    routeLineHalo?.let { mapView.overlays.remove(it) }
                    // Soft white casing keeps the route legible over every map tile.
                    val halo = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.argb(225, 255, 255, 255)
                        outlinePaint.strokeWidth = dp(12).toFloat()
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                        outlinePaint.isAntiAlias = true
                    }
                    val line = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.rgb(25, 118, 255)
                        outlinePaint.strokeWidth = dp(6).toFloat()
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                        outlinePaint.isAntiAlias = true
                    }
                    routeLineHalo = halo
                    routeLine = line
                    mapView.overlays.add(halo)
                    mapView.overlays.add(line)
                    mapView.invalidate()
                }
            } catch (_: Exception) { }
        }.start()
    }

    private fun updateDriverMarker(
        location: Map<*, *>?,
        pickup: Map<*, *>?,
        isApproachingPickup: Boolean
    ) {
        val latitude = (location?.get("latitude") as? Number)?.toDouble() ?: return
        val longitude = (location?.get("longitude") as? Number)?.toDouble() ?: return
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return

        val point = GeoPoint(latitude, longitude)
        val isFirstDriverPosition = driverMarker == null
        val marker = driverMarker ?: Marker(mapView).also { newMarker ->
            newMarker.title = "Sürücünüz"
            newMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            newMarker.icon = BitmapDrawable(resources, createRedDirectionArrow())
            mapView.overlays.add(newMarker)
            driverMarker = newMarker
        }
        marker.position = point

        val pickupLat = (pickup?.get("latitude") as? Number)?.toDouble()
        val pickupLon = (pickup?.get("longitude") as? Number)?.toDouble()
        if (isApproachingPickup && pickupLat != null && pickupLon != null &&
            pickupLat in -90.0..90.0 && pickupLon in -180.0..180.0) {
            drawDriverApproachRoute(latitude, longitude, pickupLat, pickupLon)
        } else {
            driverApproachRouteLine?.let { mapView.overlays.remove(it) }
            driverApproachRouteLine = null
            approachRouteRequestId++
            lastApproachRouteStartLat = null
            lastApproachRouteStartLon = null
            lastApproachRouteRequestAt = 0L
        }

        // Center the map on the driver's first received position so the marker is visible.
        if (isFirstDriverPosition) {
            mapView.controller.animateTo(point)
            mapView.controller.setZoom(16.5)
        }
        mapView.invalidate()
    }

    // Draw the driver's actual road route to the pickup point on the passenger's map.
    // Refresh only after meaningful movement or 25 seconds to avoid excessive routing calls.
    private fun drawDriverApproachRoute(
        startLat: Double,
        startLon: Double,
        pickupLat: Double,
        pickupLon: Double
    ) {
        val now = System.currentTimeMillis()
        val previousLat = lastApproachRouteStartLat
        val previousLon = lastApproachRouteStartLon
        if (previousLat != null && previousLon != null) {
            val results = FloatArray(1)
            android.location.Location.distanceBetween(
                previousLat, previousLon, startLat, startLon, results
            )
            if (results[0] < 120f && now - lastApproachRouteRequestAt < 25_000L) return
        }

        lastApproachRouteStartLat = startLat
        lastApproachRouteStartLon = startLon
        lastApproachRouteRequestAt = now
        val requestId = ++approachRouteRequestId

        Thread {
            try {
                val url = "https://router.project-osrm.org/route/v1/driving/$startLon,$startLat;$pickupLon,$pickupLat?overview=full&geometries=geojson"
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0")
                }
                val body = try {
                    connection.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    connection.disconnect()
                }
                val root = org.json.JSONObject(body)
                val routes = root.optJSONArray("routes") ?: return@Thread
                if (routes.length() == 0) return@Thread
                val coordinates = routes.getJSONObject(0)
                    .getJSONObject("geometry").getJSONArray("coordinates")
                val points = ArrayList<GeoPoint>(coordinates.length())
                for (i in 0 until coordinates.length()) {
                    val pair = coordinates.getJSONArray(i)
                    points.add(GeoPoint(pair.getDouble(1), pair.getDouble(0)))
                }
                runOnUiThread {
                    if (requestId != approachRouteRequestId) return@runOnUiThread
                    driverApproachRouteLine?.let { mapView.overlays.remove(it) }
                    val line = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.rgb(25, 118, 255)
                        outlinePaint.strokeWidth = dp(7).toFloat()
                        outlinePaint.isAntiAlias = true
                    }
                    driverApproachRouteLine = line
                    mapView.overlays.add(line)
                    mapView.invalidate()
                }
            } catch (_: Exception) { }
        }.start()
    }

    // High-contrast red navigation arrow, clearly visible on the light OSM map.
    private fun createRedDirectionArrow(): Bitmap {
        val size = dp(60)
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
            color = Color.rgb(220, 38, 38)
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
                settingPickupProgrammatically = true
                pickupAddress.setText(String.format(Locale.US, "%.5f, %.5f", best!!.latitude, best!!.longitude))
                settingPickupProgrammatically = false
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

    private fun textForLanguage(tr: String, en: String, ar: String, ru: String, de: String): String {
        return when (getSharedPreferences("app_language", MODE_PRIVATE).getString("code", "tr")) {
            "en" -> en
            "ar" -> ar
            "ru" -> ru
            "de" -> de
            else -> tr
        }
    }

    private fun showLanguagePicker() {
        val codes = arrayOf("tr", "en", "ar", "ru", "de")
        val names = arrayOf("Türkçe", "English", "العربية", "Русский", "Deutsch")
        val current = getSharedPreferences("app_language", MODE_PRIVATE).getString("code", "tr") ?: "tr"
        val selected = codes.indexOf(current).coerceAtLeast(0)
        android.app.AlertDialog.Builder(this)
            .setTitle("Dil / Language / اللغة / Язык / Sprache")
            .setSingleChoiceItems(names, selected) { dialog, which ->
                getSharedPreferences("app_language", MODE_PRIVATE).edit().putString("code", codes[which]).apply()
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("İptal", null)
            .show()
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


    private fun showPremiumMenuDialog(
        title: String,
        message: String,
        positiveLabel: String = "KAPAT",
        neutralLabel: String? = null,
        onNeutral: (() -> Unit)? = null
    ) {
        val accent = Color.rgb(255, 196, 45)
        val surface = Color.rgb(16, 27, 43)
        val tile = Color.rgb(29, 42, 60)
        val softText = Color.rgb(207, 220, 237)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            background = GradientDrawable().apply { setColor(surface); cornerRadius = dp(22).toFloat() }
        }
        panel.addView(TextView(this).apply {
            text = "MERSIGO  •  UYGULAMA MENÜSÜ"
            textSize = 10f
            letterSpacing = .16f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(accent)
        })
        panel.addView(TextView(this).apply {
            text = title
            textSize = 22f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, dp(7), 0, dp(13))
        })
        panel.addView(TextView(this).apply {
            text = message
            textSize = 15f
            setLineSpacing(dp(5).toFloat(), 1.0f)
            setTextColor(softText)
            setPadding(dp(15), dp(14), dp(15), dp(14))
            background = GradientDrawable().apply { setColor(tile); cornerRadius = dp(15).toFloat() }
        }, LinearLayout.LayoutParams(-1, -2))
        val dialog = android.app.AlertDialog.Builder(this).setView(panel)
            .setPositiveButton(positiveLabel, null)
            .apply { if (neutralLabel != null && onNeutral != null) setNeutralButton(neutralLabel, null) }
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(surface); cornerRadius = dp(22).toFloat() })
            dialog.window?.setLayout((resources.displayMetrics.widthPixels * .92f).toInt(), -2)
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).apply {
                setTextColor(accent); typeface = Typeface.DEFAULT_BOLD
            }
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.apply {
                setTextColor(softText); typeface = Typeface.DEFAULT_BOLD
                setOnClickListener { dialog.dismiss(); onNeutral?.invoke() }
            }
        }
        dialog.show()
    }

    private fun showPremiumMenuChoices(
        title: String,
        subtitle: String,
        items: List<String>,
        onSelected: (Int) -> Unit,
        positiveLabel: String,
        onPositive: () -> Unit
    ) {
        val accent = Color.rgb(255, 196, 45)
        val surface = Color.rgb(16, 27, 43)
        val tile = Color.rgb(29, 42, 60)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(12))
            background = GradientDrawable().apply { setColor(surface); cornerRadius = dp(22).toFloat() }
        }
        panel.addView(TextView(this).apply {
            text = "MERSIGO  •  KAYITLI KONUM"
            textSize = 10f; letterSpacing = .14f
            typeface = Typeface.DEFAULT_BOLD; setTextColor(accent)
        })
        panel.addView(TextView(this).apply {
            text = title; textSize = 21f
            typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            setPadding(0, dp(6), 0, dp(3))
        })
        panel.addView(TextView(this).apply {
            text = subtitle; textSize = 13f
            setTextColor(Color.rgb(207, 220, 237)); setPadding(0, 0, 0, dp(12))
        })
        if (items.isEmpty()) {
            panel.addView(TextView(this).apply {
                text = "♡\\nHenüz kayıtlı konum bulunmuyor."
                textSize = 14f; gravity = Gravity.CENTER
                setTextColor(Color.rgb(207, 220, 237))
                setPadding(dp(12), dp(22), dp(12), dp(22))
                background = GradientDrawable().apply { setColor(tile); cornerRadius = dp(14).toFloat() }
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            val scroll = android.widget.ScrollView(this)
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            items.forEachIndexed { index, item ->
                list.addView(TextView(this).apply {
                    text = "⌖   $item"; textSize = 14f; minHeight = dp(52)
                    gravity = Gravity.CENTER_VERTICAL; setTextColor(Color.WHITE)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    background = GradientDrawable().apply { setColor(tile); cornerRadius = dp(13).toFloat() }
                    setOnClickListener { onSelected(index) }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
            }
            scroll.addView(list)
            panel.addView(scroll, LinearLayout.LayoutParams(-1, dp(230)))
        }
        val dialog = android.app.AlertDialog.Builder(this).setView(panel)
            .setPositiveButton(positiveLabel, null).setNegativeButton("KAPAT", null).create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(surface); cornerRadius = dp(22).toFloat() })
            dialog.window?.setLayout((resources.displayMetrics.widthPixels * .92f).toInt(), -2)
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).apply {
                setTextColor(accent); typeface = Typeface.DEFAULT_BOLD
                setOnClickListener { dialog.dismiss(); onPositive() }
            }
            dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.rgb(207, 220, 237))
        }
        dialog.show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
