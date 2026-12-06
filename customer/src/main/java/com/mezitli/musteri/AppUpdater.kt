package com.mezitlibolgetaksi.musteri

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object AppUpdater {
    private const val RELEASE_API = "https://api.github.com/repos/mezitlitaksi-cpu/Mezitli-b-lge-taksi-a-r-/releases/latest"

    fun check(activity: Activity, assetName: String) {
        Thread {
            try {
                val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "MersinTaksi-Android")
                }
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val release = JSONObject(body)
                val latestCode = release.optString("tag_name").removePrefix("v").toLongOrNull() ?: return@Thread
                val installedCode = if (Build.VERSION.SDK_INT >= 28) {
                    activity.packageManager.getPackageInfo(activity.packageName, 0).longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    activity.packageManager.getPackageInfo(activity.packageName, 0).versionCode.toLong()
                }
                if (latestCode <= installedCode) return@Thread
                val assets = release.optJSONArray("assets") ?: return@Thread
                var downloadUrl: String? = null
                for (i in 0 until assets.length()) {
                    val item = assets.optJSONObject(i) ?: continue
                    if (item.optString("name") == assetName) {
                        downloadUrl = item.optString("browser_download_url")
                        break
                    }
                }
                val apkUrl = downloadUrl ?: return@Thread
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(activity)
                        .setTitle("Mersin Taksi güncellemesi")
                        .setMessage("Yeni sürüm hazır. Şimdi indirip kurmak ister misiniz?")
                        .setNegativeButton("Daha sonra", null)
                        .setPositiveButton("Güncelle") { _, _ -> downloadAndInstall(activity, apkUrl, assetName) }
                        .show()
                }
            } catch (_: Exception) {
                // Güncelleme sunucusuna ulaşılamazsa uygulamanın normal çalışması sürer.
            }
        }.start()
    }

    private fun downloadAndInstall(activity: Activity, apkUrl: String, assetName: String) {
        Toast.makeText(activity, "Güncelleme indiriliyor…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val connection = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "MersinTaksi-Android")
                }
                val apk = File(activity.cacheDir, assetName)
                connection.inputStream.use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
                connection.disconnect()
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
                        val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.packageName))
                        activity.startActivity(settingsIntent)
                        Toast.makeText(activity, "Kurulum iznini verdikten sonra uygulamayı açıp güncellemeyi tekrar kontrol edin.", Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                    val uri = FileProvider.getUriForFile(activity,
                        activity.packageName + ".fileprovider", apk)
                    val install = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    activity.startActivity(install)
                }
            } catch (_: Exception) {
                activity.runOnUiThread {
                    if (!activity.isFinishing) Toast.makeText(activity, "Güncelleme indirilemedi. Daha sonra tekrar deneyin.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
