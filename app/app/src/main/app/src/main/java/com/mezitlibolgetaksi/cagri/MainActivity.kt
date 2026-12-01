package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.telecom.Call

object CallState {
    var activeCall: Call? = null
    var onChanged: (() -> Unit)? = null
}

class MainActivity : Activity() {

    private lateinit var numara: TextView
    private lateinit var durum: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val ekran = LinearLayout(this)
        ekran.orientation = LinearLayout.VERTICAL
        ekran.gravity = Gravity.CENTER
        ekran.setPadding(24, 40, 24, 24)
        ekran.setBackgroundColor(Color.WHITE)

        val baslik = TextView(this)
        baslik.text = "MEZİTLİ BÖLGE TAKSİ ÇAĞRI SİSTEMİ"
        baslik.textSize = 23f
        baslik.setTextColor(Color.BLACK)
        baslik.gravity = Gravity.CENTER
        ekran.addView(baslik)

        numara = TextView(this)
        numara.textSize = 22f
        numara.setTextColor(Color.BLACK)
        numara.gravity = Gravity.CENTER
        numara.text = "Arayan numara: Henüz çağrı yok"
        ekran.addView(numara)

        durum = TextView(this)
        durum.textSize = 18f
        durum.setTextColor(Color.DKGRAY)
        durum.gravity = Gravity.CENTER
        durum.text = "Çağrı bekleniyor"
        ekran.addView(durum)

        val kabul = Button(this)
        kabul.text = "KABUL ET"
        kabul.textSize = 24f
        ekran.addView(kabul)

        val reddet = Button(this)
        reddet.text = "REDDET"
        reddet.textSize = 24f
        ekran.addView(reddet)

        kabul.setOnClickListener {
            CallState.activeCall?.answer(0)
            durum.text = "Çağrı kabul edildi"
        }

        reddet.setOnClickListener {
            CallState.activeCall?.disconnect()
            durum.text = "Çağrı reddedildi"
        }

        CallState.onChanged = { runOnUiThread { ekraniGuncelle() } }

        setContentView(ekran)

        varsayilanTelefonUygulamasiIste()
        ekraniGuncelle()
    }

    private fun ekraniGuncelle() {
        val call = CallState.activeCall
        numara.text = call?.details?.handle?.schemeSpecificPart
            ?.let { "Arayan numara: $it" }
            ?: "Arayan numara: Henüz çağrı yok"
    }

    private fun varsayilanTelefonUygulamasiIste() {
        val manager = getSystemService(RoleManager::class.java)
        if (manager.isRoleAvailable(RoleManager.ROLE_DIALER) &&
            !manager.isRoleHeld(RoleManager.ROLE_DIALER)) {
            startActivityForResult(
                manager.createRequestRoleIntent(RoleManager.ROLE_DIALER), 100
            )
        }
    }

    override fun onDestroy() {
        CallState.onChanged = null
        super.onDestroy()
    }
}
