package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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
    private lateinit var firebaseStatus: TextView
    private lateinit var onlineButton: Button
    private var adminButton: Button? = null
    private var logoutButton: Button? = null
    private lateinit var ridesContainer: LinearLayout
    private lateinit var activeRideContainer: LinearLayout
    private var lastDriverLocation: Location? = null
    private var driverDocListener: ListenerRegistration? = null
    private var completedRidesSummaryListener: ListenerRegistration? = null
    private lateinit var completedRideCountValue: TextView
    private lateinit var completedRideFareValue: TextView
    private var pendingRidesListener: ListenerRegistration? = null
    private var activeRideListener: ListenerRegistration? = null
    private var driverUid: String? = null
    private var driverOnline = false
    // Keep the user's confirmed toggle state until a server-backed snapshot acknowledges it.
    private var pendingOnlineState: Boolean? = null
    private var activeRideId: String? = null
    private var mapZoomedForActiveRideId: String? = null
    // 100 m eşiğine bir kez girildiğinde ULAŞTI aşamasını bu cihazda sabit tut.
    private var locallyArrivalReadyRideId: String? = null
    private var lastCustomerCancellationNotifiedId: String? = null
    private var incomingRideRingtone: Ringtone? = null
    private var incomingRideAudioTrack: AudioTrack? = null
    private var incomingRideFlashAnimator: ValueAnimator? = null
    private var incomingRideFlashView: TextView? = null
    private val alertedRideIds = mutableSetOf<String>()
    private val pendingRideIds = mutableSetOf<String>()
    private val ignoredPendingRideIds = mutableSetOf<String>()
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
    private var navigationGuidanceActive = false
    private val navigationInstructions = mutableListOf<NavigationInstruction>()
    private var activeRouteRequestId = 0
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

    private val lacivert = Color.rgb(5, 18, 43)
    private val sari = Color.rgb(255, 205, 0)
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

        val accent = Color.rgb(255, 205, 0)
        val ink = Color.rgb(24, 31, 38)
        val secondary = Color.rgb(190, 202, 212)
        val white = Color.WHITE
        val pale = Color.rgb(25, 48, 77)
        window.statusBarColor = lacivert
        window.navigationBarColor = lacivert
        window.decorView.systemUiVisibility = 0
        Configuration.getInstance().userAgentValue = packageName

        val currentLanguage = getSharedPreferences("app_language", MODE_PRIVATE).getString("code", "tr") ?: "tr"
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(5, 18, 43))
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
        mapView?.apply {
            background = rounded(Color.rgb(18, 36, 62), 22)
            clipToOutline = true
        }
        root.addView(mapView, FrameLayout.LayoutParams(-1, -1).apply {
            setMargins(dp(8), dp(84), dp(8), 0)
        })

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            clipChildren = true
            clipToPadding = true
            background = GradientDrawable().apply {
                setColor(lacivert)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(38, 59, 91))
            }
            elevation = dp(10).toFloat()
        }
        val brandMark = TextView(this).apply {
            text = "🚕"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(lacivert)
            background = rounded(sari, 15)
            contentDescription = "Mersigo taksi logosu"
        }
        topBar.addView(brandMark, LinearLayout.LayoutParams(dp(48), dp(48)))
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(5), 0)
        }
        brand.addView(text(languageText("MERSIGO", "MERSIGO", "ميرسيغو", "МЕРСИГО", "MERSIGO"), 20f, white, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        brand.addView(text(languageText("SÜRÜCÜ UYGULAMASI", "DRIVER APP", "تطبيق السائق", "ПРИЛОЖЕНИЕ ВОДИТЕЛЯ", "FAHRER-APP"), 8f, Color.rgb(190, 202, 212), true).apply {
            letterSpacing = .04f
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        topBar.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        onlineButton = Button(this).apply {
            text = languageText("BAĞLANIYOR", "CONNECTING", "جارٍ الاتصال", "ПОДКЛЮЧЕНИЕ", "VERBINDEN")
            textSize = 11f
            minHeight = dp(42)
            minWidth = 0
            setPadding(dp(4), 0, dp(4), 0)
            isAllCaps = false
            isEnabled = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(white)
            background = rounded(yesil, 13)
            setOnClickListener { toggleDriverOnline() }
        }
        topBar.addView(onlineButton, LinearLayout.LayoutParams(dp(104), dp(42)))
        val menuButton = Button(this).apply {
            text = "☰"
            textSize = 21f
            minHeight = 0
            minWidth = 0
            isAllCaps = false
            setTextColor(white)
            background = rounded(Color.rgb(34, 45, 56), 13)
            contentDescription = "Uygulama menüsü"
            setOnClickListener { showMainMenu(this) }
        }
        topBar.addView(menuButton, LinearLayout.LayoutParams(dp(40), dp(42)).apply {
            leftMargin = dp(5)
        })
        root.addView(topBar, FrameLayout.LayoutParams(-1, dp(68), Gravity.TOP).apply {
            setMargins(dp(11), dp(10), dp(11), 0)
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
            background = rounded(Color.WHITE, 16)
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
        root.addView(contactActions, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(190), dp(14), 0)
        })

        firebaseStatus = text("Güvenli bağlantı hazırlanıyor...", 10f, ink, true).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(white, 13)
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
            background = rounded(white, 17)
            elevation = dp(7).toFloat()
            setOnClickListener { centerOnDriverLocation() }
            contentDescription = "Konumuma git"
        }
        root.addView(locate, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, dp(16), dp(310))
        })

        // Harita yakınlaştırma kontrolleri: sürücü ekranında daima görünür.
        val zoomControls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = rounded(white, 16)
            elevation = dp(8).toFloat()
        }
        val zoomIn = TextView(this).apply {
            text = "+"
            textSize = 29f
            gravity = Gravity.CENTER
            setTextColor(ink)
            setOnClickListener { mapView?.controller?.zoomIn(); mapView?.invalidate() }
            contentDescription = "Haritayı yakınlaştır"
        }
        val zoomOut = TextView(this).apply {
            text = "−"
            textSize = 29f
            gravity = Gravity.CENTER
            setTextColor(ink)
            setOnClickListener { mapView?.controller?.zoomOut(); mapView?.invalidate() }
            contentDescription = "Haritayı uzaklaştır"
        }
        zoomControls.addView(zoomIn, LinearLayout.LayoutParams(dp(44), dp(46)))
        zoomControls.addView(View(this).apply { setBackgroundColor(Color.rgb(225, 230, 232)) },
            LinearLayout.LayoutParams(dp(34), dp(1)))
        zoomControls.addView(zoomOut, LinearLayout.LayoutParams(dp(44), dp(46)))
        root.addView(zoomControls, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, dp(16), dp(370))
        })

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(13), dp(17), dp(15))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadii = floatArrayOf(dp(25).toFloat(), dp(25).toFloat(), dp(25).toFloat(),
                    dp(25).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), Color.rgb(229, 235, 243))
            }
            elevation = dp(18).toFloat()
        }
        val dockHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val handle = View(this).apply { background = rounded(Color.rgb(105, 125, 150), 4) }
        dockHeader.addView(handle, LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            rightMargin = dp(10)
        })
        dockHeader.addView(text("Çağrı bekleniyor", 19f, lacivert, true), LinearLayout.LayoutParams(0, -2, 1f))
        dockHeader.addView(text("CANLI", 9f, Color.rgb(22, 145, 85), true).apply {
            setPadding(dp(9), dp(6), dp(9), dp(6))
            background = rounded(Color.rgb(232, 247, 239), 10)
        })
        dock.addView(dockHeader)
        dock.addView(text("Yeni yolculuk çağrısı için bekleniyor", 11f, Color.rgb(129, 144, 163)).apply {
            setPadding(0, dp(5), 0, dp(10))
        })

        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(11))
            background = rounded(Color.rgb(245, 247, 250), 17)
        }
        val countColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        countColumn.addView(text("TAMAMLANAN YOLCULUK", 9f, Color.rgb(129, 144, 163), true))
        completedRideCountValue = text("0", 22f, lacivert, true)
        countColumn.addView(completedRideCountValue)
        summaryCard.addView(countColumn, LinearLayout.LayoutParams(0, -2, 1f))
        val fareColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        fareColumn.addView(text("TOPLAM KAZANÇ", 9f, Color.rgb(129, 144, 163), true))
        completedRideFareValue = text("0 TL", 22f, lacivert, true)
        fareColumn.addView(completedRideFareValue)
        summaryCard.addView(fareColumn, LinearLayout.LayoutParams(0, -2, 1f))
        val requestsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(10))
            background = rounded(Color.rgb(245, 247, 250), 17)
        }
        requestsCard.addView(text("YAKINDAKİ ÇAĞRILAR", 10f, lacivert, true))
        ridesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(7), 0, 0)
        }
        requestsCard.addView(ridesContainer)
        dock.addView(requestsCard, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(9)
        })

        activeRideContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(10))
            background = rounded(Color.rgb(245, 247, 250), 17)
            visibility = View.GONE
        }
        dock.addView(activeRideContainer, LinearLayout.LayoutParams(-1, -2))

        // Toplam kazanç kartı çağrı panelinin en altına taşındı.
        dock.addView(summaryCard, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(10)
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
        val dockLayoutParams = FrameLayout.LayoutParams(-1, dp(250), Gravity.BOTTOM).apply {
            bottomMargin = dp(68)
        }
        root.addView(dockScroll, dockLayoutParams)

        // Yolcu uygulamasıyla aynı beş sekmeli alt gezinme çubuğu.
        val driverBottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(5))
            setBackgroundColor(lacivert)
            elevation = dp(20).toFloat()
        }
        fun addDriverNavItem(icon: String, label: String, selected: Boolean = false, onClick: () -> Unit) {
            val selectedColor = if (selected) sari else Color.WHITE
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(2), dp(3), dp(2), dp(3))
                setOnClickListener { onClick() }
                contentDescription = label
            }
            item.addView(text(icon, 22f, selectedColor, true).apply { gravity = Gravity.CENTER })
            item.addView(text(label, 9f, selectedColor, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
            })
            item.addView(View(this).apply {
                background = rounded(if (selected) sari else Color.TRANSPARENT, 3)
            }, LinearLayout.LayoutParams(dp(30), dp(3)).apply { topMargin = dp(3) })
            driverBottomNav.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        addDriverNavItem("⌂", "Ana Sayfa", true) { centerOnDriverLocation() }
        addDriverNavItem("▤", "Yolculuklar") {
            AlertDialog.Builder(this)
                .setTitle("Yolculuklar")
                .setMessage("Tamamlanan yolculuk: ${completedRideCountValue.text}\\nToplam kazanç: ${completedRideFareValue.text}")
                .setPositiveButton("KAPAT", null)
                .show()
        }
        addDriverNavItem("☆", "Favoriler") {
            AlertDialog.Builder(this)
                .setTitle("Favoriler")
                .setMessage("Sürücü favorileri bölümü henüz etkinleştirilmedi.")
                .setPositiveButton("KAPAT", null)
                .show()
        }
        addDriverNavItem("₺", "Ödeme") {
            AlertDialog.Builder(this)
                .setTitle("Ödeme")
                .setMessage("Ödeme geçmişi ve ödeme ayarları sonraki aşamada bağlanacak.")
                .setPositiveButton("KAPAT", null)
                .show()
        }
        addDriverNavItem("●", "Hesabım") { showDriverProfile() }
        root.addView(driverBottomNav, FrameLayout.LayoutParams(-1, dp(68), Gravity.BOTTOM))

        // Paneli başlık tutamacından aşağı/yukarı kaydırarak gizle veya aç.
        var dockExpanded = true
        var dockTouchStartY = 0f
        fun setDockExpanded(expanded: Boolean) {
            if (dockExpanded == expanded) return
            dockExpanded = expanded
            val startHeight = dockScroll.layoutParams.height
            val targetHeight = dp(if (expanded) 250 else 68)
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
        setContentView(root)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this) &&
            !getSharedPreferences("floating_bubble", MODE_PRIVATE).getBoolean("asked", false)) {
            getSharedPreferences("floating_bubble", MODE_PRIVATE).edit().putBoolean("asked", true).apply()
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

    private fun applyMapTheme() {
        // CARTO now requires an API key; use public OpenStreetMap tiles.
        mapView?.setTileSource(XYTileSource("OpenStreetMap", 0, 19, 256, ".png", arrayOf("https://tile.openstreetmap.org/")))
        mapView?.invalidate()
    }

    private fun startFirebaseDriver() {
        val auth = FirebaseAuth.getInstance()
        val current = auth.currentUser

        // Yönetici hesabı e-posta doğrulaması tamamlanana kadar sürücü oturumuna düşürülmez.
        if (current != null && !current.isAnonymous) {
            if (current.email.equals("mezitlitaksi@mezitlitaksiagency.com", ignoreCase = true) &&
                !current.isEmailVerified) {
                showAdminEmailVerification()
            } else {
                continueWithDriverAccount(current.uid)
            }
        } else {
            if (current?.isAnonymous == true) auth.signOut()
            showDriverLogin()
        }
    }

    private fun showAdminEmailVerification() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null ||
            !user.email.equals("mezitlitaksi@mezitlitaksiagency.com", ignoreCase = true)) {
            showDriverLogin()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Yönetici e-posta doğrulaması")
            .setMessage("Yönetici hesabı açık, ancak e-posta adresi henüz doğrulanmamış. Yönetici menüsünü etkinleştirmek için doğrulama bağlantısı gönderin.")
            .setPositiveButton("DOĞRULAMA E-POSTASI GÖNDER") { _, _ ->
                user.sendEmailVerification()
                    .addOnSuccessListener {
                        firebaseStatus.text = "Doğrulama bağlantısı e-posta adresine gönderildi. Gelen kutunu ve spam klasörünü kontrol et."
                        AlertDialog.Builder(this)
                            .setTitle("E-posta gönderildi")
                            .setMessage("E-postadaki doğrulama bağlantısını açtıktan sonra buraya dön ve YENİDEN KONTROL ET seçeneğine dokun.")
                            .setPositiveButton("YENİDEN KONTROL ET") { _, _ ->
                                FirebaseAuth.getInstance().currentUser?.reload()
                                    ?.addOnSuccessListener {
                                        val refreshed = FirebaseAuth.getInstance().currentUser
                                        if (refreshed?.isEmailVerified == true) {
                                            continueWithDriverAccount(refreshed.uid)
                                        } else {
                                            firebaseStatus.text = "Doğrulama henüz tamamlanmadı. E-postadaki bağlantıyı açıp tekrar kontrol et."
                                            showAdminEmailVerification()
                                        }
                                    }
                                    ?.addOnFailureListener {
                                        firebaseStatus.text = "Doğrulama durumu kontrol edilemedi. İnternet bağlantını kontrol et."
                                    }
                            }
                            .setNegativeButton("KAPAT", null)
                            .show()
                    }
                    .addOnFailureListener { error ->
                        firebaseStatus.text = "Doğrulama e-postası gönderilemedi: ${error.localizedMessage}"
                        showAdminEmailVerification()
                    }
            }
            .setNegativeButton("DAHA SONRA", null)
            .show()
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
        val user = FirebaseAuth.getInstance().currentUser
        logoutButton?.visibility = View.VISIBLE
        // Yönetici hesabı da mevcut sürücü oturum akışını kullanır.
        // Yönetici erişimi ayrıca doğrulanır; çevrimiçi/çevrimdışı düğmesi devre dışı bırakılmaz.
        driverUid = uid
        refreshAdminAccess()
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

    private fun showMainMenu(anchor: View) {
        // Premium Mersigo menüsü: mevcut lacivert-sarı kimlik ve tüm mevcut işlemler korunur.
        val currentUser = FirebaseAuth.getInstance().currentUser
        val isAdmin = currentUser != null &&
            currentUser.email.equals("mezitlitaksi@mezitlitaksiagency.com", ignoreCase = true) &&
            currentUser.isEmailVerified

        val menuItems = mutableListOf(
            Triple("Hesap bilgileri", "●", "Profilini ve hesap ayrıntılarını görüntüle"),
            Triple("Uygulama bilgileri", "ⓘ", "Mersigo sürümü ve uygulama hakkında"),
            Triple("Dil seçimi", "文", "Uygulama dilini tercihine göre belirle"),
            Triple("Harita görünümü", "⌖", "Açık veya koyu harita temasını seç"),
            Triple("Ayarlar", "⚙", "Uygulama izinleri ve tercihleri")
        )
        if (isAdmin) {
            menuItems.add(Triple("Sürücü onayları", "✓", "Yeni sürücü başvurularını yönet"))
        }
        menuItems.add(Triple("Çıkış yap", "↪", "Hesabından güvenli şekilde çıkış yap"))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.rgb(225, 232, 241))
            }
            elevation = dp(20).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(12))
            background = GradientDrawable().apply {
                setColor(lacivert)
                cornerRadius = dp(16).toFloat()
            }
        }
        header.addView(TextView(this).apply {
            text = "M"
            textSize = 22f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(lacivert)
            background = GradientDrawable().apply {
                setColor(sari)
                cornerRadius = dp(11).toFloat()
            }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val headerCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, 0, 0)
        }
        headerCopy.addView(TextView(this).apply {
            text = "MERSIGO"
            textSize = 16f
            letterSpacing = .08f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        headerCopy.addView(TextView(this).apply {
            text = if (isAdmin) "YÖNETİCİ MENÜSÜ" else "SÜRÜCÜ MENÜSÜ"
            textSize = 10f
            letterSpacing = .07f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.rgb(202, 214, 230))
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(headerCopy, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(header, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(11)
        })

        panel.addView(TextView(this).apply {
            text = "HIZLI ERİŞİM"
            textSize = 10f
            letterSpacing = .13f
            typeface = Typeface.create("sans-serif-bold", Typeface.BOLD)
            setTextColor(Color.rgb(115, 130, 150))
            setPadding(dp(5), dp(2), dp(5), dp(8))
        })

        val popup = android.widget.PopupWindow(
            panel, dp(292), android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, true
        ).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })
            if (Build.VERSION.SDK_INT >= 21) elevation = dp(20).toFloat()
        }

        menuItems.forEachIndexed { index, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(9), dp(8), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(247, 249, 252))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.rgb(238, 242, 247))
                }
                isClickable = true
                isFocusable = true
            }
            row.addView(TextView(this).apply {
                text = item.second
                textSize = 18f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-bold", Typeface.BOLD)
                setTextColor(lacivert)
                background = GradientDrawable().apply {
                    setColor(Color.rgb(255, 239, 166))
                    cornerRadius = dp(11).toFloat()
                }
            }, LinearLayout.LayoutParams(dp(39), dp(39)))

            val copy = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), 0, dp(4), 0)
            }
            copy.addView(TextView(this).apply {
                text = item.first
                textSize = 14f
                typeface = Typeface.create("sans-serif-bold", Typeface.BOLD)
                setTextColor(lacivert)
                maxLines = 1
            })
            copy.addView(TextView(this).apply {
                text = item.third
                textSize = 10.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.rgb(112, 126, 145))
                maxLines = 2
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply {
                text = "›"
                textSize = 23f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(145, 158, 176))
            }, LinearLayout.LayoutParams(dp(20), dp(36)))

            row.setOnClickListener {
                popup.dismiss()
                when (item.first) {
                    "Hesap bilgileri" -> showDriverProfile()
                    "Uygulama bilgileri" -> showAppInformation()
                    "Dil seçimi" -> showLanguagePicker()
                    "Harita görünümü" -> showMapAppearancePicker()
                    "Ayarlar" -> ayarlariGoster()
                    "Sürücü onayları" -> showAdminPendingDrivers()
                    "Çıkış yap" -> confirmDriverSignOut()
                }
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = if (index == menuItems.lastIndex) 0 else dp(7)
            })
        }

        popup.showAsDropDown(anchor, 0, dp(7), Gravity.END)
    }

    private fun showMersigoDialog(builder: AlertDialog.Builder) {
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.rgb(229, 235, 243))
            })
            val titleId = resources.getIdentifier("alertTitle", "id", "android")
            dialog.findViewById<TextView>(titleId)?.apply {
                setTextColor(lacivert)
                textSize = 19f
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            }
            dialog.findViewById<TextView>(android.R.id.message)?.apply {
                setTextColor(Color.rgb(65, 78, 94))
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)
                .forEach { which ->
                    dialog.getButton(which)?.apply {
                        setTextColor(lacivert)
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                        isAllCaps = false
                    }
                }
        }
        dialog.show()
    }

    private fun showAppInformation() {
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "Bilinmiyor"
        } catch (_: Exception) {
            "Bilinmiyor"
        }
        showMersigoDialog(AlertDialog.Builder(this)
            .setTitle("Uygulama bilgileri")
            .setMessage("Mersigo Sürücü\nSürüm: $versionName\n\nSürücü yolculuk ve çağrı uygulaması.")
            .setPositiveButton("KAPAT", null))
    }

    private fun showMapAppearancePicker() {
        val choices = arrayOf("Açık görünüm", "Koyu görünüm")
        val selected = if (nightMapMode) 1 else 0
        showMersigoDialog(AlertDialog.Builder(this)
            .setTitle("Harita görünümü")
            .setSingleChoiceItems(choices, selected) { dialog, which ->
                nightMapMode = which == 1
                getSharedPreferences("map_theme", MODE_PRIVATE)
                    .edit().putBoolean("night", nightMapMode).apply()
                mapView?.invalidate()
                dialog.dismiss()
            }
            .setNegativeButton("KAPAT", null))
    }

    private fun showDriverProfile() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            showMersigoDialog(AlertDialog.Builder(this).setTitle("Profilim")
                .setMessage("Giriş yapılmış bir hesap bulunmuyor.")
                .setPositiveButton("KAPAT", null))
            return
        }
        val isAdmin = user.email.equals("mezitlitaksi@mezitlitaksiagency.com", ignoreCase = true) &&
            user.isEmailVerified
        val uid = driverUid
        if (isAdmin || uid == null) {
            showMersigoDialog(AlertDialog.Builder(this).setTitle("Profilim")
                .setMessage("E-posta: ${user.email ?: "-"}\nHesap türü: ${if (isAdmin) "Yönetici" else "Sürücü"}")
                .setPositiveButton("KAPAT", null))
            return
        }
        FirebaseFirestore.getInstance().collection("drivers").document(uid).get()
            .addOnSuccessListener { profile ->
                val name = profile.getString("displayName") ?: user.displayName ?: "Belirtilmemiş"
                val email = profile.getString("email") ?: user.email ?: "-"
                showMersigoDialog(AlertDialog.Builder(this).setTitle("Profilim")
                    .setMessage("Ad soyad: $name\nE-posta: $email")
                    .setPositiveButton("KAPAT", null))
            }
            .addOnFailureListener {
                showMersigoDialog(AlertDialog.Builder(this).setTitle("Profilim")
                    .setMessage("Profil bilgileri şu anda alınamadı. İnternet bağlantını kontrol et.")
                    .setPositiveButton("KAPAT", null))
            }
    }

    private fun showDriverAccountStatus() {
        val user = FirebaseAuth.getInstance().currentUser
        val isAdmin = user != null &&
            user.email.equals("mezitlitaksi@mezitlitaksiagency.com", ignoreCase = true) &&
            user.isEmailVerified
        if (isAdmin) {
            AlertDialog.Builder(this).setTitle("Hesap durumum")
                .setMessage("Yönetici hesabı doğrulandı.")
                .setPositiveButton("KAPAT", null).show()
            return
        }
        val uid = driverUid
        if (uid == null) {
            AlertDialog.Builder(this).setTitle("Hesap durumum")
                .setMessage("Sürücü hesabına giriş yapılmamış.")
                .setPositiveButton("KAPAT", null).show()
            return
        }
        FirebaseFirestore.getInstance().collection("drivers").document(uid).get()
            .addOnSuccessListener { profile ->
                val approval = profile.getString("approvalStatus") ?: "pending"
                val status = when (approval) {
                    "approved" -> "Hesabın yönetici tarafından onaylandı."
                    "rejected" -> "Hesabın onaylanmadı. Yöneticiyle iletişime geç."
                    else -> "Hesabın yönetici onayı bekliyor."
                }
                val online = if (profile.getBoolean("isOnline") == true) "Çevrimiçi" else "Çevrimdışı"
                AlertDialog.Builder(this).setTitle("Hesap durumum")
                    .setMessage("$status\nSürücü durumu: $online")
                    .setPositiveButton("KAPAT", null).show()
            }
            .addOnFailureListener {
                AlertDialog.Builder(this).setTitle("Hesap durumum")
                    .setMessage("Hesap durumu şu anda alınamadı. İnternet bağlantını kontrol et.")
                    .setPositiveButton("KAPAT", null).show()
            }
    }

    private fun showDriverHelp() {
        AlertDialog.Builder(this)
            .setTitle("Yardım ve İletişim")
            .setMessage("Mersigo sürücü uygulamasıyla ilgili destek için uygulama yöneticisine e-posta gönderebilirsin.\n\nmezitlitaksi@mezitlitaksiagency.com")
            .setNegativeButton("KAPAT", null)
            .setPositiveButton("E-POSTA GÖNDER") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_SENDTO,
                        Uri.parse("mailto:mezitlitaksi@mezitlitaksiagency.com")))
                } catch (_: Exception) {
                    firebaseStatus.text = "E-posta uygulaması açılamadı."
                }
            }
            .show()
    }

    private fun confirmDriverSignOut() {
        AlertDialog.Builder(this)
            .setTitle("Hesaptan çıkış")
            .setMessage("Mevcut hesaptan çıkış yapmak istiyor musun?")
            .setNegativeButton("VAZGEÇ", null)
            .setPositiveButton("ÇIKIŞ YAP") { _, _ ->
                val uid = driverUid
                val firestore = FirebaseFirestore.getInstance()
                val batch = firestore.batch()
                if (uid != null) {
                    batch.update(firestore.collection("drivers").document(uid), "isOnline", false)
                    batch.delete(firestore.collection("publicDriverLocations").document(uid))
                }
                batch.commit().addOnCompleteListener {
                    presenceRef?.removeValue()
                    driverDocListener?.remove()
                    pendingRidesListener?.remove()
                    activeRideListener?.remove()
                    driverUid = null
                    driverOnline = false
                    adminButton?.visibility = View.GONE
                    logoutButton?.visibility = View.GONE
                    onlineButton.isEnabled = false
                    onlineButton.text = "GİRİŞ BEKLENİYOR"
                    FirebaseAuth.getInstance().signOut()
                    firebaseStatus.text = "Hesaptan çıkış yapıldı."
                    showDriverLogin("Giriş yapmak için e-posta ve şifreni kullan.")
                }
            }
            .show()
    }

    private fun refreshAdminAccess() {
        val authUser = FirebaseAuth.getInstance().currentUser
        if (authUser == null) {
            adminButton?.visibility = View.GONE
            return
        }
        authUser.reload().addOnSuccessListener {
            val refreshedUser = FirebaseAuth.getInstance().currentUser
            if (refreshedUser == null ||
                !refreshedUser.email.equals("mezitlitaksi@mezitlitaksiagency.com", ignoreCase = true) ||
                !refreshedUser.isEmailVerified) {
                adminButton?.visibility = View.GONE
                return@addOnSuccessListener
            }
            refreshedUser.getIdToken(true).addOnSuccessListener {
                adminButton?.visibility = View.VISIBLE
            }.addOnFailureListener {
                adminButton?.visibility = View.GONE
                firebaseStatus.text = "Yönetici doğrulaması yenilenemedi. Tekrar giriş yapın."
            }
        }.addOnFailureListener {
            adminButton?.visibility = View.GONE
        }
    }

    private fun showAdminPendingDrivers() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null ||
            !user.email.equals("mezitlitaksi@mezitlitaksiagency.com", ignoreCase = true) ||
            !user.isEmailVerified) {
            firebaseStatus.text = "Yönetici erişimi için doğrulanmış yönetici e-postasıyla giriş yapın."
            adminButton?.visibility = View.GONE
            return
        }
        FirebaseFirestore.getInstance().collection("drivers")
            .whereEqualTo("approvalStatus", "pending")
            .get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.isEmpty) {
                    AlertDialog.Builder(this)
                        .setTitle("Sürücü onayları")
                        .setMessage("Onay bekleyen sürücü bulunmuyor.")
                        .setPositiveButton("KAPAT", null)
                        .show()
                    return@addOnSuccessListener
                }
                val drivers = snapshot.documents
                val rows = drivers.map { doc ->
                    val name = doc.getString("displayName") ?: "İsimsiz sürücü"
                    val email = doc.getString("email") ?: "E-posta yok"
                    "$name\n$email"
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Onay bekleyen sürücüler (${drivers.size})")
                    .setItems(rows) { _, which -> showAdminDriverDecision(drivers[which]) }
                    .setNegativeButton("KAPAT", null)
                    .show()
            }
            .addOnFailureListener { error ->
                firebaseStatus.text = "Bekleyen sürücüler alınamadı: ${error.localizedMessage}"
            }
    }

    private fun showAdminDriverDecision(driver: com.google.firebase.firestore.DocumentSnapshot) {
        val name = driver.getString("displayName") ?: "İsimsiz sürücü"
        val email = driver.getString("email") ?: "E-posta yok"
        AlertDialog.Builder(this)
            .setTitle(name)
            .setMessage("$email\n\nBu sürücü hesabı için işlem seçin.")
            .setPositiveButton("ONAYLA") { _, _ ->
                driver.reference.update(
                    mapOf("approvalStatus" to "approved", "isOnline" to false)
                ).addOnSuccessListener {
                    firebaseStatus.text = "$name onaylandı. Artık çevrimiçi olabilir."
                    showAdminPendingDrivers()
                }.addOnFailureListener { error ->
                    firebaseStatus.text = "Sürücü onaylanamadı: ${error.localizedMessage}"
                }
            }
            .setNegativeButton("REDDET") { _, _ ->
                driver.reference.update(
                    mapOf("approvalStatus" to "rejected", "isOnline" to false)
                ).addOnSuccessListener {
                    firebaseStatus.text = "$name başvurusu reddedildi."
                    showAdminPendingDrivers()
                }.addOnFailureListener { error ->
                    firebaseStatus.text = "Başvuru reddedilemedi: ${error.localizedMessage}"
                }
            }
            .setNeutralButton("GERİ", null)
            .show()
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
            val observedOnline = snapshot.getBoolean("isOnline") == true
            val pendingState = pendingOnlineState
            if (pendingState != null) {
                // Ignore cached/older snapshots that could flip the button back after a successful tap.
                if (snapshot.metadata.isFromCache || observedOnline != pendingState) return@addSnapshotListener
                pendingOnlineState = null
            }
            driverOnline = observedOnline
            startFloatingBubbleService()
            initializeDriverPresence(driverUid ?: return@addSnapshotListener)
            if (driverOnline) publishDriverPresenceOnline()
            if (approval != "approved") {
                firebaseStatus.text = "Hesap onay bekliyor. Yönetici onayından sonra çağrılar açılacak."
                onlineButton.isEnabled = false
                onlineButton.text = "YÖNETİCİ ONAYI BEKLENİYOR"
                onlineButton.background = arkaPlan(Color.rgb(120, 130, 140), dp(13))
                pendingRidesListener?.remove()
                pendingRidesListener = null
                pendingRideIds.clear()
                ignoredPendingRideIds.clear()
                hasLoadedPendingRideSnapshot = false
                ridesContainer.removeAllViews()
            } else {
                registerDriverFcmToken(driverRef)
                listenForCompletedRideSummary(driverUid ?: return@addSnapshotListener)
                onlineButton.isEnabled = true
                onlineButton.text = if (driverOnline) languageText("ÇEVRİMDIŞI OL", "GO OFFLINE", "إيقاف الاتصال", "ВЫЙТИ ИЗ СЕТИ", "OFFLINE GEHEN") else languageText("ÇEVRİMİÇİ OL", "GO ONLINE", "اتصل", "ВЫЙТИ В СЕТЬ", "ONLINE GEHEN")
                onlineButton.background = arkaPlan(if (driverOnline) yesil else kirmizi, dp(13))
                firebaseStatus.text = if (driverOnline) "Çevrimiçisin. Yeni müşteri çağrıları bekleniyor." else "Onaylı sürücü hesabı. Çağrı almak için çevrimiçi ol."
                if (driverOnline) {
                    listenForPendingRides()
                    if (hasLocationPermission()) startDriverLocationUpdates()
                } else {
                    stopDriverLocationUpdates()
                    pendingRidesListener?.remove()
                    pendingRidesListener = null
                    pendingRideIds.clear()
                    ignoredPendingRideIds.clear()
                    hasLoadedPendingRideSnapshot = false
                    ridesContainer.removeAllViews()
                }
            }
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

    private fun toggleDriverOnline() {
        val uid = driverUid ?: return
        if (!driverOnline && !hasLocationPermission()) {
            ensureLocationPermission()
            firebaseStatus.text = "Çevrimiçi olmak için konum izni gerekiyor."
            return
        }
        val next = !driverOnline
        pendingOnlineState = next
        onlineButton.isEnabled = false
        onlineButton.text = languageText("GÜNCELLENİYOR", "UPDATING", "جارٍ التحديث", "ОБНОВЛЕНИЕ", "WIRD AKTUALISIERT")
        // Only update isOnline, which is already authorized by the deployed rules.
        // The first server snapshot below prevents offline-era calls from appearing.
        val onlineUpdate = mapOf("isOnline" to next)
        FirebaseFirestore.getInstance().collection("drivers").document(uid)
            .update(onlineUpdate)
            .addOnSuccessListener {
                driverOnline = next
                onlineButton.isEnabled = true
                onlineButton.text = if (next) languageText("ÇEVRİMDIŞI OL", "GO OFFLINE", "إيقاف الاتصال", "ВЫЙТИ ИЗ СЕТИ", "OFFLINE GEHEN") else languageText("ÇEVRİMİÇİ OL", "GO ONLINE", "اتصل", "ВЫЙТИ В СЕТЬ", "ONLINE GEHEN")
                onlineButton.background = arkaPlan(if (next) yesil else kirmizi, dp(13))
                startFloatingBubbleService()
                if (next) {
                    publishDriverPresenceOnline()
                    if (hasLocationPermission()) startDriverLocationUpdates()
                } else {
                    presenceRef?.removeValue()
                    FirebaseFirestore.getInstance().collection("publicDriverLocations")
                        .document(uid).delete()
                    stopDriverLocationUpdates()
                }
            }
            .addOnFailureListener { error ->
                pendingOnlineState = null
                onlineButton.isEnabled = true
                onlineButton.text = if (driverOnline) languageText("ÇEVRİMDIŞI OL", "GO OFFLINE", "إيقاف الاتصال", "ВЫЙТИ ИЗ СЕТИ", "OFFLINE GEHEN") else languageText("ÇEVRİMİÇİ OL", "GO ONLINE", "اتصل", "ВЫЙТИ В СЕТЬ", "ONLINE GEHEN")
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

    private fun startDriverLocationUpdates() {
        if (!hasLocationPermission() || locationListener != null) return
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        locationManager = manager
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                lastDriverLocation = location
                updateNavigationVoice(location)
                val point = GeoPoint(location.latitude, location.longitude)
                runOnUiThread {
                    myLocationOverlay?.enableMyLocation()
                    myLocationOverlay?.enableFollowLocation()
                    // Aracın GPS hareket yönünü ekranın üstüne al: araç ilerledikçe harita döner.
                    // Düşük hızda GPS bearing kararsız olabileceği için son geçerli yön korunur.
                    if (location.hasBearing() && location.speed >= 1.5f) {
                        mapView?.setMapOrientation(-location.bearing)
                    }
                    mapView?.controller?.animateTo(point)
                    mapView?.invalidate()
                }
                publishPublicDriverLocation(location)
                val ref = driverUid?.let { FirebaseFirestore.getInstance().collection("drivers").document(it) } ?: return
                ref.update(
                    mapOf(
                        "location" to mapOf("latitude" to location.latitude, "longitude" to location.longitude),
                        "latitude" to location.latitude,
                        "longitude" to location.longitude,
                        "locationUpdatedAt" to FieldValue.serverTimestamp()
                    )
                )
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
                mapView?.controller?.animateTo(GeoPoint(last.latitude, last.longitude))
                // Publish the last known fix immediately; do not wait for the next GPS callback.
                publishPublicDriverLocation(last)
                val driverRef = driverUid?.let {
                    FirebaseFirestore.getInstance().collection("drivers").document(it)
                }
                driverRef?.update(
                    mapOf(
                        "location" to mapOf("latitude" to last.latitude, "longitude" to last.longitude),
                        "latitude" to last.latitude,
                        "longitude" to last.longitude,
                        "locationUpdatedAt" to FieldValue.serverTimestamp()
                    )
                )?.addOnFailureListener { error ->
                    runOnUiThread {
                        firebaseStatus.text = "Sürücü konumu kaydedilemedi: ${error.localizedMessage}"
                    }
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

    // Publish only the minimum map-safe fields in a separate collection.
    // Customer apps cannot read private driver profiles (email, FCM tokens, etc.).
    private fun publishPublicDriverLocation(location: Location) {
        val uid = driverUid ?: return
        if (!driverOnline) return
        val publicLocation = mapOf(
            "latitude" to location.latitude,
            "longitude" to location.longitude,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        FirebaseFirestore.getInstance().collection("publicDriverLocations")
            .document(uid).set(publicLocation)
            .addOnSuccessListener {
                runOnUiThread {
                    if (driverOnline) firebaseStatus.text = "Konumun yolcu haritasına gönderiliyor."
                }
            }
            .addOnFailureListener { error ->
                runOnUiThread {
                    firebaseStatus.text = "Konum Firebase'e gönderilemedi: ${error.localizedMessage}"
                }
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
            description = "Yeni taksi çağrılarında sesli ve titreşimli uyarı"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 700, 300, 700, 300, 1200)
            setSound(null, null)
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
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, RIDE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Yeni taksi çağrısı")
            .setContentText("Varış noktası: $destination")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Yeni müşteri çağrısı var. Varış noktası: $destination"))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openApp)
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
            // Modern, kısa ve yumuşak iki tonlu dijital çağrı bildirimi.
            val sampleRate = 44100
            val noteDuration = 0.18
            val gapDuration = 0.055
            val phraseDuration = noteDuration * 2.0 + gapDuration + 0.30
            val sampleCount = (sampleRate * phraseDuration).toInt()
            val samples = ShortArray(sampleCount)
            val notes = doubleArrayOf(880.0, 1174.66)
            for (i in samples.indices) {
                val t = i.toDouble() / sampleRate
                val firstNoteEnd = noteDuration
                val secondNoteStart = noteDuration + gapDuration
                val secondNoteEnd = secondNoteStart + noteDuration
                val noteIndex = when {
                    t < firstNoteEnd -> 0
                    t in secondNoteStart..secondNoteEnd -> 1
                    else -> -1
                }
                if (noteIndex < 0) continue
                val localTime = if (noteIndex == 0) t else t - secondNoteStart
                val frequency = notes[noteIndex]
                val attack = (localTime / 0.018).coerceIn(0.0, 1.0)
                val release = ((noteDuration - localTime) / 0.055).coerceIn(0.0, 1.0)
                val envelope = attack * release
                val fundamental = kotlin.math.sin(2.0 * Math.PI * frequency * t)
                val softHarmonic = kotlin.math.sin(2.0 * Math.PI * frequency * 2.0 * t) * 0.12
                val value = ((fundamental * 0.88 + softHarmonic) * envelope * 15500.0).toInt()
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
                        outlinePaint.color = Color.rgb(0, 205, 190)
                        outlinePaint.strokeWidth = dp(7).toFloat()
                        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                        outlinePaint.isAntiAlias = true
                    }
                    activeRouteLineHalo = halo
                    activeRouteLine = line
                    mapView?.overlays?.add(halo)
                    mapView?.overlays?.add(line)
                    if (points.size >= 2) mapView?.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), true, dp(56))
                    mapView?.invalidate()
                }
            } catch (_: Exception) { }
        }.start()
    }

    private fun listenForPendingRides() {
        if (pendingRidesListener != null) return
        pendingRideIds.clear()
        ignoredPendingRideIds.clear()
        hasLoadedPendingRideSnapshot = false
        pendingRidesListener = FirebaseFirestore.getInstance().collection("rideRequests")
            .whereEqualTo("status", "pending")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    firebaseStatus.text = "Çağrılar alınamadı: ${error.localizedMessage}"
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener

                // İlk sunucu görüntüsündeki bekleyen çağrılar, sürücü çevrimdışıyken
                // oluşmuş olabilir. Bunları başlangıç listesine alma; yalnızca bundan
                // sonra oluşturulan yeni çağrıları göster. Önbellek görüntüsü başlangıç
                // listesi olarak kullanılmaz.
                if (!hasLoadedPendingRideSnapshot) {
                    if (snapshot.metadata.isFromCache) return@addSnapshotListener
                    ignoredPendingRideIds.addAll(snapshot.documents.map { it.id })
                    hasLoadedPendingRideSnapshot = true
                }

                ridesContainer.removeAllViews()
                val documents = snapshot.documents.filter { ride ->
                    ride.id !in ignoredPendingRideIds &&
                        ride.getString("status") == "pending" &&
                        ride.getString("driverId") == null
                }
                val currentPendingIds = documents.map { it.id }.toSet()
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
                        setTextColor(Color.rgb(91, 103, 113))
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
                        val marker = Marker(mapView).apply {
                            position = GeoPoint(pickupLat, pickupLon)
                            title = "Yeni müşteri çağrısı"
                            snippet = "Varış: $destination"
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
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
                    addSwipeAction(ridesContainer, "YOLCULUĞU KABUL ET", sari) {
                        acceptRide(ride.reference)
                    }

                    val reject = Button(this).apply {
                        text = "ÇAĞRIYI REDDET"
                        isAllCaps = false
                        textSize = 15f
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                        setTextColor(Color.rgb(190, 45, 55))
                        background = arkaPlan(Color.rgb(255, 238, 239), 14)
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
        if (::activeCallAction.isInitialized) {
            (activeCallAction.parent as? View)?.visibility = View.GONE
        }
        activeRideContainer.removeAllViews()
        activeRideContainer.visibility = View.GONE
        activeRideId = null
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
                setColor(color)
                cornerRadius = dp(17).toFloat()
            }
            elevation = dp(3).toFloat()
        }
        panel.addView(TextView(this).apply {
            text = "$label   •   SAĞA KAYDIR"
            gravity = Gravity.CENTER
            textSize = 14f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(lacivert)
            setPadding(0, dp(2), 0, dp(3))
        }, LinearLayout.LayoutParams(MATCH, dp(27)))
        val slider = android.widget.SeekBar(this).apply {
            max = 100
            progress = 0
            thumb = android.graphics.drawable.BitmapDrawable(resources, createArrivalSliderThumb())
            thumbOffset = dp(28)
            minHeight = dp(58)
            splitTrack = false
            progressDrawable = GradientDrawable().apply {
                setColor(Color.argb(145, 255, 255, 255))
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

    private fun renderActiveRide(
        snapshot: com.google.firebase.firestore.DocumentSnapshot,
        rideRef: com.google.firebase.firestore.DocumentReference
    ) {
        val status = snapshot.getString("status") ?: return
        navigationGuidanceActive = status == "accepted" || status == "inProgress"
        if (status == "completed" || status == "cancelled") {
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
            activeRouteLineHalo = null
            lastActiveRouteKey = null
            activeRouteRequestId++
            clearNavigationVoice()
            mapZoomedForActiveRideId = null
            mapView?.invalidate()
            return
        }
        // Yolculuk ilk kez başladığında sürücü haritasını bir kademe yakınlaştır.
        // Aynı yolculuğun Firestore güncellemelerinde yakınlaştırmayı tekrarlama.
        if (status == "inProgress" && mapZoomedForActiveRideId != rideRef.id) {
            mapZoomedForActiveRideId = rideRef.id
            val currentZoom = mapView?.zoomLevelDouble ?: 17.5
            mapView?.controller?.setZoom(maxOf(currentZoom, 18.5))
            lastDriverLocation?.let {
                mapView?.controller?.animateTo(GeoPoint(it.latitude, it.longitude))
            }
            mapView?.invalidate()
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
                            (activeCallAction.parent as? View)?.visibility = View.VISIBLE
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
                    if (hasTwoStops) {
                        firebaseStatus.text = "Yolculuk başladı. Önce 1. durağa yönlendiriliyorsun."
                    } else {
                        val routeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$destinationLat,$destinationLon"))
                        try {
                            startActivity(routeIntent)
                        } catch (_: Exception) {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$destinationLat,$destinationLon?q=$destinationLat,$destinationLon")))
                        }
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
                        setBackgroundColor(Color.rgb(220, 242, 241))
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
                        rideRef.update(
                            mapOf("status" to "completed", "completedAt" to FieldValue.serverTimestamp())
                        ).addOnSuccessListener {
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
            text = "YOLCULUĞU İPTAL ET"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = arkaPlan(kirmizi, 13)
            setOnClickListener { confirmDriverCancellation(rideRef) }
        }, genislik(MATCH, dp(48), dp(2)))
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

    private fun createArrivalSliderThumb(): Bitmap {
        val size = dp(56)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = size / 2f
        val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 115, 78)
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
        firebaseStatus.text = "Yolculuk kabul ediliyor..."
        // Firestore güvenlik kuralları kabul sırasında yalnızca driverId,
        // status ve acceptedAt alanlarının değişmesine izin verir.
        rideRef.update(
            mapOf(
                "driverId" to uid,
                "status" to "accepted",
                "acceptedAt" to FieldValue.serverTimestamp()
            )
        ).addOnSuccessListener {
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
        }
    }

    private inner class HaritaPaneli : View(this@MainActivity) {
        private val yol = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(74, 83, 91)
            strokeWidth = 13f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val inceYol = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(48, 57, 64)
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
                color = Color.rgb(55, 65, 72)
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

            val park = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 73, 62) }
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
        val service = Intent(this, DriverBubbleService::class.java)
        if (!driverOnline) {
            stopService(service)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service)
            else startService(service)
        }
    }

    override fun onResume() {
        super.onResume()
        startFloatingBubbleService()
        mapView?.onResume()
        if (hasLocationPermission()) {
            myLocationOverlay?.enableMyLocation()
            if (driverOnline) startDriverLocationUpdates()
        }
    }

    override fun onPause() {
        stopDriverLocationUpdates()
        mapView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        // Uygulama gerçekten kapatılırken çevrimiçi durumunu kapat.
        // onDestroy her zorla durdurma/çökme senaryosunda çalışmayabilir;
        // beklenmeyen bağlantı kopmaları için RTDB onDisconnect ayrıca devrede.
        if (isFinishing && driverOnline) {
            driverUid?.let { uid ->
                FirebaseFirestore.getInstance().collection("drivers").document(uid)
                    .update("isOnline", false)
                FirebaseFirestore.getInstance().collection("publicDriverLocations")
                    .document(uid).delete()
            }
            presenceRef?.removeValue()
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
        activeRideListener?.remove()
        mapView?.onDetach()
        super.onDestroy()
    }

    companion object {
        private const val RIDE_CHANNEL_ID = "mezitli_new_ride_alerts_v3"
        private const val CANCELLATION_CHANNEL_ID = "mezitli_ride_cancellations_sound_v3"
        private const val ROUTE_UPDATED_CHANNEL_ID = "mezitli_route_updated_sound_v1"
        private const val DATABASE_URL = "https://mersin-bc8c1-default-rtdb.firebaseio.com"
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}
