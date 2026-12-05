package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
import android.widget.TextView
import android.widget.ScrollView
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.addTextChangedListener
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
    private lateinit var ridesContainer: LinearLayout
    private var driverDocListener: ListenerRegistration? = null
    private var pendingRidesListener: ListenerRegistration? = null
    private var activeRideListener: ListenerRegistration? = null
    private var driverUid: String? = null
    private var driverOnline = false
    private var activeRideId: String? = null
    private lateinit var activeRideControls: LinearLayout
    private var pickupMarker: Marker? = null
    private val knownPendingRideIds = mutableSetOf<String>()
    private var pendingSnapshotInitialized = false
    private var notificationRingtone: Ringtone? = null

    private val lacivert = Color.rgb(12, 15, 20)
    private val sari = Color.rgb(238, 184, 75)
    private val mavi = Color.rgb(25, 118, 255)
    private val yesil = Color.rgb(0, 190, 90)
    private val kirmizi = Color.rgb(235, 35, 45)

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createRideNotificationChannel()
        CallHistory.initialize(this)

        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        window.statusBarColor = lacivert
        window.navigationBarColor = lacivert
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 30, 38))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(57, 63, 72))
            }
            elevation = dp(3).toFloat()
        }
        fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            }
        Configuration.getInstance().userAgentValue = packageName
        mapView = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            controller.setZoom(15.5)
            controller.setCenter(GeoPoint(36.745, 34.535))
        }
        myLocationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView).apply {
            // Konum katmanini izin kontrolunden sonra etkinlestir.
            setDirectionArrow(createBlueDirectionArrow(), createBlueDirectionArrow())
        }
        mapView?.overlays?.add(myLocationOverlay)

        val root = FrameLayout(this).apply { setBackgroundColor(lacivert) }
        root.addView(mapView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val locateButton = TextView(this).apply {
            text = "⌖"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 32, 42))
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), Color.rgb(90, 105, 125))
            }
            elevation = dp(9).toFloat()
            setOnClickListener { centerOnDriverLocation() }
            contentDescription = "Konumuma git"
        }
        root.addView(locateButton, FrameLayout.LayoutParams(
            dp(54), dp(54), Gravity.END or Gravity.BOTTOM
        ).apply { setMargins(0, 0, dp(18), dp(430)) })

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(15, 20, 27))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.rgb(70, 76, 84))
            }
            elevation = dp(8).toFloat()
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(text("MERSİN BÖLGE TAKSİ", 13f, sari, true))
        brand.addView(text("SÜRÜCÜ KONTROL MERKEZİ", 10f, Color.LTGRAY, true))
        topBar.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val livePill = text("●  SÜRÜCÜ", 11f, Color.WHITE, true).apply {
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.rgb(31, 82, 59)); cornerRadius = dp(24).toFloat()
            }
        }
        topBar.addView(livePill)
        root.addView(topBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        ).apply { setMargins(dp(14), dp(14), dp(14), 0) })

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(18))
            background = GradientDrawable().apply {
                setColor(Color.rgb(14, 19, 26))
                cornerRadii = floatArrayOf(dp(24).toFloat(),dp(24).toFloat(),dp(24).toFloat(),dp(24).toFloat(),0f,0f,0f,0f)
                setStroke(dp(1), Color.rgb(61, 68, 78))
            }
            elevation = dp(14).toFloat()
        }

        val panelHandle = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.rgb(113, 121, 132)); cornerRadius = dp(4).toFloat()
            }
        }
        panel.addView(panelHandle, LinearLayout.LayoutParams(dp(42), dp(5)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(12)
        })

        val statusHeading = text("SÜRÜŞE HAZIR MISIN?", 19f, Color.WHITE, true)
        panel.addView(statusHeading)
        firebaseStatus = text("Firebase bağlantısı hazırlanıyor...", 12f, Color.rgb(180, 188, 198)).apply {
            setPadding(0, dp(5), 0, dp(10))
        }
        panel.addView(firebaseStatus)

        onlineButton = Button(this).apply {
            text = "YÖNETİCİ ONAYI BEKLENİYOR"
            isAllCaps = false
            isEnabled = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = arkaPlan(Color.rgb(70, 75, 82), 14)
        }
        panel.addView(onlineButton, genislik(MATCH, dp(52), dp(12)))
        onlineButton.setOnClickListener { toggleDriverOnline() }

        val rideCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(27, 33, 42))
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), Color.rgb(69, 76, 86))
            }
        }
        activeRideControls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = arkaPlan(Color.rgb(31, 39, 49), 14)
            visibility = View.GONE
        }
        // Aktif yolculuk iletişimi, uzun çağrı listesinin altında kaybolmasın.
        panel.addView(activeRideControls, genislik(MATCH, 0, dp(10)))

        rideCard.addView(text("YENİ YOLCULUKLAR", 11f, sari, true))
        ridesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rideCard.addView(ridesContainer)
        panel.addView(rideCard, genislik(MATCH, 0, dp(10)))

        val callCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(27, 33, 42)); cornerRadius = dp(17).toFloat()
            }
        }
        callCard.addView(text("MÜŞTERİ İLETİŞİMİ", 10f, Color.rgb(180, 188, 198), true))
        numara = text("Müşteri telefon numarası gizlidir", 15f, Color.WHITE, true).apply {
            setPadding(0, dp(7), 0, dp(4))
        }
        callCard.addView(numara)
        musteri = text("Yolculuk boyunca uygulama içi mesajlaşmayı kullanın.", 13f, Color.rgb(180, 188, 198))
        callCard.addView(musteri)
        durum = text("●  ÇAĞRI BEKLENİYOR", 12f, sari, true).apply {
            setPadding(0, dp(8), 0, dp(8))
        }
        callCard.addView(durum)

        val callActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        musteriAra = Button(this).apply {
            text = "MÜŞTERİYİ ARA"; textSize = 11f; isAllCaps = false
            setTextColor(Color.WHITE); background = arkaPlan(Color.rgb(39, 125, 82), 13)
            visibility = View.GONE
        }
        mesajGonder = Button(this).apply {
            text = "YOLCUYLA MESAJLAŞ"; textSize = 12f; isAllCaps = false
            setTextColor(Color.WHITE); background = arkaPlan(Color.rgb(54, 75, 99), 13)
        }
        callActions.addView(musteriAra, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(5) })
        callActions.addView(mesajGonder, LinearLayout.LayoutParams(MATCH, dp(46)))
        callCard.addView(callActions)
        musteriAra.setOnClickListener { musteriNumarasiniAra() }
        mesajGonder.setOnClickListener {
            val rideId = activeRideId
            if (rideId.isNullOrBlank()) {
                durum.text = "MESAJLAŞMA İÇİN ÖNCE YOLCULUK KABUL EDİLMELİ"
            } else {
                startActivity(Intent(this@MainActivity, ChatActivity::class.java).putExtra("rideId", rideId))
            }
        }
        panel.addView(callCard, genislik(MATCH, 0, dp(10)))

        val tuslar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val buyukDugmeYuksekligi = dp(62)
        val kabul = Button(this).apply {
            text = "✓  KABUL ET"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE); isAllCaps = false
            background = arkaPlan(Color.rgb(30, 139, 83), 16)
        }
        val reddet = Button(this).apply {
            text = "✕  REDDET"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE); isAllCaps = false
            background = arkaPlan(Color.rgb(159, 53, 57), 16)
        }
        tuslar.addView(kabul, LinearLayout.LayoutParams(0, buyukDugmeYuksekligi, 1f).apply { marginEnd = dp(6) })
        tuslar.addView(reddet, LinearLayout.LayoutParams(0, buyukDugmeYuksekligi, 1f).apply { marginStart = dp(6) })
        panel.addView(tuslar, genislik(MATCH, 0, dp(8)))

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun menuTusu(yazi: String, tikla: () -> Unit): Button = Button(this).apply {
            text = yazi; textSize = 10f; isAllCaps = false
            setTextColor(Color.rgb(255, 218, 125))
            background = arkaPlan(Color.rgb(35, 41, 50), 12)
            setOnClickListener { tikla() }
        }
        menu.addView(menuTusu("SON ARAMALAR") { sonAramalariGoster() },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(4) })
        menu.addView(menuTusu("REHBER") { musteriListesiniGoster() },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        menu.addView(menuTusu("AYARLAR") { ayarlariGoster() },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(4) })
        panel.addView(menu)

        val varsayilan = Button(this).apply {
            text = "TELEFON AYARLARI"; textSize = 11f; isAllCaps = false
            setTextColor(Color.rgb(28, 29, 31)); background = arkaPlan(sari, 12)
        }
        panel.addView(varsayilan, genislik(MATCH, dp(42), 0))
        varsayilan.setOnClickListener { varsayilanTelefonIste() }

        val kaydirma = ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(panel)
            setBackgroundColor(Color.TRANSPARENT)
        }
        root.addView(kaydirma, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            dp(410),
            Gravity.BOTTOM
        ).apply { setMargins(dp(10), 0, dp(10), dp(8)) })

        setContentView(root)

        kabul.setOnClickListener {
            val c = CallState.activeCall
            if (c != null) {
                c.answer(0)
                CallState.callStatus = "Çağrı kabul edildi"
            } else {
                CallState.callStatus = "Aktif çağrı bulunamadı"
            }
            ekraniGuncelle()
        }
        reddet.setOnClickListener {
            val c = CallState.activeCall
            if (c != null) {
                c.disconnect()
                CallState.callStatus = "Çağrı reddedildi"
                finish()
            } else {
                CallState.callStatus = "Aktif çağrı bulunamadı"
                ekraniGuncelle()
            }
        }
        startFirebaseDriver()
        ensureLocationPermission()

        CallState.onChanged = {
            runOnUiThread { ekraniGuncelle() }
        }

        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.READ_CONTACTS), 101
            )
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 303
            )
        }

        ekraniGuncelle()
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
            hint = "Sürücü e-posta adresi"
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

        val builder = AlertDialog.Builder(this)
            .setTitle("Sürücü girişi")
            .setMessage(message ?: "Yönetici tarafından onaylanan e-posta hesabınla giriş yap.")
            .setView(form)
            .setNegativeButton("KAPAT", null)
            .setNeutralButton("ŞİFREMİ UNUTTUM", null)
            .setPositiveButton("GİRİŞ YAP", null)

        val dialog = builder.create()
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
                        showDriverLogin("Giriş başarısız. E-posta ve şifreni kontrol et.")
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
        }
        dialog.show()
    }

    private fun continueWithDriverAccount(uid: String) {
        driverUid = uid
        val driverRef = FirebaseFirestore.getInstance().collection("drivers").document(uid)
        driverRef.get()
            .addOnSuccessListener { snapshot ->
                if (!snapshot.exists()) {
                    firebaseStatus.text = "Bu e-posta hesabına ait sürücü profili bulunamadı. Yöneticiyle iletişime geç."
                    onlineButton.isEnabled = false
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
            if (approval != "approved") {
                firebaseStatus.text = "Hesap onay bekliyor. Yönetici onayından sonra çağrılar açılacak."
                onlineButton.isEnabled = false
                onlineButton.text = "YÖNETİCİ ONAYI BEKLENİYOR"
                pendingRidesListener?.remove()
                ridesContainer.removeAllViews()
            } else {
                onlineButton.isEnabled = true
                onlineButton.text = if (driverOnline) "ÇEVRİMDIŞI OL" else "ÇEVRİMİÇİ OL"
                firebaseStatus.text = if (driverOnline) "Çevrimiçisin. Yeni müşteri çağrıları bekleniyor." else "Onaylı sürücü hesabı. Çağrı almak için çevrimiçi ol."
                if (driverOnline) {
                    listenForPendingRides()
                    if (hasLocationPermission()) startDriverLocationUpdates()
                } else {
                    stopDriverLocationUpdates()
                    pendingRidesListener?.remove()
                    pendingRidesListener = null
                    ridesContainer.removeAllViews()
                }
            }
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
        FirebaseFirestore.getInstance().collection("drivers").document(uid)
            .update("isOnline", next)
            .addOnSuccessListener {
                if (next && hasLocationPermission()) startDriverLocationUpdates()
                if (!next) stopDriverLocationUpdates()
            }
            .addOnFailureListener { error ->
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
                mapView?.controller?.setZoom(17.0)
            } else {
                firebaseStatus.text = "Konum aranıyor. GPS ve konum hizmetlerini açın."
            }
        } catch (_: SecurityException) {
            firebaseStatus.text = "Haritada konum göstermek için konum izni gerekli."
        } catch (_: Exception) {
            firebaseStatus.text = "Konum şu anda alınamıyor."
        }
    }

    private fun createBlueDirectionArrow(): Bitmap {
        val size = (48 * resources.displayMetrics.density).toInt().coerceAtLeast(48)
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
                val point = GeoPoint(location.latitude, location.longitude)
                runOnUiThread {
                    myLocationOverlay?.enableMyLocation()
                    myLocationOverlay?.enableFollowLocation()
                    mapView?.controller?.animateTo(point)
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
                activeRideId?.let { rideId ->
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
                }
            }
        }
        locationListener = listener
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3000L, 5f, listener)
            } else {
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 10f, listener)
            }
            val last = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (last != null) {
                mapView?.controller?.animateTo(GeoPoint(last.latitude, last.longitude))
            }
        } catch (_: SecurityException) {
            locationListener = null
            firebaseStatus.text = "Konum izni verilmedi."
        } catch (e: Exception) {
            locationListener = null
            firebaseStatus.text = "GPS başlatılamadı: ${e.localizedMessage}"
        }
    }

    private fun stopDriverLocationUpdates() {
        val listener = locationListener ?: return
        try { locationManager?.removeUpdates(listener) } catch (_: Exception) { }
        locationListener = null
    }

    private fun createRideNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                RIDE_CHANNEL_ID,
                "Yeni müşteri çağrıları",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Yeni taksi yolculuğu çağrıları için sesli uyarı"
                enableVibration(true)
                setSound(soundUri, audioAttributes)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopNewRideAlert(rideId: String? = null) {
        try { notificationRingtone?.stop() } catch (_: Exception) { }
        notificationRingtone = null
        if (rideId != null) {
            NotificationManagerCompat.from(this).cancel(rideId.hashCode())
        }
    }

    private fun playNewRideNotification(rideId: String) {
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        try {
            val openAppIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val contentIntent = PendingIntent.getActivity(
                this,
                rideId.hashCode(),
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(this, RIDE_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Yeni müşteri çağrısı")
                .setContentText("Mezitli Bölge Taksi — çağrıyı görmek için dokun.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .build()
            NotificationManagerCompat.from(this).notify(rideId.hashCode(), notification)
        } catch (_: SecurityException) {
            runOnUiThread { firebaseStatus.text = "Sesli bildirim için telefon bildirim izni gerekli." }
        } catch (_: Exception) {
            runOnUiThread { firebaseStatus.text = "Bildirim gönderilemedi. Telefon ayarlarını kontrol et." }
        }
        try {
            if (soundUri != null) {
                stopNewRideAlert()
                notificationRingtone = RingtoneManager.getRingtone(this, soundUri)
                notificationRingtone?.play()
            }
        } catch (_: Exception) { }
    }

    private fun listenForPendingRides() {
        if (pendingRidesListener != null) return
        pendingRidesListener = FirebaseFirestore.getInstance().collection("rideRequests")
            .whereEqualTo("status", "pending")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    firebaseStatus.text = "Çağrılar alınamadı: ${error.localizedMessage}"
                    return@addSnapshotListener
                }
                val documents = snapshot?.documents.orEmpty()
                if (!pendingSnapshotInitialized) {
                    knownPendingRideIds.addAll(documents.map { it.id })
                    pendingSnapshotInitialized = true
                } else {
                    val newRides = documents.filter { knownPendingRideIds.add(it.id) }
                    if (newRides.isNotEmpty()) playNewRideNotification(newRides.first().id)
                }
                ridesContainer.removeAllViews()
                if (documents.isEmpty()) {
                    ridesContainer.addView(TextView(this).apply {
                        text = "Şu anda bekleyen müşteri çağrısı yok."
                        textSize = 13f
                        setTextColor(Color.rgb(157, 166, 178))
                        setPadding(0, dp(8), 0, dp(4))
                    })
                    return@addSnapshotListener
                }
                documents.forEach { ride ->
                    val pickup = ride.get("pickup") as? Map<*, *>
                    val lat = pickup?.get("latitude")
                    val lon = pickup?.get("longitude")
                    val destination = ride.getString("destination") ?: "Belirtilmedi"
                    val info = TextView(this).apply {
                        text = "Yeni müşteri çağrısı\nAlış konumu: ${lat ?: "-"}, ${lon ?: "-"}\nVarış: $destination"
                        textSize = 14f
                        setTextColor(Color.WHITE)
                        setPadding(0, dp(12), 0, dp(8))
                    }
                    ridesContainer.addView(info)
                    val accept = Button(this).apply {
                        text = "ÇAĞRIYI KABUL ET"
                        isAllCaps = false
                        setTextColor(Color.rgb(24, 25, 27))
                        background = arkaPlan(sari, 14)
                        setOnClickListener { acceptRide(ride.reference) }
                    }
                    ridesContainer.addView(accept, genislik(MATCH, dp(50), dp(10)))
                }
            }
    }

    private fun renderActiveRideControls(rideRef: com.google.firebase.firestore.DocumentReference, snapshot: com.google.firebase.firestore.DocumentSnapshot) {
        val status = snapshot.getString("status") ?: return
        val pickup = snapshot.get("pickup") as? Map<*, *>
        val lat = (pickup?.get("latitude") as? Number)?.toDouble()
        val lon = (pickup?.get("longitude") as? Number)?.toDouble()
        if (lat != null && lon != null) {
            val marker = pickupMarker ?: Marker(mapView!!).also {
                it.title = "Müşteri alış noktası"
                it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                mapView?.overlays?.add(it)
                pickupMarker = it
            }
            marker.position = GeoPoint(lat, lon)
            mapView?.invalidate()
        }
        activeRideControls.removeAllViews()
        if (status == "completed" || status == "cancelled") {
            activeRideControls.visibility = View.GONE
            pickupMarker?.let { mapView?.overlays?.remove(it) }
            pickupMarker = null
            return
        }
        activeRideControls.visibility = View.VISIBLE
        activeRideControls.addView(TextView(this).apply {
            text = when (status) {
                "accepted" -> "MÜŞTERİYE GİDİLİYOR"
                "arrived" -> "MÜŞTERİ BEKLENİYOR"
                "inProgress" -> "YOLCULUK DEVAM EDİYOR"
                else -> "AKTİF YOLCULUK"
            }
            textSize = 13f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(7))
        })
        val rideChatButton = Button(this).apply {
            text = "YOLCUYLA MESAJLAŞ"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            background = arkaPlan(mavi, 12)
            setOnClickListener {
                startActivity(Intent(this@MainActivity, ChatActivity::class.java).putExtra("rideId", rideRef.id))
            }
        }
        activeRideControls.addView(rideChatButton, genislik(MATCH, dp(48), dp(6)))
        fun actionButton(caption: String, nextStatus: String, color: Int, action: (() -> Unit)? = null) {
            val button = Button(this).apply {
                text = caption
                isAllCaps = false
                textSize = 13f
                setTextColor(Color.WHITE)
                background = arkaPlan(color, 12)
                setOnClickListener {
                    if (action != null) action()
                    else {
                        val timestampField = when (nextStatus) {
                            "inProgress" -> "startedAt"
                            "completed" -> "completedAt"
                            "arrived" -> "driverArrivedAt"
                            else -> "statusUpdatedAt"
                        }
                        firebaseStatus.text = when (nextStatus) {
                            "inProgress" -> "Yolculuk başlatılıyor..."
                            "completed" -> "Yolculuk tamamlanıyor..."
                            else -> "Yolculuk durumu güncelleniyor..."
                        }
                        rideRef.update(mapOf(
                            "status" to nextStatus,
                            timestampField to FieldValue.serverTimestamp()
                        ))
                            .addOnSuccessListener {
                                firebaseStatus.text = when (nextStatus) {
                                    "inProgress" -> "Yolculuk başladı."
                                    "completed" -> "Yolculuk tamamlandı."
                                    else -> "Yolculuk durumu güncellendi."
                                }
                            }
                            .addOnFailureListener { error ->
                                firebaseStatus.text = "Durum kaydedilemedi: ${error.localizedMessage ?: "Firestore hatası"}"
                            }
                    }
                }
            }
            activeRideControls.addView(button, genislik(MATCH, dp(48), dp(6)))
        }
        when (status) {
            "accepted" -> actionButton("MÜŞTERİYE ULAŞTIM", "arrived", yesil) {
                if (!hasLocationPermission()) {
                    firebaseStatus.text = "Alış noktasını doğrulamak için konum izni gerekli."
                    ensureLocationPermission()
                    return@actionButton
                }
                if (lat == null || lon == null) {
                    firebaseStatus.text = "Müşterinin alış koordinatı bulunamadı."
                    return@actionButton
                }

                // Dokunma anında hemen görünür geri bildirim ver; GPS sonucu beklerken düğme tepkisiz görünmesin.
                firebaseStatus.text = "Konumun kontrol ediliyor. Lütfen bekle..."
                // Eski GPS kaydını kullanmak yerine mümkünse anlık konum al.
                val manager = getSystemService(LOCATION_SERVICE) as LocationManager
                fun submitArrival(current: Location?) {
                    if (current == null) {
                        firebaseStatus.text = "Güncel GPS konumu alınamadı. Konum/GPS açıkken tekrar dene."
                        return
                    }
                    val target = Location("pickup").apply { latitude = lat; longitude = lon }
                    val distance = current.distanceTo(target)
                    if (distance > 100f) {
                        firebaseStatus.text = "Alış noktasına kalan mesafe: ${distance.toInt()} m. 100 metre içine gelince tekrar dene."
                        return
                    }
                    firebaseStatus.text = "Müşteriye ulaştın. Yolculuk durumu güncelleniyor..."
                    rideRef.update(mapOf(
                        "status" to "arrived",
                        "statusUpdatedAt" to FieldValue.serverTimestamp()
                    )).addOnSuccessListener {
                        firebaseStatus.text = "Müşteriye ulaştın. Yolculuğu başlatabilirsin."
                    }.addOnFailureListener { error ->
                        firebaseStatus.text = "Durum kaydedilemedi: ${error.localizedMessage ?: "Firestore hatası"}"
                    }
                }

                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val provider = if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER))
                            LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
                        manager.getCurrentLocation(provider, null, mainExecutor) { current ->
                            submitArrival(current)
                        }
                    } else {
                        val current = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                            ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                        submitArrival(current)
                    }
                } catch (_: SecurityException) {
                    firebaseStatus.text = "Konum izni alınamadı. Telefon ayarlarından izin ver."
                } catch (error: Exception) {
                    firebaseStatus.text = "GPS konumu alınamadı: ${error.localizedMessage}"
                }
            }
            "arrived" -> actionButton("YOLCULUĞU BAŞLAT", "inProgress", mavi)
            "inProgress" -> actionButton("YOLCULUĞU BİTİR", "completed", yesil)
        }
    }

    private fun observeActiveRide(rideRef: com.google.firebase.firestore.DocumentReference) {
        activeRideListener?.remove()
        activeRideListener = rideRef.addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null || !snapshot.exists()) return@addSnapshotListener
            val status = snapshot.getString("status")
            if (status == "accepted" || status == "arrived") stopNewRideAlert(rideRef.id)
            renderActiveRideControls(rideRef, snapshot)
            if (status == "completed" || status == "cancelled") {
                activeRideId = null
                activeRideListener?.remove()
                activeRideListener = null
            }
        }
    }

    private fun acceptRide(rideRef: com.google.firebase.firestore.DocumentReference) {
        val uid = driverUid ?: return
        AlertDialog.Builder(this)
            .setTitle("Müşteri çağrısını kabul et")
            .setMessage("Bu yolculuğu kabul etmek istiyor musun?")
            .setNegativeButton("VAZGEÇ", null)
            .setPositiveButton("KABUL ET") { _, _ ->
                // Sürücü çağrıyı kabul eder etmez devam eden sesli uyarıyı kes.
                stopNewRideAlert(rideRef.id)
                rideRef.update(
                    mapOf(
                        "driverId" to uid,
                        "status" to "accepted",
                        "acceptedAt" to FieldValue.serverTimestamp()
                    )
                ).addOnSuccessListener {
                    activeRideId = rideRef.id
                    observeActiveRide(rideRef)
                    if (hasLocationPermission()) {
                        // Kabul anında da son bilinen sürücü konumunu yolculuğa yaz.
                        startDriverLocationUpdates()
                        try {
                            val manager = getSystemService(LOCATION_SERVICE) as LocationManager
                            val current = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                            if (current != null) {
                                rideRef.update(
                                    mapOf(
                                        "driverLocation" to mapOf(
                                            "latitude" to current.latitude,
                                            "longitude" to current.longitude
                                        ),
                                        "driverLocationUpdatedAt" to FieldValue.serverTimestamp()
                                    )
                                ).addOnFailureListener { locationError ->
                                    firebaseStatus.text = "Çağrı kabul edildi; konum müşteriye gönderilemedi: ${locationError.localizedMessage}"
                                }
                            } else {
                                firebaseStatus.text = "Çağrı kabul edildi. Sürücü konumu GPS'ten bekleniyor..."
                            }
                        } catch (locationError: Exception) {
                            firebaseStatus.text = "Çağrı kabul edildi. Konum alınamadı: ${locationError.localizedMessage}"
                        }
                    } else {
                        firebaseStatus.text = "Çağrı kabul edildi. Müşteriye konum göndermek için konum izni gerekli."
                        ensureLocationPermission()
                    }
                }.addOnFailureListener { error ->
                    firebaseStatus.text = "Çağrı başka bir sürücü tarafından alınmış olabilir: ${error.localizedMessage}"
                }
            }
            .show()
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
            setTextColor(Color.LTGRAY)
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
                            setTextColor(Color.WHITE)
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
                            setTextColor(Color.LTGRAY)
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
            .setNeutralButton("DİLİ DEĞİŞTİR") { _, _ -> dilSeciminiGoster() }
            .setPositiveButton("KAPAT", null)
            .show()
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

    override fun onResume() {
        super.onResume()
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
        CallState.onChanged = null
        driverDocListener?.remove()
        pendingRidesListener?.remove()
        activeRideListener?.remove()
        mapView?.onDetach()
        super.onDestroy()
    }

    companion object {
        private const val RIDE_CHANNEL_ID = "new_ride_alerts_v2"
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}