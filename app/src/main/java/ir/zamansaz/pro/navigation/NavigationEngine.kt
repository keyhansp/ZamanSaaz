package ir.zamansaz.pro.navigation

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object NavigationEngine {
    private const val USER_AGENT = "Zurvan-Android-Nav/28.0 (ir.zamansaz.pro)"
    private const val TIMEOUT_MS = 12_000

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }

    fun testNeshanKey(apiKey: String): Pair<Boolean, String> {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) return false to "کلید خالی است."
        return try {
            val (code, _) = httpGet(
                "https://api.neshan.org/v5/reverse?lat=35.6892&lng=51.3890",
                mapOf("Api-Key" to trimmed)
            )
            when (code) {
                in 200..299 -> true to "اتصال به سرور نشان با موفقیت برقرار شد!"
                401, 403 -> false to "کلید API نشان نامعتبر است یا دسترسی Reverse/Direction فعال نیست (کد $code)."
                429 -> false to "سقف مجاز درخواست کلید نشان پر شده است (کد 429)."
                else -> false to "خطا در ارتباط با سرور نشان (کد $code)."
            }
        } catch (e: Exception) {
            false to "عدم دسترسی به اینترنت یا سرور نشان: ${e.localizedMessage ?: "خطای شبکه"}"
        }
    }

    fun searchPlaces(
        query: String,
        near: GeoCoordinate,
        neshanApiKey: String
    ): List<NavPlace> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val enc = URLEncoder.encode(q, "UTF-8")

        // 1. Primary: Official Neshan Search API (Iranian Persian POIs & Alleys)
        if (neshanApiKey.isNotBlank()) {
            try {
                val url = "https://api.neshan.org/v1/search?term=$enc&lat=${near.lat}&lng=${near.lng}"
                val (code, body) = httpGet(url, mapOf("Api-Key" to neshanApiKey.trim()))
                if (code in 200..299 && body.isNotBlank()) {
                    val root = JSONObject(body)
                    val items = root.optJSONArray("items") ?: JSONArray()
                    val out = ArrayList<NavPlace>(items.length())
                    for (i in 0 until items.length()) {
                        val it = items.optJSONObject(i) ?: continue
                        val loc = it.optJSONObject("location") ?: continue
                        val lat = loc.optDouble("y", Double.NaN)
                        val lng = loc.optDouble("x", Double.NaN)
                        if (lat.isNaN() || lng.isNaN()) continue
                        val title = it.optString("title", "").ifBlank { "مکان بدون نام" }
                        val region = it.optString("region", "")
                        val addr = it.optString("address", "").ifBlank { region }
                        val cat = it.optString("category", "")
                        val dist = haversineMeters(near.lat, near.lng, lat, lng)
                        out.add(NavPlace(title, addr, cat, lat, lng, dist))
                    }
                    if (out.isNotEmpty()) return out
                }
            } catch (_: Exception) {
                // Fall back seamlessly to OSM Photon/Nominatim
            }
        }

        // 2. Free Fallback A: Photon (Komoot OSM Fast Search)
        try {
            val url = "https://photon.komoot.io/api/?q=$enc&lat=${near.lat}&lon=${near.lng}&limit=10"
            val (code, body) = httpGet(url)
            if (code in 200..299 && body.isNotBlank()) {
                val root = JSONObject(body)
                val features = root.optJSONArray("features") ?: JSONArray()
                val out = ArrayList<NavPlace>(features.length())
                for (i in 0 until features.length()) {
                    val f = features.optJSONObject(i) ?: continue
                    val geom = f.optJSONObject("geometry") ?: continue
                    val coords = geom.optJSONArray("coordinates") ?: continue
                    if (coords.length() < 2) continue
                    val lng = coords.optDouble(0, Double.NaN)
                    val lat = coords.optDouble(1, Double.NaN)
                    if (lat.isNaN() || lng.isNaN()) continue
                    val props = f.optJSONObject("properties") ?: JSONObject()
                    val name = props.optString("name", "").ifBlank {
                        props.optString("street", "").ifBlank { props.optString("city", "مکان") }
                    }
                    val addrParts = listOfNotNull(
                        props.optString("city", "").takeIf { it.isNotBlank() },
                        props.optString("state", "").takeIf { it.isNotBlank() },
                        props.optString("street", "").takeIf { it.isNotBlank() && it != name }
                    )
                    val dist = haversineMeters(near.lat, near.lng, lat, lng)
                    out.add(
                        NavPlace(
                            title = name,
                            address = addrParts.joinToString("، ").ifBlank { props.optString("country", "") },
                            category = props.optString("osm_value", ""),
                            lat = lat,
                            lng = lng,
                            distanceMeters = dist
                        )
                    )
                }
                if (out.isNotEmpty()) return out
            }
        } catch (_: Exception) {}

        // 3. Free Fallback B: Nominatim OSM Search
        try {
            val url = "https://nominatim.openstreetmap.org/search?format=json&limit=8&accept-language=fa&q=$enc"
            val (code, body) = httpGet(url)
            if (code in 200..299 && body.isNotBlank()) {
                val arr = JSONArray(body)
                val out = ArrayList<NavPlace>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val lat = o.optString("lat").toDoubleOrNull() ?: continue
                    val lng = o.optString("lon").toDoubleOrNull() ?: continue
                    val disp = o.optString("display_name", "مکان")
                    val shortTitle = disp.substringBefore("،").substringBefore(",").trim().ifBlank { disp }
                    val dist = haversineMeters(near.lat, near.lng, lat, lng)
                    out.add(NavPlace(shortTitle, disp, o.optString("type", ""), lat, lng, dist))
                }
                return out
            }
        } catch (_: Exception) {}

        return emptyList()
    }

    fun reverseGeocode(coord: GeoCoordinate, neshanApiKey: String): NavPlace {
        // 1. Primary: Neshan v5 Reverse Geocoding
        if (neshanApiKey.isNotBlank()) {
            try {
                val url = "https://api.neshan.org/v5/reverse?lat=${coord.lat}&lng=${coord.lng}"
                val (code, body) = httpGet(url, mapOf("Api-Key" to neshanApiKey.trim()))
                if (code in 200..299 && body.isNotBlank()) {
                    val o = JSONObject(body)
                    val formatted = o.optString("formatted_address", "")
                    val routeName = o.optString("route_name", "")
                    val neighbourhood = o.optString("neighbourhood", "")
                    val city = o.optString("city", "")
                    val title = routeName.ifBlank { neighbourhood.ifBlank { city.ifBlank { "نقطه انتخاب‌شده" } } }
                    val addr = formatted.ifBlank { listOf(city, neighbourhood, routeName).filter { it.isNotBlank() }.joinToString("، ") }
                    return NavPlace(title = title, address = addr, lat = coord.lat, lng = coord.lng)
                }
            } catch (_: Exception) {}
        }

        // 2. Fallback: Nominatim Reverse
        try {
            val url = "https://nominatim.openstreetmap.org/reverse?format=json&accept-language=fa&lat=${coord.lat}&lon=${coord.lng}"
            val (code, body) = httpGet(url)
            if (code in 200..299 && body.isNotBlank()) {
                val o = JSONObject(body)
                val disp = o.optString("display_name", "")
                val name = o.optString("name", "").ifBlank {
                    disp.substringBefore("،").substringBefore(",").trim().ifBlank { "نقطه انتخاب‌شده" }
                }
                return NavPlace(title = name, address = disp.ifBlank { formatCoords(coord) }, lat = coord.lat, lng = coord.lng)
            }
        } catch (_: Exception) {}

        return NavPlace(
            title = "نقطه انتخاب‌شده",
            address = formatCoords(coord),
            lat = coord.lat,
            lng = coord.lng
        )
    }

    fun calculateRoutes(
        origin: GeoCoordinate,
        destination: GeoCoordinate,
        mode: NavTravelMode,
        neshanApiKey: String,
        avoidTrafficZone: Boolean,
        avoidOddEvenZone: Boolean
    ): List<NavRouteOption> {
        // 1. Primary: Official Neshan v4 Direction API with Live Traffic (for Car & Motorcycle)
        if (neshanApiKey.isNotBlank() && mode != NavTravelMode.WALK) {
            try {
                val url = buildString {
                    append("https://api.neshan.org/v4/direction?")
                    append("type=").append(mode.neshanType)
                    append("&origin=").append(origin.lat).append(",").append(origin.lng)
                    append("&destination=").append(destination.lat).append(",").append(destination.lng)
                    append("&avoidTrafficZone=").append(avoidTrafficZone)
                    append("&avoidOddEvenZone=").append(avoidOddEvenZone)
                    append("&alternative=true")
                }
                val (code, body) = httpGet(url, mapOf("Api-Key" to neshanApiKey.trim()))
                if (code in 200..299 && body.isNotBlank()) {
                    val root = JSONObject(body)
                    val routesJson = root.optJSONArray("routes") ?: JSONArray()
                    val parsed = ArrayList<NavRouteOption>(routesJson.length())
                    for (rIdx in 0 until routesJson.length()) {
                        val rObj = routesJson.optJSONObject(rIdx) ?: continue
                        val overviewEnc = rObj.optJSONObject("overview_polyline")?.optString("points", "").orEmpty()
                        val legs = rObj.optJSONArray("legs") ?: JSONArray()
                        var totalDist = 0.0
                        var totalDur = 0.0
                        val allSteps = ArrayList<NavStep>()
                        val stitchedPoints = ArrayList<GeoCoordinate>()
                        var summary = ""

                        for (lIdx in 0 until legs.length()) {
                            val leg = legs.optJSONObject(lIdx) ?: continue
                            if (summary.isBlank()) summary = leg.optString("summary", "")
                            totalDist += leg.optJSONObject("distance")?.optDouble("value", 0.0) ?: 0.0
                            totalDur += leg.optJSONObject("duration")?.optDouble("value", 0.0) ?: 0.0
                            val stepsArr = leg.optJSONArray("steps") ?: JSONArray()
                            for (sIdx in 0 until stepsArr.length()) {
                                val st = stepsArr.optJSONObject(sIdx) ?: continue
                                val instr = st.optString("instruction", "").ifBlank { "مستقیم ادامه دهید" }
                                val name = st.optString("name", "")
                                val type = st.optString("type", "")
                                val modifier = st.optString("modifier", "")
                                val stDist = st.optJSONObject("distance")?.optDouble("value", 0.0) ?: 0.0
                                val stDur = st.optJSONObject("duration")?.optDouble("value", 0.0) ?: 0.0
                                val startLoc = st.optJSONArray("start_location")
                                val sLng = startLoc?.optDouble(0, origin.lng) ?: origin.lng
                                val sLat = startLoc?.optDouble(1, origin.lat) ?: origin.lat
                                val stepPoly = st.optString("polyline", "")
                                if (stepPoly.isNotBlank()) {
                                    stitchedPoints.addAll(decodePolyline(stepPoly))
                                }
                                allSteps.add(
                                    NavStep(
                                        instruction = instr,
                                        maneuver = mapManeuver(type, modifier),
                                        distanceMeters = stDist,
                                        durationSeconds = stDur,
                                        startLat = sLat,
                                        startLng = sLng,
                                        streetName = name
                                    )
                                )
                            }
                        }

                        val finalPts = if (overviewEnc.isNotBlank()) decodePolyline(overviewEnc) else stitchedPoints
                        if (finalPts.isNotEmpty()) {
                            parsed.add(
                                NavRouteOption(
                                    id = rIdx,
                                    summary = summary.ifBlank { if (rIdx == 0) "مسیر پیشنهادی نشان" else "مسیر جایگزین ${rIdx + 1}" },
                                    distanceMeters = totalDist,
                                    durationSeconds = totalDur,
                                    points = finalPts,
                                    steps = allSteps,
                                    provider = "NESHAN",
                                    hasLiveTraffic = true
                                )
                            )
                        }
                    }
                    if (parsed.isNotEmpty()) return parsed
                }
            } catch (_: Exception) {
                // Fall back seamlessly to OSRM
            }
        }

        // 2. Free Fallback: Public OSRM Routing Engine
        try {
            val profile = mode.osrmProfile
            val url = "https://router.project-osrm.org/route/v1/$profile/" +
                "${origin.lng},${origin.lat};${destination.lng},${destination.lat}" +
                "?overview=full&steps=true&alternatives=true&geometries=polyline"
            val (code, body) = httpGet(url)
            if (code in 200..299 && body.isNotBlank()) {
                val root = JSONObject(body)
                val routesJson = root.optJSONArray("routes") ?: JSONArray()
                val parsed = ArrayList<NavRouteOption>(routesJson.length())
                for (rIdx in 0 until routesJson.length()) {
                    val rObj = routesJson.optJSONObject(rIdx) ?: continue
                    val geom = rObj.optString("geometry", "")
                    val pts = decodePolyline(geom)
                    if (pts.isEmpty()) continue
                    val totalDist = rObj.optDouble("distance", 0.0)
                    val totalDur = rObj.optDouble("duration", 0.0)
                    val legs = rObj.optJSONArray("legs") ?: JSONArray()
                    val allSteps = ArrayList<NavStep>()
                    var summary = ""

                    for (lIdx in 0 until legs.length()) {
                        val leg = legs.optJSONObject(lIdx) ?: continue
                        if (summary.isBlank()) summary = leg.optString("summary", "")
                        val stepsArr = leg.optJSONArray("steps") ?: JSONArray()
                        for (sIdx in 0 until stepsArr.length()) {
                            val st = stepsArr.optJSONObject(sIdx) ?: continue
                            val man = st.optJSONObject("maneuver") ?: JSONObject()
                            val type = man.optString("type", "")
                            val modifier = man.optString("modifier", "")
                            val loc = man.optJSONArray("location")
                            val sLng = loc?.optDouble(0, origin.lng) ?: origin.lng
                            val sLat = loc?.optDouble(1, origin.lat) ?: origin.lat
                            val name = st.optString("name", "")
                            val stDist = st.optDouble("distance", 0.0)
                            val stDur = st.optDouble("duration", 0.0)
                            allSteps.add(
                                NavStep(
                                    instruction = buildPersianInstruction(type, modifier, name),
                                    maneuver = mapManeuver(type, modifier),
                                    distanceMeters = stDist,
                                    durationSeconds = stDur,
                                    startLat = sLat,
                                    startLng = sLng,
                                    streetName = name
                                )
                            )
                        }
                    }

                    parsed.add(
                        NavRouteOption(
                            id = rIdx,
                            summary = summary.ifBlank { if (rIdx == 0) "مسیر اصلی (OSM)" else "مسیر جایگزین ${rIdx + 1}" },
                            distanceMeters = totalDist,
                            durationSeconds = totalDur,
                            points = pts,
                            steps = allSteps,
                            provider = "OSRM",
                            hasLiveTraffic = false
                        )
                    )
                }
                return parsed
            }
        } catch (_: Exception) {}

        return emptyList()
    }

    fun fetchSpeedCamerasAlongRoute(points: List<GeoCoordinate>): List<NavSpeedCamera> {
        if (points.size < 2) return emptyList()
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE
        for (p in points) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lng < minLng) minLng = p.lng
            if (p.lng > maxLng) maxLng = p.lng
        }
        // Avoid huge nationwide Overpass queries
        if ((maxLat - minLat) > 1.5 || (maxLng - minLng) > 1.5) return emptyList()
        val pad = 0.005
        val q = "[out:json][timeout:8];node[\"highway\"=\"speed_camera\"](${minLat - pad},${minLng - pad},${maxLat + pad},${maxLng + pad});out body;"
        return try {
            val enc = URLEncoder.encode(q, "UTF-8")
            val (code, body) = httpGet("https://overpass-api.de/api/interpreter?data=$enc")
            if (code !in 200..299 || body.isBlank()) return emptyList()
            val root = JSONObject(body)
            val elements = root.optJSONArray("elements") ?: return emptyList()
            val out = ArrayList<NavSpeedCamera>()
            for (i in 0 until elements.length()) {
                val el = elements.optJSONObject(i) ?: continue
                val lat = el.optDouble("lat", Double.NaN)
                val lng = el.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lng.isNaN()) continue
                val maxSpd = el.optJSONObject("tags")?.optString("maxspeed", "").orEmpty()
                if (minDistanceToRouteMeters(GeoCoordinate(lat, lng), points) <= 120.0) {
                    out.add(NavSpeedCamera(lat, lng, maxSpd))
                }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun decodePolyline(encoded: String): List<GeoCoordinate> {
        val poly = ArrayList<GeoCoordinate>()
        var index = 0
        val len = encoded.length
        var lat = 0
        var lng = 0
        while (index < len) {
            var b: Int
            var shift = 0
            var result = 0
            do {
                if (index >= len) break
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlat = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            lat += dlat

            shift = 0
            result = 0
            do {
                if (index >= len) break
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlng = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            lng += dlng

            poly.add(GeoCoordinate(lat / 1E5, lng / 1E5))
        }
        return poly
    }

    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun minDistanceToRouteMeters(pos: GeoCoordinate, route: List<GeoCoordinate>): Double {
        if (route.isEmpty()) return Double.MAX_VALUE
        var minD = Double.MAX_VALUE
        // Step by 2 for very long polylines to keep O(N) ultra-fast on main/bg threads
        val stride = if (route.size > 600) 2 else 1
        var i = 0
        while (i < route.size) {
            val d = haversineMeters(pos.lat, pos.lng, route[i].lat, route[i].lng)
            if (d < minD) minD = d
            i += stride
        }
        return minD
    }

    private fun mapManeuver(type: String, modifier: String): String {
        val t = type.lowercase()
        val m = modifier.lowercase()
        return when {
            t == "arrive" -> "arrive"
            t.contains("roundabout") || t.contains("rotary") -> "roundabout"
            m.contains("uturn") -> "uturn"
            m.contains("slight left") -> "slight_left"
            m.contains("slight right") -> "slight_right"
            m.contains("left") -> "left"
            m.contains("right") -> "right"
            else -> "straight"
        }
    }

    private fun buildPersianInstruction(type: String, modifier: String, street: String): String {
        val stSuffix = if (street.isNotBlank()) " به سمت $street" else ""
        val t = type.lowercase()
        val m = modifier.lowercase()
        return when {
            t == "arrive" -> "به مقصد رسیدید"
            t == "depart" -> "حرکت را شروع کنید$stSuffix"
            t.contains("roundabout") || t.contains("rotary") -> "وارد میدان شوید و خارج شوید$stSuffix"
            m.contains("uturn") -> "دور بزنید$stSuffix"
            m.contains("sharp left") -> "پیچ تند به چپ$stSuffix"
            m.contains("sharp right") -> "پیچ تند به راست$stSuffix"
            m.contains("slight left") -> "کمی به چپ متمایل شوید$stSuffix"
            m.contains("slight right") -> "کمی به راست متمایل شوید$stSuffix"
            m.contains("left") -> "به چپ بپیچید$stSuffix"
            m.contains("right") -> "به راست بپیچید$stSuffix"
            else -> "مستقیم ادامه دهید$stSuffix"
        }
    }

    private fun formatCoords(c: GeoCoordinate): String =
        "${"%.5f".format(c.lat)}, ${"%.5f".format(c.lng)}"
}
