package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.os.Bundle
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.Manifest
import android.graphics.Color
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val ekran = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 40, 24, 24)
            setBackgroundColor(Color.WHITE)
        }

        val baslik = TextView(this).apply {
            text = "MEZİTLİ BÖLGE TAKSİ ÇAĞRI SİSTEMİ"
            textSize = 23f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
        }
        ekran.addView(baslik)

        numara = TextView(this).apply {
            textSize = 22f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
        }
        ekran.addView(numara)

        musteri = TextView(this).apply {
            textSize = 21f
            setTextColor(Color.BLUE)
            gravity = Gravity.CENTER
        }
        ekran.addView(musteri)

        durum = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
        }
        ekran.addView(durum)

        val kabul = Button(this).apply {
            text = "KABUL ET"
            textSize = 24f
        }
        ekran.addView(kabul)

        val reddet = Button(this).apply {
            text = "REDDET"
            textSize = 24f
        }
        ekran.addView(reddet)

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
                this,
                arrayOf(Manifest.permission.READ_CONTACTS),
                101
            )
        }

        ekraniGuncelle()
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
                null,
                null,
                null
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
