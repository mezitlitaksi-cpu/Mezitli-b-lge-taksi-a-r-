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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import java.util.Date
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.Canvas
import android.graphics.Paint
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
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

class MainActivity : Activity() {

    private lateinit var numara: TextView
    private lateinit var musteri: TextView
    private lateinit var durum: TextView
    private lateinit var musteriAra: Button
    private lateinit var mesajGonder: Button
    private var mapView: MapView? = null
    private var myLocationOverlay: MyLocationNewOverlay? = null
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private var compassSensorManager: SensorManager? = null
    private var compassHeading: Float? = null
    private val compassListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
            val rotation = FloatArray(9)
            val orientation = FloatArray(3)
            SensorManager.getRotationMatrixFromVector(rotation, event.values)
            SensorManager.getOrientation(rotation, orientation)
            compassHeading = (Math.toDegrees(orientation[0].toDouble()).toFloat() + 360f) % 360f
            runOnUiThread { refreshCompassArrow() }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    private lateinit var firebaseStatus: TextView
    private lateinit var onlineButton: Button
    private lateinit var ridesContainer: LinearLayout
    private lateinit var activeRideContainer: LinearLayout
    private var lastDriverLocation: Location? = null
    private var driverDocListener: ListenerRegistration? = null
    private var completedRidesSummaryListener: ListenerRegistration? = null
    private lateinit var completedRideCountValue: TextView
    private lateinit var completedRideFareValue: TextView
    private var pendingRidesListener: ListenerRegistration? = null
    private var pendingRideListeningStartedAtMillis: Long? = null
    private val pendingRideAnimators = mutableListOf<android.animation.ObjectAnimator>()
    private var activeRideListener: ListenerRegistration? = null
    private var paymentMethodChangeListener: ListenerRegistration? = null
    private var finalFareProposalListener: ListenerRegistration? = null
    private var observedPaymentMethodRideId: String? = null
    private var lastShownPaymentMethodChangeId: String? = null
    private var lastDriverFinalFareProposalStatus: String? = null
    private var driverUid: String? = null
    private var driverOnline = false
    private var activeRideId: String? = null
    private var activeRideRestoreInProgress = false
    // 100 m eşiğine bir kez girildiğinde ULAŞTI aşamasını bu cihazda sabit tut.
    private var locallyArrivalReadyRideId: String? = null
    private var lastCustomerCancellationNotifiedId: String? = null
    private var incomingRideRingtone: Ringtone? = null
    private var incomingRideAudioTrack: AudioTrack? = null
    private var incomingRideFlashAnimator: ValueAnimator? = null
    private var incomingRideFlashView: TextView? = null
    private val alertedRideIds = mutableSetOf<String>()
    private val pendingRideIds = mutableSetOf<String>()
    private var hasLoadedPendingRideSnapshot = false
    private val customerMarkers = mutableMapOf<String, Marker>()
    private var activeDestinationMarker: Marker? = null
    private var activeStop1Marker: Marker? = null
    private var activeStop2Marker: Marker? = null
    private var activeRouteLine: Polyline? = null
    private var activeRouteLineHalo: Polyline? = null
    private var navigationTts: TextToSpeech? = null
    private var navigationVoiceReady = false
    private var navigationVoiceEnabled = true
    private var pendingSeatbeltPromptRideId: String? = null
    private val seatbeltPromptedRideIds = mutableSetOf<String>()
    private var navigationGuidanceActive = false
    private val navigationInstructions = mutableListOf<NavigationInstruction>()
    private var activeRouteRequestId = 0
    private var activeRoutePoints: List<GeoPoint> = emptyList()
    private var activeRouteProgressIndex = 0
    private var lastOffRouteCheckMillis = 0L
    private var lastRouteRecalculationMillis = 0L
    private var activeNavigationTarget: GeoPoint? = null
    private var activeRideCameraFocused = false
    private var activePickupCameraFocused = false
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
    private var rideFocusModeActive = false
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
        var announced200m: Boolean = false,
        var announced100m: Boolean = false,
        var announcedTurn: Boolean = false
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Handler(Looper.getMainLooper()).postDelayed({ AppUpdateChecker.check(this) }, 8_000L)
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
                // Prefer an installed Turkish voice whose name identifies it as male.
                if (selectedLanguage == "tr") {
                    val maleVoice = navigationTts?.voices
                        ?.filter { it.locale.language == "tr" }
                        ?.firstOrNull {
                            val voiceName = it.name.lowercase(Locale.ROOT)
                            voiceName.contains("male") || voiceName.contains("erkek")
                        }
                    if (maleVoice != null) navigationTts?.voice = maleVoice
                }
                playPendingSeatbeltPrompt()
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
        val mapBackdrop = Color.rgb(8, 15, 28)
        window.statusBarColor = surface
        window.navigationBarColor = surface
        window.decorView.systemUiVisibility = 0
        Configuration.getInstance().userAgentValue = packageName

        val currentLanguage = getSharedPreferences("app_language", MODE_PRIVATE).getString("code", "tr") ?: "tr"
        val root = FrameLayout(this).apply {
            setBackgroundColor(mapBackdrop)
            layoutDirection = if (currentLanguage == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        nightMapMode = getSharedPreferences("map_theme", MODE_PRIVATE).getBoolean("night", false)
        mapView = MapView(this).apply {
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(17.5)
            controller.setCenter(GeoPoint(36.745, 34.535))
        }
        applyMapTheme()
        myLocationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView).apply {
            setDirectionArrow(createBlueDirectionArrow(), createBlueDirectionArrow())
        }
        mapView?.overlays?.add(0, object : Overlay() {
            private val shade = Paint().apply { color = Color.argb(105, 10, 16, 24) }
            override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
                if (!shadow && nightMapMode) canvas.drawRect(0f, 0f, map.width.toFloat(), map.height.toFloat(), shade)
            }
        })
        mapView?.overlays?.add(myLocationOverlay)
        mapView?.overlays?.add(CopyrightOverlay(this).apply {
            setCopyrightNotice("© OpenStreetMap contributors")
            setTextColor(Color.DKGRAY)
            setAlignBottom(true)
            setAlignRight(false)
        })
        root.addView(mapView, FrameLayout.LayoutParams(-1, -1))

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            clipChildren = true
            clipToPadding = true
            background = rounded(surface, 18)
            elevation = dp(8).toFloat()
        }
        val brandMark = ImageView(this).apply {
            setImageResource(R.drawable.driver_profile)
            scaleType = ImageView.ScaleType.CENTER_CROP
            adjustViewBounds = false
            setPadding(0, 0, 0, 0)
            background = rounded(surface, 14)
            clipToOutline = true
            contentDescription = "Sürücü profil fotoğrafı"
        }
        topBar.addView(brandMark, LinearLayout.LayoutParams(dp(46), dp(46)))
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(5), 0)
        }
        brand.addView(text("MERSİGO", 20f, accent, true).apply {
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            letterSpacing = .08f
            includeFontPadding = false
        })
        topBar.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        // Dil ve harita görünümü seçenekleri sade menüde toplandı.
        val mapThemeButton = Button(this).apply {
            text = if (nightMapMode) "☀" else "☾"
            textSize = 17f
            minHeight = 0
            minWidth = 0
            setPadding(0, 0, 0, 0)
            isAllCaps = false
            setTextColor(ink)
            background = rounded(Color.rgb(240, 245, 245), 13)
            setOnClickListener {
                nightMapMode = !nightMapMode
                getSharedPreferences("map_theme", MODE_PRIVATE).edit().putBoolean("night", nightMapMode).apply()
                applyMapTheme()
                text = if (nightMapMode) "☀" else "☾"
            }
        }
        // Harita teması menüden değiştiriliyor.
        onlineButton = Button(this).apply {
            text = languageText("BAĞLANIYOR", "CONNECTING", "جارٍ الاتصال", "ПОДКЛЮЧЕНИЕ", "VERBINDEN")
            textSize = 12f
            minHeight = dp(44)
            minWidth = dp(122)
            setPadding(dp(6), 0, dp(6), 0)
            isAllCaps = false
            isEnabled = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(white)
            background = rounded(yesil, 13)
            setOnClickListener { toggleDriverOnline() }
        }
        topBar.addView(onlineButton, LinearLayout.LayoutParams(dp(104), dp(44)).apply {
            rightMargin = dp(5)
        })
        val driverMenuButton = Button(this).apply {
            text = "☰"
            textSize = 21f
            minHeight = 0
            minWidth = 0
            setPadding(0, 0, 0, 0)
            isAllCaps = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(accent)
            background = rounded(field, 13)
            contentDescription = "Sürücü menüsü"
            setOnClickListener { showDriverMenu() }
        }
        topBar.addView(driverMenuButton, LinearLayout.LayoutParams(dp(40), dp(44)))
        rideFocusTopBar = topBar
        root.addView(topBar, FrameLayout.LayoutParams(-1, dp(68), Gravity.TOP).apply {
            setMargins(dp(6), dp(9), dp(6), 0)
        })

        // Yolculuk sırasında haritayı kapatmayan, dokununca aşağı doğru genişleyen varış kartı.
        val destinationPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 16, 27, 43))
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), accent)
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
        destinationTextColumn.addView(text("VARIŞ NOKTASI", 9f, accent, true).apply {
            letterSpacing = 0.10f
        })
        rideDestinationAddress = text("Varış adresi bekleniyor", 14f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        destinationTextColumn.addView(rideDestinationAddress, LinearLayout.LayoutParams(-1, -2))
        rideDestinationSubline = text("", 11f, Color.rgb(190, 207, 226)).apply {
            maxLines = 2
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        destinationTextColumn.addView(rideDestinationSubline, LinearLayout.LayoutParams(-1, -2))
        destinationPanel.addView(destinationTextColumn, LinearLayout.LayoutParams(0, -2, 1f))
        rideDestinationArrow = text("⌄", 22f, accent, true).apply {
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
            background = rounded(surface, 16)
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
        rideFocusContactActions = contactActions
        root.addView(contactActions, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(190), dp(14), 0)
        })

        firebaseStatus = text("Güvenli bağlantı hazırlanıyor...", 10f, ink, true).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(surface, 13)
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

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(13), dp(17), dp(15))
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
            setPadding(0, dp(2), 0, dp(2))
        }
        val handle = View(this).apply { background = rounded(Color.rgb(75, 91, 112), 4) }
        dockHeader.addView(handle, LinearLayout.LayoutParams(dp(30), dp(4)).apply {
            rightMargin = dp(10)
        })
        val dockTitleColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        dockTitleColumn.addView(text("SÜRÜCÜ KONTROL MERKEZİ", 8f, accent, true).apply {
            letterSpacing = .12f
            includeFontPadding = false
        })
        dockTitleColumn.addView(text("Yolculuklar", 20f, ink, true).apply {
            setPadding(0, dp(2), 0, 0)
            includeFontPadding = false
        })
        dockHeader.addView(dockTitleColumn, LinearLayout.LayoutParams(0, -2, 1f))
        dockHeader.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(Color.rgb(29, 69, 62), 12)
            addView(View(this@MainActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(yesil)
                }
            }, LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(6) })
            addView(text("CANLI", 9f, Color.rgb(126, 239, 184), true))
        })
        dock.addView(dockHeader)
        val dockSubtitle = text("Yeni çağrıları takip et, aktif yolculuğunu buradan yönet.", 11f, secondary).apply {
            setPadding(0, dp(7), 0, dp(12))
        }
        dock.addView(dockSubtitle)
        rideFocusDockHeader = dockHeader
        rideFocusDockSubtitle = dockSubtitle
        rideFocusDock = dock

        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(11))
            background = rounded(field, 15)
        }
        val countColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        countColumn.addView(text("TAMAMLANAN YOLCULUK", 8f, secondary, true).apply { letterSpacing = .06f })
        completedRideCountValue = text("0", 25f, ink, true)
        countColumn.addView(completedRideCountValue)
        summaryCard.addView(countColumn, LinearLayout.LayoutParams(0, -2, 1f))
        val fareColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        fareColumn.addView(text("TOPLAM KAZANÇ", 8f, secondary, true).apply { letterSpacing = .06f })
        completedRideFareValue = text("0 TL", 25f, yesil, true)
        fareColumn.addView(completedRideFareValue)
        summaryCard.addView(fareColumn, LinearLayout.LayoutParams(0, -2, 1f))
        rideFocusSummaryCard = summaryCard
        // Kazanç özeti çağrı ve aktif yolculuk alanlarının altında gösterilir.

        val requestsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(10))
            background = rounded(field, 16)
        }
        requestsCard.addView(text("YAKINDAKİ ÇAĞRILAR", 9f, secondary, true))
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
            background = rounded(Color.WHITE, 16)
            visibility = View.GONE
        }
        dock.addView(activeRideContainer, LinearLayout.LayoutParams(-1, -2))
        dock.addView(summaryCard, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(9)
        })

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
        var dockExpanded = true
        var dockTouchStartY = 0f
        fun setDockExpanded(expanded: Boolean) {
            if (dockExpanded == expanded) return
            dockExpanded = expanded
            val startHeight = dockScroll.layoutParams.height
            val targetHeight = dp(if (expanded) 270 else 68)
            ValueAnimator.ofInt(startHeight, targetHeight).apply {
                duration = 220L
                addUpdateListener { animator ->
                    dockScroll.layoutParams = dockScroll.layoutParams.apply {
                        height = animator.animatedValue as Int
                    }
                }
                start()
            }
        }
        dockHeader.contentDescription = "Paneli aşağı kaydırarak gizle, yukarı kaydırarak aç"
        dockHeader.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dockTouchStartY = event.rawY
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val deltaY = event.rawY - dockTouchStartY
                    if (deltaY > dp(35)) setDockExpanded(false)
                    else if (deltaY < -dp(35)) setDockExpanded(true)
                    else if (kotlin.math.abs(deltaY) < dp(8)) setDockExpanded(!dockExpanded)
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
                    if (deltaY > dp(20)) setDockExpanded(false)
                    else if (deltaY < -dp(20)) setDockExpanded(true)
                    else setDockExpanded(!dockExpanded)
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
        val driverBottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(6), dp(5), dp(6))
            setBackgroundColor(surface)
            elevation = dp(22).toFloat()
        }
        val driverTabCells = ArrayList<LinearLayout>()
        val driverTabTitles = listOf("Ana Sayfa", "Yolculuk")
        val driverTabSymbols = listOf("⌂", "▣")
        fun openDriverTab(index: Int) {
            driverTabCells.forEachIndexed { i, cell ->
                val selected = i == index
                cell.background = rounded(if (selected) Color.rgb(39, 55, 76) else Color.TRANSPARENT, 12)
                (cell.getChildAt(0) as TextView).setTextColor(if (selected) accent else secondary)
                (cell.getChildAt(1) as TextView).setTextColor(if (selected) accent else secondary)
            }
            when (index) {
                0 -> {
                    dockScroll.layoutParams = dockScroll.layoutParams.apply { height = dp(270) }
                    dockScroll.smoothScrollTo(0, 0)
                    firebaseStatus.text = "Ana sayfa • Yeni müşteri çağrıları"
                }
                1 -> {
                    dockScroll.layoutParams = dockScroll.layoutParams.apply { height = dp(270) }
                    if (activeRideId != null) {
                        dockScroll.post { dockScroll.smoothScrollTo(0, activeRideContainer.top) }
                        firebaseStatus.text = "Aktif yolculuk bilgileri açıldı."
                    } else {
                        firebaseStatus.text = "Aktif yolculuk yok. Yeni çağrılar ana sayfada görünür."
                        dockScroll.post { dockScroll.smoothScrollTo(0, 0) }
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
            .show()
    }

    private fun showDriverMenu() {
        val accent = Color.rgb(246, 190, 79)
        val surface = Color.rgb(16, 27, 43)
        val field = Color.rgb(31, 48, 70)
        val muted = Color.rgb(220, 232, 247)
        val items = listOf(
            Triple("●", "Hesap bilgileri", "Sürücü hesabını görüntüle"),
            Triple("ⓘ", "Uygulama bilgileri", "Sürüm ve uygulama bilgisi"),
            Triple("文", "Dil seçimi", "Uygulama dilini değiştir"),
            Triple("⌖", "Harita görünümü", "Açık veya koyu harita"),
            Triple("⚙", "Ayarlar", "Uygulama tercihleri"),
            Triple("↪", "Çıkış yap", "Sürücü hesabından güvenli çıkış")
        )
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.rgb(78, 105, 140))
            }
        }
        content.addView(TextView(this).apply {
            text = "MERSİGO  •  SÜRÜCÜ MENÜSÜ"
            textSize = 17f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(accent)
            letterSpacing = .04f
            setPadding(dp(2), dp(3), dp(2), dp(12))
        })
        val dialog = AlertDialog.Builder(this).setView(content).setNegativeButton("KAPAT", null).create()
        items.forEachIndexed { index, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    setColor(field)
                    cornerRadius = dp(15).toFloat()
                    setStroke(dp(1), Color.rgb(65, 91, 126))
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    when (index) {
                        0 -> {
                            val uid = driverUid
                            if (uid == null) {
                                AlertDialog.Builder(this@MainActivity).setTitle("Hesap bilgileri")
                                    .setMessage("Sürücü hesabı henüz yüklenmedi.")
                                    .setPositiveButton("KAPAT", null).show()
                            } else {
                                FirebaseFirestore.getInstance().collection("drivers").document(uid).get()
                                    .addOnSuccessListener { profile ->
                                        val name = profile.getString("displayName") ?: "Belirtilmedi"
                                        val email = profile.getString("email") ?: FirebaseAuth.getInstance().currentUser?.email ?: "Belirtilmedi"
                                        val plate = profile.getString("plateNumber") ?: profile.getString("plate") ?: "Belirtilmedi"
                                        val approval = profile.getString("approvalStatus") ?: "Belirtilmedi"
                                        AlertDialog.Builder(this@MainActivity).setTitle("Hesap bilgileri")
                                            .setMessage("Ad soyad: $name\\nE-posta: $email\\nPlaka: $plate\\nOnay durumu: $approval")
                                            .setPositiveButton("KAPAT", null).show()
                                    }
                                    .addOnFailureListener { error ->
                                        firebaseStatus.text = "Hesap bilgileri alınamadı: ${error.localizedMessage}"
                                    }
                            }
                        }
                        1 -> {
                            val version = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "Bilinmiyor" } catch (_: Exception) { "Bilinmiyor" }
                            AlertDialog.Builder(this@MainActivity).setTitle("Uygulama bilgileri")
                                .setMessage("MERSİGO Sürücü\nSürüm: $version").setPositiveButton("TAMAM", null).show()
                        }
                        2 -> showLanguagePicker()
                        3 -> {
                            nightMapMode = !nightMapMode
                            getSharedPreferences("map_theme", MODE_PRIVATE).edit().putBoolean("night", nightMapMode).apply()
                            applyMapTheme()
                            firebaseStatus.text = if (nightMapMode) "Koyu harita görünümü açık" else "Açık harita görünümü açık"
                        }
                        4 -> ayarlariGoster()
                        5 -> AlertDialog.Builder(this@MainActivity)
                            .setTitle("Çıkış yapılsın mı?")
                            .setMessage("Çıkış yapmadan önce çevrimiçi durumun kapatılacak.")
                            .setNegativeButton("VAZGEÇ", null)
                            .setPositiveButton("ÇIKIŞ YAP") { _, _ ->
                                val uid = driverUid
                                val finishLogout = {
                                    driverDocListener?.remove()
                                    pendingRidesListener?.remove()
                                    activeRideListener?.remove()
                                    completedRidesSummaryListener?.remove()
                                    presenceRef?.removeValue()
                                    clearPublicDriverLocation()
                                    stopDriverLocationUpdates()
                                    FirebaseAuth.getInstance().signOut()
                                    driverUid = null
                                    driverOnline = false
                                    showDriverLogin("Oturum kapatıldı. Devam etmek için tekrar giriş yap.")
                                }
                                if (uid != null && driverOnline) {
                                    FirebaseFirestore.getInstance().collection("drivers").document(uid).update("isOnline", false)
                                        .addOnSuccessListener { finishLogout() }
                                        .addOnFailureListener { error ->
                                            AlertDialog.Builder(this@MainActivity).setTitle("Çıkış yapılamadı")
                                                .setMessage("Çevrimdışı durumu kaydedilemedi: ${error.localizedMessage}")
                                                .setPositiveButton("TAMAM", null).show()
                                        }
                                } else finishLogout()
                            }.show()
                    }
                }
            }
            val icon = TextView(this).apply {
                text = item.first
                textSize = 22f
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(accent)
                background = GradientDrawable().apply { setColor(Color.rgb(58, 83, 119)); cornerRadius = dp(12).toFloat() }
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(12) })
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
            labels.addView(TextView(this).apply { text = item.second; textSize = 14f; typeface = Typeface.create("sans-serif", Typeface.BOLD); setTextColor(Color.WHITE) })
            labels.addView(TextView(this).apply { text = item.third; textSize = 11f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setTextColor(muted); setPadding(0, dp(3), 0, 0) })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply { text = "›"; textSize = 25f; typeface = Typeface.create("sans-serif", Typeface.BOLD); setTextColor(accent); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(22), -1))
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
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
                    .show()
            }
    }

    private fun showDriverAccountInfo() {
        val user = FirebaseAuth.getInstance().currentUser
        val email = user?.email ?: "E-posta bilgisi bulunamadı"
        val uid = user?.uid ?: "Hesap bilgisi bulunamadı"
        FirebaseFirestore.getInstance().collectionGroup("ratings")
            .whereEqualTo("rateeId", uid).get()
            .addOnSuccessListener { result ->
                val values = result.documents.mapNotNull { it.getLong("stars")?.toInt() }.filter { it in 1..5 }
                val average = if (values.isEmpty()) 0.0 else values.average()
                AlertDialog.Builder(this)
                    .setTitle("Sürücü hesabı")
                    .setMessage("E-posta: $email\\nHesap kimliği: $uid\\n\\n⭐ Puan: %.1f / 5\\nDeğerlendirme: %d".format(java.util.Locale.US, average, values.size))
                    .setPositiveButton("KAPAT", null)
                    .show()
            }
            .addOnFailureListener {
                AlertDialog.Builder(this).setTitle("Sürücü hesabı")
                    .setMessage("E-posta: $email\\nHesap kimliği: $uid\\nPuan bilgisi şu anda alınamadı.")
                    .setPositiveButton("KAPAT", null).show()
            }
    }

    private fun showRideRatingPrompt(rideId: String, rateeId: String, rateeRole: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val ratingRef = FirebaseFirestore.getInstance().collection("rideRequests")
            .document(rideId).collection("ratings").document(uid)
        ratingRef.get().addOnSuccessListener { existing ->
            if (existing.exists()) return@addOnSuccessListener
            val form = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(4))
            }
            form.addView(TextView(this).apply {
                text = "Yolcuyu 1 ile 5 yıldız arasında değerlendir."
                textSize = 14f
                setTextColor(Color.WHITE)
            })
            val stars = android.widget.RadioGroup(this).apply { orientation = android.widget.RadioGroup.HORIZONTAL }
            var selectedStars = 5
            (1..5).forEach { value ->
                stars.addView(android.widget.RadioButton(this).apply {
                    text = "★$value"
                    textSize = 13f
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
                    setTextColor(Color.WHITE)
                    setOnCheckedChangeListener { _, checked -> if (checked) selectedTags.add(tag) else selectedTags.remove(tag) }
                })
            }
            val comment = EditText(this).apply {
                hint = "Yorum (isteğe bağlı)"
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
    }

    private fun applyMapTheme() {
        // CARTO now requires an API key; use public OpenStreetMap tiles.
        mapView?.setTileSource(XYTileSource("OpenStreetMap", 0, 19, 256, ".png", arrayOf("https://tile.openstreetmap.org/")))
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
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Sürücü profili okunamadı: ${error.localizedMessage}"
                onlineButton.isEnabled = false
            }
    }

    private fun observeDriverProfile(driverRef: com.google.firebase.firestore.DocumentReference) {
        driverDocListener?.remove()
        driverDocListener = driverRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                firebaseStatus.text = "Sürücü durumu okunamadı: ${error.localizedMessage}"
                return@addSnapshotListener
            }
            if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
            val approval = snapshot.getString("approvalStatus") ?: "pending"
            driverOnline = snapshot.getBoolean("isOnline") == true
            startFloatingBubbleService()
            initializeDriverPresence(driverUid ?: return@addSnapshotListener)
            if (driverOnline) publishDriverPresenceOnline()
            if (approval != "approved") {
                firebaseStatus.text = "Hesap onay bekliyor. Yönetici onayından sonra çağrılar açılacak."
                onlineButton.isEnabled = false
                onlineButton.text = "YÖNETİCİ ONAYI BEKLENİYOR"
                onlineButton.background = arkaPlan(Color.rgb(120, 130, 140), dp(13))
                pendingRidesListener?.remove()
                ridesContainer.removeAllViews()
            } else {
                registerDriverFcmToken(driverRef)
                listenForCompletedRideSummary(driverUid ?: return@addSnapshotListener)
                restoreActiveDriverRide(driverUid ?: return@addSnapshotListener)
                onlineButton.isEnabled = true
                onlineButton.text = if (driverOnline) languageText("ÇEVRİMİÇİ", "ONLINE", "متصل", "В СЕТИ", "ONLINE") else languageText("ÇEVRİMDIŞI", "OFFLINE", "غير متصل", "НЕ В СЕТИ", "OFFLINE")
                onlineButton.background = arkaPlan(if (driverOnline) yesil else kirmizi, dp(13))
                firebaseStatus.text = if (driverOnline) "Çevrimiçisin. Yeni müşteri çağrıları bekleniyor." else "Onaylı sürücü hesabı. Çağrı almak için çevrimiçi ol."
                if (driverOnline) {
                    listenForPendingRides()
                    if (hasLocationPermission()) startDriverLocationUpdates()
                } else {
                    stopDriverLocationUpdates()
                    pendingRidesListener?.remove()
                    pendingRidesListener = null
                    pendingRideListeningStartedAtMillis = null
                    ridesContainer.removeAllViews()
                }
            }
        }
    }

    private fun restoreActiveDriverRide(uid: String) {
        if (activeRideId != null || activeRideListener != null || activeRideRestoreInProgress) return
        activeRideRestoreInProgress = true
        FirebaseFirestore.getInstance().collection("rideRequests")
            .whereEqualTo("driverId", uid)
            .get(com.google.firebase.firestore.Source.SERVER)
            .addOnSuccessListener { snapshot ->
                activeRideRestoreInProgress = false
                if (activeRideId != null || activeRideListener != null) return@addOnSuccessListener
                val active = snapshot.documents.filter { ride ->
                    ride.getString("status") in listOf("accepted", "arrived", "inProgress")
                }

                // Bir yolculuk zaten devam ediyorsa, yalnızca ondan ÖNCE kabul edilmiş
                // veya varış bildirimi verilmiş eski kayıtları güvenli biçimde iptal et.
                // Başlangıç zamanı ya da eski kaydın zamanı yoksa otomatik işlem yapma.
                val inProgressRide = active.singleOrNull { it.getString("status") == "inProgress" }
                val inProgressStartedAt = inProgressRide?.getDate("startedAt")
                val staleRideIds = if (inProgressRide != null && inProgressStartedAt != null) {
                    active.filter { ride ->
                        if (ride.id == inProgressRide.id) return@filter false
                        val status = ride.getString("status")
                        if (status !in listOf("accepted", "arrived")) return@filter false
                        val previousPhaseAt = if (status == "arrived") {
                            ride.getDate("driverArrivedAt")
                                ?: ride.getDate("acceptedAt")
                                ?: ride.getDate("createdAt")
                        } else {
                            ride.getDate("acceptedAt")
                                ?: ride.getDate("createdAt")
                        }
                        previousPhaseAt != null && previousPhaseAt.before(inProgressStartedAt)
                    }.map { it.id }.toSet()
                } else {
                    emptySet()
                }
                if (staleRideIds.isNotEmpty()) {
                    staleRideIds.forEach { staleId ->
                        FirebaseFirestore.getInstance().collection("rideRequests")
                            .document(staleId)
                            .update(
                                mapOf(
                                    "status" to "cancelled",
                                    "cancelledAt" to FieldValue.serverTimestamp(),
                                    "cancelledBy" to "driver"
                                )
                            )
                    }
                    firebaseStatus.text = "${staleRideIds.size} eski yolculuk kaydı iptal edildi. Devam eden yolculuk korunuyor."
                }
                val currentActive = active.filterNot { it.id in staleRideIds }
                if (currentActive.size > 1) {
                    // Birden fazla açık kayıt varsa hiçbirini otomatik seçme.
                    // Sürücüye kayıtları ayırt edebileceği bilgileri göster ve açık seçimini iste.
                    firebaseStatus.text = "Birden fazla açık yolculuk var. Devam etmek için doğru kaydı seç."
                    val density = resources.displayMetrics.density
                    fun dp(value: Int) = (value * density).toInt()
                    val listContent = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), dp(4), dp(16), dp(4))
                    }
                    val scroll = ScrollView(this).apply {
                        isFillViewport = true
                        addView(listContent)
                    }
                    currentActive.forEachIndexed { index, ride ->
                        val statusLabel = when (ride.getString("status")) {
                            "accepted" -> "Kabul edildi"
                            "arrived" -> "Alış noktasına ulaşıldı"
                            "inProgress" -> "Yolculuk devam ediyor"
                            else -> ride.get("status")?.toString() ?: "Bilinmiyor"
                        }
                        // Uzun adresleri ve kayıt kimliklerini sınırlı satırda göster.
                        val destination = (ride.get("destination") ?: ride.get("destinationAddress"))
                            ?.toString()?.takeIf { it.isNotBlank() }
                            ?: "Varış noktası belirtilmemiş"
                        val row = TextView(this).apply {
                            text = "$statusLabel\n$destination\nKayıt: ${ride.id}"
                            textSize = 14f
                            setTextColor(Color.WHITE)
                            setLineSpacing(dp(3).toFloat(), 1f)
                            maxLines = 4
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            background = GradientDrawable().apply {
                                setColor(Color.rgb(31, 48, 70))
                                cornerRadius = dp(12).toFloat()
                                setStroke(dp(1), Color.rgb(246, 190, 79))
                            }
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                if (activeRideId != null || activeRideListener != null) return@setOnClickListener
                                activeRideId = ride.id
                                observeActiveRide(ride.reference)
                                firebaseStatus.text = "Seçilen açık yolculuk yüklendi."
                                (parent as? View)?.let { (it.parent as? View)?.let { _ -> } }
                            }
                        }
                        listContent.addView(row, LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(8) })
                    }
                    val chooser = AlertDialog.Builder(this)
                        .setTitle("Açık yolculuk seç")
                        .setView(scroll)
                        .setNegativeButton("ŞİMDİ DEĞİL", null)
                        .create()
                    listContent.tag = chooser
                    // Seçimden sonra pencere kapansın.
                    for (i in 0 until listContent.childCount) {
                        listContent.getChildAt(i).setOnClickListener { view ->
                            val selected = currentActive.getOrNull(i) ?: return@setOnClickListener
                            if (activeRideId != null || activeRideListener != null) return@setOnClickListener
                            activeRideId = selected.id
                            observeActiveRide(selected.reference)
                            firebaseStatus.text = "Seçilen açık yolculuk yüklendi."
                            chooser.dismiss()
                        }
                    }
                    chooser.show()
                    chooser.window?.setLayout(
                        (resources.displayMetrics.widthPixels * 0.88f).toInt(),
                        dp(520).coerceAtMost((resources.displayMetrics.heightPixels * 0.72f).toInt())
                    )
                    return@addOnSuccessListener
                }
                val ride = currentActive.singleOrNull() ?: return@addOnSuccessListener
                activeRideId = ride.id
                observeActiveRide(ride.reference)
                firebaseStatus.text = "Açık yolculuk yeniden yüklendi."
            }
            .addOnFailureListener { error ->
                activeRideRestoreInProgress = false
                firebaseStatus.text = "Açık yolculuk geri yüklenemedi: ${error.localizedMessage}"
            }
    }

    private fun listenForCompletedRideSummary(uid: String) {
        completedRidesSummaryListener?.remove()
        // İlk kurulumdan önceki yolculuklar başlangıç toplamına dahil edilmez.
        // Başlangıç zamanı cihazda saklanır; sonraki açılışlarda değişmez.
        val summaryPrefs = getSharedPreferences("driver_ride_summary", MODE_PRIVATE)
        val baselineKey = "start_at_$uid"
        val summaryStartAt = summaryPrefs.getLong(baselineKey, 0L).let { saved ->
            if (saved > 0L) saved else System.currentTimeMillis().also { startAt ->
                summaryPrefs.edit().putLong(baselineKey, startAt).apply()
            }
        }
        completedRidesSummaryListener = FirebaseFirestore.getInstance()
            .collection("rideRequests")
            .whereEqualTo("driverId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    firebaseStatus.text = "Yolculuk toplamları alınamadı: ${error.localizedMessage}"
                    return@addSnapshotListener
                }
                val completed = snapshot?.documents.orEmpty().filter { ride ->
                    val completedAt = ride.getDate("completedAt")?.time ?: 0L
                    ride.getString("status") == "completed" && completedAt >= summaryStartAt
                }
                val totalFare = completed.sumOf {
                    (it.get("estimatedFare") as? Number)?.toLong() ?: 0L
                }
                if (::completedRideCountValue.isInitialized) {
                    completedRideCountValue.text = completed.size.toString()
                }
                if (::completedRideFareValue.isInitialized) {
                    completedRideFareValue.text = "%,d TL".format(Locale("tr", "TR"), totalFare)
                }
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
        Handler(Looper.getMainLooper()).postDelayed({            tone.release()
        }, 300L)
    }

    private fun toggleDriverOnline() {
        val uid = driverUid ?: return
        if (!driverOnline && !hasLocationPermission()) {
            ensureLocationPermission()
            firebaseStatus.text = "Çevrimiçi olmak için konum izni gerekiyor."
            return
        }
        if (!hasValidatedInternetConnection()) {
            firebaseStatus.text = "İnternet bağlantısı yok. Durum değiştirilmedi."
            return
        }
        val next = !driverOnline
        onlineButton.isEnabled = false
        onlineButton.text = languageText("GÜNCELLENİYOR", "UPDATING", "جارٍ التحديث", "ОБНОВЛЕНИЕ", "WIRD AKTUALISIERT")
        FirebaseFirestore.getInstance().collection("drivers").document(uid)
            .update("isOnline", next)
            .addOnSuccessListener {
                driverOnline = next
                playOnlineStatusTone(next)
                onlineButton.isEnabled = true
                onlineButton.text = if (next) languageText("ÇEVRİMİÇİ", "ONLINE", "متصل", "В СЕТИ", "ONLINE") else languageText("ÇEVRİMDIŞI", "OFFLINE", "غير متصل", "НЕ В СЕТИ", "OFFLINE")
                onlineButton.background = arkaPlan(if (next) yesil else kirmizi, dp(13))
                startFloatingBubbleService()
                if (next) {
                    publishDriverPresenceOnline()
                    if (hasLocationPermission()) startDriverLocationUpdates()
                } else {
                    presenceRef?.removeValue()
                    clearPublicDriverLocation()
                    stopDriverLocationUpdates()
                }
            }
            .addOnFailureListener { error ->
                onlineButton.isEnabled = true
                onlineButton.text = if (driverOnline) languageText("ÇEVRİMİÇİ", "ONLINE", "متصل", "В СЕТИ", "ONLINE") else languageText("ÇEVRİMDIŞI", "OFFLINE", "غير متصل", "НЕ В СЕТИ", "OFFLINE")
                onlineButton.background = arkaPlan(if (driverOnline) yesil else kirmizi, dp(13))
                firebaseStatus.text = "Durum değiştirilemedi: ${error.localizedMessage}"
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
            myLocationOverlay?.enableMyLocation()
            myLocationOverlay?.enableFollowLocation()
            val manager = getSystemService(LOCATION_SERVICE) as LocationManager
            val last = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (last != null) {
                mapView?.controller?.animateTo(GeoPoint(last.latitude, last.longitude))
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
        val size = (60 * resources.displayMetrics.density).toInt().coerceAtLeast(60)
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
                myLocationOverlay?.enableMyLocation()
                myLocationOverlay?.enableFollowLocation()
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
            myLocationOverlay?.enableMyLocation()
            if (driverOnline) startDriverLocationUpdates()
        }
    }

    private fun refreshCompassArrow() {
        val current = lastDriverLocation ?: return
        val heading = compassHeading ?: return
        myLocationOverlay?.onLocationChanged(Location(current).apply { bearing = heading }, null)
        mapView?.setMapOrientation(0f)
        mapView?.invalidate()
    }

    private fun startCompassUpdates() {
        val manager = getSystemService(SENSOR_SERVICE) as? SensorManager ?: return
        compassSensorManager = manager
        manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            manager.registerListener(compassListener, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    private fun stopCompassUpdates() {
        compassSensorManager?.unregisterListener(compassListener)
        compassSensorManager = null
    }

    private fun startDriverLocationUpdates() {
        if (!hasLocationPermission() || locationListener != null) return
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        locationManager = manager
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                lastDriverLocation = location
                updateNavigationVoice(location)
                if (navigationGuidanceActive) runOnUiThread { checkAndRecalculateOffRoute(location) }
                runOnUiThread {
                    myLocationOverlay?.enableMyLocation()
                    myLocationOverlay?.enableFollowLocation()
                    // Kamera takibini MyLocationNewOverlay yönetir; aynı GPS anında
                    // ikinci animateTo çağrısı kamera hareketini titretebiliyordu.
                    // Harita kuzey-yukarı sabit kalır; mavi ok pusulaya göre döner.
                    val displayLocation = Location(location)
                    displayLocation.bearing = compassHeading ?: navigationBearing(location) ?: location.bearing
                    myLocationOverlay?.onLocationChanged(displayLocation, null)
                    mapView?.setMapOrientation(0f)
                    if (activeRideCameraFocused) updateActiveRouteProgress(location)
                    mapView?.invalidate()
                }
                val ref = driverUid?.let { FirebaseFirestore.getInstance().collection("drivers").document(it) } ?: return
                ref.update(
                    mapOf(
                        "location" to mapOf("latitude" to location.latitude, "longitude" to location.longitude),
                        "latitude" to location.latitude,
                        "longitude" to location.longitude,
                        "locationUpdatedAt" to FieldValue.serverTimestamp()
                    )
                )
                publishPublicDriverLocation(location)
                activeRideId?.let { rideId ->
                    sendDriverLocationToRide(rideId, location)
                    checkPickupArrivalProximity(rideId, location)
                }
            }
        }
        locationListener = listener
        var gpsUpdatesStarted = false
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                // GPS'i daha sık dinle: 100 m varış eşiği küçük konum adımlarında kaçırılmasın.
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, listener)
                gpsUpdatesStarted = true
            }
        } catch (_: SecurityException) {
            firebaseStatus.text = "GPS konum izni verilmedi."
        } catch (_: Exception) {
            // Bazı cihazlarda GPS sağlayıcısı geçici olarak kullanılamayabilir.
        }
        try {
            // GPS yanında ağ konumunu da dinle; kapalı/kararsız GPS'te varış kontrolü devam etsin.
            manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, listener)
        } catch (_: SecurityException) {
            if (!gpsUpdatesStarted) {
                locationListener = null
                firebaseStatus.text = "Konum izni verilmedi."
                return
            }
        } catch (_: Exception) {
            if (!gpsUpdatesStarted) {
                locationListener = null
                firebaseStatus.text = "Konum sağlayıcısı başlatılamadı."
                return
            }
        }
        try {
            val lastGps = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            val lastNetwork = manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            val last = listOfNotNull(lastGps, lastNetwork).maxByOrNull { it.time }
            if (last != null) {
                lastDriverLocation = last
                publishPublicDriverLocation(last)
                mapView?.controller?.animateTo(GeoPoint(last.latitude, last.longitude))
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
        FirebaseFirestore.getInstance().collection("publicDriverLocations").document(uid)
            .set(mapOf(
                "isOnline" to true,
                "latitude" to location.latitude,
                "longitude" to location.longitude,
                "updatedAt" to FieldValue.serverTimestamp()
            ))
            .addOnFailureListener { error ->
                firebaseStatus.text = "Yolcu haritasına konum gönderilemedi: " + error.localizedMessage
            }
    }

    private fun clearPublicDriverLocation() {
        val uid = driverUid ?: return
        FirebaseFirestore.getInstance().collection("publicDriverLocations").document(uid).delete()
    }
    // GPS yönü düşük hızda kararsızsa, sıradaki güzergâh noktasının yönünü kullan.
    private fun navigationBearing(location: Location): Float? {
        if (location.hasBearing() && location.speed >= 1.2f) return location.bearing
        if (activeRoutePoints.size < 2) return if (location.hasBearing()) location.bearing else null

        val startIndex = activeRouteProgressIndex.coerceIn(0, activeRoutePoints.lastIndex)
        var nearestIndex = startIndex
        var nearestDistance = Float.MAX_VALUE
        for (index in startIndex until activeRoutePoints.size) {
            val point = activeRoutePoints[index]
            val distance = FloatArray(1)
            Location.distanceBetween(
                location.latitude, location.longitude,
                point.latitude, point.longitude, distance
            )
            if (distance[0] < nearestDistance) {
                nearestDistance = distance[0]
                nearestIndex = index
            }
        }
        if (nearestDistance > 80f) return if (location.hasBearing()) location.bearing else null
        val nextPoint = activeRoutePoints[(nearestIndex + 1).coerceAtMost(activeRoutePoints.lastIndex)]
        val target = Location("route").apply {
            latitude = nextPoint.latitude
            longitude = nextPoint.longitude
        }
        return location.bearingTo(target)
    }

    // Yolculuk ilerledikçe çizginin geride kalan kısmını kaldır; asıl rota listesi korunur.
    private fun updateActiveRouteProgress(location: Location) {
        if (!activeRideCameraFocused || activeRoutePoints.size < 2) return

        var nearestIndex = activeRouteProgressIndex.coerceIn(0, activeRoutePoints.lastIndex)
        var nearestDistance = Float.MAX_VALUE
        for (index in nearestIndex until activeRoutePoints.size) {
            val point = activeRoutePoints[index]
            val distance = FloatArray(1)
            Location.distanceBetween(
                location.latitude, location.longitude,
                point.latitude, point.longitude, distance
            )
            if (distance[0] < nearestDistance) {
                nearestDistance = distance[0]
                nearestIndex = index
            }
        }
        // Rota dışına çıkıldığında çizgiyi yanlışlıkla ileri atlama; yeniden rota hesabını bekle.
        if (nearestDistance > 55f) return
        if (nearestIndex > activeRouteProgressIndex) activeRouteProgressIndex = nearestIndex

        val remainingPoints = ArrayList<GeoPoint>()
        remainingPoints.add(GeoPoint(location.latitude, location.longitude))
        remainingPoints.addAll(activeRoutePoints.drop((activeRouteProgressIndex + 1).coerceAtMost(activeRoutePoints.size)))
        if (remainingPoints.size >= 2) {
            activeRouteLine?.setPoints(remainingPoints)
            activeRouteLineHalo?.setPoints(remainingPoints)
            mapView?.invalidate()
        }
    }

    private fun stopDriverLocationUpdates() {
        val listener = locationListener ?: return
        try { locationManager?.removeUpdates(listener) } catch (_: Exception) { }
        locationListener = null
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
            description = "Yeni taksi çağrıları için yumuşak sesli ve kısa titreşimli uyarı"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 180, 90, 180)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), audioAttributes)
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
            // Yumuşak, modern dört notalı çağrı melodisi; tiz harmonikler ve yüksek ses azaltıldı.
            val sampleRate = 44100
            val noteDuration = 0.34
            val notes = doubleArrayOf(659.25, 783.99, 987.77, 783.99)
            val sampleCount = (sampleRate * noteDuration * notes.size).toInt()
            val samples = ShortArray(sampleCount)
            for (i in samples.indices) {
                val t = i.toDouble() / sampleRate
                val localTime = t % noteDuration
                val noteIndex = (t / noteDuration).toInt().coerceIn(0, notes.lastIndex)
                val frequency = notes[noteIndex]
                val attack = (localTime / 0.045).coerceIn(0.0, 1.0)
                val release = ((noteDuration - localTime) / 0.11).coerceIn(0.0, 1.0)
                val envelope = attack * release
                val fundamental = kotlin.math.sin(2.0 * Math.PI * frequency * t)
                val softHarmonic = kotlin.math.sin(2.0 * Math.PI * frequency * 2.0 * t) * 0.08
                val value = ((fundamental + softHarmonic) * envelope * 10500.0).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                samples[i] = value.toShort()
            }
            val audioFormat = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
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
        if (!navigationVoiceEnabled || !navigationVoiceReady || !navigationGuidanceActive || navigationInstructions.isEmpty()) return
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

    private fun requestSeatbeltPrompt(rideId: String) {
        if (rideId.isBlank() || seatbeltPromptedRideIds.contains(rideId)) return
        pendingSeatbeltPromptRideId = rideId
        playPendingSeatbeltPrompt()
    }

    private fun playPendingSeatbeltPrompt() {
        val rideId = pendingSeatbeltPromptRideId ?: return
        if (!navigationVoiceReady || seatbeltPromptedRideIds.contains(rideId)) return
        val tts = navigationTts ?: return
        // This safety announcement is independent of the optional turn-by-turn voice setting.
        tts.setPitch(0.92f)
        val result = tts.speak(
            "Can güvenliğiniz için lütfen emniyet kemerinizi takınız.",
            TextToSpeech.QUEUE_FLUSH,
            null,
            "seatbelt_" + rideId
        )
        if (result == TextToSpeech.SUCCESS) {
            seatbeltPromptedRideIds.add(rideId)
            pendingSeatbeltPromptRideId = null
        }
    }

    private fun speakNavigation(message: String) {
        if (!navigationVoiceEnabled || !navigationVoiceReady) return
        navigationTts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "nav_" + System.currentTimeMillis())
    }

    private fun clearNavigationVoice() {
        navigationInstructions.clear()
        navigationTts?.stop()
    }

    // Draw the latest road route and fit its complete geometry into the map viewport.
    private fun drawActiveRoadRoute(startLat: Double, startLon: Double, endLat: Double, endLon: Double) {
        activeNavigationTarget = GeoPoint(endLat, endLon)
        val requestId = ++activeRouteRequestId
        Thread {
            try {
                val url = "https://router.project-osrm.org/route/v1/driving/$startLon,$startLat;$endLon,$endLat?overview=full&geometries=geojson&steps=true"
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
                                    navigationStepText(type, modifier, roadName)
                                )
                            )
                        }
                    }
                }
                val points = ArrayList<GeoPoint>(coordinates.length())
                for (i in 0 until coordinates.length()) {
                    val pair = coordinates.getJSONArray(i)
                    points.add(GeoPoint(pair.getDouble(1), pair.getDouble(0)))
                }
                runOnUiThread {
                    if (requestId != activeRouteRequestId) return@runOnUiThread
                    navigationInstructions.clear()
                    navigationInstructions.addAll(parsedInstructions)
                    activeRoutePoints = points
                    activeRouteProgressIndex = 0
                    activeRouteLine?.let { mapView?.overlays?.remove(it) }
                    activeRouteLineHalo?.let { mapView?.overlays?.remove(it) }
                    // Dark outer casing gives the teal navigation path clear contrast. (route overlay styling)
                    val halo = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.argb(235, 7, 12, 20)
                        outlinePaint.strokeWidth = dp(13).toFloat()
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                        outlinePaint.isAntiAlias = true
                    }
                    val line = Polyline().apply {
                        setPoints(points)
                        outlinePaint.color = Color.rgb(25, 118, 255)
                        outlinePaint.strokeWidth = dp(7).toFloat()
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                        outlinePaint.isAntiAlias = true
                    }
                    activeRouteLineHalo = halo
                    activeRouteLine = line
                    mapView?.overlays?.add(halo)
                    mapView?.overlays?.add(line)
                    if (points.size >= 2 && !activeRideCameraFocused) {
                        mapView?.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), true, dp(56))
                    } else if (activeRideCameraFocused) {
                        mapView?.controller?.setZoom(18.5)
                        lastDriverLocation?.let { mapView?.controller?.animateTo(GeoPoint(it.latitude, it.longitude)) }
                    }
                    mapView?.invalidate()
                }
            } catch (_: Exception) { }
        }.start()
    }

    private fun checkAndRecalculateOffRoute(location: Location) {
        val now = System.currentTimeMillis()
        if (now - lastOffRouteCheckMillis < 3000L) return
        lastOffRouteCheckMillis = now
        if (activeRoutePoints.size < 2 || now - lastRouteRecalculationMillis < 12000L) return
        val target = activeNavigationTarget ?: return

        // GPS drift tolerance: only recalculate after the vehicle is clearly away from the route.
        var nearestMeters = Float.MAX_VALUE
        val distance = FloatArray(1)
        for (point in activeRoutePoints) {
            Location.distanceBetween(location.latitude, location.longitude, point.latitude, point.longitude, distance)
            if (distance[0] < nearestMeters) nearestMeters = distance[0]
            if (nearestMeters <= 35f) break
        }
        if (nearestMeters > 75f) {
            lastRouteRecalculationMillis = now
            firebaseStatus.text = "Güzergâhtan ayrıldın. Yeni rota hesaplanıyor..."
            drawActiveRoadRoute(location.latitude, location.longitude, target.latitude, target.longitude)
        }
    }

    private fun listenForPendingRides() {
        if (pendingRidesListener != null) return
        // Only show calls created after this driver session became online.
        pendingRideListeningStartedAtMillis = System.currentTimeMillis()
        pendingRidesListener = FirebaseFirestore.getInstance().collection("rideRequests")
            .whereEqualTo("status", "pending")
            .whereEqualTo("targetDriverId", driverUid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    firebaseStatus.text = "Çağrılar alınamadı: ${error.localizedMessage}"
                    return@addSnapshotListener
                }
                // Stop animations from removed cards before rebuilding the list.
                pendingRideAnimators.forEach { it.cancel() }
                pendingRideAnimators.clear()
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
                // Ignore old pending requests left behind from earlier sessions.
                // Keep a 2-minute grace period for a passenger request created just
                // before the driver switched online.
                val sessionCutoff = (pendingRideListeningStartedAtMillis
                    ?: System.currentTimeMillis()) - 2 * 60 * 1000L
                val nowMillis = System.currentTimeMillis()
                val documents = snapshot?.documents.orEmpty().filter { ride ->
                    val targetDriver = ride.getString("targetDriverId")
                    if (!targetDriver.isNullOrBlank() && targetDriver != driverUid) return@filter false
                    val createdAt = ride.getTimestamp("createdAt")?.toDate()?.time
                    createdAt != null && createdAt >= sessionCutoff && createdAt <= nowMillis + 60_000L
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
                    val activeMap = mapView
                    if (pickupLat != null && pickupLon != null && activeMap != null) {
                        val marker = Marker(activeMap).apply {
                            position = GeoPoint(pickupLat, pickupLon)
                            title = "Yeni müşteri çağrısı"
                            snippet = "Varış: $destination"
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            icon = android.graphics.drawable.BitmapDrawable(resources, createMapPin(Color.rgb(0, 157, 145)))
                        }
                        customerMarkers[ride.id] = marker
                        activeMap.overlays.add(marker)
                        if (customerMarkers.size == 1) {
                            activeMap.controller?.animateTo(marker.position)
                            activeMap.controller?.setZoom(16.5)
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
                            setColor(Color.rgb(13, 29, 48))
                            cornerRadius = dp(18).toFloat()
                            setStroke(dp(1), Color.rgb(218, 166, 45))
                        }
                        elevation = dp(4).toFloat()
                    }
                    acceptCard.addView(TextView(this).apply {
                        text = "YENİ ÇAĞRI"
                        textSize = 11f
                        letterSpacing = .12f
                        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                        setTextColor(Color.rgb(255, 198, 65))
                        gravity = Gravity.CENTER
                    }, LinearLayout.LayoutParams(MATCH, dp(22)))
                    acceptCard.addView(TextView(this).apply {
                        text = "Yeni yolculuk talebi"
                        textSize = 12f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        setTextColor(Color.rgb(225, 232, 240))
                        gravity = Gravity.CENTER
                        setPadding(0, 0, 0, dp(2))
                    }, LinearLayout.LayoutParams(MATCH, WRAP))
                    ridesContainer.addView(acceptCard, genislik(MATCH, WRAP, dp(10)))

                    // Kabul düğmesi kaydırma alanından ayrı, parlak ve doğrudan dokunulabilir.
                    val acceptButton = TextView(this).apply {
                        text = "✦  KABUL ET  ✦"
                        gravity = Gravity.CENTER
                        textSize = 17f
                        letterSpacing = .08f
                        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                        setTextColor(Color.rgb(10, 35, 28))
                        setPadding(dp(12), 0, dp(12), 0)
                        background = GradientDrawable(
                            GradientDrawable.Orientation.LEFT_RIGHT,
                            intArrayOf(Color.rgb(255, 218, 76), Color.rgb(255, 178, 35), Color.rgb(255, 218, 76))
                        ).apply {
                            cornerRadius = dp(17).toFloat()
                            setStroke(dp(2), Color.rgb(255, 239, 160))
                        }
                        elevation = dp(12).toFloat()
                        setShadowLayer(dp(10).toFloat(), 0f, 0f, Color.rgb(255, 190, 45))
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Yolculuğu kabul et"
                        setOnClickListener {
                            isEnabled = false
                            alpha = 0.75f
                            acceptRide(ride.reference) {
                                isEnabled = true
                                alpha = 1f
                                text = "✦  KABUL ET  ✦"
                            }
                        }
                    }
                    ridesContainer.addView(acceptButton, genislik(MATCH, dp(58), dp(9)))
                    val pulseAnimator = android.animation.ObjectAnimator.ofFloat(
                        acceptButton, View.ALPHA, 1f, 0.78f, 1f
                    ).apply {
                        duration = 900L
                        repeatCount = android.animation.ValueAnimator.INFINITE
                        repeatMode = android.animation.ValueAnimator.REVERSE
                    }
                    pendingRideAnimators.add(pulseAnimator)
                    pulseAnimator.start()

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
            if (observedPaymentMethodRideId != rideRef.id) {
                paymentMethodChangeListener?.remove()
                finalFareProposalListener?.remove()
                observedPaymentMethodRideId = rideRef.id
                lastShownPaymentMethodChangeId = null
                lastDriverFinalFareProposalStatus = null
                listenForDriverPaymentMethodChange(rideRef.id)
                listenForDriverFinalFareProposal(rideRef.id)
            }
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
                activeRideId = null
                activeRideListener?.remove()
                activeRideListener = null
                paymentMethodChangeListener?.remove()
                paymentMethodChangeListener = null
                finalFareProposalListener?.remove()
                finalFareProposalListener = null
                observedPaymentMethodRideId = null
                lastShownPaymentMethodChangeId = null
                lastDriverFinalFareProposalStatus = null
            }
        }
    }

    private fun listenForDriverPaymentMethodChange(rideId: String) {
        paymentMethodChangeListener?.remove()
        paymentMethodChangeListener = FirebaseFirestore.getInstance()
            .collection("ridePaymentMethodChanges").document(rideId)
            .addSnapshotListener { change, error ->
                if (error != null || change == null || !change.exists()) return@addSnapshotListener
                if (change.getString("status") != "pending") {
                    // Permit a fresh request after a previous change was rejected or confirmed.
                    lastShownPaymentMethodChangeId = null
                    return@addSnapshotListener
                }
                val requesterRole = change.getString("requesterRole")
                if (requesterRole == "driver") {
                    firebaseStatus.text = "Ödeme yöntemi değişikliği yolcu onayını bekliyor."
                    return@addSnapshotListener
                }
                if (requesterRole != "passenger") return@addSnapshotListener
                if (lastShownPaymentMethodChangeId == change.id) return@addSnapshotListener
                lastShownPaymentMethodChangeId = change.id
                val from = if (change.getString("fromMethod") == "card") "Kart" else "Nakit"
                val to = if (change.getString("toMethod") == "card") "Kart" else "Nakit"
                AlertDialog.Builder(this)
                    .setTitle("Ödeme yöntemi değişikliği")
                    .setMessage("Yolcu ödeme yöntemini $from yerine $to yapmak istiyor. Onaylıyor musun?")
                    .setCancelable(false)
                    .setNegativeButton("REDDET") { _, _ ->
                        FirebaseFunctions.getInstance().getHttpsCallable("respondRidePaymentMethodChange")
                            .call(mapOf("rideId" to rideId, "approve" to false))
                            .addOnFailureListener { e ->
                                firebaseStatus.text = "Yanıt gönderilemedi: ${e.localizedMessage}"
                                lastShownPaymentMethodChangeId = null
                            }
                    }
                    .setPositiveButton("ONAYLA") { _, _ ->
                        FirebaseFunctions.getInstance().getHttpsCallable("respondRidePaymentMethodChange")
                            .call(mapOf("rideId" to rideId, "approve" to true))
                            .addOnSuccessListener {
                                firebaseStatus.text = "Ödeme yöntemi değişikliği onaylandı."
                            }
                            .addOnFailureListener { e ->
                                firebaseStatus.text = "Onay gönderilemedi: ${e.localizedMessage}"
                                lastShownPaymentMethodChangeId = null
                            }
                    }
                    .show()
            }
    }

    private fun listenForDriverFinalFareProposal(rideId: String) {
        finalFareProposalListener?.remove()
        finalFareProposalListener = FirebaseFirestore.getInstance()
            .collection("rideFinalFareProposals").document(rideId)
            .addSnapshotListener { proposal, error ->
                if (error != null || proposal == null || !proposal.exists()) return@addSnapshotListener
                val status = proposal.getString("status") ?: return@addSnapshotListener
                if (status == lastDriverFinalFareProposalStatus) return@addSnapshotListener
                lastDriverFinalFareProposalStatus = status
                when (status) {
                    "pending" -> firebaseStatus.text = "Kesin ücret yolcu onayını bekliyor."
                    "rejected" -> {
                        firebaseStatus.text = "Yolcu kesin ücreti onaylamadı. Ücreti görüşüp yeniden gönderebilirsin."
                        AlertDialog.Builder(this)
                            .setTitle("Kesin ücret onaylanmadı")
                            .setMessage("Yolcu bildirilen ücreti onaylamadı. Yolculuk devam ediyor; ücret üzerinde anlaşınca yeni bir tutar gönderebilirsin.")
                            .setPositiveButton("TAMAM", null)
                            .show()
                    }
                    "confirmed" -> firebaseStatus.text = "Yolcu kesin ücreti onayladı."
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
        activeRoutePoints = emptyList()
        activeRouteProgressIndex = 0
        activeRouteLineHalo = null
        lastActiveRouteKey = null
        activeRouteRequestId++
        clearNavigationVoice()
        activeCustomerPhone = ""
        if (::activeCallAction.isInitialized) {
            (activeCallAction.parent as? View)?.visibility = View.GONE
        }
        activeRideContainer.removeAllViews()
        activeRideContainer.visibility = View.GONE
        activeRideId = null
        setRideFocusMode(false)
        firebaseStatus.text = "Yolculuk iptal edildi. Eski yolculuk bilgileri temizlendi."
        lastDriverLocation?.let { mapView?.controller?.animateTo(GeoPoint(it.latitude, it.longitude)) }
        mapView?.invalidate()
    }

    // Sürücü alış noktasına 100 metre yaklaştığında "ULAŞTI" aşamasını görünür yap.
    // Bu işaret yerel tutulur; Firestore kuralları sürücünün bu ek alanı yazmasına izin vermez.
    private fun checkPickupArrivalProximity(rideId: String, location: Location) {
        if (locallyArrivalReadyRideId == rideId) return
        val rideRef = FirebaseFirestore.getInstance().collection("rideRequests").document(rideId)
        rideRef.get().addOnSuccessListener { snapshot ->
            if (!snapshot.exists() || snapshot.getString("status") != "accepted") return@addOnSuccessListener
            val pickup = snapshot.get("pickup") as? Map<*, *> ?: return@addOnSuccessListener
            val pickupLat = (pickup["latitude"] as? Number)?.toDouble() ?: return@addOnSuccessListener
            val pickupLon = (pickup["longitude"] as? Number)?.toDouble() ?: return@addOnSuccessListener
            val distance = FloatArray(1)
            Location.distanceBetween(location.latitude, location.longitude, pickupLat, pickupLon, distance)
            if (distance[0] <= 100f && locallyArrivalReadyRideId != rideId) {
                // 100 metre esigine girince ULAŞTI adimini kullanici kaydirmadan otomatik tamamla.
                locallyArrivalReadyRideId = rideId
                markDriverArrived(rideRef, pickupLat, pickupLon, location)
            }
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
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.rgb(17, 29, 46))
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), color)
            }
            elevation = dp(5).toFloat()
        }
        panel.addView(TextView(this).apply {
            text = "$label   •   SAĞA KAYDIR"
            gravity = Gravity.CENTER
            textSize = 14f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(Color.WHITE)
            letterSpacing = 0.025f
            setPadding(0, dp(2), 0, dp(3))
        }, LinearLayout.LayoutParams(MATCH, dp(27)))
        val slider = android.widget.SeekBar(this).apply {
            max = 100
            progress = 0
            thumb = android.graphics.drawable.BitmapDrawable(resources, createArrivalSliderThumb(color))
            thumbOffset = dp(28)
            minHeight = dp(58)
            splitTrack = false
            progressDrawable = GradientDrawable().apply {
                setColor(Color.argb(65, Color.red(color), Color.green(color), Color.blue(color)))
                cornerRadius = dp(12).toFloat()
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

    private fun setRideFocusMode(enabled: Boolean) {
        rideFocusModeActive = enabled
        val normalVisibility = if (enabled) View.GONE else View.VISIBLE
        rideFocusTopBar?.visibility = normalVisibility
        if (enabled) incomingRideFlashView?.visibility = View.GONE
        if (enabled) rideFocusContactActions?.visibility = View.GONE
        rideFocusLocateButton?.visibility = normalVisibility
        firebaseStatus.visibility = normalVisibility
        rideFocusDockHeader?.visibility = normalVisibility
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
        navigationGuidanceActive = status == "accepted" || status == "inProgress"
        if (status != "inProgress") activeRideCameraFocused = false
        if (status != "accepted") activePickupCameraFocused = false
        setRideFocusMode(status == "inProgress")
        rideDestinationPanel?.visibility = if (status == "inProgress") View.VISIBLE else View.GONE
        if (status == "completed" || status == "cancelled") {
            if (status == "completed") {
                val passengerId = snapshot.getString("customerId").orEmpty()
                if (passengerId.isNotBlank()) showRideRatingPrompt(rideRef.id, passengerId, "passenger")
            }
            activeRideContainer.removeAllViews()
            activeRideContainer.visibility = View.GONE
            activeCustomerPhone = ""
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
            activeRouteLine = null
            activeRoutePoints = emptyList()
            activeRouteProgressIndex = 0
            activeRouteLineHalo = null
            lastActiveRouteKey = null
            activeRouteRequestId++
            clearNavigationVoice()
            mapView?.invalidate()
            return
        }
        activeRideContainer.visibility = View.VISIBLE
        activeRideContainer.removeAllViews()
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
        // Çağrı kabul edilince alış noktası görünür kalacak yakın ölçeğe geç;
        // GPS güncellemeleri mavi oku ekran merkezinde tutmaya devam eder.
        if (status == "accepted" && !activePickupCameraFocused) {
            activePickupCameraFocused = true
            mapView?.controller?.setZoom(18.5)
            myLocationOverlay?.enableFollowLocation()
            lastDriverLocation?.let { current ->
                mapView?.controller?.animateTo(GeoPoint(current.latitude, current.longitude))
            }
        }
        if (status == "inProgress" && !activeRideCameraFocused) {
            activeRideCameraFocused = true
            mapView?.controller?.setZoom(18.5)
            myLocationOverlay?.enableFollowLocation()
            lastDriverLocation?.let { current ->
                mapView?.controller?.animateTo(GeoPoint(current.latitude, current.longitude))
            }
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
                activeRouteLine = null
                activeRoutePoints = emptyList()
                activeRouteProgressIndex = 0
                activeRouteLineHalo = null
                mapView?.invalidate()
                when (status) {
                    "accepted" -> if (driverLat != null && driverLon != null) {
                        drawActiveRoadRoute(driverLat, driverLon, lat, lon)
                    }
                    "arrived" -> if (destinationLat != null && destinationLon != null) {
                        drawActiveRoadRoute(lat, lon, destinationLat, destinationLon)
                    }
                    "inProgress" -> if (targetLat != null && targetLon != null) {
                        drawActiveRoadRoute(driverLat ?: lat, driverLon ?: lon, targetLat, targetLon)
                    }
                }
            }
            val pickupMarker = customerMarkers[rideRef.id] ?: Marker(mapView).apply {
                title = "Yolcunun alış konumu"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                icon = android.graphics.drawable.BitmapDrawable(resources, createMapPin(Color.rgb(0, 157, 145)))
            }.also { customerMarkers[rideRef.id] = it; mapView?.overlays?.add(it) }
            pickupMarker.position = GeoPoint(lat, lon)
            if (stop1Lat != null && stop1Lon != null) {
                val marker1 = activeStop1Marker ?: Marker(mapView).apply {
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = android.graphics.drawable.BitmapDrawable(resources, createMapPin(Color.rgb(135, 95, 190)))
                }.also { activeStop1Marker = it; mapView?.overlays?.add(it) }
                marker1.position = GeoPoint(stop1Lat, stop1Lon)
                marker1.title = "1. Durak"
                marker1.snippet = snapshot.getString("stop1") ?: "1. durak adresi"
            } else {
                activeStop1Marker?.let { mapView?.overlays?.remove(it) }
                activeStop1Marker = null
            }
            if (stop2Lat != null && stop2Lon != null) {
                val marker2 = activeStop2Marker ?: Marker(mapView).apply {
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = android.graphics.drawable.BitmapDrawable(resources, createMapPin(Color.rgb(135, 95, 190)))
                }.also { activeStop2Marker = it; mapView?.overlays?.add(it) }
                marker2.position = GeoPoint(stop2Lat, stop2Lon)
                marker2.title = "2. Durak"
                marker2.snippet = snapshot.getString("stop2") ?: "2. durak adresi"
            } else {
                activeStop2Marker?.let { mapView?.overlays?.remove(it) }
                activeStop2Marker = null
            }
            if (destinationLat != null && destinationLon != null) {
                val target = GeoPoint(destinationLat, destinationLon)
                val destinationPin = activeDestinationMarker ?: Marker(mapView).apply {
                    title = "Yeni varış noktası"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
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
        val distanceKm = (snapshot.get("distanceKm") as? Number)?.toDouble()
        val fare = (snapshot.get("estimatedFare") as? Number)?.toInt()
        val passengerCount = (snapshot.get("passengerCount") as? Number)?.toInt() ?: 1
        val stopSummary = if (hasTwoStops) {
            "\n1. Durak: ${snapshot.getString("stop1").orEmpty()}\n2. Durak: ${snapshot.getString("stop2").orEmpty()}"
        } else ""
        val title = TextView(this).apply {
            text = "AKTİF YOLCULUK"
            textSize = 12f
            setTextColor(Color.rgb(25, 118, 255))
            typeface = Typeface.DEFAULT_BOLD
        }
        activeRideContainer.addView(title)
        activeRideContainer.addView(TextView(this).apply {
            text = "Durum: " + when (status) {
                "accepted" -> "Müşteriye doğru yoldasın"
                "arrived" -> "Müşteriye ulaştın"
                "inProgress" -> "Yolculuk devam ediyor"
                else -> status
            } + "\nYolcu sayısı: $passengerCount kişi" + stopSummary +
                "\n" + (if (status == "inProgress" && hasTwoStops && currentStopIndex < 2) "Sıradaki durak: $targetLabel" else "Varış: $destination") +
                (if (distanceKm != null && fare != null) "\nMesafe: %.1f km  •  Ücret: %d TL".format(Locale.getDefault(), distanceKm, fare) else "\nÜcret bilgisi yok")
            textSize = 14f
            setTextColor(Color.rgb(24, 31, 38))
            setPadding(0, dp(7), 0, dp(8))
        })
        // Numara yalnızca yolcu açıkça izin verdiyse ve bu sürücü yolculuğu kabul ettiyse alınır.
        activeCustomerPhone = ""
        (activeCallAction.parent as? View)?.visibility = View.GONE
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
                            if (!rideFocusModeActive) (activeCallAction.parent as? View)?.visibility = View.VISIBLE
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
            "arrived" -> addSwipeAction(activeRideContainer, "YOLCULUĞU BAŞLAT", Color.rgb(25, 118, 255)) {
                if (destinationLat == null || destinationLon == null) {
                    firebaseStatus.text = "Varış koordinatı kayıtlı değil. Müşteri çağrısını yeni sürümden oluşturmalı."
                    return@addSwipeAction
                }
                rideRef.update(
                    mapOf("status" to "inProgress", "startedAt" to FieldValue.serverTimestamp())
                ).addOnSuccessListener {
                    requestSeatbeltPrompt(rideRef.id)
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
                if (targetLat != null && targetLon != null) {
                    activeRideContainer.addView(Button(this).apply {
                        text = "GOOGLE HARİTALAR'DA AÇ"
                        isAllCaps = false
                        textSize = 13f
                        setTextColor(Color.WHITE)
                        background = arkaPlan(Color.rgb(35, 112, 75), 12)
                        setOnClickListener {
                            val googleNav = Uri.parse("google.navigation:q=$targetLat,$targetLon&mode=d")
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, googleNav).setPackage("com.google.android.apps.maps"))
                            } catch (_: Exception) {
                                try {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$targetLat,$targetLon&travelmode=driving")))
                                } catch (_: Exception) {
                                    firebaseStatus.text = "Google Haritalar açılamadı. Uygulamanın yüklü olduğunu kontrol et."
                                }
                            }
                        }
                    }, genislik(MATCH, dp(46), dp(5)))
                }
                if (hasTwoStops && currentStopIndex < 2) {
                    val stopButtonText = if (currentStopIndex == 0) "1. DURAĞA ULAŞTIM · ONAYLA" else "2. DURAĞA ULAŞTIM · ONAYLA"
                    activeRideContainer.addView(Button(this).apply {
                        text = stopButtonText
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        textSize = 14f
                        background = arkaPlan(Color.rgb(135, 95, 190), 13)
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
                addSwipeAction(activeRideContainer, "YOLCULUĞU SONLANDIR", Color.rgb(0, 157, 105)) {
                val fareText = if (fare != null) "%,d ₺".format(Locale("tr", "TR"), fare) else ""
                val finalFareInput = EditText(this@MainActivity).apply {
                    hint = "Kesin yolculuk ücreti (TL)"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setText(fareText.replace(".", "").replace(",", "").replace(" ₺", ""))
                    textSize = 22f
                    gravity = Gravity.CENTER
                }
                val turquoise = Color.rgb(0, 177, 181)
                val confirmationContent = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = arkaPlan(Color.WHITE, 26)
                    setPadding(dp(22), dp(22), dp(22), dp(18))
                    addView(finalFareInput, LinearLayout.LayoutParams(MATCH, dp(58)))
                    addView(TextView(this@MainActivity).apply {
                        text = "KESİN ÜCRET ONAYI"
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
                    .setPositiveButton("✓  ÜCRETİ YOLCUYA GÖNDER") { _, _ ->
                        val finalFare = finalFareInput.text.toString().toIntOrNull()
                        if (finalFare == null || finalFare <= 0) {
                            firebaseStatus.text = "Geçerli bir kesin ücret girin."
                            return@setPositiveButton
                        }
                        firebaseStatus.text = "Kesin ücret yolcu onayına gönderiliyor..."
                        FirebaseFunctions.getInstance().getHttpsCallable("proposeRideFinalFare")
                            .call(mapOf("rideId" to rideRef.id, "finalFare" to finalFare))
                            .addOnSuccessListener {
                                firebaseStatus.text = "Ücret yolcuya gönderildi. Yolcu onayı bekleniyor."
                            }
                            .addOnFailureListener { error ->
                                firebaseStatus.text = "Ücret gönderilemedi: ${error.localizedMessage}"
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
        if (status in listOf("accepted", "arrived", "inProgress")) {
            val currentMethod = snapshot.getString("paymentMethod") ?: "cash"
            activeRideContainer.addView(Button(this).apply {
                text = "ÖDEME: ${if (currentMethod == "card") "KART (TEST)" else "NAKİT"} • DEĞİŞTİR"
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = arkaPlan(mavi, 13)
                setOnClickListener { requestDriverPaymentMethodChange(rideRef.id, currentMethod) }
            }, genislik(MATCH, dp(44), dp(2)))
        }
        activeRideContainer.addView(Button(this).apply {
            text = "YOLCULUĞU İPTAL ET"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = arkaPlan(kirmizi, 13)
            setOnClickListener { confirmDriverCancellation(rideRef) }
        }, genislik(MATCH, dp(48), dp(2)))
        if (status == "inProgress") {
            // Sürüş sırasında yalnızca harita ve yolculuk işlem düğmeleri görünür.
            activeRideContainer.getChildAt(0)?.visibility = View.GONE
            activeRideContainer.getChildAt(1)?.visibility = View.GONE
        }
    }

    private fun requestDriverPaymentMethodChange(rideId: String, currentMethod: String) {
        if (currentMethod !in listOf("cash", "card")) {
            firebaseStatus.text = "Mevcut ödeme yöntemi okunamadı."
            return
        }
        val target = if (currentMethod == "cash") "card" else "cash"
        val targetLabel = if (target == "card") "Kart (test)" else "Nakit"
        AlertDialog.Builder(this)
            .setTitle("Ödeme yöntemini değiştir")
            .setMessage("Ödeme yöntemi $targetLabel olarak değiştirilmek üzere yolcuya gönderilecek. Değişiklik yalnızca yolcu onaylarsa geçerli olur. Kart seçeneği test amaçlıdır; tahsilat yapılmaz.")
            .setNegativeButton("VAZGEÇ", null)
            .setPositiveButton("YOLCUYA GÖNDER") { _, _ ->
                FirebaseFunctions.getInstance().getHttpsCallable("requestRidePaymentMethodChange")
                    .call(mapOf("rideId" to rideId, "toMethod" to target))
                    .addOnSuccessListener {
                        firebaseStatus.text = "Ödeme yöntemi değişikliği yolcu onayına gönderildi."
                    }
                    .addOnFailureListener { error ->
                        firebaseStatus.text = "Değişiklik isteği gönderilemedi: ${error.localizedMessage}"
                    }
            }
            .show()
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

    private fun acceptRide(
        rideRef: com.google.firebase.firestore.DocumentReference,
        onFailure: () -> Unit
    ) {
        val uid = driverUid ?: run { onFailure(); return }
        firebaseStatus.text = "Yolculuk kabul ediliyor..."
        val db = FirebaseFirestore.getInstance()
        val driverRef = db.collection("drivers").document(uid)
        // Transaction çevrimdışıyken sıraya alınmaz; çağrı ve sürücü durumu
        // sunucuda birlikte doğrulanır, aynı talebi yalnızca bir sürücü alabilir.
        db.runTransaction { transaction ->
            val driver = transaction.get(driverRef)
            val ride = transaction.get(rideRef)
            if (!driver.exists() ||
                driver.getBoolean("isOnline") != true ||
                driver.getString("approvalStatus") != "approved" ||
                !ride.exists() ||
                ride.getString("status") != "pending" ||
                ride.getString("targetDriverId") != uid) {
                throw IllegalStateException("Çağrı artık uygun değil veya bağlantı yok.")
            }
            transaction.update(
                rideRef,
                mapOf(
                    "driverId" to uid,
                    "status" to "accepted",
                    "acceptedAt" to FieldValue.serverTimestamp()
                )
            )
            true
        }.addOnSuccessListener {
            stopIncomingRideRingtone()
            activeRideId = rideRef.id
            observeActiveRide(rideRef)

            // Kabul sonrası ilk aktif aşama alış konumuna navigasyondur.
            startDriverLocationUpdates()
            val currentFix = try {
                val manager = getSystemService(LOCATION_SERVICE) as LocationManager
                val gps = if (hasLocationPermission()) manager.getLastKnownLocation(LocationManager.GPS_PROVIDER) else null
                val network = if (hasLocationPermission()) manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) else null
                listOfNotNull(lastDriverLocation, gps, network).maxByOrNull { it.time }
            } catch (_: SecurityException) {
                lastDriverLocation
            } catch (_: Exception) {
                lastDriverLocation
            }
            if (currentFix != null) {
                lastDriverLocation = currentFix
                sendDriverLocationToRide(rideRef.id, currentFix)
                // Kabul anında sürücü zaten alış noktasının 100 m içindeyse
                // bir sonraki GPS hareketini beklemeden varış kontrolünü başlat.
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
            onFailure()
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
        AlertDialog.Builder(this)
            .setTitle("Ayarlar")
            .setMessage("Rehber erişimi: $rehber\nBildirimler: $bildirim\n\nVarsayılan Telefon uygulamanız değiştirilmeyecek.")
            .setPositiveButton("KAPAT", null)
            .show()
    }

    private fun arkaPlan(renk: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(renk)
            cornerRadius = radius.toFloat()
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
        startFloatingBubbleService()
        mapView?.onResume()
        startCompassUpdates()
        driverUid?.let { restoreActiveDriverRide(it) }
        if (hasLocationPermission()) {
            myLocationOverlay?.enableMyLocation()
            if (driverOnline) startDriverLocationUpdates()
        }
    }

    override fun onPause() {
        // Çevrimiçi sürücü arka plana geçtiğinde canlı konum ve çağrı dinleyicisi çalışmaya devam etsin.
        stopCompassUpdates()
        mapView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        stopDriverLocationUpdates()
        // Uygulama gerçekten kapatılırken çevrimiçi durumunu kapat.
        // onDestroy her zorla durdurma/çökme senaryosunda çalışmayabilir;
        // beklenmeyen bağlantı kopmaları için RTDB onDisconnect ayrıca devrede.
        if (isFinishing && driverOnline) {
            driverUid?.let { uid ->
                FirebaseFirestore.getInstance().collection("drivers").document(uid)
                    .update("isOnline", false)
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
        pendingRidesListener?.remove()
        pendingRideAnimators.forEach { it.cancel() }
        pendingRideAnimators.clear()
        activeRideListener?.remove()
        paymentMethodChangeListener?.remove()
        finalFareProposalListener?.remove()
        mapView?.onDetach()
        super.onDestroy()
    }

    companion object {
        private const val RIDE_CHANNEL_ID = "mersigo_ride_alerts_v6"
        private const val CANCELLATION_CHANNEL_ID = "mezitli_ride_cancellations_sound_v3"
        private const val ROUTE_UPDATED_CHANNEL_ID = "mezitli_route_updated_sound_v1"
        private const val DATABASE_URL = "https://mersin-bc8c1-default-rtdb.firebaseio.com"
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}