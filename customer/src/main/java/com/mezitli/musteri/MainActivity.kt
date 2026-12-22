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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.animation.ValueAnimator
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.location.Geocoder
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.ceil
import org.json.JSONArray
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.messaging.FirebaseMessaging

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
    private lateinit var taxiCallButton: Button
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
    private var liveCompassView: LiveCompassView? = null
    private val compassSensorManager by lazy { getSystemService(android.content.Context.SENSOR_SERVICE) as SensorManager }
    private val compassSensorListener = object : SensorEventListener {
        private val rotationMatrix = FloatArray(9)
        private val orientation = FloatArray(3)
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            SensorManager.getOrientation(rotationMatrix, orientation)
            val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
            liveCompassView?.setAzimuth(azimuth)
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }
    private fun startCompassSensor() {
        compassSensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            compassSensorManager.registerListener(compassSensorListener, it, SensorManager.SENSOR_DELAY_UI)
        }
    }
    private fun stopCompassSensor() {
        compassSensorManager.unregisterListener(compassSensorListener)
    }
    private lateinit var locationOverlay: MyLocationNewOverlay
    private lateinit var rideStatusLabel: TextView
    private lateinit var cancelRideButton: Button
    private lateinit var driverInfoCard: LinearLayout
    private var driverInfoNameLabel: TextView? = null
    private var driverInfoMetaLabel: TextView? = null
    private var driverPhotoView: ImageView? = null
    private var bookingPromptView: View? = null
    private var pickupLocation: Location? = null
    private var rideListener: ListenerRegistration? = null
    private var chatUnreadListener: ListenerRegistration? = null
    private var chatUnreadRideId: String? = null
    private var passengerMessageBadge: TextView? = null
    private var publicDriverLocationsListener: ListenerRegistration? = null
    private val publicDriverMarkers = mutableMapOf<String, Marker>()
    private val publicDriverAnimations = mutableMapOf<String, android.animation.ValueAnimator>()
    private var selectedDriverId: String? = null
    private val publicDriverLocationTimes = mutableMapOf<String, Long>()
    private val driverMarkerExpiryHandler = Handler(Looper.getMainLooper())
    private var driverMarkerExpiryRunnable: Runnable? = null
    private var currentRideId: String? = null
    private val pendingRideExpiryHandler = Handler(Looper.getMainLooper())
    private var pendingRideExpiryRunnable: Runnable? = null
    private var currentRideStatus: String? = null
    private var customerName: String = ""
    private var customerPhone: String = ""
    private lateinit var sharePhoneWithDriverCheck: android.widget.CheckBox
    private var lastDriverCancellationNotifiedId: String? = null
    private var lastRatingPromptRideId: String? = null
    private var lastDriverArrivalNotifiedId: String? = null
    private var driverMarker: Marker? = null
    private var activeRideDriverMarkerAnimator: android.animation.ValueAnimator? = null
    private var pickupMarker: Marker? = null
    private var destinationMarker: Marker? = null
    private var mapSelectionMode = "destination"
    private var routeLine: Polyline? = null
    private var routeLineHalo: Polyline? = null
    private val routeArrowMarkers = mutableListOf<Marker>()
    private val driverApproachArrowMarkers = mutableListOf<Marker>()
    // Separate live road path from the driver's current position to the passenger pickup.
    private var driverApproachRouteLine: Polyline? = null
    private var lastApproachRouteStartLat: Double? = null
    private var lastApproachRouteStartLon: Double? = null
    private var lastApproachRouteRequestAt = 0L
    private var approachRouteRequestId = 0
    private var nightMapMode = false
    private var directionPulsePhase = 0f
    private var directionPulseAnimator: ValueAnimator? = null
    private var passengerNavigationBanner: LinearLayout? = null
    private var passengerNavigationArrow: TextView? = null
    private var passengerNavigationTitle: TextView? = null
    private var passengerNavigationSubtitle: TextView? = null
    private data class PassengerNavigationStep(val latitude: Double, val longitude: Double, val instruction: String, val modifier: String, val roadName: String)
    private var passengerNavigationSteps: List<PassengerNavigationStep> = emptyList()
    private var passengerNavigationStepIndex = 0
    private var gpsLocationManager: LocationManager? = null
    private var gpsUpdatesRegistered = false
    private var gpsTrackingRequested = false
    private val gpsRecoveryHandler = Handler(Looper.getMainLooper())
    private var gpsRecoveryRunnable: Runnable? = null
    private var waitingForGpsPickup = false
    private val gpsLocationListener = object : android.location.LocationListener {
        override fun onProviderDisabled(provider: String) {
            scheduleGpsRecovery(8_000L)
        }
        override fun onProviderEnabled(provider: String) {
            scheduleGpsRecovery(1_500L)
        }
        override fun onLocationChanged(location: Location) {
            if (location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0) return
            if (location.hasAccuracy() && location.accuracy > 100f) return
            if (location.provider == LocationManager.NETWORK_PROVIDER &&
                gpsLocationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) return
            val ageMs = (System.currentTimeMillis() - location.time).coerceAtLeast(0L)
            if (location.time > 0L && ageMs > 30_000L) return
            if (waitingForGpsPickup) acceptGpsPickupLocation(location)
            if (::mapView.isInitialized) mapView.invalidate()
        }
    }

    override fun onResume() {
        super.onResume()
        startCompassSensor()
        if (::mapView.isInitialized) mapView.onResume()
        if (::locationOverlay.isInitialized && hasLocationPermission()) {
            locationOverlay.enableMyLocation()
            startGpsLocationUpdates()
        }
        startDirectionPulse()
        startPublicDriverMapListener()
    }

    override fun onPause() {
        stopCompassSensor()
        stopPublicDriverMapListener()
        stopGpsLocationUpdates()
        directionPulseAnimator?.cancel()
        directionPulseAnimator = null
        if (::locationOverlay.isInitialized) locationOverlay.disableMyLocation()
        if (::mapView.isInitialized) mapView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        stopGpsLocationUpdates()
        directionPulseAnimator?.cancel()
        directionPulseAnimator = null
        if (::locationOverlay.isInitialized) locationOverlay.disableMyLocation()
        if (::mapView.isInitialized) mapView.onDetach()
        rideListener?.remove()
        chatUnreadListener?.remove()
        chatUnreadListener = null
        chatUnreadRideId = null
        stopPublicDriverMapListener()
        publicDriverMarkers.values.forEach { mapView.overlays.remove(it) }
        publicDriverAnimations.values.forEach { it.cancel() }
        publicDriverAnimations.clear()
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
        applyTransparentSystemBars()
        buildScreen()
        ensureCustomerCancellationChannel()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 304)
        }
        ensureCustomerSession()
    }

    private fun applyTransparentSystemBars() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    // Uber-style map-first home: the map fills the screen and the ride controls float above it.
    // Fresh map-first rider experience: bright, minimal and teal-accented.
    // New Yandex Go-inspired rider home: map-first, compact top controls and a focused booking dock.
    private fun buildScreen() {
        val accent = Color.rgb(226, 166, 35)
        val ink = Color.rgb(29, 43, 61)
        val secondary = Color.rgb(91, 108, 128)
        val surface = Color.rgb(250, 252, 255)
        val mapBackdrop = Color.rgb(239, 244, 249)
        val mapThemePrefs = getSharedPreferences("map_theme", MODE_PRIVATE)
        // Yolcu ana ekranı açık harita ve açık panel ile başlar.
        nightMapMode = false
        mapThemePrefs.edit().putBoolean("night", false).putBoolean("mersigo_light_map_v1", true).apply()

        val currentLanguage = getSharedPreferences("app_language", MODE_PRIVATE).getString("code", "tr") ?: "tr"
        val root = FrameLayout(this).apply {
            setBackgroundColor(mapBackdrop)
            layoutDirection = if (currentLanguage == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        mapView = MapView(this).apply {
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(16.2)
            controller.setCenter(GeoPoint(36.745, 34.535))
        }
        applyMapTheme()
        locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView)
        // Yolcu GPS konumu: kırmızı pin/ok yerine küçük, sade mavi nokta.
        val blueLocationIcon = Bitmap.createBitmap(dp(24), dp(24), Bitmap.Config.ARGB_8888)
        Canvas(blueLocationIcon).apply {
            val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            iconPaint.color = Color.WHITE
            drawCircle(dp(12).toFloat(), dp(12).toFloat(), dp(11).toFloat(), iconPaint)
            iconPaint.color = Color.rgb(25, 125, 225)
            drawCircle(dp(12).toFloat(), dp(12).toFloat(), dp(8).toFloat(), iconPaint)
        }
        locationOverlay.setPersonIcon(blueLocationIcon)
        // Yön bilgisi geldiğinde de aynı mavi nokta korunur; ok/pin gösterilmez.
        locationOverlay.setDirectionArrow(blueLocationIcon, blueLocationIcon)
        // Yolcu haritasında üstte sabit mavi yön oku gösterme; yön işaretleri yalnızca güzergâh çizgisinde kalır.
        mapView.overlays.add(object : Overlay() {
            private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(2).toFloat()
            }
            override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
                if (shadow) return
                val current = locationOverlay.myLocation ?: return
                val screen = Point()
                map.projection.toPixels(current, screen)
                val phase = directionPulsePhase
                pulsePaint.color = Color.argb(((1f - phase) * 155f).toInt(), 25, 125, 225)
                val radius = dp(7) + phase * dp(9)
                canvas.drawCircle(screen.x.toFloat(), screen.y.toFloat(), radius, pulsePaint)
            }
        })
        startDirectionPulse()
        mapView.overlays.add(0, object : Overlay() {
            private val shade = Paint().apply { color = Color.argb(0, 255, 255, 255) }
            override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
                if (!shadow && nightMapMode) canvas.drawRect(0f, 0f, map.width.toFloat(), map.height.toFloat(), shade)
            }
        })
        mapView.overlays.add(locationOverlay)
        // GPS konumunun hemen üzerinde küçük navigasyon etiketi; mavi konum noktası ve GPS takibi korunur.
        mapView.overlays.add(object : Overlay() {
            private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(218, 228, 239)
                style = Paint.Style.STROKE
                strokeWidth = dp(1).toFloat()
            }
            private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(25, 125, 225)
                textSize = dp(17).toFloat()
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }
            private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(29, 43, 61)
                textSize = dp(10).toFloat()
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
                if (shadow) return
                val current = locationOverlay.myLocation ?: return
                val screen = Point()
                map.projection.toPixels(current, screen)
                val label = "KONUMUNUZ"
                val textWidth = textPaint.measureText(label)
                val pillWidth = textWidth + dp(42)
                val pillHeight = dp(30).toFloat()
                val left = screen.x - pillWidth / 2f
                val top = screen.y - dp(49).toFloat() - pillHeight
                val rect = RectF(left, top, left + pillWidth, top + pillHeight)
                canvas.drawRoundRect(rect, dp(10).toFloat(), dp(10).toFloat(), pillPaint)
                canvas.drawRoundRect(rect, dp(10).toFloat(), dp(10).toFloat(), borderPaint)
                canvas.drawText("↑", left + dp(15), top + dp(21), arrowPaint)
                canvas.drawText(label, left + dp(29), top + dp(19), textPaint)
            }
        })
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
            setTextColor(Color.rgb(90, 105, 122))
            setAlignBottom(true)
            setAlignRight(false)
        })
        root.addView(mapView, FrameLayout.LayoutParams(-1, -1))

        // Harita yakınlaştırma/uzaklaştırma tuşları: çoklu dokunma kapalıyken ayrı kontrol.
        val mapZoomControls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.argb(178, 255, 255, 255))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.argb(150, 255, 255, 255))
            }
            elevation = dp(10).toFloat()
            clipToOutline = true
        }
        fun createMapZoomButton(symbol: String, description: String, zoomIn: Boolean): TextView =
            TextView(this).apply {
                text = symbol
                textSize = 27f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(Color.rgb(24, 42, 62))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                contentDescription = description
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val currentZoom = mapView.nativeMap?.cameraPosition?.zoom ?: 16.5
                    val targetZoom = (currentZoom + if (zoomIn) 1.0 else -1.0).coerceIn(2.0, 20.0)
                    mapView.controller.setZoom(targetZoom)
                    mapView?.invalidate()
                }
            }
        mapZoomControls.addView(createMapZoomButton("+", "Haritayı yakınlaştır", true),
            LinearLayout.LayoutParams(dp(48), dp(48)))
        val zoomDivider = View(this).apply { setBackgroundColor(Color.argb(110, 35, 55, 78)) }
        mapZoomControls.addView(zoomDivider, LinearLayout.LayoutParams(dp(34), dp(1)))
        mapZoomControls.addView(createMapZoomButton("−", "Haritayı uzaklaştır", false),
            LinearLayout.LayoutParams(dp(48), dp(48)))
        mapZoomControls.translationY = dp(88).toFloat()
        root.addView(mapZoomControls, FrameLayout.LayoutParams(dp(48), dp(98), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            setMargins(0, 0, dp(12), dp(12))
        })

        // Yolculuk sırasında gerçek rota adımı ve mesafeyi gösteren lacivert navigasyon çubuğu.
        val passengerGuidance = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 35, 72))
                cornerRadius = dp(16).toFloat()
            }
            elevation = dp(16).toFloat()
            visibility = View.GONE
        }
        passengerNavigationArrow = TextView(this).apply {
            text = "↑"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            minWidth = dp(32)
        }
        val guidanceCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, 0, 0)
        }
        passengerNavigationTitle = TextView(this).apply {
            text = "YOLCULUK DEVAM EDİYOR"
            textSize = 12f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        passengerNavigationSubtitle = TextView(this).apply {
            text = "Güzergâh bilgisi hazırlanıyor"
            textSize = 11f
            setTextColor(Color.rgb(220, 232, 247))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        guidanceCopy.addView(passengerNavigationTitle)
        guidanceCopy.addView(passengerNavigationSubtitle)
        passengerGuidance.addView(passengerNavigationArrow, LinearLayout.LayoutParams(dp(32), dp(42)))
        passengerGuidance.addView(guidanceCopy, LinearLayout.LayoutParams(0, -2, 1f))
        passengerNavigationBanner = passengerGuidance
        // Menü ve pusula düğmelerinin arasında kalması için paneli daralt.
        root.addView(passengerGuidance, FrameLayout.LayoutParams(-1, dp(64), Gravity.TOP).apply {
            setMargins(dp(72), dp(12), dp(72), 0)
        })

        // Sade harita ekranı: eski geniş marka kartı ve alan etiketi kaldırıldı.
        val locateButton = TextView(this).apply {
            text = "⌖"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(29, 43, 61))
            background = rounded(surface, 18)
            elevation = dp(8).toFloat()
            setOnClickListener { getMyLocation() }
            contentDescription = "Konumuma git"
        }
        root.addView(locateButton, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, dp(16), dp(98))
        })

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadii = floatArrayOf(dp(25).toFloat(), dp(25).toFloat(), dp(25).toFloat(),
                    dp(25).toFloat(), 0f, 0f, 0f, 0f)
            }
            elevation = dp(18).toFloat()
        }
        dock.addView(label(textForLanguage("Nereye gideceksin?", "Where are you going?", "إلى أين تريد الذهاب؟", "Куда вы направляетесь؟", "Wohin geht die Fahrt?"), 14f, ink, true).apply {
            setPadding(dp(2), dp(2), 0, dp(9))
        })

        val routeBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), dp(5), dp(11), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), Color.rgb(225, 231, 238))
            }
        }
        val pickupCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(6), dp(3), dp(5))
            background = null
            elevation = 0f
        }
        val pickupHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(7))
        }
        pickupHeader.addView(label("●", 16f, Color.rgb(65, 225, 169), true))
        pickupHeader.addView(label("  ALIŞ NOKTASI", 13f, Color.rgb(35, 51, 70), true), LinearLayout.LayoutParams(0, -2, 1f))
        val pickupContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pickupCard.addView(pickupHeader)
        pickupCard.addView(pickupContent)
        val destinationCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(6), dp(3), dp(5))
            background = null
            elevation = 0f
        }
        val destinationHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(7))
        }
        destinationHeader.addView(label("●", 16f, Color.rgb(255, 174, 92), true))
        destinationHeader.addView(label("  VARIŞ NOKTASI", 13f, Color.rgb(35, 51, 70), true), LinearLayout.LayoutParams(0, -2, 1f))
        val destinationContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        destinationCard.addView(destinationHeader)
        destinationCard.addView(destinationContent)
        val pickupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        pickupRow.background = null
        pickupRow.setPadding(dp(5), dp(1), dp(5), dp(1))
        pickupRow.addView(label("●", 15f, Color.rgb(65, 225, 169), true))
        pickupAddress = EditText(this).apply {
            hint = textForLanguage("Alış adresini yaz veya öneriden seç", "Enter pickup address", "أدخل عنوان الالتقاط", "Введите адрес подачи", "Abholadresse eingeben")
            contentDescription = "Alış adresi yazma alanı"
            setHintTextColor(Color.rgb(139, 151, 166))
            setTextColor(Color.rgb(29, 43, 61))
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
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
        pickupRow.addView(label(textForLanguage("HARİTADAN SEÇ", "PICK ON MAP", "اختر من الخريطة", "ВЫБРАТЬ НА КАРТЕ", "AUF KARTE WÄHLEN"), 9f, Color.rgb(75, 98, 128), true).apply {
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = rounded(Color.rgb(232, 238, 245), 9)
            setOnClickListener {
                mapSelectionMode = "pickup"
                rideStatusLabel.text = "Alış noktası için haritaya dokun."
                locationLabel.text = "Haritadan alış noktası seçiliyor..."
            }
        })
        pickupContent.addView(pickupRow)
        locationLabel = label(textForLanguage("GPS konumu veya yazdığın adres kullanılabilir.", "Use GPS or enter an address.", "يمكنك استخدام GPS أو إدخال عنوان.", "Используйте GPS или введите адрес.", "GPS oder Adresse verwenden."), 10f, secondary, false).apply {
            setPadding(dp(25), 0, 0, dp(3))
        }
        pickupContent.addView(locationLabel)
        pickupSuggestions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(3), 0, dp(3))
        }
        pickupContent.addView(pickupSuggestions, LinearLayout.LayoutParams(-1, -2))
        // Alış adresi kartı görünür; GPS konumu ve elle seçilen adres aynı alanda kullanılır.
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

        val destinationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        destinationRow.background = null
        destinationRow.setPadding(dp(5), dp(1), dp(5), dp(1))
        destinationRow.addView(label("●", 15f, Color.rgb(255, 174, 92), true))
        destination = EditText(this).apply {
            hint = textForLanguage("Gideceğin adresi yaz veya haritadan seç", "Enter destination address", "أدخل عنوان الوجهة", "Введите адрес назначения", "Zieladresse eingeben")
            contentDescription = "Varış adresi yazma alanı"
            setHintTextColor(Color.rgb(139, 151, 166))
            setTextColor(Color.rgb(29, 43, 61))
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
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
                        taxiCallButton.visibility = View.GONE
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
        destinationContent.addView(destinationRow)
        routeBox.addView(pickupCard, LinearLayout.LayoutParams(-1, -2))
        routeBox.addView(View(this).apply {
            setBackgroundColor(Color.rgb(232, 237, 243))
        }, LinearLayout.LayoutParams(-1, dp(1)).apply {
            leftMargin = dp(29)
            rightMargin = dp(5)
        })
        routeBox.addView(destinationCard, LinearLayout.LayoutParams(-1, -2))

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
            row.visibility = View.GONE
            // Durak alanı ana ekranda gösterilmiyor.
            val suggestions = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(dp(22), dp(2), 0, dp(3))
            }
            // Durak önerileri ana ekranda gösterilmiyor.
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
            adapter = android.widget.ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("1 kişi", "2 kişi", "3 kişi", "4 kişi"))
        }
        // Yolcu sayısı ana ekranda gösterilmiyor; varsayılan değer korunuyor.
        destinationSuggestions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(5), 0, dp(2))
        }
        destinationContent.addView(destinationSuggestions, LinearLayout.LayoutParams(-1, -2))
        dock.addView(routeBox)

        sharePhoneWithDriverCheck = android.widget.CheckBox(this).apply {
            text = textForLanguage("Telefon numaramı bu yolculuk için sürücüyle paylaş", "Share my phone number with the driver", "مشاركة رقم هاتفي مع السائق", "Поделиться номером с водителем", "Telefonnummer mit Fahrer teilen")
            textSize = 12f
            setTextColor(secondary)
            isChecked = false
        }
        // Ücret özeti ana rezervasyon panelinde daima görünür.
        fareLabel = label("Tahmini ücret, rota seçildiğinde burada gösterilir", 11f, secondary, true).apply {
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        val fareSummary = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(247, 249, 252))
                cornerRadius = dp(13).toFloat()
                setStroke(dp(1), Color.rgb(235, 239, 244))
            }
        }
        fareSummary.addView(label("₺", 20f, accent, true))
        fareSummary.addView(fareLabel, LinearLayout.LayoutParams(0, -2, 1f).apply {
            leftMargin = dp(10)
        })
        dock.addView(fareSummary, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(7)
            bottomMargin = dp(8)
        })

        val call = Button(this).apply {
            text = textForLanguage("TAKSİ ÇAĞIR  →", "REQUEST TAXI  →", "اطلب سيارة أجرة  ←", "ВЫЗВАТЬ ТАКСИ  →", "TAXI RUFEN  →")
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.rgb(18, 29, 45))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(255, 207, 75), Color.rgb(246, 181, 42))
            ).apply {
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), Color.rgb(255, 226, 145))
            }
            elevation = dp(5).toFloat()
            stateListAnimator = null
            visibility = View.GONE
            setOnClickListener { requestTaxi() }
        }
        taxiCallButton = call
        dock.addView(call, LinearLayout.LayoutParams(-1, dp(51)))

        rideStatusLabel = label("Güvenli bağlantı hazırlanıyor...", 10f, secondary, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, 0)
        }
        dock.addView(rideStatusLabel)
        driverInfoCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(18).toFloat(); setStroke(dp(1), Color.rgb(231, 236, 242)) }
            visibility = View.GONE
        }
        val driverPhoto = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_camera)
            scaleType = ImageView.ScaleType.CENTER_CROP
            adjustViewBounds = false
            setPadding(0, 0, 0, 0)
            background = rounded(Color.rgb(255, 255, 255), 12)
            clipToOutline = true
            contentDescription = "Sürücü fotoğrafı"
        }
        driverPhotoView = driverPhoto
        driverInfoCard.addView(driverPhoto, LinearLayout.LayoutParams(dp(66), dp(66)))
        val driverDetails = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        driverDetails.addView(label("SÜRÜCÜNÜZ", 10f, Color.rgb(126, 139, 155), true))
        driverInfoNameLabel = label("Sürücü bilgisi yükleniyor...", 17f, Color.rgb(28, 39, 54), true).apply {
            setPadding(0, dp(3), 0, dp(3))
        }
        driverDetails.addView(driverInfoNameLabel)
        driverInfoMetaLabel = label("Araç ve plaka bilgisi bekleniyor", 12f, Color.rgb(105, 119, 137), false)
        driverDetails.addView(driverInfoMetaLabel)
        driverInfoCard.addView(driverDetails, LinearLayout.LayoutParams(0, -2, 1f))
        dock.addView(driverInfoCard, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(9)
        })
        cancelRideButton = Button(this).apply {
            text = "✕   YOLCULUĞU İPTAL ET"
            textSize = 13f
            isAllCaps = false
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            includeFontPadding = false
            letterSpacing = 0.025f
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(11), dp(18), dp(11))
            setTextColor(Color.rgb(190, 65, 76))
            background = GradientDrawable().apply {
                setColor(Color.rgb(255, 241, 242))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(250, 211, 215))
            }
            elevation = dp(2).toFloat()
            visibility = View.GONE
            setOnClickListener { confirmCustomerCancellation() }
        }
        dock.addView(cancelRideButton, LinearLayout.LayoutParams(-1, dp(48)).apply {
            topMargin = dp(9)
        })

        val dockScroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(dock)
        }
        // Alış ve varış kartlarının altındaki açılır-kapanır tutma paneli kaldırıldı.
        // İki adres kartı ve taksi çağır düğmesi sabit görünür.
        dockScroll.visibility = View.GONE
        // Yolculuk panelini daha kısa tut: sürücü kartı ve iptal düğmesi ekranda yukarıda kalır.
        root.addView(dockScroll, FrameLayout.LayoutParams(-1, dp(340), Gravity.BOTTOM).apply {
            setMargins(0, 0, 0, dp(20))
        })

        val bookingPrompt = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(9), dp(9), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(19).toFloat()
                setStroke(dp(1), Color.rgb(225, 231, 238))
            }
            elevation = dp(14).toFloat()
            isClickable = true
            setOnClickListener {
                visibility = View.GONE
                dockScroll.visibility = View.VISIBLE
            }
        }
        bookingPrompt.addView(label("Nereye?", 15f, ink, true), LinearLayout.LayoutParams(0, dp(44), 1f))
        bookingPrompt.addView(TextView(this).apply {
            text = "⌕"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(29, 65, 103))
                cornerRadius = dp(14).toFloat()
            }
            contentDescription = "Alış ve varış adreslerini ara"
            setOnClickListener {
                bookingPrompt.visibility = View.GONE
                dockScroll.visibility = View.VISIBLE
            }
        }, LinearLayout.LayoutParams(dp(48), dp(44)))
        val bookingHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(1), dp(2), dp(7))
        }
        bookingHeader.addView(label("YOLCULUK BİLGİLERİ", 13f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        bookingHeader.addView(label("KAPAT  ✕", 11f, secondary, true).apply {
            setPadding(dp(12), dp(8), dp(5), dp(8))
            setOnClickListener {
                dockScroll.visibility = View.GONE
                bookingPrompt.visibility = View.VISIBLE
            }
        })
        dock.addView(bookingHeader, 0)
        bookingPromptView = bookingPrompt
        root.addView(bookingPrompt, FrameLayout.LayoutParams(dp(190), dp(64), Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(14), 0, 0, dp(140))
        })

        fun openTab(index: Int) {
            when (index) {
                0 -> {
                    dockScroll.smoothScrollTo(0, 0)
                    Toast.makeText(this, "Ana sayfa", Toast.LENGTH_SHORT).show()
                }
                3 -> android.app.AlertDialog.Builder(this).setTitle("Ücret tarifesi")
                    .setMessage("Açılış: 50 TL\nKilometre: 60 TL\n3 km'ye kadar asgari ücret: 230 TL\n\nKesin ücret seçilen rotaya göre hesaplanır.")
                    .setPositiveButton("Tamam", null).show().also { stylePremiumDialog(it) }
                2 -> {
                    val prefs = getSharedPreferences("mersigo_favorites", MODE_PRIVATE)
                    val saved = prefs.getStringSet("destinations", emptySet())?.toList()?.sorted().orEmpty()
                    val dialog = android.app.AlertDialog.Builder(this).setTitle("Favori adresler")
                    if (saved.isEmpty()) dialog.setMessage("Henüz favori adresin yok.")
                    else dialog.setItems(saved.toTypedArray()) { _, which ->
                        val address = saved[which]
                        settingDestinationProgrammatically = true
                        destination.setText(address)
                        settingDestinationProgrammatically = false
                        searchDestinationAddresses(address)
                    }
                    dialog.setNeutralButton("Seçili adresi kaydet") { _, _ ->
                        val address = destination.text.toString().trim()
                        if (address.length >= 3) {
                            prefs.edit().putStringSet("destinations", (saved + address).toSet()).apply()
                            Toast.makeText(this, "Favorilere eklendi.", Toast.LENGTH_SHORT).show()
                        } else Toast.makeText(this, "Önce varış adresi seç.", Toast.LENGTH_SHORT).show()
                    }.setPositiveButton("Kapat", null).show().also { stylePremiumDialog(it) }
                }
                4 -> {
                    val uid = FirebaseAuth.getInstance().currentUser?.uid
                    val message = "Ad Soyad: ${customerName.ifBlank { "Henüz girilmedi" }}\nTelefon: ${customerPhone.ifBlank { "Henüz girilmedi" }}"
                    val dialog = android.app.AlertDialog.Builder(this).setTitle("Hesabım").setMessage(message)
                        .setNegativeButton("Gizlilik ve KVKK") { _, _ -> showKvkkInfo() }
                        .setPositiveButton("Kapat", null)
                    if (uid != null) dialog.setNeutralButton("Bilgileri düzenle") { _, _ ->
                        showPassengerRegistration(uid, customerName, customerPhone)
                    }
                    stylePremiumDialog(dialog.show())
                }
                1 -> showRideHistory()
            }
        }



        // Beş ana bölüm ve ek ayarlar sol üst menüde toplanır; alt gezinme çubuğu kaldırıldı.
        val menuButton = TextView(this).apply {
            text = "☰"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(accent)
            background = rounded(surface, 16)
            elevation = dp(9).toFloat()
            contentDescription = "Ana menüyü aç"
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val menuItems = arrayOf("⌂   Anasayfa", "▣   Yolculuk", "♡   Favoriler", "₺   Ücret tarifesi", "●   Hesabım", "Harita görünümü", "Dil seçimi")
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("MERSİGO MENÜ")
                    .setItems(menuItems) { _, which ->
                        when (which) {
                            in 0..4 -> openTab(which)
                            5 -> {
                                nightMapMode = !nightMapMode
                                getSharedPreferences("map_theme", MODE_PRIVATE).edit().putBoolean("night", nightMapMode).apply()
                                applyMapTheme()
                                Toast.makeText(this@MainActivity, if (nightMapMode) "Koyu harita" else "Açık harita", Toast.LENGTH_SHORT).show()
                            }
                            6 -> showLanguagePicker()
                        }
                    }
                    .setNegativeButton("Kapat", null)
                    .show().also { stylePremiumDialog(it) }
            }
        }
        root.addView(menuButton, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.START).apply {
            setMargins(dp(12), dp(12), 0, 0)
        })

        // Gerçek sensörlü pusula: sağ üstte, mesaj kısayolunun üzerinde.
        val passengerCompassButton = LiveCompassView(this).apply {
            elevation = dp(9).toFloat()
            contentDescription = "Gerçek pusula. Haritayı kuzeye hizalamak için dokun."
            liveCompassView = this
            setOnClickListener {
                mapView.setMapOrientation(0f)
                mapView.invalidate()
            }
        }
        root.addView(passengerCompassButton, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(12), dp(12), 0)
        })

        // Üstteki kısayolları durum çubuğunun altına al; harita sistem çubuklarının arkasında kalsın.
        root.setOnApplyWindowInsetsListener { _, insets ->
            val topInset = insets.systemWindowInsetTop
            (menuButton.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.topMargin = topInset + dp(12)
                menuButton.layoutParams = lp
            }
            (passengerCompassButton.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.topMargin = topInset + dp(12)
                passengerCompassButton.layoutParams = lp
            }
            insets
        }

        // Yolcu mesaj kısayolu: aktif yolculukta sürücüyle uygulama içi sohbeti açar.
        val passengerMessageButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.sym_action_chat)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.rgb(25, 118, 255))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Sürücüye mesaj gönder"
            background = rounded(Color.WHITE, 16)
            elevation = dp(9).toFloat()
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val activeId = currentRideId
                if (activeId.isNullOrBlank() || currentRideStatus !in listOf("accepted", "arrived", "inProgress", "completed")) {
                    Toast.makeText(this@MainActivity, "Mesajlaşma, sürücü yolculuğu kabul ettikten sonra açılır.", Toast.LENGTH_SHORT).show()
                } else {
                    getSharedPreferences("mersigo_chat_reads", MODE_PRIVATE).edit()
                        .putLong("last_read_$activeId", System.currentTimeMillis()).apply()
                    updatePassengerMessageBadge(0)
                    startActivity(Intent(this@MainActivity, RideChatActivity::class.java).apply {
                        putExtra(RideChatActivity.EXTRA_RIDE_ID, activeId)
                        putExtra(RideChatActivity.EXTRA_ROLE, "passenger")
                        putExtra(RideChatActivity.EXTRA_PEER_NAME, "MERSİGO Sürücü")
                    })
                }
            }
        }
        val messageButtonFrame = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            addView(passengerMessageButton, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
        }
        val messageBadge = TextView(this).apply {
            text = ""
            textSize = 10f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(220, 38, 52))
            }
            visibility = View.GONE
            elevation = dp(12).toFloat()
        }
        passengerMessageBadge = messageBadge
        messageButtonFrame.addView(messageBadge, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(-3)
            topMargin = dp(-3)
        })
        root.addView(messageButtonFrame, FrameLayout.LayoutParams(dp(58), dp(58), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(110), dp(12), 0)
        })
        setContentView(root)
        // Alış noktası kartı gizli olduğundan, başlangıç konumunu ekran açılırken GPS'ten al.
        getMyLocation()
    }

    private fun showRideHistory() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Yolculuk geçmişim")
                .setMessage("Yolculuk geçmişini görmek için güvenli bağlantı hazırlanmalı.")
                .setPositiveButton("Kapat", null).show().also { stylePremiumDialog(it) }
            return
        }

        rideStatusLabel.text = "Yolculuk geçmişi yükleniyor..."
        FirebaseFirestore.getInstance().collection("rideRequests")
            .whereEqualTo("customerId", uid)
            .orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
            .limit(30)
            .get()
            .addOnSuccessListener { snapshot ->
                val rides = snapshot.documents
                if (rides.isEmpty()) {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Yolculuk geçmişim")
                        .setMessage("Henüz kayıtlı bir yolculuğun yok.")
                        .setPositiveButton("Kapat", null).show().also { stylePremiumDialog(it) }
                    return@addOnSuccessListener
                }

                val formatter = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))
                val summaries = rides.map { ride ->
                    val date = ride.getTimestamp("createdAt")?.toDate()?.let { formatter.format(it) } ?: "Tarih bilgisi yok"
                    val status = when (ride.getString("status")) {
                        "completed" -> "Tamamlandı"
                        "cancelled" -> "İptal edildi"
                        "pending", "requested" -> "Sürücü aranıyor"
                        "accepted" -> "Sürücü kabul etti"
                        "arrived" -> "Taksi ulaştı"
                        "inProgress" -> "Devam ediyor"
                        else -> "Durum bilinmiyor"
                    }
                    val destinationName = ride.getString("destination").orEmpty().ifBlank { "Varış adresi belirtilmemiş" }
                    val fare = ride.getLong("estimatedFare")?.let { "$it TL (tahmini)" } ?: "Belirtilmemiş"
                    "$date  •  $status\n$destinationName\nÜcret: $fare"
                }.toTypedArray()

                android.app.AlertDialog.Builder(this)
                    .setTitle("Yolculuk geçmişim")
                    .setItems(summaries) { _, which ->
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Yolculuk detayı")
                            .setMessage(summaries[which])
                            .setPositiveButton("Kapat", null)
                            .show().also { stylePremiumDialog(it) }
                    }
                    .setPositiveButton("Kapat", null)
                    .show().also { stylePremiumDialog(it) }
            }
            .addOnFailureListener { error ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Yolculuk geçmişi açılamadı")
                    .setMessage("Kayıtlar şu anda alınamadı. Bağlantını kontrol edip tekrar dene.\\n\\n" +
                        (error.localizedMessage ?: "Bilinmeyen hata"))
                    .setPositiveButton("Kapat", null)
                    .show().also { stylePremiumDialog(it) }
            }
    }

    private fun watchPassengerChatUnread(rideId: String) {
        if (chatUnreadRideId == rideId && chatUnreadListener != null) return
        chatUnreadListener?.remove()
        chatUnreadRideId = rideId
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        chatUnreadListener = FirebaseFirestore.getInstance()
            .collection("rideRequests").document(rideId).collection("messages")
            .orderBy("createdAt")
            .limitToLast(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                val lastReadAt = getSharedPreferences("mersigo_chat_reads", MODE_PRIVATE)
                    .getLong("last_read_$rideId", 0L)
                val unread = snapshot.documents.count { message ->
                    val senderId = message.getString("senderId").orEmpty()
                    val createdAt = message.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                    senderId.isNotBlank() && senderId != uid && createdAt > lastReadAt
                }
                updatePassengerMessageBadge(unread)
            }
    }

    private fun updatePassengerMessageBadge(count: Int) {
        val badge = passengerMessageBadge ?: return
        if (count <= 0) {
            badge.visibility = View.GONE
            return
        }
        badge.text = if (count > 9) "9+" else count.toString()
        badge.visibility = View.VISIBLE
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.rgb(220, 38, 52))
            setStroke(dp(1), Color.WHITE)
        }
        badge.contentDescription = "$count okunmamış mesaj"
    }

    private fun clearPublicDriverMapMarkers() {
        if (::mapView.isInitialized) {
            publicDriverAnimations.values.forEach { it.cancel() }
        publicDriverAnimations.clear()
        publicDriverMarkers.values.forEach { mapView.overlays.remove(it) }
            mapView.invalidate()
        }
        publicDriverMarkers.clear()
        publicDriverLocationTimes.clear()
    }

    private fun startPublicDriverMapListener() {
        if (publicDriverLocationsListener != null || !::mapView.isInitialized || FirebaseAuth.getInstance().currentUser == null) return
        publicDriverLocationsListener = FirebaseFirestore.getInstance().collection("publicDriverLocations")
            .whereEqualTo("isOnline", true)
            .addSnapshotListener { snapshot, error ->
                // Çağrı beklemedeyken çevrimiçi sürücülerin canlı konumlarını göstermeye devam et.
                // Kabul/varış/yolculuk aşamasında genel taksi katmanını temizle.
                if (currentRideId != null && currentRideStatus != "pending") {
                    clearPublicDriverMapMarkers()
                    return@addSnapshotListener
                }
                if (error != null) {
                    rideStatusLabel.text = "Canlı taksi konumları alınamadı: " + error.localizedMessage
                    return@addSnapshotListener
                }
                val visibleIds = mutableSetOf<String>()
                snapshot?.documents.orEmpty().forEach { doc ->
                    val lat = (doc.get("latitude") as? Number)?.toDouble() ?: return@forEach
                    val lon = (doc.get("longitude") as? Number)?.toDouble() ?: return@forEach
                    // Telefon saat farkı çevrimiçi taksiyi haritadan gizlememeli.
                    // Çağrı oluşturulurken konum tazeliğini Firestore sunucu saati doğrular.
                    val updatedAt = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@forEach
                    visibleIds.add(doc.id)
                    val existingMarker = publicDriverMarkers[doc.id]
                    val marker = existingMarker ?: Marker(mapView).apply {
                        title = "Mersigo Taksi"
                        snippet = "Çevrimiçi sürücü"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = BitmapDrawable(resources, createYellowTaxiIcon())
                        setOnMarkerClickListener { _, _ ->
                            rideStatusLabel.text = "Taksiler otomatik olarak en yakın uygun sürücüye yönlendirilir."
                            true
                        }
                        publicDriverMarkers[doc.id] = this
                        mapView.overlays.add(this)
                    }
                    val target = GeoPoint(lat, lon)
                    val previousAnimation = publicDriverAnimations.remove(doc.id)
                    previousAnimation?.cancel()
                    val from = marker.position
                    val distance = FloatArray(1)
                    android.location.Location.distanceBetween(
                        from.latitude, from.longitude, target.latitude, target.longitude, distance
                    )
                    if (existingMarker != null && distance[0] > 1.5f) {
                        val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                            duration = 600L
                            interpolator = android.view.animation.LinearInterpolator()
                            addUpdateListener { value ->
                                val fraction = value.animatedValue as Float
                                marker.position = GeoPoint(
                                    from.latitude + (target.latitude - from.latitude) * fraction,
                                    from.longitude + (target.longitude - from.longitude) * fraction
                                )
                                mapView.invalidate()
                            }
                            addListener(object : android.animation.AnimatorListenerAdapter() {
                                override fun onAnimationEnd(animation: android.animation.Animator) {
                                    if (publicDriverAnimations[doc.id] === animation) {
                                        publicDriverAnimations.remove(doc.id)
                                    }
                                }
                            })
                        }
                        publicDriverAnimations[doc.id] = animator
                        animator.start()
                    } else {
                        marker.position = target
                    }
                    publicDriverLocationTimes[doc.id] = updatedAt
                }
                val removedIds = publicDriverMarkers.keys.filter { it !in visibleIds }
                removedIds.forEach { id ->
                    if (selectedDriverId == id) {
                        selectedDriverId = null
                        rideStatusLabel.text = "Seçtiğin taksi çevrimdışı oldu. Haritadan başka taksi seç."
                    }
                    publicDriverAnimations.remove(id)?.cancel()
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

    // Premium, instantly recognizable top-down MERSİGO taxi marker.
    private fun createYellowTaxiIcon(): Bitmap {
        val bitmap = Bitmap.createBitmap(150, 132, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.save()
        canvas.scale(1.5f, 1.5f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val dark = Color.rgb(24, 36, 51)
        val yellow = Color.rgb(255, 190, 24)
        val glass = Color.rgb(48, 75, 98)
        p.color = Color.argb(75, 12, 23, 36)
        canvas.drawRoundRect(13f, 12f, 87f, 75f, 22f, 22f, p)
        p.color = dark
        canvas.drawRoundRect(12f, 20f, 25f, 39f, 5f, 5f, p)
        canvas.drawRoundRect(12f, 51f, 25f, 70f, 5f, 5f, p)
        canvas.drawRoundRect(75f, 20f, 88f, 39f, 5f, 5f, p)
        canvas.drawRoundRect(75f, 51f, 88f, 70f, 5f, 5f, p)
        canvas.drawRoundRect(18f, 4f, 82f, 82f, 19f, 19f, p)
        p.color = yellow
        canvas.drawRoundRect(21f, 7f, 79f, 79f, 16f, 16f, p)
        p.color = Color.rgb(255, 216, 103)
        canvas.drawRoundRect(27f, 10f, 73f, 26f, 7f, 7f, p)
        p.color = Color.rgb(235, 159, 12)
        canvas.drawRoundRect(27f, 63f, 73f, 75f, 5f, 5f, p)
        p.color = dark
        canvas.drawRoundRect(26f, 27f, 74f, 43f, 7f, 7f, p)
        canvas.drawRoundRect(26f, 47f, 74f, 62f, 6f, 6f, p)
        p.color = glass
        canvas.drawRoundRect(29f, 29f, 71f, 41f, 5f, 5f, p)
        canvas.drawRoundRect(29f, 49f, 71f, 60f, 5f, 5f, p)
        p.color = Color.argb(125, 218, 240, 255)
        p.strokeWidth = 1.6f
        canvas.drawLine(33f, 31f, 44f, 31f, p)
        canvas.drawLine(33f, 51f, 44f, 51f, p)
        p.color = dark
        canvas.drawRect(21f, 19f, 27f, 25f, p)
        canvas.drawRect(73f, 19f, 79f, 25f, p)
        canvas.drawRect(21f, 61f, 27f, 67f, p)
        canvas.drawRect(73f, 61f, 79f, 67f, p)
        p.color = Color.rgb(255, 250, 213)
        canvas.drawRoundRect(31f, 5f, 44f, 9f, 2f, 2f, p)
        canvas.drawRoundRect(56f, 5f, 69f, 9f, 2f, 2f, p)
        p.color = Color.rgb(218, 55, 48)
        canvas.drawRoundRect(31f, 78f, 44f, 82f, 2f, 2f, p)
        canvas.drawRoundRect(56f, 78f, 69f, 82f, 2f, 2f, p)
        p.color = Color.WHITE
        canvas.drawRoundRect(39f, 42f, 61f, 49f, 2.5f, 2.5f, p)
        p.color = dark
        p.textAlign = Paint.Align.CENTER
        p.textSize = 5.2f
        p.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        canvas.drawText("TAKSİ", 50f, 47.4f, p)
        p.color = Color.argb(105, 255, 255, 255)
        p.strokeWidth = 1.1f
        canvas.drawLine(23f, 15f, 23f, 65f, p)
        canvas.drawLine(77f, 15f, 77f, 65f, p)
        canvas.restore()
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
            val address = reverseGeocodeAddress(point.latitude, point.longitude)
            runOnUiThread {
                marker.snippet = address ?: "Adres adı alınamadı"
                if (isPickup && pickupMarker === marker) {
                    val display = address ?: "Adres belirlenemedi • Haritadan seçildi"
                    locationLabel.text = display
                    settingPickupProgrammatically = true
                    pickupAddress.setText(display)
                    settingPickupProgrammatically = false
                } else if (isStop1 && stop1Marker === marker) {
                    settingStop1Programmatically = true
                    stop1Address.setText(address ?: "Haritadan seçilen durak")
                    settingStop1Programmatically = false
                    rideStatusLabel.text = "1. durak adresi seçildi."
                } else if (isStop2 && stop2Marker === marker) {
                    settingStop2Programmatically = true
                    stop2Address.setText(address ?: "Haritadan seçilen durak")
                    settingStop2Programmatically = false
                    rideStatusLabel.text = "2. durak adresi seçildi."
                } else if (!isPickup && destinationMarker === marker) {
                    settingDestinationProgrammatically = true
                    destination.setText(address ?: "Haritadan seçilen varış noktası")
                    settingDestinationProgrammatically = false
                    rideStatusLabel.text = "Varış adresi haritadan seçildi."
                }
                mapView.invalidate()
            }
        }.start()
    }

    private fun reverseGeocodeAddress(latitude: Double, longitude: Double): String? {
        return try {
            if (!Geocoder.isPresent()) return null
            @Suppress("DEPRECATION")
            val results = Geocoder(this, Locale.forLanguageTag("tr-TR"))
                .getFromLocation(latitude, longitude, 1)
            val address = results?.firstOrNull() ?: return null
            val street = listOfNotNull(address.thoroughfare, address.subThoroughfare)
                .filter { it.isNotBlank() }.joinToString(" ")
            val neighbourhood = address.subLocality?.takeIf { it.isNotBlank() }
            val district = address.locality?.takeIf { it.isNotBlank() }
                ?: address.subAdminArea?.takeIf { it.isNotBlank() }
            val city = address.adminArea?.takeIf { it.isNotBlank() }
            listOf(street, neighbourhood, district, city).filterNotNull().distinct()
                .joinToString(", ").takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }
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
            val loading = label("Adresler aranıyor…", 12f, Color.rgb(190, 207, 228), false)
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
                            connectTimeout = 5000
                            readTimeout = 6000
                            setRequestProperty("User-Agent", "MERSIGO/1.0 (passenger address search)")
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
                            connectTimeout = 6000
                            readTimeout = 7000
                            setRequestProperty("User-Agent", "MERSIGO/1.0 (passenger address search)")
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
                                    setTextColor(Color.rgb(241, 247, 255))
                                    setPadding(dp(14), dp(13), dp(12), dp(13))
                                    background = rounded(Color.rgb(20, 37, 59), 12)
                                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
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
                                            mapView.overlays.add(pickupMarker!!)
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
                                        mapView.overlays.add(destinationMarker!!)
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
        addressSearchHandler.postDelayed(task, 350)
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

    private fun showKvkkInfo() {
        val body = """
            VERİ SORUMLUSU
            Ümit Erbuğa (gerçek kişi)
            Hizmet: MERSİGO Yolcu

            1. İŞLENEBİLEN KİŞİSEL VERİLER
            Hesap ve profil bilgileri (ad soyad), iletişim bilgileri (telefon numarası), konum ve adres bilgileri, alış ve varış noktaları, yolculuk ve ücret bilgileri, sürücüyle uygulama içi mesajlar, değerlendirme bilgileri ve uygulamanın çalışması için gerekli teknik kayıtlar işlenebilir.

            2. İŞLEME AMAÇLARI VE HUKUKİ SEBEPLER
            Veriler; yolcu hesabının yönetilmesi, taksi çağrısının oluşturulması ve sürücüye iletilmesi, yolculuğun yürütülmesi, ücret bilgilerinin gösterilmesi, uygulama içi iletişim, güvenlik, destek talepleri ve hukuki yükümlülüklerin yerine getirilmesi amaçlarıyla; KVKK'nın 5. maddesinde belirtilen uygulanabilir hukuki sebeplere dayanılarak işlenir.

            3. VERİLERİN AKTARILMASI
            Yolculuk için gerekli bilgiler, çağrıyı kabul eden sürücüyle paylaşılabilir. Veriler ayrıca hizmetin sunulması için kullanılan barındırma, kimlik doğrulama, veri tabanı ve teknik altyapı sağlayıcılarına, yalnızca gerekli olduğu ölçüde aktarılabilir. Yetkili kamu kurumlarının hukuka uygun talepleri karşılanabilir. Yurt dışına aktarım söz konusu olduğunda KVKK'nın 9. maddesindeki şartlara uyulmalıdır.

            4. KONUM BİLGİLERİ
            Konum ve adres bilgileri; alış noktasını belirlemek, çağrıyı uygun sürücüye ulaştırmak ve yolculuğu yürütmek için kullanılır. Cihaz konum izni telefon ayarlarından yönetilebilir. İzin kapatıldığında konuma bağlı bazı özellikler çalışmayabilir.

            5. TELEFON NUMARASININ PAYLAŞILMASI
            Telefon numarası, yolcunun uygulamada yaptığı paylaşım tercihine bağlı olarak ve yolculuğun yürütülmesi için gerekli olduğunda ilgili sürücüyle paylaşılabilir.

            6. UYGULAMA İÇİ MESAJLAR
            Yolcu ile sürücü arasındaki mesajlar, aktif yolculukla ilgili iletişimin sağlanması amacıyla işlenir. Mesajlara erişim, hizmetin yürütülmesi ve güvenlik için gerekli yetkilerle sınırlıdır.

            7. SAKLAMA VE GÜVENLİK
            Kişisel veriler, işleme amacı için gerekli süre ve ilgili mevzuattaki saklama süreleri boyunca tutulur. Süre sonunda mevzuata uygun şekilde silinir, yok edilir veya anonim hâle getirilir. Verilerin güvenliği için uygun teknik ve idari tedbirler uygulanır.

            8. KVKK KAPSAMINDAKİ HAKLARINIZ
            KVKK'nın 11. maddesi kapsamında kişisel verilerinizin işlenip işlenmediğini öğrenebilir, bilgi ve kopya talep edebilir, düzeltme veya kanuni şartları varsa silme/yok etme isteyebilir, aktarıldığı kişileri öğrenebilir ve kanunda belirtilen diğer haklarınızı kullanabilirsiniz.

            BAŞVURU VE İLETİŞİM
            Veri sorumlusu: Ümit Erbuğa
            İletişim: MERSİGO İletişim e-posta adresi oluşturulduğunda bu bölüm güncellenecektir.

            Bu bilgilendirme, veri işleme süreçleri ve iletişim kanalı kesinleştirildiğinde güncellenmelidir. Yayıma alınmadan önce hukuki kontrol yapılmalıdır.
        """.trimIndent()
        val content = TextView(this).apply {
            text = body
            textSize = 14f
            setTextColor(Color.rgb(226, 235, 247))
            setPadding(dp(20), dp(16), dp(20), dp(18))
            setLineSpacing(dp(3).toFloat(), 1.05f)
        }
        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("MERSİGO • KVKK Aydınlatma")
            .setView(scroll)
            .setPositiveButton("KAPAT", null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (resources.displayMetrics.heightPixels * 0.78f).toInt()
        )
        stylePremiumDialog(dialog)
    }

    private fun registerPassengerFcmToken(uid: String) {
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->
                if (token.isBlank()) return@addOnSuccessListener
                FirebaseFirestore.getInstance().collection("users").document(uid).update(
                    mapOf(
                        "fcmTokens" to FieldValue.arrayUnion(token),
                        "fcmTokenUpdatedAt" to FieldValue.serverTimestamp()
                    )
                ).addOnFailureListener { error ->
                    android.util.Log.w("PassengerFCM", "FCM token update failed", error)
                }
            }
    }

    private fun ensureCustomerSession() {
        val auth = FirebaseAuth.getInstance()
        val existing = auth.currentUser
        if (existing != null) {
            restoreActivePassengerRide(existing.uid)
            startPublicDriverMapListener()
            loadPassengerProfile(existing.uid)
            return
        }
        auth.signInAnonymously()
            .addOnSuccessListener { result ->
                val uid = result.user?.uid ?: return@addOnSuccessListener
                restoreActivePassengerRide(uid)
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
                    registerPassengerFcmToken(uid)
                    customerName = savedName
                    customerPhone = savedPhone
                    rideStatusLabel.text = "Merhaba $savedName • Taksi çağırabilirsin"
                    // Profil puanını her açılışta sorgulama; gereksiz collectionGroup okumalarını önle.
                    // Puan özeti yalnızca yolculuk değerlendirmesi sonrasında yüklenir.
                } else {
                    showPassengerRegistration(uid, savedName, savedPhone, profile.exists())
                }
            }
            .addOnFailureListener {
                rideStatusLabel.text = "Yolcu kaydı alınamadı. İnternet bağlantını kontrol et."
            }
    }

    private fun showPassengerRegistration(
        uid: String,
        previousName: String = "",
        previousPhone: String = "",
        profileExists: Boolean = false
    ) {
        fun fieldBackground(): android.graphics.drawable.GradientDrawable =
            android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(13).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), Color.rgb(211, 222, 235))
            }

        fun fieldLabel(value: String) = TextView(this).apply {
            text = value
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.rgb(42, 59, 82))
            setPadding(dp(2), 0, 0, dp(6))
        }

        val nameInput = EditText(this).apply {
            hint = "Adın ve soyadın"
            setText(previousName)
            textSize = 16f
            setTextColor(Color.rgb(28, 43, 63))
            setHintTextColor(Color.rgb(132, 147, 166))
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = fieldBackground()
        }
        val phoneInput = EditText(this).apply {
            hint = "05XXXXXXXXX"
            setText(previousPhone)
            textSize = 16f
            setTextColor(Color.rgb(28, 43, 63))
            setHintTextColor(Color.rgb(132, 147, 166))
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            filters = arrayOf(android.text.InputFilter.LengthFilter(11))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = fieldBackground()
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(16))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.rgb(245, 248, 252))
            }
            addView(TextView(this@MainActivity).apply {
                text = "Hesabını oluşturalım"
                textSize = 19f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(Color.rgb(25, 43, 67))
                setPadding(0, 0, 0, dp(5))
            })
            addView(TextView(this@MainActivity).apply {
                text = "Bilgilerini girerek Mersigo yolcu hesabını tamamla."
                textSize = 13f
                setTextColor(Color.rgb(83, 101, 124))
                setPadding(0, 0, 0, dp(18))
            })
            addView(fieldLabel("AD SOYAD"))
            addView(nameInput, LinearLayout.LayoutParams(-1, dp(54)))
            addView(fieldLabel("TELEFON NUMARASI"), LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(15)
            })
            addView(phoneInput, LinearLayout.LayoutParams(-1, dp(54)))
            addView(TextView(this@MainActivity).apply {
                text = "Telefon numaran yolcu profilinde gizli tutulur."
                textSize = 12f
                setTextColor(Color.rgb(83, 101, 124))
                setPadding(dp(2), dp(8), 0, dp(2))
            })
            addView(TextView(this@MainActivity).apply {
                text = "KVKK Aydınlatma Metni"
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.rgb(31, 91, 153))
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                setPadding(dp(2), dp(14), 0, dp(2))
                isClickable = true
                isFocusable = true
                setOnClickListener { showKvkkInfo() }
            })
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setView(panel)
            .setCancelable(false)
            .setPositiveButton("Kaydı tamamla", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(
                android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    setColor(Color.rgb(245, 248, 252))
                }
            )
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                android.view.WindowManager.LayoutParams.WRAP_CONTENT
            )
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).apply {
                setTextColor(Color.WHITE)
                setBackground(
                    android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = dp(11).toFloat()
                        setColor(Color.rgb(27, 62, 101))
                    }
                )
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener {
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
                    isEnabled = false
                    val profileRef = FirebaseFirestore.getInstance().collection("users").document(uid)
                    val profileData = mapOf(
                        "displayName" to enteredName,
                        "phoneNumber" to enteredPhone
                    )
                    // Profilin varlığı loadPassengerProfile aşamasında zaten biliniyor.
                    // Tekrar transaction.get() yapmadan yalnızca gerekli yazmayı gerçekleştir.
                    val saveTask = if (profileExists) {
                        profileRef.update(profileData)
                    } else {
                        profileRef.set(profileData + ("createdAt" to FieldValue.serverTimestamp()))
                    }
                    saveTask.addOnSuccessListener {
                        registerPassengerFcmToken(uid)
                        customerName = enteredName
                        customerPhone = enteredPhone
                        rideStatusLabel.text = "Merhaba $enteredName • Taksi çağırabilirsin"
                        dialog.dismiss()
                    }.addOnFailureListener { error ->
                        android.util.Log.e("PassengerRegistration", "users/$uid transaction failed", error)
                        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        phoneInput.error = "Kayıt hatası: ${error.localizedMessage ?: "Tekrar deneyin"}"
                    }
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
                                    mapView.overlays.add(destinationMarker!!)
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
                    taxiCallButton.visibility = View.VISIBLE
                    rideStatusLabel.text = "Rota hazır. Taksi çağırabilirsin."
                }
            } catch (e: Exception) {
                runOnUiThread {
                    fareCalculationInProgress = false
                    estimatedFare = null
                    estimatedDistanceKm = null
                    estimatedDestination = null
                    taxiCallButton.visibility = View.GONE
                    fareLabel.text = "Ücret hesaplanamadı. Harita noktalarını tekrar seç."
                    rideStatusLabel.text = e.localizedMessage ?: "Rota servisine ulaşılamadı."
                }
            }
        }.start()
    }

    private fun requestTaxi() {
        val pickup = pickupLocation
        if (pickup == null) {
            rideStatusLabel.text = "Önce alış konumunu belirlemelisin."
            getMyLocation()
            return
        }

        // Çağrı gönderimini haritadaki işaretçinin belleğe yüklenmiş olmasına bağlama.
        // Yolcu ekranı yeni açılmış/yeniden dönmüş olabilir; çevrimiçi sürücüleri doğrudan
        // Firestore sunucusundan al ve en yakını koordinatlarına göre seç.
        rideStatusLabel.text = "Çevrimiçi taksiler sunucudan aranıyor..."
        FirebaseFirestore.getInstance().collection("publicDriverLocations")
            .whereEqualTo("isOnline", true)
            .get(com.google.firebase.firestore.Source.SERVER)
            .addOnSuccessListener { snapshot ->
                val nearest = snapshot.documents.mapNotNull { driver ->
                    val lat = (driver.get("latitude") as? Number)?.toDouble() ?: return@mapNotNull null
                    val lon = (driver.get("longitude") as? Number)?.toDouble() ?: return@mapNotNull null
                    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
                    val distance = FloatArray(1)
                    Location.distanceBetween(pickup.latitude, pickup.longitude, lat, lon, distance)
                    Triple(driver.id, lat, lon, distance[0])
                }.minByOrNull { it.fourth }

                if (nearest == null) {
                    rideStatusLabel.text = "Sunucuda çevrimiçi ve konumu kayıtlı taksi bulunamadı. Sürücü GPS aktarımı kontrol edilmeli."
                    return@addOnSuccessListener
                }

                val selected = nearest.first
                rideStatusLabel.text = "En yakın çevrimiçi taksinin konumu doğrulanıyor..."
                FirebaseFirestore.getInstance().collection("publicDriverLocations")
                    .document(selected).get(com.google.firebase.firestore.Source.SERVER)
                    .addOnSuccessListener { driver ->
                        if (!driver.exists() || driver.getBoolean("isOnline") != true ||
                            driver.get("latitude") !is Number || driver.get("longitude") !is Number) {
                            rideStatusLabel.text = "Taksi konumu güncel değil. Sürücü GPS aktarımı yeniden kontrol edilmeli."
                            return@addOnSuccessListener
                        }
                        createTaxiRequest(selected)
                    }
                    .addOnFailureListener { error ->
                        rideStatusLabel.text = "Taksi konumu doğrulanamadı: ${error.localizedMessage ?: "Sunucu bağlantısı hatası"}"
                    }
            }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Çevrimiçi sürücü konumları okunamadı: ${error.localizedMessage ?: "Firestore bağlantı hatası"}"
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
        data["passengerCount"] = (passengerCountSpinner.selectedItemPosition + 1).coerceIn(1, 4)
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
                currentRideStatus = "pending"
                getSharedPreferences("passenger_active_ride", MODE_PRIVATE).edit().putString("ride_id", rideRef.id).apply()
                // Çağrı beklerken canlı sürücü konum dinleyicisini ve harita işaretçilerini koru.
                if (publicDriverLocationsListener == null) startPublicDriverMapListener()
                rideStatusLabel.text = "Taksi aranıyor. Sürücü yanıtı bekleniyor..."
                attachPassengerRideListener(rideRef.id)
            }
            .addOnFailureListener { error ->
                rideStatusLabel.text = "Çağrı gönderilemedi: ${error.localizedMessage ?: "Bağlantını kontrol et"}"
            }
    }

    private fun restoreActivePassengerRide(uid: String) {
        val savedRideId = getSharedPreferences("passenger_active_ride", MODE_PRIVATE)
            .getString("ride_id", null) ?: return
        FirebaseFirestore.getInstance().collection("rideRequests").document(savedRideId).get()
            .addOnSuccessListener { ride ->
                if (!ride.exists() || ride.getString("customerId") != uid) {
                    getSharedPreferences("passenger_active_ride", MODE_PRIVATE).edit().remove("ride_id").apply()
                    return@addOnSuccessListener
                }
                val status = ride.getString("status")
                if (status !in listOf("pending", "accepted", "arrived", "inProgress")) {
                    getSharedPreferences("passenger_active_ride", MODE_PRIVATE).edit().remove("ride_id").apply()
                    // Süresi dolmuş/eski test çağrısı, yakındaki taksilerin canlı katmanını kapalı bırakmasın.
                    currentRideId = null
                    currentRideStatus = null
                    startPublicDriverMapListener()
                    return@addOnSuccessListener
                }

                // Eski/bozuk test yolculukları gerçek aktif yolculuk gibi geri yüklenmesin.
                // Gerçek inProgress yolculukta alış ve varış koordinatları bulunmalıdır.
                if (status == "inProgress") {
                    fun hasValidCoordinates(field: String): Boolean {
                        val coordinates = ride.get(field) as? Map<*, *> ?: return false
                        val latitude = (coordinates["latitude"] as? Number)?.toDouble() ?: return false
                        val longitude = (coordinates["longitude"] as? Number)?.toDouble() ?: return false
                        return latitude.isFinite() && longitude.isFinite() &&
                            latitude in -90.0..90.0 && longitude in -180.0..180.0
                    }
                    if (!hasValidCoordinates("pickup") || !hasValidCoordinates("destinationLocation")) {
                        android.util.Log.w("PassengerRideRestore", "Malformed legacy inProgress test ride cleared locally: $savedRideId")
                        clearCancelledRideUi("Eski test yolculuğu temizlendi. Yakındaki taksiler aranıyor.")
                        return@addOnSuccessListener
                    }
                }

                currentRideId = savedRideId
                currentRideStatus = status
                if (status == "pending") {
                    // Bekleyen çağrıda da çevrimiçi taksiler haritada görünmeye devam etmeli.
                    startPublicDriverMapListener()
                } else {
                    stopPublicDriverMapListener()
                    clearPublicDriverMapMarkers()
                }
                attachPassengerRideListener(savedRideId)
                rideStatusLabel.text = when (status) {
                    "pending", "expired" -> "Aktif taksi çağrın yeniden bağlandı."
                    "accepted" -> "Taksi kabul edildi. Sürücün yola çıkıyor."
                    "arrived" -> "Taksin geldi! Seni bekliyor."
                    else -> "Yolculuğun devam ediyor."
                }
            }
            .addOnFailureListener { error ->
                android.util.Log.w("PassengerRideRestore", "Active ride restore failed", error)
                rideStatusLabel.text = "Aktif yolculuk bilgisi alınamadı. İnternet bağlantını kontrol et."
            }
    }

    private fun showPassengerRidePanel() {
        val scroll = cancelRideButton.parent?.parent as? android.widget.ScrollView
        scroll?.visibility = View.VISIBLE
        bookingPromptView?.visibility = View.GONE
        // İptal düğmesini panelin altına saklamak yerine sürücü kartının hemen altında tut.
        cancelRideButton.post {
            scroll?.post {
                val targetY = (cancelRideButton.top - dp(88)).coerceAtLeast(0)
                scroll.smoothScrollTo(0, targetY)
            }
        }
    }

    private fun loadPassengerDriverInfo(driverId: String) {
        if (driverId.isBlank()) {
            driverInfoNameLabel?.text = "Sürücü bilgisi bekleniyor"
            driverInfoMetaLabel?.text = "Sürücü kaydı henüz bağlanmadı"
            return
        }
        driverInfoNameLabel?.text = "Sürücü bilgisi yükleniyor..."
        driverInfoMetaLabel?.text = "Araç ve plaka bilgisi alınıyor"
        FirebaseFirestore.getInstance().collection("publicDriverProfiles").document(driverId).get()
            .addOnSuccessListener { profile ->
                if (currentRideId == null) return@addOnSuccessListener
                driverInfoNameLabel?.text = listOf("displayName", "name", "fullName")
                    .firstNotNullOfOrNull { key -> profile.getString(key)?.takeIf { it.isNotBlank() } }
                    ?: "MERSİGO sürücüsü"
                val plate = listOf("plateNumber", "plate", "vehiclePlate", "licensePlate")
                    .firstNotNullOfOrNull { key -> profile.getString(key)?.takeIf { it.isNotBlank() } }
                    ?: "Plaka bilgisi paylaşılmadı"
                val vehicle = listOf("vehicleModel", "vehicle", "carModel")
                    .firstNotNullOfOrNull { key -> profile.getString(key)?.takeIf { it.isNotBlank() } }.orEmpty()
                driverInfoMetaLabel?.text = listOf(vehicle, plate).filter { it.isNotBlank() }.joinToString(" • ")
                val photoUrl = listOf("photoUrl", "photoURL", "profileImageUrl", "avatarUrl", "imageUrl")
                    .firstNotNullOfOrNull { key -> profile.getString(key)?.takeIf { it.startsWith("https://") } }
                if (photoUrl != null) {
                    val requestedRideId = currentRideId
                    Thread {
                        try {
                            val connection = (URL(photoUrl).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 8000
                                readTimeout = 8000
                                instanceFollowRedirects = true
                            }
                            val bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                            connection.disconnect()
                            if (bitmap != null) runOnUiThread {
                                if (currentRideId == requestedRideId) driverPhotoView?.setImageBitmap(bitmap)
                            }
                        } catch (e: Exception) {
                            android.util.Log.w("PassengerDriverCard", "Driver photo could not be loaded", e)
                        }
                    }.start()
                } else {
                    driverPhotoView?.setImageResource(android.R.drawable.ic_menu_camera)
                }
            }
            .addOnFailureListener {
                driverInfoNameLabel?.text = "MERSİGO sürücüsü"
                driverInfoMetaLabel?.text = "Sürücü kartı aktif"
            }
    }

    private fun attachPassengerRideListener(rideId: String) {
        val rideRef = FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
        rideListener?.remove()
        rideListener = rideRef.addSnapshotListener { snapshot, error ->
                if (error != null) {
                    rideStatusLabel.text = "Çağrı durumu alınamadı: ${error.localizedMessage}"
                    return@addSnapshotListener
                }
                if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
                val previousRideStatus = currentRideStatus
                val rideStatus = snapshot.getString("status")
                currentRideStatus = rideStatus
                mapView.setRotateGesturesEnabled(rideStatus == "inProgress")
                updatePassengerNavigationBanner(rideStatus)
                if (rideStatus in listOf("accepted", "arrived", "inProgress", "completed")) {
                    watchPassengerChatUnread(snapshot.id)
                } else if (rideStatus in listOf("pending", "cancelled")) {
                    chatUnreadListener?.remove()
                    chatUnreadListener = null
                    chatUnreadRideId = null
                    updatePassengerMessageBadge(0)
                }
                when (rideStatus) {
                    "pending" -> {
                        driverInfoCard.visibility = View.GONE
                        showPassengerRidePanel()
                        rideStatusLabel.text = "Yakındaki sürücüler aranıyor..."
                        cancelRideButton.visibility = View.VISIBLE
                        // Ücretsiz Spark planı: bekleyen çağrı yolcu cihazında iki dakika sonra iptal edilir.
                        pendingRideExpiryRunnable?.let { pendingRideExpiryHandler.removeCallbacks(it) }
                        val createdAtMillis = snapshot.getTimestamp("createdAt")?.toDate()?.time
                        if (createdAtMillis != null) {
                            val delayMillis = (createdAtMillis + 120_000L - System.currentTimeMillis()).coerceAtLeast(0L)
                            val expiringRideId = snapshot.id
                            pendingRideExpiryRunnable = Runnable {
                                if (currentRideId != expiringRideId || currentRideStatus != "pending") return@Runnable
                                val expiringRef = FirebaseFirestore.getInstance().collection("rideRequests").document(expiringRideId)
                                expiringRef.get().addOnSuccessListener { latest ->
                                    if (latest.exists() && latest.getString("status") == "pending" && currentRideId == expiringRideId) {
                                        // İki dakika yanıt gelmezse çağrıyı yolcu iptali sayma;
                                        // sunucu sıradaki uygun sürücüyü arayabilsin.
                                        expiringRef.update(
                                            mapOf(
                                                "status" to "expired",
                                                "expiredAt" to FieldValue.serverTimestamp()
                                            )
                                        )
                                    }
                                }
                            }.also { pendingRideExpiryHandler.postDelayed(it, delayMillis) }
                        }
                        cancelRideButton.post {
                            (cancelRideButton.parent?.parent as? android.widget.ScrollView)
                                ?.smoothScrollTo(0, cancelRideButton.bottom)
                        }
                    }
                    "accepted" -> {
                        driverInfoCard.visibility = View.VISIBLE
                        showPassengerRidePanel()
                        loadPassengerDriverInfo((snapshot.getString("driverId") ?: snapshot.getString("acceptedDriverId") ?: snapshot.getString("assignedDriverId")).orEmpty())
                        rideStatusLabel.text = "Taksi kabul edildi. Sürücün yola çıkıyor."
                        cancelRideButton.visibility = View.VISIBLE
                        cancelRideButton.post {
                            (cancelRideButton.parent?.parent as? android.widget.ScrollView)
                                ?.smoothScrollTo(0, cancelRideButton.bottom)
                        }
                    }
                    "arrived" -> {
                        driverInfoCard.visibility = View.VISIBLE
                        showPassengerRidePanel()
                        loadPassengerDriverInfo(snapshot.getString("driverId").orEmpty())
                        if (lastDriverArrivalNotifiedId != snapshot.id) {
                            lastDriverArrivalNotifiedId = snapshot.id
                            showDriverArrivedNotification(snapshot.id)
                        }
                        rideStatusLabel.text = "Taksin geldi! Seni bekliyor."
                        cancelRideButton.visibility = View.VISIBLE
                        cancelRideButton.post {
                            (cancelRideButton.parent?.parent as? android.widget.ScrollView)
                                ?.smoothScrollTo(0, cancelRideButton.bottom)
                        }
                    }
                    "inProgress" -> {
                        driverInfoCard.visibility = View.VISIBLE
                        showPassengerRidePanel()
                        loadPassengerDriverInfo(snapshot.getString("driverId").orEmpty())
                        rideStatusLabel.text = "Yolculuğun başladı."
                        cancelRideButton.visibility = View.VISIBLE
                        cancelRideButton.post {
                            (cancelRideButton.parent?.parent as? android.widget.ScrollView)
                                ?.smoothScrollTo(0, cancelRideButton.bottom)
                        }
                    }
                    "completed" -> {
                        pendingRideExpiryRunnable?.let { pendingRideExpiryHandler.removeCallbacks(it) }
                        pendingRideExpiryRunnable = null
                        val completedRideId = snapshot.id
                        val driverId = snapshot.getString("driverId").orEmpty()
                        if (driverId.isNotBlank()) showRideRatingPrompt(completedRideId, driverId, "driver")
                        clearCancelledRideUi("Yolculuk tamamlandı.")
                    }
                    "expired" -> {
                        pendingRideExpiryRunnable?.let { pendingRideExpiryHandler.removeCallbacks(it) }
                        pendingRideExpiryRunnable = null
                        rideStatusLabel.text = "İlk sürücü yanıt vermedi. Yakındaki başka bir taksi aranıyor..."
                        cancelRideButton.visibility = View.VISIBLE
                    }
                    "noDriversAvailable" -> {
                        clearCancelledRideUi("Şu anda uygun çevrimiçi taksi bulunamadı. Biraz sonra tekrar deneyebilirsin.")
                    }
                    "cancelled" -> {
                        pendingRideExpiryRunnable?.let { pendingRideExpiryHandler.removeCallbacks(it) }
                        pendingRideExpiryRunnable = null
                        val cancelledBy = snapshot.getString("cancelledBy")
                        val rejectedByDriver = snapshot.getTimestamp("rejectedAt") != null
                        if (cancelledBy == "driver" && rejectedByDriver) {
                            if (lastDriverCancellationNotifiedId != snapshot.id) {
                                lastDriverCancellationNotifiedId = snapshot.id
                                showDriverCancellationNotification(snapshot.id, true)
                            }
                            driverInfoCard.visibility = View.GONE
                            showPassengerRidePanel()
                            rideStatusLabel.text = "Sürücü çağrıyı kabul edemedi. Yakındaki başka bir taksi aranıyor..."
                            cancelRideButton.visibility = View.VISIBLE
                        } else if (cancelledBy == "driver") {
                            if (lastDriverCancellationNotifiedId != snapshot.id) {
                                lastDriverCancellationNotifiedId = snapshot.id
                                showDriverCancellationNotification(snapshot.id, false)
                            }
                            clearCancelledRideUi("Sürücü yolculuğu iptal etti. Yeni taksi çağırabilirsin.")
                        } else {
                            clearCancelledRideUi("Yolculuk iptal edildi. Yeni çağrı oluşturabilirsin.")
                        }
                    }
                }
                if (rideStatus in listOf("accepted", "arrived", "inProgress")) {
                    val liveDriverLocation = snapshot.get("driverLocation") as? Map<*, *>
                    updateDriverMarker(
                        liveDriverLocation,
                        snapshot.get("pickup") as? Map<*, *>,
                        rideStatus == "accepted",
                        rideStatus == "inProgress"
                    )
                    if (rideStatus == "inProgress" && previousRideStatus != "inProgress") {
                        val driverLat = (liveDriverLocation?.get("latitude") as? Number)?.toDouble()
                        val driverLon = (liveDriverLocation?.get("longitude") as? Number)?.toDouble()
                        if (driverLat != null && driverLon != null &&
                            driverLat in -90.0..90.0 && driverLon in -180.0..180.0) {
                            val rideStartFocus = GeoPoint(driverLat, driverLon)
                            mapView.post {
                                mapView.controller.animateTo(rideStartFocus)
                                mapView.controller.setZoom(16.5)
                            }
                        }
                    }
                }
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
        if (lastRatingPromptRideId == rideId) return
        lastRatingPromptRideId = rideId
        val ratingRef = FirebaseFirestore.getInstance().collection("rideRequests")
            .document(rideId).collection("ratings").document(uid)
        // Yolculuk tamamlanma anında puanlama doğrudan gösterilir.
        // Ön okuma, Firestore okuma izni/kota sorunlarında pencerenin hiç açılmamasına neden olabiliyordu.
        if (isFinishing || isDestroyed) {
            lastRatingPromptRideId = null
            return
        }
        run {
            val form = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(12), dp(20), dp(12))
                setBackgroundColor(Color.rgb(17, 29, 46))
            }
            form.addView(TextView(this).apply {
                text = if (rateeRole == "driver") "Sürücünü 1 ile 5 yıldız arasında değerlendir." else "Yolcuyu 1 ile 5 yıldız arasında değerlendir."
                textSize = 17f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(Color.WHITE)
            })
            val stars = android.widget.RadioGroup(this).apply { orientation = android.widget.RadioGroup.HORIZONTAL }
            var selectedStars = 5
            (1..5).forEach { value ->
                stars.addView(android.widget.RadioButton(this).apply {
                    text = "★$value"
                    textSize = 16f
                    id = value
                    isChecked = value == 5
                    setTextColor(Color.rgb(255, 196, 45))
                })
            }
            stars.setOnCheckedChangeListener { _, checkedId -> if (checkedId in 1..5) selectedStars = checkedId }
            form.addView(stars)
            val tagOptions = listOf("Dakik", "Güvenli sürüş", "Nazik", "Temiz araç", "İyi iletişim")
            val selectedTags = mutableSetOf<String>()
            tagOptions.forEach { tag ->
                form.addView(android.widget.CheckBox(this).apply {
                    text = tag
                    textSize = 16f
                    setTextColor(Color.WHITE)
                    setOnCheckedChangeListener { _, checked -> if (checked) selectedTags.add(tag) else selectedTags.remove(tag) }
                })
            }
            val comment = EditText(this).apply {
                hint = "Yorum (isteğe bağlı)"
                textSize = 16f
                minHeight = dp(48)
                backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(246, 190, 79))
                setTextColor(Color.WHITE)
                setHintTextColor(Color.LTGRAY)
                maxLines = 3
            }
            form.addView(comment)
            val dialog = android.app.AlertDialog.Builder(this)
                .setTitle("Yolculuğu değerlendir")
                .setView(form)
                .setNegativeButton("ŞİMDİ DEĞİL", null)
                .setPositiveButton("PUANI GÖNDER", null)
                .create()
            dialog.setOnShowListener {
                dialog.window?.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.rgb(17, 29, 46))
                    cornerRadius = dp(18).toFloat()
                    setStroke(dp(1), Color.rgb(246, 190, 79))
                })
                (dialog.findViewById(android.R.id.title) as? TextView)?.setTextColor(Color.WHITE)
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.rgb(255, 196, 45))
                dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled = false
                    val data = hashMapOf<String, Any>(
                        "raterId" to uid,
                        "rateeId" to rateeId,
                        "raterRole" to "passenger",
                        "rateeRole" to rateeRole,
                        "stars" to selectedStars,
                        "tags" to selectedTags.toList(),
                        "comment" to comment.text.toString().trim().take(300),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                    ratingRef.set(data).addOnSuccessListener {
                        dialog.dismiss()
                        loadRatingSummary(uid) { average, count ->
                            rideStatusLabel.text = "Yolculuk tamamlandı. Profil puanın: ★ %.1f (%d değerlendirme)".format(Locale.US, average, count)
                        }
                    }.addOnFailureListener { error ->
                        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        rideStatusLabel.text = "Puan kaydedilemedi: ${error.localizedMessage ?: "Bağlantıyı kontrol et"}"
                    }
                }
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
        getSharedPreferences("passenger_active_ride", MODE_PRIVATE).edit().remove("ride_id").apply()
        if (::mapView.isInitialized) mapView.setRotateGesturesEnabled(false)
        selectedDriverId = null
        clearPublicDriverMapMarkers()
        startPublicDriverMapListener()
        cancelRideButton.visibility = View.GONE
        cancelRideButton.isEnabled = true
        val panel = cancelRideButton.parent?.parent as? android.widget.ScrollView
        panel?.visibility = View.GONE
        bookingPromptView?.visibility = View.VISIBLE
        rideListener?.remove()
        rideListener = null

        driverMarker?.let { mapView.overlays.remove(it) }
        driverMarker = null
        clearRouteDirectionArrows(routeArrowMarkers)
        clearRouteDirectionArrows(driverApproachArrowMarkers)
        routeLine?.let { mapView.overlays.remove(it) }
        routeLine = null
        routeLineHalo?.let { mapView.overlays.remove(it) }
        routeLineHalo = null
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

    private fun updatePassengerNavigationBanner(status: String?) {
        val banner = passengerNavigationBanner ?: return
        when (status) {
            "accepted" -> {
                passengerNavigationArrow?.text = "↑"
                passengerNavigationTitle?.text = "SÜRÜCÜNÜZ YOLA ÇIKTI"
                passengerNavigationSubtitle?.text = "Taksiniz size doğru geliyor."
                banner.visibility = View.VISIBLE
            }
            "arrived" -> {
                passengerNavigationArrow?.text = "✓"
                passengerNavigationTitle?.text = "TAKSİNİZ ULAŞTI"
                passengerNavigationSubtitle?.text = "Sürücünüz sizi bekliyor."
                banner.visibility = View.VISIBLE
            }
            "inProgress" -> {
                passengerNavigationArrow?.text = "↑"
                passengerNavigationTitle?.text = "YOLCULUK DEVAM EDİYOR"
                passengerNavigationSubtitle?.text = "Sonraki yön bilgisi hazırlanıyor."
                banner.visibility = View.VISIBLE
            }
            else -> banner.visibility = View.GONE
        }
    }

    private fun updatePassengerTurnByTurn(driverPoint: GeoPoint) {
        if (passengerNavigationSteps.isEmpty()) return
        while (passengerNavigationStepIndex < passengerNavigationSteps.lastIndex) {
            val step = passengerNavigationSteps[passengerNavigationStepIndex]
            val distance = FloatArray(1)
            Location.distanceBetween(driverPoint.latitude, driverPoint.longitude, step.latitude, step.longitude, distance)
            if (distance[0] <= 35f) passengerNavigationStepIndex++ else break
        }
        val step = passengerNavigationSteps.getOrNull(passengerNavigationStepIndex) ?: return
        val remaining = FloatArray(1)
        Location.distanceBetween(driverPoint.latitude, driverPoint.longitude, step.latitude, step.longitude, remaining)
        val direction = when (step.modifier.lowercase(Locale.ROOT)) {
            "left", "slight left", "sharp left" -> "←"
            "right", "slight right", "sharp right" -> "→"
            "uturn" -> "↶"
            else -> "↑"
        }
        val action = when (step.instruction.lowercase(Locale.ROOT)) {
            "turn" -> "dönün"
            "new name" -> "devam edin"
            "depart" -> "harekete geçin"
            "arrive" -> "varış noktasına ulaşıyorsunuz"
            "roundabout", "rotary" -> "dönel kavşağa girin"
            "merge" -> "yola katılın"
            "fork" -> "yol ayrımında ilerleyin"
            "on ramp" -> "bağlantı yoluna girin"
            "off ramp" -> "çıkış yoluna girin"
            else -> "devam edin"
        }
        val road = step.roadName.takeIf { it.isNotBlank() }
        passengerNavigationArrow?.text = direction
        passengerNavigationTitle?.text = if (road != null) "$road yönünde $action" else action.replaceFirstChar { it.uppercase() }
        passengerNavigationSubtitle?.text = if (remaining[0] >= 1000f) String.format(Locale.getDefault(), "%.1f km sonra", remaining[0] / 1000f) else "${remaining[0].toInt()} m sonra"
    }

    private fun clearRouteDirectionArrows(markers: MutableList<Marker>) {
        markers.forEach { mapView.overlays.remove(it) }
        markers.clear()
    }

    private var passengerRoutePoints: List<GeoPoint> = emptyList()
    private var passengerRouteArrowMarker: Marker? = null
    private var lastPassengerRouteIndex = 0

    // Yolcu ekranındaki tek ok, GPS'e değil ana güzergâhın kendi geometrisine sabitlenir.
    private fun addRouteDirectionArrows(points: List<GeoPoint>, markers: MutableList<Marker>) {
        clearRouteDirectionArrows(markers)
        passengerRoutePoints = points
        lastPassengerRouteIndex = 0
        passengerRouteArrowMarker?.let { mapView.overlays.remove(it) }
        passengerRouteArrowMarker = null
    }

    private fun updatePassengerRouteArrow(driverPoint: GeoPoint) {
        // Harita üzerindeki kırmızı/renkli rota işaretleri yerine üst navigasyon çubuğu kullanılır.
        passengerRouteArrowMarker?.let { mapView.overlays.remove(it) }
        passengerRouteArrowMarker = null
        return
        val points = passengerRoutePoints
        if (points.size < 2) return
        val first = (lastPassengerRouteIndex - 2).coerceAtLeast(0)
        val last = (lastPassengerRouteIndex + 80).coerceAtMost(points.lastIndex - 1)
        var nearest = -1
        var nearestDistance = Float.MAX_VALUE
        val gps = android.location.Location("passenger-route-snap").apply {
            latitude = driverPoint.latitude
            longitude = driverPoint.longitude
        }
        val candidate = android.location.Location("passenger-route-point")
        for (i in first..last) {
            candidate.latitude = points[i].latitude
            candidate.longitude = points[i].longitude
            val distance = candidate.distanceTo(gps)
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearest = i
            }
        }
        // GPS rotadan 65 m'den fazla saparsa oku oynatma.
        if (nearest < 0 || nearestDistance > 65f) return
        lastPassengerRouteIndex = maxOf(lastPassengerRouteIndex, nearest)
        val index = (lastPassengerRouteIndex + 8).coerceAtMost(points.lastIndex - 1)
        val start = points[index]
        val end = points[index + 1]
        val from = android.location.Location("passenger-route-arrow").apply {
            latitude = start.latitude
            longitude = start.longitude
        }
        val to = android.location.Location("passenger-route-arrow").apply {
            latitude = end.latitude
            longitude = end.longitude
        }
        val marker = passengerRouteArrowMarker ?: Marker(mapView).also {
            it.title = "Güzergâh yön oku"
            it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            mapView.overlays.add(it)
            passengerRouteArrowMarker = it
        }
        marker.position = GeoPoint(start.latitude, start.longitude)
        marker.icon = BitmapDrawable(resources, createPassengerRouteArrowIcon(from.bearingTo(to)))
        mapView.invalidate()
    }

    private fun createPassengerRouteArrowIcon(bearing: Float): Bitmap {
        val size = dp(38)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = size / 32f
        canvas.save()
        canvas.scale(scale, scale)
        canvas.rotate(bearing, 16f, 16f)
        val path = Path().apply {
            moveTo(16f, 3f)
            lineTo(28f, 28f)
            lineTo(16f, 22f)
            lineTo(4f, 28f)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(46, 139, 255)
            style = Paint.Style.FILL
        }
        canvas.drawPath(path, paint)
        canvas.restore()
        return bitmap
    }

    // Yolcu haritasında araç ilerledikçe güzergâhın geride kalan bölümünü kaldır.
    private fun trimPassengerRouteBehind(driverPoint: GeoPoint) {
        val points = passengerRoutePoints
        if (points.size < 3) return
        val first = (lastPassengerRouteIndex - 2).coerceAtLeast(0)
        val last = (lastPassengerRouteIndex + 100).coerceAtMost(points.lastIndex)
        var nearest = -1
        var nearestDistance = Float.MAX_VALUE
        val gps = android.location.Location("passenger-route-progress").apply {
            latitude = driverPoint.latitude
            longitude = driverPoint.longitude
        }
        val candidate = android.location.Location("passenger-route-progress-point")
        for (i in first..last) {
            candidate.latitude = points[i].latitude
            candidate.longitude = points[i].longitude
            val distance = candidate.distanceTo(gps)
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearest = i
            }
        }
        if (nearest < 0 || nearestDistance > 65f) return
        lastPassengerRouteIndex = maxOf(lastPassengerRouteIndex, nearest)
        val remaining = points.drop(lastPassengerRouteIndex.coerceAtMost(points.lastIndex - 1))
        if (remaining.size >= 2) {
            routeLine?.setPoints(remaining)
            routeLineHalo?.setPoints(remaining)
        }
    }

    private fun updateDriverMarker(
        location: Map<*, *>?,
        pickup: Map<*, *>?,
        isApproachingPickup: Boolean,
        isInProgress: Boolean
    ) {
        // Yerel koordinat değişkenleri Location.latitude/longitude özelliklerini gölgelememeli.
        val driverLatitude = (location?.get("latitude") as? Number)?.toDouble() ?: return
        val driverLongitude = (location?.get("longitude") as? Number)?.toDouble() ?: return
        if (driverLatitude !in -90.0..90.0 || driverLongitude !in -180.0..180.0) return

        val point = GeoPoint(driverLatitude, driverLongitude)
        if (isInProgress) updatePassengerTurnByTurn(point)
        if (isInProgress) trimPassengerRouteBehind(point)
        // Güzergâh üzerindeki yön işaretleri kaldırıldı; yön bilgisi üst navigasyon çubuğunda gösterilir.
        val isFirstDriverPosition = driverMarker == null
        val marker = driverMarker ?: Marker(mapView).also { newMarker ->
            newMarker.title = "Sürücünüz"
            newMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            // Aktif yolculukta sürücü, mavi ok yerine aynı sarı taksi simgesiyle görünür.
            newMarker.icon = BitmapDrawable(resources, createYellowTaxiIcon())
            mapView.overlays.add(newMarker)
            driverMarker = newMarker
        }
        val previousPoint = marker.position
        if (isInProgress && !isFirstDriverPosition && previousPoint != null) {
            val distance = FloatArray(1)
            android.location.Location.distanceBetween(
                previousPoint.latitude, previousPoint.longitude,
                point.latitude, point.longitude, distance
            )
            if (distance[0] >= 2f && distance[0] <= 500f) {
                val previous = android.location.Location("ride-camera").apply {
                    latitude = previousPoint.latitude
                    longitude = previousPoint.longitude
                }
                val current = android.location.Location("ride-camera").apply {
                    latitude = point.latitude
                    longitude = point.longitude
                }
                // Yolcu haritası otomatik dönmez veya GPS ile yeniden merkeze alınmaz.
                // Kullanıcı haritayı parmağıyla kaydırıp iki parmağıyla yakınlaştırabilir.
            }
        }
        activeRideDriverMarkerAnimator?.cancel()
        if (!isFirstDriverPosition && previousPoint != null) {
            val distance = FloatArray(1)
            android.location.Location.distanceBetween(
                previousPoint.latitude, previousPoint.longitude,
                point.latitude, point.longitude, distance
            )
            if (distance[0] in 2f..500f) {
                val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 850L
                    interpolator = android.view.animation.LinearInterpolator()
                    addUpdateListener { value ->
                        val fraction = value.animatedValue as Float
                        marker.position = GeoPoint(
                            previousPoint.latitude + (point.latitude - previousPoint.latitude) * fraction,
                            previousPoint.longitude + (point.longitude - previousPoint.longitude) * fraction
                        )
                        mapView.invalidate()
                    }
                }
                activeRideDriverMarkerAnimator = animator
                animator.start()
            } else {
                marker.position = point
            }
        } else {
            marker.position = point
        }

        val pickupLat = (pickup?.get("latitude") as? Number)?.toDouble()
        val pickupLon = (pickup?.get("longitude") as? Number)?.toDouble()
        if (isApproachingPickup && pickupLat != null && pickupLon != null &&
            pickupLat in -90.0..90.0 && pickupLon in -180.0..180.0) {
            drawDriverApproachRoute(driverLatitude, driverLongitude, pickupLat, pickupLon)
        } else {
            clearRouteDirectionArrows(driverApproachArrowMarkers)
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
                val url = "https://router.project-osrm.org/route/v1/driving/${routeCoordinates.joinToString(";")}?overview=full&geometries=geojson&steps=true"
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "MezitliTaksiAndroid/1.0")
                }
                val body = try { connection.inputStream.bufferedReader().use { it.readText() } } finally { connection.disconnect() }
                val root = org.json.JSONObject(body)
                val routes = root.optJSONArray("routes") ?: return@Thread
                if (routes.length() == 0) return@Thread
                val routeObject = routes.getJSONObject(0)
                val navigationSteps = mutableListOf<PassengerNavigationStep>()
                val legs = routeObject.optJSONArray("legs") ?: JSONArray()
                for (legIndex in 0 until legs.length()) {
                    val steps = legs.getJSONObject(legIndex).optJSONArray("steps") ?: continue
                    for (stepIndex in 0 until steps.length()) {
                        val step = steps.getJSONObject(stepIndex)
                        val maneuver = step.optJSONObject("maneuver") ?: continue
                        val location = maneuver.optJSONArray("location") ?: continue
                        if (location.length() < 2) continue
                        navigationSteps.add(PassengerNavigationStep(location.getDouble(1), location.getDouble(0),
                            maneuver.optString("type", "continue"), maneuver.optString("modifier", "straight"), step.optString("name", "")))
                    }
                }
                val coordinates = routeObject.getJSONObject("geometry").getJSONArray("coordinates")
                val points = ArrayList<GeoPoint>(coordinates.length())
                for (i in 0 until coordinates.length()) {
                    val pair = coordinates.getJSONArray(i)
                    points.add(GeoPoint(pair.getDouble(1), pair.getDouble(0)))
                }
                runOnUiThread {
                    passengerNavigationSteps = navigationSteps
                    passengerNavigationStepIndex = 0
                    clearRouteDirectionArrows(routeArrowMarkers)
                    passengerRoutePoints = points
                    lastPassengerRouteIndex = 0
                    passengerRouteArrowMarker?.let { mapView.overlays.remove(it) }
                    passengerRouteArrowMarker = null
                    routeLine?.let { mapView.overlays.remove(it) }
                    routeLineHalo?.let { mapView.overlays.remove(it) }
                    // Soft white casing keeps the route legible over every map tile.
                    val halo = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.argb(225, 255, 255, 255)
                        outlinePaint.strokeWidth = dp(6).toFloat()
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                        outlinePaint.isAntiAlias = true
                    }
                    val line = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.rgb(46, 139, 255)
                        outlinePaint.strokeWidth = dp(3).toFloat()
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                        outlinePaint.isAntiAlias = true
                    }
                    routeLineHalo = halo
                    routeLine = line
                    mapView.overlays.add(halo)
                    mapView.overlays.add(line)
                    addRouteDirectionArrows(points, routeArrowMarkers)
                    mapView.invalidate()
                }
            } catch (_: Exception) { }
        }.start()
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
                    clearRouteDirectionArrows(driverApproachArrowMarkers)
                    driverApproachRouteLine?.let { mapView.overlays.remove(it) }
                    val line = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.rgb(255, 190, 45)
                        outlinePaint.strokeWidth = dp(4).toFloat()
                        outlinePaint.isAntiAlias = true
                    }
                    driverApproachRouteLine = line
                    mapView.overlays.add(line)
                    addRouteDirectionArrows(points, driverApproachArrowMarkers)
                    mapView.invalidate()
                }
            } catch (_: Exception) { }
        }.start()
    }

    // Small blue navigation arrow; its location halo pulses on the map.
    private fun createBlueDirectionArrow(): Bitmap {
        val size = dp(30)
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
            color = Color.rgb(35, 145, 255)
            style = Paint.Style.FILL
        }
        canvas.drawPath(arrow, outline)
        canvas.drawPath(arrow, fill)
        canvas.restore()
        return bitmap
    }

    private fun startDirectionPulse() {
        if (directionPulseAnimator?.isRunning == true || !::mapView.isInitialized) return
        directionPulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                directionPulsePhase = it.animatedValue as Float
                mapView.invalidate()
            }
            start()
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
            waitingForGpsPickup = true
            locationOverlay.enableMyLocation()
            locationLabel.text = "GPS konumu aranıyor..."
            startGpsLocationUpdates()

            // Use a cached fix only when it is genuinely recent and reasonably accurate.
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            var recent: Location? = null
            for (provider in manager.getProviders(true)) {
                val candidate = try { manager.getLastKnownLocation(provider) } catch (_: SecurityException) { null } ?: continue
                val ageMs = (System.currentTimeMillis() - candidate.time).coerceAtLeast(0L)
                if (ageMs <= 15000L && candidate.hasAccuracy() && candidate.accuracy <= 60f &&
                    (recent == null || candidate.accuracy < recent!!.accuracy)) recent = candidate
            }
            recent?.let { acceptGpsPickupLocation(it) }
        } catch (_: SecurityException) {
            waitingForGpsPickup = false
            Toast.makeText(this, "Konum izni gerekli", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            locationLabel.text = "GPS konumu şu anda alınamadı. GPS'i açıp tekrar dene."
        }
    }

    private fun startGpsLocationUpdates() {
        if (!hasLocationPermission()) return
        gpsTrackingRequested = true
        if (gpsUpdatesRegistered) return
        try {
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            gpsLocationManager = manager
            // GPS açıksa yalnızca GPS kullan; kapalıysa ağ konumuna geri dön.
            // İki sağlayıcıyı aynı anda dinlemek konum işaretinde ileri-geri sıçramaya neden olur.
            val provider = if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                LocationManager.GPS_PROVIDER
            } else if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                LocationManager.NETWORK_PROVIDER
            } else {
                null
            }
            var registered = false
            if (provider != null) {
                try {
                    manager.requestLocationUpdates(provider, 1500L, 3f, gpsLocationListener, Looper.getMainLooper())
                    registered = true
                } catch (_: IllegalArgumentException) {
                    registered = false
                } catch (_: SecurityException) {
                    registered = false
                } catch (_: Exception) {
                    registered = false
                }
            }
            gpsUpdatesRegistered = registered
            if (registered) {
                gpsRecoveryRunnable?.let { gpsRecoveryHandler.removeCallbacks(it) }
                gpsRecoveryRunnable = null
            } else {
                if (waitingForGpsPickup) locationLabel.text = "Konum aranıyor. GPS ayarlarını kontrol et."
                scheduleGpsRecovery(10_000L)
            }
        } catch (_: SecurityException) {
            if (waitingForGpsPickup) locationLabel.text = "Konum izni gerekli."
            scheduleGpsRecovery(10_000L)
        } catch (_: Exception) {
            if (waitingForGpsPickup) locationLabel.text = "GPS bağlantısı yeniden deneniyor."
            scheduleGpsRecovery(10_000L)
        }
    }

    private fun scheduleGpsRecovery(delayMillis: Long = 10_000L) {
        if (!gpsTrackingRequested || !hasLocationPermission()) return
        gpsRecoveryRunnable?.let { gpsRecoveryHandler.removeCallbacks(it) }
        val retry = Runnable {
            gpsRecoveryRunnable = null
            if (!gpsTrackingRequested || !hasLocationPermission()) return@Runnable
            try { gpsLocationManager?.removeUpdates(gpsLocationListener) } catch (_: Exception) { }
            gpsUpdatesRegistered = false
            startGpsLocationUpdates()
        }
        gpsRecoveryRunnable = retry
        gpsRecoveryHandler.postDelayed(retry, delayMillis)
    }

    private fun stopGpsLocationUpdates() {
        gpsTrackingRequested = false
        gpsRecoveryRunnable?.let { gpsRecoveryHandler.removeCallbacks(it) }
        gpsRecoveryRunnable = null
        try { gpsLocationManager?.removeUpdates(gpsLocationListener) } catch (_: Exception) { }
        gpsUpdatesRegistered = false
    }

    private fun acceptGpsPickupLocation(location: Location) {
        if (!waitingForGpsPickup) return
        waitingForGpsPickup = false
        pickupLocation = Location(location)
        val selectedLocation = Location(location)
        locationLabel.text = "GPS konumu alındı • Adres belirleniyor…"
        settingPickupProgrammatically = true
        pickupAddress.setText("Adres belirleniyor…")
        settingPickupProgrammatically = false
        mapView.controller.animateTo(GeoPoint(location.latitude, location.longitude))
        mapView.controller.setZoom(17.0)
        Thread {
            val address = reverseGeocodeAddress(selectedLocation.latitude, selectedLocation.longitude)
            runOnUiThread {
                val current = pickupLocation
                if (current != null &&
                    current.latitude == selectedLocation.latitude &&
                    current.longitude == selectedLocation.longitude) {
                    val display = address ?: "Yakın adres bulunamadı • Haritadan seçebilirsin"
                    locationLabel.text = display
                    settingPickupProgrammatically = true
                    pickupAddress.setText(display)
                    settingPickupProgrammatically = false
                }
            }
        }.start()
        mapView.invalidate()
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
        includeFontPadding = false
        typeface = if (bold) {
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        } else {
            Typeface.create("sans-serif", Typeface.NORMAL)
        }
    }

    private fun space(height: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    // Menü içi pencerelerde ortak MERSİGO premium görünümü.
    private fun stylePremiumDialog(dialog: android.app.AlertDialog) {
        val surface = Color.rgb(255, 255, 255)
        val accent = Color.rgb(25, 118, 210)
        val text = Color.rgb(28, 39, 52)
        val secondary = Color.rgb(104, 117, 132)
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(surface)
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), Color.rgb(229, 235, 242))
        })
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.window?.setDimAmount(0.42f)
        val titleId = resources.getIdentifier("alertTitle", "id", "android")
        if (titleId != 0) dialog.findViewById<TextView>(titleId)?.apply {
            setTextColor(text)
            textSize = 19f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(dp(22), dp(19), dp(22), dp(7))
        }
        dialog.findViewById<TextView>(android.R.id.message)?.apply {
            setTextColor(secondary)
            textSize = 15f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(22), dp(8), dp(22), dp(16))
        }
        dialog.listView?.apply {
            setBackgroundColor(surface)
            dividerHeight = 0
            setPadding(dp(8), dp(5), dp(8), dp(5))
            post {
                for (index in 0 until childCount) {
                    (getChildAt(index) as? TextView)?.apply {
                        setTextColor(text)
                        textSize = 14f
                        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                        setPadding(dp(14), dp(13), dp(14), dp(13))
                    }
                }
            }
        }
        dialog.window?.decorView?.setBackgroundColor(Color.TRANSPARENT)
        listOf(android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE,
            android.app.AlertDialog.BUTTON_NEUTRAL).forEach { which ->
            dialog.getButton(which)?.apply {
                textSize = 13f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                isAllCaps = false
                minHeight = dp(44)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                if (which == android.app.AlertDialog.BUTTON_POSITIVE) {
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(accent)
                        cornerRadius = dp(13).toFloat()
                    }
                } else {
                    setTextColor(text)
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(242, 245, 249))
                        cornerRadius = dp(13).toFloat()
                    }
                }
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

/** Telefonun gerçek manyetik yön sensörünü gösteren sade pusula. */
private class LiveCompassView(context: android.content.Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(205, 216, 229); style = Paint.Style.STROKE; strokeWidth = 1.4f * density
    }
    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(220, 48, 55); style = Paint.Style.FILL
    }
    private val southPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(35, 104, 190); style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(30, 48, 70); textAlign = Paint.Align.CENTER
        textSize = 9f * density; typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
    }
    private var azimuth = 0f

    fun setAzimuth(degrees: Float) {
        azimuth = degrees
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(cx, cy) - 1.5f * density
        canvas.drawCircle(cx, cy, radius, fillPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.save()
        canvas.rotate(-azimuth, cx, cy)
        canvas.drawText("N", cx, cy - radius * .60f, textPaint)
        val needle = Path().apply {
            moveTo(cx, cy - radius * .43f)
            lineTo(cx - radius * .17f, cy + radius * .13f)
            lineTo(cx, cy + radius * .04f)
            lineTo(cx + radius * .17f, cy + radius * .13f)
            close()
        }
        canvas.drawPath(needle, northPaint)
        val tail = Path().apply {
            moveTo(cx, cy + radius * .43f)
            lineTo(cx - radius * .15f, cy - radius * .10f)
            lineTo(cx, cy - radius * .02f)
            lineTo(cx + radius * .15f, cy - radius * .10f)
            close()
        }
        canvas.drawPath(tail, southPaint)
        canvas.drawCircle(cx, cy, 2.2f * density, fillPaint)
        canvas.restore()
    }
}
