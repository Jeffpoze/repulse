package app.repulse.mobile.ui

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.repulse.core.activity.RouteStats
import app.repulse.core.activity.routeGpx
import app.repulse.core.activity.routeStats
import app.repulse.core.model.RoutePoint
import app.repulse.core.model.WorkoutSession
import app.repulse.core.model.formatDuration
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import java.io.File
import kotlin.math.cos

/**
 * The route as a line, scaled to fit, with a dot at the start and at the latest point. Needs no
 * map or network, so it's what the live screen shows while you move.
 */
@Composable
internal fun TrailCanvas(segments: List<List<RoutePoint>>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val all = segments.flatten()
    if (all.size < 2) return
    Canvas(modifier.semantics { contentDescription = "Route trail" }) {
        val lat0 = Math.toRadians(all.sumOf { it.latitude } / all.size)
        // Equirectangular projection: fine at walking scale, keeps the shape true.
        fun x(p: RoutePoint) = p.longitude * cos(lat0)
        fun y(p: RoutePoint) = -p.latitude
        val minX = all.minOf(::x); val maxX = all.maxOf(::x)
        val minY = all.minOf(::y); val maxY = all.maxOf(::y)
        val pad = 14.dp.toPx()
        val scale = minOf((size.width - pad * 2) / (maxX - minX).coerceAtLeast(1e-9), (size.height - pad * 2) / (maxY - minY).coerceAtLeast(1e-9))
        val offX = (size.width - (maxX - minX) * scale) / 2
        val offY = (size.height - (maxY - minY) * scale) / 2
        fun at(p: RoutePoint) = Offset(((x(p) - minX) * scale + offX).toFloat(), ((y(p) - minY) * scale + offY).toFloat())
        for (segment in segments.filter { it.size >= 2 }) {
            val path = Path()
            segment.forEachIndexed { i, p -> val o = at(p); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
            drawPath(path, scheme.primary, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawCircle(scheme.onSurface, 6.dp.toPx(), at(all.first()))
        drawCircle(scheme.primary, 7.dp.toPx(), at(all.last()))
        drawCircle(scheme.surface, 3.dp.toPx(), at(all.last()))
    }
}

/**
 * Live map for an outdoor workout, under the dashboard's numbers: your trail, your position, the
 * route you're following (if any) with progress and off-route warnings, and OpenStreetMap trails.
 */
@Composable
internal fun LiveTrail(s: WorkoutSession) {
    val c = LocalContainer.current
    val points by remember(s.id) { c.routes.observe(s.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val following by c.routeLibrary.following.collectAsStateWithLifecycle()
    val follow by c.routeLibrary.follow.collectAsStateWithLifecycle()
    val trails by c.routeLibrary.trails.collectAsStateWithLifecycle()
    val cap = app.repulse.core.activity.OutdoorActivity.of(s)?.maxMetersPerSecond ?: Double.MAX_VALUE
    val stats = remember(points) { routeStats(points, cap) }
    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(following?.name ?: "Route", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            stats.elevationGainM?.let { Text("↑ ${it.toInt()} m  ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            TrailsToggle(trails) { c.routeLibrary.setTrails(it) }
        }
        follow?.let { FollowBanner(it) }
        if (points.size < 2 && following == null) Hint("Your trail draws on the map once GPS has a few points.")
        RouteMap(
            segments = stats.segments, planned = following, live = true, trails = trails,
            modifier = Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(18.dp)),
        )
        MapCredit(trails)
    }
}

/** "On route · 1.4 km to go" or "Off route · 70 m away", while following a saved route. */
@Composable
internal fun FollowBanner(f: app.repulse.core.activity.FollowState) {
    val scheme = MaterialTheme.colorScheme
    val (text, bg, fg) = when {
        f.finished -> Triple("Route complete! 🎉", scheme.primaryContainer, scheme.onPrimaryContainer)
        f.offRoute -> Triple("Off route · ${f.distanceFromRouteM.toInt()} m away", scheme.errorContainer, scheme.onErrorContainer)
        else -> Triple("On route · ${"%.2f".format(f.remainingM / 1000)} km to go · ${f.percent}%", scheme.secondaryContainer, scheme.onSecondaryContainer)
    }
    Text(
        text, color = fg, style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
internal fun TrailsToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    androidx.compose.material3.FilterChip(selected = on, onClick = { onChange(!on) }, label = { Text("Trails") })
}

@Composable
internal fun MapCredit(trails: Boolean) {
    Text(
        if (trails) app.repulse.core.activity.SavedRoutes.TRAIL_ATTRIBUTION else "Map © OpenStreetMap contributors",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Finished outdoor workout: the route on OpenStreetMap, distance, climb, splits and GPX export. */
@Composable
internal fun RouteCard(s: WorkoutSession) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val points by remember(s.id) { c.routes.observe(s.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    if (points.size < 2) return
    val cap = app.repulse.core.activity.OutdoorActivity.of(s)?.maxMetersPerSecond ?: Double.MAX_VALUE
    val stats = remember(points) { routeStats(points, cap) }
    Panel {
        val trails by c.routeLibrary.trails.collectAsStateWithLifecycle()
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Eyebrow("Route", accent = true)
            Spacer(Modifier.weight(1f))
            TrailsToggle(trails) { c.routeLibrary.setTrails(it) }
        }
        RouteMap(stats.segments, planned = null, live = false, trails = trails, modifier = Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(18.dp)))
        MapCredit(trails)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Distance is in the workout's summary; this is the route's own moving time and pace.
            StatTile(formatDuration(stats.movingSeconds), null, "Moving time", Modifier.weight(1f))
            StatTile(if (stats.meters >= 10) formatDuration((stats.movingSeconds * 1000 / stats.meters).toLong()) else "—", "/km", "Moving pace", Modifier.weight(1f))
            StatTile(stats.elevationGainM?.toInt()?.toString() ?: "—", "m", "Climb", Modifier.weight(1f))
        }
        if (stats.splits.isNotEmpty()) {
            Text("Splits", style = MaterialTheme.typography.titleSmall)
            for (split in stats.splits) {
                Row(Modifier.fillMaxWidth()) {
                    Text(if (split.partial) "%.2f km".format(split.meters / 1000) else "km ${split.index}", modifier = Modifier.weight(1f))
                    Text("${formatDuration(split.secondsPerKm)} /km", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        RouteBestsForWorkout(s)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SaveRouteButton(s)
            OutlinedButton(onClick = { shareGpx(context, s.title, s.startedAt.toEpochMilli(), points) }) { Text("Export GPX") }
        }
    }
}

/** Marked hiking and walking routes from OpenStreetMap, drawn over the base map. */
private val TRAIL_TILES = object : org.osmdroid.tileprovider.tilesource.XYTileSource(
    "WaymarkedHiking", 1, 18, 256, ".png", arrayOf("https://tile.waymarkedtrails.org/hiking/"),
) {}

/**
 * A route over OpenStreetMap tiles (dark themed): your trail ([segments]), a saved route you're
 * following ([planned], drawn white underneath), and OSM trails when [trails] is on. While [live],
 * the map follows your position until you drag it; double-tap the dot button to recenter.
 * Otherwise it fits the whole route. Drag and pinch to explore.
 */
@Composable
internal fun RouteMap(
    segments: List<List<RoutePoint>>,
    planned: app.repulse.core.activity.SavedRoute?,
    live: Boolean,
    trails: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val line = MaterialTheme.colorScheme.primary.toArgb()
    val dark = MaterialTheme.colorScheme.background.let { it.red + it.green + it.blue < 1.5f }
    val map = remember { configureOsm(context); MapView(context) }
    // What to frame: the route's bounds (re-fitted when the size changes, until the user drags),
    // or, while live, your latest position.
    val fit = remember { arrayOfNulls<BoundingBox>(1) }
    val followMe = remember { booleanArrayOf(true) }
    var recenterTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, map) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); map.onDetach() }
    }
    androidx.compose.foundation.layout.Box(modifier) {
        AndroidView(
            factory = {
                map.apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
                    if (dark) overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS)
                    // Keep drags on the map instead of scrolling the page; a drag stops auto-follow.
                    @Suppress("ClickableViewAccessibility")
                    setOnTouchListener { v, e ->
                        v.parent?.requestDisallowInterceptTouchEvent(e.action != MotionEvent.ACTION_UP && e.action != MotionEvent.ACTION_CANCEL)
                        if (e.action == MotionEvent.ACTION_MOVE) { fit[0] = null; followMe[0] = false }
                        false
                    }
                    addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob ->
                        val box = fit[0]
                        if (box != null && r - l > 0 && b - t > 0 && (r - l != or - ol || b - t != ob - ot)) {
                            v.post { (v as MapView).zoomToBoundingBox(box, false, 48) }
                        }
                    }
                }
            },
            update = { view ->
                recenterTick.let { if (it > 0) followMe[0] = true }
                view.overlays.removeAll { it is Polyline || it is TilesOverlay || it is org.osmdroid.views.overlay.Marker }
                if (trails) {
                    val provider = org.osmdroid.tileprovider.MapTileProviderBasic(view.context, TRAIL_TILES)
                    view.overlays += TilesOverlay(provider, view.context).apply { loadingBackgroundColor = android.graphics.Color.TRANSPARENT; loadingLineColor = android.graphics.Color.TRANSPARENT }
                }
                planned?.points?.takeIf { it.size >= 2 }?.let { pts ->
                    val geo = pts.map { GeoPoint(it.latitude, it.longitude) }
                    view.overlays += Polyline(view).apply { setPoints(geo); outlinePaint.color = android.graphics.Color.argb(170, 0, 0, 0); outlinePaint.strokeWidth = 16f; outlinePaint.strokeCap = Paint.Cap.ROUND }
                    view.overlays += Polyline(view).apply { setPoints(geo); outlinePaint.color = android.graphics.Color.WHITE; outlinePaint.strokeWidth = 9f; outlinePaint.strokeCap = Paint.Cap.ROUND }
                }
                for (segment in segments.filter { it.size >= 2 }) {
                    view.overlays += Polyline(view).apply {
                        setPoints(segment.map { GeoPoint(it.latitude, it.longitude) })
                        outlinePaint.color = line
                        outlinePaint.strokeWidth = 10f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                    }
                }
                val last = segments.lastOrNull()?.lastOrNull()
                if (live && last != null) {
                    view.overlays += org.osmdroid.views.overlay.Marker(view).apply {
                        position = GeoPoint(last.latitude, last.longitude)
                        setAnchor(org.osmdroid.views.overlay.Marker.ANCHOR_CENTER, org.osmdroid.views.overlay.Marker.ANCHOR_CENTER)
                        icon = positionDot(view.context, line)
                        setInfoWindow(null)
                    }
                }
                if (live && last != null) {
                    fit[0] = null
                    if (followMe[0]) view.post {
                        if (view.zoomLevelDouble < 15.5) view.controller.setZoom(17.0)
                        view.controller.animateTo(GeoPoint(last.latitude, last.longitude))
                    }
                } else {
                    val all = segments.flatten().map { GeoPoint(it.latitude, it.longitude) } + planned?.points.orEmpty().map { GeoPoint(it.latitude, it.longitude) }
                    if (all.size >= 2 && (!live || followMe[0])) {
                        val box = BoundingBox.fromGeoPointsSafe(all)
                        fit[0] = box
                        if (view.width > 0 && view.height > 0) view.post { view.zoomToBoundingBox(box, false, 48) }
                    }
                }
                view.invalidate()
            },
            modifier = Modifier.matchParentSize(),
        )
        if (live) androidx.compose.material3.SmallFloatingActionButton(
            onClick = { recenterTick++ },
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(10.dp).semantics { contentDescription = "Recenter on me" },
        ) { GlyphIcon(Glyph.CHEVRON_UP, MaterialTheme.colorScheme.primary, 20.dp) }
    }
}

/** A filled dot with a white ring for "you are here". */
private fun positionDot(context: Context, color: Int): android.graphics.drawable.Drawable {
    val size = (22 * context.resources.displayMetrics.density).toInt()
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = android.graphics.Color.WHITE
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, p)
    p.color = color
    canvas.drawCircle(size / 2f, size / 2f, size / 2f - size / 6f, p)
    return android.graphics.drawable.BitmapDrawable(context.resources, bmp)
}

/**
 * OpenStreetMap's tile servers ask for an identifying user agent and a local cache. Tiles are
 * cached in the app's cache folder, which Android can clear.
 */
private fun configureOsm(context: Context) {
    val config = Configuration.getInstance()
    if (config.userAgentValue == context.packageName) return
    config.userAgentValue = context.packageName
    config.osmdroidBasePath = File(context.cacheDir, "osmdroid")
    config.osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
}

private fun shareGpx(context: Context, title: String, startedMs: Long, points: List<RoutePoint>) {
    val dir = File(context.cacheDir, "gpx").apply { mkdirs() }
    val file = File(dir, "repulse-$startedMs.gpx")
    file.writeText(routeGpx(title, points))
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("application/gpx+xml")
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Export route"))
}

