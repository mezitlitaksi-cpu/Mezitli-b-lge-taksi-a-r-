package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var durum: TextView
    private lateinit var numara: TextView
    private lateinit var kabul: Button
    private lateinit var reddet: Button

    private val lacivert = Color.rgb(8, 25, 55)
    private val sari = Color.rgb(255, 210, 0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = lacivert
        window.navigationBarColor = lacivert
        window.decorView.systemUiVisibility = 0

        ekranOlustur()
        yenile()

        CallState.onChanged = {
            runOnUiThread { yenile() }
        }
    }

    private fun ekranOlustur() {
        val ana = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(22, 30, 22, 30)
            setBackgroundColor(lacivert)
        }

        val baslik = TextView(this).apply {
            text = "MEZİTLİ BÖLGE TAKSİ\nÇAĞRI SİSTEMİ"
            setTextColor(sari)
            textSize = 27f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        durum = TextView(this).apply {
            text = "ÇAĞRI BEKLENİYOR"
            setTextColor(Color.WHITE)
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        numara = TextView(this).apply {
            text = "Arayan numara: -"
            setTextColor(Color.WHITE)
            textSize = 21f
            gravity = Gravity.CENTER
        }

        val butonSatiri = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        kabul = Button(this).apply {
            text = "KABUL ET"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(0, 150, 65))
            isAllCaps = false
            setOnClickListener {
                CallState.activeCall?.answer(0)
                yenile()
            }
        }

        reddet = Button(this).apply {
            text = "REDDET"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(200, 25, 35))
            isAllCaps = false
            setOnClickListener {
                CallState.activeCall?.disconnect()
                yenile()
            }
        }

        butonSatiri.addView(
            kabul,
            LinearLayout.LayoutParams(0, 90, 1f).apply {
                marginEnd = 8
            }
        )

        butonSatiri.addView(
            reddet,
            LinearLayout.LayoutParams(0, 90, 1f).apply {
                marginStart = 8
            }
        )

        val varsayilan = Button(this).apply {
            text = "VARSAYILAN TELEFON YAP"
            textSize = 16f
            setOnClickListener {
                varsayilanTelefonYap()
            }
        }

        ana.addView(baslik)
        ana.addView(aralik(55))
        ana.addView(durum)
        ana.addView(aralik(20))
        ana.addView(numara)
        ana.addView(aralik(45))
        ana.addView(butonSatiri)
        ana.addView(aralik(30))
        ana.addView(varsayilan)

        setContentView(ana)
    }

    private fun aralik(yukseklik: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, yukseklik)
        }
    }

    private fun yenile() {
        if (!::durum.isInitialized) return

        durum.text = CallState.callStatus.uppercase()
        numara.text = "Arayan numara: " +
            (CallState.callerNumber.ifBlank { "-" })

        val cagrida = CallState.activeCall != null
        kabul.isEnabled = cagrida
        reddet.isEnabled = cagrida
        kabul.alpha = if (cagrida) 1f else 0.5f
        reddet.alpha = if (cagrida) 1f else 0.5f
    }

    private fun varsayilanTelefonYap() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)

            if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                val intent = roleManager.createRequestRoleIntent(
                    RoleManager.ROLE_DIALER
                )
                startActivityForResult(intent, 100)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::durum.isInitialized) yenile()
    }

    override fun onDestroy() {
        CallState.onChanged = null
        super.onDestroy()
    }
}
