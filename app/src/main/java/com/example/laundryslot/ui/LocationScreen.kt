package com.example.laundryslot.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.os.Build
import android.util.Log
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.google.accompanist.permissions.shouldShowRationale
import com.google.android.gms.location.LocationServices
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.util.Locale

private const val TAG = "LocationScreen"

private const val HOSTEL_LAT = 31.2554
private const val HOSTEL_LNG = 75.7058

private val LPU_TILE_SOURCE = object : OnlineTileSourceBase(
    "Esri_World_Street_Map",
    0,
    19,
    256,
    ".jpg",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/"),
    "Tiles © Esri"
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        return "$baseUrl$z/$y/$x"
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@SuppressLint("MissingPermission", "ClickableViewAccessibility")
@Composable
fun LocationScreen() {
    val context = LocalContext.current

    var currentAddress   by remember { mutableStateOf("Fetching your location...") }
    var currentLat       by remember { mutableStateOf<Double?>(null) }
    var currentLng       by remember { mutableStateOf<Double?>(null) }
    var distanceToHostel by remember { mutableStateOf<String?>(null) }
    var locationStatus   by remember { mutableStateOf("Waiting for permission...") }
    var isVisible        by remember { mutableStateOf(false) }

    val mapView = remember {
        val osmConfig = Configuration.getInstance()
        osmConfig.load(
            context,
            context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        )
        osmConfig.userAgentValue = "LaundrySlotLPU/1.0"
        osmConfig.osmdroidBasePath = File(context.cacheDir, "osmdroid")
        osmConfig.osmdroidTileCache = File(osmConfig.osmdroidBasePath, "tiles")

        MapView(context).apply {
            setTileSource(LPU_TILE_SOURCE)
            setMultiTouchControls(true)
            controller.setZoom(16.0)
            controller.setCenter(GeoPoint(HOSTEL_LAT, HOSTEL_LNG))

            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
    }

    val fusedLocationClient = remember {
        LocationServices.getFusedLocationProviderClient(context)
    }

    val locationPermission = rememberPermissionState(Manifest.permission.ACCESS_FINE_LOCATION)

    LaunchedEffect(locationPermission.status.isGranted) {
        isVisible = true
        if (locationPermission.status.isGranted) {
            locationStatus = "Getting location..."
            Log.d(TAG, "Permission granted — fetching location")

            fusedLocationClient.lastLocation
                .addOnSuccessListener { location ->
                    if (location != null) {
                        currentLat = location.latitude
                        currentLng = location.longitude
                        Log.d(TAG, "Location: ${location.latitude}, ${location.longitude}")

                        try {
                            val geocoder = Geocoder(context, Locale.getDefault())
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                geocoder.getFromLocation(location.latitude, location.longitude, 1) { addresses ->
                                    currentAddress = addresses.firstOrNull()?.getAddressLine(0)
                                        ?: "Address not available"
                                }
                            } else {
                                @Suppress("DEPRECATION")
                                val addresses = geocoder.getFromLocation(location.latitude, location.longitude, 1)
                                currentAddress = addresses?.firstOrNull()?.getAddressLine(0)
                                    ?: "Address not available"
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Geocoding failed: ${e.message}")
                            currentAddress = "Could not resolve address"
                        }

                        val distanceKm = haversineDistance(
                            lat1 = location.latitude, lng1 = location.longitude,
                            lat2 = HOSTEL_LAT,         lng2 = HOSTEL_LNG
                        )
                        distanceToHostel = if (distanceKm < 1.0) {
                            "${(distanceKm * 1000).toInt()} meters from hostel"
                        } else {
                            "${"%.1f".format(distanceKm)} km from hostel"
                        }
                        locationStatus = "Location found ✓"
                    } else {
                        currentAddress = "Location unavailable — enable GPS"
                        locationStatus = "GPS not responding"
                        Log.w(TAG, "Location is null — GPS may be off")
                    }
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Location error: ${e.message}")
                    locationStatus = "Error: ${e.message}"
                    currentAddress = "Failed to get location"
                }
        }
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        Log.d(TAG, "LocationScreen: MapView resumed")
        onDispose {
            mapView.onPause()
            mapView.onDetach()
            Log.d(TAG, "LocationScreen: MapView paused & detached")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {

        AnimatedVisibility(
            visible = isVisible,
            enter   = fadeIn(tween(400)) + slideInVertically(tween(400)) { -30 }
        ) {
            Column {
                Text(
                    text       = "Hostel Location",
                    style      = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text  = "Interactive OpenStreetMap (Free, No API Key)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        when {
            locationPermission.status.isGranted -> {

                AnimatedVisibility(
                    visible = isVisible,
                    enter   = fadeIn(tween(500)) + slideInVertically(tween(500)) { 40 }
                ) {
                    Card(
                        modifier  = Modifier.fillMaxWidth(),
                        shape     = MaterialTheme.shapes.large,
                        colors    = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector        = Icons.Filled.MyLocation,
                                    contentDescription = null,
                                    tint               = MaterialTheme.colorScheme.primary,
                                    modifier           = Modifier.size(22.dp)
                                )
                                Text(
                                    text       = "Your Current Location",
                                    style      = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color      = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text  = currentAddress,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            if (currentLat != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text  = "📍 ${"%.5f".format(currentLat)}, ${"%.5f".format(currentLng)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(0.7f)
                                )
                            }
                            distanceToHostel?.let { dist ->
                                Spacer(Modifier.height(6.dp))
                                Card(
                                    shape  = MaterialTheme.shapes.small,
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primary
                                    )
                                ) {
                                    Text(
                                        text       = "🏠 $dist",
                                        modifier   = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        style      = MaterialTheme.typography.labelSmall,
                                        color      = MaterialTheme.colorScheme.onPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                AnimatedVisibility(
                    visible = isVisible,
                    enter   = fadeIn(tween(700))
                ) {
                    Card(
                        modifier  = Modifier.fillMaxWidth(),
                        shape     = MaterialTheme.shapes.large,
                        elevation = CardDefaults.cardElevation(2.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text       = "🗺️ Live Map (OpenStreetMap)",
                                style      = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(10.dp))

                            AndroidView(
                                factory = { mapView },
                                update  = { map ->
                                    map.overlays.clear()

                                    val hostelMarker = Marker(map).apply {
                                        position = GeoPoint(HOSTEL_LAT, HOSTEL_LNG)
                                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                        title   = "LPU Boys Hostel 1 (BH-1)"
                                        snippet = "Laundry Room: Ground Floor, BH-1, LPU Phagwara"
                                    }
                                    map.overlays.add(hostelMarker)

                                    if (currentLat != null && currentLng != null) {
                                        val userMarker = Marker(map).apply {
                                            position = GeoPoint(currentLat!!, currentLng!!)
                                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                            title   = "You are here"
                                            snippet = currentAddress
                                        }
                                        map.overlays.add(userMarker)
                                    }

                                    map.invalidate()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(300.dp)
                                    .clip(MaterialTheme.shapes.medium)
                            )

                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        mapView.controller.animateTo(GeoPoint(HOSTEL_LAT, HOSTEL_LNG), 16.5, 600L)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Hostel Pin")
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (currentLat != null && currentLng != null) {
                                            mapView.controller.animateTo(GeoPoint(currentLat!!, currentLng!!), 16.5, 600L)
                                        }
                                    },
                                    enabled  = currentLat != null && currentLng != null,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("My Location")
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }

            locationPermission.status.shouldShowRationale -> {
                PermissionCard(
                    title       = "Location Permission Needed",
                    message     = "This screen uses your location to show how far you are from the hostel laundry room. No data is stored or shared.",
                    buttonLabel = "Grant Permission",
                    isError     = false,
                    onRequest   = { locationPermission.launchPermissionRequest() }
                )
            }

            else -> {
                PermissionCard(
                    title       = "Enable Location",
                    message     = "Tap below to allow location access. This shows your live pin on OpenStreetMap and calculates distance to the hostel laundry room.",
                    buttonLabel = "Allow Location",
                    isError     = false,
                    onRequest   = { locationPermission.launchPermissionRequest() }
                )
            }
        }

        AnimatedVisibility(
            visible = isVisible,
            enter   = fadeIn(tween(900)) + slideInVertically(tween(900)) { 50 }
        ) {
            Card(
                modifier  = Modifier.fillMaxWidth(),
                shape     = MaterialTheme.shapes.large,
                elevation = CardDefaults.cardElevation(1.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text       = "🏠 Hostel Details",
                        style      = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(12.dp))

                    val details = listOf(
                        "Hostel Name"      to "LPU Boys Hostel 1 (BH-1)",
                        "University"       to "Lovely Professional University, Phagwara, Punjab",
                        "Laundry Room A"   to "Ground Floor, BH-1 Wing A — Machines 1 & 2",
                        "Laundry Room B"   to "First Floor, BH-1 Wing C — Machines 3 & 4",
                        "Coordinates"      to "$HOSTEL_LAT°N, $HOSTEL_LNG°E",
                        "Open Hours"       to "6:00 AM – 9:00 PM (Daily)",
                        "Warden Contact"   to "+91 98765 43210",
                        "Emergency"        to "+91 98765 00000"
                    )

                    details.forEachIndexed { index, (label, value) ->
                        Row(
                            modifier          = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector        = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint               = MaterialTheme.colorScheme.primary,
                                modifier           = Modifier.size(16.dp).padding(top = 2.dp)
                            )
                            Column {
                                Text(
                                    text  = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text       = value,
                                    style      = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        if (index < details.size - 1) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        if (locationPermission.status.isGranted) {
            AnimatedVisibility(visible = isVisible, enter = fadeIn(tween(1000))) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape    = MaterialTheme.shapes.medium,
                    colors   = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (currentLat != null) Color(0xFF2E7D32) else Color(0xFFE65100)
                                )
                        )
                        Text(
                            text  = locationStatus,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    message: String,
    buttonLabel: String,
    isError: Boolean,
    onRequest: () -> Unit
) {
    Card(
        modifier  = Modifier.fillMaxWidth(),
        shape     = MaterialTheme.shapes.large,
        colors    = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer
                            else         MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Icon(
                imageVector        = if (isError) Icons.Filled.Warning else Icons.Filled.LocationOn,
                contentDescription = null,
                tint               = if (isError) MaterialTheme.colorScheme.onErrorContainer
                                     else         MaterialTheme.colorScheme.primary,
                modifier           = Modifier.size(32.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text       = title,
                style      = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text  = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            Button(onClick = onRequest) { Text(buttonLabel) }
        }
    }
    Spacer(Modifier.height(16.dp))
}

fun haversineDistance(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val earthRadiusKm = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
    val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
    return earthRadiusKm * c
}
