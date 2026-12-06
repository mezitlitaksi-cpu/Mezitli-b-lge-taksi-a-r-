package com.mezitlibolgetaksi.musteri

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.os.Handler
import android.os.Looper
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Passenger-map vehicle layer.
 * Real taxis come only from the restricted publicDriverLocations projection.
 * The moving demo taxi exists only in debug APKs and never writes to Firebase.
 */
internal class PassengerVehicleOverlay(
    private val context: Context,
    private val mapView: MapView,
    private val showTestVehicle: Boolean
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var locationsListener: ListenerRegistration? = null
    private val realMarkers = mutableMapOf<String, Marker>()
    private val previousPositions = mutableMapOf<String, GeoPoint>()
    private var testMarker: Marker? = null
    private var testSegment = 0
    private var testProgress = 0f
    private var running = false

    private val testRoute = listOf(
        GeoPoint(36.7450, 34.5350),
        GeoPoint(36.7457, 34.5360),
        GeoPoint(36.7464, 34.5354),
        GeoPoint(36.7458, 34.5343),
        GeoPoint(36.7450, 34.5350)
    )

    fun start() {
        if (running) return
        running = true
        locationsListener = FirebaseFirestore.getInstance()
            .collection("publicDriverLocations")
            .addSnapshotListener { snapshot, error ->
                if (!running || error != null || snapshot == null) return@addSnapshotListener
                val now = System.currentTimeMillis()
                val activeIds = mutableSetOf<String>()
                snapshot.documents.forEach { document ->
                    val updatedAt = document.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    if (updatedAt <= 0L || now - updatedAt > 120_000L) return@forEach
                    val lat = document.getDouble("latitude") ?: return@forEach
                    val lon = document.getDouble("longitude") ?: return@forEach
                    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@forEach
                    activeIds.add(document.id)
                    updateRealMarker(document.id, GeoPoint(lat, lon))
                }
                val removedIds = realMarkers.keys.filter { it !in activeIds }
                removedIds.forEach { id ->
                    realMarkers.remove(id)?.let { mapView.overlays.remove(it) }
                    previousPositions.remove(id)
                }
                mapView.invalidate()
            }
        startTestAnimation()
    }

    fun stop() {
        running = false
        locationsListener?.remove()
        locationsListener = null
        mainHandler.removeCallbacks(testAnimation)
    }

    fun release() {
        stop()
        realMarkers.values.forEach { mapView.overlays.remove(it) }
        realMarkers.clear()
        previousPositions.clear()
        testMarker?.let { mapView.overlays.remove(it) }
        testMarker = null
        mapView.invalidate()
    }

    private fun updateRealMarker(id: String, point: GeoPoint) {
        val marker = realMarkers[id] ?: Marker(mapView).also {
            it.title = "Mersin Taksi"
            it.snippet = "Çevrimiçi sürücü"
            it.icon = BitmapDrawable(context.resources, createCarBitmap())
            it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            realMarkers[id] = it
            mapView.overlays.add(it)
        }
        previousPositions[id]?.let { previous ->
            marker.rotation = bearingBetween(previous, point)
        }
        marker.position = point
        previousPositions[id] = point
    }

    private fun startTestAnimation() {
        if (!showTestVehicle || !running) return
        if (testMarker == null) {
            testMarker = Marker(mapView).also {
                it.title = "TEST ARACI"
                it.snippet = "Yalnızca test sürümünde çalışan simülasyon"
                it.icon = BitmapDrawable(context.resources, createCarBitmap(Color.rgb(255, 193, 7)))
                it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                it.position = testRoute.first()
                mapView.overlays.add(it)
            }
        }
        mainHandler.removeCallbacks(testAnimation)
        mainHandler.post(testAnimation)
    }

    private val testAnimation = object : Runnable {
        override fun run() {
            if (!running || !showTestVehicle) return
            val start = testRoute[testSegment]
            val end = testRoute[(testSegment + 1) % testRoute.size]
            testProgress += 0.025f
            if (testProgress >= 1f) {
                testProgress = 0f
                testSegment = (testSegment + 1) % (testRoute.size - 1)
            }
            val fraction = testProgress.coerceIn(0f, 1f)
            val point = GeoPoint(
                start.latitude + (end.latitude - start.latitude) * fraction,
                start.longitude + (end.longitude - start.longitude) * fraction
            )
            testMarker?.apply {
                rotation = bearingBetween(start, end)
                position = point
            }
            mapView.invalidate()
            mainHandler.postDelayed(this, 500L)
        }
    }

    private fun bearingBetween(from: GeoPoint, to: GeoPoint): Float {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val deltaLon = Math.toRadians(to.longitude - from.longitude)
        val y = sin(deltaLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(deltaLon)
        return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
    }

    private fun createCarBitmap(bodyColor: Int = Color.rgb(0, 157, 145)): Bitmap {
        val bitmap = Bitmap.createBitmap(84, 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bodyColor }
        val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(218, 241, 245) }
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 43, 49) }
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
        canvas.drawRoundRect(RectF(13f, 9f, 71f, 113f), 19f, 19f, shadowPaint)
        canvas.drawRoundRect(RectF(13f, 6f, 71f, 110f), 19f, 19f, bodyPaint)
        canvas.drawRoundRect(RectF(20f, 29f, 64f, 53f), 8f, 8f, glassPaint)
        canvas.drawRoundRect(RectF(20f, 66f, 64f, 88f), 7f, 7f, glassPaint)
        canvas.drawRoundRect(RectF(13f, 6f, 71f, 110f), 19f, 19f, outlinePaint)
        canvas.drawRoundRect(RectF(6f, 27f, 16f, 45f), 4f, 4f, wheelPaint)
        canvas.drawRoundRect(RectF(68f, 27f, 78f, 45f), 4f, 4f, wheelPaint)
        canvas.drawRoundRect(RectF(6f, 75f, 16f, 93f), 4f, 4f, wheelPaint)
        canvas.drawRoundRect(RectF(68f, 75f, 78f, 93f), 4f, 4f, wheelPaint)
        return bitmap
    }
}
