package com.bartixxx.parked.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Typeface
import android.location.Location
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bartixxx.parked.R
import com.bartixxx.parked.data.db.FamilyPhotoEntity
import com.bartixxx.parked.data.db.ParkingSpot
import com.bartixxx.parked.data.db.SpotSource
import com.bartixxx.parked.family.FamilyPalette
import com.bartixxx.parked.family.FamilySpot
import com.bartixxx.parked.ui.Formatters
import com.bartixxx.parked.ui.PermissionSnapshot
import com.bartixxx.parked.ui.components.SpotPhoto
import com.bartixxx.parked.ui.components.TargetCompass
import com.bartixxx.parked.ui.components.cardinalDirection
import com.bartixxx.parked.ui.components.rememberDeviceAzimuth
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

data class MapCamera(
    val latitude: Double,
    val longitude: Double,
    val zoom: Float,
)

val MapCameraSaver = listSaver<MapCamera?, Any>(
    save = { camera ->
        if (camera == null) {
            emptyList()
        } else {
            listOf(camera.latitude, camera.longitude, camera.zoom)
        }
    },
    restore = { values ->
        if (values.size == 3) {
            MapCamera(
                latitude = values[0] as Double,
                longitude = values[1] as Double,
                zoom = values[2] as Float,
            )
        } else {
            null
        }
    },
)

@Composable
fun MapScreen(
    spots: List<ParkingSpot>,
    familySpots: List<FamilySpot>,
    familyPhotos: List<FamilyPhotoEntity>,
    permissions: PermissionSnapshot,
    focusSpotId: Long?,
    initialCamera: MapCamera?,
    onCameraChanged: (MapCamera) -> Unit,
    onNavigate: (ParkingSpot) -> Unit,
    onWalk: (ParkingSpot) -> Unit,
    onNavigateFamily: (FamilySpot) -> Unit,
    onWalkFamily: (FamilySpot) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    var selectedSpotId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedFamilyDeviceId by rememberSaveable { mutableStateOf<String?>(null) }
    var enlargedPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var locationOverlay by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var didInitialCenter by remember { mutableStateOf(false) }

    val latest = remember(spots) { spots.maxByOrNull { it.savedAtEpochMs } }
    val selectedSpot = remember(spots, selectedSpotId) {
        spots.firstOrNull { it.id == selectedSpotId }
    }
    val selectedFamilySpot = remember(familySpots, selectedFamilyDeviceId) {
        familySpots.firstOrNull { it.deviceId == selectedFamilyDeviceId }
    }
    val selectedFamilyPhoto = remember(familyPhotos, selectedFamilySpot) {
        selectedFamilySpot?.let { spot ->
            // The family map shows only each car's latest spot, so the newest
            // shared photo from that sender is the closest match. Older photos
            // stay in Family photos and can be withdrawn by the sender.
            familyPhotos
                .filter { it.senderDeviceId == spot.deviceId }
                .maxByOrNull { it.receivedAtEpochMs }
        }
    }
    val target = selectedSpot ?: latest

    val spotsState = rememberUpdatedState(spots)
    val selectedIdState = rememberUpdatedState(selectedSpotId)
    val familySpotsState = rememberUpdatedState(familySpots)
    val selectedFamilyIdState = rememberUpdatedState(selectedFamilyDeviceId)
    val cameraCallback by rememberUpdatedState(onCameraChanged)

    val mapView = remember {
        Configuration.getInstance().apply {
            userAgentValue = "Parked/${com.bartixxx.parked.BuildConfig.VERSION_NAME}"
            osmdroidBasePath = File(context.cacheDir, "osmdroid")
            osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setTilesScaledToDpi(true)
            if (initialCamera != null) {
                controller.setZoom(initialCamera.zoom.toDouble())
                controller.setCenter(GeoPoint(initialCamera.latitude, initialCamera.longitude))
            } else {
                controller.setZoom(DEFAULT_ZOOM)
                controller.setCenter(GeoPoint(52.0, 19.0))
            }
        }
    }

    val pinOverlay = remember(mapView) {
        SpotPinOverlay(
            mapView = mapView,
            spotsProvider = { spotsState.value },
            selectedIdProvider = { selectedIdState.value },
            onSelect = { spot ->
                selectedSpotId = spot?.id
                if (spot != null) selectedFamilyDeviceId = null
            },
        )
    }

    val familyPinOverlay = remember(mapView) {
        FamilyPinOverlay(
            mapView = mapView,
            spotsProvider = { familySpotsState.value },
            selectedIdProvider = { selectedFamilyIdState.value },
            onSelect = { spot ->
                selectedFamilyDeviceId = spot?.deviceId
                if (spot != null) selectedSpotId = null
            },
        )
    }

    val cameraListener = remember(mapView) {
        object : MapListener {
            private var lastPublished = 0L

            private fun publishCamera(force: Boolean = false) {
                val now = SystemClock.elapsedRealtime()
                if (!force && now - lastPublished < CAMERA_UPDATE_INTERVAL_MS) return
                lastPublished = now
                val center = mapView.mapCenter ?: return
                cameraCallback(
                    MapCamera(
                        latitude = center.latitude,
                        longitude = center.longitude,
                        zoom = mapView.zoomLevelDouble.toFloat(),
                    ),
                )
            }

            override fun onScroll(event: ScrollEvent?): Boolean {
                publishCamera()
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                publishCamera()
                return false
            }
        }
    }

    DisposableEffect(mapView, pinOverlay, familyPinOverlay) {
        mapView.overlays.add(pinOverlay)
        mapView.overlays.add(familyPinOverlay)
        mapView.addMapListener(cameraListener)
        mapView.onResume()
        mapView.invalidate()
        onDispose {
            val center = mapView.mapCenter
            if (center != null) {
                cameraCallback(
                    MapCamera(
                        latitude = center.latitude,
                        longitude = center.longitude,
                        zoom = mapView.zoomLevelDouble.toFloat(),
                    ),
                )
            }
            mapView.removeMapListener(cameraListener)
            mapView.overlays.remove(pinOverlay)
            mapView.overlays.remove(familyPinOverlay)
            locationOverlay?.let { overlay -> runCatching { overlay.disableMyLocation() } }
            locationOverlay = null
            mapView.onPause()
            mapView.onDetach()
        }
    }

    LaunchedEffect(spots, selectedSpotId, familySpots, selectedFamilyDeviceId) {
        mapView.invalidate()
    }

    LaunchedEffect(familySpots) {
        val selected = selectedFamilyDeviceId
        if (selected != null && familySpots.none { it.deviceId == selected }) {
            selectedFamilyDeviceId = null
        }
    }

    LaunchedEffect(permissions.locationOk, mapView) {
        if (!permissions.locationOk) {
            locationOverlay?.let { overlay ->
                runCatching { overlay.disableMyLocation() }
                mapView.overlays.remove(overlay)
            }
            locationOverlay = null
            userLocation = null
            return@LaunchedEffect
        }

        val overlay = locationOverlay ?: MyLocationNewOverlay(
            GpsMyLocationProvider(context),
            mapView,
        ).also { created ->
            val marker = locationMarkerBitmap(context)
            created.setPersonIcon(marker)
            created.setDirectionIcon(marker)
            created.setPersonAnchor(0.5f, 0.5f)
            created.setDirectionAnchor(0.5f, 0.5f)
            created.setDrawAccuracyEnabled(false)
            runCatching { created.enableMyLocation() }
            mapView.overlays.add(0, created)
            locationOverlay = created
        }
        mapView.invalidate()

        while (isActive) {
            userLocation = overlay.myLocation
            delay(LOCATION_POLL_MS)
        }
    }

    LaunchedEffect(spots, focusSpotId) {
        val focused = spots.firstOrNull { it.id == focusSpotId }
        if (focused != null) {
            selectedSpotId = focused.id
            selectedFamilyDeviceId = null
            didInitialCenter = true
            mapView.controller.setZoom(FOCUS_ZOOM)
            mapView.controller.setCenter(GeoPoint(focused.latitude, focused.longitude))
            return@LaunchedEffect
        }
        if (didInitialCenter) return@LaunchedEffect
        if (initialCamera != null) {
            didInitialCenter = true
            return@LaunchedEffect
        }
        val initialTarget = latest
        if (initialTarget != null) {
            mapView.controller.setZoom(FOCUS_ZOOM)
            mapView.controller.setCenter(GeoPoint(initialTarget.latitude, initialTarget.longitude))
            didInitialCenter = true
        }
    }

    val distanceBearing = remember(target?.id, userLocation?.latitude, userLocation?.longitude) {        val spot = target
        val fix = userLocation
        if (spot == null || fix == null) {
            null
        } else {
            val results = FloatArray(3)
            Location.distanceBetween(
                fix.latitude,
                fix.longitude,
                spot.latitude,
                spot.longitude,
                results,
            )
            DistanceBearing(meters = results[0], bearing = results[1])
        }
    }

    val familyDistanceBearing = remember(
        selectedFamilySpot?.latitude,
        selectedFamilySpot?.longitude,
        userLocation?.latitude,
        userLocation?.longitude,
    ) {
        val spot = selectedFamilySpot
        val fix = userLocation
        if (spot == null || fix == null) {
            null
        } else {
            val results = FloatArray(3)
            Location.distanceBetween(
                fix.latitude,
                fix.longitude,
                spot.latitude,
                spot.longitude,
                results,
            )
            DistanceBearing(meters = results[0], bearing = results[1])
        }
    }

    val centerOnMyLocation: () -> Unit = {
        if (!permissions.locationOk) {
            onRequestPermissions()
        } else {
            val fix = userLocation ?: locationOverlay?.myLocation
            if (fix != null) {
                mapView.controller.setZoom(FOCUS_ZOOM)
                mapView.controller.animateTo(fix)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Map,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.map_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (spots.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${spots.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (!permissions.locationOk) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.97f),
                    shadowElevation = 4.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.no_location_access),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        TextButton(onClick = onRequestPermissions) {
                            Text(stringResource(R.string.action_grant))
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                MapControlButton(
                    icon = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.cd_zoom_in),
                    onClick = { mapView.controller.zoomIn() },
                )
                MapControlButton(
                    icon = Icons.Filled.Remove,
                    contentDescription = stringResource(R.string.cd_zoom_out),
                    onClick = { mapView.controller.zoomOut() },
                )
                MapControlButton(
                    icon = Icons.Filled.MyLocation,
                    contentDescription = stringResource(R.string.cd_my_location),
                    highlighted = permissions.locationOk && userLocation != null,
                    onClick = centerOnMyLocation,
                )
            }

            val familySpot = selectedFamilySpot
            if (familySpot != null) {
                FamilySpotCard(
                    spot = familySpot,
                    photoPath = selectedFamilyPhoto?.filePath,
                    distanceBearing = familyDistanceBearing,
                    hasLocationAccess = permissions.locationOk,
                    onNavigate = { spot -> onNavigateFamily(spot) },
                    onWalk = { spot -> onWalkFamily(spot) },
                    onOpenPhoto = { path -> enlargedPhotoPath = path },
                    onClearSelection = { selectedFamilyDeviceId = null },
                )
            } else {
                SpotCard(
                    spot = target,
                    isSelected = selectedSpot != null,
                    photoPath = target?.photoPath,
                    distanceBearing = distanceBearing,
                    hasLocationAccess = permissions.locationOk,
                    onNavigate = { spot -> onNavigate(spot) },
                    onWalk = { spot -> onWalk(spot) },
                    onOpenPhoto = { path -> enlargedPhotoPath = path },
                    onClearSelection = { selectedSpotId = null },
                    onOpenSettings = onOpenSettings,
                )
            }
        }

        enlargedPhotoPath?.let { path ->
            PhotoViewerDialog(path = path, onDismiss = { enlargedPhotoPath = null })
        }
    }
}

@Composable
private fun MapControlButton(
    icon: ImageVector,
    contentDescription: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)
        },
        shadowElevation = 5.dp,
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
private fun SpotCard(
    spot: ParkingSpot?,
    isSelected: Boolean,
    photoPath: String?,
    distanceBearing: DistanceBearing?,
    hasLocationAccess: Boolean,
    onNavigate: (ParkingSpot) -> Unit,
    onWalk: (ParkingSpot) -> Unit,
    onOpenPhoto: (String) -> Unit,
    onClearSelection: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val azimuthDegrees = rememberDeviceAzimuth()
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                    modifier = Modifier.fillMaxSize(),
                ) {}
            }

            if (spot == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.map_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.map_empty_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!hasLocationAccess) {
                    TextButton(onClick = onOpenSettings) {
                        Text(stringResource(R.string.map_check_permissions))
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (isSelected) {
                                    R.string.map_selected_spot
                                } else {
                                    R.string.map_latest_spot
                                },
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = Formatters.dateTime(spot.savedAtEpochMs),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = Formatters.coordinates(spot.latitude, spot.longitude) +
                                Formatters.providerShort(spot.provider)?.let { " • $it" }.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            InfoChip(
                                text = spot.accuracyMeters?.let { "±${it.roundToInt()} m" }
                                    ?: stringResource(R.string.map_no_accuracy),
                                emphasized = false,
                            )
                            InfoChip(
                                text = Formatters.source(spot),
                                emphasized = false,
                            )
                            if (spot.isFallback) {
                                InfoChip(text = stringResource(R.string.map_fallback_chip), emphasized = true)
                            }
                        }
                    }

                    if (distanceBearing != null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TargetCompass(
                                azimuthDegrees = azimuthDegrees,
                                bearingDegrees = distanceBearing.bearing,
                                modifier = Modifier.size(92.dp),
                            )
                            Text(
                                text = "${distanceBearing.meters.roundToInt()} m",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${cardinalDirection(distanceBearing.bearing)} • " +
                                    "${distanceBearing.bearing.roundToInt()}°",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (distanceBearing == null) {
                    Text(
                        text = if (hasLocationAccess) {
                            stringResource(R.string.map_locating)
                        } else {
                            stringResource(R.string.map_enable_location)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (azimuthDegrees == null) {
                    Text(
                        text = stringResource(R.string.map_no_compass),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (spot.note.isNotBlank()) {
                    Text(
                        text = spot.note,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (photoPath != null) {
                    MapPhotoPreview(path = photoPath, onOpen = { onOpenPhoto(photoPath) })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = { onWalk(spot) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DirectionsWalk,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_walk))
                    }
                    Button(
                        onClick = { onNavigate(spot) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Navigation,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_navigate))
                    }
                    if (isSelected) {
                        IconButton(
                            onClick = onClearSelection,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_clear_selection),
                            )
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.map_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun FamilySpotCard(
    spot: FamilySpot,
    photoPath: String?,
    distanceBearing: DistanceBearing?,
    hasLocationAccess: Boolean,
    onNavigate: (FamilySpot) -> Unit,
    onWalk: (FamilySpot) -> Unit,
    onOpenPhoto: (String) -> Unit,
    onClearSelection: () -> Unit,
) {
    val azimuthDegrees = rememberDeviceAzimuth()
    val accent = Color(FamilyPalette.colorFor(spot.deviceId))
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                    modifier = Modifier.fillMaxSize(),
                ) {}
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.map_family_spot),
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = spot.carLabel,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = Formatters.dateTime(spot.savedAtEpochMs),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = Formatters.coordinates(spot.latitude, spot.longitude),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        InfoChip(
                            text = spot.accuracyMeters?.let { "±${it.roundToInt()} m" }
                                ?: stringResource(R.string.map_no_accuracy),
                            emphasized = false,
                        )
                        spot.lastSeenAtEpochMs?.let { seen ->
                            InfoChip(
                                text = stringResource(
                                    R.string.map_family_last_seen,
                                    Formatters.age(seen),
                                ),
                                emphasized = false,
                            )
                        }
                    }
                }

                if (distanceBearing != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TargetCompass(
                            azimuthDegrees = azimuthDegrees,
                            bearingDegrees = distanceBearing.bearing,
                            modifier = Modifier.size(92.dp),
                        )
                        Text(
                            text = "${distanceBearing.meters.roundToInt()} m",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${cardinalDirection(distanceBearing.bearing)} • " +
                                "${distanceBearing.bearing.roundToInt()}°",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (distanceBearing == null) {
                Text(
                    text = if (hasLocationAccess) {
                        stringResource(R.string.map_locating)
                    } else {
                        stringResource(R.string.map_enable_location)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (spot.note.isNotBlank()) {
                Text(
                    text = spot.note,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (photoPath != null) {
                MapPhotoPreview(path = photoPath, onOpen = { onOpenPhoto(photoPath) })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { onWalk(spot) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DirectionsWalk,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_walk))
                }
                Button(
                    onClick = { onNavigate(spot) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Navigation,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_navigate))
                }
                IconButton(
                    onClick = onClearSelection,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_clear_selection),
                    )
                }
            }

            Text(
                text = stringResource(R.string.map_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun MapPhotoPreview(path: String, onOpen: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SpotPhoto(
            path = path,
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(14.dp)),
            maxSize = 480,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.map_photo_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.map_photo_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PhotoViewerDialog(path: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        var scale by remember { mutableStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale <= 1f) Offset.Zero else offset + pan
                    }
                },
        ) {
            SpotPhoto(
                path = path,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
                maxSize = 2048,
                contentScale = ContentScale.Fit,
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_close_photo),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun InfoChip(text: String, emphasized: Boolean) {
    Surface(
        shape = CircleShape,
        color = if (emphasized) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (emphasized) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/**
 * Clean "current location" dot drawn instead of osmdroid's person icon. The
 * same bitmap fills the direction slot, so a known bearing cannot replace the
 * dot with the legacy arrow.
 */
private fun locationMarkerBitmap(context: Context): Bitmap {
    val density = context.resources.displayMetrics.density
    val size = (LOCATION_MARKER_SIZE_DP * density).roundToInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.color = LOCATION_MARKER_HALO_COLOR
    canvas.drawCircle(center, center, LOCATION_MARKER_HALO_RADIUS_DP * density, paint)
    paint.color = AndroidColor.WHITE
    canvas.drawCircle(center, center, LOCATION_MARKER_RING_RADIUS_DP * density, paint)
    paint.color = LOCATION_MARKER_COLOR
    canvas.drawCircle(center, center, LOCATION_MARKER_CORE_RADIUS_DP * density, paint)
    return bitmap
}

private const val LOCATION_MARKER_SIZE_DP = 34f
private const val LOCATION_MARKER_HALO_RADIUS_DP = 17f
private const val LOCATION_MARKER_RING_RADIUS_DP = 10.5f
private const val LOCATION_MARKER_CORE_RADIUS_DP = 8f
private const val LOCATION_MARKER_COLOR = 0xFF2563EB.toInt()
private const val LOCATION_MARKER_HALO_COLOR = 0x262563EB

/**
 * Draws every saved spot as an app-styled pin on top of the map. The default osmdroid
 * marker balloon is intentionally not used: pins are drawn on a canvas so they keep a
 * constant size, follow the theme accent and can be selected with a larger halo.
 */
private class SpotPinOverlay(
    private val mapView: MapView,
    private val spotsProvider: () -> List<ParkingSpot>,
    private val selectedIdProvider: () -> Long?,
    private val onSelect: (ParkingSpot?) -> Unit,
) : Overlay() {

    private val density = mapView.resources.displayMetrics.density
    private val point = Point()
    private val path = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = AndroidColor.WHITE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33000000
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x332563EB
    }
    private val accuracyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x142563EB
    }
    private val accuracyRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        color = 0x662563EB
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val selectedId = selectedIdProvider()
        val spots = spotsProvider()
        spots.firstOrNull { it.id == selectedId }?.let { spot ->
            drawAccuracy(canvas, mapView, spot)
        }
        spots.forEach { spot ->
            mapView.projection.toPixels(GeoPoint(spot.latitude, spot.longitude), point)
            drawPin(
                canvas = canvas,
                x = point.x.toFloat(),
                y = point.y.toFloat(),
                selected = spot.id == selectedId,
                fallback = spot.source == SpotSource.FALLBACK || spot.isFallback,
            )
        }
    }

    /**
     * Shows the reported horizontal accuracy around the exact saved coordinates. The pin tip
     * sits in the centre of the circle, so a visible offset between the pin and the live dot
     * can be judged against the measurement's own uncertainty.
     */
    private fun drawAccuracy(canvas: Canvas, mapView: MapView, spot: ParkingSpot) {
        val accuracy = spot.accuracyMeters ?: return
        if (accuracy <= 0f || accuracy > MAX_ACCURACY_CIRCLE_METERS) return
        mapView.projection.toPixels(GeoPoint(spot.latitude, spot.longitude), point)
        val latitudeScale = cos(Math.toRadians(spot.latitude)).toFloat()
        if (latitudeScale <= 0f) return
        val radius = (mapView.projection.metersToEquatorPixels(accuracy) / latitudeScale)
            .coerceAtLeast(MIN_ACCURACY_RADIUS_DP * density)
        canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), radius, accuracyFillPaint)
        canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), radius, accuracyRingPaint)
    }

    private fun drawPin(
        canvas: Canvas,
        x: Float,
        y: Float,
        selected: Boolean,
        fallback: Boolean,
    ) {
        val scale = if (selected) 1.25f else 1f
        val radius = PIN_RADIUS_DP * density * scale
        val height = PIN_HEIGHT_DP * density * scale
        val centerY = y - height + radius

        shadowPaint.color = 0x33000000
        canvas.drawOval(
            x - radius * 0.85f,
            y - 3f * density,
            x + radius * 0.85f,
            y + 2.5f * density,
            shadowPaint,
        )

        if (selected) {
            canvas.drawCircle(x, centerY, radius * 1.9f, haloPaint)
        }

        path.reset()
        path.addCircle(x, centerY, radius, Path.Direction.CW)
        val wing = radius * 0.64f
        path.moveTo(x - wing, centerY + radius * 0.55f)
        path.lineTo(x, y)
        path.lineTo(x + wing, centerY + radius * 0.55f)
        path.close()

        fillPaint.color = if (fallback) FALLBACK_PIN_COLOR else PIN_COLOR
        canvas.drawPath(path, fillPaint)

        ringPaint.strokeWidth = 2.2f * density
        canvas.drawCircle(x, centerY, radius - ringPaint.strokeWidth / 2f, ringPaint)
        canvas.drawCircle(x, centerY, radius * 0.34f, dotPaint)
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val selectedId = selectedIdProvider()
        var best: ParkingSpot? = null
        var bestDistance = PIN_TOUCH_RADIUS_DP * density

        spotsProvider().forEach { spot ->
            mapView.projection.toPixels(GeoPoint(spot.latitude, spot.longitude), point)
            val dx = point.x.toFloat() - e.x
            val dy = (point.y.toFloat() - PIN_HEIGHT_DP * density * 0.55f) - e.y
            val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (distance < bestDistance) {
                bestDistance = distance
                best = spot
            }
        }

        val hit = best
        if (hit != null) {
            onSelect(hit)
            mapView.invalidate()
            return true
        }
        if (selectedId != null) {
            onSelect(null)
            mapView.invalidate()
            return true
        }
        return false
    }

    private companion object {
        const val PIN_RADIUS_DP = 9f
        const val PIN_HEIGHT_DP = 27f
        const val PIN_TOUCH_RADIUS_DP = 30f
        const val PIN_COLOR = 0xFF2563EB.toInt()
        const val FALLBACK_PIN_COLOR = 0xFFD97706.toInt()
        const val MIN_ACCURACY_RADIUS_DP = 4f
        const val MAX_ACCURACY_CIRCLE_METERS = 1_000f
    }
}

/**
 * Draws the latest spot of every family car as a colour-coded pin. The colour
 * matches the car row in settings; a two-character label (model initials or the
 * first plate characters) helps when several pins are close.
 */
private class FamilyPinOverlay(
    private val mapView: MapView,
    private val spotsProvider: () -> List<FamilySpot>,
    private val selectedIdProvider: () -> String?,
    private val onSelect: (FamilySpot?) -> Unit,
) : Overlay() {

    private val density = mapView.resources.displayMetrics.density
    private val point = Point()
    private val path = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = AndroidColor.WHITE
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33000000
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val selectedId = selectedIdProvider()
        spotsProvider().forEach { spot ->
            mapView.projection.toPixels(GeoPoint(spot.latitude, spot.longitude), point)
            drawPin(
                canvas = canvas,
                x = point.x.toFloat(),
                y = point.y.toFloat(),
                color = FamilyPalette.colorFor(spot.deviceId),
                label = pinLabel(spot.carLabel),
                selected = spot.deviceId == selectedId,
            )
        }
    }

    private fun drawPin(
        canvas: Canvas,
        x: Float,
        y: Float,
        color: Int,
        label: String,
        selected: Boolean,
    ) {
        val scale = if (selected) 1.22f else 1f
        val radius = PIN_RADIUS_DP * density * scale
        val height = PIN_HEIGHT_DP * density * scale
        val centerY = y - height + radius

        canvas.drawOval(
            x - radius * 0.85f,
            y - 3f * density,
            x + radius * 0.85f,
            y + 2.5f * density,
            shadowPaint,
        )

        if (selected) {
            haloPaint.color = (color and 0x00FFFFFF) or 0x33000000
            canvas.drawCircle(x, centerY, radius * 1.9f, haloPaint)
        }

        path.reset()
        path.addCircle(x, centerY, radius, Path.Direction.CW)
        val wing = radius * 0.64f
        path.moveTo(x - wing, centerY + radius * 0.55f)
        path.lineTo(x, y)
        path.lineTo(x + wing, centerY + radius * 0.55f)
        path.close()

        fillPaint.color = color
        canvas.drawPath(path, fillPaint)

        ringPaint.strokeWidth = 2.2f * density
        canvas.drawCircle(x, centerY, radius - ringPaint.strokeWidth / 2f, ringPaint)

        textPaint.textSize = radius * if (label.length > 1) 0.92f else 1.15f
        val metrics = textPaint.fontMetrics
        val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(label, x, baseline, textPaint)
    }

    private fun pinLabel(carLabel: String): String {
        val compact = carLabel.trim()
            .filter { it.isLetterOrDigit() }
            .uppercase()
        return compact.take(2).ifEmpty { "?" }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val selectedId = selectedIdProvider()
        var best: FamilySpot? = null
        var bestDistance = PIN_TOUCH_RADIUS_DP * density

        spotsProvider().forEach { spot ->
            mapView.projection.toPixels(GeoPoint(spot.latitude, spot.longitude), point)
            val dx = point.x.toFloat() - e.x
            val dy = (point.y.toFloat() - PIN_HEIGHT_DP * density * 0.55f) - e.y
            val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (distance < bestDistance) {
                bestDistance = distance
                best = spot
            }
        }

        val hit = best
        if (hit != null) {
            onSelect(hit)
            mapView.invalidate()
            return true
        }
        if (selectedId != null) {
            onSelect(null)
            mapView.invalidate()
            return true
        }
        return false
    }

    private companion object {
        const val PIN_RADIUS_DP = 10f
        const val PIN_HEIGHT_DP = 29f
        const val PIN_TOUCH_RADIUS_DP = 30f
    }
}

private data class DistanceBearing(
    val meters: Float,
    val bearing: Float,
)

private const val DEFAULT_ZOOM = 6.0
private const val FOCUS_ZOOM = 17.0
private const val LOCATION_POLL_MS = 1_000L
private const val CAMERA_UPDATE_INTERVAL_MS = 350L
