package com.roadguard.gps.ui.components

import android.os.Bundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.roadguard.core.GeoPoint
import com.roadguard.gps.R
import com.roadguard.gps.ui.theme.RoadGuardTheme
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource

private const val MADRID_DEFAULT_LAT = 40.4168
private const val MADRID_DEFAULT_LON = -3.7038
private const val ONLINE_VECTOR_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val ROUTE_SOURCE_ID = "roadguard-route-source"
private const val ROUTE_CASING_LAYER_ID = "roadguard-route-casing"
private const val ROUTE_LAYER_ID = "roadguard-route-line"
private const val DESTINATION_SOURCE_ID = "roadguard-destination-source"
private const val DESTINATION_LAYER_ID = "roadguard-destination-layer"
private const val POSITION_SOURCE_ID = "roadguard-position-source"
private const val POSITION_LAYER_ID = "roadguard-position-layer"

@Composable
fun RoadGuardMapView(
    darkMode: Boolean,
    isOnline: Boolean,
    targetLat: Double? = null,
    targetLon: Double? = null,
    routePolyline: List<GeoPoint> = emptyList(),
    bearingDegrees: Double? = null,
    speedKmh: Int = 0,
    onRecenterClicked: (() -> Unit)? = null,
    showOverlays: Boolean = true,
    recenterKey: Int = 0,
    fitRouteKey: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = RoadGuardTheme.palette

    // Inicialización obligatoria de MapLibre antes de instanciar MapView (SDK 13.8.0)
    remember(context) {
        MapLibre.getInstance(context.applicationContext)
    }

    val mapView = remember(context) {
        MapView(context).apply {
            onCreate(Bundle())
        }
    }

    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var appliedStyleKey by remember { mutableStateOf<String?>(null) }
    val latestDarkMode by rememberUpdatedState(darkMode)
    val routeGeoJson = remember(routePolyline) { buildRouteGeoJson(routePolyline) }
    val latestRouteGeoJson by rememberUpdatedState(routeGeoJson)
    val destinationGeoJson = remember(routePolyline) {
        routePolyline.lastOrNull()?.let { buildPointGeoJson(it.lat, it.lon) }
            ?: "{\"type\":\"FeatureCollection\",\"features\":[]}"
    }
    val latestDestinationGeoJson by rememberUpdatedState(destinationGeoJson)

    val focusLat = targetLat ?: MADRID_DEFAULT_LAT
    val focusLon = targetLon ?: MADRID_DEFAULT_LON
    var followVehicle by remember { mutableStateOf(true) }
    val zoomBucket = when {
        speedKmh >= 90 -> 3
        speedKmh >= 50 -> 2
        speedKmh >= 20 -> 1
        else -> 0
    }
    val navigationZoom = when (zoomBucket) {
        3 -> 13.8
        2 -> 14.6
        1 -> 15.4
        else -> 16.0
    }

    DisposableEffect(lifecycleOwner, mapView) {
        var destroyed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> if (!destroyed) {
                    destroyed = true
                    mapView.onDestroy()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!destroyed) {
                destroyed = true
                mapView.onDestroy()
            }
        }
    }

    // Recarga controlada de estilo diurno/nocturno y respaldo offline
    val desiredStyleKey = "${darkMode}_${isOnline}"
    LaunchedEffect(mapInstance, desiredStyleKey) {
        val map = mapInstance ?: return@LaunchedEffect
        if (appliedStyleKey == desiredStyleKey) return@LaunchedEffect
        appliedStyleKey = desiredStyleKey
        applyRoadGuardStyle(map = map, darkMode = darkMode, isOnline = isOnline) { style ->
            applyRouteLine(style, latestRouteGeoJson)
            applyDestinationMarker(style, latestDestinationGeoJson)
            applyPositionMarker(style, focusLat, focusLon)
        }
    }

    // Mantiene la ruta dibujada cuando cambia la selección, sin recargar el estilo.
    LaunchedEffect(mapInstance, routeGeoJson, destinationGeoJson) {
        val map = mapInstance ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        applyRouteLine(style, routeGeoJson)
        applyDestinationMarker(style, destinationGeoJson)
    }

    // Punto de posición del vehículo sobre el mapa.
    LaunchedEffect(mapInstance, focusLat, focusLon) {
        val map = mapInstance ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        applyPositionMarker(style, focusLat, focusLon)
    }

    // Seguimiento de cámara cuando cambia la posición objetivo.
    // El zoom se adapta a la velocidad, como en un navegador de conducción.
    LaunchedEffect(mapInstance, focusLat, focusLon, bearingDegrees, zoomBucket, followVehicle) {
        if (!followVehicle) return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        val position = CameraPosition.Builder()
            .target(LatLng(focusLat, focusLon))
            .zoom(navigationZoom)
            .bearing(bearingDegrees ?: 0.0)
            .tilt(if (bearingDegrees != null) 35.0 else 0.0)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(position), 450)
    }

    // Recentrado manual solicitado desde la pantalla de navegación.
    LaunchedEffect(recenterKey) {
        if (recenterKey <= 0) return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        followVehicle = true
        val position = CameraPosition.Builder()
            .target(LatLng(focusLat, focusLon))
            .zoom(navigationZoom)
            .bearing(bearingDegrees ?: 0.0)
            .tilt(if (bearingDegrees != null) 35.0 else 0.0)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(position), 350)
    }

    // Al cambiar de ruta, vuelve a seguir el vehículo aunque se estuviera en vista completa.
    LaunchedEffect(routePolyline) {
        if (routePolyline.size >= 2) followVehicle = true
    }

    // Vista completa de la ruta; pausa el seguimiento hasta pulsar recentrar.
    LaunchedEffect(fitRouteKey) {
        if (fitRouteKey <= 0 || routePolyline.size < 2) return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        val builder = LatLngBounds.Builder()
        routePolyline.forEach { point -> builder.include(LatLng(point.lat, point.lon)) }
        followVehicle = false
        map.animateCamera(
            CameraUpdateFactory.newLatLngBounds(builder.build(), 80),
            600
        )
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.apply {
                    addOnDidFailLoadingMapListener(
                        MapView.OnDidFailLoadingMapListener { _ ->
                            // Degradación segura al estilo local sin conexión si falla la red
                            mapInstance?.setStyle(
                                Style.Builder().fromJson(buildFallbackStyleJson(latestDarkMode))
                            ) { style ->
                                applyRouteLine(style, latestRouteGeoJson)
                                applyDestinationMarker(style, latestDestinationGeoJson)
                                applyPositionMarker(style, focusLat, focusLon)
                            }
                        }
                    )
                    getMapAsync { map ->
                        mapInstance = map
                        map.uiSettings.apply {
                            isCompassEnabled = true
                            isRotateGesturesEnabled = true
                            isTiltGesturesEnabled = true
                            isAttributionEnabled = false
                            isLogoEnabled = false
                        }
                        val initialCamera = CameraPosition.Builder()
                            .target(LatLng(focusLat, focusLon))
                            .zoom(15.0)
                            .build()
                        map.moveCamera(CameraUpdateFactory.newCameraPosition(initialCamera))
                        applyRoadGuardStyle(map = map, darkMode = darkMode, isOnline = isOnline) { style ->
                            applyRouteLine(style, latestRouteGeoJson)
                            applyDestinationMarker(style, latestDestinationGeoJson)
                            applyPositionMarker(style, focusLat, focusLon)
                        }
                        appliedStyleKey = desiredStyleKey
                    }
                }
            }
        )

        if (showOverlays) {
            // Atribución obligatoria de OpenStreetMap visible y legible
            Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp),
            shape = RoundedCornerShape(8.dp),
            color = palette.surface1.copy(alpha = 0.90f),
            border = BorderStroke(1.dp, palette.border)
        ) {
            Text(
                text = stringResource(R.string.map_osm_attribution),
                style = RoadGuardTheme.typography.caption,
                color = palette.textSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }

        // Botón táctil de recentrado >= 56dp (estándar ergonomía en conducción)
        val recenterDesc = stringResource(R.string.map_recenter)
        Surface(
            onClick = {
                mapInstance?.let { map ->
                    followVehicle = true
                    val cam = CameraPosition.Builder()
                        .target(LatLng(focusLat, focusLon))
                        .zoom(navigationZoom)
                        .bearing(bearingDegrees ?: 0.0)
                        .tilt(if (bearingDegrees != null) 35.0 else 0.0)
                        .build()
                    map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 350)
                }
                onRecenterClicked?.invoke()
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .sizeIn(minWidth = 56.dp, minHeight = 56.dp)
                .semantics { contentDescription = recenterDesc },
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(1.5.dp, palette.brandAccent)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(56.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = null,
                    tint = palette.brandAccent,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        }
    }
}

private fun applyRoadGuardStyle(
    map: MapLibreMap,
    darkMode: Boolean,
    isOnline: Boolean,
    onStyleLoaded: ((Style) -> Unit)? = null
) {
    val styleBuilder = if (isOnline && !darkMode) {
        Style.Builder().fromUri(ONLINE_VECTOR_STYLE_URL)
    } else if (isOnline) {
        Style.Builder().fromJson(buildOnlineDarkOsmRasterStyleJson())
    } else {
        Style.Builder().fromJson(buildFallbackStyleJson(darkMode))
    }
    if (onStyleLoaded != null) {
        map.setStyle(styleBuilder) { style -> onStyleLoaded(style) }
    } else {
        map.setStyle(styleBuilder)
    }
}

private fun applyRouteLine(style: Style, geoJson: String) {
    val source = style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE_ID)
    if (source == null) {
        style.addSource(GeoJsonSource(ROUTE_SOURCE_ID, geoJson))
    } else {
        source.setGeoJson(geoJson)
    }
    if (style.getLayer(ROUTE_CASING_LAYER_ID) == null) {
        style.addLayer(
            LineLayer(ROUTE_CASING_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
                PropertyFactory.lineColor("#071018"),
                PropertyFactory.lineWidth(10f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(ROUTE_LAYER_ID) == null) {
        style.addLayer(
            LineLayer(ROUTE_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
                PropertyFactory.lineColor("#00D4FF"),
                PropertyFactory.lineWidth(6f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
}

private fun applyDestinationMarker(style: Style, geoJson: String) {
    updatePointSource(style, DESTINATION_SOURCE_ID, geoJson)
    if (style.getLayer(DESTINATION_LAYER_ID) == null) {
        style.addLayer(
            CircleLayer(DESTINATION_LAYER_ID, DESTINATION_SOURCE_ID).withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor("#FF5252"),
                PropertyFactory.circleStrokeWidth(2f),
                PropertyFactory.circleStrokeColor("#FFFFFF")
            )
        )
    }
}

private fun applyPositionMarker(style: Style, lat: Double, lon: Double) {
    updatePointSource(style, POSITION_SOURCE_ID, buildPointGeoJson(lat, lon))
    if (style.getLayer(POSITION_LAYER_ID) == null) {
        style.addLayer(
            CircleLayer(POSITION_LAYER_ID, POSITION_SOURCE_ID).withProperties(
                PropertyFactory.circleRadius(9f),
                PropertyFactory.circleColor("#00D4FF"),
                PropertyFactory.circleStrokeWidth(3f),
                PropertyFactory.circleStrokeColor("#FFFFFF")
            )
        )
    }
}

private fun updatePointSource(style: Style, sourceId: String, geoJson: String) {
    val source = style.getSourceAs<GeoJsonSource>(sourceId)
    if (source == null) {
        style.addSource(GeoJsonSource(sourceId, geoJson))
    } else {
        source.setGeoJson(geoJson)
    }
}

private fun buildPointGeoJson(lat: Double, lon: Double): String =
    """{"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[$lon,$lat]}}"""

private fun buildRouteGeoJson(points: List<GeoPoint>): String {
    if (points.size < 2) {
        return "{\"type\":\"FeatureCollection\",\"features\":[]}"
    }
    val coordinates = points.joinToString(separator = ",") { point ->
        "[${point.lon},${point.lat}]"
    }
    return """{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[$coordinates]}}"""
}

private fun buildFallbackStyleJson(darkMode: Boolean): String {
    val bgHex = if (darkMode) "#0B0F14" else "#F4F6F9"
    return """
        {
          "version": 8,
          "name": "roadguard-offline-base",
          "sources": {},
          "layers": [
            {
              "id": "roadguard-background",
              "type": "background",
              "paint": {
                "background-color": "$bgHex"
              }
            }
          ]
        }
    """.trimIndent()
}

private fun buildOnlineDarkOsmRasterStyleJson(): String {
    return """
        {
          "version": 8,
          "name": "roadguard-osm-night",
          "sources": {
            "osm-tiles": {
              "type": "raster",
              "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
              "tileSize": 256,
              "attribution": "© OpenStreetMap contributors"
            }
          },
          "layers": [
            {
              "id": "dark-canvas",
              "type": "background",
              "paint": { "background-color": "#0B0F14" }
            },
            {
              "id": "osm-night-layer",
              "type": "raster",
              "source": "osm-tiles",
              "paint": {
                "raster-opacity": 0.42,
                "raster-saturation": -0.65,
                "raster-brightness-max": 0.65,
                "raster-contrast": 0.20
              }
            }
          ]
        }
    """.trimIndent()
}
