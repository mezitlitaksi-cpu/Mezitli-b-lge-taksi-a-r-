package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.os.Bundle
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
import androidx.core.content.ContextCompat
import androidx.core.widget.addTextChangedListener
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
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
    private lateinit var firebaseStatus: TextView
    private lateinit var onlineButton: Button
    private lateinit var ridesContainer: LinearLayout
    private var driverDocListener: ListenerRegistration? = null
    private var pendingRidesListener: ListenerRegistration? = null
    private var driverUid: String? = null
    private var driverOnline = false

    private val lacivert = Color.rgb(12, 15, 20)
    private val sari = Color.rgb(238, 184, 75)
    private val mavi = Color.rgb(255, 255, 255)
    private val yesil = Color.rgb(0, 190, 90)
    private val kirmizi = Color.rgb(235, 35, 45)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        val ekran = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(28))
            setBackgroundColor(lacivert)
        }
        val baslikSatiri = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        baslikSatiri.addView(text("MEZİTLİ  /  BÖLGE TAKSİ", 13f, sari, true))
        baslikSatiri.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val onlineRozet = text("●  SÜRÜCÜ PANELİ", 10f, Color.rgb(119, 204, 151), true).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(27, 54, 43)); cornerRadius = dp(30).toFloat()
            }
        }
        baslikSatiri.addView(onlineRozet)
        ekran.addView(baslikSatiri, genislik(MATCH, 0, 0))
        ekran.addView(text("Sürüş kontrol merkezi", 27f, Color.WHITE, true).apply {
            setPadding(0, dp(25), 0, dp(4))
        })
        ekran.addView(text("Çağrılarını ve müşteri işlemlerini buradan yönet.", 13f, Color.rgb(157, 166, 178)))

        Configuration.getInstance().userAgentValue = packageName
        mapView = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setBuiltInZoomControls(true)
            controller.setZoom(14.0)
            controller.setCenter(GeoPoint(36.745, 34.535))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(220)
            )
        }
        val haritaKarti = card()
        haritaKarti.addView(text("MEZİTLİ HARİTASI", 10f, sari, true))
        haritaKarti.addView(mapView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(220)
        ))
        ekran.addView(haritaKarti, genislik(MATCH, 0, dp(14)))

        val firebaseCard = card()
        firebaseCard.addView(text("TAKSİ ÇAĞRILARI", 11f, sari, true))
        firebaseStatus = text("Firebase bağlantısı hazırlanıyor...", 13f, Color.rgb(157, 166, 178)).apply {
            setPadding(0, dp(8), 0, dp(10))
        }
        firebaseCard.addView(firebaseStatus)
        onlineButton = Button(this).apply {
            text = "SÜRÜCÜ ONAYI BEKLENİYOR"
            isAllCaps = false
            isEnabled = false
            setTextColor(Color.WHITE)
            background = arkaPlan(Color.rgb(70, 75, 82), 14)
        }
        firebaseCard.addView(onlineButton, genislik(MATCH, dp(52), dp(10)))
        ridesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        firebaseCard.addView(ridesContainer)
        ekran.addView(firebaseCard, genislik(MATCH, 0, dp(14)))
        onlineButton.setOnClickListener { toggleDriverOnline() }

        ekran.addView(View(this), genislik(MATCH, dp(17), 0))

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun menuTusu(yazi: String, tikla: () -> Unit): Button = Button(this).apply {
            text = yazi
            textSize = 11f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            isAllCaps = false
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 218, 125))
            setPadding(dp(4), dp(8), dp(4), dp(8))
            minHeight = dp(66)
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 30, 38))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(76, 67, 52))
            }
            setOnClickListener { tikla() }
        }
        menu.addView(menuTusu("◷\nSON ARAMALAR") { sonAramalariGoster() },
            LinearLayout.LayoutParams(0, dp(66), 1f).apply { marginEnd = dp(5) })
        menu.addView(menuTusu("♙\nREHBER") { musteriListesiniGoster() },
            LinearLayout.LayoutParams(0, dp(66), 1f).apply { marginStart = dp(5); marginEnd = dp(5) })
        menu.addView(menuTusu("⚙\nAYARLAR") { ayarlariGoster() },
            LinearLayout.LayoutParams(0, dp(66), 1f).apply { marginStart = dp(5) })
        ekran.addView(menu, genislik(MATCH, 0, 0))
        ekran.addView(View(this), genislik(MATCH, dp(16), 0))

        val cagriKarti = card()
        cagriKarti.addView(text("GELEN ÇAĞRI", 11f, sari, true))
        numara = text("Henüz çağrı yok", 23f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }
        cagriKarti.addView(numara)
        cagriKarti.addView(text("Müşteri bilgisi ve çağrı durumu burada görüntülenir.", 12f, Color.rgb(157, 166, 178)))
        ekran.addView(cagriKarti, genislik(MATCH, 0, dp(12)))

        val musteriKarti = card()
        musteriKarti.addView(text("MÜŞTERİ BİLGİSİ", 10f, Color.rgb(157, 166, 178), true))
        musteri = text("Rehberde kayıt yok", 18f, Color.WHITE, true).apply {
            setPadding(0, dp(8), 0, 0)
        }
        musteriKarti.addView(musteri)
        ekran.addView(musteriKarti, genislik(MATCH, 0, dp(12)))

        val iletisimTuslari = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        musteriAra = Button(this).apply {
            text = "MÜŞTERİYİ ARA"
            textSize = 13f
            setTextColor(Color.WHITE)
            background = arkaPlan(Color.rgb(39, 125, 82), 16)
            isAllCaps = false
        }
        mesajGonder = Button(this).apply {
            text = "MESAJ GÖNDER"
            textSize = 13f
            setTextColor(Color.WHITE)
            background = arkaPlan(Color.rgb(54, 75, 99), 16)
            isAllCaps = false
        }
        iletisimTuslari.addView(musteriAra, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginEnd = dp(6) })
        iletisimTuslari.addView(mesajGonder, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginStart = dp(6) })
        ekran.addView(iletisimTuslari, genislik(MATCH, 0, dp(12)))
        musteriAra.setOnClickListener { musteriNumarasiniAra() }
        mesajGonder.setOnClickListener { musteriyeSmsHazirla() }

        durum = text("●  ÇAĞRI BEKLENİYOR", 14f, Color.rgb(157, 166, 178), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(14))
        }
        ekran.addView(durum, genislik(MATCH, 0, dp(4)))

        val tuslar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val buyukDugmeYuksekligi = dp(112)
        val kabul = Button(this).apply {
            text = "✓\nKABUL ET"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(43, 157, 98), Color.rgb(22, 104, 65))).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.rgb(104, 206, 148))
            }
            isAllCaps = false
            minHeight = buyukDugmeYuksekligi
        }
        val reddet = Button(this).apply {
            text = "✕\nREDDET"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(178, 64, 66), Color.rgb(119, 35, 40))).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.rgb(218, 111, 111))
            }
            isAllCaps = false
            minHeight = buyukDugmeYuksekligi
        }
        tuslar.addView(kabul, LinearLayout.LayoutParams(0, buyukDugmeYuksekligi, 1f).apply { marginEnd = dp(7) })
        tuslar.addView(reddet, LinearLayout.LayoutParams(0, buyukDugmeYuksekligi, 1f).apply { marginStart = dp(7) })
        ekran.addView(tuslar, genislik(MATCH, 0, dp(14)))

        val varsayilan = Button(this).apply {
            text = "TELEFON AYARLARI"
            textSize = 13f
            setTextColor(Color.rgb(28, 29, 31))
            background = GradientDrawable().apply {
                setColor(sari); cornerRadius = dp(15).toFloat()
            }
            isAllCaps = false
        }
        ekran.addView(varsayilan, genislik(MATCH, dp(50), dp(12)))
        varsayilan.setOnClickListener { varsayilanTelefonIste() }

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

        val kok = FrameLayout(this)
        val kaydirma = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(Color.TRANSPARENT)
            addView(ekran)
        }
        kok.addView(kaydirma, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        setContentView(kok)
        startFirebaseDriver()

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
        val continueWithUser: (String) -> Unit = { uid ->
            driverUid = uid
            val driverRef = FirebaseFirestore.getInstance().collection("drivers").document(uid)
            driverRef.get()
                .addOnSuccessListener { snapshot ->
                    if (!snapshot.exists()) {
                        val profile = hashMapOf<String, Any?>(
                            "displayName" to "Sürücü",
                            "email" to auth.currentUser?.email,
                            "approvalStatus" to "pending",
                            "isOnline" to false,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                        driverRef.set(profile)
                            .addOnSuccessListener { observeDriverProfile(driverRef) }
                            .addOnFailureListener { error ->
                                firebaseStatus.text = "Sürücü kaydı oluşturulamadı: ${error.localizedMessage}"
                            }
                    } else {
                        observeDriverProfile(driverRef)
                    }
                }
                .addOnFailureListener { error ->
                    firebaseStatus.text = "Sürücü profili okunamadı: ${error.localizedMessage}"
                }
        }
        val current = auth.currentUser
        if (current != null) {
            continueWithUser(current.uid)
        } else {
            auth.signInAnonymously()
                .addOnSuccessListener { result ->
                    val uid = result.user?.uid
                    if (uid == null) {
                        firebaseStatus.text = "Sürücü oturumu açılamadı."
                    } else {
                        continueWithUser(uid)
                    }
                }
                .addOnFailureListener { error ->
                    firebaseStatus.text = "Firebase bağlantısı başarısız: ${error.localizedMessage}"
                }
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
                if (driverOnline) listenForPendingRides() else {
                    pendingRidesListener?.remove()
                    pendingRidesListener = null
                    ridesContainer.removeAllViews()
                }
            }
        }
    }

    private fun toggleDriverOnline() {
        val uid = driverUid ?: return
        val next = !driverOnline
        FirebaseFirestore.getInstance().collection("drivers").document(uid)
            .update("isOnline", next)
            .addOnFailureListener { error ->
                firebaseStatus.text = "Durum değiştirilemedi: ${error.localizedMessage}"
            }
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
                ridesContainer.removeAllViews()
                val documents = snapshot?.documents.orEmpty()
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

    private fun acceptRide(rideRef: com.google.firebase.firestore.DocumentReference) {
        val uid = driverUid ?: return
        AlertDialog.Builder(this)
            .setTitle("Müşteri çağrısını kabul et")
            .setMessage("Bu yolculuğu kabul etmek istiyor musun?")
            .setNegativeButton("VAZGEÇ", null)
            .setPositiveButton("KABUL ET") { _, _ ->
                rideRef.update(
                    mapOf(
                        "driverId" to uid,
                        "status" to "accepted",
                        "acceptedAt" to FieldValue.serverTimestamp()
                    )
                ).addOnSuccessListener {
                    firebaseStatus.text = "Çağrı kabul edildi. Müşteri bilgilendirildi."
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

    override fun onResume() {
        super.onResume()
        mapView?.onResume()
    }

    override fun onPause() {
        mapView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        CallState.onChanged = null
        driverDocListener?.remove()
        pendingRidesListener?.remove()
        mapView?.onDetach()
        super.onDestroy()
    }

    companion object {
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}
