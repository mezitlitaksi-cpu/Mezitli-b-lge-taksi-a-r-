package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.media.Ringtone
import android.media.RingtoneManager
import android.speech.tts.TextToSpeech
import android.app.AlertDialog
import android.app.role.RoleManager
import android.os.Bundle
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Path
import android.view.View
import android.widget.FrameLayout
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.ScrollView
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.addTextChangedListener
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import org.json.JSONArray
import org.json.JSONObject

private typealias OsmGeoPoint = GeoPoint
private typealias OsmMapView = MapView
private typealias OsmMarker = Marker

class MainActivity : Activity() {

    // Sürücü ekranındaki farklı kart fonksiyonlarının ortak yarı saydam beyaz renkleri.
    private val cardSurface = Color.argb(226, 255, 255, 255)
    private val cardBorder = Color.argb(185, 255, 255, 255)
    private val cardText = Color.rgb(30, 43, 59)
    private val cardMuted = Color.rgb(91, 107, 125)
    private val cardAccent = Color.rgb(28, 111, 190)

    private lateinit var numara: TextView
    private lateinit var musteri: TextView
    private lateinit var durum: TextView
    private lateinit var musteriAra: Button
    private lateinit var mesajGonder: Button
    private var mapView: OsmMapView? = null
    private var lastUserMapInteractionAtMillis = 0L
    private data class RoadSafetyPoint(val latitude: Double, val longitude: Double, val camera: Boolean)
    private val roadSafetyPoints = mutableListOf<RoadSafetyPoint>()
    private val roadSafetyHandler = Handler(Looper.getMainLooper())
    private var lastRoadSafetyBoundsKey: String? = null
    private var roadSafetyRefreshRunnable: Runnable? = null
    private var liveCompassView: LiveCompassView? = null
    private val compassSensorManager by lazy { getSystemService(android.content.Context.SENSOR_SERVICE) as SensorManager }
    private var driverCompassAzimuth = 0f
    private val compassSensorListener = object : SensorEventListener {
        private val rotationMatrix = FloatArray(9)
        private val screenRotationMatrix = FloatArray(9)
        private val orientation = FloatArray(3)
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return

            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)

            // Pusula yönünü ekranın üst kenarına göre hesapla. Telefon araç içinde
            // yatay/egik monte edildiğinde pitch/roll değişimi heading'i bozmamalı.
            @Suppress("DEPRECATION")
            val displayRotation = windowManager.defaultDisplay.rotation
            val (axisX, axisY) = when (displayRotation) {
                android.view.Surface.ROTATION_90 ->
                    Pair(SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X)
                android.view.Surface.ROTATION_180 ->
                    Pair(SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y)
                android.view.Surface.ROTATION_270 ->
                    Pair(SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X)
                else -> Pair(SensorManager.AXIS_X, SensorManager.AXIS_Y)
            }
            SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, screenRotationMatrix)
            SensorManager.getOrientation(screenRotationMatrix, orientation)

            val rawAzimuth = ((Math.toDegrees(orientation[0].toDouble()).toFloat() % 360f) + 360f) % 360f
            // 0/360 derece geçişinde zıplamayan dairesel yumuşatma.
            val previous = driverCompassAzimuth
            val delta = ((rawAzimuth - previous + 540f) % 360f) - 180f
            val smoothedAzimuth = (previous + delta * 0.22f + 360f) % 360f
            driverCompassAzimuth = smoothedAzimuth
            liveCompassView?.setAzimuth(smoothedAzimuth)
            // Yolculuk sırasında araç çok yavaşken/dururken telefonun yönünü takip et.
            // Hareket halinde kamera yönünü GPS bearing yönetir; böylece pusula-GPS çatışmaz.
            val currentSpeed = lastDriverLocation?.speed ?: 0f
            if (rideFocusModeActive && currentSpeed < 1.2f) {
                mapView?.post {
                    if (rideFocusModeActive && (lastDriverLocation?.speed ?: 0f) < 1.2f) {
                        mapView?.setMapOrientation(-smoothedAzimuth)
                        mapView?.invalidate()
                    }
                }
            } else {
                mapView?.postInvalidate()
            }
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
    private var driverLocationArrowBitmap: Bitmap? = null
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private val driverGpsRecoveryHandler = Handler(Looper.getMainLooper())
    private var driverGpsRecoveryRunnable: Runnable? = null
    private var driverGpsWatchdogRunnable: Runnable? = null
    private var lastDriverLocationReceivedAtMillis = 0L
    private lateinit var firebaseStatus: TextView
    private lateinit var onlineButton: Button
    private var adminBadge: TextView? = null
    private lateinit var ridesContainer: LinearLayout
    private lateinit var activeRideContainer: LinearLayout
    private var lastDriverLocation: Location? = null
    private var smoothedDriverBearing: Float? = null
    // Camera follow is deliberately throttled to avoid restarting animations on every GPS fix.
    private var lastDriverCameraLocation: Location? = null
    private var lastDriverCameraMoveAtMillis = 0L
    // GPS fixes arrive discretely; animate the rendered vehicle/camera between fixes.
    private var renderedDriverLocation: Location? = null
    private var driverMotionAnimator: ValueAnimator? = null
    private var renderedDriverBearing: Float? = null
    private var lastRouteProgressRenderAtMillis = 0L
    // Keep local GPS/arrival checks frequent, but throttle remote location writes.
    private var lastPublicLocationSyncAtMillis = 0L
    private var lastRideLocationSyncAtMillis = 0L
    private var lastRideDistanceSyncAtMillis = 0L
    private var lastRideDistanceFix: Location? = null
    private var rideDistanceTrackingActive = false
    private var driverDocListener: ListenerRegistration? = null
    private var completedRidesSummaryListener: ListenerRegistration? = null
    private val dailySummaryClockHandler = Handler(Looper.getMainLooper())
    private var dailySummaryClockRunnable: Runnable? = null
    private lateinit var completedRideCountValue: TextView
    private lateinit var completedRideFareValue: TextView
    private var pendingRidesListener: ListenerRegistration? = null
    private var pendingRideListeningStartedAtMillis: Long? = null
    private val pendingRideRetryHandler = Handler(Looper.getMainLooper())
    private var pendingRideRetryRunnable: Runnable? = null
    private var pendingRideRetryAttempt = 0
    private var activeRideListener: ListenerRegistration? = null
    private var driverUid: String? = null
    private var driverOnline = false
    private var driverOnlineSinceMillis: Long? = null
    private val onlineToggleTimeoutHandler = Handler(Looper.getMainLooper())
    private var onlineToggleTimeoutRunnable: Runnable? = null
    private var onlineToggleInProgress = false
    private var onlineToggleRequestId = 0
    private var activeRideId: String? = null
    // IncomingRideActivity yolculuğu kabul ettikten sonra MainActivity'ye aktarır.
    private var pendingAcceptedRideId: String? = null
    private var lastRatingPromptRideId: String? = null
    // 100 m eşiğine bir kez girildiğinde ULAŞTI aşamasını bu cihazda sabit tut.
    private var locallyArrivalReadyRideId: String? = null
    // Alış koordinatları aktif yolculuk anlık görüntüsünden bellekte tutulur;
    // her GPS örneğinde Firestore'dan tekrar okunmaz.
    private var cachedPickupRideId: String? = null
    private var cachedPickupLatitude: Double? = null
    private var cachedPickupLongitude: Double? = null
    private var lastCustomerCancellationNotifiedId: String? = null
    private var incomingRideRingtone: Ringtone? = null
    private var incomingRideAudioTrack: AudioTrack? = null
    private var incomingRideFlashAnimator: ValueAnimator? = null
    private var incomingRideFlashView: TextView? = null
    private val alertedRideIds = mutableSetOf<String>()
    private val pendingRideIds = mutableSetOf<String>()
    private var hasLoadedPendingRideSnapshot = false
    private val customerMarkers = mutableMapOf<String, OsmMarker>()
    private var activeDestinationMarker: OsmMarker? = null
    private var activeStop1Marker: OsmMarker? = null
    private var activeStop2Marker: OsmMarker? = null
    private var activeRouteLine: Polyline? = null
    private var activeRouteLineHalo: Polyline? = null
    private val activeRouteArrowMarkers = mutableListOf<OsmMarker>()
    private val activeAlternativeRouteLines = mutableListOf<Polyline>()
    private var navigationTts: TextToSpeech? = null
    private var googleMapsButton: ImageView? = null
    private var navigationVoiceReady = false
    private var navigationVoiceEnabled = true
    private var externalNavigationActive = false
    private var pendingSafetyAnnouncementRideId: String? = null
    private var navigationGuidanceActive = false
    private val navigationInstructions = mutableListOf<NavigationInstruction>()
    private var activeRouteRequestId = 0
    private var activeRoutePoints: List<OsmGeoPoint> = emptyList()
    private var activeNavigationTargetLat: Double? = null
    private var activeNavigationTargetLon: Double? = null
    private var lastOffRouteCheckAtMillis = 0L
    private var lastOffRouteRerouteAtMillis = 0L
    private var lastRerouteOrigin: Location? = null
    // Avoid starting a new OSRM request for every GPS snapshot.
    // During an active trip, redraw when the destination or ride phase changes.
    private var lastActiveRouteKey: String? = null
    private var lastObservedRouteUpdateMillis: Long? = null
    private var lastObservedDestination: String? = null
    private var observedRouteRideId: String? = null
    private var registeredFcmToken: String? = null
    private var presenceRef: DatabaseReference? = null
    private var presenceConnectionRef: DatabaseReference? = null
    private var presenceConnectionListener: ValueEventListener? = null
    private var presenceConnected = false
    private var presenceUid: String? = null
    private var nightMapMode = false
    private var activeCustomerPhone = ""
    private lateinit var activeCallAction: ImageView
    private var activeChatRideId: String? = null
    private var activeChatPeerName: String = "Yolcu"
    private var driverChatUnreadListener: ListenerRegistration? = null
    private var driverChatUnreadRideId: String? = null
    private var driverMessageBadge: TextView? = null
    private var rideFocusModeActive = false
    private var rideActionPanelExpanded = true
    private var lastRenderedRideStatus: String? = null
    private var rideFocusTopBar: View? = null
    private var rideFocusContactActions: View? = null
    private var rideFocusLocateButton: View? = null
    private var rideFocusDockHeader: View? = null
    private var rideFocusDockSubtitle: View? = null
    private var rideFocusSummaryCard: View? = null
    private var rideFocusRequestsCard: View? = null
    private var rideFocusDock: LinearLayout? = null
    private var rideFocusDockScroll: ScrollView? = null
    private var rideFocusBottomBar: View? = null
    private var rideDestinationPanel: LinearLayout? = null
    private var navigationGuidanceBanner: LinearLayout? = null
    private var navigationGuidanceArrow: TextView? = null
    private var navigationGuidanceInstruction: TextView? = null
    private var navigationGuidanceRoad: TextView? = null
    private var navigationGuidanceDistance: TextView? = null
    private var rideDestinationAddress: TextView? = null
    private var rideDestinationSubline: TextView? = null
    private var rideDestinationArrow: TextView? = null
    private var rideDestinationExpanded = false

    private val lacivert = Color.rgb(12, 16, 22)
    private val sari = Color.rgb(246, 190, 79)
    private val mavi = Color.rgb(25, 118, 255)
    private val yesil = Color.rgb(0, 190, 90)
    private val kirmizi = Color.rgb(235, 35, 45)

    private data class NavigationInstruction(
        val latitude: Double,
        val longitude: Double,
        val text: String,
        val roadName: String = "",
        val maneuverType: String = "",
        val modifier: String = "",
        var announced200m: Boolean = false,
        var announced100m: Boolean = false,
        var announcedTurn: Boolean = false
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingAcceptedRideId = intent.getStringExtra(IncomingRideActivity.EXTRA_ACCEPTED_RIDE_ID)
        navigationVoiceEnabled = getSharedPreferences("navigation_voice", MODE_PRIVATE).getBoolean("enabled", true)
        navigationTts = TextToSpeech(this) { status ->
            val selectedLanguage = getSharedPreferences("app_language", MODE_PRIVATE).getString("code", "tr") ?: "tr"
            val ttsLocale = when (selectedLanguage) {
                "en" -> Locale("en", "US")
                "ar" -> Locale("ar")
                "ru" -> Locale("ru", "RU")
                "de" -> Locale("de", "DE")
                else -> Locale("tr", "TR")
            }
            navigationVoiceReady = status == TextToSpeech.SUCCESS &&
                (navigationTts?.setLanguage(ttsLocale) ?: TextToSpeech.LANG_MISSING_DATA) >= TextToSpeech.LANG_AVAILABLE
            if (navigationVoiceReady) {
                navigationTts?.let { tts ->
                    // Prefer an explicitly identified male voice when the installed Turkish voice pack offers one.
                    val maleVoice = tts.voices
                        ?.filter { it.locale.language == ttsLocale.language }
                        ?.filter {
                            val voiceName = it.name.lowercase(Locale.ROOT)
                            voiceName.contains("male") || voiceName.contains("erkek") ||
                                voiceName.contains("masculine")
                        }
                        ?.maxByOrNull { it.quality }
                    if (maleVoice != null) tts.voice = maleVoice
                    tts.setSpeechRate(0.90f)
                    tts.setPitch(0.86f)
                }
                if (pendingSafetyAnnouncementRideId != null && !externalNavigationActive) {
                    val rideId = pendingSafetyAnnouncementRideId!!
                    val result = navigationTts?.speak(
                        "Can güvenliğiniz için lütfen emniyet kemerinizi takınız.",
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "ride_safety_" + rideId
                    ) ?: TextToSpeech.ERROR
                    if (result == TextToSpeech.SUCCESS) {
                        getSharedPreferences("navigation_voice", MODE_PRIVATE)
                            .edit().putBoolean("safety_announced_v2_$rideId", true).apply()
                        pendingSafetyAnnouncementRideId = null
                    }
                }
            }
        }
        ensureRideNotificationChannel()
        CallHistory.initialize(this)

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
            TextView(this).apply {
                text = value
                textSize = maxOf(size, 13f)
                setTextColor(color)
                typeface = if (bold) {
                    Typeface.create("sans-serif", Typeface.BOLD)
                } else {
                    Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }
            }
        fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

        val accent = Color.rgb(246, 190, 79)
        val ink = Color.WHITE
        val secondary = Color.rgb(220, 232, 247)
        val white = Color.WHITE
        val pale = Color.rgb(43, 57, 75)
        val surface = Color.rgb(16, 27, 43)
        val field = Color.rgb(31, 48, 70)
        // Ana ekran kartları için ortak, yarı saydam beyaz yüzey.
        val cardSurface = Color.argb(226, 255, 255, 255)
        val cardBorder = Color.argb(185, 255, 255, 255)
        val cardText = Color.rgb(30, 43, 59)
        val cardMuted = Color.rgb(91, 107, 125)
        val cardAccent = Color.rgb(28, 111, 190)
        val mapBackdrop = Color.rgb(8, 15, 28)
        window.statusBarColor = surface
        window.navigationBarColor = surface
        window.decorView.systemUiVisibility = 0

        val currentLanguage = getSharedPreferences("app_language", MODE_PRIVATE).getString("code", "tr") ?: "tr"
        val root = FrameLayout(this).apply {
            setBackgroundColor(mapBackdrop)
            layoutDirection = if (currentLanguage == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        val mapThemePrefs = getSharedPreferences("map_theme", MODE_PRIVATE)
        // Keep the road map in its clear, readable day style. The previous full-screen
        // dark overlay reduced contrast and made streets/labels difficult to distinguish.
        nightMapMode = false
        mapThemePrefs.edit().putBoolean("night", false).putBoolean("mersigo_dark_map_v1", true).apply()

        // MapLibre renders the OpenFreeMap vector style; no OSM raster tile requests are made.
        mapView = OsmMapView(this).apply {
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(17.5)
            controller.setCenter(OsmGeoPoint(36.745, 34.535))
        }
        mapView?.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_DOWN ||
                event.action == android.view.MotionEvent.ACTION_MOVE) {
                lastUserMapInteractionAtMillis = System.currentTimeMillis()
            }
            false
        }
        applyMapTheme()
        val driverLocationArrow = createBlueDirectionArrow()
        driverLocationArrowBitmap = driverLocationArrow
        // GPS konumu LocationManager ile izlenir. Haritanin yerlesik konum katmani
        // kapali tutulur; boylece ikinci/kirmizi konum simgesi cizilmez.
        // No full-screen tint: preserve the original tile colours and road-label contrast.
        // Sürücü oku gerçek GPS koordinatına çizilir; harita elle kaydırılsa da
        // ok haritanın ortasında yapay biçimde kalmaz. Harita kuzey-yukarıdır,
        // bu nedenle okun ucu daima ekranın üstünü (kuzeyi) gösterir.
        mapView?.overlays?.add(object : Overlay() {
            private val safetyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            private val safetyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = dp(10).toFloat()
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            private val safetyPoint = Point()
            override fun draw(canvas: Canvas, map: OsmMapView, shadow: Boolean) {
                if (shadow || map.zoomLevelDouble < 14.0) return
                val snapshot = synchronized(roadSafetyPoints) { roadSafetyPoints.toList() }
                snapshot.forEach { item ->
                    map.projection.toPixels(OsmGeoPoint(item.latitude, item.longitude), safetyPoint)
                    if (safetyPoint.x < -30 || safetyPoint.y < -30 ||
                        safetyPoint.x > map.width + 30 || safetyPoint.y > map.height + 30) return@forEach
                    val cx = safetyPoint.x.toFloat()
                    val cy = safetyPoint.y.toFloat()
                    if (item.camera) {
                        safetyPaint.color = Color.rgb(30, 116, 220)
                        canvas.drawCircle(cx, cy, dp(11).toFloat(), safetyPaint)
                        safetyPaint.color = Color.WHITE
                        safetyPaint.style = Paint.Style.STROKE
                        safetyPaint.strokeWidth = (1.8f * density)
                        canvas.drawRoundRect(cx-dp(6), cy-dp(4), cx+dp(5), cy+dp(4), dp(2).toFloat(), dp(2).toFloat(), safetyPaint)
                        canvas.drawCircle(cx+dp(5), cy-dp(3), dp(2).toFloat(), safetyPaint)
                        safetyPaint.style = Paint.Style.FILL
                        canvas.drawCircle(cx, cy, (1.8f * density), safetyPaint)
                    } else {
                        safetyPaint.color = Color.WHITE
                        canvas.drawRoundRect(cx-dp(5), cy-dp(12), cx+dp(5), cy+dp(12), dp(3).toFloat(), dp(3).toFloat(), safetyPaint)
                        safetyPaint.color = Color.rgb(40, 45, 54)
                        canvas.drawRoundRect(cx-dp(4), cy-dp(11), cx+dp(4), cy+dp(11), dp(2).toFloat(), dp(2).toFloat(), safetyPaint)
                        safetyPaint.color = Color.RED
                        canvas.drawCircle(cx, cy-dp(6), (2.4f * density), safetyPaint)
                        safetyPaint.color = Color.YELLOW
                        canvas.drawCircle(cx, cy, (2.4f * density), safetyPaint)
                        safetyPaint.color = Color.GREEN
                        canvas.drawCircle(cx, cy+dp(6), (2.4f * density), safetyPaint)
                    }
                }
            }
        })
        mapView?.overlays?.add(object : Overlay() {
            private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            private val screenPoint = Point()

            override fun draw(canvas: Canvas, map: OsmMapView, shadow: Boolean) {
                if (shadow) return
                val arrow = driverLocationArrowBitmap ?: return
                val location = lastDriverLocation ?: return
                val geoPoint = OsmGeoPoint(location.latitude, location.longitude)
                map.projection.toPixels(geoPoint, screenPoint)
                val left = screenPoint.x - arrow.width / 2f
                val top = screenPoint.y - arrow.height / 2f
                // Sürüşte harita araç yönüne döner; araç oku sabit olarak ekranın üstünü gösterir.
                // Sürüş dışında kuzey-yukarı haritada ok telefonun gerçek pusulasını izler.
                val arrowRotation = if (rideFocusModeActive) 0f else driverCompassAzimuth
                canvas.save()
                canvas.rotate(arrowRotation, screenPoint.x.toFloat(), screenPoint.y.toFloat())
                canvas.drawBitmap(arrow, left, top, arrowPaint)
                canvas.restore()
            }
        })
        mapView?.overlays?.add(CopyrightOverlay(this).apply {
            setCopyrightNotice("© OpenStreetMap contributors")
            setTextColor(Color.DKGRAY)
            setAlignBottom(true)
            setAlignRight(false)
        })
        root.addView(mapView!!, FrameLayout.LayoutParams(-1, -1))
        refreshRoadSafetyPoints()
        roadSafetyRefreshRunnable = object : Runnable {
            override fun run() {
                refreshRoadSafetyPoints()
                roadSafetyHandler.postDelayed(this, 180_000L)
            }
        }.also { roadSafetyHandler.postDelayed(it, 180_000L) }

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
                    val currentZoom = mapView?.zoomLevelDouble ?: 16.5
                    val targetZoom = (currentZoom + if (zoomIn) 1.0 else -1.0).coerceIn(2.0, 20.0)
                    mapView?.controller?.setZoom(targetZoom)
                    mapView?.invalidate()
                }
            }
        mapZoomControls.addView(createMapZoomButton("+", "Haritayı yakınlaştır", true),
            LinearLayout.LayoutParams(dp(48), dp(48)))
        val zoomDivider = View(this).apply { setBackgroundColor(Color.argb(110, 35, 55, 78)) }
        mapZoomControls.addView(zoomDivider, LinearLayout.LayoutParams(dp(34), dp(1)))
        mapZoomControls.addView(createMapZoomButton("−", "Haritayı uzaklaştır", false),
            LinearLayout.LayoutParams(dp(48), dp(48)))
        mapZoomControls.translationY = dp(36).toFloat()
        root.addView(mapZoomControls, FrameLayout.LayoutParams(dp(48), dp(98), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            setMargins(0, 0, dp(12), dp(12))
        })

        // Haritayı geniş bırak: sol üstte menü, üst orta noktada çevrimiçi durumu.
        val topBar = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        val driverMenuButton = Button(this).apply {
            text = "☰"
            textSize = 23f
            minHeight = 0
            minWidth = 0
            setPadding(0, 0, 0, 0)
            isAllCaps = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(accent)
            background = GradientDrawable().apply {
                setColor(Color.rgb(16, 27, 43))
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), Color.rgb(78, 105, 140))
            }
            elevation = dp(9).toFloat()
            contentDescription = "Sürücü menüsü"
            setOnClickListener { showDriverMenu() }
        }
        topBar.addView(driverMenuButton, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.LEFT))
        rideFocusTopBar = topBar
        root.addView(topBar, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.TOP or Gravity.LEFT).apply {
            setMargins(dp(10), dp(10), 0, 0)
        })
        onlineButton = Button(this).apply {
            text = ""
            textSize = 1f
            minHeight = 0
            minWidth = 0
            setPadding(0, 0, 0, 0)
            isAllCaps = false
            // Profil belgesi geç yüklenirse düğme sonsuza kadar kilitli kalmasın.
            // Yetki kontrolünü Firestore kuralları yine sunucu tarafında yapar.
            isEnabled = true
            isClickable = true
            isFocusable = true
            background = onlineStatusBackground(kirmizi)
            elevation = dp(9).toFloat()
            contentDescription = "Çevrimdışı. Durumu değiştirmek için dokun."
            setOnClickListener { toggleDriverOnline() }
        }
        root.addView(onlineButton, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(13)
        })

        // Sağ üstteki çift pusula görünümünü önlemek için özel beyaz pusula kaldırıldı.
        // Haritanın kendi siyah pusula göstergesi korunur.
        liveCompassView = null
        val driverMessageFrame = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        val driverMessageButton = ImageView(this).apply {
            setImageResource(android.R.drawable.sym_action_chat)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.rgb(25, 118, 255))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Yolcuya mesaj gönder"
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(225, 231, 238))
            }
            elevation = dp(9).toFloat()
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val rideId = activeChatRideId
                if (rideId.isNullOrBlank()) {
                    Toast.makeText(this@MainActivity, "Mesajlaşma, yolcu çağrısı kabul edildikten sonra açılır.", Toast.LENGTH_SHORT).show()
                } else {
                    getSharedPreferences("mersigo_chat_reads", MODE_PRIVATE).edit()
                        .putLong("last_read_$rideId", System.currentTimeMillis()).apply()
                    updateDriverMessageBadge(0)
                    startActivity(Intent(this@MainActivity, RideChatActivity::class.java).apply {
                        putExtra(RideChatActivity.EXTRA_RIDE_ID, rideId)
                        putExtra(RideChatActivity.EXTRA_ROLE, "driver")
                        putExtra(RideChatActivity.EXTRA_PEER_NAME, activeChatPeerName)
                    })
                }
            }
        }
        driverMessageFrame.addView(driverMessageButton, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
        driverMessageBadge = TextView(this).apply {
            text = ""
            textSize = 10f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(220, 38, 52))
                setStroke(dp(1), Color.WHITE)
            }
            visibility = View.GONE
            elevation = dp(12).toFloat()
        }
        driverMessageFrame.addView(driverMessageBadge, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(-3)
            topMargin = dp(-3)
        })
        root.addView(driverMessageFrame, FrameLayout.LayoutParams(dp(58), dp(58), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(90), dp(9), 0)
        })

        // Yolculuk sırasında haritayı kapatmayan, dokununca aşağı doğru genişleyen varış kartı.
        val destinationPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(cardSurface)
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), cardBorder)
            }
            elevation = dp(10).toFloat()
            visibility = View.GONE
            isClickable = true
            contentDescription = "Varış adresini aç veya daralt"
        }
        val destinationTextColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        destinationTextColumn.addView(text("VARIŞ NOKTASI", 9f, cardMuted, true).apply {
            letterSpacing = 0.10f
        })
        rideDestinationAddress = text("Varış adresi bekleniyor", 14f, cardText, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        destinationTextColumn.addView(rideDestinationAddress, LinearLayout.LayoutParams(-1, -2))
        rideDestinationSubline = text("", 11f, cardMuted).apply {
            maxLines = 2
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        destinationTextColumn.addView(rideDestinationSubline, LinearLayout.LayoutParams(-1, -2))
        destinationPanel.addView(destinationTextColumn, LinearLayout.LayoutParams(0, -2, 1f))
        rideDestinationArrow = text("⌄", 22f, cardAccent, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(2), 0)
        }
        destinationPanel.addView(rideDestinationArrow, LinearLayout.LayoutParams(dp(30), dp(38)))
        destinationPanel.setOnClickListener {
            rideDestinationExpanded = !rideDestinationExpanded
            rideDestinationAddress?.maxLines = if (rideDestinationExpanded) 3 else 1
            rideDestinationSubline?.visibility = if (rideDestinationExpanded) View.VISIBLE else View.GONE
            rideDestinationArrow?.text = if (rideDestinationExpanded) "⌃" else "⌄"
            val startHeight = destinationPanel.layoutParams.height
            val targetHeight = dp(if (rideDestinationExpanded) 112 else 64)
            ValueAnimator.ofInt(startHeight, targetHeight).apply {
                duration = 220L
                addUpdateListener { animator ->
                    destinationPanel.layoutParams = destinationPanel.layoutParams.apply {
                        height = animator.animatedValue as Int
                    }
                }
                start()
            }
        }
        rideDestinationPanel = destinationPanel
        root.addView(destinationPanel, FrameLayout.LayoutParams(-1, dp(64), Gravity.TOP).apply {
            setMargins(dp(12), dp(12), dp(12), 0)
        })

        // Compact turn-by-turn banner replaces the old top cards while a ride is in progress.
        val guidanceBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(9), dp(14), dp(9))
            background = GradientDrawable().apply {
                setColor(cardSurface)
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), cardBorder)
            }
            elevation = dp(12).toFloat()
            visibility = View.GONE
        }
        navigationGuidanceArrow = text("↑", 34f, Color.rgb(25, 65, 105), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, dp(12), 0)
            minWidth = dp(44)
        }
        guidanceBanner.addView(navigationGuidanceArrow, LinearLayout.LayoutParams(dp(48), dp(54)))
        val guidanceTextColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        navigationGuidanceInstruction = text("DÜZ DEVAM EDİN", 14f, Color.rgb(22, 42, 62), true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        guidanceTextColumn.addView(navigationGuidanceInstruction)
        navigationGuidanceRoad = text("Yol bilgisi bekleniyor", 11f, Color.rgb(65, 86, 108)).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        guidanceTextColumn.addView(navigationGuidanceRoad)
        guidanceBanner.addView(guidanceTextColumn, LinearLayout.LayoutParams(0, -2, 1f))
        navigationGuidanceDistance = text("-- m", 16f, Color.rgb(22, 91, 155), true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(8), 0, 0, 0)
        }
        guidanceBanner.addView(navigationGuidanceDistance)
        navigationGuidanceBanner = guidanceBanner
        root.addView(guidanceBanner, FrameLayout.LayoutParams(-1, dp(76), Gravity.TOP).apply {
            // Üst yön kartını sağdan ve soldan biraz daralt.
            setMargins(dp(42), dp(12), dp(42), 0)
        })

        incomingRideFlashView = TextView(this).apply {
            text = "●  YENİ YOLCU ÇAĞRISI  ●"
            textSize = 18f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = rounded(Color.rgb(190, 25, 35), 18)
            elevation = dp(14).toFloat()
            visibility = View.GONE
        }
        root.addView(incomingRideFlashView, FrameLayout.LayoutParams(-1, dp(70), Gravity.TOP).apply {
            setMargins(dp(14), dp(135), dp(14), 0)
        })

        val contactActions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = rounded(cardSurface, 16)
            elevation = dp(8).toFloat()
            visibility = View.GONE
        }
        activeCallAction = ImageView(this).apply {
            setImageResource(android.R.drawable.sym_action_call)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(35, 125, 235))
            }
            elevation = dp(4).toFloat()
            contentDescription = "Müşteriyi ara"
            setOnClickListener {
                if (activeCustomerPhone.isNotBlank()) {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", activeCustomerPhone, null)))
                }
            }
        }
        contactActions.addView(activeCallAction, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            bottomMargin = dp(7)
        })
        val activeChatAction = ImageView(this).apply {
            setImageResource(R.drawable.ic_driver_message)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(11), dp(11), dp(11), dp(11))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(20, 39, 62))
                setStroke(dp(1), Color.rgb(93, 126, 164))
            }
            elevation = dp(5).toFloat()
            contentDescription = "Yolcuya mesaj gönder"
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val rideId = activeChatRideId ?: return@setOnClickListener
                startActivity(Intent(this@MainActivity, RideChatActivity::class.java).apply {
                    putExtra(RideChatActivity.EXTRA_RIDE_ID, rideId)
                    putExtra(RideChatActivity.EXTRA_ROLE, "driver")
                    putExtra(RideChatActivity.EXTRA_PEER_NAME, activeChatPeerName)
                })
            }
        }
        // Mesajlaşma kısayolu haritanın sağ üstüne taşındı; burada yalnızca arama ve harita bağlantısı kalır.
        rideFocusContactActions = contactActions
        root.addView(contactActions, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(190), dp(14), 0)
        })

        firebaseStatus = text("Güvenli bağlantı hazırlanıyor...", 10f, cardText, true).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(cardSurface, 13)
            elevation = dp(4).toFloat()
        }
        root.addView(firebaseStatus, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(108)
        })

        val locate = TextView(this).apply {
            text = "⌖"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(ink)
            background = rounded(surface, 17)
            elevation = dp(7).toFloat()
            setOnClickListener { centerOnDriverLocation() }
            contentDescription = "Konumuma git"
        }
        rideFocusLocateButton = locate
        root.addView(locate, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, dp(16), dp(390))
        })

        // Google Haritalar logosu, mesaj düğmesinin hemen altında gösterilir.
        googleMapsButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_google_maps)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(dp(1), Color.rgb(218, 225, 234))
            }
            elevation = dp(5).toFloat()
            contentDescription = "Google Haritalar'da aç"
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            setOnClickListener {
                val lat = activeNavigationTargetLat
                val lon = activeNavigationTargetLon
                if (lat != null && lon != null) {
                    openGoogleMapsNavigation(lat, lon)
                } else {
                    Toast.makeText(this@MainActivity, "Önce yolculuk güzergâhı hazırlanmalı.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        contactActions.addView(googleMapsButton, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            topMargin = dp(7)
        })

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(13), dp(17), dp(15))
            background = GradientDrawable().apply {
                setColor(cardSurface)
                cornerRadii = floatArrayOf(dp(25).toFloat(), dp(25).toFloat(), dp(25).toFloat(),
                    dp(25).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), cardBorder)
            }
            elevation = dp(18).toFloat()
        }
        val dockHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val handle = View(this).apply { background = rounded(Color.rgb(75, 91, 112), 4) }
        dockHeader.addView(handle, LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            rightMargin = dp(10)
        })
        dockHeader.addView(text("Yolculuk talepleri", 19f, cardText, true), LinearLayout.LayoutParams(0, -2, 1f))
        dockHeader.addView(text("CANLI", 9f, accent, true).apply {
            setPadding(dp(9), dp(6), dp(9), dp(6))
            background = rounded(Color.rgb(235, 241, 247), 10)
        })
        dock.addView(dockHeader)
        val dockSubtitle = text("Yeni işleri buradan kabul et, aktif yolculuğunu yönet.", 11f, cardMuted).apply {
            setPadding(0, dp(5), 0, dp(10))
        }
        dock.addView(dockSubtitle)
        rideFocusDockHeader = dockHeader
        rideFocusDockSubtitle = dockSubtitle
        rideFocusDock = dock

        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(11))
            background = rounded(cardSurface, 15)
        }
        val countColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        countColumn.addView(text("TAMAMLANAN YOLCULUK", 9f, cardMuted, true))
        completedRideCountValue = text("0", 22f, cardText, true)
        countColumn.addView(completedRideCountValue)
        summaryCard.addView(countColumn, LinearLayout.LayoutParams(0, -2, 1f))
        val fareColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        fareColumn.addView(text("TOPLAM KAZANÇ", 9f, cardMuted, true))
        completedRideFareValue = text("0 TL", 22f, yesil, true)
        fareColumn.addView(completedRideFareValue)
        summaryCard.addView(fareColumn, LinearLayout.LayoutParams(0, -2, 1f))
        rideFocusSummaryCard = summaryCard
        dock.addView(summaryCard, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(9)
        })
        summaryCard.isClickable = true
        summaryCard.isFocusable = true
        summaryCard.contentDescription = "Günlük kazanç arşivini aç"
        summaryCard.setOnClickListener {
            driverUid?.let { uid -> showDailyEarningsHistory(uid) }
                ?: Toast.makeText(this, "Sürücü hesabı henüz yüklenmedi.", Toast.LENGTH_SHORT).show()
        }

        val requestsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(10))
            background = rounded(cardSurface, 16)
        }
        requestsCard.addView(text("YAKINDAKİ ÇAĞRILAR", 9f, cardMuted, true))
        ridesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(7), 0, 0)
        }
        requestsCard.addView(ridesContainer)
        rideFocusRequestsCard = requestsCard
        dock.addView(requestsCard, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(9)
        })

        activeRideContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(10))
            background = GradientDrawable().apply {
                setColor(cardSurface)
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), cardBorder)
            }
            visibility = View.GONE
        }
        dock.addView(activeRideContainer, LinearLayout.LayoutParams(-1, -2))

        numara = text("", 1f, ink)
        musteri = text("", 1f, ink)
        durum = text("", 1f, ink)
        musteriAra = Button(this)
        mesajGonder = Button(this)
        numara.visibility = View.GONE
        musteri.visibility = View.GONE
        durum.visibility = View.GONE
        musteriAra.visibility = View.GONE
        mesajGonder.visibility = View.GONE

        val dockScroll = ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(dock)
            setBackgroundColor(Color.TRANSPARENT)
        }
        val dockLayoutParams = FrameLayout.LayoutParams(-1, dp(270), Gravity.BOTTOM).apply {
            bottomMargin = dp(84)
        }
        rideFocusDockScroll = dockScroll
        root.addView(dockScroll, dockLayoutParams)

        // Paneli başlık tutamacından aşağı/yukarı kaydırarak gizle veya aç.
        var dockTouchStartY = 0f
        dockHeader.contentDescription = "Paneli aşağı kaydırarak gizle, yukarı kaydırarak aç"
        dockHeader.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dockTouchStartY = event.rawY
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val deltaY = event.rawY - dockTouchStartY
                    if (deltaY > dp(35)) setRideActionPanelExpanded(false)
                    else if (deltaY < -dp(35)) setRideActionPanelExpanded(true)
                    else if (kotlin.math.abs(deltaY) < dp(8)) setRideActionPanelExpanded(!rideActionPanelExpanded)
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dockTouchStartY = event.rawY
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val deltaY = event.rawY - dockTouchStartY
                    if (deltaY > dp(20)) setRideActionPanelExpanded(false)
                    else if (deltaY < -dp(20)) setRideActionPanelExpanded(true)
                    else setRideActionPanelExpanded(!rideActionPanelExpanded)
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
        val driverBottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(6), dp(7), dp(6))
            background = GradientDrawable().apply {
                setColor(cardSurface)
                cornerRadii = floatArrayOf(dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), cardBorder)
            }
            elevation = dp(18).toFloat()
        }
        val driverTabCells = ArrayList<LinearLayout>()
        val driverTabTitles = listOf("Ana Sayfa", "Kazanç", "Favoriler", "Hesap", "Yolculuk")
        val driverTabSymbols = listOf("⌂", "₺", "♡", "●", "▣")
        fun openDriverTab(index: Int) {
            driverTabCells.forEachIndexed { i, cell ->
                val selected = i == index
                cell.background = rounded(if (selected) Color.argb(38, 28, 111, 190) else Color.TRANSPARENT, 11)
                (cell.getChildAt(0) as TextView).setTextColor(if (selected) cardAccent else cardText)
                (cell.getChildAt(1) as TextView).setTextColor(if (selected) cardAccent else cardText)
            }
            when (index) {
                0 -> {
                    dockScroll.layoutParams = dockScroll.layoutParams.apply { height = dp(270) }
                    dockScroll.smoothScrollTo(0, 0)
                    firebaseStatus.text = "Ana sayfa • Yeni müşteri çağrıları"
                }
                1 -> driverUid?.let { showDailyEarningsHistory(it) }
                2 -> {
                    val prefs = getSharedPreferences("vertigo_favorite_locations", MODE_PRIVATE)
                    val saved = prefs.getStringSet("locations", emptySet())?.toList().orEmpty()
                    val builder = AlertDialog.Builder(this).setTitle("Favori konumlar")
                    if (saved.isEmpty()) {
                        builder.setMessage("Henüz favori konum kaydedilmedi.")
                    } else {
                        builder.setItems(saved.toTypedArray()) { _, which ->
                            val parts = saved[which].split(",")
                            val lat = parts.getOrNull(0)?.toDoubleOrNull()
                            val lon = parts.getOrNull(1)?.toDoubleOrNull()
                            if (lat != null && lon != null) mapView?.controller?.animateTo(OsmGeoPoint(lat, lon))
                        }
                    }
                    builder.setPositiveButton("HARİTA MERKEZİNİ KAYDET") { _, _ ->
                        val center = mapView?.mapCenter
                        if (center != null) {
                            val next = prefs.getStringSet("locations", emptySet())?.toMutableSet() ?: mutableSetOf()
                            next.add(String.format(Locale.US, "%.6f,%.6f", center.latitude, center.longitude))
                            prefs.edit().putStringSet("locations", next).apply()
                            Toast.makeText(this, "Harita konumu favorilere eklendi.", Toast.LENGTH_SHORT).show()
                        }
                    }.setNegativeButton("KAPAT", null).show().also { stylePremiumDialog(it) }
                }
                3 -> {
                    val uid = driverUid
                    if (uid == null) {
                        AlertDialog.Builder(this).setTitle("Hesap bilgilerim")
                            .setMessage("Sürücü hesabı henüz yüklenmedi.")
                            .setPositiveButton("KAPAT", null).show().also { stylePremiumDialog(it) }
                    } else {
                        FirebaseFirestore.getInstance().collection("drivers").document(uid).get()
                            .addOnSuccessListener { profile ->
                                val name = profile.getString("displayName") ?: "Belirtilmedi"
                                val email = profile.getString("email") ?: FirebaseAuth.getInstance().currentUser?.email ?: "Belirtilmedi"
                                val plate = profile.getString("plateNumber") ?: profile.getString("plate") ?: "Belirtilmedi"
                                val approval = profile.getString("approvalStatus") ?: "Belirtilmedi"
                                AlertDialog.Builder(this)
                                    .setTitle("Hesap bilgilerim")
                                    .setMessage("Ad soyad: $name\nE-posta: $email\nPlaka: $plate\nOnay durumu: $approval")
                                    .setPositiveButton("KAPAT", null).show().also { stylePremiumDialog(it) }
                            }
                            .addOnFailureListener { error ->
                                firebaseStatus.text = "Hesap bilgileri alınamadı: ${error.localizedMessage}"
                            }
                    }
                }
                4 -> {
                    if (activeRideId != null) {
                        dockScroll.layoutParams = dockScroll.layoutParams.apply { height = dp(270) }
                        dockScroll.post { dockScroll.smoothScrollTo(0, activeRideContainer.top) }
                        firebaseStatus.text = "Aktif yolculuk bilgileri açıldı."
                    } else {
                        AlertDialog.Builder(this).setTitle("Yolculuk")
                            .setMessage("Şu anda aktif yolculuğun yok. Yeni müşteri çağrıları ana sayfadaki panelde görünür.")
                            .setPositiveButton("TAMAM", null).show().also { stylePremiumDialog(it) }
                    }
                }
            }
        }
        driverTabTitles.forEachIndexed { index, title ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(3), dp(2), dp(3))
                isClickable = true
                isFocusable = true
            }
            cell.addView(TextView(this).apply {
                text = driverTabSymbols[index]
                textSize = 25f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setTextColor(if (index == 0) cardAccent else cardMuted)
            }, LinearLayout.LayoutParams(-1, dp(35)))
            cell.addView(TextView(this).apply {
                text = title
                textSize = 11f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
                setTextColor(if (index == 0) cardAccent else cardText)
            }, LinearLayout.LayoutParams(-1, dp(25)))
            cell.setOnClickListener { openDriverTab(index) }
            driverTabCells.add(cell)
            driverBottomBar.addView(cell, LinearLayout.LayoutParams(0, -1, 1f))
        }
        rideFocusBottomBar = driverBottomBar
        root.addView(driverBottomBar, FrameLayout.LayoutParams(-1, dp(84), Gravity.BOTTOM))
        setContentView(root)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            AlertDialog.Builder(this)
                .setTitle("Sürücü baloncuğu")
                .setMessage("Sürücü uygulamasını diğer uygulamaların üzerinde küçük bir baloncuk olarak göstermek için izin verin.")
                .setNegativeButton("ŞİMDİ DEĞİL", null)
                .setPositiveButton("İZİN VER") { _, _ ->
                    try {
                        startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)), 704)
                    } catch (_: Exception) { }
                }
                .show()
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            startFloatingBubbleService()
        }

        startFirebaseDriver()
        ensureLocationPermission()
        CallState.onChanged = { runOnUiThread { ekraniGuncelle() } }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_CONTACTS), 405)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 303)
        }
        ekraniGuncelle()
    }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(IncomingRideActivity.EXTRA_ACCEPTED_RIDE_ID)?.let { rideId ->
            pendingAcceptedRideId = rideId
            loadAcceptedRideFromNotification()
        }
    }

    private fun loadAcceptedRideFromNotification() {
        val rideId = pendingAcceptedRideId ?: return
        val uid = driverUid ?: return
        if (!::activeRideContainer.isInitialized || !::firebaseStatus.isInitialized) return
        pendingAcceptedRideId = null
        val rideRef = FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
        rideRef.get()
            .addOnSuccessListener { ride ->
                val status = ride.getString("status")
                if (!ride.exists() || ride.getString("driverId") != uid ||
                    status !in listOf("accepted", "arrived", "inProgress")) {
                    firebaseStatus.text = "Kabul edilen yolculuk artık aktif değil. Yeni çağrıları ana ekrandan takip edebilirsin."
                    return@addOnSuccessListener
                }
                activeRideId = rideId
                saveActiveDriverRide(rideId)
                observeActiveRide(rideRef)
                startDriverLocationUpdates()
                firebaseStatus.text = when (status) {
                    "arrived" -> "Aktif yolculuk açıldı. Yolculuğu başlat düğmesi hazır."
                    "inProgress" -> "Devam eden yolculuk açıldı."
                    else -> "Yolculuk kabul edildi. Alış konumuna git adımı açıldı."
                }
                rideFocusDockScroll?.post { rideFocusDockScroll?.fullScroll(View.FOCUS_DOWN) }
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Kabul edilen yolculuk yüklenemedi: ${error.localizedMessage}"
            }
    }

    private fun saveActiveDriverRide(rideId: String) {
        getSharedPreferences("driver_active_ride", MODE_PRIVATE)
            .edit()
            .putString("ride_id", rideId)
            .apply()
    }

    private fun clearSavedActiveDriverRide(rideId: String? = null) {
        val preferences = getSharedPreferences("driver_active_ride", MODE_PRIVATE)
        val savedRideId = preferences.getString("ride_id", null)
        if (rideId == null || savedRideId == rideId) {
            preferences.edit().remove("ride_id").apply()
        }
    }

    private fun restoreActiveDriverRide() {
        val uid = driverUid ?: return
        val savedRideId = getSharedPreferences("driver_active_ride", MODE_PRIVATE)
            .getString("ride_id", null) ?: return
        val rideRef = FirebaseFirestore.getInstance()
            .collection("rideRequests").document(savedRideId)
        rideRef.get()
            .addOnSuccessListener { ride ->
                val status = ride.getString("status")
                if (!ride.exists() ||
                    ride.getString("driverId") != uid ||
                    status !in listOf("accepted", "arrived", "inProgress")) {
                    clearSavedActiveDriverRide(savedRideId)
                    return@addOnSuccessListener
                }
                activeRideId = savedRideId
                observeActiveRide(rideRef)
                if (hasLocationPermission()) startDriverLocationUpdates()
                firebaseStatus.text = when (status) {
                    "arrived" -> "Aktif yolculuk geri yüklendi. Yolculuğu başlatabilirsin."
                    "inProgress" -> "Devam eden yolculuk geri yüklendi."
                    else -> "Kabul edilen yolculuk geri yüklendi. Alış konumuna git adımı hazır."
                }
                rideFocusDockScroll?.post { rideFocusDockScroll?.fullScroll(View.FOCUS_DOWN) }
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Aktif yolculuk yeniden yüklenemedi: ${error.localizedMessage}"
            }
    }

    private fun languageText(tr: String, en: String, ar: String, ru: String, de: String): String {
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
        AlertDialog.Builder(this)
            .setTitle("Dil / Language / اللغة / Язык / Sprache")
            .setSingleChoiceItems(names, selected) { dialog, which ->
                getSharedPreferences("app_language", MODE_PRIVATE).edit().putString("code", codes[which]).apply()
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("İptal", null)
            .show().also { stylePremiumDialog(it) }
    }

    private fun showDriverKvkkInfo() {
        val body = """
            VERİ SORUMLUSU
            Ümit Erbuğa (gerçek kişi)
            Hizmet: MERSİGO Sürücü

            1. İŞLENEBİLEN KİŞİSEL VERİLER
            Sürücü hesabı ve profil bilgileri, ad soyad, e-posta ve telefon bilgileri, sürücü tarafından sağlanan araç ve plaka bilgileri, hesap/onay ve çevrim içi durumu, konum ve konum güncelleme bilgileri, kabul edilen yolculukların bilgileri, ücret ve kazanç kayıtları, yolcuyla uygulama içi mesajlar ve uygulamanın çalışması için gerekli teknik kayıtlar işlenebilir.

            2. İŞLEME AMAÇLARI VE HUKUKİ SEBEPLER
            Veriler; sürücü hesabının oluşturulması ve yönetilmesi, başvurunun ve hesap onayının yürütülmesi, çevrim içi sürücünün gösterilmesi, uygun yolcu çağrılarının iletilmesi, yolculuk ve ücret bilgilerinin yönetilmesi, uygulama içi iletişim, güvenlik ve hukuki yükümlülüklerin yerine getirilmesi amaçlarıyla; KVKK'nın 5. maddesinde belirtilen uygulanabilir hukuki sebeplere dayanılarak işlenir.

            3. VERİLERİN AKTARILMASI
            Yolculuk için gerekli sürücü bilgileri yolcuya gösterilebilir. Veriler ayrıca hizmetin sunulması için kullanılan barındırma, kimlik doğrulama, veri tabanı ve teknik altyapı sağlayıcılarına, yalnızca gerekli olduğu ölçüde aktarılabilir. Yetkili kamu kurumlarının hukuka uygun talepleri karşılanabilir. Yurt dışına aktarım söz konusu olduğunda KVKK'nın 9. maddesindeki şartlara uyulmalıdır.

            4. KONUM VE ÇEVRİM İÇİ DURUMU
            Sürücü çevrim içi olduğunda konum bilgisi, uygun çağrıların yönlendirilmesi ve yolcu haritasında gösterim için kullanılabilir. Çevrim dışı duruma geçildiğinde canlı konum paylaşımının durdurulması amaçlanır. Önceden oluşmuş kayıtların saklanması, ilgili saklama kurallarına tabidir.

            5. YOLCU BİLGİLERİ VE MESAJLAR
            Sürücüye, kabul ettiği yolculuğun yürütülmesi için gerekli yolcu ve yolculuk bilgileri gösterilebilir. Uygulama içi mesajlar, aktif yolculukla ilgili iletişimin sağlanması amacıyla işlenir.

            6. SAKLAMA VE GÜVENLİK
            Kişisel veriler, işleme amacı için gerekli süre ve ilgili mevzuattaki saklama süreleri boyunca tutulur. Süre sonunda mevzuata uygun şekilde silinir, yok edilir veya anonim hâle getirilir. Verilerin güvenliği için uygun teknik ve idari tedbirler uygulanır.

            7. KVKK KAPSAMINDAKİ HAKLARINIZ
            KVKK'nın 11. maddesi kapsamında kişisel verilerinizin işlenip işlenmediğini öğrenebilir, bilgi ve kopya talep edebilir, düzeltme veya kanuni şartları varsa silme/yok etme isteyebilir, aktarıldığı kişileri öğrenebilir ve kanunda belirtilen diğer haklarınızı kullanabilirsiniz.

            BAŞVURU VE İLETİŞİM
            Veri sorumlusu: Ümit Erbuğa
            İletişim telefonu: 0545 815 05 92

            Bu metin uygulamadaki mevcut veri işleme işlevlerini genel hatlarıyla açıklar. Yayıma alınmadan önce veri sorumlusunun hukuki statüsü, saklama süreleri, veri işleyenler, yurt dışı aktarım mekanizmaları ve başvuru usulü somut süreçlere göre hukuk uzmanı tarafından doğrulanmalıdır.
        """.trimIndent()
        val content = TextView(this).apply {
            text = body
            textSize = 14f
            setTextColor(Color.rgb(226, 235, 247))
            setPadding(dp(20), dp(16), dp(20), dp(18))
            setLineSpacing(dp(3).toFloat(), 1.05f)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        val dialog = AlertDialog.Builder(this)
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

    private fun showDriverSupportCenter() {
        val phone = "05458150592"
        AlertDialog.Builder(this)
            .setTitle("MERSİGO • Destek ve Şikâyet")
            .setMessage(
                "Sürücü desteği, uygulama sorunları ve şikâyetleriniz için MERSİGO destek hattı:\\n\\n" +
                    "0545 815 05 92\\n\\n" +
                    "Telefonla arama düğmesine bastığınızda telefon uygulaması açılır. Arama sizin onayınızla başlatılır."
            )
            .setPositiveButton("TELEFONLA ARA") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:$phone")))
                } catch (_: Exception) {
                    Toast.makeText(this, "Telefon uygulaması açılamadı.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("KAPAT", null)
            .show().also { stylePremiumDialog(it) }
    }

    private fun showDriverMenu() {
        val accent = Color.rgb(25, 118, 210)
        val surface = Color.rgb(255, 255, 255)
        val field = Color.rgb(246, 248, 251)
        val muted = Color.rgb(100, 116, 139)
        val menuText = Color.rgb(28, 39, 52)
        val items = listOf(
            Triple("▣", "Hesap bilgileri", "Sürücü hesabını ve puanını görüntüle"),
            Triple("ⓘ", "Uygulama bilgileri", "MERSİGO sürüm bilgilerini görüntüle"),
            Triple("⚙", "Ayarlar", "Dil, harita görünümü ve uygulama tercihleri"),
            Triple("☎", "Destek ve şikâyet", "MERSİGO destek hattına ulaş"),
            Triple("⌑", "Gizlilik ve KVKK", "Kişisel verilerin işlenmesine ilişkin bilgilendirme"),
            Triple("⇥", "Çıkış yap", "Sürücü hesabından güvenli çıkış yap")
        )
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.rgb(226, 232, 240))
            }
        }
        val profileHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(12))
        }
        profileHeader.addView(ImageView(this).apply {
            setImageResource(R.drawable.driver_profile)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                setColor(field)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(92, 121, 158))
            }
            clipToOutline = true
            contentDescription = "Sürücü profil fotoğrafı"
        }, LinearLayout.LayoutParams(dp(62), dp(62)).apply { rightMargin = dp(13) })
        val profileLabels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        profileLabels.addView(TextView(this).apply {
            text = "MERSİGO"
            textSize = 18f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(accent)
            letterSpacing = .04f
        })
        profileLabels.addView(TextView(this).apply {
            text = "SÜRÜCÜ PANELİ"
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(muted)
            letterSpacing = .08f
            setPadding(0, dp(3), 0, 0)
        })
        profileLabels.addView(TextView(this).apply {
            text = if (driverOnline) "Çevrimiçi" else "Çevrimdışı"
            textSize = 12f
            typeface = Typeface.create("sans-serif-bold", Typeface.BOLD)
            setTextColor(if (driverOnline) yesil else Color.rgb(245, 91, 91))
            setPadding(0, dp(4), 0, 0)
        })
        profileHeader.addView(profileLabels, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(profileHeader)
        var menuDialog: AlertDialog? = null
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(240, 246, 253))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.rgb(220, 231, 244))
            }
        }
        statusRow.addView(TextView(this).apply {
            text = if (driverOnline) "ÇEVRİMİÇİ" else "ÇEVRİMDIŞI"
            textSize = 13f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(if (driverOnline) yesil else Color.rgb(245, 91, 91))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        statusRow.addView(Button(this).apply {
            text = "DURUMU DEĞİŞTİR"
            textSize = 10f
            isAllCaps = false
            setTextColor(menuText)
            background = GradientDrawable().apply {
                setColor(Color.rgb(229, 240, 252))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(210, 226, 245))
            }
            setOnClickListener {
                menuDialog?.dismiss()
                toggleDriverOnline()
            }
        }, LinearLayout.LayoutParams(-2, dp(40)))
        content.addView(statusRow, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(10)
        })
        val dialog = AlertDialog.Builder(this)
            .setView(content)
            .setNegativeButton("KAPAT", null)
            .create()
        menuDialog = dialog
        items.forEachIndexed { index, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = GradientDrawable().apply {
                    setColor(field)
                    cornerRadius = dp(15).toFloat()
                    setStroke(dp(1), Color.rgb(226, 232, 240))
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    when (index) {
                        0 -> showDriverAccountInfo()
                        1 -> {
                            val info = try {
                                val packageInfo = packageManager.getPackageInfo(packageName, 0)
                                "MERSİGO Sürücü\\nSürüm: ${packageInfo.versionName ?: "Bilinmiyor"}\\nYapı: ${packageInfo.longVersionCode}"
                            } catch (_: Exception) {
                                "MERSİGO Sürücü"
                            }
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("Uygulama bilgileri")
                                .setMessage(info)
                                .setPositiveButton("TAMAM", null)
                                .show()
                        }
                        2 -> ayarlariGoster()
                        3 -> showDriverSupportCenter()
                        4 -> showDriverKvkkInfo()
                        5 -> {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("Çıkış yap")
                                .setMessage("Sürücü hesabından çıkış yapmak istiyor musun?")
                                .setNegativeButton("İPTAL", null)
                                .setPositiveButton("ÇIKIŞ YAP") { _, _ ->
                                    logoutDriverAccount()
                                }
                                .show()
                        }
                    }
                }
            }
            val icon = TextView(this).apply {
                text = item.first
                textSize = 23f
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(accent)
                background = GradientDrawable().apply {
                    setColor(Color.rgb(232, 242, 253))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.rgb(216, 231, 248))
                }
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(46), dp(46)).apply {
                rightMargin = dp(12)
            })
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            labels.addView(TextView(this).apply {
                text = item.second
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(menuText)
            })
            labels.addView(TextView(this).apply {
                text = item.third
                textSize = 12f
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                setTextColor(muted)
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply {
                text = "›"
                textSize = 25f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(accent)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(22), -1))
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(9)
            })
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        stylePremiumDialog(dialog)
    }

    private fun logoutDriverAccount() {
        val uid = driverUid
        if (activeRideId?.isNotBlank() == true) {
            AlertDialog.Builder(this)
                .setTitle("Aktif yolculuk devam ediyor")
                .setMessage("Yolculuk tamamlanmadan hesaptan çıkış yapılamaz. Önce aktif yolculuğu güvenli şekilde bitir.")
                .setPositiveButton("TAMAM", null)
                .show().also { stylePremiumDialog(it) }
            return
        }
        if (uid.isNullOrBlank()) {
            FirebaseAuth.getInstance().signOut()
            showDriverLogin()
            return
        }

        val wasOnline = driverOnline
        firebaseStatus.text = if (wasOnline) {
            "Çevrimdışı yapılıyor ve güvenli çıkış hazırlanıyor..."
        } else {
            "Güvenli çıkış yapılıyor..."
        }

        val finishLogout = {
            pendingRidesListener?.remove()
            pendingRidesListener = null
            cancelPendingRideListenerRetry()
            stopDriverLocationUpdates()
            presenceConnectionListener?.let { listener ->
                presenceConnectionRef?.removeEventListener(listener)
            }
            presenceConnectionListener = null
            presenceConnected = false
            presenceRef?.removeValue()
            stopService(Intent(this, DriverBubbleService::class.java))
            FirebaseAuth.getInstance().signOut()
            driverUid = null
            driverOnline = false
            adminBadge?.visibility = View.GONE
            firebaseStatus.text = "Oturum güvenli şekilde kapatıldı."
            showDriverLogin()
        }

        if (!wasOnline) {
            clearPublicDriverLocation()
            finishLogout()
            return
        }

        // Önce sunucuya çevrimdışı durumu ve herkese açık konumun silinmesini
        // tek atomik işlemde kaydet; başarısız olursa oturumu açık tut.
        driverOnline = false
        stopDriverLocationUpdates()
        cancelPendingRideListenerRetry()
        pendingRidesListener?.remove()
        pendingRidesListener = null
        val db = FirebaseFirestore.getInstance()
        db.runBatch { batch ->
            batch.update(
                db.collection("drivers").document(uid),
                mapOf(
                    "isOnline" to false,
                    "onlineSince" to FieldValue.delete()
                )
            )
            batch.delete(db.collection("publicDriverLocations").document(uid))
        }.addOnSuccessListener {
            finishLogout()
        }.addOnFailureListener { error ->
            driverOnline = true
            startDriverLocationUpdates()
            listenForPendingRides()
            publishDriverPresenceOnline()
            firebaseStatus.text = "Çıkış güvenli şekilde tamamlanamadı; hesabın açık bırakıldı: ${error.localizedMessage ?: "Bağlantıyı kontrol et"}"
        }
    }

    private fun showDriverApprovalStatus() {
        val uid = driverUid
        if (uid.isNullOrBlank()) {
            AlertDialog.Builder(this)
                .setTitle("Sürücü onay durumu")
                .setMessage("Sürücü hesabı henüz yüklenmedi.")
                .setPositiveButton("KAPAT", null)
                .show()
            return
        }
        FirebaseFirestore.getInstance().collection("drivers").document(uid).get()
            .addOnSuccessListener { doc ->
                val status = doc.getString("approvalStatus") ?: "Beklemede"
                val message = when (status.lowercase(Locale.ROOT)) {
                    "approved" -> "Sürücü hesabınız yönetici tarafından onaylanmış."
                    "rejected" -> "Sürücü hesabınız onaylanmamış. Yöneticiyle iletişime geçin."
                    else -> "Sürücü hesabınızın onayı bekleniyor."
                }
                AlertDialog.Builder(this)
                    .setTitle("Sürücü onay durumu")
                    .setMessage(message)
                    .setPositiveButton("TAMAM", null)
                    .show()
            }
            .addOnFailureListener { error ->
                AlertDialog.Builder(this)
                    .setTitle("Sürücü onay durumu")
                    .setMessage("Onay bilgisi alınamadı: ${error.localizedMessage ?: "Bağlantı hatası"}")
                    .setPositiveButton("KAPAT", null)
                    .show().also { stylePremiumDialog(it) }
            }
    }

    private fun showDriverAccountInfo() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run {
            Toast.makeText(this, "Sürücü hesabı bulunamadı.", Toast.LENGTH_SHORT).show()
            return
        }
        val density = resources.displayMetrics.density
        fun px(value: Int) = (value * density).toInt()
        val ink = Color.rgb(35, 43, 54)
        val muted = Color.rgb(91, 101, 113)
        val gold = Color.rgb(245, 181, 0)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(16), px(18), px(18))
            setBackgroundColor(Color.rgb(242, 247, 251))
        }
        val summary = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val distribution = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val averageColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val averageText = TextView(this).apply {
            text = "—"
            textSize = 34f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(ink)
            gravity = Gravity.CENTER
        }
        averageColumn.addView(averageText)
        averageColumn.addView(TextView(this).apply {
            text = "Yıldız Ortalaması"
            textSize = 12f
            setTextColor(muted)
            gravity = Gravity.CENTER
        })
        summary.addView(distribution, LinearLayout.LayoutParams(0, -2, 1.25f))
        summary.addView(averageColumn, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(summary)
        panel.addView(TextView(this).apply {
            text = "Yıldız ortalamanız aldığınız son 100 değerlendirme üzerinden hesaplanır. 100 değerlendirmeden azsa mevcut değerlendirmeleriniz kullanılır."
            textSize = 13f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, px(18), 0, px(18))
        })
        val divider = View(this).apply { setBackgroundColor(Color.rgb(220, 227, 234)) }
        panel.addView(divider, LinearLayout.LayoutParams(-1, px(1)))
        panel.addView(TextView(this).apply {
            text = "YORUMLARIM"
            textSize = 17f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(ink)
            setPadding(0, px(18), 0, px(12))
        })
        val comments = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(comments)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(panel)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Yıldızlar ve Yorumlar")
            .setView(scroll)
            .setPositiveButton("KAPAT", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (resources.displayMetrics.heightPixels * 0.78f).toInt()
            )
            stylePremiumDialog(dialog)
        }
        FirebaseFirestore.getInstance().collectionGroup("ratings")
            .whereEqualTo("rateeId", uid).get()
            .addOnSuccessListener { result ->
                val latest = result.documents
                    .filter { (it.getLong("stars") ?: 0L) in 1L..5L }
                    .sortedByDescending { it.getTimestamp("createdAt")?.toDate()?.time ?: 0L }
                    .take(100)
                val stars = latest.mapNotNull { it.getLong("stars")?.toInt() }
                val average = if (stars.isEmpty()) 0.0 else stars.average()
                averageText.text = String.format(Locale("tr", "TR"), "%.2f", average)
                (5 downTo 1).forEach { value ->
                    val count = stars.count { it == value }
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, px(3), 0, px(3))
                    }
                    row.addView(TextView(this).apply {
                        text = "★".repeat(value) + "☆".repeat(5 - value)
                        textSize = 17f
                        setTextColor(gold)
                    }, LinearLayout.LayoutParams(px(112), -2))
                    row.addView(TextView(this).apply {
                        text = "$count Adet"
                        textSize = 13f
                        setTextColor(muted)
                    })
                    distribution.addView(row)
                }
                if (latest.isEmpty()) {
                    comments.addView(TextView(this).apply {
                        text = "Henüz yolculuk değerlendirmesi bulunmuyor."
                        textSize = 14f
                        setTextColor(muted)
                        setPadding(0, px(8), 0, px(12))
                    })
                } else {
                    latest.forEach { rating ->
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(px(14), px(12), px(14), px(12))
                            background = GradientDrawable().apply {
                                setColor(Color.WHITE)
                                cornerRadius = px(12).toFloat()
                                setStroke(px(1), Color.rgb(226, 232, 238))
                            }
                            elevation = px(2).toFloat()
                        }
                        val comment = rating.getString("comment").orEmpty().ifBlank { "Yorum yazılmadı." }
                        card.addView(TextView(this).apply {
                            text = comment
                            textSize = 14f
                            setTextColor(ink)
                        })
                        card.addView(TextView(this).apply {
                            text = "★".repeat((rating.getLong("stars") ?: 0L).toInt().coerceIn(1, 5))
                            textSize = 17f
                            setTextColor(gold)
                            gravity = Gravity.END
                            setPadding(0, px(6), 0, 0)
                        })
                        comments.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                            bottomMargin = px(10)
                        })
                    }
                }
            }
            .addOnFailureListener { error ->
                comments.addView(TextView(this).apply {
                    text = "Değerlendirmeler alınamadı: ${error.localizedMessage ?: "Bağlantıyı kontrol edin"}"
                    textSize = 13f
                    setTextColor(Color.rgb(180, 45, 45))
                })
            }
        dialog.show()
    }

    private fun showRideRatingPrompt(rideId: String, rateeId: String, rateeRole: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (lastRatingPromptRideId == rideId || isFinishing || isDestroyed) return
        lastRatingPromptRideId = rideId
        val ratingRef = FirebaseFirestore.getInstance().collection("rideRequests")
            .document(rideId).collection("ratings").document(uid)
        val form = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(12), dp(20), dp(12))
                setBackgroundColor(Color.rgb(17, 29, 46))
            }
            form.addView(TextView(this).apply {
                text = "Yolcuyu 1 ile 5 yıldız arasında değerlendir."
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
            val tagOptions = listOf("Dakik", "Nazik", "İyi iletişim", "Bekleme noktasında hazır", "Kurallara uygun")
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
            val dialog = AlertDialog.Builder(this)
                .setTitle("Yolcuyu değerlendir")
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
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.rgb(255, 196, 45))
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                    val data = hashMapOf<String, Any>(
                        "raterId" to uid,
                        "rateeId" to rateeId,
                        "raterRole" to "driver",
                        "rateeRole" to rateeRole,
                        "stars" to selectedStars,
                        "tags" to selectedTags.toList(),
                        "comment" to comment.text.toString().trim().take(300),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                    ratingRef.set(data).addOnSuccessListener { dialog.dismiss() }
                        .addOnFailureListener { error ->
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                            firebaseStatus.text = "Puan kaydedilemedi: ${error.localizedMessage ?: "Bağlantıyı kontrol et"}"
                        }
                }
            }
            dialog.show()
    }

    // Kavşak sinyalleri ve trafik denetim kameraları OSM/Overpass verisinden alınır.
    // Yalnızca haritanın görünen alanı sorgulanır; kayıt bulunmayan noktalar uydurulmaz.
    private fun refreshRoadSafetyPoints() {
        val map = mapView ?: return
        if (map.zoomLevelDouble < 14.0) return
        // OSMDroid MapView sürümünde ekran sınırlarını döndüren API yerine
        // harita merkezini ve yakınlaştırma seviyesine göre güvenli sorgu alanını kullan.
        val center = try { map.mapCenter } catch (_: Exception) { return }
        val centerLat = center.latitude
        val centerLon = center.longitude
        val span = (0.02 / Math.pow(2.0, (map.zoomLevelDouble - 14.0).coerceIn(0.0, 8.0))).coerceAtLeast(0.001)
        val latNorth = centerLat + span
        val latSouth = centerLat - span
        val lonEast = centerLon + span
        val lonWest = centerLon - span
        val key = String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f",
            latNorth, lonEast, latSouth, lonWest)
        if (key == lastRoadSafetyBoundsKey && roadSafetyPoints.isNotEmpty()) return
        lastRoadSafetyBoundsKey = key
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val query = "[out:json][timeout:20];(node[highway=traffic_signals](" +
                    latSouth + "," + lonWest + "," + latNorth + "," + lonEast +
                    ");node[highway=speed_camera](" + latSouth + "," + lonWest + "," +
                    latNorth + "," + lonEast + ");node[man_made=surveillance][surveillance=traffic](" +
                    latSouth + "," + lonWest + "," + latNorth + "," + lonEast +
                    "););out body;"
                val url = URL("https://overpass-api.de/api/interpreter?data=" +
                    java.net.URLEncoder.encode(query, "UTF-8"))
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12_000
                    readTimeout = 22_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "MERSIGO-Driver/1.0 (OpenStreetMap map features)")
                }
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val elements = JSONObject(body).optJSONArray("elements") ?: JSONArray()
                val found = mutableListOf<RoadSafetyPoint>()
                for (index in 0 until elements.length()) {
                    val item = elements.optJSONObject(index) ?: continue
                    val tags = item.optJSONObject("tags") ?: JSONObject()
                    val camera = tags.optString("highway") == "speed_camera" ||
                        (tags.optString("man_made") == "surveillance" &&
                            tags.optString("surveillance") == "traffic")
                    val lat = item.optDouble("lat", Double.NaN)
                    val lon = item.optDouble("lon", Double.NaN)
                    if (lat.isFinite() && lon.isFinite()) found.add(RoadSafetyPoint(lat, lon, camera))
                }
                runOnUiThread {
                    synchronized(roadSafetyPoints) {
                        roadSafetyPoints.clear()
                        roadSafetyPoints.addAll(found)
                    }
                    mapView?.invalidate()
                }
            } catch (_: Exception) {
                // Ağ veya Overpass erişimi yoksa mevcut harita ve sürüş akışı etkilenmez.
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun applyMapTheme() {
        // OpenFreeMap Liberty is configured by MapLibreCompat during map initialization.
        mapView?.invalidate()
    }

    private fun startFirebaseDriver() {
        val auth = FirebaseAuth.getInstance()
        val current = auth.currentUser

        // Sürücü hesabı anonim olmamalı; yönetici tarafından onaylanan e-posta hesabı kullanılmalı.
        if (current != null && !current.isAnonymous) {
            continueWithDriverAccount(current.uid)
        } else {
            if (current?.isAnonymous == true) auth.signOut()
            showDriverLogin()
        }
    }

    private fun showDriverLogin(message: String? = null) {
        val auth = FirebaseAuth.getInstance()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
        }
        val emailInput = EditText(this).apply {
            hint = "Sürücü Gmail / e-posta adresi"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val passwordInput = EditText(this).apply {
            hint = "Şifre"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        form.addView(emailInput)
        form.addView(passwordInput)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Sürücü girişi")
            .setMessage(message ?: "Kayıtlı sürücü hesabınla giriş yap veya yeni sürücü kaydı oluştur.")
            .setView(form)
            .setNegativeButton("YENİ SÜRÜCÜ KAYDI", null)
            .setNeutralButton("ŞİFREMİ UNUTTUM", null)
            .setPositiveButton("GİRİŞ YAP", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val email = emailInput.text.toString().trim()
                val password = passwordInput.text.toString()
                if (email.isBlank() || password.isBlank()) {
                    firebaseStatus.text = "E-posta ve şifre alanlarını doldur."
                    return@setOnClickListener
                }
                onlineButton.isEnabled = false
                firebaseStatus.text = "Sürücü hesabı doğrulanıyor..."
                auth.signInWithEmailAndPassword(email, password)
                    .addOnSuccessListener { result ->
                        val user = result.user
                        if (user == null || user.isAnonymous) {
                            auth.signOut()
                            firebaseStatus.text = "E-posta hesabı doğrulanamadı."
                            return@addOnSuccessListener
                        }
                        dialog.dismiss()
                        continueWithDriverAccount(user.uid)
                    }
                    .addOnFailureListener { error ->
                        firebaseStatus.text = "Giriş yapılamadı: ${error.localizedMessage}"
                        dialog.dismiss()
                        showDriverLogin("Giriş başarısız. E-posta ve şifreni kontrol et veya yeni kayıt oluştur.")
                    }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val email = emailInput.text.toString().trim()
                if (email.isBlank()) {
                    firebaseStatus.text = "Önce e-posta adresini yaz."
                    return@setOnClickListener
                }
                auth.sendPasswordResetEmail(email)
                    .addOnSuccessListener {
                        firebaseStatus.text = "Şifre yenileme bağlantısı e-posta adresine gönderildi."
                    }
                    .addOnFailureListener { error ->
                        firebaseStatus.text = "Şifre yenileme gönderilemedi: ${error.localizedMessage}"
                    }
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                dialog.dismiss()
                showDriverRegistration()
            }
        }
        dialog.show()
    }

    private fun showDriverRegistration() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
        }
        val nameInput = EditText(this).apply {
            hint = "Ad soyad"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        val emailInput = EditText(this).apply {
            hint = "Kendi Gmail / e-posta adresin"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val passwordInput = EditText(this).apply {
            hint = "Şifre (en az 6 karakter)"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        form.addView(nameInput)
        form.addView(emailInput)
        form.addView(passwordInput)
        form.addView(TextView(this).apply {
            text = "KVKK Aydınlatma Metni"
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.rgb(246, 190, 79))
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            setPadding(0, dp(14), 0, dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { showDriverKvkkInfo() }
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("Yeni sürücü kaydı")
            .setMessage("Kendi e-posta adresinle hesap oluştur. Hesabın yönetici onayına gönderilecek.")
            .setView(form)
            .setNegativeButton("GERİ", null)
            .setPositiveButton("KAYIT OL", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text.toString().trim()
                val email = emailInput.text.toString().trim()
                val password = passwordInput.text.toString()
                if (name.isBlank() || email.isBlank() || password.isBlank()) {
                    firebaseStatus.text = "Ad soyad, e-posta ve şifre alanlarını doldur."
                    return@setOnClickListener
                }
                if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                    firebaseStatus.text = "Geçerli bir e-posta adresi yaz."
                    return@setOnClickListener
                }
                if (password.length < 6) {
                    firebaseStatus.text = "Şifre en az 6 karakter olmalı."
                    return@setOnClickListener
                }

                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                firebaseStatus.text = "Sürücü hesabı oluşturuluyor..."
                FirebaseAuth.getInstance().createUserWithEmailAndPassword(email, password)
                    .addOnSuccessListener { result ->
                        val user = result.user
                        if (user == null) {
                            firebaseStatus.text = "Hesap oluşturuldu ancak kullanıcı bilgisi alınamadı. Giriş ekranından tekrar dene."
                            dialog.dismiss()
                            return@addOnSuccessListener
                        }
                        val driverData = hashMapOf<String, Any>(
                            "displayName" to name,
                            "email" to email,
                            "approvalStatus" to "pending",
                            "isOnline" to false,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                        FirebaseFirestore.getInstance()
                            .collection("drivers").document(user.uid)
                            .set(driverData)
                            .addOnSuccessListener {
                                dialog.dismiss()
                                firebaseStatus.text = "Kayıt tamamlandı. Yönetici onayı bekleniyor."
                                continueWithDriverAccount(user.uid)
                            }
                            .addOnFailureListener { error ->
                                firebaseStatus.text = "Hesap açıldı ancak sürücü profili kaydedilemedi: ${error.localizedMessage}. Giriş yaparak tekrar dene."
                                dialog.dismiss()
                                continueWithDriverAccount(user.uid)
                            }
                    }
                    .addOnFailureListener { error ->
                        firebaseStatus.text = "Kayıt oluşturulamadı: ${error.localizedMessage}"
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    }
            }
        }
        dialog.show()
    }

    private fun continueWithDriverAccount(uid: String) {
        driverUid = uid
        val driverRef = FirebaseFirestore.getInstance().collection("drivers").document(uid)
        driverRef.get()
            .addOnSuccessListener { snapshot ->
                if (!snapshot.exists()) {
                    // Hesap açılmış fakat önceki denemede sürücü profili yazılamamışsa
                    // aynı kullanıcı için güvenli varsayılan bekleyen profilini oluştur.
                    val user = FirebaseAuth.getInstance().currentUser
                    val email = user?.email
                    if (email.isNullOrBlank()) {
                        firebaseStatus.text = "E-posta bilgisi bulunamadı. Yeniden giriş yap."
                        onlineButton.isEnabled = false
                        return@addOnSuccessListener
                    }
                    val name = user.displayName?.takeIf { it.isNotBlank() }
                        ?: email.substringBefore("@")
                    val pendingProfile = hashMapOf<String, Any>(
                        "displayName" to name,
                        "email" to email,
                        "approvalStatus" to "pending",
                        "isOnline" to false,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                    driverRef.set(pendingProfile)
                        .addOnSuccessListener { observeDriverProfile(driverRef) }
                        .addOnFailureListener { error ->
                            firebaseStatus.text = "Sürücü profili oluşturulamadı: ${error.localizedMessage}"
                            onlineButton.isEnabled = false
                        }
                    return@addOnSuccessListener
                }
                observeDriverProfile(driverRef)
                restoreActiveDriverRide()
                loadAcceptedRideFromNotification()
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Sürücü profili okunamadı: ${error.localizedMessage}"
                onlineButton.isEnabled = false
            }
    }

    private fun refreshAdminBadge() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            adminBadge?.visibility = View.GONE
            return
        }
        user.getIdToken(false)
            .addOnSuccessListener { token ->
                adminBadge?.visibility = if (token.claims["admin"] == true) View.VISIBLE else View.GONE
            }
            .addOnFailureListener {
                adminBadge?.visibility = View.GONE
            }
    }

    private fun observeDriverProfile(driverRef: com.google.firebase.firestore.DocumentReference) {
        refreshAdminBadge()
        driverDocListener?.remove()
        driverDocListener = driverRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                // Profil dinleyicisi hata verse bile düğmeyi kilitli bırakma.
                // Çevrimiçi/çevrimdışı yazma isteği sunucu güvenlik kurallarından geçer.
                onlineButton.isEnabled = true
                onlineButton.isClickable = true
                firebaseStatus.text = "Sürücü durumu okunamadı. Tekrar deneyebilirsin: ${error.localizedMessage}"
                return@addSnapshotListener
            }
            if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
            // Yerel yazma sunucuya ulaşana kadar eski/cache durumunu ekrana geri uygulama.
            if (snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
            if (onlineToggleInProgress) return@addSnapshotListener
            val approval = snapshot.getString("approvalStatus") ?: "pending"
            driverOnline = snapshot.getBoolean("isOnline") == true
            driverOnlineSinceMillis = snapshot.getTimestamp("onlineSince")?.toDate()?.time
            if (!driverOnline) {
                driverOnlineSinceMillis = null
            } else if (driverOnlineSinceMillis == null) {
                // Migrate already-online driver profiles safely: the server timestamp
                // becomes the start of a fresh session, excluding every older request.
                driverRef.update("onlineSince", FieldValue.serverTimestamp())
            }
            startFloatingBubbleService()
            initializeDriverPresence(driverUid ?: return@addSnapshotListener)
            if (driverOnline) publishDriverPresenceOnline()
            if (approval != "approved") {
                firebaseStatus.text = "Hesap onay bekliyor. Yönetici onayından sonra çağrılar açılacak."
                onlineButton.isEnabled = false
                onlineButton.contentDescription = "Hesap yönetici onayı bekliyor"
                onlineButton.background = onlineStatusBackground(Color.rgb(120, 130, 140))
                pendingRidesListener?.remove()
                ridesContainer.removeAllViews()
            } else {
                registerDriverFcmToken(driverRef)
                listenForCompletedRideSummary(driverUid ?: return@addSnapshotListener)
                onlineButton.isEnabled = true
                onlineButton.contentDescription = if (driverOnline) "Çevrimiçi. Durumu değiştirmek için dokun." else "Çevrimdışı. Durumu değiştirmek için dokun."
                onlineButton.background = onlineStatusBackground(if (driverOnline) yesil else kirmizi)
                firebaseStatus.text = if (driverOnline) "Çevrimiçisin. Yeni müşteri çağrıları bekleniyor." else "Onaylı sürücü hesabı. Çağrı almak için çevrimiçi ol."
                if (driverOnline) {
                    listenForPendingRides()
                    if (hasLocationPermission()) startDriverLocationUpdates()
                } else {
                    stopDriverLocationUpdates()
                    pendingRidesListener?.remove()
                    pendingRidesListener = null
                    pendingRideListeningStartedAtMillis = null
                    driverOnlineSinceMillis = null
                    pendingRideIds.clear()
                    hasLoadedPendingRideSnapshot = false
                    alertedRideIds.clear()
                    ridesContainer.removeAllViews()
                    customerMarkers.values.forEach { mapView?.overlays?.remove(it) }
                    customerMarkers.clear()
                    mapView?.invalidate()
                    stopIncomingRideRingtone()
                }
            }
        }
    }

    private val turkeyZone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val earningsDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale("tr", "TR"))
    private val earningsDateKeyFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    // İş günü 04.00'te başlar; 00.00–03.59 arasındaki işler önceki güne yazılır.
    private fun businessDateFor(timestampMillis: Long): LocalDate {
        val local = Instant.ofEpochMilli(timestampMillis).atZone(turkeyZone)
        return if (local.hour < 4) local.toLocalDate().minusDays(1) else local.toLocalDate()
    }

    private fun businessDayStart(date: LocalDate): Long =
        date.atTime(4, 0).atZone(turkeyZone).toInstant().toEpochMilli()

    private fun processCompletedRideEarnings(uid: String, rides: List<com.google.firebase.firestore.DocumentSnapshot>) {
        val completed = rides.mapNotNull { ride ->
            val completedAt = ride.getDate("completedAt")?.time ?: return@mapNotNull null
            if (ride.getString("status") != "completed") return@mapNotNull null
            Triple(ride, completedAt, businessDateFor(completedAt))
        }
        val grouped = completed.groupBy { it.third }
        val today = businessDateFor(System.currentTimeMillis())
        val todaysRides = grouped[today].orEmpty()
        val todayTotal = todaysRides.sumOf { (it.first.get("estimatedFare") as? Number)?.toLong() ?: 0L }

        if (::completedRideCountValue.isInitialized) completedRideCountValue.text = todaysRides.size.toString()
        if (::completedRideFareValue.isInitialized) {
            completedRideFareValue.text = "%,d TL".format(Locale("tr", "TR"), todayTotal)
        }

        // Her gün tek belge: değerler kaynak yolculuklardan yeniden hesaplandığı için
        // aynı yolculuk tekrar dinlense bile toplam ikinci kez eklenmez.
        grouped.forEach { (date, dayRides) ->
            val count = dayRides.size
            val total = dayRides.sumOf { (it.first.get("estimatedFare") as? Number)?.toLong() ?: 0L }
            val key = date.format(earningsDateKeyFormatter)
            val ref = FirebaseFirestore.getInstance().collection("drivers").document(uid)
                .collection("dailyEarnings").document(key)
            ref.get().addOnSuccessListener { existing ->
                val same = existing.exists() &&
                    existing.getLong("completedRideCount") == count.toLong() &&
                    existing.getLong("totalEarnings") == total
                if (same) return@addOnSuccessListener
                val startAt = businessDayStart(date)
                val endAt = businessDayStart(date.plusDays(1))
                val data = hashMapOf<String, Any>(
                    "driverId" to uid,
                    "businessDate" to key,
                    "startAt" to Date(startAt),
                    "endAt" to Date(endAt),
                    "completedRideCount" to count,
                    "totalEarnings" to total,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(data).addOnFailureListener { error ->
                    firebaseStatus.text = "Günlük kazanç kaydedilemedi: ${error.localizedMessage}"
                }
            }.addOnFailureListener { error ->
                firebaseStatus.text = "Kazanç arşivi kontrol edilemedi: ${error.localizedMessage}"
            }
        }
    }

    private fun scheduleDailyEarningsBoundary(uid: String) {
        dailySummaryClockRunnable?.let { dailySummaryClockHandler.removeCallbacks(it) }
        val now = System.currentTimeMillis()
        val nextStart = businessDayStart(businessDateFor(now).plusDays(1))
        val delay = (nextStart - now).coerceAtLeast(1000L)
        dailySummaryClockRunnable = Runnable {
            FirebaseFirestore.getInstance().collection("rideRequests")
                .whereEqualTo("driverId", uid)
                .get()
                .addOnSuccessListener { snapshot ->
                    processCompletedRideEarnings(uid, snapshot.documents)
                    scheduleDailyEarningsBoundary(uid)
                }
                .addOnFailureListener { error ->
                    firebaseStatus.text = "Günlük dönem yenilenemedi: ${error.localizedMessage}"
                    scheduleDailyEarningsBoundary(uid)
                }
        }
        dailySummaryClockRunnable?.let { dailySummaryClockHandler.postDelayed(it, delay) }
    }

    private fun listenForCompletedRideSummary(uid: String) {
        completedRidesSummaryListener?.remove()
        completedRidesSummaryListener = FirebaseFirestore.getInstance()
            .collection("rideRequests")
            .whereEqualTo("driverId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    firebaseStatus.text = "Yolculuk toplamları alınamadı: ${error.localizedMessage}"
                    return@addSnapshotListener
                }
                processCompletedRideEarnings(uid, snapshot?.documents.orEmpty())
            }
        scheduleDailyEarningsBoundary(uid)
    }

    private fun showDriverFareTariff() {
        AlertDialog.Builder(this)
            .setTitle("Ücret tarifesi")
            .setMessage("Açılış: 50 TL\nKilometre: 60 TL\n3 km'ye kadar asgari ücret: 230 TL\n\nKesin ücret seçilen rotaya göre hesaplanır.")
            .setPositiveButton("TAMAM", null)
            .show().also { stylePremiumDialog(it) }
    }

    private fun showDailyEarningsHistory(uid: String) {
        val db = FirebaseFirestore.getInstance()
        db.collection("drivers").document(uid).collection("dailyEarnings")
            .orderBy("businessDate", com.google.firebase.firestore.Query.Direction.DESCENDING)
            .get()
            .addOnSuccessListener { snapshot ->
                val days = snapshot.documents
                if (days.isEmpty()) {
                    AlertDialog.Builder(this)
                        .setTitle("Kazançlar")
                        .setMessage("Henüz tamamlanmış yolculuk kaydı bulunmuyor.")
                        .setPositiveButton("ÜCRET TARİFESİ") { _, _ -> showDriverFareTariff() }
                        .setNegativeButton("KAPAT", null)
                        .show().also { stylePremiumDialog(it) }
                    return@addOnSuccessListener
                }
                val rows = days.map { day ->
                    val date = day.getString("businessDate") ?: day.id
                    val count = day.getLong("completedRideCount") ?: 0L
                    val total = day.getLong("totalEarnings") ?: 0L
                    val parsed = runCatching { LocalDate.parse(date, earningsDateKeyFormatter) }.getOrNull()
                    val displayDate = parsed?.format(earningsDateFormatter) ?: date
                    "$displayDate  •  $count yolculuk  •  ${"%,d".format(Locale("tr", "TR"), total)} TL"
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Günlük kazançlar")
                    .setItems(rows) { _, which ->
                        val date = days[which].getString("businessDate") ?: days[which].id
                        showEarningsForDay(uid, date)
                    }
                    .setPositiveButton("ÜCRET TARİFESİ") { _, _ -> showDriverFareTariff() }
                    .setNegativeButton("KAPAT", null)
                    .show().also { stylePremiumDialog(it) }
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Kazanç arşivi açılamadı: ${error.localizedMessage}"
                Toast.makeText(this, "Kazanç arşivi yüklenemedi.", Toast.LENGTH_SHORT).show()
            }
    }

    private fun showEarningsForDay(uid: String, dateKey: String) {
        val date = runCatching { LocalDate.parse(dateKey, earningsDateKeyFormatter) }.getOrNull() ?: return
        val startAt = businessDayStart(date)
        val endAt = businessDayStart(date.plusDays(1))
        FirebaseFirestore.getInstance().collection("rideRequests")
            .whereEqualTo("driverId", uid)
            .get()
            .addOnSuccessListener { snapshot ->
                val rides = snapshot.documents.filter { ride ->
                    val completedAt = ride.getDate("completedAt")?.time ?: 0L
                    ride.getString("status") == "completed" && completedAt >= startAt && completedAt < endAt
                }.sortedBy { it.getDate("completedAt")?.time ?: 0L }
                val formatter = java.text.SimpleDateFormat("HH:mm", Locale("tr", "TR")).apply {
                    timeZone = java.util.TimeZone.getTimeZone("Europe/Istanbul")
                }
                val lines = rides.map { ride ->
                    val time = ride.getDate("completedAt")?.let { formatter.format(it) } ?: "--:--"
                    val fare = (ride.get("estimatedFare") as? Number)?.toLong() ?: 0L
                    val pickup = ride.getString("pickup")?.takeIf { it.isNotBlank() } ?: "Alış noktası"
                    val destination = ride.getString("destination")?.takeIf { it.isNotBlank() } ?: "Varış noktası"
                    "$time  •  ${"%,d".format(Locale("tr", "TR"), fare)} TL\n$pickup → $destination"
                }
                val total = rides.sumOf { (it.get("estimatedFare") as? Number)?.toLong() ?: 0L }
                val headingDate = date.format(earningsDateFormatter)
                val message = if (lines.isEmpty()) "Bu tarihte tamamlanmış yolculuk bulunamadı." else
                    lines.joinToString("\n\n") + "\n\nToplam: ${"%,d".format(Locale("tr", "TR"), total)} TL"
                AlertDialog.Builder(this)
                    .setTitle("Yolculuklar • $headingDate")
                    .setMessage(message)
                    .setPositiveButton("KAPAT", null)
                    .show().also { stylePremiumDialog(it) }
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Günlük yolculuklar alınamadı: ${error.localizedMessage}"
            }
    }

    private fun registerDriverFcmToken(driverRef: com.google.firebase.firestore.DocumentReference) {
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->
                if (token.isBlank() || token == registeredFcmToken) return@addOnSuccessListener
                driverRef.update(
                    mapOf(
                        "fcmTokens" to FieldValue.arrayUnion(token),
                        "fcmTokenUpdatedAt" to FieldValue.serverTimestamp()
                    )
                ).addOnSuccessListener {
                    registeredFcmToken = token
                }.addOnFailureListener { error ->
                    firebaseStatus.text = "Bildirim kaydı yapılamadı: ${error.localizedMessage}"
                }
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Bildirim anahtarı alınamadı: ${error.localizedMessage}"
            }
    }

    private fun initializeDriverPresence(uid: String) {
        if (presenceUid == uid && presenceConnectionListener != null) return

        presenceUid = uid
        val database = FirebaseDatabase.getInstance(DATABASE_URL)
        presenceRef = database.getReference("presence").child(uid)
        presenceConnectionRef = database.getReference(".info/connected")

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: com.google.firebase.database.DataSnapshot) {
                presenceConnected = snapshot.getValue(Boolean::class.java) == true
                if (presenceConnected && driverOnline) publishDriverPresenceOnline()
            }

            override fun onCancelled(error: com.google.firebase.database.DatabaseError) {
                firebaseStatus.text = "Güvenli bağlantı durumu alınamadı: ${error.message}"
            }
        }
        presenceConnectionListener = listener
        presenceConnectionRef?.addValueEventListener(listener)
    }

    private fun publishDriverPresenceOnline() {
        val ref = presenceRef ?: return
        if (!presenceConnected || !driverOnline) return

        // Sunucu, bağlantı koptuğunda bu kaydı otomatik siler.
        ref.onDisconnect().removeValue()
            .addOnSuccessListener {
                if (driverOnline) {
                    ref.setValue(true).addOnFailureListener { error ->
                        firebaseStatus.text = "Çevrimiçi bağlantısı kurulamadı: ${error.localizedMessage}"
                    }
                }
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Otomatik çevrimdışı bağlantısı kurulamadı: ${error.localizedMessage}"
            }
    }

    private fun hasValidatedInternetConnection(): Boolean {
        val manager = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun playOnlineStatusTone(isOnline: Boolean) {
        // Durum sesi yalnızca kullanıcı isteği Firebase'e başarıyla yazılınca çalar.
        val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
        val toneType = if (isOnline) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK
        tone.startTone(toneType, 190)
        Handler(Looper.getMainLooper()).postDelayed({
            tone.release()
        }, 300L)
    }

    private fun toggleDriverOnline() {
        // Yeni dokunuşlar önceki Firestore onayını beklemez.
        // Firestore yazma kuyruğu istek sırasını korur; requestId eski callback'leri etkisiz kılar.
        val uid = driverUid
        if (uid.isNullOrBlank()) {
            firebaseStatus.text = "Sürücü hesabı yükleniyor. Birkaç saniye sonra tekrar deneyin."
            return
        }
        if (onlineToggleInProgress) {
            // Takılı kalmış eski istek yeni dokunuşu sonsuza kadar engellemesin.
            // Eski callback'leri geçersiz kıl; önce gerçek sunucu durumunu oku.
            onlineToggleRequestId++
            val recoveryRequestId = onlineToggleRequestId
            onlineToggleInProgress = false
            onlineToggleTimeoutRunnable?.let { onlineToggleTimeoutHandler.removeCallbacks(it) }
            onlineToggleTimeoutRunnable = null
            onlineButton.isEnabled = false
            onlineButton.isClickable = false
            firebaseStatus.text = "Bekleyen istek sıfırlandı. Sunucu durumu kontrol ediliyor..."
            FirebaseFirestore.getInstance().collection("drivers").document(uid)
                .get(com.google.firebase.firestore.Source.SERVER)
                .addOnSuccessListener { profile ->
                    if (onlineToggleRequestId != recoveryRequestId || onlineToggleInProgress) return@addOnSuccessListener
                    val approved = profile.getString("approvalStatus") == "approved"
                    driverOnline = profile.getBoolean("isOnline") == true
                    driverOnlineSinceMillis = profile.getTimestamp("onlineSince")?.toDate()?.time
                    if (!approved || !driverOnline) {
                        presenceRef?.removeValue()
                        clearPublicDriverLocation()
                        stopDriverLocationUpdates()
                        pendingRidesListener?.remove()
                        pendingRidesListener = null
                        pendingRideListeningStartedAtMillis = null
                    } else {
                        startFloatingBubbleService()
                        publishDriverPresenceOnline()
                        if (hasLocationPermission()) startDriverLocationUpdates()
                        listenForPendingRides()
                    }
                    onlineButton.isEnabled = approved
                    onlineButton.isClickable = approved
                    onlineButton.contentDescription = if (driverOnline) {
                        "Çevrimiçi. Durumu değiştirmek için dokun."
                    } else {
                        "Çevrimdışı. Durumu değiştirmek için dokun."
                    }
                    onlineButton.background = onlineStatusBackground(
                        if (!approved) Color.rgb(120, 130, 140) else if (driverOnline) yesil else kirmizi
                    )
                    firebaseStatus.text = when {
                        !approved -> "Sürücü hesabı yönetici onayı bekliyor."
                        driverOnline -> "Sunucu durumu doğrulandı: Çevrimiçisin."
                        else -> "Sunucu durumu doğrulandı: Çevrimdışısın. Tekrar çevrimiçi olabilirsin."
                    }
                }
                .addOnFailureListener {
                    if (onlineToggleRequestId != recoveryRequestId) return@addOnFailureListener
                    onlineButton.isEnabled = true
                    onlineButton.isClickable = true
                    onlineButton.background = onlineStatusBackground(if (driverOnline) yesil else kirmizi)
                    firebaseStatus.text = "Sunucu durumu okunamadı. İnternet bağlantısını kontrol edip tekrar dene."
                }
            return
        }
        val previous = driverOnline
        val previousSinceMillis = driverOnlineSinceMillis
        val next = !previous
        if (next && !hasLocationPermission()) {
            ensureLocationPermission()
            firebaseStatus.text = "Çevrimiçi olmak için konum izni gerekiyor."
            return
        }
        if (!hasValidatedInternetConnection()) {
            firebaseStatus.text = "İnternet bağlantısı yok. Durum değiştirilmedi."
            return
        }

        // Her dokunuş yeni bir istek oluşturur. Ağ gecikmesi düğmeyi kilitlemez.
        val requestId = ++onlineToggleRequestId
        onlineToggleInProgress = true
        onlineButton.isEnabled = false
        onlineButton.isClickable = false
        firebaseStatus.text = if (next) "Sunucuda çevrimiçi olma onayı bekleniyor..." else "Sunucuda çevrimdışı olma onayı bekleniyor..."

        onlineToggleTimeoutRunnable?.let { onlineToggleTimeoutHandler.removeCallbacks(it) }
        val timeout = Runnable {
            if (requestId == onlineToggleRequestId && onlineToggleInProgress) {
                // Süresiz kilitlenmeyi önle: zaman aşımındaki isteğin eski
                // callback'lerini geçersiz kıl ve profil dinleyicisinin sunucu
                // durumunu yeniden ekrana uygulamasına izin ver.
                onlineToggleRequestId++
                val reconciliationRequestId = onlineToggleRequestId
                onlineToggleInProgress = false
                onlineToggleTimeoutRunnable = null
                onlineButton.isEnabled = true
                onlineButton.isClickable = true
                onlineButton.contentDescription = if (driverOnline) {
                    "Çevrimiçi. Durumu değiştirmek için dokun."
                } else {
                    "Çevrimdışı. Durumu değiştirmek için dokun."
                }
                onlineButton.background = onlineStatusBackground(if (driverOnline) yesil else kirmizi)
                firebaseStatus.text = "Sunucu yanıtı gecikti. Durum yeniden kontrol ediliyor; gerekirse tekrar dokunabilirsin."
                FirebaseFirestore.getInstance().collection("drivers").document(uid)
                    .get(com.google.firebase.firestore.Source.SERVER)
                    .addOnSuccessListener { profile ->
                        if (onlineToggleRequestId != reconciliationRequestId || onlineToggleInProgress) return@addOnSuccessListener
                        val approved = profile.getString("approvalStatus") == "approved"
                        driverOnline = profile.getBoolean("isOnline") == true
                        driverOnlineSinceMillis = profile.getTimestamp("onlineSince")?.toDate()?.time
                        onlineButton.isEnabled = approved
                        onlineButton.isClickable = approved
                        onlineButton.contentDescription = if (driverOnline) {
                            "Çevrimiçi. Durumu değiştirmek için dokun."
                        } else {
                            "Çevrimdışı. Durumu değiştirmek için dokun."
                        }
                        onlineButton.background = onlineStatusBackground(
                            if (!approved) Color.rgb(120, 130, 140) else if (driverOnline) yesil else kirmizi
                        )
                        if (approved && driverOnline) {
                            startFloatingBubbleService()
                            publishDriverPresenceOnline()
                            if (hasLocationPermission()) startDriverLocationUpdates()
                            listenForPendingRides()
                            firebaseStatus.text = "Çevrimiçisin. Sunucu durumu yeniden doğrulandı."
                        } else {
                            presenceRef?.removeValue()
                            clearPublicDriverLocation()
                            stopDriverLocationUpdates()
                            pendingRidesListener?.remove()
                            pendingRidesListener = null
                            pendingRideListeningStartedAtMillis = null
                            firebaseStatus.text = if (approved) {
                                "Çevrimdışısın. Tekrar çevrimiçi olabilirsin."
                            } else {
                                "Sürücü hesabı yönetici onayı bekliyor."
                            }
                        }
                    }
                    .addOnFailureListener {
                        // Sunucu okunamazsa düğme kilitli kalmaz; aynı hedefe
                        // yeniden yazmak güvenlidir ve eski callback artık etkisizdir.
                        onlineButton.isEnabled = true
                        onlineButton.isClickable = true
                        onlineButton.background = onlineStatusBackground(if (driverOnline) yesil else kirmizi)
                        firebaseStatus.text = "Sunucu durumu okunamadı. İnternet bağlantısını kontrol edip tekrar dene."
                    }
            }
        }
        onlineToggleTimeoutRunnable = timeout
        onlineToggleTimeoutHandler.postDelayed(timeout, 8_000L)

        val statusUpdate = if (next) mapOf<String, Any>(
            "isOnline" to true,
            "onlineSince" to FieldValue.serverTimestamp()
        ) else mapOf<String, Any>(
            "isOnline" to false,
            "onlineSince" to FieldValue.delete()
        )
        FirebaseFirestore.getInstance().collection("drivers").document(uid)
            .update(statusUpdate)
            .addOnSuccessListener {
                if (requestId != onlineToggleRequestId) return@addOnSuccessListener
                onlineToggleTimeoutRunnable?.let { onlineToggleTimeoutHandler.removeCallbacks(it) }
                onlineToggleTimeoutRunnable = null
                onlineToggleInProgress = false
                driverOnline = next
                driverOnlineSinceMillis = if (next) System.currentTimeMillis() else null
                onlineButton.isEnabled = true
                onlineButton.isClickable = true
                onlineButton.contentDescription = if (next) "Çevrimiçi. Durumu değiştirmek için dokun." else "Çevrimdışı. Durumu değiştirmek için dokun."
                onlineButton.background = onlineStatusBackground(if (next) yesil else kirmizi)
                playOnlineStatusTone(next)
                if (next) {
                    startFloatingBubbleService()
                    publishDriverPresenceOnline()
                    if (hasLocationPermission()) startDriverLocationUpdates()

                    // Sunucuda çevrimiçi durumu doğrulandıktan sonra çağrı dinleyicisini kur.
                    cancelPendingRideListenerRetry()
                    pendingRidesListener?.remove()
                    pendingRidesListener = null
                    pendingRideListeningStartedAtMillis = null
                    pendingRideIds.clear()
                    hasLoadedPendingRideSnapshot = false
                    alertedRideIds.clear()
                    FirebaseFirestore.getInstance().collection("drivers").document(uid)
                        .get(com.google.firebase.firestore.Source.SERVER)
                        .addOnSuccessListener { profile ->
                            if (requestId != onlineToggleRequestId || !driverOnline) return@addOnSuccessListener
                            if (profile.getString("approvalStatus") != "approved" ||
                                profile.getBoolean("isOnline") != true) {
                                driverOnline = false
                                driverOnlineSinceMillis = null
                                onlineButton.background = onlineStatusBackground(kirmizi)
                                presenceRef?.removeValue()
                                clearPublicDriverLocation()
                                stopDriverLocationUpdates()
                                startFloatingBubbleService()
                                firebaseStatus.text = "Sürücü hesabı çevrimiçi olarak doğrulanamadı."
                                return@addOnSuccessListener
                            }
                            driverOnlineSinceMillis = profile.getTimestamp("onlineSince")
                                ?.toDate()?.time ?: System.currentTimeMillis()
                            listenForPendingRides()
                            if (hasLocationPermission()) startDriverLocationUpdates()
                            firebaseStatus.text = "Çevrimiçisin. Yeni müşteri çağrıları bekleniyor."
                        }
                        .addOnFailureListener {
                            if (requestId != onlineToggleRequestId || !driverOnline) return@addOnFailureListener
                            if (driverOnlineSinceMillis == null) driverOnlineSinceMillis = System.currentTimeMillis()
                            listenForPendingRides()
                            firebaseStatus.text = "Çevrimiçisin. Çağrı bağlantısı yeniden deneniyor."
                        }
                } else {
                    presenceRef?.removeValue()
                    clearPublicDriverLocation()
                    stopDriverLocationUpdates()
                    startFloatingBubbleService()
                    pendingRidesListener?.remove()
                    pendingRidesListener = null
                    pendingRideListeningStartedAtMillis = null
                    pendingRideIds.clear()
                    hasLoadedPendingRideSnapshot = false
                    alertedRideIds.clear()
                    ridesContainer.removeAllViews()
                    stopIncomingRideRingtone()
                    driverOnlineSinceMillis = null
                    firebaseStatus.text = "Çevrimdışısın."
                }
            }
            .addOnFailureListener { error ->
                if (requestId != onlineToggleRequestId) return@addOnFailureListener
                onlineToggleTimeoutRunnable?.let { onlineToggleTimeoutHandler.removeCallbacks(it) }
                onlineToggleTimeoutRunnable = null
                onlineToggleInProgress = false
                driverOnline = previous
                driverOnlineSinceMillis = previousSinceMillis
                onlineButton.isEnabled = true
                onlineButton.isClickable = true
                onlineButton.contentDescription = if (previous) "Çevrimiçi. Durumu değiştirmek için dokun." else "Çevrimdışı. Durumu değiştirmek için dokun."
                onlineButton.background = onlineStatusBackground(if (previous) yesil else kirmizi)
                if (previous) {
                    startFloatingBubbleService()
                    publishDriverPresenceOnline()
                    if (hasLocationPermission()) startDriverLocationUpdates()
                } else {
                    presenceRef?.removeValue()
                    clearPublicDriverLocation()
                    stopDriverLocationUpdates()
                    startFloatingBubbleService()
                }
                firebaseStatus.text = "Durum kaydedilemedi. Önceki duruma dönüldü: ${error.localizedMessage ?: "Bağlantıyı kontrol edin"}"
            }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun centerOnDriverLocation() {
        if (!hasLocationPermission()) {
            ensureLocationPermission()
            return
        }
        try {
            val manager = getSystemService(LOCATION_SERVICE) as LocationManager
            val last = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (last != null) {
                lastUserMapInteractionAtMillis = 0L
                mapView?.controller?.animateTo(OsmGeoPoint(last.latitude, last.longitude))
                mapView?.controller?.setZoom(17.5)
            } else {
                firebaseStatus.text = "Konum aranıyor. GPS ve konum hizmetlerini açın."
            }
        } catch (_: SecurityException) {
            firebaseStatus.text = "Haritada konum göstermek için konum izni gerekli."
        } catch (_: Exception) {
            firebaseStatus.text = "Konum şu anda alınamıyor."
        }
    }

    private fun createMapPin(color: Int): Bitmap {
        val size = (56 * resources.displayMetrics.density).toInt().coerceAtLeast(56)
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

    private fun createBlueDirectionArrow(): Bitmap {
        val size = (51 * resources.displayMetrics.density).toInt().coerceAtLeast(51)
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

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 405) {
            firebaseStatus.text = if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) "Rehber izni verildi." else "Müşteri adlarını rehberden göstermek için rehber izni gerekli."
            ekraniGuncelle()
        }
        if (requestCode == 404) {
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
                centerOnDriverLocation()
                if (driverOnline) startDriverLocationUpdates()
                firebaseStatus.text = "Konum izni verildi. Harita konumunuzu gösteriyor."
            } else {
                firebaseStatus.text = "Canlı harita için konum izni vermelisiniz."
            }
        }
    }

    private fun ensureLocationPermission() {
        if (!hasLocationPermission()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                404
            )
        } else {
            if (driverOnline) startDriverLocationUpdates()
        }
    }

    private fun startDriverLocationUpdates() {
        if (!hasLocationPermission() || locationListener != null) return
        lastPublicLocationSyncAtMillis = 0L
        lastRideLocationSyncAtMillis = 0L
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        locationManager = manager
        val listener = object : LocationListener {
            override fun onProviderDisabled(provider: String) {
                runOnUiThread {
                    if (driverOnline) {
                        stopDriverLocationUpdates()
                        scheduleDriverGpsRecovery(8_000L)
                    }
                }
            }
            override fun onProviderEnabled(provider: String) {
                scheduleDriverGpsRecovery(1_500L)
            }
            override fun onLocationChanged(location: Location) {
                val now = System.currentTimeMillis()
                lastDriverLocationReceivedAtMillis = now
                if (location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0) return
                // Keep a usable coarse/network fix visible while satellite GPS warms up.
                // Very inaccurate fixes may still center the map, but are not used for arrival checks.
                if (location.time > 0L && now - location.time > 60_000L) return
                val previousFix = lastDriverLocation
                if (previousFix != null) {
                    val elapsed = (location.time - previousFix.time).coerceAtLeast(1L)
                    val distance = previousFix.distanceTo(location)
                    // Ignore implausible position jumps that would swing the arrow and camera.
                    if (elapsed <= 5000L && distance > 120f) return
                }
                if (location.hasBearing() && location.speed >= 1.5f) {
                    val oldBearing = smoothedDriverBearing
                    val targetBearing = location.bearing
                    smoothedDriverBearing = if (oldBearing == null) targetBearing else {
                        val delta = ((targetBearing - oldBearing + 540f) % 360f) - 180f
                        (oldBearing + delta * 0.22f + 360f) % 360f
                    }
                }
                lastDriverLocation = Location(location)
                updateNavigationVoice(location)
                runOnUiThread { updateNavigationBanner(location) }
                runOnUiThread {
                    val navigating = rideFocusModeActive
                    val nowForCamera = System.currentTimeMillis()
                    val previousCameraFix = lastDriverCameraLocation
                    val distanceFromCamera = previousCameraFix?.distanceTo(location) ?: Float.MAX_VALUE
                    val cameraFixIsUsable = !location.hasAccuracy() || location.accuracy <= 75f
                    val userRecentlyMovedMap = System.currentTimeMillis() - lastUserMapInteractionAtMillis < 8_000L
                    val shouldMoveCamera = cameraFixIsUsable && (navigating || !userRecentlyMovedMap) && (
                        previousCameraFix == null ||
                        distanceFromCamera >= (if (navigating) 1f else 12f) ||
                        nowForCamera - lastDriverCameraMoveAtMillis >= if (navigating) 900L else 3000L
                    )
                    if (shouldMoveCamera) {
                        animateDriverMapMotion(location)
                        if (activeRoutePoints.size >= 2) {
                            mapView?.controller?.setZoom(if (navigating) 18.0 else 17.5)
                        }
                    } else {
                        if (navigating && activeRoutePoints.size >= 2) updateSingleRouteDirectionArrow(location)
                        mapView?.invalidate()
                    }
                }
                val uid = driverUid ?: return
                val syncNow = System.currentTimeMillis()

                // Public map markers do not need a Firestore write for every 2-second GPS fix.
                // A 10-second cadence cuts map-listener reads substantially while local GPS stays fast.
                if (syncNow - lastPublicLocationSyncAtMillis >= 10_000L) {
                    lastPublicLocationSyncAtMillis = syncNow
                    FirebaseFirestore.getInstance().collection("drivers").document(uid).update(
                        mapOf(
                            "location" to mapOf("latitude" to location.latitude, "longitude" to location.longitude),
                            "latitude" to location.latitude,
                            "longitude" to location.longitude,
                            "locationUpdatedAt" to FieldValue.serverTimestamp()
                        )
                    ).addOnFailureListener { error ->
                        runOnUiThread {
                            if (::firebaseStatus.isInitialized && driverOnline) {
                                firebaseStatus.text = "Sürücü GPS kaydı başarısız: " +
                                    (error.localizedMessage ?: "Firestore yazma hatası")
                            }
                        }
                    }
                    publishPublicDriverLocation(location)
                }

                activeRideId?.let { rideId ->
                    // Keep the passenger's active-trip marker fresher than the public map.
                    if (syncNow - lastRideLocationSyncAtMillis >= 5_000L) {
                        lastRideLocationSyncAtMillis = syncNow
                        sendDriverLocationToRide(rideId, location)
                    }
                    // During an active trip, add real GPS distance to the persistent trip odometer.
                    if (rideDistanceTrackingActive && syncNow - lastRideDistanceSyncAtMillis >= 5_000L) {
                        lastRideDistanceSyncAtMillis = syncNow
                        val previousFix = lastRideDistanceFix
                        if (previousFix != null) {
                            val meters = previousFix.distanceTo(location)
                            if (meters in 2f..300f) {
                                FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
                                    .update("actualDistanceKm", FieldValue.increment(meters.toDouble() / 1000.0))
                            }
                        }
                        lastRideDistanceFix = Location(location)
                    }
                    // Arrival detection still runs on every local GPS fix (not throttled).
                    checkPickupArrivalProximity(rideId, location)
                    if (rideDistanceTrackingActive) checkAndRerouteActiveTrip(location)
                }
            }
        }
        locationListener = listener
        var gpsUpdatesStarted = false
        var networkUpdatesStarted = false
        // Register both providers: network gives an early coarse fix while satellite GPS warms up.
        try {
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 3f, listener)
                networkUpdatesStarted = true
            }
        } catch (_: SecurityException) {
            // Permission may have changed while the screen was open.
        } catch (_: Exception) {
            // Continue and try satellite GPS independently.
        }
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener)
                gpsUpdatesStarted = true
            }
        } catch (_: SecurityException) {
            // Fine permission may not be granted; network location can still work.
        } catch (_: Exception) {
            // Network provider remains active if available.
        }
        if (!gpsUpdatesStarted && !networkUpdatesStarted) {
            locationListener = null
            scheduleDriverGpsRecovery(10_000L)
            return
        }
        scheduleDriverGpsWatchdog()
        try {
            val gpsLast = try { manager.getLastKnownLocation(LocationManager.GPS_PROVIDER) } catch (_: Exception) { null }
            val networkLast = try { manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) } catch (_: Exception) { null }
            val last = listOfNotNull(gpsLast, networkLast)
                .filter { (System.currentTimeMillis() - it.time).coerceAtLeast(0L) <= 120_000L }
                .maxByOrNull { it.time }
            if (last != null) {
                lastDriverLocation = Location(last)
                publishPublicDriverLocation(last)
                runOnUiThread {
                    mapView?.controller?.animateTo(OsmGeoPoint(last.latitude, last.longitude))
                    mapView?.invalidate()
                    firebaseStatus.text = "Konum alındı. GPS hassasiyeti iyileştiriliyor..."
                }
                activeRideId?.let { rideId ->
                    sendDriverLocationToRide(rideId, last)
                    checkPickupArrivalProximity(rideId, last)
                }
            }
        } catch (_: SecurityException) {
            if (!gpsUpdatesStarted) {
                locationListener = null
                firebaseStatus.text = "Konum izni verilmedi."
            }
        } catch (_: Exception) {
            // Son bilinen konum alınamasa da canlı konum güncellemeleri çalışmaya devam eder.
        }
    }

    // Publish the driver's current GPS fix to the active ride document.
    // The customer map listens to this exact field on rideRequests.
    private fun sendDriverLocationToRide(rideId: String, location: Location) {
        FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
            .update(
                mapOf(
                    "driverLocation" to mapOf(
                        "latitude" to location.latitude,
                        "longitude" to location.longitude
                    ),
                    "driverLocationUpdatedAt" to FieldValue.serverTimestamp()
                )
            )
            .addOnFailureListener { error ->
                runOnUiThread {
                    firebaseStatus.text = "Müşteri haritasına konum gönderilemedi: ${error.localizedMessage}"
                }
            }
    }

    private fun publishPublicDriverLocation(location: Location) {
        val uid = driverUid ?: return
        if (!driverOnline || !hasLocationPermission()) return

        // Yolcu haritasının dinlediği ortak konum belgesini ayrı ve açıkça doğrula.
        // Merge, bu belgeye ileride eklenecek alanların yanlışlıkla silinmesini önler.
        FirebaseFirestore.getInstance().collection("publicDriverLocations").document(uid)
            .set(mapOf(
                "isOnline" to true,
                "latitude" to location.latitude,
                "longitude" to location.longitude,
                "updatedAt" to FieldValue.serverTimestamp()
            ))
            .addOnSuccessListener {
                if (driverOnline && driverUid == uid && ::firebaseStatus.isInitialized) {
                    runOnUiThread {
                        firebaseStatus.text = "Konum yolcu haritasına gönderildi."
                    }
                }
            }
            .addOnFailureListener { error ->
                // Bir sonraki GPS örneğinde yeniden dene; hatayı sürücü ekranında açıkça göster.
                lastPublicLocationSyncAtMillis = 0L
                runOnUiThread {
                    if (::firebaseStatus.isInitialized) {
                        firebaseStatus.text = "Yolcu haritasına konum gönderilemedi: " +
                            (error.localizedMessage ?: "Sunucu bağlantısını kontrol edin")
                    }
                }
            }
    }

    private fun clearPublicDriverLocation() {
        val uid = driverUid ?: return
        FirebaseFirestore.getInstance().collection("publicDriverLocations").document(uid).delete()
    }
    private fun stopDriverLocationUpdates() {
        driverGpsWatchdogRunnable?.let { driverGpsRecoveryHandler.removeCallbacks(it) }
        driverGpsWatchdogRunnable = null
        lastDriverLocationReceivedAtMillis = 0L
        driverGpsRecoveryRunnable?.let { driverGpsRecoveryHandler.removeCallbacks(it) }
        driverGpsRecoveryRunnable = null
        val listener = locationListener
        if (listener != null) {
            try { locationManager?.removeUpdates(listener) } catch (_: Exception) { }
        }
        locationListener = null
    }

    // GPS sağlayıcısı açık görünse bile Android bazen konum callback'lerini sessizce durdurabilir.
    // Çevrimiçi sürücüde 45 saniye yeni konum gelmezse sağlayıcıları güvenli biçimde yeniden bağla.
    private fun scheduleDriverGpsWatchdog() {
        driverGpsWatchdogRunnable?.let { driverGpsRecoveryHandler.removeCallbacks(it) }
        val watchdog = object : Runnable {
            override fun run() {
                if (!driverOnline || !hasLocationPermission()) {
                    driverGpsWatchdogRunnable = null
                    return
                }
                val lastFixAt = lastDriverLocationReceivedAtMillis
                val stale = lastFixAt == 0L || System.currentTimeMillis() - lastFixAt > 45_000L
                if (stale) {
                    runOnUiThread {
                        if (::firebaseStatus.isInitialized) {
                            firebaseStatus.text = "GPS bağlantısı yenileniyor. Konum hizmetini ve cihazın konum iznini kontrol edin."
                        }
                    }
                    stopDriverLocationUpdates()
                    startDriverLocationUpdates()
                    return
                }
                driverGpsWatchdogRunnable = this
                driverGpsRecoveryHandler.postDelayed(this, 20_000L)
            }
        }
        driverGpsWatchdogRunnable = watchdog
        driverGpsRecoveryHandler.postDelayed(watchdog, 20_000L)
    }

    private fun scheduleDriverGpsRecovery(delayMillis: Long = 10_000L) {
        if (!driverOnline || !hasLocationPermission()) return
        driverGpsRecoveryRunnable?.let { driverGpsRecoveryHandler.removeCallbacks(it) }
        val retry = Runnable {
            driverGpsRecoveryRunnable = null
            if (driverOnline && locationListener == null && hasLocationPermission()) {
                startDriverLocationUpdates()
            }
        }
        driverGpsRecoveryRunnable = retry
        driverGpsRecoveryHandler.postDelayed(retry, delayMillis)
    }

    private fun ensureRideNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val channel = NotificationChannel(
            RIDE_CHANNEL_ID,
            "Yeni müşteri çağrıları",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Yeni taksi çağrılarında sesli ve titreşimli uyarı"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 700, 300, 700, 300, 1200)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), audioAttributes)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        val cancellationAudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val routeUpdatedChannel = NotificationChannel(
            ROUTE_UPDATED_CHANNEL_ID,
            "Yolcu rota değişikliği",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Yolcu varış noktasını değiştirdiğinde sürücüye sesli bildirim"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 150, 350)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), cancellationAudioAttributes)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        val cancellationChannel = NotificationChannel(
            CANCELLATION_CHANNEL_ID,
            "Yolculuk iptal uyarıları",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Müşteri yolculuğu iptal ettiğinde sesli ve titreşimli uyarı"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 250, 500, 250, 900)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                cancellationAudioAttributes
            )
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(channel, cancellationChannel, routeUpdatedChannel)
        )
    }

    private fun showIncomingRideNotification(rideId: String, destination: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return

        val openApp = PendingIntent.getActivity(
            this,
            rideId.hashCode(),
            Intent(this, IncomingRideActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(IncomingRideActivity.EXTRA_RIDE_ID, rideId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, RIDE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("MERSİGO • YENİ YOLCULUK")
            .setContentText("Varış noktası: $destination")
            .setStyle(NotificationCompat.BigTextStyle()
                .setBigContentTitle("Yeni müşteri çağrısı")
                .bigText("Yeni yolculuk isteği var.\\nVarış noktası: $destination\\nÇağrıyı görüntülemek ve yanıtlamak için dokun."))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(Color.rgb(23, 54, 93))
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openApp)
            .setFullScreenIntent(openApp, true)
            .setTimeoutAfter(60_000L)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .build()
        getSystemService(NotificationManager::class.java).notify(rideId.hashCode(), notification)
    }

    private fun showCustomerCancellationNotification(rideId: String) {
        playCustomerCancellationAlert()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return

        val openApp = PendingIntent.getActivity(
            this,
            rideId.hashCode() xor 0x43414E,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CANCELLATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("⚠ YOLCU YOLCULUĞU İPTAL ETTİ")
            .setContentText("Aktif taksi çağrısı müşteri tarafından iptal edildi.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("DİKKAT: Müşteri yolculuğu iptal etti. Bu çağrı artık aktif değil."))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(rideId.hashCode() xor 0x43414E, notification)
    }

    private fun playCustomerCancellationAlert() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(applicationContext, uri) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) ringtone.isLooping = false
            ringtone.play()
        } catch (_: Exception) { }
    }

    private fun startIncomingRideRingtone() {
        if (incomingRideAudioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING) {
            startIncomingRideFlash()
            return
        }
        startIncomingRideFlash()
        try {
            // Yeni, daha net ayırt edilen altı notalı çift vuruşlu çağrı melodisi.
            val sampleRate = 44100
            val noteDuration = 0.24
            val phraseDuration = noteDuration * 6.0
            val sampleCount = (sampleRate * phraseDuration).toInt()
            val samples = ShortArray(sampleCount)
            val notes = doubleArrayOf(783.99, 1046.50, 1318.51, 1046.50, 987.77, 1567.98)
            for (i in samples.indices) {
                val t = i.toDouble() / sampleRate
                val localTime = t % noteDuration
                val noteIndex = (t / noteDuration).toInt().coerceIn(0, notes.lastIndex)
                val frequency = notes[noteIndex]
                val attack = (localTime / 0.012).coerceIn(0.0, 1.0)
                val release = ((noteDuration - localTime) / 0.045).coerceIn(0.0, 1.0)
                val envelope = attack * release
                val bellDecay = kotlin.math.exp(-localTime * 4.2)
                val fundamental = kotlin.math.sin(2.0 * Math.PI * frequency * t)
                val brightPartial = kotlin.math.sin(2.0 * Math.PI * frequency * 2.76 * t) * 0.30 * bellDecay
                val sparkle = kotlin.math.sin(2.0 * Math.PI * frequency * 4.08 * t) * 0.11 * bellDecay
                val value = ((fundamental * 0.78 + brightPartial + sparkle) * envelope * 27000.0).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                samples[i] = value.toShort()
            }
            val audioFormat = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            incomingRideAudioTrack = AudioTrack.Builder()
                .setAudioAttributes(audioAttributes)
                .setAudioFormat(audioFormat)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build().also { track ->
                    track.write(samples, 0, samples.size)
                    track.setLoopPoints(0, samples.size, -1)
                    track.play()
                }
        } catch (_: Exception) {
            firebaseStatus.text = "Çağrı sesi başlatılamadı; telefonun ses düzeyini kontrol et."
        }
    }

    private fun startIncomingRideFlash() {
        val flash = incomingRideFlashView ?: return
        flash.visibility = View.VISIBLE
        if (incomingRideFlashAnimator?.isRunning == true) return
        incomingRideFlashAnimator = ValueAnimator.ofFloat(0.35f, 1f).apply {
            duration = 520L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { animation -> flash.alpha = animation.animatedValue as Float }
            start()
        }
    }

    private fun stopIncomingRideRingtone() {
        try { incomingRideRingtone?.stop() } catch (_: Exception) { }
        incomingRideRingtone = null
        try {
            incomingRideAudioTrack?.apply {
                pause()
                flush()
                release()
            }
        } catch (_: Exception) { }
        incomingRideAudioTrack = null
        incomingRideFlashAnimator?.cancel()
        incomingRideFlashAnimator = null
        incomingRideFlashView?.apply {
            alpha = 1f
            visibility = View.GONE
        }
    }

    private fun navigationStepText(type: String, modifier: String, roadName: String): String {
        val road = roadName.takeIf { it.isNotBlank() }?.let { " $it yönünde" }.orEmpty()
        return when (type.lowercase(Locale.ROOT)) {
            "depart" -> "Yola çıkın$road."
            "arrive" -> "Varış noktasına ulaştınız."
            "turn" -> when (modifier.lowercase(Locale.ROOT)) {
                "left" -> "Sola dönün$road."
                "right" -> "Sağa dönün$road."
                "slight left" -> "Hafif sola dönün$road."
                "slight right" -> "Hafif sağa dönün$road."
                "sharp left" -> "Keskin şekilde sola dönün$road."
                "sharp right" -> "Keskin şekilde sağa dönün$road."
                "uturn" -> "U dönüşü yapın$road."
                else -> "Dönüşe hazırlanın$road."
            }
            "continue", "new name" -> "Düz devam edin$road."
            "merge" -> "Yola katılın$road."
            "fork" -> when (modifier.lowercase(Locale.ROOT)) {
                "left" -> "Yol ayrımında soldan devam edin$road."
                "right" -> "Yol ayrımında sağdan devam edin$road."
                else -> "Yol ayrımında yönünüzü takip edin$road."
            }
            "on ramp" -> "Bağlantı yoluna girin$road."
            "off ramp" -> "Çıkış yoluna girin$road."
            "roundabout", "rotary" -> when (modifier.lowercase(Locale.ROOT)) {
                "left" -> "Dönel kavşakta sola ilerleyin$road."
                "right" -> "Dönel kavşakta sağa ilerleyin$road."
                else -> "Dönel kavşağa girin$road."
            }
            else -> "Rotayı takip edin$road."
        }
    }

    private fun updateNavigationVoice(location: Location) {
        if (externalNavigationActive || !navigationVoiceEnabled || !navigationVoiceReady || !navigationGuidanceActive || navigationInstructions.isEmpty()) return
        val instruction = navigationInstructions.firstOrNull { !it.announcedTurn } ?: return
        val distance = FloatArray(1)
        Location.distanceBetween(
            location.latitude, location.longitude,
            instruction.latitude, instruction.longitude, distance
        )
        val meters = distance[0]
        when {
            meters <= 30f && !instruction.announcedTurn -> {
                speakNavigation(instruction.text)
                instruction.announcedTurn = true
            }
            meters <= 100f && !instruction.announced100m -> {
                speakNavigation("100 metre kaldı.")
                instruction.announced100m = true
            }
            meters <= 200f && !instruction.announced200m -> {
                speakNavigation("200 metre kaldı.")
                instruction.announced200m = true
            }
        }
    }

    private fun watchDriverChatUnread(rideId: String) {
        if (driverChatUnreadRideId == rideId && driverChatUnreadListener != null) return
        driverChatUnreadListener?.remove()
        driverChatUnreadRideId = rideId
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        driverChatUnreadListener = FirebaseFirestore.getInstance()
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
                updateDriverMessageBadge(unread)
            }
    }

    private fun updateDriverMessageBadge(count: Int) {
        val badge = driverMessageBadge ?: return
        if (count <= 0) {
            badge.visibility = View.GONE
            return
        }
        badge.text = if (count > 9) "9+" else count.toString()
        badge.visibility = View.VISIBLE
    }

    private fun updateNavigationBanner(location: Location) {
        if (!rideFocusModeActive || !navigationGuidanceActive) return
        val next = navigationInstructions.firstOrNull { !it.announcedTurn }
        if (next == null) {
            navigationGuidanceArrow?.text = "↑"
            navigationGuidanceInstruction?.text = "ROTAYI TAKİP EDİN"
            navigationGuidanceRoad?.text = "Güzergâh bilgisi güncelleniyor"
            navigationGuidanceDistance?.text = ""
            return
        }
        val distance = FloatArray(1)
        Location.distanceBetween(
            location.latitude, location.longitude,
            next.latitude, next.longitude, distance
        )
        val meters = distance[0].toInt().coerceAtLeast(0)
        val modifier = next.modifier.lowercase(Locale.ROOT)
        val arrow = when {
            next.maneuverType == "roundabout" || next.maneuverType == "rotary" -> "⟳"
            modifier.contains("uturn") -> "↶"
            modifier.contains("left") -> "↰"
            modifier.contains("right") -> "↱"
            next.maneuverType == "fork" -> "⑂"
            else -> "↑"
        }
        navigationGuidanceArrow?.text = arrow
        navigationGuidanceInstruction?.text = next.text
            .replace(".", "")
            .uppercase(Locale("tr", "TR"))
        navigationGuidanceRoad?.text = next.roadName.ifBlank { "Yol adı belirtilmemiş" }
        navigationGuidanceDistance?.text = if (meters >= 1000) {
            String.format(Locale("tr", "TR"), "%.1f km", meters / 1000f)
        } else {
            "$meters m"
        }
    }

    private fun clearRouteDirectionArrows(markers: MutableList<OsmMarker>) {
        markers.forEach { mapView?.overlays?.remove(it) }
        markers.clear()
    }

    // Tek yön oku: sabit güzergâh boyunca çoğaltılmaz; GPS konumuyla birlikte ilerler.
    private fun addRouteDirectionArrows(points: List<OsmGeoPoint>, markers: MutableList<OsmMarker>) {
        clearRouteDirectionArrows(markers)
        val location = lastDriverLocation ?: return
        updateSingleRouteDirectionArrow(location)
    }

    private var lastSnappedRouteIndex = 0

    // Tek yön kaynağı: hareket ederken filtrelenmiş GPS rotası, dururken telefon pusulası.
    // Rota geometrisinden tahmini yön almak, araç durduğunda okun ters yöne sıçramasını önler.
    private fun navigationBearing(location: Location): Float {
        if (location.hasBearing() && location.speed >= 1.2f) {
            return smoothedDriverBearing ?: location.bearing
        }
        return driverCompassAzimuth
    }

    // GPS noktaları arasındaki hareketi kare kare yumuşatır; her yeni fix önceki
    // kamera animasyonunu kesip sıçrama oluşturmaz.
    private fun animateDriverMapMotion(target: Location) {
        val map = mapView ?: return
        val from = renderedDriverLocation ?: lastDriverCameraLocation ?: target
        driverMotionAnimator?.cancel()
        val startLat = from.latitude
        val startLon = from.longitude
        val endLat = target.latitude
        val endLon = target.longitude
        val startHeading = renderedDriverBearing ?: navigationBearing(target)
        val endHeading = navigationBearing(target)
        val headingDelta = ((endHeading - startHeading + 540f) % 360f) - 180f
        val duration = (target.time - from.time).coerceIn(450L, 1100L)
        driverMotionAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            addUpdateListener { animator ->
                val fraction = animator.animatedValue as Float
                val frame = Location(target).apply {
                    latitude = startLat + (endLat - startLat) * fraction
                    longitude = startLon + (endLon - startLon) * fraction
                    bearing = (startHeading + headingDelta * fraction + 360f) % 360f
                }
                renderedDriverLocation = frame
                lastDriverLocation = Location(frame)
                renderedDriverBearing = frame.bearing
                if (rideFocusModeActive) map.setMapOrientation(-frame.bearing)
                map.controller.setCenter(OsmGeoPoint(frame.latitude, frame.longitude))
                val frameTime = System.currentTimeMillis()
                if (rideFocusModeActive && activeRoutePoints.size >= 2 &&
                    frameTime - lastRouteProgressRenderAtMillis >= 70L) {
                    lastRouteProgressRenderAtMillis = frameTime
                    updateSingleRouteDirectionArrow(frame)
                }
                map.invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    renderedDriverLocation = Location(target)
                    lastDriverLocation = Location(target)
                    renderedDriverBearing = endHeading
                    lastDriverCameraLocation = Location(target)
                    lastDriverCameraMoveAtMillis = System.currentTimeMillis()
                }
            })
            start()
        }
    }

    // Rota ilerlemesini en yakın noktaya değil, en yakın çizgi parçasına oturt.
    // Böylece GPS animasyonu sırasında mavi çizginin başlangıcı da kesintisiz kayar.
    private fun updateSingleRouteDirectionArrow(location: Location) {
        clearRouteDirectionArrows(activeRouteArrowMarkers)
        val points = activeRoutePoints
        if (points.size < 3) return

        val first = (lastSnappedRouteIndex - 1).coerceAtLeast(0)
        val last = (lastSnappedRouteIndex + 100).coerceAtMost(points.lastIndex - 1)
        val cosLat = kotlin.math.cos(Math.toRadians(location.latitude)).coerceAtLeast(0.01)
        var nearestSegment = -1
        var nearestDistance = Float.MAX_VALUE
        var projectedLat = location.latitude
        var projectedLon = location.longitude

        for (i in first..last) {
            val a = points[i]
            val b = points[i + 1]
            val ax = (a.longitude - location.longitude) * 111_320.0 * cosLat
            val ay = (a.latitude - location.latitude) * 110_540.0
            val bx = (b.longitude - location.longitude) * 111_320.0 * cosLat
            val by = (b.latitude - location.latitude) * 110_540.0
            val dx = bx - ax
            val dy = by - ay
            val lengthSquared = dx * dx + dy * dy
            val t = if (lengthSquared <= 0.0001) 0.0
                else (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val distance = kotlin.math.hypot(px, py).toFloat()
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearestSegment = i
                projectedLat = location.latitude + py / 110_540.0
                projectedLon = location.longitude + px / (111_320.0 * cosLat)
            }
        }
        if (nearestSegment < 0 || nearestDistance > 65f) return
        lastSnappedRouteIndex = maxOf(lastSnappedRouteIndex, nearestSegment)
        val startIndex = lastSnappedRouteIndex.coerceAtMost(points.lastIndex - 1)
        val remaining = ArrayList<OsmGeoPoint>(points.size - startIndex)
        remaining.add(OsmGeoPoint(projectedLat, projectedLon))
        remaining.addAll(points.drop(startIndex + 1))
        if (remaining.size >= 2) {
            activeRouteLine?.setPoints(remaining)
            activeRouteLineHalo?.setPoints(remaining)
        }
    }

    private fun createRouteArrowIcon(bearing: Float): Bitmap {
        val size = dp(42).coerceAtLeast(38)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = size / 32f
        canvas.save()
        canvas.scale(scale, scale)
        canvas.rotate(bearing, 16f, 16f)
        val arrow = Path().apply {
            moveTo(16f, 3f)
            lineTo(27f, 27f)
            lineTo(16f, 21f)
            lineTo(5f, 27f)
            close()
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(46, 139, 255)
            style = Paint.Style.FILL
        }
        canvas.drawPath(arrow, outline)
        canvas.drawPath(arrow, fill)
        canvas.restore()
        return bitmap
    }

    private fun speakNavigation(message: String) {
        if (externalNavigationActive || !navigationVoiceEnabled || !navigationVoiceReady) return
        navigationTts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "nav_" + System.currentTimeMillis())
    }

    private fun announceRideSafetyOnce(rideId: String) {
        if (rideId.isBlank()) return
        val prefs = getSharedPreferences("navigation_voice", MODE_PRIVATE)
        // v2 anahtarı, eski sürümde ses doğrulanmadan kaydedilmiş uyarıları yeniden güvenilir biçimde ele alır.
        val key = "safety_announced_v2_$rideId"
        if (prefs.getBoolean(key, false)) return
        if (externalNavigationActive || !navigationVoiceReady) {
            pendingSafetyAnnouncementRideId = rideId
            return
        }
        Toast.makeText(this, "Lütfen emniyet kemerinizi takın.", Toast.LENGTH_LONG).show()
        val result = navigationTts?.speak(
            "Can güvenliğiniz için lütfen emniyet kemerinizi takınız.",
            TextToSpeech.QUEUE_FLUSH,
            null,
            "ride_safety_$rideId"
        ) ?: TextToSpeech.ERROR
        if (result == TextToSpeech.SUCCESS) {
            prefs.edit().putBoolean(key, true).apply()
        } else {
            pendingSafetyAnnouncementRideId = rideId
        }
    }

    private fun clearNavigationVoice() {
        clearRouteDirectionArrows(activeRouteArrowMarkers)
        navigationInstructions.clear()
        pendingSafetyAnnouncementRideId = null
        navigationGuidanceBanner?.visibility = View.GONE
        googleMapsButton?.visibility = View.GONE
        navigationTts?.stop()
    }

    // Start turn-by-turn navigation in Google Maps while keeping the MERSİGO map active in the app.
    private fun openGoogleMapsNavigation(latitude: Double, longitude: Double) {
        externalNavigationActive = true
        navigationTts?.stop()
        val googleNavigation = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("google.navigation:q=$latitude,$longitude&mode=d")
        ).setPackage("com.google.android.apps.maps")
        try {
            startActivity(googleNavigation)
        } catch (_: Exception) {
            try {
                val webNavigation = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$latitude,$longitude&travelmode=driving")
                )
                startActivity(webNavigation)
            } catch (_: Exception) {
                externalNavigationActive = false
                Toast.makeText(this, "Google Haritalar açılamadı. Uygulamanın yüklü olduğunu kontrol edin.", Toast.LENGTH_LONG).show()
            }
        }
    }

    // When GPS leaves the active road line, request a fresh route from the real position.
    // Checks are throttled to avoid network traffic and GPS drift causing repeated reroutes.
    private fun checkAndRerouteActiveTrip(location: Location) {
        val targetLat = activeNavigationTargetLat ?: return
        val targetLon = activeNavigationTargetLon ?: return
        val now = System.currentTimeMillis()
        if (now - lastOffRouteCheckAtMillis < 8_000L) return
        lastOffRouteCheckAtMillis = now
        if (now - lastOffRouteRerouteAtMillis < 20_000L) return
        val route = activeRoutePoints
        if (route.size < 2) return

        var nearestRouteDistance = Float.MAX_VALUE
        val result = FloatArray(1)
        for (point in route) {
            Location.distanceBetween(location.latitude, location.longitude, point.latitude, point.longitude, result)
            if (result[0] < nearestRouteDistance) nearestRouteDistance = result[0]
            if (nearestRouteDistance <= 65f) break
        }
        if (nearestRouteDistance <= 65f) return
        val previousRerouteOrigin = lastRerouteOrigin
        if (previousRerouteOrigin != null && previousRerouteOrigin.distanceTo(location) < 35f) return

        lastOffRouteRerouteAtMillis = now
        lastRerouteOrigin = Location(location)
        runOnUiThread { firebaseStatus.text = "Güzergâhtan ayrıldın. Yeni yol hesaplanıyor..." }
        drawActiveRoadRoute(location.latitude, location.longitude, targetLat, targetLon, fitEntireRoute = false)
    }

    // Draw the latest road route and fit its complete geometry into the map viewport.
    private fun drawActiveRoadRoute(startLat: Double, startLon: Double, endLat: Double, endLon: Double, fitEntireRoute: Boolean = true) {
        val requestId = ++activeRouteRequestId
        Thread {
            try {
                val url = "https://router.project-osrm.org/route/v1/driving/$startLon,$startLat;$endLon,$endLat?overview=full&geometries=geojson&steps=true&alternatives=3"
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "MezitliTaksiDriver/1.0")
                }
                val body = try { connection.inputStream.bufferedReader().use { it.readText() } } finally { connection.disconnect() }
                val root = org.json.JSONObject(body)
                val routes = root.optJSONArray("routes") ?: return@Thread
                if (routes.length() == 0) return@Thread
                val route = routes.getJSONObject(0)
                val coordinates = route.getJSONObject("geometry").getJSONArray("coordinates")
                // OSRM alternatiflerini ana rotadan ayrı tut; yalnız alternatif yollar sarı çizilir.
                val alternativeRoutePoints = mutableListOf<List<OsmGeoPoint>>()
                for (routeIndex in 1 until routes.length()) {
                    val alternativeCoordinates = routes.getJSONObject(routeIndex)
                        .optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    val alternativePoints = ArrayList<OsmGeoPoint>(alternativeCoordinates.length())
                    for (pointIndex in 0 until alternativeCoordinates.length()) {
                        val pair = alternativeCoordinates.optJSONArray(pointIndex) ?: continue
                        if (pair.length() >= 2) {
                            alternativePoints.add(OsmGeoPoint(pair.getDouble(1), pair.getDouble(0)))
                        }
                    }
                    if (alternativePoints.size >= 2) alternativeRoutePoints.add(alternativePoints)
                }
                val parsedInstructions = mutableListOf<NavigationInstruction>()
                val legs = route.optJSONArray("legs")
                if (legs != null) {
                    for (legIndex in 0 until legs.length()) {
                        val steps = legs.getJSONObject(legIndex).optJSONArray("steps") ?: continue
                        for (stepIndex in 0 until steps.length()) {
                            val step = steps.getJSONObject(stepIndex)
                            val maneuver = step.optJSONObject("maneuver") ?: continue
                            val maneuverLocation = maneuver.optJSONArray("location") ?: continue
                            if (maneuverLocation.length() < 2) continue
                            val type = maneuver.optString("type")
                            val modifier = maneuver.optString("modifier")
                            val roadName = step.optString("name")
                            if (type == "arrive") continue
                            parsedInstructions.add(
                                NavigationInstruction(
                                    maneuverLocation.getDouble(1),
                                    maneuverLocation.getDouble(0),
                                    navigationStepText(type, modifier, roadName),
                                    roadName,
                                    type,
                                    modifier
                                )
                            )
                        }
                    }
                }
                val points = ArrayList<OsmGeoPoint>(coordinates.length())
                for (i in 0 until coordinates.length()) {
                    val pair = coordinates.getJSONArray(i)
                    points.add(OsmGeoPoint(pair.getDouble(1), pair.getDouble(0)))
                }
                runOnUiThread {
                    if (requestId != activeRouteRequestId) return@runOnUiThread
                    activeRoutePoints = points
                    lastSnappedRouteIndex = 0
                    clearRouteDirectionArrows(activeRouteArrowMarkers)
                    navigationInstructions.clear()
                    navigationInstructions.addAll(parsedInstructions)
                    activeRouteLine?.let { mapView?.overlays?.remove(it) }
                    activeRouteLineHalo?.let { mapView?.overlays?.remove(it) }
                    activeAlternativeRouteLines.forEach { mapView?.overlays?.remove(it) }
                    activeAlternativeRouteLines.clear()
                    // Ana güzergâh dışındaki OSRM alternatifleri sarı, ana rota mavi gösterilir.
                    alternativeRoutePoints.forEach { alternativePoints ->
                        val alternativeLine = Polyline().apply {
                            setPoints(alternativePoints)
                            outlinePaint.color = Color.rgb(255, 193, 7)
                            outlinePaint.strokeWidth = dp(4).toFloat()
                            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                            outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                            outlinePaint.isAntiAlias = true
                        }
                        activeAlternativeRouteLines.add(alternativeLine)
                        mapView?.overlays?.add(alternativeLine)
                    }
                    // Güzergâh tek katmanlı, kesintisiz mavi çizgi olarak gösterilir; siyah halo/kenarlık yoktur.
                    val line = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.rgb(46, 139, 255)
                        outlinePaint.strokeWidth = dp(5).toFloat()
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                        outlinePaint.isAntiAlias = true
                    }
                    activeRouteLineHalo = null
                    activeRouteLine = line
                    mapView?.overlays?.add(line)
                    addRouteDirectionArrows(points, activeRouteArrowMarkers)
                    if (points.size >= 2) {
                        if (fitEntireRoute) {
                            mapView?.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), true, dp(56))
                        } else {
                            mapView?.post {
                                mapView?.controller?.animateTo(OsmGeoPoint(startLat, startLon))
                                mapView?.controller?.setZoom(18.5)
                            }
                        }
                    }
                    mapView?.invalidate()
                }
            } catch (_: Exception) { }
        }.start()
    }

    private fun schedulePendingRideListenerRetry(error: com.google.firebase.firestore.FirebaseFirestoreException) {
        pendingRidesListener?.remove()
        pendingRidesListener = null
        if (!driverOnline) return
        when (error.code) {
            com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED,
            com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAUTHENTICATED,
            com.google.firebase.firestore.FirebaseFirestoreException.Code.INVALID_ARGUMENT,
            com.google.firebase.firestore.FirebaseFirestoreException.Code.FAILED_PRECONDITION -> {
                // Yetki, oturum veya eksik indeks hatalarını tekrar tekrar sorgulama.
                firebaseStatus.text = "Çağrı bağlantısı kurulamadı: ${error.localizedMessage}"
                return
            }
            else -> Unit
        }
        pendingRideRetryRunnable?.let { pendingRideRetryHandler.removeCallbacks(it) }
        val delayMillis = (5_000L shl pendingRideRetryAttempt.coerceIn(0, 4)).coerceAtMost(60_000L)
        pendingRideRetryAttempt = (pendingRideRetryAttempt + 1).coerceAtMost(5)
        pendingRideRetryRunnable = Runnable {
            pendingRideRetryRunnable = null
            if (!driverOnline || pendingRidesListener != null) return@Runnable
            if (!hasValidatedInternetConnection()) {
                schedulePendingRideListenerRetry(error)
                return@Runnable
            }
            listenForPendingRides()
        }.also { pendingRideRetryHandler.postDelayed(it, delayMillis) }
    }

    private fun cancelPendingRideListenerRetry() {
        pendingRideRetryRunnable?.let { pendingRideRetryHandler.removeCallbacks(it) }
        pendingRideRetryRunnable = null
        pendingRideRetryAttempt = 0
    }

    private fun listenForPendingRides() {
        if (pendingRidesListener != null) return
        cancelPendingRideListenerRetry()
        // Çağrı dinleyicisinin kurulması onlineSince alanının gecikmesine bağlı olmamalı.
        // Sürücü çevrimiçiyken hedef UID + pending sorgusu doğrudan başlatılır.
        val uid = driverUid?.takeIf { it.isNotBlank() } ?: return
        pendingRideListeningStartedAtMillis = driverOnlineSinceMillis ?: System.currentTimeMillis()
        pendingRidesListener = FirebaseFirestore.getInstance().collection("rideRequests")
            .whereEqualTo("status", "pending")
            .whereEqualTo("targetDriverId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    firebaseStatus.text = "Çağrı bağlantısı yenileniyor: ${error.localizedMessage}"
                    schedulePendingRideListenerRetry(error)
                    return@addSnapshotListener
                }
                pendingRideRetryAttempt = 0
                pendingRideRetryRunnable?.let { pendingRideRetryHandler.removeCallbacks(it) }
                pendingRideRetryRunnable = null
                // Never render cached or late-arriving ride snapshots while offline
                // or while this device has no validated internet connection.
                if (!driverOnline || !hasValidatedInternetConnection()) {
                    ridesContainer.removeAllViews()
                    customerMarkers.values.forEach { mapView?.overlays?.remove(it) }
                    customerMarkers.clear()
                    mapView?.invalidate()
                    stopIncomingRideRingtone()
                    return@addSnapshotListener
                }
                ridesContainer.removeAllViews()
                // Only requests created after this online session began are eligible.
                val pendingDocuments = snapshot?.documents.orEmpty()
                // Çağrının hedef sürücüsü sorguyla zaten sınırlandırılmıştır.
                // Telefon saat farkı geçerli çağrıyı yanlışlıkla gizlemesin.
                // Süre aşımını istemci saati yerine sunucu zamanlayıcısı yönetir.
                val documents = pendingDocuments.filter { ride ->
                    ride.getString("targetDriverId") == uid
                }
                val currentPendingIds = documents.map { it.id }.toSet()
                if (hasLoadedPendingRideSnapshot) {
                    val removedPendingIds = pendingRideIds - currentPendingIds
                    removedPendingIds.forEach { removedId ->
                        FirebaseFirestore.getInstance().collection("rideRequests")
                            .document(removedId).get()
                            .addOnSuccessListener { removedRide ->
                                if (removedRide.exists() &&
                                    removedRide.getString("status") == "cancelled" &&
                                    (removedRide.getString("cancelledBy").isNullOrBlank() ||
                                     removedRide.getString("cancelledBy") == "customer")) {
                                    handleCustomerCancelledPendingRide(
                                        FirebaseFirestore.getInstance().collection("rideRequests").document(removedId)
                                    )
                                }
                            }
                    }
                } else {
                    hasLoadedPendingRideSnapshot = true
                }
                pendingRideIds.clear()
                pendingRideIds.addAll(currentPendingIds)
                customerMarkers.values.forEach { mapView?.overlays?.remove(it) }
                customerMarkers.clear()
                if (documents.isEmpty()) {
                    mapView?.invalidate()
                    stopIncomingRideRingtone()
                    ridesContainer.addView(TextView(this).apply {
                        text = "Şu anda bekleyen müşteri çağrısı yok."
                        textSize = 13f
                        setTextColor(Color.rgb(190, 207, 225))
                        setPadding(0, dp(8), 0, dp(4))
                    })
                    return@addSnapshotListener
                }
                documents.forEach { ride ->
                    if (alertedRideIds.add(ride.id)) {
                        showIncomingRideNotification(ride.id, ride.getString("destination") ?: "Belirtilmedi")
                        startIncomingRideRingtone()
                    }
                    val pickup = ride.get("pickup") as? Map<*, *>
                    val lat = pickup?.get("latitude")
                    val lon = pickup?.get("longitude")
                    val destination = ride.getString("destination") ?: "Belirtilmedi"
                    val customerName = ride.getString("customerName")?.takeIf { it.isNotBlank() } ?: "İsimsiz yolcu"
                    val pickupLat = (lat as? Number)?.toDouble()
                    val pickupLon = (lon as? Number)?.toDouble()
                    if (pickupLat != null && pickupLon != null) {
                        val marker = OsmMarker(mapView!!).apply {
                            position = OsmGeoPoint(pickupLat, pickupLon)
                            title = "Yeni müşteri çağrısı"
                            snippet = "Varış: $destination"
                            setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_BOTTOM)
                            icon = android.graphics.drawable.BitmapDrawable(resources, createMapPin(Color.rgb(0, 157, 145)))
                        }
                        customerMarkers[ride.id] = marker
                        mapView?.overlays?.add(marker)
                        if (customerMarkers.size == 1) {
                            mapView?.controller?.animateTo(marker.position)
                            mapView?.controller?.setZoom(16.5)
                        }
                    }
                    val info = TextView(this).apply {
                        text = "$customerName\nYeni yolcu çağrısı\nAlış konumu: ${lat ?: "-"}, ${lon ?: "-"}\nVarış: $destination"
                        textSize = 14f
                        setTextColor(Color.rgb(24, 31, 38))
                        setPadding(0, dp(12), 0, dp(8))
                    }
                    ridesContainer.addView(info)

                    // Kabul işlemi diğer çağrı kontrollerinden ayrı, belirgin bir premium kartta gösterilir.
                    // Firestore sorgusu yalnızca status=pending kayıtlarını dinlediği için kabul edilince
                    // bu kart otomatik kaldırılır; kabul edilen yolculuk aktif yolculuk paneline taşınır.
                    val acceptCard = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(13), dp(11), dp(13), dp(12))
                        background = GradientDrawable().apply {
                            setColor(cardSurface)
                            cornerRadius = dp(18).toFloat()
                            setStroke(dp(1), cardBorder)
                        }
                        elevation = dp(4).toFloat()
                    }
                    acceptCard.addView(TextView(this).apply {
                        text = "YENİ ÇAĞRI"
                        textSize = 11f
                        letterSpacing = .12f
                        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                        setTextColor(Color.rgb(125, 139, 156))
                        gravity = Gravity.CENTER
                    }, LinearLayout.LayoutParams(MATCH, dp(22)))
                    acceptCard.addView(TextView(this).apply {
                        text = "Yeni yolculuk talebi"
                        textSize = 12f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        setTextColor(Color.rgb(39, 52, 69))
                        gravity = Gravity.CENTER
                        setPadding(0, 0, 0, dp(2))
                    }, LinearLayout.LayoutParams(MATCH, WRAP))
                    ridesContainer.addView(acceptCard, genislik(MATCH, WRAP, dp(10)))

                    // Kabul düğmesi kaydırma alanından ayrı, parlak ve doğrudan dokunulabilir.
                    val acceptButton = TextView(this).apply {
                        text = "Yolculuğu kabul et"
                        gravity = Gravity.CENTER
                        textSize = 16f
                        letterSpacing = 0f
                        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                        setTextColor(Color.rgb(31, 43, 58))
                        setPadding(dp(12), 0, dp(12), 0)
                        background = GradientDrawable(
                            GradientDrawable.Orientation.LEFT_RIGHT,
                            intArrayOf(Color.rgb(255, 218, 76), Color.rgb(255, 178, 35), Color.rgb(255, 218, 76))
                        ).apply {
                            cornerRadius = dp(14).toFloat()
                            setStroke(dp(1), Color.rgb(239, 207, 124))
                        }
                        elevation = dp(2).toFloat()
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Yolculuğu kabul et"
                        setOnClickListener {
                            isEnabled = false
                            alpha = 0.75f
                            acceptRide(ride.reference)
                            postDelayed({
                                isEnabled = true
                                alpha = 1f
                            }, 1800L)
                        }
                    }
                    ridesContainer.addView(acceptButton, genislik(MATCH, dp(58), dp(9)))
                    

                    val reject = Button(this).apply {
                        text = "ÇAĞRIYI REDDET"
                        isAllCaps = false
                        textSize = 15f
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                        setTextColor(Color.WHITE)
                        background = arkaPlan(Color.rgb(210, 45, 55), 14)
                        setOnClickListener { rejectRide(ride.reference) }
                    }
                    ridesContainer.addView(reject, genislik(MATCH, dp(50), dp(10)))
                }
                mapView?.invalidate()
            }
    }

    private fun handleCustomerCancelledPendingRide(
        rideRef: com.google.firebase.firestore.DocumentReference
    ) {
        getSystemService(NotificationManager::class.java).cancel(rideRef.id.hashCode())
        if (lastCustomerCancellationNotifiedId == rideRef.id) return
        lastCustomerCancellationNotifiedId = rideRef.id
        stopIncomingRideRingtone()
        showCustomerCancellationNotification(rideRef.id)
        AlertDialog.Builder(this)
            .setTitle("⚠ YOLCULUK İPTAL EDİLDİ")
            .setMessage("Müşteri çağrıyı iptal etti. Bekleyen çağrı kaldırıldı; müşteri konumu artık gösterilmiyor.")
            .setCancelable(false)
            .setPositiveButton("TAMAM", null)
            .show()
        showCustomerCancelledRideBanner(rideRef)
    }

    private fun showPassengerRouteUpdatedNotification(rideId: String, destination: String, fare: Int?) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val openApp = PendingIntent.getActivity(this, rideId.hashCode() xor 0x525445, Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val message = "Yeni varış noktası: $destination" + (fare?.let { " • Yeni ücret: $it TL" } ?: "")
        val notification = NotificationCompat.Builder(this, ROUTE_UPDATED_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle("YOLCU ROTAYI DEĞİŞTİRDİ")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()
        getSystemService(NotificationManager::class.java).notify(rideId.hashCode() xor 0x525445, notification)
    }

    private fun observeActiveRide(rideRef: com.google.firebase.firestore.DocumentReference) {
        activeRideListener?.remove()
        activeRideListener = rideRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                firebaseStatus.text = "Yolculuk durumu alınamadı: ${error.localizedMessage}"
                return@addSnapshotListener
            }
            if (snapshot == null || !snapshot.exists()) {
                firebaseStatus.text = "Aktif yolculuk kaydı bulunamadı."
                return@addSnapshotListener
            }
            val status = snapshot.getString("status")
            val routeUpdateMillis = snapshot.getTimestamp("routeUpdatedAt")?.toDate()?.time
            val observedDestination = snapshot.getString("destination").orEmpty()
            if (observedRouteRideId != rideRef.id) {
                observedRouteRideId = rideRef.id
                lastObservedRouteUpdateMillis = routeUpdateMillis
                lastObservedDestination = observedDestination
            } else {
                val previousDestination = lastObservedDestination
                val destinationChanged = previousDestination != null &&
                    observedDestination.isNotBlank() && observedDestination != previousDestination
                val updateTimeChanged = routeUpdateMillis != null &&
                    lastObservedRouteUpdateMillis != null &&
                    routeUpdateMillis != lastObservedRouteUpdateMillis
                if ((destinationChanged || updateTimeChanged) && status == "inProgress") {
                    showPassengerRouteUpdatedNotification(
                        rideRef.id,
                        observedDestination.ifBlank { "Yeni varış noktası" },
                        (snapshot.get("estimatedFare") as? Number)?.toInt()
                    )
                }
                lastObservedDestination = observedDestination
                lastObservedRouteUpdateMillis = routeUpdateMillis
            }
            if (status == "cancelled" && snapshot.getString("cancelledBy") == "customer") {
                if (lastCustomerCancellationNotifiedId != rideRef.id) {
                    lastCustomerCancellationNotifiedId = rideRef.id
                    showCustomerCancellationNotification(rideRef.id)
                    AlertDialog.Builder(this)
                        .setTitle("⚠ YOLCULUK İPTAL EDİLDİ")
                        .setMessage("Müşteri yolculuğu iptal etti. Çağrı kapatıldı; müşteri konumu ve rota kaldırıldı.")
                        .setCancelable(false)
                        .setPositiveButton("TAMAM", null)
                        .show()
                }
                showCustomerCancelledRideBanner(rideRef)
            } else {
                renderActiveRide(snapshot, rideRef)
            }
            if (status == "completed" || status == "cancelled") {
                clearSavedActiveDriverRide(rideRef.id)
                activeRideId = null
                activeRideListener?.remove()
                activeRideListener = null
            }
        }
    }

    private fun showCustomerCancelledRideBanner(
        rideRef: com.google.firebase.firestore.DocumentReference
    ) {
        // Clear the cancelled ride card, passenger marker, phone action, and route.
        customerMarkers.remove(rideRef.id)?.let { mapView?.overlays?.remove(it) }
        activeDestinationMarker?.let { mapView?.overlays?.remove(it) }
        activeDestinationMarker = null
        activeStop1Marker?.let { mapView?.overlays?.remove(it) }
        activeStop2Marker?.let { mapView?.overlays?.remove(it) }
        activeStop1Marker = null
        activeStop2Marker = null
        activeRouteLine?.let { mapView?.overlays?.remove(it) }
        activeRouteLineHalo?.let { mapView?.overlays?.remove(it) }
        activeRouteLine = null
        activeRouteLineHalo = null
        lastActiveRouteKey = null
        activeRouteRequestId++
        clearNavigationVoice()
        activeCustomerPhone = ""
        activeChatRideId = null
        driverChatUnreadListener?.remove()
        driverChatUnreadListener = null
        driverChatUnreadRideId = null
        updateDriverMessageBadge(0)
        if (::activeCallAction.isInitialized) {
            (activeCallAction.parent as? View)?.visibility = View.GONE
        }
        activeRideContainer.removeAllViews()
        activeRideContainer.visibility = View.GONE
        clearSavedActiveDriverRide(rideRef.id)
        activeRideId = null
        setRideFocusMode(false)
        firebaseStatus.text = "Yolculuk iptal edildi. Eski yolculuk bilgileri temizlendi."
        lastDriverLocation?.let { mapView?.controller?.animateTo(OsmGeoPoint(it.latitude, it.longitude)) }
        mapView?.invalidate()
    }

    // Sürücü alış noktasına 100 metre yaklaştığında "ULAŞTI" aşamasını görünür yap.
    // Bu işaret yerel tutulur; Firestore kuralları sürücünün bu ek alanı yazmasına izin vermez.
    private fun checkPickupArrivalProximity(rideId: String, location: Location) {
        if (locallyArrivalReadyRideId == rideId || cachedPickupRideId != rideId) return
        val pickupLat = cachedPickupLatitude ?: return
        val pickupLon = cachedPickupLongitude ?: return
        val distance = FloatArray(1)
        Location.distanceBetween(location.latitude, location.longitude, pickupLat, pickupLon, distance)
        if (distance[0] <= 100f && locallyArrivalReadyRideId != rideId) {
            // GPS konumu 100 metreye girer girmez gecikmesiz varış bildirimi yap.
            locallyArrivalReadyRideId = rideId
            val rideRef = FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
            markDriverArrived(rideRef, pickupLat, pickupLon, location)
        }
    }

    // Tüm aşamalarda kullanılan tek tip, büyük ve sağa kaydırmalı düğme.
    private fun addSwipeAction(
        container: LinearLayout,
        label: String,
        color: Int,
        completionThreshold: Int = 75,
        onComplete: () -> Unit
    ) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = GradientDrawable().apply {
                setColor(cardSurface)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), cardBorder)
            }
            elevation = dp(4).toFloat()
        }
        panel.addView(TextView(this).apply {
            text = "$label   ›   SAĞA KAYDIR"
            gravity = Gravity.CENTER
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.rgb(36, 52, 70))
            letterSpacing = 0.035f
            setPadding(0, dp(3), 0, dp(7))
        }, LinearLayout.LayoutParams(MATCH, dp(27)))
        val slider = android.widget.SeekBar(this).apply {
            max = 100
            progress = 0
            thumb = android.graphics.drawable.BitmapDrawable(resources, createArrivalSliderThumb(color))
            thumbOffset = dp(28)
            minHeight = dp(58)
            splitTrack = false
            progressDrawable = GradientDrawable().apply {
                setColor(Color.argb(42, Color.red(color), Color.green(color), Color.blue(color)))
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(28), 0, dp(28), 0)
            contentDescription = "$label işlemini tamamlamak için sağa kaydır"
        }
        slider.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {
                if ((seekBar?.progress ?: 0) >= completionThreshold) {
                    // Kaydırma eşiği telefon ekranlarında daha kolay tamamlanır.
                    seekBar?.isEnabled = false
                    onComplete()
                    // İşlem sunucu tarafından reddedilirse sürücü tekrar deneyebilsin.
                    seekBar?.postDelayed({
                        seekBar.isEnabled = true
                        seekBar.progress = 0
                    }, 1800L)
                } else {
                    seekBar?.progress = 0
                }
            }
        })
        panel.addView(slider, LinearLayout.LayoutParams(MATCH, dp(58)))
        container.addView(panel, genislik(MATCH, dp(96), dp(8)))
    }

    private fun addButtonAction(
        container: LinearLayout,
        label: String,
        color: Int,
        onComplete: () -> Unit
    ) {
        container.addView(Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            includeFontPadding = false
            letterSpacing = 0.045f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(29, 105, 145))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.rgb(67, 139, 174))
            }
            elevation = dp(3).toFloat()
            setOnClickListener { onComplete() }
        }, genislik(MATCH, dp(54), dp(0)))
    }

    private fun setRideActionPanelExpanded(expanded: Boolean) {
        if (rideActionPanelExpanded == expanded) return
        rideActionPanelExpanded = expanded
        val scroll = rideFocusDockScroll ?: return
        val startHeight = scroll.layoutParams.height
        val targetHeight = dp(if (expanded) 270 else 68)
        ValueAnimator.ofInt(startHeight, targetHeight).apply {
            duration = 240L
            addUpdateListener { animator ->
                val params = scroll.layoutParams
                params.height = animator.animatedValue as Int
                scroll.layoutParams = params
            }
            start()
        }
    }

    private fun setRideFocusMode(enabled: Boolean) {
        rideFocusModeActive = enabled
        if (!enabled) mapView?.setMapOrientation(0f)
        val normalVisibility = if (enabled) View.GONE else View.VISIBLE
        // Yolculukta çevrimiçi düğmesi gizlenir; başlık ve menü erişilebilir kalır.
        rideFocusTopBar?.visibility = if (enabled) View.GONE else View.VISIBLE
        navigationGuidanceBanner?.visibility = if (enabled) View.VISIBLE else View.GONE
        onlineButton.visibility = if (enabled) View.GONE else View.VISIBLE
        if (enabled) incomingRideFlashView?.visibility = View.GONE
        // Harita elle taşındığında sürüş sırasında da yeniden konumlanma düğmesi erişilebilir kalsın.
        rideFocusLocateButton?.visibility = View.VISIBLE
        firebaseStatus.visibility = normalVisibility
        // Sürüş sırasında da açma tutamacı görünür kalmalı.
        rideFocusDockHeader?.visibility = View.VISIBLE
        rideFocusDockSubtitle?.visibility = normalVisibility
        rideFocusSummaryCard?.visibility = normalVisibility
        rideFocusRequestsCard?.visibility = normalVisibility
        rideFocusBottomBar?.visibility = normalVisibility
        rideFocusDock?.setPadding(
            if (enabled) dp(10) else dp(17),
            if (enabled) dp(8) else dp(13),
            if (enabled) dp(10) else dp(17),
            if (enabled) dp(10) else dp(15)
        )
        rideFocusDockScroll?.let { scroll ->
            val params = scroll.layoutParams as? FrameLayout.LayoutParams
            if (params != null) {
                params.height = dp(if (enabled) 210 else 270)
                params.bottomMargin = if (enabled) 0 else dp(84)
                scroll.layoutParams = params
            }
        }
    }

    private fun renderActiveRide(
        snapshot: com.google.firebase.firestore.DocumentSnapshot,
        rideRef: com.google.firebase.firestore.DocumentReference
    ) {
        val status = snapshot.getString("status") ?: return
        if (status == "accepted") {
            val pickup = snapshot.get("pickup") as? Map<*, *>
            cachedPickupRideId = rideRef.id
            cachedPickupLatitude = (pickup?.get("latitude") as? Number)?.toDouble()
            cachedPickupLongitude = (pickup?.get("longitude") as? Number)?.toDouble()
            lastDriverLocation?.let { checkPickupArrivalProximity(rideRef.id, it) }
        } else if (cachedPickupRideId == rideRef.id) {
            cachedPickupRideId = null
            cachedPickupLatitude = null
            cachedPickupLongitude = null
        }
        val enteredAccepted = status == "accepted" && lastRenderedRideStatus != "accepted"
        val enteredInProgress = status == "inProgress" && lastRenderedRideStatus != "inProgress"
        lastRenderedRideStatus = status
        if (enteredAccepted) {
            val driverFix = lastDriverLocation ?: lastDriverCameraLocation
            val pickupLat = cachedPickupLatitude
            val pickupLon = cachedPickupLongitude
            if (driverFix != null && pickupLat != null && pickupLon != null &&
                driverFix.latitude in -90.0..90.0 && driverFix.longitude in -180.0..180.0 &&
                pickupLat in -90.0..90.0 && pickupLon in -180.0..180.0
            ) {
                val distanceResults = FloatArray(2)
                Location.distanceBetween(
                    driverFix.latitude, driverFix.longitude, pickupLat, pickupLon, distanceResults
                )
                val cameraZoom = when {
                    distanceResults[0] <= 150f -> 17.5
                    distanceResults[0] <= 350f -> 16.5
                    distanceResults[0] <= 800f -> 15.5
                    distanceResults[0] <= 1800f -> 14.5
                    else -> 13.5
                }
                val center = OsmGeoPoint(
                    (driverFix.latitude + pickupLat) / 2.0,
                    (driverFix.longitude + pickupLon) / 2.0
                )
                lastDriverCameraLocation = Location(driverFix)
                lastDriverCameraMoveAtMillis = System.currentTimeMillis()
                mapView?.post {
                    mapView?.setMapOrientation(0f)
                    mapView?.controller?.animateTo(center)
                    mapView?.controller?.setZoom(cameraZoom)
                    mapView?.invalidate()
                }
            }
        }
        if (status == "inProgress") announceRideSafetyOnce(rideRef.id)
        if (enteredInProgress) {
            setRideActionPanelExpanded(false)
            // Yolculuk başladığında kamerayı rotanın ortasına değil sürücünün gerçek başlangıç konumuna al.
            val startFix = lastDriverLocation ?: lastDriverCameraLocation
            if (startFix != null && startFix.latitude in -90.0..90.0 && startFix.longitude in -180.0..180.0) {
                val startPoint = OsmGeoPoint(startFix.latitude, startFix.longitude)
                lastDriverCameraLocation = Location(startFix)
                lastDriverCameraMoveAtMillis = System.currentTimeMillis()
                mapView?.post {
                    mapView?.setMapOrientation(0f)
                    mapView?.controller?.animateTo(startPoint)
                    mapView?.controller?.setZoom(18.5)
                    mapView?.invalidate()
                }
            }
        }
        if (status == "accepted" || status == "arrived") setRideActionPanelExpanded(true)
        if (status == "completed" || status == "cancelled") lastRenderedRideStatus = null
        navigationGuidanceActive = status == "accepted" || status == "inProgress"
        rideDistanceTrackingActive = status == "inProgress"
        if (!rideDistanceTrackingActive) lastRideDistanceFix = null
        setRideFocusMode(status == "inProgress")
        rideDestinationPanel?.visibility = if (status == "inProgress") View.GONE else View.GONE
        navigationGuidanceBanner?.visibility = if (status == "inProgress") View.VISIBLE else View.GONE
        lastDriverLocation?.let { updateNavigationBanner(it) }
        if (status == "completed" || status == "cancelled") {
            if (status == "completed") {
                val passengerId = snapshot.getString("customerId").orEmpty()
                if (passengerId.isNotBlank()) showRideRatingPrompt(rideRef.id, passengerId, "passenger")
            }
            activeRideContainer.removeAllViews()
            activeRideContainer.visibility = View.GONE
            activeCustomerPhone = ""
            activeChatRideId = null
            driverChatUnreadListener?.remove()
            driverChatUnreadListener = null
            driverChatUnreadRideId = null
            updateDriverMessageBadge(0)
            if (::activeCallAction.isInitialized) {
                (activeCallAction.parent as? View)?.visibility = View.GONE
            }
            customerMarkers.remove(rideRef.id)?.let { mapView?.overlays?.remove(it) }
            activeDestinationMarker?.let { mapView?.overlays?.remove(it) }
            activeDestinationMarker = null
            activeStop1Marker?.let { mapView?.overlays?.remove(it) }
            activeStop2Marker?.let { mapView?.overlays?.remove(it) }
            activeStop1Marker = null
            activeStop2Marker = null
            activeRouteLine?.let { mapView?.overlays?.remove(it) }
            activeRouteLineHalo?.let { mapView?.overlays?.remove(it) }
            activeAlternativeRouteLines.forEach { mapView?.overlays?.remove(it) }
            activeAlternativeRouteLines.clear()
            activeRouteLine = null
            activeRouteLineHalo = null
            activeRoutePoints = emptyList()
            activeNavigationTargetLat = null
            activeNavigationTargetLon = null
            lastOffRouteCheckAtMillis = 0L
            lastOffRouteRerouteAtMillis = 0L
            lastRerouteOrigin = null
            lastActiveRouteKey = null
            activeRouteRequestId++
            clearNavigationVoice()
            mapView?.invalidate()
            return
        }
        activeRideContainer.visibility = View.VISIBLE
        activeChatRideId = rideRef.id
        activeChatPeerName = snapshot.getString("customerName").orEmpty().ifBlank { "Yolcu" }
        watchDriverChatUnread(rideRef.id)
        rideFocusContactActions?.visibility = View.VISIBLE
        activeCallAction.visibility = View.GONE
        activeRideContainer.removeAllViews()
        // Yolculuk sürerken bitir/iptal alanı mavi zemine sıfır otursun;
        // beyaz varsayılan pencere görünümü bırakılmasın ve alt boşluk oluşmasın.
        if (status == "inProgress") {
            activeRideContainer.setPadding(0, 0, 0, 0)
            activeRideContainer.background = GradientDrawable().apply {
                setColor(cardSurface)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), cardBorder)
            }
        } else {
            activeRideContainer.setPadding(dp(13), dp(11), dp(13), dp(10))
            activeRideContainer.background = GradientDrawable().apply {
                setColor(cardSurface)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), cardBorder)
            }
        }
        val pickup = snapshot.get("pickup") as? Map<*, *>
        val lat = (pickup?.get("latitude") as? Number)?.toDouble()
        val lon = (pickup?.get("longitude") as? Number)?.toDouble()
        val destination = snapshot.getString("destination") ?: "Belirtilmedi"
        val destinationPoint = snapshot.get("destinationLocation") as? Map<*, *>
        val destinationLat = (destinationPoint?.get("latitude") as? Number)?.toDouble()
        val destinationLon = (destinationPoint?.get("longitude") as? Number)?.toDouble()
        val stop1Point = snapshot.get("stop1Location") as? Map<*, *>
        val stop2Point = snapshot.get("stop2Location") as? Map<*, *>
        val stop1Lat = (stop1Point?.get("latitude") as? Number)?.toDouble()
        val stop1Lon = (stop1Point?.get("longitude") as? Number)?.toDouble()
        val stop2Lat = (stop2Point?.get("latitude") as? Number)?.toDouble()
        val stop2Lon = (stop2Point?.get("longitude") as? Number)?.toDouble()
        val currentStopIndex = (snapshot.get("currentStopIndex") as? Number)?.toInt() ?: 0
        val hasTwoStops = stop1Lat != null && stop1Lon != null && stop2Lat != null && stop2Lon != null
        val targetLat = if (status == "inProgress" && hasTwoStops) {
            if (currentStopIndex == 0) stop1Lat else if (currentStopIndex == 1) stop2Lat else destinationLat
        } else destinationLat
        val targetLon = if (status == "inProgress" && hasTwoStops) {
            if (currentStopIndex == 0) stop1Lon else if (currentStopIndex == 1) stop2Lon else destinationLon
        } else destinationLon
        activeNavigationTargetLat = if (status == "inProgress") targetLat else null
        activeNavigationTargetLon = if (status == "inProgress") targetLon else null
        val targetLabel = if (status == "inProgress" && hasTwoStops) {
            when (currentStopIndex) {
                0 -> snapshot.getString("stop1") ?: "1. durak"
                1 -> snapshot.getString("stop2") ?: "2. durak"
                else -> destination
            }
        } else destination
        rideDestinationAddress?.text = destination
        rideDestinationSubline?.text = if (status == "inProgress" && hasTwoStops && currentStopIndex < 2) {
            "Sıradaki hedef: $targetLabel"
        } else {
            "Son varış adresi"
        }
        if (lat != null && lon != null) {
            val driverLat = lastDriverLocation?.latitude
            val driverLon = lastDriverLocation?.longitude
            val routeKey = when (status) {
                "accepted" -> if (driverLat != null && driverLon != null) {
                    "accepted:" + (driverLat * 1000).toInt() + ":" + (driverLon * 1000).toInt() + ":$lat:$lon"
                } else null
                "arrived" -> if (destinationLat != null && destinationLon != null) {
                    "arrived:$lat:$lon:$destinationLat:$destinationLon"
                } else null
                "inProgress" -> if (targetLat != null && targetLon != null) {
                    "inProgress:$currentStopIndex:$targetLat:$targetLon"
                } else null
                else -> null
            }
            if (routeKey != null && routeKey != lastActiveRouteKey) {
                lastActiveRouteKey = routeKey
                // Yeni hedef geldiğinde eski güzergâhı hemen kaldır; ağ yanıtı beklenirken
                // haritada önce eski Forum, ardından yeni Marina rotası görünmesin.
                activeRouteRequestId++
                clearNavigationVoice()
                activeRouteLine?.let { mapView?.overlays?.remove(it) }
                activeRouteLineHalo?.let { mapView?.overlays?.remove(it) }
                activeAlternativeRouteLines.forEach { mapView?.overlays?.remove(it) }
                activeAlternativeRouteLines.clear()
                activeRouteLine = null
                activeRouteLineHalo = null
                activeRoutePoints = emptyList()
                lastOffRouteCheckAtMillis = 0L
                lastOffRouteRerouteAtMillis = 0L
                lastRerouteOrigin = null
                mapView?.invalidate()
                when (status) {
                    "accepted" -> if (driverLat != null && driverLon != null) {
                        drawActiveRoadRoute(driverLat, driverLon, lat, lon)
                    }
                    "arrived" -> if (destinationLat != null && destinationLon != null) {
                        drawActiveRoadRoute(lat, lon, destinationLat, destinationLon)
                    }
                    "inProgress" -> if (targetLat != null && targetLon != null) {
                        // Rota başlangıcında en güncel sürücü GPS noktasını kullan; alış pini/rota ortası kullanılmasın.
                        val routeStart = lastDriverLocation ?: lastDriverCameraLocation
                        val routeStartLat = routeStart?.latitude?.takeIf { it in -90.0..90.0 } ?: driverLat ?: lat
                        val routeStartLon = routeStart?.longitude?.takeIf { it in -180.0..180.0 } ?: driverLon ?: lon
                        // Yolculuk başlarken kamerayı güzergâhın ortasına değil, başlangıç/alış
                        // noktasındaki güncel sürücü konumuna kilitle; sonraki GPS noktaları takip eder.
                        val rideStartPoint = OsmGeoPoint(routeStartLat, routeStartLon)
                        lastDriverCameraLocation = Location("ride-start").apply {
                            latitude = routeStartLat
                            longitude = routeStartLon
                            time = System.currentTimeMillis()
                        }
                        lastDriverCameraMoveAtMillis = System.currentTimeMillis()
                        mapView?.post {
                            mapView?.controller?.animateTo(rideStartPoint)
                            mapView?.controller?.setZoom(18.5)
                            mapView?.invalidate()
                        }
                        drawActiveRoadRoute(routeStartLat, routeStartLon, targetLat, targetLon, fitEntireRoute = false)
                    }
                }
            }
            val pickupMarker = customerMarkers[rideRef.id] ?: OsmMarker(mapView!!).apply {
                title = "Yolcunun alış konumu"
                setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_BOTTOM)
                icon = android.graphics.drawable.BitmapDrawable(resources, createMapPin(Color.rgb(0, 157, 145)))
            }.also { customerMarkers[rideRef.id] = it; mapView?.overlays?.add(it) }
            pickupMarker.position = OsmGeoPoint(lat, lon)
            if (stop1Lat != null && stop1Lon != null) {
                val marker1 = activeStop1Marker ?: OsmMarker(mapView!!).apply {
                    setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_BOTTOM)
                    icon = android.graphics.drawable.BitmapDrawable(resources, createMapPin(Color.rgb(135, 95, 190)))
                }.also { activeStop1Marker = it; mapView?.overlays?.add(it) }
                marker1.position = OsmGeoPoint(stop1Lat, stop1Lon)
                marker1.title = "1. Durak"
                marker1.snippet = snapshot.getString("stop1") ?: "1. durak adresi"
            } else {
                activeStop1Marker?.let { mapView?.overlays?.remove(it) }
                activeStop1Marker = null
            }
            if (stop2Lat != null && stop2Lon != null) {
                val marker2 = activeStop2Marker ?: OsmMarker(mapView!!).apply {
                    setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_BOTTOM)
                    icon = android.graphics.drawable.BitmapDrawable(resources, createMapPin(Color.rgb(135, 95, 190)))
                }.also { activeStop2Marker = it; mapView?.overlays?.add(it) }
                marker2.position = OsmGeoPoint(stop2Lat, stop2Lon)
                marker2.title = "2. Durak"
                marker2.snippet = snapshot.getString("stop2") ?: "2. durak adresi"
            } else {
                activeStop2Marker?.let { mapView?.overlays?.remove(it) }
                activeStop2Marker = null
            }
            if (destinationLat != null && destinationLon != null) {
                val target = OsmGeoPoint(destinationLat, destinationLon)
                val destinationPin = activeDestinationMarker ?: OsmMarker(mapView!!).apply {
                    title = "Yeni varış noktası"
                    setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_BOTTOM)
                    icon = android.graphics.drawable.BitmapDrawable(
                        resources, createMapPin(Color.rgb(235, 137, 65))
                    )
                }.also {
                    activeDestinationMarker = it
                    mapView?.overlays?.add(it)
                }
                destinationPin.position = target
                destinationPin.snippet = destination
                destinationPin.title = "Son varış: $destination"
            } else {
                activeDestinationMarker?.let { mapView?.overlays?.remove(it) }
                activeDestinationMarker = null
            }
            mapView?.invalidate()
        }
        val estimatedDistanceKm = (snapshot.get("distanceKm") as? Number)?.toDouble()
        val actualDistanceKm = (snapshot.get("actualDistanceKm") as? Number)?.toDouble()
        val distanceKm = if (status in listOf("inProgress", "completed") && actualDistanceKm != null) actualDistanceKm else estimatedDistanceKm
        val fare = distanceKm?.let { km -> if (km <= 3.0) 230 else kotlin.math.ceil(50.0 + km * 60.0).toInt() }
            ?: (snapshot.get("estimatedFare") as? Number)?.toInt()
        val passengerCount = (snapshot.get("passengerCount") as? Number)?.toInt() ?: 1
        val statusLabel = when (status) {
            "accepted" -> "Alış konumuna gidiliyor"
            "arrived" -> "Yolcuya ulaşıldı"
            "inProgress" -> "Yolculuk devam ediyor"
            else -> status
        }
        val destinationLabel = if (status == "inProgress" && hasTwoStops && currentStopIndex < 2) {
            targetLabel
        } else {
            destination
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "AKTİF YOLCULUK"
            textSize = 12f
            setTextColor(cardText)
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        titleRow.addView(TextView(this).apply {
            text = "●  CANLI"
            textSize = 9f
            setTextColor(Color.rgb(112, 226, 177))
            typeface = Typeface.create("sans-serif-bold", Typeface.BOLD)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.rgb(226, 246, 238))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.rgb(190, 226, 211))
            }
        })
        activeRideContainer.addView(titleRow)
        activeRideContainer.addView(View(this).apply {
            setBackgroundColor(Color.argb(90, 91, 111, 132))
        }, LinearLayout.LayoutParams(MATCH, dp(1)).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        })

        fun infoTile(label: String, value: String, valueColor: Int = Color.WHITE): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(11), dp(9), dp(11), dp(10))
                background = GradientDrawable().apply {
                    setColor(cardSurface)
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), cardBorder)
                }
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = 9f
                    letterSpacing = 0.06f
                    setTextColor(cardMuted)
                    typeface = Typeface.create("sans-serif-bold", Typeface.BOLD)
                })
                addView(TextView(this@MainActivity).apply {
                    text = value
                    textSize = 13f
                    setTextColor(if (valueColor == Color.WHITE) Color.rgb(35, 48, 65) else valueColor)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    maxLines = 3
                    setPadding(0, dp(4), 0, 0)
                })
            }
        }

        val statusAndPassengerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        statusAndPassengerRow.addView(infoTile("DURUM", statusLabel, Color.rgb(119, 203, 255)),
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(6) })
        statusAndPassengerRow.addView(infoTile("YOLCU", "$passengerCount kişi"),
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(6) })
        activeRideContainer.addView(statusAndPassengerRow)

        activeRideContainer.addView(infoTile(
            if (status == "inProgress" && hasTwoStops && currentStopIndex < 2) "SIRADAKİ DURAK" else "VARIŞ NOKTASI",
            destinationLabel,
            Color.WHITE
        ), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        val distanceText = distanceKm?.let {
            "%.1f km".format(Locale.getDefault(), it)
        } ?: "Hesaplanıyor"
        val fareText = fare?.let { "$it TL" } ?: "Hesaplanıyor"
        val distanceAndFareRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        distanceAndFareRow.addView(infoTile("TOPLAM MESAFE", distanceText, Color.rgb(119, 203, 255)),
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(6) })
        distanceAndFareRow.addView(infoTile("ÜCRET", fareText, Color.rgb(255, 205, 105)),
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(6) })
        activeRideContainer.addView(distanceAndFareRow, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(8)
        })

        if (status == "inProgress" && hasTwoStops) {
            activeRideContainer.addView(infoTile(
                "YOLCULUK DURAKLARI",
                "1. Durak: ${snapshot.getString("stop1").orEmpty()}\\n2. Durak: ${snapshot.getString("stop2").orEmpty()}",
                Color.rgb(211, 190, 255)
            ), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        }
        // Numara yalnızca yolcu açıkça izin verdiyse ve bu sürücü yolculuğu kabul ettiyse alınır.
        activeCustomerPhone = ""
        activeCallAction.visibility = View.GONE
        if (status in listOf("accepted", "arrived", "inProgress") &&
            snapshot.getBoolean("phoneSharingConsent") == true &&
            snapshot.getString("driverId") == FirebaseAuth.getInstance().currentUser?.uid) {
            FirebaseFirestore.getInstance().collection("rideContacts").document(rideRef.id).get()
                .addOnSuccessListener { contact ->
                    if (activeRideId == rideRef.id &&
                        contact.getString("customerId") == snapshot.getString("customerId")) {
                        val phone = contact.getString("phoneNumber").orEmpty()
                        if (phone.matches(Regex("^05\\d{9}$"))) {
                            activeCustomerPhone = phone
                            activeCallAction.visibility = View.VISIBLE
                        }
                    }
                }
        }
        // Alış noktası ve varış navigasyonu ilgili kaydırma aşamasıyla açılır.

        when (status) {
            "accepted" -> {
                if (locallyArrivalReadyRideId == rideRef.id) {
                    activeRideContainer.addView(TextView(this).apply {
                        text = "100 METRE SINIRI GEÇİLDİ · VARIŞ OTOMATİK ONAYLANIYOR"
                        textSize = 15f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(Color.rgb(0, 125, 110))
                        setPadding(0, dp(12), 0, dp(12))
                    }, genislik(MATCH, WRAP, dp(8)))
                } else {
                    addSwipeAction(activeRideContainer, "ALIŞ KONUMUNA GİT", Color.rgb(25, 118, 255)) {
                        if (lat == null || lon == null) {
                            firebaseStatus.text = "Müşterinin alış konumu bulunamadı."
                        } else {
                            val navigation = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$lat,$lon"))
                            try {
                                startActivity(navigation)
                            } catch (_: Exception) {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon")))
                            }
                        }
                    }
                }
            }
            "arrived" -> addSwipeAction(activeRideContainer, "YOLCULUĞU BAŞLAT", Color.rgb(232, 170, 45)) {
                if (destinationLat == null || destinationLon == null) {
                    firebaseStatus.text = "Varış koordinatı kayıtlı değil. Müşteri çağrısını yeni sürümden oluşturmalı."
                    return@addSwipeAction
                }
                lastRideDistanceFix = lastDriverLocation?.let { Location(it) }
                lastRideDistanceSyncAtMillis = 0L
                rideRef.update(
                    mapOf("status" to "inProgress", "startedAt" to FieldValue.serverTimestamp(), "actualDistanceKm" to 0.0)
                ).addOnSuccessListener {
                    val googleTargetLat = if (hasTwoStops) stop1Lat else destinationLat
                    val googleTargetLon = if (hasTwoStops) stop1Lon else destinationLon
                    if (googleTargetLat != null && googleTargetLon != null) {
                        activeNavigationTargetLat = googleTargetLat
                        activeNavigationTargetLon = googleTargetLon
                        googleMapsButton?.visibility = View.VISIBLE
                    }
                    firebaseStatus.text = if (hasTwoStops) {
                        "Yolculuk başladı. Önce 1. durağa yönlendiriliyorsun."
                    } else {
                        "Yolculuk başladı. Güzergâh uygulama haritasında gösteriliyor."
                    }
                }.addOnFailureListener { error ->
                    firebaseStatus.text = "Yolculuk başlatılamadı: ${error.localizedMessage}"
                }
            }
            "inProgress" -> {
                if (hasTwoStops && currentStopIndex < 2) {
                    val stopButtonText = if (currentStopIndex == 0) "1. DURAĞA ULAŞTIM · ONAYLA" else "2. DURAĞA ULAŞTIM · ONAYLA"
                    activeRideContainer.addView(Button(this).apply {
                        text = stopButtonText
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        textSize = 14f
                        background = GradientDrawable().apply {
                            setColor(Color.rgb(35, 57, 78))
                            cornerRadius = dp(14).toFloat()
                            setStroke(dp(1), Color.rgb(65, 91, 116))
                        }
                        elevation = dp(2).toFloat()
                        setOnClickListener {
                            val driverFix = lastDriverLocation
                            val stopLat = if (currentStopIndex == 0) stop1Lat else stop2Lat
                            val stopLon = if (currentStopIndex == 0) stop1Lon else stop2Lon
                            if (driverFix == null || System.currentTimeMillis() - driverFix.time > 15000L || stopLat == null || stopLon == null) {
                                firebaseStatus.text = "Durak konumu ve güncel GPS bekleniyor."
                                return@setOnClickListener
                            }
                            val stopDistance = FloatArray(1)
                            Location.distanceBetween(driverFix.latitude, driverFix.longitude, stopLat, stopLon, stopDistance)
                            if (stopDistance[0] > 100f) {
                                firebaseStatus.text = "Durağa henüz 100 metre içinde değilsin. Kalan: ${stopDistance[0].toInt()} m"
                                return@setOnClickListener
                            }
                            isEnabled = false
                            rideRef.update("currentStopIndex", currentStopIndex + 1)
                                .addOnSuccessListener {
                                    firebaseStatus.text = if (currentStopIndex == 0) "1. durak onaylandı. 2. durağın güzergâhı çiziliyor." else "2. durak onaylandı. Son varış güzergâhı çiziliyor."
                                }
                                .addOnFailureListener { error ->
                                    isEnabled = true
                                    firebaseStatus.text = "Durak onaylanamadı: ${error.localizedMessage}"
                                }
                        }
                    }, genislik(MATCH, dp(50), dp(5)))
                }
                if (!hasTwoStops || currentStopIndex >= 2) {
                addButtonAction(activeRideContainer, "YOLCULUĞU BİTİR", Color.rgb(0, 157, 105)) {
                val fareText = if (fare != null) "%,d ₺".format(Locale("tr", "TR"), fare) else "Ücret bilgisi bulunamadı"
                val turquoise = Color.rgb(0, 177, 181)
                val confirmationContent = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = arkaPlan(Color.WHITE, 26)
                    setPadding(dp(22), dp(22), dp(22), dp(18))
                    addView(TextView(this@MainActivity).apply {
                        text = "YOLCULUK SONLANDIRILDI"
                        textSize = 15f
                        gravity = Gravity.CENTER
                        letterSpacing = 0.035f
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                        setTextColor(turquoise)
                        setPadding(0, 0, 0, dp(18))
                    }, LinearLayout.LayoutParams(MATCH, -2))
                    addView(View(this@MainActivity).apply {
                        setBackgroundColor(Color.rgb(31, 48, 70))
                    }, LinearLayout.LayoutParams(MATCH, dp(2)))
                    addView(TextView(this@MainActivity).apply {
                        text = "MÜŞTERİDEN ALINACAK ÜCRET"
                        textSize = 13f
                        gravity = Gravity.CENTER
                        letterSpacing = 0.06f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.rgb(54, 135, 127))
                        setPadding(0, dp(22), 0, dp(8))
                    }, LinearLayout.LayoutParams(MATCH, -2))
                    addView(TextView(this@MainActivity).apply {
                        text = fareText
                        textSize = 42f
                        gravity = Gravity.CENTER
                        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                        setTextColor(Color.rgb(10, 31, 43))
                        setPadding(0, dp(4), 0, dp(10))
                    }, LinearLayout.LayoutParams(MATCH, -2))
                    addView(View(this@MainActivity).apply {
                        background = arkaPlan(turquoise, 4)
                    }, LinearLayout.LayoutParams(dp(112), dp(4)).apply {
                        gravity = Gravity.CENTER
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = "Ücreti kontrol ettikten sonra onaylayabilirsin."
                        textSize = 12f
                        gravity = Gravity.CENTER
                        setTextColor(Color.rgb(110, 122, 128))
                        setPadding(0, dp(15), 0, dp(2))
                    }, LinearLayout.LayoutParams(MATCH, -2))
                }
                val confirmationDialog = AlertDialog.Builder(this@MainActivity)
                    .setView(confirmationContent)
                    .setNegativeButton("VAZGEÇ", null)
                    .setPositiveButton("✓  ONAYLA") { _, _ ->
                        firebaseStatus.text = "Yolculuk sonlandırılıyor..."
                        val completionData = mutableMapOf<String, Any>(
                            "status" to "completed",
                            "completedAt" to FieldValue.serverTimestamp()
                        )
                        if (fare != null) completionData["estimatedFare"] = fare
                        if (actualDistanceKm != null) completionData["actualDistanceKm"] = actualDistanceKm
                        rideRef.update(completionData).addOnSuccessListener {
                            firebaseStatus.text = "Yolculuk başarıyla tamamlandı. Ücret: $fareText"
                        }.addOnFailureListener { error ->
                            firebaseStatus.text = "Yolculuk tamamlanamadı: ${error.localizedMessage}"
                        }
                    }
                    .create()
                confirmationDialog.setOnShowListener {
                    confirmationDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
                    confirmationDialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                        setTextColor(Color.WHITE)
                        textSize = 15f
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                        background = arkaPlan(turquoise, 18)
                        setPadding(dp(20), dp(12), dp(20), dp(12))
                    }
                    confirmationDialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                        setTextColor(Color.rgb(100, 112, 118))
                        textSize = 13f
                        typeface = Typeface.DEFAULT_BOLD
                    }
                }
                confirmationDialog.show()
            }
                }
            }
        }
        activeRideContainer.addView(Button(this).apply {
            text = "✕   YOLCULUĞU İPTAL ET"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            includeFontPadding = false
            gravity = Gravity.CENTER
            letterSpacing = 0.025f
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setTextColor(Color.rgb(190, 65, 76))
            background = GradientDrawable().apply {
                setColor(Color.rgb(255, 241, 242))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(250, 211, 215))
            }
            elevation = dp(2).toFloat()
            setOnClickListener { confirmDriverCancellation(rideRef) }
        }, genislik(MATCH, dp(50), dp(0)))
        if (status == "accepted" || status == "arrived") {
            // Kabul ve alış noktasına varış aşamalarında aktif yolculuk kartı
            // listenin altında kalıp gizlenmesin; paneli otomatik genişlet ve karta kaydır.
            rideFocusDockScroll?.let { scroll ->
                val params = scroll.layoutParams as? FrameLayout.LayoutParams
                if (params != null) {
                    params.height = dp(270)
                    params.bottomMargin = dp(84)
                    scroll.layoutParams = params
                }
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
        if (status == "inProgress") {
            // Sürüş sırasında yalnızca harita ve yolculuk işlem düğmeleri görünür.
            activeRideContainer.getChildAt(0)?.visibility = View.GONE
            activeRideContainer.getChildAt(1)?.visibility = View.GONE
            // Aktif yolculuk açıldığında bitir/iptal işlemleri panelin altına gizlenmesin.
            rideFocusDockScroll?.post {
                rideFocusDockScroll?.fullScroll(View.FOCUS_DOWN)
            }
        }
    }

    private fun confirmDriverCancellation(
        rideRef: com.google.firebase.firestore.DocumentReference
    ) {
        AlertDialog.Builder(this)
            .setTitle("Yolculuğu iptal et")
            .setMessage("Bu yolculuğu iptal etmek istediğine emin misin? Müşteriye iptal bilgisi gönderilecek.")
            .setNegativeButton("VAZGEÇ", null)
            .setPositiveButton("EVET, İPTAL ET") { _, _ ->
                firebaseStatus.text = "Yolculuk iptal ediliyor..."
                rideRef.update(
                    mapOf(
                        "status" to "cancelled",
                        "cancelledAt" to FieldValue.serverTimestamp(),
                        "cancelledBy" to "driver"
                    )
                ).addOnSuccessListener {
                    firebaseStatus.text = "Yolculuk iptal edildi. Müşteriye bilgi verildi."
                }.addOnFailureListener { error ->
                    firebaseStatus.text = "Yolculuk iptal edilemedi: " + (error.localizedMessage ?: "Tekrar deneyin")
                }
            }
            .show()
    }

    private fun createArrivalSliderThumb(thumbColor: Int = Color.rgb(0, 115, 78)): Bitmap {
        val size = dp(56)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = size / 2f
        val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = thumbColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(center, center, size * 0.47f, circle)
        val arrow = Path().apply {
            moveTo(size * 0.22f, center)
            lineTo(size * 0.70f, center)
            moveTo(size * 0.49f, size * 0.27f)
            lineTo(size * 0.76f, center)
            lineTo(size * 0.49f, size * 0.73f)
        }
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dp(5).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(arrow, arrowPaint)
        return bitmap
    }

    private fun markDriverArrived(
        rideRef: com.google.firebase.firestore.DocumentReference,
        pickupLatitude: Double?,
        pickupLongitude: Double?,
        driverLocation: Location
    ) {
        if (pickupLatitude == null || pickupLongitude == null) {
            locallyArrivalReadyRideId = null
            firebaseStatus.text = "Müşterinin alış konumu bulunamadı. Çağrı bilgilerini kontrol edin."
            return
        }

        // Use the exact fresh GPS fix that crossed the 100 m threshold.
        // Do not replace it with a possibly stale cached GPS/network location.
        val distance = FloatArray(1)
        Location.distanceBetween(
            driverLocation.latitude, driverLocation.longitude,
            pickupLatitude, pickupLongitude, distance
        )
        if (distance[0] > 100f) {
            locallyArrivalReadyRideId = null
            firebaseStatus.text = "Alış noktasına 100 metre içinde değilsin. Kalan mesafe: ${distance[0].toInt()} m"
            return
        }

        firebaseStatus.text = "100 metre sınırına girdin. Varış bildirimi gönderiliyor..."
        rideRef.update(
            mapOf("status" to "arrived", "driverArrivedAt" to FieldValue.serverTimestamp())
        ).addOnSuccessListener {
            firebaseStatus.text = "Müşteriye ulaştın. Yolculuğu başlat düğmesi açılıyor."
        }.addOnFailureListener { error ->
            locallyArrivalReadyRideId = null
            firebaseStatus.text = "Varış bildirilemedi: ${error.localizedMessage ?: "Firebase iznini kontrol edin"}. GPS tekrar kontrol edilecek."
        }
    }

    private fun rejectRide(rideRef: com.google.firebase.firestore.DocumentReference) {
        val uid = driverUid ?: return
        AlertDialog.Builder(this)
            .setTitle("Müşteri çağrısını reddet")
            .setMessage("Bu çağrıyı reddetmek istiyor musun? Müşteriye çağrının kabul edilmediği bildirilecek.")
            .setNegativeButton("VAZGEÇ", null)
            .setPositiveButton("ÇAĞRIYI REDDET") { _, _ ->
                rideRef.update(
                    mapOf(
                        "status" to "cancelled",
                        "cancelledBy" to "driver",
                        "driverId" to uid,
                        "cancelledAt" to FieldValue.serverTimestamp(),
                        "rejectedAt" to FieldValue.serverTimestamp()
                    )
                ).addOnSuccessListener {
                    getSystemService(NotificationManager::class.java).cancel(rideRef.id.hashCode())
                    customerMarkers.remove(rideRef.id)?.let { mapView?.overlays?.remove(it) }
                    mapView?.invalidate()
                    firebaseStatus.text = "Çağrı reddedildi. Müşteriye bildirim gönderildi."
                    if (pendingRideIds.size <= 1) stopIncomingRideRingtone()
                }.addOnFailureListener { error ->
                    firebaseStatus.text = "Çağrı reddedilemedi: ${error.localizedMessage}"
                }
            }
            .show()
    }

    private fun acceptRide(rideRef: com.google.firebase.firestore.DocumentReference) {
        val uid = driverUid ?: return
        firebaseStatus.text = "Sürücü bilgileri hazırlanıyor..."
        // Yolcu uygulaması özel drivers belgesini okuyamaz. Önce yalnızca
        // herkese gösterilmesi uygun profil alanlarını ayrı belgeye aktar.
        FirebaseFirestore.getInstance().collection("drivers").document(uid).get()
            .addOnSuccessListener { profile ->
                val publicName = listOf("displayName", "name", "fullName")
                    .firstNotNullOfOrNull { profile.getString(it)?.takeIf(String::isNotBlank) }.orEmpty()
                val publicPlate = listOf("plateNumber", "plate", "vehiclePlate", "licensePlate")
                    .firstNotNullOfOrNull { profile.getString(it)?.takeIf(String::isNotBlank) }.orEmpty()
                val publicVehicle = listOf("vehicleModel", "vehicle", "carModel")
                    .firstNotNullOfOrNull { profile.getString(it)?.takeIf(String::isNotBlank) }.orEmpty()
                val publicPhoto = listOf("photoUrl", "photoURL", "profileImageUrl", "avatarUrl", "imageUrl")
                    .firstNotNullOfOrNull { profile.getString(it)?.takeIf { value -> value.startsWith("https://") } }.orEmpty()
                val publicData = hashMapOf<String, Any>(
                    "displayName" to publicName,
                    "plateNumber" to publicPlate,
                    "vehicleModel" to publicVehicle,
                    "photoUrl" to publicPhoto,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                FirebaseFirestore.getInstance().collection("publicDriverProfiles").document(uid)
                    .set(publicData)
                    .addOnSuccessListener {
                        completeRideAcceptance(rideRef, uid)
                    }
                    .addOnFailureListener { error ->
                        firebaseStatus.text = "Sürücü kartı hazırlanamadı: ${error.localizedMessage}"
                    }
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Sürücü bilgileri alınamadı: ${error.localizedMessage}"
            }
    }

    private fun completeRideAcceptance(
        rideRef: com.google.firebase.firestore.DocumentReference,
        uid: String
    ) {
        firebaseStatus.text = "Yolculuk kabul ediliyor..."
        rideRef.update(
            mapOf(
                "driverId" to uid,
                "status" to "accepted",
                "acceptedAt" to FieldValue.serverTimestamp()
            )
        ).addOnSuccessListener {
            stopIncomingRideRingtone()
            activeRideId = rideRef.id
            saveActiveDriverRide(rideRef.id)
            observeActiveRide(rideRef)
            startDriverLocationUpdates()
            val currentFix = try {
                val manager = getSystemService(LOCATION_SERVICE) as LocationManager
                val gpsEnabled = manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                val providerFix = if (hasLocationPermission()) {
                    if (gpsEnabled) manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    else manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                } else null
                lastDriverLocation ?: providerFix
            } catch (_: SecurityException) {
                lastDriverLocation
            } catch (_: Exception) {
                lastDriverLocation
            }
            if (currentFix != null) {
                lastDriverLocation = currentFix
                sendDriverLocationToRide(rideRef.id, currentFix)
                checkPickupArrivalProximity(rideRef.id, currentFix)
                firebaseStatus.text = "Yolculuk kabul edildi. Alış konumuna git aşaması açıldı."
            } else {
                firebaseStatus.text = "Yolculuk kabul edildi. Alış konumu için GPS bekleniyor."
            }
        }.addOnFailureListener { error ->
            val detail = if (error is com.google.firebase.firestore.FirebaseFirestoreException) {
                error.code.name
            } else {
                error.javaClass.simpleName
            }
            firebaseStatus.text = "Yolculuk kabul edilemedi ($detail): ${error.localizedMessage}"
        }
    }

    private inner class HaritaPaneli : View(this@MainActivity) {
        private val yol = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(112, 132, 154)
            strokeWidth = 13f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val inceYol = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(72, 91, 115)
            strokeWidth = 7f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val yazi = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
        }
        private val pin = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 190, 0)
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(24, 31, 36) }
            canvas.drawRoundRect(0f, 0f, w, h, 26f, 26f, bg)

            val p1 = Path().apply {
                moveTo(-20f, h * .78f); cubicTo(w * .22f, h * .55f, w * .38f, h * .92f, w + 30f, h * .42f)
            }
            val p2 = Path().apply {
                moveTo(w * .22f, -20f); cubicTo(w * .35f, h * .28f, w * .58f, h * .48f, w * .48f, h + 20f)
            }
            val p3 = Path().apply {
                moveTo(w * .76f, -20f); cubicTo(w * .68f, h * .28f, w * .92f, h * .48f, w * .78f, h + 20f)
            }
            canvas.drawPath(p1, yol)
            canvas.drawPath(p2, inceYol)
            canvas.drawPath(p3, inceYol)

            // Haritayı tüm ekrana yayılmış, sokak isimli şehir haritası görünümüne dönüştür.
            val sokak = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(85, 107, 133)
                strokeWidth = 5f
                style = Paint.Style.STROKE
            }
            val sokaklar = listOf(
                Path().apply { moveTo(-20f, h * .18f); lineTo(w + 20f, h * .30f) },
                Path().apply { moveTo(-20f, h * .58f); lineTo(w + 20f, h * .70f) },
                Path().apply { moveTo(w * .08f, -20f); lineTo(w * .18f, h + 20f) },
                Path().apply { moveTo(w * .88f, -20f); lineTo(w * .94f, h + 20f) },
                Path().apply { moveTo(w * .30f, h * .02f); lineTo(w * .72f, h * .98f) }
            )
            sokaklar.forEach { canvas.drawPath(it, sokak) }

            val park = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(24, 105, 77) }
            canvas.drawRoundRect(w * .04f, h * .08f, w * .24f, h * .34f, 18f, 18f, park)
            canvas.drawRoundRect(w * .78f, h * .65f, w * .96f, h * .91f, 18f, 18f, park)

            val cx = w * .52f
            val cy = h * .48f
            canvas.drawCircle(cx, cy, 25f, pin)
            val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 6f }
            canvas.drawCircle(cx, cy, 10f, white)
            val sokakYazisi = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(210, 218, 220)
                textSize = 13f * resources.displayMetrics.density
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
            }
            canvas.save()
            canvas.rotate(-7f, w * .50f, h * .27f)
            canvas.drawText("GMK BULVARI", w * .36f, h * .27f, sokakYazisi)
            canvas.restore()
            canvas.save()
            canvas.rotate(18f, w * .25f, h * .62f)
            canvas.drawText("AKDENİZ CADDESİ", w * .08f, h * .62f, sokakYazisi)
            canvas.restore()
            canvas.save()
            canvas.rotate(-12f, w * .72f, h * .78f)
            canvas.drawText("SAHİL YOLU", w * .65f, h * .78f, sokakYazisi)
            canvas.restore()
            canvas.drawText("MENDERES", w * .06f, h * .45f, sokakYazisi)
            canvas.drawText("MEZİTLİ", w * .76f, h * .48f, sokakYazisi)
            canvas.drawText("ALIŞ NOKTASI", 22f, h - 20f, yazi)
            val tag = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(8, 10, 12) }
            canvas.drawRoundRect(w - 190f, 16f, w - 16f, 58f, 16f, 16f, tag)
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 190, 0); textSize = 19f; typeface = Typeface.DEFAULT_BOLD }
            canvas.drawText("KONUM", w - 164f, 43f, small)
        }
    }

    private fun sonAramalariGoster() {
        val kayitlar = CallHistory.getAll()
        val formatter = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
        if (kayitlar.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Son Aramalar")
                .setMessage("Henüz kaydedilmiş arama yok.")
                .setPositiveButton("KAPAT", null)
                .show()
            return
        }
        val satirlar = kayitlar.map { kayit ->
            val zaman = formatter.format(Date(kayit.time))
            val ad = rehberAdiBul(kayit.number)
            "$ad\n${kayit.number}  •  $zaman\n${kayit.direction} — ${kayit.status}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Son Aramalar — Aramak için dokun")
            .setItems(satirlar) { _, which ->
                araNumara(kayitlar[which].number)
            }
            .setNegativeButton("KAPAT", null)
            .show()
    }

    private fun musteriListesiniGoster() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                arrayOf(Manifest.permission.READ_CONTACTS), 101)
            durum.text = "Müşteri listesi için rehber izni gerekli"
            return
        }

        // Rehber sorgusunu ana ekranda çalıştırma: çok sayıda kişi cihazı kilitleyebilir.
        val ana = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 8)
        }
        val aramaKutusu = EditText(this).apply {
            hint = "Kişi ara: isim veya telefon"
            setSingleLine(true)
            textSize = 16f
            setPadding(18, 12, 18, 12)
        }
        ana.addView(aramaKutusu, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val bilgi = TextView(this).apply {
            text = "Rehber yükleniyor..."
            textSize = 14f
            setTextColor(Color.rgb(80, 91, 101))
            setPadding(8, 8, 8, 8)
        }
        ana.addView(bilgi)
        val liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val kaydir = ScrollView(this).apply { addView(liste) }
        ana.addView(kaydir, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 420
        ))
        val dialog = AlertDialog.Builder(this)
            .setTitle("Müşteri Listesi")
            .setView(ana)
            .setNegativeButton("KAPAT", null)
            .create()
        dialog.show()

        Thread {
            val kisiler = mutableListOf<Pair<String, String>>()
            try {
                contentResolver.query(
                    Phone.CONTENT_URI,
                    arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
                    null, null,
                    Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val ad = cursor.getString(0)?.trim().orEmpty()
                        val tel = cursor.getString(1)?.trim().orEmpty()
                        if (tel.isNotBlank()) kisiler.add((ad.ifBlank { "İsimsiz kişi" }) to tel)
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) bilgi.text = "Rehber okunamadı. İzinleri kontrol edin."
                }
                return@Thread
            }

            runOnUiThread {
                if (isFinishing || isDestroyed || !dialog.isShowing) return@runOnUiThread
                if (kisiler.isEmpty()) {
                    bilgi.text = "Rehberde telefon numarası kayıtlı kişi bulunamadı."
                    return@runOnUiThread
                }

                fun listeyiGuncelle(aranan: String) {
                    liste.removeAllViews()
                    val filtreli = kisiler.asSequence().filter { (ad, tel) ->
                        ad.contains(aranan, ignoreCase = true) ||
                            tel.contains(aranan, ignoreCase = true)
                    }.take(100).toList()
                    bilgi.text = if (filtreli.size == 100) {
                        "İlk 100 eşleşme gösteriliyor. Daha dar arama yapabilirsiniz."
                    } else {
                        "${filtreli.size} kişi bulundu"
                    }
                    filtreli.forEach { (ad, tel) ->
                        val satir = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(8, 10, 8, 10)
                            isClickable = true
                            isFocusable = true
                            setOnClickListener { araNumara(tel) }
                        }
                        val kisiBilgi = TextView(this).apply {
                            text = "$ad\n$tel"
                            textSize = 16f
                            setTextColor(Color.rgb(24, 31, 38))
                            setPadding(8, 4, 8, 4)
                            layoutParams = LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                            setOnClickListener { araNumara(tel) }
                        }
                        val ara = Button(this).apply {
                            text = "ARA"
                            setOnClickListener { araNumara(tel) }
                        }
                        satir.addView(kisiBilgi)
                        satir.addView(ara)
                        liste.addView(satir)
                        liste.addView(View(this).apply {
                            setBackgroundColor(0xFF555555.toInt())
                        }, LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, 1
                        ))
                    }
                    if (filtreli.isEmpty()) {
                        liste.addView(TextView(this).apply {
                            text = "Eşleşen kişi bulunamadı"
                            textSize = 15f
                            setTextColor(Color.rgb(80, 91, 101))
                            setPadding(12, 20, 12, 20)
                        })
                    }
                }

                listeyiGuncelle("")
                aramaKutusu.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        listeyiGuncelle(s?.toString().orEmpty().trim())
                    }
                    override fun afterTextChanged(s: android.text.Editable?) {}
                })
            }
        }.start()
    }

    private fun ayarlariGoster() {
        val bildirim = if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) "Açık" else "Kontrol edilmeli"
        val rehber = if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            == PackageManager.PERMISSION_GRANTED) "İzin verildi" else "İzin gerekli"
        val secenekler = arrayOf(
            "Dil seçimi",
            if (nightMapMode) "Açık harita görünümüne geç" else "Koyu harita görünümüne geç",
            "İzin ve bildirim durumu",
            "Harita bağlantısını kontrol et"
        )
        AlertDialog.Builder(this)
            .setTitle("Ayarlar")
            .setItems(secenekler) { dialog, which ->
                dialog.dismiss()
                when (which) {
                    0 -> showLanguagePicker()
                    1 -> {
                        nightMapMode = !nightMapMode
                        getSharedPreferences("map_theme", MODE_PRIVATE).edit()
                            .putBoolean("night", nightMapMode).apply()
                        applyMapTheme()
                        firebaseStatus.text = if (nightMapMode) "Koyu harita görünümü açık" else "Açık harita görünümü açık"
                    }
                    2 -> AlertDialog.Builder(this)
                        .setTitle("İzin ve bildirim durumu")
                        .setMessage("Rehber erişimi: $rehber\nBildirimler: $bildirim\n\nVarsayılan Telefon uygulamanız değiştirilmeyecek.")
                        .setPositiveButton("KAPAT", null)
                        .show()
                    3 -> haritaBaglantisiniKontrolEt()
                }
            }
            .setNegativeButton("KAPAT", null)
            .show()
    }

    // V19: OSM HTTP diagnostics are initiated manually from Settings only.
    // OSM sunucusunun uygulama kimliğiyle verdiği HTTP yanıtını kullanıcı isteğiyle tek sefer ölçer.
    // Önbelleği atlamaz, sahte başlık veya Referer eklemez.
    private fun haritaBaglantisiniKontrolEt() {
        Thread {
            var connection: HttpURLConnection? = null
            val resultText = try {
                val zoom = 17
                val latitude = 36.745
                val longitude = 34.535
                val scale = Math.pow(2.0, zoom.toDouble())
                val x = kotlin.math.floor((longitude + 180.0) / 360.0 * scale).toInt()
                val latRad = Math.toRadians(latitude)
                val y = kotlin.math.floor((1.0 - kotlin.math.ln(kotlin.math.tan(Math.PI / 4.0 + latRad / 2.0)) / Math.PI) / 2.0 * scale).toInt()
                val url = URL("https://tile.openstreetmap.org/$zoom/$x/$y.png")
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 15000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "MERSIGO-Driver/2.11.3 (+https://github.com/mezitlitaksi-cpu/Mezitli-b-lge-taksi-a-r-)")
                }
                val code = connection.responseCode
                val blocked = connection.getHeaderField("x-blocked") ?: "yok"
                val contentType = connection.contentType ?: "bilinmiyor"
                val server = connection.getHeaderField("Server") ?: "belirtilmemiş"
                val stream = if (code >= 400) connection.errorStream else connection.inputStream
                val body = stream?.use { input ->
                    val bytes = ByteArray(512)
                    val count = input.read(bytes).coerceAtLeast(0)
                    String(bytes, 0, count, Charsets.UTF_8)
                }.orEmpty()
                "HTTP: $code\nX-Blocked: $blocked\nİçerik: $contentType\nSunucu: $server" +
                    if (contentType.contains("text", true) && body.isNotBlank()) "\nYanıt: " + body.take(240) else ""
            } catch (error: Exception) {
                "Bağlantı testi başarısız: ${error.javaClass.simpleName}: ${error.localizedMessage ?: "ayrıntı yok"}"
            } finally {
                connection?.disconnect()
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    AlertDialog.Builder(this)
                        .setTitle("Harita sunucusu sonucu")
                        .setMessage(resultText)
                        .setPositiveButton("KAPAT", null)
                        .show()
                }
            }
        }.start()
    }
    // Menü içi pencerelerde ortak MERSİGO premium görünümü.
    // Başlık kimliği kaynaklardan güvenli biçimde bulunur; desteklenmeyen Android ID'lerine bağlanmaz.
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

    private fun arkaPlan(renk: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(renk)
            cornerRadius = radius.toFloat()
        }
    }

    private fun onlineStatusBackground(renk: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(renk)
            setStroke(dp(2), Color.rgb(225, 235, 248))
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun genislik(
        width: Int,
        height: Int,
        altBosluk: Int
    ): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            width,
            if (height == 0) LinearLayout.LayoutParams.WRAP_CONTENT else height
        ).apply {
            bottomMargin = altBosluk
        }
    }

    private fun araNumara(telefon: String) {
        if (telefon.isBlank()) {
            durum.text = "ARANACAK MÜŞTERİ NUMARASI YOK"
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", telefon, null)))
        } catch (_: Exception) {
            durum.text = "TELEFON UYGULAMASI AÇILAMADI"
        }
    }

    private fun musteriNumarasiniAra() {
        val telefon = CallState.callerNumber
        if (telefon.isBlank()) {
            durum.text = "ARANACAK MÜŞTERİ NUMARASI YOK"
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", telefon, null)))
        } catch (e: Exception) {
            durum.text = "TELEFON UYGULAMASI AÇILAMADI"
        }
    }

    private fun musteriyeSmsHazirla() {
        val telefon = CallState.callerNumber
        if (telefon.isBlank()) {
            durum.text = "MESAJ GÖNDERİLECEK NUMARA YOK"
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", telefon, null)))
        } catch (e: Exception) {
            durum.text = "MESAJ UYGULAMASI AÇILAMADI"
        }
    }

    private fun varsayilanTelefonIste() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_DIALER) &&
                    !rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
                    startActivityForResult(
                        rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), 202
                    )
                } else {
                    durum.text = "Varsayılan telefon uygulaması seçilmiş"
                }
            }
        } catch (e: Exception) {
            durum.text = "Telefon seçimi açılamadı"
        }
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 704) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                startFloatingBubbleService()
                firebaseStatus.text = "Sürücü baloncuğu izni verildi."
            } else {
                firebaseStatus.text = "Baloncuk için diğer uygulamaların üzerinde gösterme izni gerekli."
            }
        }
        if (requestCode == 202) {
            durum.text = if (resultCode == RESULT_OK)
                "Varsayılan telefon seçildi"
            else
                "Telefon uygulaması seçilmedi"
        }
    }

    private fun rehberAdiBul(phone: String): String {
        if (phone.isBlank()) return "Rehberde kayıt yok"
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED) {
            return "Rehber izni bekleniyor"
        }

        return try {
            val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI
                .buildUpon().appendPath(phone).build()
            contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null, null, null
            )?.use {
                if (it.moveToFirst()) it.getString(0) ?: "Rehberde kayıt yok"
                else "Rehberde kayıt yok"
            } ?: "Rehberde kayıt yok"
        } catch (e: Exception) {
            "İsim okunamadı"
        }
    }

    private fun ekraniGuncelle() {
        val telefon = CallState.callerNumber
        numara.text = "☎  GELEN ÇAĞRI\n${telefon.ifBlank { "Henüz çağrı yok" }}"
        musteri.text = "MÜŞTERİ\n${rehberAdiBul(telefon)}"
        durum.text = CallState.callStatus.uppercase()
        musteriAra.isEnabled = telefon.isNotBlank()
        mesajGonder.isEnabled = telefon.isNotBlank()
    }

    private fun startFloatingBubbleService() {
        val service = Intent(this, DriverBubbleService::class.java).apply {
            putExtra(DriverBubbleService.EXTRA_DRIVER_UID, driverUid)
        }
        if (!driverOnline) {
            stopService(service)
            return
        }
        if (!hasLocationPermission()) return
        // Konum servisi baloncuk izninden bağımsızdır; ekran arka plana geçse de GPS yayını sürer.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service)
            else startService(service)
        } catch (error: Exception) {
            if (::firebaseStatus.isInitialized) {
                firebaseStatus.text = "Arka plan GPS servisi başlatılamadı: ${error.localizedMessage}"
            }
        }
    }

    override fun onResume() {
        super.onResume()
        externalNavigationActive = false
        pendingSafetyAnnouncementRideId?.let { rideId -> announceRideSafetyOnce(rideId) }
        startFloatingBubbleService()
        startCompassSensor()
        mapView?.onResume()
        if (hasLocationPermission()) {
            if (driverOnline) startDriverLocationUpdates()
        }
    }

    override fun onPause() {
        if (externalNavigationActive) navigationTts?.stop()
        // Pusula sensörünü yalnızca ekran öndeyken çalıştır.
        stopCompassSensor()
        // Çevrimiçi sürücü arka plana geçtiğinde canlı konum ve çağrı dinleyicisi çalışmaya devam etsin.
        mapView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        roadSafetyRefreshRunnable?.let { roadSafetyHandler.removeCallbacks(it) }
        stopDriverLocationUpdates()
        // Uygulama gerçekten kapatılırken çevrimiçi durumunu kapat.
        // onDestroy her zorla durdurma/çökme senaryosunda çalışmayabilir;
        // beklenmeyen bağlantı kopmaları için RTDB onDisconnect ayrıca devrede.
        if (isFinishing && driverOnline) {
            driverUid?.let { uid ->
                FirebaseFirestore.getInstance().collection("drivers").document(uid)
                    .update(mapOf("isOnline" to false, "onlineSince" to FieldValue.delete()))
            }
            presenceRef?.removeValue()
            clearPublicDriverLocation()
            driverOnline = false
        }
        CallState.onChanged = null
        stopIncomingRideRingtone()
        navigationTts?.stop()
        navigationTts?.shutdown()
        navigationTts = null
        driverDocListener?.remove()
        completedRidesSummaryListener?.remove()
        dailySummaryClockRunnable?.let { dailySummaryClockHandler.removeCallbacks(it) }
        cancelPendingRideListenerRetry()
        pendingRidesListener?.remove()
        activeRideListener?.remove()
        driverChatUnreadListener?.remove()
        driverChatUnreadListener = null
        mapView?.onDetach()
        super.onDestroy()
    }

    companion object {
        private const val RIDE_CHANNEL_ID = "mezitli_new_ride_alerts_v4"
        private const val CANCELLATION_CHANNEL_ID = "mezitli_ride_cancellations_sound_v3"
        private const val ROUTE_UPDATED_CHANNEL_ID = "mezitli_route_updated_sound_v1"
        private const val DATABASE_URL = "https://mersin-bc8c1-default-rtdb.firebaseio.com"
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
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
