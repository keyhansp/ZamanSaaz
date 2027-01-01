package ir.zamansaz.pro.navigation

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

class NavigationViewModel(app: Application) : AndroidViewModel(app), TextToSpeech.OnInitListener {
    private val prefs = app.getSharedPreferences("zurvan_nav_prefs", Context.MODE_PRIVATE)
    private val locationManager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<NavUiState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var locationActive = false
    private var lastRerouteElapsedMs = 0L
    private var lastAnnouncedKey = ""
    private var alertedCameraKeys = HashSet<String>()

    // Default map reference point (Iran center / Mashhad-Tehran fallback only if GPS has no fix yet)
    private val fallbackCenter = GeoCoordinate(36.2605, 59.6168)

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            onNewLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    init {
        try {
            tts = TextToSpeech(app.applicationContext, this)
        } catch (_: Exception) {
            tts = null
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val faRes = tts?.setLanguage(Locale("fa", "IR"))
            ttsReady = faRes != TextToSpeech.LANG_MISSING_DATA && faRes != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) {
                tts?.setLanguage(Locale.US)
                ttsReady = true
            }
        }
    }

    private fun loadInitialState(): NavUiState {
        return NavUiState(
            neshanApiKey = prefs.getString("neshan_api_key", "") ?: "",
            avoidTrafficZone = prefs.getBoolean("avoid_traffic_zone", false),
            avoidOddEvenZone = prefs.getBoolean("avoid_odd_even_zone", false),
            isDarkMap = prefs.getBoolean("is_dark_map", true),
            voiceEnabled = prefs.getBoolean("voice_enabled", true),
            showSpeedCameras = prefs.getBoolean("show_speed_cameras", true),
            savedPlaces = loadSavedPlaces()
        )
    }

    private fun loadSavedPlaces(): List<NavSavedPlace> {
        val raw = prefs.getString("saved_places_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<NavSavedPlace>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    NavSavedPlace(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        label = o.optString("label", "مکان ذخیره"),
                        type = o.optString("type", "FAVORITE"),
                        address = o.optString("address", ""),
                        lat = o.optDouble("lat", 0.0),
                        lng = o.optDouble("lng", 0.0)
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistSavedPlaces(list: List<NavSavedPlace>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("label", p.label)
                    .put("type", p.type)
                    .put("address", p.address)
                    .put("lat", p.lat)
                    .put("lng", p.lng)
            )
        }
        prefs.edit().putString("saved_places_json", arr.toString()).apply()
    }

    fun setLocationPermission(granted: Boolean) {
        _state.update { it.copy(hasLocationPermission = granted) }
        if (granted) startLocationUpdates()
    }

    @SuppressLint("MissingPermission")
    fun startLocationUpdates() {
        if (locationActive || !_state.value.hasLocationPermission) return
        try {
            val lastGps = runCatching { locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            val lastNet = runCatching { locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
            val bestLast = when {
                lastGps != null && lastNet != null -> if (lastGps.time >= lastNet.time) lastGps else lastNet
                else -> lastGps ?: lastNet
            }
            bestLast?.let { onNewLocation(it) }

            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 2f, locationListener)
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 10f, locationListener)
            }
            locationActive = true
        } catch (_: Exception) {}
    }

    fun stopLocationUpdates() {
        if (!locationActive) return
        try {
            locationManager.removeUpdates(locationListener)
        } catch (_: Exception) {}
        locationActive = false
    }

    private fun onNewLocation(loc: Location) {
        val coord = GeoCoordinate(loc.latitude, loc.longitude)
        val speedKmh = if (loc.hasSpeed()) (loc.speed * 3.6f).roundToInt().coerceAtLeast(0) else 0
        val bearing = if (loc.hasBearing() && speedKmh >= 4) loc.bearing else _state.value.userBearing
        _state.update {
            it.copy(
                userLocation = coord,
                userSpeedKmh = speedKmh,
                userBearing = bearing,
                gpsAccuracyMeters = loc.accuracy
            )
        }
        if (_state.value.isNavigating) {
            updateActiveNavigationProgress(coord)
        }
    }

    private fun updateActiveNavigationProgress(pos: GeoCoordinate) {
        val st = _state.value
        val route = st.activeRoute ?: return
        val dest = st.selectedDestination ?: return

        // 1. Check arrival (< 35m from destination)
        val distToDest = NavigationEngine.haversineMeters(pos.lat, pos.lng, dest.lat, dest.lng)
        if (distToDest <= 35.0) {
            speakPersian("به مقصد رسیدید.")
            _state.update {
                it.copy(
                    isNavigating = false,
                    remainingDistanceMeters = 0.0,
                    remainingDurationSeconds = 0.0,
                    statusMessage = "به مقصد رسیدید!"
                )
            }
            return
        }

        // 2. Auto-Reroute if off-route > 70m (with 12s cooldown)
        val offRouteMeters = NavigationEngine.minDistanceToRouteMeters(pos, route.points)
        val now = SystemClock.elapsedRealtime()
        if (offRouteMeters > 70.0 && (now - lastRerouteElapsedMs) > 12_000L && !st.isRouting) {
            lastRerouteElapsedMs = now
            speakPersian("خروج از مسیر؛ در حال مسیریابی مجدد.")
            _state.update { it.copy(statusMessage = "در حال مسیریابی مجدد...") }
            calculateRouteTo(dest, autoStartNav = true)
            return
        }

        // 3. Advance Turn-by-Turn step & compute distance to next maneuver
        val steps = route.steps
        var stepIdx = st.currentStepIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
        if (steps.isNotEmpty()) {
            // Look ahead up to 3 steps to see if user already reached a subsequent turn point
            val maxLook = (stepIdx + 3).coerceAtMost(steps.lastIndex)
            for (cand in (stepIdx + 1)..maxLook) {
                val dCand = NavigationEngine.haversineMeters(pos.lat, pos.lng, steps[cand].startLat, steps[cand].startLng)
                if (dCand < 30.0) {
                    stepIdx = cand
                    break
                }
            }
            val nextStep = steps.getOrNull(stepIdx + 1)
            val distToTurn = if (nextStep != null) {
                NavigationEngine.haversineMeters(pos.lat, pos.lng, nextStep.startLat, nextStep.startLng)
            } else {
                distToDest
            }

            // Remaining distance & ETA estimation
            var remDist = distToTurn
            var remDur = 0.0
            for (i in (stepIdx + 1) until steps.size) {
                remDist += steps[i].distanceMeters
                remDur += steps[i].durationSeconds
            }
            val avgSpeedMps = if (route.durationSeconds > 0) (route.distanceMeters / route.durationSeconds).coerceAtLeast(3.0) else 10.0
            remDur += distToTurn / avgSpeedMps

            _state.update {
                it.copy(
                    currentStepIndex = stepIdx,
                    distanceToNextTurnMeters = distToTurn,
                    remainingDistanceMeters = remDist.coerceAtLeast(distToDest),
                    remainingDurationSeconds = remDur.coerceAtLeast(10.0)
                )
            }

            // Voice Guidance triggers (300m warning & 70m immediate turn)
            val announceTarget = nextStep ?: steps[stepIdx]
            if (distToTurn in 220.0..320.0) {
                val key = "${stepIdx}_300"
                if (lastAnnouncedKey != key) {
                    lastAnnouncedKey = key
                    speakPersian("در ۳۰۰ متر آینده، ${announceTarget.instruction}")
                }
            } else if (distToTurn <= 80.0) {
                val key = "${stepIdx}_now"
                if (lastAnnouncedKey != key) {
                    lastAnnouncedKey = key
                    speakPersian(announceTarget.instruction)
                }
            }
        }

        // 4. Speed camera proximity alert (within 250m)
        if (st.showSpeedCameras && st.speedCameras.isNotEmpty()) {
            for (cam in st.speedCameras) {
                val camKey = "${cam.lat}_${cam.lng}"
                if (!alertedCameraKeys.contains(camKey)) {
                    val dCam = NavigationEngine.haversineMeters(pos.lat, pos.lng, cam.lat, cam.lng)
                    if (dCam <= 250.0) {
                        alertedCameraKeys.add(camKey)
                        val spdText = if (cam.maxSpeed.isNotBlank()) " با محدودیت ${cam.maxSpeed} کیلومتر" else ""
                        speakPersian("توجه، دوربین کنترل سرعت در پیش رو$spdText.")
                        _state.update { it.copy(statusMessage = "دوربین کنترل سرعت در پیش رو$spdText") }
                        break
                    }
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query, errorMessage = null) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _state.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(380L)
            performSearch(query)
        }
    }

    fun submitSearchNow() {
        val q = _state.value.searchQuery.trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch { performSearch(q) }
    }

    private suspend fun performSearch(query: String) {
        _state.update { it.copy(isSearching = true, errorMessage = null) }
        val near = _state.value.userLocation ?: fallbackCenter
        val key = _state.value.neshanApiKey
        val results = withContext(Dispatchers.IO) {
            NavigationEngine.searchPlaces(query, near, key)
        }
        _state.update {
            it.copy(
                searchResults = results,
                isSearching = false,
                errorMessage = if (results.isEmpty()) "نتیجه‌ای برای «$query» پیدا نشد." else null
            )
        }
    }

    fun selectPlace(place: NavPlace) {
        _state.update {
            it.copy(
                selectedDestination = place,
                searchResults = emptyList(),
                searchQuery = place.title,
                followUser = false,
                errorMessage = null
            )
        }
        calculateRouteTo(place, autoStartNav = false)
    }

    fun pickPointOnMap(lat: Double, lng: Double) {
        val coord = GeoCoordinate(lat, lng)
        val placeholder = NavPlace("در حال یافتن آدرس...", "", "", lat, lng)
        _state.update {
            it.copy(
                selectedDestination = placeholder,
                searchResults = emptyList(),
                followUser = false,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                NavigationEngine.reverseGeocode(coord, _state.value.neshanApiKey)
            }
            _state.update { it.copy(selectedDestination = resolved) }
            calculateRouteTo(resolved, autoStartNav = false)
        }
    }

    fun setTravelMode(mode: NavTravelMode) {
        if (_state.value.travelMode == mode) return
        _state.update { it.copy(travelMode = mode) }
        _state.value.selectedDestination?.let { calculateRouteTo(it, autoStartNav = _state.value.isNavigating) }
    }

    fun calculateRouteTo(dest: NavPlace, autoStartNav: Boolean) {
        val origin = _state.value.userLocation ?: fallbackCenter
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            _state.update { it.copy(isRouting = true, errorMessage = null) }
            val st = _state.value
            val routes = withContext(Dispatchers.IO) {
                NavigationEngine.calculateRoutes(
                    origin = origin,
                    destination = GeoCoordinate(dest.lat, dest.lng),
                    mode = st.travelMode,
                    neshanApiKey = st.neshanApiKey,
                    avoidTrafficZone = st.avoidTrafficZone,
                    avoidOddEvenZone = st.avoidOddEvenZone
                )
            }
            if (routes.isEmpty()) {
                _state.update {
                    it.copy(
                        isRouting = false,
                        errorMessage = "محاسبه مسیر ممکن نشد. اتصال اینترنت یا کلید نشان را بررسی کنید."
                    )
                }
                return@launch
            }
            val first = routes.first()
            _state.update {
                it.copy(
                    routes = routes,
                    selectedRouteIndex = 0,
                    isRouting = false,
                    currentStepIndex = 0,
                    distanceToNextTurnMeters = first.steps.firstOrNull()?.distanceMeters ?: first.distanceMeters,
                    remainingDistanceMeters = first.distanceMeters,
                    remainingDurationSeconds = first.durationSeconds,
                    isNavigating = if (autoStartNav) true else it.isNavigating,
                    followUser = if (autoStartNav) true else it.followUser,
                    statusMessage = if (first.hasLiveTraffic) "مسیر با ترافیک زنده نشان محاسبه شد" else "مسیر با موتور رایگان OSM محاسبه شد"
                )
            }
            if (st.showSpeedCameras) {
                val cams = withContext(Dispatchers.IO) {
                    NavigationEngine.fetchSpeedCamerasAlongRoute(first.points)
                }
                _state.update { it.copy(speedCameras = cams) }
            }
        }
    }

    fun selectRouteIndex(index: Int) {
        val route = _state.value.routes.getOrNull(index) ?: return
        _state.update {
            it.copy(
                selectedRouteIndex = index,
                currentStepIndex = 0,
                distanceToNextTurnMeters = route.steps.firstOrNull()?.distanceMeters ?: route.distanceMeters,
                remainingDistanceMeters = route.distanceMeters,
                remainingDurationSeconds = route.durationSeconds
            )
        }
    }

    fun startNavigation() {
        val route = _state.value.activeRoute ?: return
        lastAnnouncedKey = ""
        alertedCameraKeys.clear()
        _state.update {
            it.copy(
                isNavigating = true,
                followUser = true,
                currentStepIndex = 0,
                distanceToNextTurnMeters = route.steps.firstOrNull()?.distanceMeters ?: route.distanceMeters,
                remainingDistanceMeters = route.distanceMeters,
                remainingDurationSeconds = route.durationSeconds,
                statusMessage = null
            )
        }
        val firstInstr = route.steps.firstOrNull()?.instruction ?: "مسیریابی آغاز شد"
        speakPersian("مسیریابی آغاز شد. $firstInstr")
    }

    fun stopNavigation() {
        _state.update {
            it.copy(
                isNavigating = false,
                statusMessage = null
            )
        }
    }

    fun clearDestination() {
        _state.update {
            it.copy(
                selectedDestination = null,
                routes = emptyList(),
                selectedRouteIndex = 0,
                isNavigating = false,
                speedCameras = emptyList(),
                searchQuery = "",
                searchResults = emptyList(),
                statusMessage = null,
                errorMessage = null
            )
        }
    }

    fun setFollowUser(follow: Boolean) {
        _state.update { it.copy(followUser = follow) }
    }

    fun toggleDarkMap() {
        val next = !_state.value.isDarkMap
        prefs.edit().putBoolean("is_dark_map", next).apply()
        _state.update { it.copy(isDarkMap = next) }
    }

    fun toggleVoice() {
        val next = !_state.value.voiceEnabled
        prefs.edit().putBoolean("voice_enabled", next).apply()
        _state.update { it.copy(voiceEnabled = next) }
    }

    fun saveNeshanSettings(
        apiKey: String,
        avoidTraffic: Boolean,
        avoidOddEven: Boolean,
        showCameras: Boolean
    ) {
        val cleanKey = apiKey.trim()
        prefs.edit()
            .putString("neshan_api_key", cleanKey)
            .putBoolean("avoid_traffic_zone", avoidTraffic)
            .putBoolean("avoid_odd_even_zone", avoidOddEven)
            .putBoolean("show_speed_cameras", showCameras)
            .apply()
        _state.update {
            it.copy(
                neshanApiKey = cleanKey,
                avoidTrafficZone = avoidTraffic,
                avoidOddEvenZone = avoidOddEven,
                showSpeedCameras = showCameras,
                keyTestResult = null
            )
        }
        _state.value.selectedDestination?.let { calculateRouteTo(it, autoStartNav = _state.value.isNavigating) }
    }

    fun testNeshanKey(apiKey: String) {
        viewModelScope.launch {
            _state.update { it.copy(keyTestResult = "در حال تست اتصال به سرور نشان...") }
            val (_, msg) = withContext(Dispatchers.IO) {
                NavigationEngine.testNeshanKey(apiKey)
            }
            _state.update { it.copy(keyTestResult = msg) }
        }
    }

    fun savePlace(label: String, type: String, place: NavPlace) {
        val current = _state.value.savedPlaces.toMutableList()
        if (type == "HOME" || type == "WORK") {
            current.removeAll { it.type == type }
        }
        current.add(
            0,
            NavSavedPlace(
                id = UUID.randomUUID().toString(),
                label = label.trim().ifBlank { place.title },
                type = type,
                address = place.address,
                lat = place.lat,
                lng = place.lng
            )
        )
        persistSavedPlaces(current)
        _state.update { it.copy(savedPlaces = current, statusMessage = "مکان «$label» ذخیره شد") }
    }

    fun deleteSavedPlace(id: String) {
        val updated = _state.value.savedPlaces.filterNot { it.id == id }
        persistSavedPlaces(updated)
        _state.update { it.copy(savedPlaces = updated) }
    }

    private fun speakPersian(text: String) {
        if (!_state.value.voiceEnabled || !ttsReady) return
        try {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "zurvan_nav_${System.currentTimeMillis()}")
        } catch (_: Exception) {}
    }

    override fun onCleared() {
        super.onCleared()
        stopLocationUpdates()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
    }
}
