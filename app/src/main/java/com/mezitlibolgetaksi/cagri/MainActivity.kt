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
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var numara: TextView
    private lateinit var musteri: TextView
    private lateinit var durum: TextView
    private lateinit var musteriAra: Button
    private lateinit var mesajGonder: Button

    private val lacivert = Color.rgb(3, 4, 7)
    private val sari = Color.rgb(255, 190, 0)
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

        val ekran = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(18, 24, 18, 24)
            background = arkaPlan(lacivert, 0)
        }

        val baslik = TextView(this).apply {
            text = "🚕  MEZİTLİ\nBÖLGE TAKSİ"
            textSize = 27f
            setTextColor(sari)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        ekran.addView(baslik, genislik(WRAP, 0, 22))

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun menuTusu(yazi: String, tikla: () -> Unit): Button {
            return Button(this).apply {
                text = yazi
                textSize = 12f
                isAllCaps = false
                setTextColor(sari)
                background = arkaPlan(Color.rgb(24, 38, 65), 12)
                setOnClickListener { tikla() }
            }
        }
        menu.addView(menuTusu("SON ARAMALAR") { sonAramalariGoster() },
            LinearLayout.LayoutParams(0, 58, 1f).apply { marginEnd = 4 })
        menu.addView(menuTusu("MÜŞTERİ LİSTESİ") { musteriListesiniGoster() },
            LinearLayout.LayoutParams(0, 58, 1f).apply { marginStart = 4; marginEnd = 4 })
        menu.addView(menuTusu("AYARLAR") { ayarlariGoster() },
            LinearLayout.LayoutParams(0, 58, 1f).apply { marginStart = 4 })
        ekran.addView(menu, genislik(MATCH, 0, 18))

        val yolculukBaslik = TextView(this).apply {
            text = "YOLCULUK TALEBİ"
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            letterSpacing = 0.12f
        }
        ekran.addView(yolculukBaslik, genislik(MATCH, 0, 8))
        ekran.addView(HaritaPaneli(), genislik(MATCH, 190, 16))

        val numaraKutusu = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Color.rgb(8, 8, 10)); cornerRadius = 28f; setStroke(2, sari) }
            setPadding(12, 22, 12, 22)
        }

        numara = TextView(this).apply {
            text = "☎  GELEN ÇAĞRI\nHenüz çağrı yok"
            textSize = 23f
            setTextColor(mavi)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        numaraKutusu.addView(numara)
        ekran.addView(numaraKutusu, genislik(MATCH, 0, 18))

        musteri = TextView(this).apply {
            text = "MÜŞTERİ\nRehberde kayıt yok"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        ekran.addView(musteri, genislik(MATCH, 0, 14))

        val iletisimTuslari = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        musteriAra = Button(this).apply {
            text = "MÜŞTERİYİ ARA"
            textSize = 14f
            setTextColor(Color.WHITE)
            background = arkaPlan(yesil, 14)
            isAllCaps = false
        }
        mesajGonder = Button(this).apply {
            text = "SMS GÖNDER"
            textSize = 14f
            setTextColor(Color.WHITE)
            background = arkaPlan(mavi, 14)
            isAllCaps = false
        }

        iletisimTuslari.addView(musteriAra, LinearLayout.LayoutParams(0, 64, 1f).apply {
            marginEnd = 6
        })
        iletisimTuslari.addView(mesajGonder, LinearLayout.LayoutParams(0, 64, 1f).apply {
            marginStart = 6
        })
        ekran.addView(iletisimTuslari, genislik(MATCH, 0, 18))

        musteriAra.setOnClickListener { musteriNumarasiniAra() }
        mesajGonder.setOnClickListener { musteriyeSmsHazirla() }

        durum = TextView(this).apply {
            text = "●  ÇAĞRI BEKLENİYOR"
            textSize = 18f
            setTextColor(Color.LTGRAY)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        ekran.addView(durum, genislik(MATCH, 0, 22))

        val varsayilan = Button(this).apply {
            text = "TELEFON AYARLARI"
            textSize = 16f
            setTextColor(Color.BLACK)
            background = arkaPlan(sari, 14)
        }
        ekran.addView(varsayilan, genislik(MATCH, 58, 22))

        val aracGorseli = TextView(this).apply {
            text = "🚕"
            textSize = 112f
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 8)
        }
        ekran.addView(aracGorseli, genislik(MATCH, 0, 8))

        val tuslar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val buyukDugmeYuksekligi = (142 * resources.displayMetrics.density).toInt()

        val kabul = Button(this).apply {
            text = "✓\nKABUL ET"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(0, 235, 115), Color.rgb(0, 125, 55))
            ).apply { cornerRadius = 24f; setStroke(3, Color.rgb(95, 255, 165)) }
            isAllCaps = false
            setPadding(12, 20, 12, 20)
            minHeight = buyukDugmeYuksekligi
        }

        val reddet = Button(this).apply {
            text = "✕\nREDDET"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(255, 65, 65), Color.rgb(165, 0, 15))
            ).apply { cornerRadius = 24f; setStroke(3, Color.rgb(255, 125, 125)) }
            isAllCaps = false
            setPadding(12, 20, 12, 20)
            minHeight = buyukDugmeYuksekligi
        }

        tuslar.addView(reddet, LinearLayout.LayoutParams(
            0, buyukDugmeYuksekligi, 1f
        ).apply { marginEnd = 12 })
        tuslar.addView(kabul, LinearLayout.LayoutParams(
            0, buyukDugmeYuksekligi, 1f
        ).apply { marginStart = 12 })
        ekran.addView(tuslar, genislik(MATCH, 0, 18))

        varsayilan.setOnClickListener {
            varsayilanTelefonIste()
        }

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
                // Reddetme işleminden sonra çağrı ekranını kapatıp önceki ekrana dön.
                finish()
            } else {
                CallState.callStatus = "Aktif çağrı bulunamadı"
                ekraniGuncelle()
            }
        }

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(ekran)
        })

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

            val park = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 73, 62) }
            canvas.drawRoundRect(w * .04f, h * .08f, w * .24f, h * .34f, 18f, 18f, park)
            canvas.drawRoundRect(w * .78f, h * .65f, w * .96f, h * .91f, 18f, 18f, park)

            val cx = w * .52f
            val cy = h * .48f
            canvas.drawCircle(cx, cy, 25f, pin)
            val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 6f }
            canvas.drawCircle(cx, cy, 10f, white)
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
        val metin = if (kayitlar.isEmpty()) {
            "Henüz kaydedilmiş arama yok."
        } else {
            kayitlar.joinToString("\n\n") { kayit ->
                val zaman = formatter.format(Date(kayit.time))
                "${kayit.direction}  •  $zaman\n${kayit.number}\n${kayit.status}"
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Son Aramalar")
            .setMessage(metin)
            .setPositiveButton("KAPAT", null)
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
        val adlar = mutableListOf<String>()
        contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            null, null,
            Phone.DISPLAY_NAME + " ASC"
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val ad = cursor.getString(0) ?: "İsimsiz"
                val tel = cursor.getString(1) ?: ""
                adlar.add("$ad\n$tel")
            }
        }
        val metin = if (adlar.isEmpty()) "Rehberde kayıtlı müşteri bulunamadı."
            else adlar.joinToString("\n\n")
        AlertDialog.Builder(this)
            .setTitle("Müşteri Listesi")
            .setMessage(metin)
            .setPositiveButton("KAPAT", null)
            .show()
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

    override fun onDestroy() {
        CallState.onChanged = null
        super.onDestroy()
    }

    companion object {
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}
