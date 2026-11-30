package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.os.Bundle
import android.widget.*
import android.graphics.Color

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val ekran = LinearLayout(this)
        ekran.orientation = LinearLayout.VERTICAL
        ekran.setPadding(24, 40, 24, 24)
        ekran.setBackgroundColor(Color.WHITE)

        val baslik = TextView(this)
        baslik.text = "MEZİTLİ BÖLGE TAKSİ ÇAĞRI SİSTEMİ"
        baslik.textSize = 23f
        baslik.setTextColor(Color.BLACK)
        baslik.gravity = 17
        ekran.addView(baslik)

        val numara = TextView(this)
        numara.text = "Arayan numara: Henüz çağrı yok"
        numara.textSize = 20f
        numara.setTextColor(Color.BLACK)
        ekran.addView(numara)

        val kabul = Button(this)
        kabul.text = "KABUL ET"
        kabul.textSize = 24f
        ekran.addView(kabul)

        val reddet = Button(this)
        reddet.text = "REDDET"
        reddet.textSize = 24f
        ekran.addView(reddet)

        kabul.setOnClickListener {
            Toast.makeText(this, "Kabul seçildi", Toast.LENGTH_SHORT).show()
        }

        reddet.setOnClickListener {
            Toast.makeText(this, "Ret seçildi", Toast.LENGTH_SHORT).show()
        }

        setContentView(ekran)
    }
}
