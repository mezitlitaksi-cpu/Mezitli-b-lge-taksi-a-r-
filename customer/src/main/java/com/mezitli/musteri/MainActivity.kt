package com.mezitlibolgetaksi.musteri

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {
    private val bg = Color.rgb(12, 15, 20)
    private val panel = Color.rgb(25, 30, 38)
    private val gold = Color.rgb(238, 184, 75)
    private val muted = Color.rgb(157, 166, 178)
    private lateinit var locationLabel: TextView
    private lateinit var destination: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        buildScreen()
    }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(20), dp(18), dp(20), dp(24))
        }
        val scroll = ScrollView(this).apply { addView(page) }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = TextView(this).apply {
            text = "MEZİTLİ  /  BÖLGE TAKSİ"
            textSize = 13f
            letterSpacing = .13f
            setTextColor(gold)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val spacer = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        val status = TextView(this).apply {
            text = "●  7/24"
            textSize = 11f
            setTextColor(Color.rgb(119, 204, 151))
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(Color.rgb(27, 54, 43), 30)
        }
        header.addView(brand)
        header.addView(spacer)
        header.addView(status)
        page.addView(header)

        page.addView(label("Gideceğin yere", 29f, Color.WHITE, true).apply {
            setPadding(0, dp(28), 0, dp(3))
        })
        page.addView(label("Taksi çağırmak artık çok kolay.", 14f, muted, false))
        page.addView(space(18))

        val map = MapPreview(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(218))
            background = rounded(Color.rgb(30, 39, 47), 22)
            clipToOutline = true
        }
        page.addView(map)
        page.addView(space(12))

        val locCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = rounded(panel, 16)
        }
        locCard.addView(label("ALINACAĞIN KONUM", 10f, muted, true))
        locationLabel = label("Konum henüz alınmadı", 15f, Color.WHITE, true).apply {
            setPadding(0, dp(7), 0, 0)
        }
        locCard.addView(locationLabel)
        val locButton = TextView(this).apply {
            text = "⌖   KONUMUMU BUL"
            textSize = 12f
            setTextColor(gold)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(13), 0, 0)
            setOnClickListener { getMyLocation() }
        }
        locCard.addView(locButton)
        page.addView(locCard)

        page.addView(space(14))
        val destCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(10))
            background = rounded(panel, 16)
        }
        destCard.addView(label("GİDECEĞİN YER", 10f, muted, true))
        destination = EditText(this).apply {
            hint = "Adres veya yer adı yaz"
            setHintTextColor(Color.rgb(115, 125, 138))
            setTextColor(Color.WHITE)
            textSize = 15f
            isSingleLine = true
            background = null
            setPadding(0, dp(7), 0, dp(5))
        }
        destCard.addView(destination)
        page.addView(destCard)
        page.addView(space(20))

        val call = Button(this).apply {
            text = "TAKSİ ÇAĞIR     ›"
            textSize = 16f
            letterSpacing = .06f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.rgb(24, 25, 27))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(255, 211, 116), gold, Color.rgb(211, 148, 45))
            ).apply { cornerRadius = dp(17).toFloat() }
            isAllCaps = false
            setPadding(0, dp(9), 0, dp(9))
            setOnClickListener { requestTaxi() }
        }
        page.addView(call, LinearLayout.LayoutParams(-1, dp(58)))
        page.addView(space(13))

        page.addView(label("GÜVENLİ • HIZLI • YAKININDA", 10f, muted, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = .12f
        })
        page.addView(space(22))
        page.addView(label("Çağrı durumun", 18f, Color.WHITE, true))
        page.addView(label("Taksi çağırdığında sürücünün yanıtı burada görünecek.", 12f, muted, false).apply {
            setPadding(0, dp(6), 0, 0)
        })

        setContentView(scroll)
    }

    private fun requestTaxi() {
        val address = destination.text.toString().trim()
        if (address.isEmpty()) {
            destination.error = "Lütfen gideceğin yeri yaz"
            destination.requestFocus()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Taksi çağrısı")
            .setMessage("Gideceğin yer: $address\n\nTasarım hazır. Çağrının yalnızca senin şoför telefonuna ulaşması için ortak sunucu bağlantısı henüz kurulmadı. Bu bağlantı tamamlanmadan gerçek çağrı gönderilmez.")
            .setPositiveButton("Tamam", null)
            .show()
    }

    private fun getMyLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 41)
            return
        }
        try {
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = manager.getProviders(true)
            var best: Location? = null
            for (provider in providers) {
                val candidate = manager.getLastKnownLocation(provider) ?: continue
                if (best == null || candidate.accuracy < best!!.accuracy) best = candidate
            }
            if (best != null) {
                locationLabel.text = String.format(Locale.getDefault(), "Konum alındı  •  %.5f, %.5f", best!!.latitude, best!!.longitude)
            } else {
                locationLabel.text = "Konum bulunamadı. GPS'i açıp tekrar dene."
            }
        } catch (_: SecurityException) {
            Toast.makeText(this, "Konum izni gerekli", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            locationLabel.text = "Konum şu anda alınamadı."
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) getMyLocation()
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun space(height: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private class MapPreview(context: Context) : View(context) {
        private val road = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(93, 105, 113)
            strokeWidth = 17f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val thinRoad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(65, 79, 88)
            strokeWidth = 8f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(174, 184, 185)
            textSize = 24f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(245, 190, 79) }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(Color.rgb(31, 43, 49))
            val w = width.toFloat()
            val h = height.toFloat()
            val p = Path().apply {
                moveTo(-20f, h * .72f); cubicTo(w * .22f, h * .48f, w * .45f, h * .90f, w + 30f, h * .38f)
            }
            canvas.drawPath(p, road)
            val p2 = Path().apply {
                moveTo(w * .18f, -20f); cubicTo(w * .25f, h * .28f, w * .58f, h * .43f, w * .73f, h + 20f)
            }
            canvas.drawPath(p2, thinRoad)
            val p3 = Path().apply {
                moveTo(-10f, h * .18f); cubicTo(w * .35f, h * .32f, w * .66f, h * .06f, w + 20f, h * .17f)
            }
            canvas.drawPath(p3, thinRoad)
            canvas.drawText("MEZİTLİ", w * .08f, h * .13f, textPaint)
            canvas.drawText("SAHİL YOLU", w * .58f, h * .82f, textPaint)
            canvas.drawCircle(w * .51f, h * .49f, 17f, pinPaint)
            val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55F5BE4F }
            canvas.drawCircle(w * .51f, h * .49f, 31f, halo)
            canvas.drawCircle(w * .51f, h * .49f, 11f, pinPaint)
        }
    }
}