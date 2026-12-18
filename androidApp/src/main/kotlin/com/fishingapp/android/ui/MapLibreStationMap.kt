package com.fishingapp.android.ui

import android.graphics.RectF
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fishingapp.android.data.StationCard
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

// The National Map serves 256px Web Mercator tiles in zoom/row/column order.
internal const val TOPO_STYLE = """
{
  "version": 8,
  "sources": {
    "topo": {
      "type": "raster",
      "tiles": ["https://basemap.nationalmap.gov/arcgis/rest/services/USGSTopo/MapServer/tile/{z}/{y}/{x}"],
      "tileSize": 256, "minzoom": 0, "maxzoom": 16,
      "attribution": "USGS The National Map"
    }
  },
  "layers": [
    {"id":"paper","type":"background","paint":{"background-color":"#e3eee9"}},
    {"id":"terrain","type":"raster","source":"topo","paint":{"raster-fade-duration":150}}
  ]
}
"""

private const val DWR_LAYER = "dwr-gauges"
private const val USGS_LAYER = "usgs-gauges"

private fun MapLibreMap.fitGauges(cards: Collection<StationCard>, inset: Int) {
    val points = cards.map { it.snapshot.station }.map { LatLng(it.latitude, it.longitude) }
    if (points.isEmpty()) return
    if (points.size == 1) { moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 13.5)); return }
    val bounds = LatLngBounds.Builder().includes(points).build()
    if (bounds.latitudeSpan < 0.008 && bounds.longitudeSpan < 0.008) {
        moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 13.5))
    } else {
        moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, inset))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapLibreStationMap(
    cards: List<StationCard>,
    styleUrl: String,
    modifier: Modifier = Modifier,
    onStationPreview: (StationCard) -> Unit,
    onMapUnavailable: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentCards by rememberUpdatedState(cards.associateBy { it.snapshot.station.id })
    val preview by rememberUpdatedState(onStationPreview)
    val density = context.resources.displayMetrics.density
    val mapView = remember(context) { MapView(context).apply { onCreate(Bundle()) } }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var ready by remember { mutableStateOf(false) }
    var nearby by remember { mutableStateOf(emptyList<StationCard>()) }
    val ids = cards.map { it.snapshot.station.id }.sorted()
    val inset = (32 * density).toInt()
    DisposableEffect(lifecycleOwner, mapView) {
        var disposed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.getMapAsync { controller ->
            if (disposed) return@getMapAsync
            map = controller
            controller.setMaxZoomPreference(18.0)
            val builder = if (styleUrl.isBlank()) Style.Builder().fromJson(TOPO_STYLE)
                else Style.Builder().fromUri(styleUrl)
            controller.setStyle(builder) { style ->
                if (!disposed) {
                    for ((id, color) in listOf(USGS_LAYER to "#0054A6", DWR_LAYER to "#B23712")) {
                        style.addSource(GeoJsonSource(id))
                        style.addLayer(CircleLayer(id, id).withProperties(
                            circleRadius(5.5f), circleColor(color),
                            circleStrokeColor("#FFFFFF"), circleStrokeWidth(1.8f),
                        ))
                    }
                    ready = true
                }
            }
            controller.addOnMapClickListener { coordinate ->
                val p = controller.projection.toScreenLocation(coordinate)
                val r = density * 16f
                val hits = controller.queryRenderedFeatures(
                    RectF(p.x - r, p.y - r, p.x + r, p.y + r), DWR_LAYER, USGS_LAYER,
                ).mapNotNull { currentCards[it.getStringProperty("stationId")] }
                    .distinctBy { it.snapshot.station.id }
                if (hits.size == 1) preview(hits.first())
                if (hits.size > 1) nearby = hits
                hits.isNotEmpty()
            }
        }
        onDispose {
            disposed = true
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(ready, ids) {
        val controller = map ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        for (id in listOf(DWR_LAYER, USGS_LAYER)) {
            val features = cards.map { it.snapshot.station }
                .filter { it.id.startsWith("DWR-") == (id == DWR_LAYER) }
                .map { station ->
                    Feature.fromGeometry(Point.fromLngLat(station.longitude, station.latitude)).apply {
                        addStringProperty("stationId", station.id)
                    }
                }
            controller.style?.getSourceAs<GeoJsonSource>(id)?.setGeoJson(FeatureCollection.fromFeatures(features))
        }
        while (mapView.width == 0 || mapView.height == 0) withFrameNanos { }
        controller.fitGauges(cards, inset.coerceAtMost(minOf(mapView.width, mapView.height) / 5))
    }
    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            shape = RoundedCornerShape(12.dp), color = androidx.compose.ui.graphics.Color.White, shadowElevation = 2.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp)) {
                Text("● USGS", color = androidx.compose.ui.graphics.Color(0xFF0054A6), style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(end = 8.dp))
                if (cards.any { it.snapshot.station.id.startsWith("DWR-") }) {
                    Text("● DWR", color = androidx.compose.ui.graphics.Color(0xFFB23712), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = onMapUnavailable) { Text("Overview", color = androidx.compose.ui.graphics.Color(0xFF24534C)) }
            }
        }
        Surface(Modifier.align(Alignment.CenterEnd).padding(8.dp),
            shape = RoundedCornerShape(14.dp), tonalElevation = 4.dp, shadowElevation = 2.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = { map?.animateCamera(CameraUpdateFactory.zoomIn()) }) { Text("+", style = MaterialTheme.typography.titleLarge) }
                IconButton(onClick = { map?.animateCamera(CameraUpdateFactory.zoomOut()) }) { Text("−", style = MaterialTheme.typography.titleLarge) }
                IconButton(onClick = { map?.fitGauges(cards, inset) }) { Text("Fit") }
            }
        }
        if (styleUrl.isBlank()) {
            Surface(Modifier.align(Alignment.BottomEnd).padding(6.dp), shape = RoundedCornerShape(6.dp)) {
                Text("USGS · The National Map", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(4.dp))
            }
        }
    }

    if (nearby.isNotEmpty()) {
        ModalBottomSheet(onDismissRequest = { nearby = emptyList() }) {
            Text("Gauges at this location", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 390.dp)) {
                items(nearby, key = { it.snapshot.station.id }) { card ->
                    val site = card.snapshot.station
                    TextButton(onClick = {
                        nearby = emptyList()
                        preview(card)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(site.name + " · " + site.id, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                    }
                }
            }
        }
    }
}
