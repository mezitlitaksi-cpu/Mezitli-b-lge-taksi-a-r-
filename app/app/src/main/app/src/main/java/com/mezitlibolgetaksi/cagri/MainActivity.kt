package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.app.role.RoleManager
import android.os.Bundle
import android.os.Build
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.Manifest
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var numara: TextView
    private lateinit var durum: TextView
    private lateinit var musteri: TextView

    private fun dp(v: Int) =
        (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val ekran = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(35), dp(24), dp(25))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(8, 20, 48), Color.BLACK)
            )
        }

        val baslik = TextView(this).apply {
            text = "MEZİTLİ BÖLGE TAKSİ\nÇAĞRI SİSTEMİ"
            textSize = 23f
            setTextColor(Color.rgb(255, 210, 45))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(30))
        }
        ekran.addView(baslik)

        numara = TextView(this).apply {
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(15))
        }
        ekran.addView(numara)

        musteri = TextView(this).apply {
            textSize = 21f
            setTextColor(Color.rgb(255, 155, 55))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(15))
        }
        ekran.addView(musteri)

        durum = TextView(this).apply {
            textSize = 19f
            setTextColor(Color.rgb(55, 225, 215))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(15), 0, dp(25))
        }
        ekran.addView(durum)

        val varsayilan = Button(this).apply {
            text = "VARSAYILAN TELEFON YAP"
            textSize = 16f
        }
        ekran.addView(varsayilan, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(55)
        ).apply { bottomMargin = dp(20) })

        val kabul = Button(this).apply {
            text = "KABUL ET"
            textSize = 29f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            backgroundTintList = ColorStateList.valueOf(
                Color.rgb(20, 155, 75)
            )
        }
        ekran.addView(kabul, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(92)
        ).apply { bottomMargin = dp(18) })

        val reddet = Button(this).apply {
            text = "REDDET"
            textSize = 29f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            backgroundTintList = ColorStateList.valueOf(
                Color.rgb(190, 35, 45)
            )
        }
        ekran.addView(reddet, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(92)
        ))

        varsayilan.setOnClickListener {
            varsayilanTelefonIste()
        }

        kabul.setOnClickListener {
            CallState.activeCall?.answer(0)
            CallState.callStatus = "Çağrı kabul edildi"
            ekraniGuncelle()
        }

        reddet.setOnClickListener {
            CallState.activeCall?.disconnect()
            CallState.callStatus = "Çağrı reddedildi"
            ekraniGuncelle()
        }

        CallState.onChanged = {
            runOnUiThread { ekraniGuncelle() }
        }

        setContentView(ekran)

        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.READ_CONTACTS), 101
            )
        }

        ekraniGuncelle()
    }

    private fun varsayilanTelefonIste() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_DIALER) &&
                    !rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
                    startActivityForResult(
                        rm.createRequestRoleIntent(RoleManager.ROLE_DIALER),
                        202
                    )
                } else {
                    durum.text = "Varsayılan telefon uygulaması seçilmiş."
                }
            } else {
                durum.text = "Varsayılan telefon seçimi desteklenmiyor."
            }
        } catch (e: Exception) {
            durum.text = "Telefon uygulaması seçimi açılamadı."
        }
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 202) {
            durum.text = if (resultCode == RESULT_OK) {
                "Varsayılan telefon uygulaması seçildi."
            } else {
                "Telefon uygulaması seçilmedi."
            }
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
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0) ?: "Rehberde kayıt yok"
                } else {
                    "Rehberde kayıt yok"
                }
            } ?: "Rehberde kayıt yok"
        } catch (e: Exception) {
            "İsim okunamadı"
        }
    }

    private fun ekraniGuncelle() {
        val telefon = CallState.callerNumber
        numara.text = "Arayan numara: ${telefon.ifBlank { "Henüz çağrı yok" }}"
        musteri.text = "Müşteri: ${rehberAdiBul(telefon)}"
        durum.text = CallState.callStatus
    }

    override fun onDestroy() {
        CallState.onChanged = null
        super.onDestroy()
    }
}
