package ir.zamansaz.pro.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import ir.zamansaz.pro.navigation.*
import ir.zamansaz.pro.ui.theme.AmberWarm
import ir.zamansaz.pro.ui.theme.RoseAlert
import ir.zamansaz.pro.ui.theme.TealDeep
import ir.zamansaz.pro.ui.theme.TealNeon
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val CartoDarkTileSource = object : OnlineTileSourceBase(
    "CartoDBDarkMatter",
    0,
    19,
    256,
    ".png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/dark_all/",
        "https://b.basemaps.cartocdn.com/dark_all/",
        "https://c.basemaps.cartocdn.com/dark_all/"
    )
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        return baseUrl +
            MapTileIndex.getZoom(pMapTileIndex) + "/" +
            MapTileIndex.getX(pMapTileIndex) + "/" +
            MapTileIndex.getY(pMapTileIndex) + mImageFilenameEnding
    }
}

@Composable
fun ZurvanNavigationFullScreen(
    navVm: NavigationViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val state by navVm.state.collectAsState()
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showSavePlaceDialog by remember { mutableStateOf(false) }
    var showStepsSheet by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        val granted = res[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            res[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        navVm.setLocationPermission(granted)
    }

    LaunchedEffect(Unit) {
        Configuration.getInstance().apply {
            userAgentValue = "Zurvan-Android-Nav/28.0"
            osmdroidBasePath = File(context.cacheDir, "osmdroid")
            osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
        }
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) {
            navVm.setLocationPermission(true)
        } else {
            permLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!navVm.state.value.isNavigating) {
                navVm.stopLocationUpdates()
            }
        }
    }

    BackHandler {
        when {
            showSettingsDialog -> showSettingsDialog = false
            showSavePlaceDialog -> showSavePlaceDialog = false
            showStepsSheet -> showStepsSheet = false
            state.isNavigating -> navVm.stopNavigation()
            state.selectedDestination != null -> navVm.clearDestination()
            else -> onClose()
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // ─── Interactive Live Map (osmdroid + Offline Tile Cache + Day/Night) ───
                ZurvanOsmMapCanvas(
                    state = state,
                    onTapMap = { lat, lng -> navVm.pickPointOnMap(lat, lng) },
                    onUserDraggedMap = { navVm.setFollowUser(false) }
                )

                // ─── Top Bar: Turn-by-Turn HUD (when navigating) OR Search Bar (when browsing) ───
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.isNavigating) {
                        TurnByTurnHudBanner(
                            step = state.currentStep,
                            distanceToTurnMeters = state.distanceToNextTurnMeters,
                            voiceEnabled = state.voiceEnabled,
                            onToggleVoice = { navVm.toggleVoice() },
                            onToggleSteps = { showStepsSheet = !showStepsSheet }
                        )
                    } else {
                        NavSearchBarHeader(
                            query = state.searchQuery,
                            isSearching = state.isSearching,
                            usingNeshan = state.usingNeshan,
                            onQueryChange = { navVm.updateSearchQuery(it) },
                            onSubmit = { navVm.submitSearchNow() },
                            onClear = { navVm.clearDestination() },
                            onOpenSettings = { showSettingsDialog = true },
                            onClose = onClose
                        )

                        // Quick Saved Places Row (Home / Work / Favorites)
                        if (state.savedPlaces.isNotEmpty() && state.searchResults.isEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.savedPlaces.forEach { saved ->
                                    AssistChip(
                                        onClick = {
                                            navVm.selectPlace(
                                                NavPlace(
                                                    title = saved.label,
                                                    address = saved.address,
                                                    lat = saved.lat,
                                                    lng = saved.lng
                                                )
                                            )
                                        },
                                        label = { Text(saved.label, fontSize = 12.sp) },
                                        leadingIcon = {
                                            Icon(
                                                when (saved.type) {
                                                    "HOME" -> Icons.Rounded.Home
                                                    "WORK" -> Icons.Rounded.Work
                                                    else -> Icons.Rounded.Bookmark
                                                },
                                                null,
                                                Modifier.size(16.dp),
                                                tint = TealNeon
                                            )
                                        },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = Color(0xE6111827),
                                            labelColor = Color.White
                                        )
                                    )
                                }
                            }
                        }

                        // Search Results Dropdown
                        if (state.searchResults.isNotEmpty()) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 320.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xF5111827)),
                                elevation = CardDefaults.cardElevation(8.dp)
                            ) {
                                LazyColumn {
                                    items(state.searchResults) { place ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { navVm.selectPlace(place) }
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Place, null, tint = TealNeon, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    place.title,
                                                    color = Color.White,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (place.address.isNotBlank()) {
                                                    Text(
                                                        place.address,
                                                        color = Color(0xFF9CA3AF),
                                                        fontSize = 11.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            place.distanceMeters?.let { d ->
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    formatPersianDistance(d),
                                                    color = AmberWarm,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                    }
                                }
                            }
                        }
                    }

                    // Status / Error Banner
                    state.errorMessage?.let { err ->
                        Surface(
                            color = RoseAlert.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                err,
                                color = Color.White,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                    state.statusMessage?.let { msg ->
                        if (state.errorMessage == null) {
                            Surface(
                                color = Color(0xDD0F172A),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    msg,
                                    color = TealNeon,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // ─── Floating Side Controls (Speedometer + Recenter + Day/Night) ───
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Live Speedometer Pill
                    Surface(
                        shape = CircleShape,
                        color = Color(0xE60F172A),
                        shadowElevation = 6.dp,
                        modifier = Modifier.size(56.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "${state.userSpeedKmh}",
                                color = if (state.userSpeedKmh > 110) RoseAlert else TealNeon,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text("km/h", color = Color(0xFF9CA3AF), fontSize = 8.sp)
                        }
                    }

                    SmallFloatingActionButton(
                        onClick = { navVm.setFollowUser(true) },
                        containerColor = if (state.followUser) TealNeon else Color(0xE6111827),
                        contentColor = if (state.followUser) Color.Black else Color.White
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = "موقعیت من")
                    }

                    SmallFloatingActionButton(
                        onClick = { navVm.toggleDarkMap() },
                        containerColor = Color(0xE6111827),
                        contentColor = AmberWarm
                    ) {
                        Icon(
                            if (state.isDarkMap) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "تغییر نقشه روز و شب"
                        )
                    }
                }

                // ─── Bottom Sheet: Route Planner / Active Navigation Footer ───
                if (state.isNavigating) {
                    ActiveNavigationBottomCard(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(12.dp),
                        remainingDistanceMeters = state.remainingDistanceMeters,
                        remainingDurationSeconds = state.remainingDurationSeconds,
                        hasLiveTraffic = state.activeRoute?.hasLiveTraffic == true,
                        onStop = { navVm.stopNavigation() }
                    )
                } else if (state.selectedDestination != null) {
                    RoutePreviewBottomCard(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(12.dp),
                        state = state,
                        onSelectMode = { navVm.setTravelMode(it) },
                        onSelectRoute = { navVm.selectRouteIndex(it) },
                        onStartNav = { navVm.startNavigation() },
                        onSavePlace = { showSavePlaceDialog = true },
                        onClear = { navVm.clearDestination() }
                    )
                } else {
                    // Subtle hint pill when no destination selected
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 18.dp),
                        color = Color(0xDD0F172A),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Navigation, null, tint = TealNeon, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "مقصد را جستجو کنید یا روی نقشه لمس طولانی بزنید",
                                color = Color.White,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        // ─── Turn-by-Turn Full Steps List Dialog ───
        if (showStepsSheet && state.activeRoute != null) {
            val steps = state.activeRoute!!.steps
            AlertDialog(
                onDismissRequest = { showStepsSheet = false },
                title = { Text("مراحل مسیر (${steps.size} گام)", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                text = {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(steps.size) { idx ->
                            val st = steps[idx]
                            val isCurrent = idx == state.currentStepIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isCurrent) TealDeep.copy(alpha = 0.25f) else Color.Transparent)
                                    .padding(vertical = 8.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(maneuverIcon(st.maneuver), null, tint = if (isCurrent) TealNeon else Color.Gray, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(st.instruction, fontSize = 13.sp, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal)
                                    Text(formatPersianDistance(st.distanceMeters), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showStepsSheet = false }) { Text("بستن") }
                }
            )
        }

        // ─── Save Place Dialog (Home / Work / Favorite) ───
        if (showSavePlaceDialog && state.selectedDestination != null) {
            val dest = state.selectedDestination!!
            var label by remember(dest) { mutableStateOf(dest.title) }
            var type by remember { mutableStateOf("FAVORITE") }
            AlertDialog(
                onDismissRequest = { showSavePlaceDialog = false },
                title = { Text("ذخیره مکان", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = label,
                            onValueChange = { label = it },
                            label = { Text("نام مکان") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = type == "HOME",
                                onClick = { type = "HOME"; if (label == dest.title) label = "خانه" },
                                label = { Text("خانه") },
                                leadingIcon = { Icon(Icons.Rounded.Home, null, Modifier.size(16.dp)) }
                            )
                            FilterChip(
                                selected = type == "WORK",
                                onClick = { type = "WORK"; if (label == dest.title) label = "محل کار" },
                                label = { Text("محل کار") },
                                leadingIcon = { Icon(Icons.Rounded.Work, null, Modifier.size(16.dp)) }
                            )
                            FilterChip(
                                selected = type == "FAVORITE",
                                onClick = { type = "FAVORITE" },
                                label = { Text("علاقه‌مندی") }
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        navVm.savePlace(label, type, dest)
                        showSavePlaceDialog = false
                    }) { Text("ذخیره") }
                },
                dismissButton = {
                    TextButton(onClick = { showSavePlaceDialog = false }) { Text("انصراف") }
                }
            )
        }

        // ─── Neshan API & Navigation Settings Dialog ───
        if (showSettingsDialog) {
            NeshanSettingsDialog(
                state = state,
                onTestKey = { navVm.testNeshanKey(it) },
                onSave = { key, avoidTraffic, avoidOddEven, showCams ->
                    navVm.saveNeshanSettings(key, avoidTraffic, avoidOddEven, showCams)
                    showSettingsDialog = false
                },
                onDeleteSaved = { navVm.deleteSavedPlace(it) },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}

@Composable
private fun ZurvanOsmMapCanvas(
    state: NavUiState,
    onTapMap: (Double, Double) -> Unit,
    onUserDraggedMap: () -> Unit
) {
    val mapViewRef = remember { mutableStateOf<MapView?>(null) }
    val initialCenter = state.userLocation ?: GeoCoordinate(36.2605, 59.6168)

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(if (state.isDarkMap) CartoDarkTileSource else TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                controller.setZoom(15.0)
                controller.setCenter(GeoPoint(initialCenter.lat, initialCenter.lng))
                setOnTouchListener { _, event ->
                    if (event.action == android.view.MotionEvent.ACTION_MOVE) {
                        onUserDraggedMap()
                    }
                    false
                }
                mapViewRef.value = this
            }
        },
        update = { mapView ->
            val desiredSource = if (state.isDarkMap) CartoDarkTileSource else TileSourceFactory.MAPNIK
            if (mapView.tileProvider.tileSource.name() != desiredSource.name()) {
                mapView.setTileSource(desiredSource)
            }

            // Rebuild overlays cleanly
            mapView.overlays.clear()

            // 1. Tap / Long-press listener
            mapView.overlays.add(
                MapEventsOverlay(object : MapEventsReceiver {
                    override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
                    override fun longPressHelper(p: GeoPoint?): Boolean {
                        if (p != null) onTapMap(p.latitude, p.longitude)
                        return true
                    }
                })
            )

            // 2. Alternative Routes (muted) + Active Route (TealNeon)
            state.routes.forEachIndexed { idx, route ->
                if (idx != state.selectedRouteIndex && route.points.size >= 2) {
                    val altLine = Polyline(mapView).apply {
                        setPoints(route.points.map { GeoPoint(it.lat, it.lng) })
                        outlinePaint.color = AndroidColor.parseColor("#64748B")
                        outlinePaint.strokeWidth = 10f
                    }
                    mapView.overlays.add(altLine)
                }
            }
            state.activeRoute?.let { active ->
                if (active.points.size >= 2) {
                    val mainLine = Polyline(mapView).apply {
                        setPoints(active.points.map { GeoPoint(it.lat, it.lng) })
                        outlinePaint.color = AndroidColor.parseColor("#00E5CC")
                        outlinePaint.strokeWidth = 15f
                    }
                    mapView.overlays.add(mainLine)
                }
            }

            // 3. Speed Cameras along route
            if (state.showSpeedCameras) {
                state.speedCameras.forEach { cam ->
                    val m = Marker(mapView).apply {
                        position = GeoPoint(cam.lat, cam.lng)
                        title = if (cam.maxSpeed.isNotBlank()) "دوربین سرعت (${cam.maxSpeed} km/h)" else "دوربین کنترل سرعت"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    }
                    mapView.overlays.add(m)
                }
            }

            // 4. Destination Marker
            state.selectedDestination?.let { dest ->
                val destMarker = Marker(mapView).apply {
                    position = GeoPoint(dest.lat, dest.lng)
                    title = dest.title
                    snippet = dest.address
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                }
                mapView.overlays.add(destMarker)
            }

            // 5. User GPS Location Marker
            state.userLocation?.let { u ->
                val uMarker = Marker(mapView).apply {
                    position = GeoPoint(u.lat, u.lng)
                    title = "موقعیت شما"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                }
                mapView.overlays.add(uMarker)
                if (state.followUser) {
                    mapView.controller.animateTo(GeoPoint(u.lat, u.lng))
                    if (state.isNavigating) {
                        if (mapView.zoomLevelDouble < 16.5) mapView.controller.setZoom(17.0)
                        mapView.mapOrientation = -state.userBearing
                    } else {
                        mapView.mapOrientation = 0f
                    }
                }
            } ?: run {
                state.selectedDestination?.let { d ->
                    mapView.controller.animateTo(GeoPoint(d.lat, d.lng))
                }
            }

            mapView.invalidate()
        }
    )
}

@Composable
private fun NavSearchBarHeader(
    query: String,
    isSearching: Boolean,
    usingNeshan: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xF0111827),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.ArrowForward, contentDescription = "بازگشت", tint = Color.White)
            }
            TextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        if (usingNeshan) "جستجو در نقشه نشان..." else "جستجوی مقصد (OSM / نشان)...",
                        fontSize = 13.sp,
                        color = Color(0xFF9CA3AF)
                    )
                },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.weight(1f)
            )
            if (isSearching) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TealNeon)
                Spacer(Modifier.width(6.dp))
            } else if (query.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Close, null, tint = Color(0xFF9CA3AF), modifier = Modifier.size(18.dp))
                }
            }
            Surface(
                color = if (usingNeshan) TealNeon.copy(alpha = 0.2f) else AmberWarm.copy(alpha = 0.2f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.clickable { onOpenSettings() }
            ) {
                Text(
                    if (usingNeshan) "نشان" else "OSM",
                    color = if (usingNeshan) TealNeon else AmberWarm,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = "تنظیمات نشان", tint = Color.White)
            }
        }
    }
}

@Composable
private fun TurnByTurnHudBanner(
    step: NavStep?,
    distanceToTurnMeters: Double,
    voiceEnabled: Boolean,
    onToggleVoice: () -> Unit,
    onToggleSteps: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xF50B4F4A),
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    maneuverIcon(step?.maneuver ?: "straight"),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    formatPersianDistance(distanceToTurnMeters),
                    color = TealNeon,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    step?.instruction ?: "مستقیم ادامه دهید",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onToggleVoice) {
                Icon(
                    if (voiceEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                    contentDescription = "صدا",
                    tint = Color.White
                )
            }
            IconButton(onClick = onToggleSteps) {
                Icon(Icons.Rounded.List, contentDescription = "مراحل", tint = Color.White)
            }
        }
    }
}

@Composable
private fun RoutePreviewBottomCard(
    modifier: Modifier,
    state: NavUiState,
    onSelectMode: (NavTravelMode) -> Unit,
    onSelectRoute: (Int) -> Unit,
    onStartNav: () -> Unit,
    onSavePlace: () -> Unit,
    onClear: () -> Unit
) {
    val dest = state.selectedDestination ?: return
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = Color(0xF5111827),
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(dest.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (dest.address.isNotBlank()) {
                        Text(dest.address, color = Color(0xFF9CA3AF), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = onSavePlace) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = "ذخیره مکان", tint = AmberWarm)
                }
                IconButton(onClick = onClear) {
                    Icon(Icons.Rounded.Close, contentDescription = "بستن", tint = Color(0xFF9CA3AF))
                }
            }

            // Travel Mode Selector (Car / Motorcycle / Walk)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NavTravelMode.values().forEach { mode ->
                    val selected = state.travelMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectMode(mode) },
                        label = { Text(mode.persianLabel, fontSize = 12.sp) },
                        leadingIcon = {
                            Icon(
                                when (mode) {
                                    NavTravelMode.CAR -> Icons.Rounded.DirectionsCar
                                    NavTravelMode.MOTORCYCLE -> Icons.Rounded.TwoWheeler
                                    NavTravelMode.WALK -> Icons.Rounded.DirectionsWalk
                                },
                                null,
                                Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            if (state.isRouting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TealNeon)
                    Spacer(Modifier.width(10.dp))
                    Text("در حال محاسبه بهترین مسیر...", color = Color.White, fontSize = 13.sp)
                }
            } else if (state.routes.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.routes.forEachIndexed { idx, r ->
                        val selected = idx == state.selectedRouteIndex
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) TealNeon.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            modifier = Modifier.clickable { onSelectRoute(idx) }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        formatPersianDuration(r.durationSeconds),
                                        color = if (selected) TealNeon else Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (r.hasLiveTraffic) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.Rounded.Traffic, null, tint = AmberWarm, modifier = Modifier.size(14.dp))
                                    }
                                }
                                Text(
                                    "${formatPersianDistance(r.distanceMeters)} • ${r.summary}",
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onStartNav,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TealNeon, contentColor = Color.Black)
                ) {
                    Icon(Icons.Rounded.Navigation, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("شروع مسیریابی", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun ActiveNavigationBottomCard(
    modifier: Modifier,
    remainingDistanceMeters: Double,
    remainingDurationSeconds: Double,
    hasLiveTraffic: Boolean,
    onStop: () -> Unit
) {
    val etaText = remember(remainingDurationSeconds) {
        val arrivalMs = System.currentTimeMillis() + (remainingDurationSeconds * 1000).toLong()
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(arrivalMs))
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xF5111827),
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        formatPersianDuration(remainingDurationSeconds),
                        color = TealNeon,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (hasLiveTraffic) {
                        Spacer(Modifier.width(6.dp))
                        Text("ترافیک زنده", color = AmberWarm, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    "${formatPersianDistance(remainingDistanceMeters)} باقیمانده • رسیدن $etaText",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp
                )
            }
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = RoseAlert, contentColor = Color.White),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("پایان", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun NeshanSettingsDialog(
    state: NavUiState,
    onTestKey: (String) -> Unit,
    onSave: (String, Boolean, Boolean, Boolean) -> Unit,
    onDeleteSaved: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var apiKey by remember(state.neshanApiKey) { mutableStateOf(state.neshanApiKey) }
    var avoidTraffic by remember(state.avoidTrafficZone) { mutableStateOf(state.avoidTrafficZone) }
    var avoidOddEven by remember(state.avoidOddEvenZone) { mutableStateOf(state.avoidOddEvenZone) }
    var showCameras by remember(state.showSpeedCameras) { mutableStateOf(state.showSpeedCameras) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تنظیمات مسیریاب نشان", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        "با وارد کردن کلید رایگان API نشان (از platform.neshan.org)، جستجوی فارسی دقیق ایران و مسیریابی با ترافیک زنده فعال می‌شود. بدون کلید، موتور رایگان OSM/OSRM فعال است.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item {
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("کلید سرویس نشان (Service API Key)") },
                        placeholder = { Text("service.xxxxxxxxxxxx") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = { onTestKey(apiKey) }) {
                            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تست کلید نشان", fontSize = 12.sp)
                        }
                        if (apiKey.isNotBlank()) {
                            TextButton(onClick = { apiKey = "" }) {
                                Text("پاک کردن", color = RoseAlert, fontSize = 12.sp)
                            }
                        }
                    }
                    state.keyTestResult?.let { msg ->
                        Text(msg, fontSize = 11.sp, color = TealNeon, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("پرهیز از طرح ترافیک (نشان)", fontSize = 13.sp)
                        Switch(checked = avoidTraffic, onCheckedChange = { avoidTraffic = it })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("پرهیز از طرح زوج و فرد (نشان)", fontSize = 13.sp)
                        Switch(checked = avoidOddEven, onCheckedChange = { avoidOddEven = it })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("هشدار دوربین‌های ثابت (OSM)", fontSize = 13.sp)
                        Switch(checked = showCameras, onCheckedChange = { showCameras = it })
                    }
                }
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text("مشخصات اپ برای پنل توسعه‌دهندگان نشان:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("Package: ir.zamansaz.pro", fontSize = 10.sp)
                            Text("SHA-1: E3:2F:12:80:50:7B:DC:85:0B:A3:84:FE:55:FA:61:78:13:2A:B5:75", fontSize = 9.sp)
                        }
                    }
                }
                if (state.savedPlaces.isNotEmpty()) {
                    item {
                        Text("مکان‌های ذخیره شده", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    items(state.savedPlaces) { sp ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(sp.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(sp.address, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onDeleteSaved(sp.id) }) {
                                Icon(Icons.Rounded.Delete, null, tint = RoseAlert, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(apiKey, avoidTraffic, avoidOddEven, showCameras) }) {
                Text("ذخیره تنظیمات")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

private fun maneuverIcon(maneuver: String): ImageVector = when (maneuver) {
    "left" -> Icons.Rounded.TurnLeft
    "right" -> Icons.Rounded.TurnRight
    "slight_left" -> Icons.Rounded.TurnSlightLeft
    "slight_right" -> Icons.Rounded.TurnSlightRight
    "uturn" -> Icons.Rounded.UTurnLeft
    "roundabout" -> Icons.Rounded.RoundaboutRight
    "arrive" -> Icons.Rounded.Flag
    else -> Icons.Rounded.Straight
}

private fun formatPersianDistance(meters: Double): String {
    return if (meters >= 1000.0) {
        val km = meters / 1000.0
        "${"%.1f".format(km)} کیلومتر"
    } else {
        "${meters.roundToInt().coerceAtLeast(0)} متر"
    }
}

private fun formatPersianDuration(seconds: Double): String {
    val totalMin = (seconds / 60.0).roundToInt().coerceAtLeast(1)
    val h = totalMin / 60
    val m = totalMin % 60
    return if (h > 0) "$h ساعت و $m دقیقه" else "$m دقیقه"
}
