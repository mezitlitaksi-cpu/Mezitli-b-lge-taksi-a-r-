package com.mersigo.yolcu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Point
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.graphics.Paint
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapView as NativeMapView
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.PolylineOptions
import java.util.Locale

/** Small compatibility layer: keeps existing ride/map business logic while rendering through MapLibre. */
data class GeoPoint(val latitude: Double, val longitude: Double)
data class BoundingBox(val north: Double, val east: Double, val south: Double, val west: Double) {
    companion object {
        fun fromGeoPoints(points: List<GeoPoint>): BoundingBox = BoundingBox(
            points.maxOf { it.latitude }, points.maxOf { it.longitude },
            points.minOf { it.latitude }, points.minOf { it.longitude }
        )
    }
}
class XYTileSource(val name: String, val minZoom: Int, val maxZoom: Int, val tileSize: Int, val extension: String, val baseUrls: Array<String>)

open class Overlay {
    open fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {}
}
interface MapEventsReceiver {
    fun singleTapConfirmedHelper(point: GeoPoint): Boolean
    fun longPressHelper(point: GeoPoint): Boolean
}
class MapEventsOverlay(context: Context, private val receiver: MapEventsReceiver) : Overlay() {
    internal fun attach(map: MapLibreMap) {
        map.addOnMapClickListener { p -> receiver.singleTapConfirmedHelper(GeoPoint(p.latitude, p.longitude)); true }
        map.addOnMapLongClickListener { p -> receiver.longPressHelper(GeoPoint(p.latitude, p.longitude)); true }
    }
}
class CopyrightOverlay(context: Context) : Overlay() {
    var notice: String = "© OpenStreetMap contributors"
    fun setCopyrightNotice(value: String) { notice = value }
    fun setTextColor(value: Int) {}
    fun setAlignBottom(value: Boolean) {}
    fun setAlignRight(value: Boolean) {}
}
class GpsMyLocationProvider(val context: Context)

class Marker(val owner: MapView) : Overlay() {
    companion object { const val ANCHOR_CENTER = 0.5f; const val ANCHOR_BOTTOM = 1f }
    var title: String = ""
        set(value) { field = value; owner.refresh(this) }
    var snippet: String = ""
        set(value) { field = value; owner.refresh(this) }
    var position: GeoPoint = GeoPoint(36.745, 34.535)
        set(value) { field = value; owner.refresh(this) }
    var icon: Drawable? = null
        set(value) { field = value; owner.refresh(this) }
    private var anchorX = ANCHOR_CENTER
    private var anchorY = ANCHOR_BOTTOM
    private var native: org.maplibre.android.annotations.Marker? = null
    private var clickListener: ((Marker, MapView) -> Boolean)? = null
    fun setOnMarkerClickListener(listener: (Marker, MapView) -> Boolean) { clickListener = listener }
    internal fun matches(value: org.maplibre.android.annotations.Marker): Boolean = native === value
    internal fun performClick(): Boolean = clickListener?.invoke(this, owner) ?: false
    fun setAnchor(x: Float, y: Float) { anchorX = x; anchorY = y; owner.refresh(this) }
    internal fun sync(map: MapLibreMap) {
        val bitmap = icon?.let { drawableToBitmap(it) }
        val opts = MarkerOptions().position(LatLng(position.latitude, position.longitude)).title(title).snippet(snippet)
        if (bitmap != null) opts.icon(IconFactory.getInstance(owner.appContext).fromBitmap(bitmap))
        if (native == null) native = map.addMarker(opts) else {
            native!!.position = LatLng(position.latitude, position.longitude)
            native!!.title = title
            native!!.snippet = snippet
            map.updateMarker(native!!)
        }
    }
    internal fun remove(map: MapLibreMap) { native?.let { map.removeAnnotation(it) }; native = null }
    private fun drawableToBitmap(d: Drawable): Bitmap {
        if (d is BitmapDrawable) return d.bitmap
        val b = Bitmap.createBitmap(d.intrinsicWidth.coerceAtLeast(1), d.intrinsicHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, b.width, b.height); d.draw(Canvas(b)); return b
    }
}
class Polyline : Overlay() {
    val outlinePaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var points: List<GeoPoint> = emptyList()
    private var native: org.maplibre.android.annotations.Polyline? = null
    fun setPoints(value: List<GeoPoint>) { points = value.toList(); owner?.refresh(this) }
    internal var owner: MapView? = null
    internal fun sync(map: MapLibreMap) {
        if (points.size < 2) return
        val opts = PolylineOptions().addAll(points.map { LatLng(it.latitude, it.longitude) })
            .color(outlinePaint.color).width(outlinePaint.strokeWidth.coerceAtLeast(1f))
        if (native == null) native = map.addPolyline(opts) else {
            native!!.points = points.map { LatLng(it.latitude, it.longitude) }
            native!!.color = outlinePaint.color
            native!!.width = outlinePaint.strokeWidth.coerceAtLeast(1f)
            map.updatePolyline(native!!)
        }
    }
    internal fun remove(map: MapLibreMap) { native?.let { map.removeAnnotation(it) }; native = null }
}

class OverlayList(private val owner: MapView) : AbstractMutableList<Overlay>() {
    private val items = mutableListOf<Overlay>()
    override val size get() = items.size
    override fun get(index: Int) = items[index]
    override fun add(index: Int, element: Overlay) { items.add(index, element); owner.overlayAdded(element) }
    override fun removeAt(index: Int): Overlay { val item = items.removeAt(index); owner.overlayRemoved(item); return item }
    override fun set(index: Int, element: Overlay): Overlay { val old = removeAt(index); add(index, element); return old }
}
class MapController(private val owner: MapView) {
    fun setZoom(zoom: Double) = owner.nativeMap?.let { it.animateCamera(CameraUpdateFactory.zoomTo(zoom)) }
    fun setCenter(point: GeoPoint) = owner.nativeMap?.let { it.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder().target(LatLng(point.latitude, point.longitude)).zoom(it.cameraPosition.zoom).build() }
    fun animateTo(point: GeoPoint) = owner.nativeMap?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(point.latitude, point.longitude)))
    fun animateTo(point: GeoPoint, bearing: Float) = owner.nativeMap?.let { map ->
        val current = map.cameraPosition
        val target = org.maplibre.android.camera.CameraPosition.Builder(current)
            .target(LatLng(point.latitude, point.longitude))
            .bearing(bearing.toDouble())
            .zoom(current.zoom.coerceAtLeast(16.5))
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(target), 900)
    }
}
class MapProjection(private val owner: MapView) {
    fun toPixels(point: GeoPoint, out: Point) {
        val p = owner.nativeMap?.projection?.toScreenLocation(LatLng(point.latitude, point.longitude))
        if (p != null) { out.x = p.x.toInt(); out.y = p.y.toInt() }
    }
}

class MapView(context: Context) : FrameLayout(context) {
    internal val appContext: Context = context.applicationContext
    internal var nativeMap: MapLibreMap? = null
    val controller = MapController(this)
    val overlays = OverlayList(this)
    val projection = MapProjection(this)
    val mapCenter: GeoPoint get() {
        val p = nativeMap?.cameraPosition?.target ?: LatLng(36.745, 34.535)
        return GeoPoint(p.latitude, p.longitude)
    }
    private val nativeView: NativeMapView
    private val drawLayer = ImageView(context)
    private var started = false
    private val attribution = TextView(context).apply {
        text = "© OpenStreetMap contributors · OpenFreeMap"
        textSize = 10f
        setTextColor(android.graphics.Color.WHITE)
        setBackgroundColor(0x88000000.toInt())
        setPadding(8, 4, 8, 4)
    }
    init {
        MapLibre.getInstance(context.applicationContext)
        nativeView = NativeMapView(context)
        addView(nativeView, LayoutParams(-1, -1))
        drawLayer.isClickable = false
        addView(drawLayer, LayoutParams(-1, -1))
        addView(attribution, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
        nativeView.onCreate(null)
        nativeView.getMapAsync { map ->
            nativeMap = map
            map.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")) {
                map.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder()
                    .target(LatLng(36.745, 34.535)).zoom(16.5).build()
                // Yolculuk dışında harita kuzey-yukarı sabit kalır; aktif yolculukta
                // MainActivity döndürme hareketini açar.
                map.uiSettings.isScrollGesturesEnabled = true
                map.uiSettings.isZoomGesturesEnabled = true
                map.uiSettings.isRotateGesturesEnabled = false
                map.uiSettings.isTiltGesturesEnabled = false
                overlays.forEach { syncOverlay(it) }
                map.setOnMarkerClickListener { clicked ->
                    overlays.filterIsInstance<Marker>().firstOrNull { it.matches(clicked) }?.performClick() ?: false
                }
                invalidate()
            }
        }
    }
    fun setRotateGesturesEnabled(enabled: Boolean) {
        nativeMap?.uiSettings?.isRotateGesturesEnabled = enabled
    }
    fun setMultiTouchControls(enabled: Boolean) {}
    fun setBuiltInZoomControls(enabled: Boolean) {}
    fun setTileSource(source: XYTileSource) { /* MapLibre style is configured once when the map is initialized. */ }
    fun setMapOrientation(bearing: Float) {
        nativeMap?.let { it.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder(it.cameraPosition).bearing(bearing.toDouble()).build() }
    }
    fun zoomToBoundingBox(box: BoundingBox, animated: Boolean, padding: Int) {
        val bounds = LatLngBounds.from(box.north, box.east, box.south, box.west)
        nativeMap?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, padding))
    }
    fun onResume() { if (!started) { nativeView.onStart(); started = true }; nativeView.onResume() }
    fun onPause() { nativeView.onPause() }
    fun onDetach() { if (started) nativeView.onStop(); nativeView.onDestroy(); started = false }
    internal fun overlayAdded(o: Overlay) { if (o is CopyrightOverlay) attribution.text = o.notice; if (o is MapEventsOverlay) nativeMap?.let(o::attach); syncOverlay(o); invalidate() }
    internal fun overlayRemoved(o: Overlay) { nativeMap?.let { m -> when(o) { is Marker -> o.remove(m); is Polyline -> o.remove(m) } }; invalidate() }
    internal fun refresh(o: Overlay) { syncOverlay(o) }
    private fun syncOverlay(o: Overlay) { val m = nativeMap ?: return; when(o) { is Marker -> o.sync(m); is Polyline -> { o.owner = this; o.sync(m) }; is MapEventsOverlay -> o.attach(m) } }
    override fun invalidate() {
        super.invalidate()
        if (width <= 0 || height <= 0 || overlays.isEmpty()) return
        try {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            overlays.forEach { if (it !is Marker && it !is Polyline && it !is MapEventsOverlay && it !is CopyrightOverlay && it !is MyLocationNewOverlay) it.draw(canvas, this, false) }
            drawLayer.setImageBitmap(bitmap)
        } catch (_: Exception) {}
    }
}
class MyLocationNewOverlay(provider: GpsMyLocationProvider, private val map: MapView) : Overlay() {
    var myLocation: GeoPoint? = null
        private set
    private var marker: Marker? = null
    private var arrow: Bitmap? = null
    private var personIcon: Bitmap? = null
    private var lastLocation: Location? = null
    private var lastBearing = 0f
    private var listener: LocationListener? = null
    private val retryHandler = Handler(Looper.getMainLooper())
    private var retryRunnable: Runnable? = null

    fun setDirectionArrow(normal: Bitmap, bearing: Bitmap) { arrow = normal }
    fun setPersonIcon(bitmap: Bitmap) {
        personIcon = bitmap
        lastLocation?.let { updateLocationMarker(it) }
    }
    fun enableFollowLocation() { myLocation?.let { map.controller.animateTo(it) } }

    private fun updateLocationMarker(location: Location) {
        val previous = lastLocation
        val moved = previous != null && previous.distanceTo(location) >= 2f
        if (location.hasBearing() && location.speed >= 0.8f) {
            lastBearing = location.bearing
        } else if (moved && previous != null) {
            lastBearing = previous.bearingTo(location)
        }
        lastLocation = Location(location)
        myLocation = GeoPoint(location.latitude, location.longitude)
        val person = personIcon
        val source = person ?: arrow ?: return
        val rotated = if (person != null) source else {
            val matrix = android.graphics.Matrix().apply { postRotate(lastBearing) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }
        marker?.let { map.overlays.remove(it) }
        marker = Marker(map).apply {
            title = "Mevcut konum ve yön"
            position = myLocation!!
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = BitmapDrawable(map.resources, rotated)
        }
        map.overlays.add(marker!!)
        map.invalidate()
    }

    fun enableMyLocation(): Boolean {
        if (listener != null) return true
        val lm = providerContextLocationManager() ?: return false
        return try {
            val l = object : LocationListener {
                override fun onProviderDisabled(provider: String) {
                    scheduleLocationRetry(8_000L)
                }
                override fun onProviderEnabled(provider: String) {
                    scheduleLocationRetry(1_500L)
                }
                override fun onLocationChanged(location: Location) {
                    val now = System.currentTimeMillis()
                    if (location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0) return
                    if (location.hasAccuracy() && location.accuracy > 100f) return
                    if (location.time > 0L && now - location.time > 30_000L) return
                    updateLocationMarker(location)
                }
            }
            listener = l
            var registered = false
            try {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 3f, l)
                    registered = true
                }
            } catch (_: Exception) { }
            try {
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4_000L, 8f, l)
                    registered = true
                }
            } catch (_: Exception) { }
            if (!registered) {
                listener = null
                scheduleLocationRetry(10_000L)
                false
            } else {
                retryRunnable?.let { retryHandler.removeCallbacks(it) }
                retryRunnable = null
                true
            }
        } catch (_: Exception) {
            listener = null
            scheduleLocationRetry(10_000L)
            false
        }
    }

    private fun scheduleLocationRetry(delayMillis: Long) {
        retryRunnable?.let { retryHandler.removeCallbacks(it) }
        val retry = Runnable {
            retryRunnable = null
            disableMyLocation()
            enableMyLocation()
        }
        retryRunnable = retry
        retryHandler.postDelayed(retry, delayMillis)
    }

    fun disableMyLocation() {
        retryRunnable?.let { retryHandler.removeCallbacks(it) }
        retryRunnable = null
        try { listener?.let { providerContextLocationManager()?.removeUpdates(it) } } catch (_: Exception) { }
        listener = null
    }

    private fun providerContextLocationManager(): LocationManager? =
        try { map.appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager } catch (_: Exception) { null }
}
