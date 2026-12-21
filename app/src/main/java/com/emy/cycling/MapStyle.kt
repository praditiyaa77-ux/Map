package com.emy.cycling

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay

/** Citra satelit Esri (urutan alamat z/y/x). */
private fun esri(name: String, service: String) = object : OnlineTileSourceBase(
    name, 0, 19, 256, "", arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/$service/MapServer/tile/"),
    "© Esri, Maxar, Earthstar Geographics"
) {
    override fun getTileURLString(i: Long) =
        baseUrl + MapTileIndex.getZoom(i) + "/" + MapTileIndex.getY(i) + "/" + MapTileIndex.getX(i)
}

/** Mode satelit "hybrid": citra + lapisan nama jalan dan tempat. */
class SatelliteMode(private val ctx: Context, private val map: MapView) {
    private var labels: List<TilesOverlay> = emptyList()

    fun apply(on: Boolean) {
        map.setTileSource(if (on) esri("EsriImagery", "World_Imagery") else TileSourceFactory.MAPNIK)
        map.overlays.removeAll(labels)
        labels = if (!on) emptyList() else listOf(
            "EsriRoads" to "Reference/World_Transportation",
            "EsriPlaces" to "Reference/World_Boundaries_and_Places"
        ).map { (name, service) ->
            TilesOverlay(MapTileProviderBasic(ctx.applicationContext, esri(name, service)), ctx).apply {
                loadingBackgroundColor = Color.TRANSPARENT
                loadingLineColor = Color.TRANSPARENT
            }
        }
        labels.forEachIndexed { i, o -> map.overlays.add(i, o) }
        map.invalidate()
    }
}

/** Garis rute halus: ujung membulat, tepi putih, sudut dilunakkan (hanya tampilan). */
class RouteLine(map: MapView, color: Int) {
    private val density = map.context.resources.displayMetrics.density
    private val edge = make(map, Color.WHITE, 8f)
    private val core = make(map, color, 5f)

    private fun make(map: MapView, c: Int, width: Float) = Polyline(map).apply {
        outlinePaint.color = c
        outlinePaint.strokeWidth = width * density
        outlinePaint.strokeCap = Paint.Cap.ROUND
        outlinePaint.strokeJoin = Paint.Join.ROUND
        outlinePaint.isAntiAlias = true
        setOnClickListener { _, _, _ -> false }
    }

    fun addTo(map: MapView) { map.overlays.add(edge); map.overlays.add(core) }

    fun set(points: List<GeoPoint>) {
        var p = points
        repeat(if (points.size > 3000) 1 else 2) { p = chaikin(p) }
        edge.setPoints(p)
        core.setPoints(p)
    }

    private fun chaikin(p: List<GeoPoint>): List<GeoPoint> {
        if (p.size < 3) return p
        fun mix(a: GeoPoint, b: GeoPoint, t: Double) =
            GeoPoint(a.latitude + (b.latitude - a.latitude) * t, a.longitude + (b.longitude - a.longitude) * t)
        val out = ArrayList<GeoPoint>(p.size * 2)
        out.add(p.first())
        for (i in 0 until p.size - 1) {
            out.add(mix(p[i], p[i + 1], 0.25))
            out.add(mix(p[i], p[i + 1], 0.75))
        }
        out.add(p.last())
        return out
    }
}
