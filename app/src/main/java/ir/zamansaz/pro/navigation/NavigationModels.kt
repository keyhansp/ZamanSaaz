package ir.zamansaz.pro.navigation

data class GeoCoordinate(
    val lat: Double,
    val lng: Double
)

enum class NavTravelMode(
    val persianLabel: String,
    val neshanType: String,
    val osrmProfile: String
) {
    CAR("خودرو", "car", "driving"),
    MOTORCYCLE("موتور", "motorcycle", "driving"),
    WALK("پیاده", "car", "foot")
}

data class NavPlace(
    val title: String,
    val address: String,
    val category: String = "",
    val lat: Double,
    val lng: Double,
    val distanceMeters: Double? = null
)

data class NavSavedPlace(
    val id: String,
    val label: String,
    val type: String, // HOME, WORK, FAVORITE
    val address: String,
    val lat: Double,
    val lng: Double
)

data class NavStep(
    val instruction: String,
    val maneuver: String, // left, right, slight_left, slight_right, uturn, roundabout, straight, arrive
    val distanceMeters: Double,
    val durationSeconds: Double,
    val startLat: Double,
    val startLng: Double,
    val streetName: String = ""
)

data class NavRouteOption(
    val id: Int,
    val summary: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val points: List<GeoCoordinate>,
    val steps: List<NavStep>,
    val provider: String, // "NESHAN" or "OSRM"
    val hasLiveTraffic: Boolean
)

data class NavSpeedCamera(
    val lat: Double,
    val lng: Double,
    val maxSpeed: String = ""
)

data class NavUiState(
    val neshanApiKey: String = "",
    val travelMode: NavTravelMode = NavTravelMode.CAR,
    val avoidTrafficZone: Boolean = false,
    val avoidOddEvenZone: Boolean = false,
    val isDarkMap: Boolean = true,
    val voiceEnabled: Boolean = true,
    val followUser: Boolean = true,
    val showSpeedCameras: Boolean = true,
    val hasLocationPermission: Boolean = false,
    val userLocation: GeoCoordinate? = null,
    val userSpeedKmh: Int = 0,
    val userBearing: Float = 0f,
    val gpsAccuracyMeters: Float = 0f,
    val searchQuery: String = "",
    val searchResults: List<NavPlace> = emptyList(),
    val isSearching: Boolean = false,
    val selectedDestination: NavPlace? = null,
    val routes: List<NavRouteOption> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val isRouting: Boolean = false,
    val isNavigating: Boolean = false,
    val currentStepIndex: Int = 0,
    val distanceToNextTurnMeters: Double = 0.0,
    val remainingDistanceMeters: Double = 0.0,
    val remainingDurationSeconds: Double = 0.0,
    val speedCameras: List<NavSpeedCamera> = emptyList(),
    val savedPlaces: List<NavSavedPlace> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val keyTestResult: String? = null
) {
    val activeRoute: NavRouteOption?
        get() = routes.getOrNull(selectedRouteIndex) ?: routes.firstOrNull()

    val currentStep: NavStep?
        get() = activeRoute?.steps?.getOrNull(currentStepIndex)

    val usingNeshan: Boolean
        get() = neshanApiKey.isNotBlank()
}
