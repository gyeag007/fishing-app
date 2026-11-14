package com.fishingapp.android.ui

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fishingapp.android.data.StationCard
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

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
    val cardById = remember(cards) { cards.associateBy { it.snapshot.station.id } }
    val currentCards by rememberUpdatedState(cardById)
    var updateSource by remember { mutableStateOf<((List<StationCard>) -> Unit)?>(null) }
    val mapView = remember(context) { MapView(context) }

    DisposableEffect(lifecycleOwner, mapView) {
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
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { _ ->
                mapView.onCreate(Bundle())
                mapView.getMapAsync { map ->
                    map.setCameraPosition(
                        CameraPosition.Builder()
                            .target(if (cards.any { it.snapshot.station.state.code == "56" }) LatLng(43.0, -107.5) else LatLng(39.0, -105.6))
                            .zoom(5.6)
                            .build(),
                    )
                    map.setStyle(styleUrl) { style ->
                        val source = GeoJsonSource(
                            "fishingapp-stations",
                            FeatureCollection.fromFeatures(stationFeatures(cards)),
                        )
                        style.addSource(source)
                        style.addLayer(
                            CircleLayer("fishingapp-station-markers", "fishingapp-stations").withProperties(
                                circleRadius(6f),
                                circleColor("#155B4A"),
                                circleStrokeColor("#FFFFFF"),
                                circleStrokeWidth(2f),
                            ),
                        )
                        updateSource = { current ->
                            source.setGeoJson(FeatureCollection.fromFeatures(stationFeatures(current)))
                        }
                    }
                    map.addOnMapClickListener { coordinate ->
                        val screenPoint = map.projection.toScreenLocation(coordinate)
                        val station = map.queryRenderedFeatures(screenPoint, "fishingapp-station-markers")
                            .firstOrNull()
                            ?.getStringProperty("stationId")
                            ?.let(currentCards::get)
                        if (station != null) onStationPreview(station)
                        station != null
                    }
                }
                mapView
            },
            update = { updateSource?.invoke(cards) },
        )
        Surface(
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        ) {
            Button(onClick = onMapUnavailable) { Text("List view") }
        }
    }
}

private fun stationFeatures(cards: List<StationCard>): List<Feature> = cards.map { card ->
    Feature.fromGeometry(
        Point.fromLngLat(card.snapshot.station.longitude, card.snapshot.station.latitude),
    ).apply {
        addStringProperty("stationId", card.snapshot.station.id)
        addStringProperty("stationName", card.snapshot.station.name)
    }
}
