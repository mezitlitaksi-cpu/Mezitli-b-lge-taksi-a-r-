package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object CallState {
    var callerNumber: String = ""
    var callStatus: String = "Çağrı bekleniyor"
    var activeCall: android.telecom.Call? = null
    var onChanged: (() -> Unit)? = null
}

class MainActivity : Activity() {

    private lateinit var numara: TextView
    private lateinit var durum: TextView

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
            text = "Arayan numara: Henüz çağrı yok"
        }
        ekran.addView(numara)

        durum = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            text = CallState.callStatus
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
        ekraniGuncelle()
    }

    private fun ekraniGuncelle() {
        numara.text = if (CallState.callerNumber.isNotBlank()) {
            "Arayan numara: ${CallState.callerNumber}"
        } else {
            "Arayan numara: Henüz çağrı yok"
        }
        durum.text = CallState.callStatus
    }

    override fun onDestroy() {
        CallState.onChanged = null
        super.onDestroy()
    }
}
