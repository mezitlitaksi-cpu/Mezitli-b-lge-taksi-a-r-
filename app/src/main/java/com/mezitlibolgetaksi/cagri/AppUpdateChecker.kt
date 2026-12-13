package com.mezitlibolgetaksi.cagri

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object AppUpdateChecker {
    private const val RELEASE_API = "https://api.github.com/repos/mezitlitaksi-cpu/Mezitli-b-lge-taksi-a-r-/releases/latest"
    private const val ASSET_PREFIX = "MERSIGO-Surucu-"
    private const val PREFS = "mersigo_update_check"
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    private const val APK_MIME = "application/vnd.android.package-archive"

    fun check(activity: Activity) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_check", 0L) < CHECK_INTERVAL_MS) return
        prefs.edit().putLong("last_check", now).apply()

        Thread {
            try {
                val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "MERSIGO-Android-Update-Checker")
                }
                val payload = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val release = JSONObject(payload)
                val assets = release.optJSONArray("assets") ?: return@Thread
                val currentVersion = activity.packageManager.getPackageInfo(activity.packageName, 0).versionCode.toLong()
                var selected: JSONObject? = null
                var selectedVersion = currentVersion
                for (index in 0 until assets.length()) {
                    val asset = assets.optJSONObject(index) ?: continue
                    val name = asset.optString("name")
                    if (!name.startsWith(ASSET_PREFIX) || !name.endsWith(".apk", true)) continue
                    val version = Regex("-v(\\d+)\\.apk$", RegexOption.IGNORE_CASE).find(name)
                        ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: continue
                    if (version > selectedVersion) {
                        selected = asset
                        selectedVersion = version
                    }
                }
                val asset = selected ?: return@Thread
                val version = selectedVersion
                val downloadUrl = asset.optString("browser_download_url")
                val digest = asset.optString("digest").removePrefix("sha256:")
                if (downloadUrl.isBlank()) return@Thread
                Handler(Looper.getMainLooper()).post {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        AlertDialog.Builder(activity)
                            .setTitle("MERSİGO güncellemesi")
                            .setMessage("Yeni sürüm (V$version) hazır. Güncellemeyi indirip Android kurulum ekranında onaylayabilirsiniz.")
                            .setNegativeButton("Daha sonra", null)
                            .setPositiveButton("Güncelle") { _, _ -> beginDownload(activity, downloadUrl, asset.optString("name"), digest) }
                            .show()
                    }
                }
            } catch (_: Exception) {
                // Update checks are optional; a network problem must never block the app.
            }
        }.start()
    }

    private fun beginDownload(activity: Activity, url: String, fileName: String, expectedSha256: String) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, "Devam etmek için bu uygulamaya bilinmeyen uygulama yükleme izni verin.", Toast.LENGTH_LONG).show()
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName)))
            return
        }
        try {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("MERSİGO güncellemesi")
                .setDescription(fileName)
                .setMimeType(APK_MIME)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_DOWNLOADS, fileName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
            val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = manager.enqueue(request)
            Toast.makeText(activity, "Güncelleme indiriliyor. İndirme tamamlanınca kurulum ekranı açılacak.", Toast.LENGTH_LONG).show()
            watchDownload(activity, manager, id, expectedSha256)
        } catch (_: Exception) {
            Toast.makeText(activity, "Güncelleme indirilemedi. Daha sonra tekrar deneyin.", Toast.LENGTH_LONG).show()
        }
    }

    private fun watchDownload(activity: Activity, manager: DownloadManager, id: Long, expectedSha256: String) {
        val handler = Handler(Looper.getMainLooper())
        val startedAt = System.currentTimeMillis()
        val poll = object : Runnable {
            override fun run() {
                if (activity.isFinishing || activity.isDestroyed) return
                val cursor = manager.query(DownloadManager.Query().setFilterById(id))
                var status = -1
                var reason = 0
                cursor?.use {
                    if (it.moveToFirst()) {
                        status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    }
                }
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        try {
                            if (expectedSha256.isNotBlank()) {
                                val actual = manager.openDownloadedFile(id).use { descriptor ->
                                    FileInputStream(descriptor.fileDescriptor).use { input ->
                                        val digest = MessageDigest.getInstance("SHA-256")
                                        val buffer = ByteArray(8192)
                                        while (true) {
                                            val count = input.read(buffer)
                                            if (count <= 0) break
                                            digest.update(buffer, 0, count)
                                        }
                                        digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
                                    }
                                }
                                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                                    Toast.makeText(activity, "Güvenlik kontrolü başarısız. APK kurulmayacak.", Toast.LENGTH_LONG).show()
                                    return
                                }
                            }
                            val apkUri = manager.getUriForDownloadedFile(id) ?: throw IllegalStateException("APK URI missing")
                            val install = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(apkUri, APK_MIME)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            activity.startActivity(install)
                        } catch (_: Exception) {
                            Toast.makeText(activity, "Kurulum ekranı açılamadı. İndirilenler bölümünden APK'yı açın.", Toast.LENGTH_LONG).show()
                        }
                    }
                    DownloadManager.STATUS_FAILED -> Toast.makeText(activity, "İndirme başarısız (kod: $reason).", Toast.LENGTH_LONG).show()
                    DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> {
                        if (System.currentTimeMillis() - startedAt < 15 * 60 * 1000L) handler.postDelayed(this, 1000L)
                    }
                }
            }
        }
        handler.post(poll)
    }
}
