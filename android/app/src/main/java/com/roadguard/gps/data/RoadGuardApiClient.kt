package com.roadguard.gps.data

import com.roadguard.core.BillingPeriod
import com.roadguard.core.EnforcementCategory
import com.roadguard.core.FuelType
import com.roadguard.core.GeoPoint
import com.roadguard.core.PredictEvent
import com.roadguard.core.PredictEventKind
import com.roadguard.core.PredictSeverity
import com.roadguard.core.RoadElement
import com.roadguard.core.SignCategory
import com.roadguard.core.SourceKind
import com.roadguard.core.SpeedLimitKind
import com.roadguard.core.SubscriptionTier
import com.roadguard.core.VehicleProfile
import com.roadguard.core.VehicleType
import com.roadguard.core.VerificationState
import com.roadguard.core.ZbeBadge
import com.roadguard.gps.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PlaceSearchResult(
    val id: String,
    val name: String,
    val address: String,
    val position: GeoPoint,
    val category: String = "ADDRESS",
    val sourceLabel: String = "OSM"
)

data class ComparedRoute(
    val id: String,
    val profileMode: String,
    val labelEs: String,
    val distanceMeters: Int,
    val durationSeconds: Int,
    val estimatedCostEur: Double? = null,
    val radarCount: Int = 0,
    val cameraCount: Int = 0,
    val warningsEs: List<String> = emptyList(),
    val polyline: List<GeoPoint> = emptyList(),
    val maneuvers: List<RouteManeuver> = emptyList(),
    val speedLimitPoints: List<RouteSpeedLimitPoint> = emptyList(),
    val turnsCount: Int? = null,
    val mergesCount: Int? = null,
    val mapQuality: String? = null,
    val tollInfoEs: String? = null,
    val trafficSummaryEs: String? = null,
    val roadTypeBreakdown: RouteRoadTypeBreakdown? = null,
    val isEstimated: Boolean = true
)

data class RouteManeuver(
    val instructionEs: String,
    val roadName: String,
    val maneuverType: String,
    val modifier: String,
    val startAlongMeters: Double,
    val endAlongMeters: Double,
    val exitNumber: Int? = null
)

data class RouteSpeedLimitPoint(
    val lat: Double,
    val lon: Double,
    val maxspeedKmh: Int
)

data class RouteRoadTypeBreakdown(
    val urbanMeters: Int,
    val motorwayMeters: Int,
    val interurbanMeters: Int
)

data class NearbyServicePoi(
    val id: String,
    val name: String,
    val serviceType: String, // FUEL_STATION, PARKING, EV_CHARGER, REST_AREA
    val position: GeoPoint,
    val distanceMeters: Int,
    val fuelPriceEurPerLiter: Double? = null, // null si no hay dato oficial verificado (RV-02)
    val availableSpaces: Int? = null, // null si sin telemetría real (RV-02)
    val sourceLabel: String = "OSM / Sin telemetría en vivo"
)

data class CommunityReportItem(
    val id: String,
    val category: String,
    val noteEs: String,
    val position: GeoPoint,
    val confidenceScore: Double,
    val verificationStatus: String,
    val createdAtIso: String,
    val isDemoOrLocal: Boolean = false
)

data class ApiRoadStatsSummary(
    val totalTrips: Int = 0,
    val totalDistanceKm: Double = 0.0,
    val totalMinutes: Int = 0,
    val compliancePercent: Double? = null,
    val alertsEncountered: Int = 0,
    val noteEs: String = "Estadísticas locales privadas sin envío obligatorio al servidor"
)

data class ApiSubscriptionState(
    val userId: String,
    val tier: SubscriptionTier,
    val effectiveTier: SubscriptionTier,
    val billingPeriod: BillingPeriod = BillingPeriod.NONE,
    val status: String = "ACTIVE",
    val invasiveAdsEnabled: Boolean = false,
    val essentialSafetyLocked: Boolean = false,
    val updatedAtIso: String = ""
)

/**
 * Cliente HTTP completo hacia el backend REST de ROADGUARD GPS (Fases 1–6).
 * Soporta degradación elegante offline y cumple estrictamente RV-01 / RV-02 / RV-06.
 */
class RoadGuardApiClient(
    private val baseUrl: String = BuildConfig.API_BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient()
) {

    sealed class ApiResult<out T> {
        data class Success<T>(val data: T) : ApiResult<T>()
        data class Error(val message: String, val httpCode: Int? = null) : ApiResult<Nothing>()
    }

    data class RouteCalculationResult(
        val polyline: List<GeoPoint>,
        val distanceMeters: Int,
        val etaMinutes: Int,
        val nextManeuverText: String
    )

    private fun rootHealthUrl(): String {
        val trimmed = baseUrl.trimEnd('/')
        return if (trimmed.endsWith("/v1")) {
            trimmed.removeSuffix("/v1") + "/health"
        } else {
            "$trimmed/health"
        }
    }

    suspend fun checkHealth(): Boolean = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(rootHealthUrl()).get().build()
        runCatching { httpClient.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
    }

    suspend fun fetchSigns(
        lat: Double,
        lon: Double,
        radiusMeters: Int = 5000
    ): ApiResult<List<RoadElement>> = executeElementQuery(
        url = "${baseUrl.trimEnd('/')}/signs/nearby?lat=$lat&lon=$lon&radius_m=$radiusMeters",
        isEnforcement = false
    )

    suspend fun fetchEnforcementPoints(
        lat: Double,
        lon: Double,
        radiusMeters: Int = 10_000,
        countryCode: String = "ES"
    ): ApiResult<List<RoadElement>> = executeElementQuery(
        url = "${baseUrl.trimEnd('/')}/enforcement/nearby?lat=$lat&lon=$lon&radius_m=$radiusMeters&country=$countryCode",
        isEnforcement = true
    )

    suspend fun fetchIncidents(
        lat: Double,
        lon: Double,
        radiusMeters: Int = 15_000
    ): ApiResult<List<RoadElement>> = executeIncidentQuery(
        url = "${baseUrl.trimEnd('/')}/incidents/nearby?lat=$lat&lon=$lon&radius_m=$radiusMeters"
    )

    suspend fun searchPlaces(
        query: String,
        lat: Double? = null,
        lon: Double? = null
    ): ApiResult<List<PlaceSearchResult>> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val bias = if (lat != null && lon != null) "&lat=$lat&lon=$lon" else ""
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/search?q=$encoded$bias")
            .get()
            .build()
        executeGetJson(request) { root ->
            val arr = root.optJSONArray("items") ?: root.optJSONArray("results") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val pt = extractGeoPoint(o) ?: continue
                    add(
                        PlaceSearchResult(
                            id = o.optString("id", "place-$i"),
                            name = o.optString("name", o.optString("label", query)),
                            address = o.optString("address", ""),
                            position = pt,
                            category = o.optString("category", "ADDRESS"),
                            sourceLabel = o.optString("source_label", "OSM")
                        )
                    )
                }
            }
        }
    }

    suspend fun compareRoutes(
        origin: GeoPoint,
        destination: GeoPoint,
        vehicle: VehicleProfile? = null
    ): ApiResult<List<ComparedRoute>> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("origin", JSONObject().apply {
                put("lat", origin.lat)
                put("lon", origin.lon)
            })
            put("destination", JSONObject().apply {
                put("lat", destination.lat)
                put("lon", destination.lon)
            })
            if (vehicle != null) {
                put("vehicle", JSONObject().apply {
                    put("type", vehicle.type.name)
                    put("height_cm", (vehicle.heightMeters * 100).toInt())
                    put("width_cm", (vehicle.widthMeters * 100).toInt())
                    put("weight_kg", vehicle.weightKg)
                    put("zbe_badge", vehicle.zbeBadge.name)
                })
                put("preferences", JSONObject().apply {
                    put("avoid_tolls", vehicle.avoidTolls)
                    put("avoid_motorways", vehicle.avoidMotorways)
                    put("avoid_ferries", vehicle.avoidFerries)
                })
            }
        }
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/routes/compare")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeGetJson(request) { root ->
            val alternatives = root.optJSONArray("alternatives") ?: root.optJSONArray("routes") ?: JSONArray()
            buildList {
                for (i in 0 until alternatives.length()) {
                    val alt = alternatives.getJSONObject(i)
                    val mode = alt.optString("profile_mode", "FASTEST")
                    val polyArr = alt.optJSONArray("polyline") ?: JSONArray()
                    val rawPts = buildList {
                        for (j in 0 until polyArr.length()) {
                            when (val item = polyArr.opt(j)) {
                                is JSONObject -> add(
                                    GeoPoint(item.getDouble("lat"), item.getDouble("lon"))
                                )
                                is JSONArray -> add(
                                    GeoPoint(item.getDouble(0), item.getDouble(1))
                                )
                            }
                        }
                    }
                    // El mapa necesita la traza completa; el análisis de alertas usa
                    // una versión simplificada en el ViewModel para no bloquear el HUD.
                    val pts = rawPts
                    val enfSummary = alt.optJSONObject("enforcement_summary")
                    val warningsArr = alt.optJSONArray("missing_restriction_warnings") ?: JSONArray()
                    val warnings = buildList {
                        for (w in 0 until warningsArr.length()) {
                            add(warningsArr.getString(w))
                        }
                    }
                    val speedArr = alt.optJSONArray("speed_limit_points") ?: JSONArray()
                    val speedLimits = buildList {
                        for (s in 0 until speedArr.length()) {
                            val o = speedArr.getJSONObject(s)
                            val kmh = o.optInt("maxspeed_kmh", 0)
                            if (kmh > 0) {
                                add(
                                    RouteSpeedLimitPoint(
                                        lat = o.optDouble("lat"),
                                        lon = o.optDouble("lon"),
                                        maxspeedKmh = kmh
                                    )
                                )
                            }
                        }
                    }
                    val maneuversArr = alt.optJSONArray("maneuvers") ?: JSONArray()
                    var alongMeters = 0.0
                    val maneuvers = buildList {
                        for (m in 0 until maneuversArr.length()) {
                            val o = maneuversArr.getJSONObject(m)
                            val distanceM = o.optDouble("distance_m", 0.0)
                            val startAlong = if (o.has("start_along_m")) {
                                o.optDouble("start_along_m", alongMeters)
                            } else {
                                alongMeters
                            }
                            val endAlong = if (o.has("end_along_m")) {
                                o.optDouble("end_along_m", startAlong + distanceM)
                            } else {
                                startAlong + distanceM
                            }
                            add(
                                RouteManeuver(
                                    instructionEs = o.optString("instruction_es")
                                        .ifBlank { "Continúe por la ruta" },
                                    roadName = o.optString("road_name"),
                                    maneuverType = o.optString("maneuver_type"),
                                    modifier = o.optString("modifier"),
                                    startAlongMeters = startAlong,
                                    endAlongMeters = endAlong,
                                    exitNumber = if (o.has("exit_number") && !o.isNull("exit_number")) {
                                        o.optInt("exit_number")
                                    } else {
                                        null
                                    }
                                )
                            )
                            alongMeters = endAlong
                        }
                    }
                    val breakdownObj = alt.optJSONObject("road_type_breakdown")
                    val breakdown = breakdownObj?.let {
                        RouteRoadTypeBreakdown(
                            urbanMeters = it.optInt("urban_m", 0),
                            motorwayMeters = it.optInt("motorway_m", 0),
                            interurbanMeters = it.optInt("interurban_m", 0)
                        )
                    }
                    add(
                        ComparedRoute(
                            id = alt.optString("route_id", "route-$mode-$i"),
                            profileMode = mode,
                            labelEs = routeModeLabelEs(mode),
                            distanceMeters = alt.optInt("distance_m", alt.optInt("distance_meters", 0)),
                            durationSeconds = alt.optInt("duration_s", alt.optInt("duration_seconds", 0)),
                            estimatedCostEur = alt.optDoubleOrNull("estimated_cost_eur"),
                            radarCount = enfSummary?.optInt("radars", 0) ?: 0,
                            cameraCount = enfSummary?.optInt("cameras", 0) ?: 0,
                            warningsEs = warnings,
                            polyline = pts.ifEmpty { listOf(origin, destination) },
                            maneuvers = maneuvers,
                            speedLimitPoints = speedLimits,
                            turnsCount = if (alt.has("turns_count")) alt.optInt("turns_count") else null,
                            mergesCount = if (alt.has("merges_count")) alt.optInt("merges_count") else null,
                            mapQuality = alt.optString("map_quality").takeIf { it.isNotBlank() },
                            tollInfoEs = alt.optString("toll_info_es").takeIf { it.isNotBlank() },
                            trafficSummaryEs = alt.optString("traffic_summary_es").takeIf { it.isNotBlank() },
                            roadTypeBreakdown = breakdown,
                            isEstimated = alt.optBoolean("is_estimated", true)
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchFavorites(userId: String): ApiResult<List<FavoritePlace>> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/favorites?user_id=${URLEncoder.encode(userId, Charsets.UTF_8.name())}")
            .get()
            .build()
        executeGetJson(request) { root ->
            val arr = root.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val pt = extractGeoPoint(o) ?: continue
                    add(
                        FavoritePlace(
                            id = o.optString("id", "fav-$i"),
                            name = o.optString("name", o.optString("label", "Favorito")),
                            latitude = pt.lat,
                            longitude = pt.lon,
                            address = o.optString("address", ""),
                            createdAtIso = o.optString("created_at", "")
                        )
                    )
                }
            }
        }
    }

    suspend fun saveRemoteFavorite(userId: String, favorite: FavoritePlace): ApiResult<FavoritePlace> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("user_id", userId)
                put("id", favorite.id)
                put("label", favorite.name)
                put("lat", favorite.latitude)
                put("lon", favorite.longitude)
                put("address", favorite.address)
            }
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/favorites")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            executeGetJson(request) { favorite }
        }

    suspend fun submitCommunityReport(
        userId: String,
        category: String,
        lat: Double,
        lon: Double,
        bearingDeg: Double?,
        noteEs: String,
        idempotencyKey: String
    ): ApiResult<CommunityReportItem> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("user_id", userId)
            put("report_category", category)
            put("lat", lat)
            put("lon", lon)
            if (bearingDeg != null) put("bearing_deg", bearingDeg.toInt())
            put("note_es", noteEs)
        }
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/reports")
            .header("Idempotency-Key", idempotencyKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeGetJson(request) { root ->
            CommunityReportItem(
                id = root.optString("report_id", root.optString("id", "rep-${System.currentTimeMillis()}")),
                category = root.optString("report_category", category),
                noteEs = noteEs,
                position = GeoPoint(lat, lon),
                confidenceScore = root.optDouble("confidence_score", 0.55),
                verificationStatus = root.optString("verification_status", "PENDING"),
                createdAtIso = root.optString("created_at", ""),
                isDemoOrLocal = false
            )
        }
    }

    suspend fun confirmCommunityReport(
        reportId: String,
        userId: String,
        vote: String,
        lat: Double,
        lon: Double,
        idempotencyKey: String
    ): ApiResult<Double> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("user_id", userId)
            put("vote", vote)
            put("lat", lat)
            put("lon", lon)
        }
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/reports/$reportId/confirm")
            .header("Idempotency-Key", idempotencyKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeGetJson(request) { root ->
            root.optDouble("updated_confidence_score", 0.6)
        }
    }

    suspend fun fetchPredictCorridor(
        lat: Double,
        lon: Double,
        bearingDeg: Double?
    ): ApiResult<List<PredictEvent>> = withContext(Dispatchers.IO) {
        val bQuery = if (bearingDeg != null) "&bearing=${bearingDeg.toInt()}" else ""
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/predict/corridor?lat=$lat&lon=$lon$bQuery")
            .get()
            .build()
        executeGetJson(request) { root ->
            val arr = root.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val pt = extractGeoPoint(o) ?: continue
                    val kind = runCatching {
                        PredictEventKind.valueOf(o.optString("kind", PredictEventKind.SHARP_CURVE.name))
                    }.getOrDefault(PredictEventKind.SHARP_CURVE)
                    val sev = runCatching {
                        PredictSeverity.valueOf(o.optString("severity", PredictSeverity.INFO.name))
                    }.getOrDefault(PredictSeverity.INFO)
                    add(
                        PredictEvent(
                            id = o.optString("id", "pred-$i"),
                            kind = kind,
                            severity = sev,
                            position = pt,
                            distanceAheadMeters = o.optDouble("distance_m", 250.0),
                            curvatureRadiusMeters = o.optDoubleOrNull("curvature_radius_m"),
                            slopePercent = o.optDoubleOrNull("slope_percent"),
                            targetSpeedLimitKmh = if (o.has("target_limit_kmh") && !o.isNull("target_limit_kmh")) o.optInt("target_limit_kmh") else null,
                            messageEs = o.optString("message_es", "Aviso predictivo en corredor [Inferido]")
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchNearbyServices(
        lat: Double,
        lon: Double,
        radiusMeters: Int = 5000
    ): ApiResult<List<NearbyServicePoi>> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/services/nearby?lat=$lat&lon=$lon&radius_m=$radiusMeters")
            .get()
            .build()
        executeGetJson(request) { root ->
            val arr = root.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val pt = extractGeoPoint(o) ?: continue
                    // Regla RV-02: nunca inventar precio o plazas libres si llegan nulos
                    val price = o.optDoubleOrNull("fuel_price_eur")
                    val spaces = if (o.has("available_spaces") && !o.isNull("available_spaces")) o.optInt("available_spaces") else null
                    add(
                        NearbyServicePoi(
                            id = o.optString("id", "srv-$i"),
                            name = o.optString("name", "Área de servicio"),
                            serviceType = o.optString("service_type", "FUEL_STATION"),
                            position = pt,
                            distanceMeters = o.optInt("distance_m", 0),
                            fuelPriceEurPerLiter = price,
                            availableSpaces = spaces,
                            sourceLabel = o.optString("source_label", "Sin telemetría en tiempo real")
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchStatsTrips(userId: String): ApiResult<ApiRoadStatsSummary> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/stats/trips?user_id=${URLEncoder.encode(userId, Charsets.UTF_8.name())}")
            .get()
            .build()
        executeGetJson(request) { root ->
            ApiRoadStatsSummary(
                totalTrips = root.optInt("total_trips", 0),
                totalDistanceKm = root.optDouble("total_distance_km", 0.0),
                totalMinutes = root.optInt("total_minutes", 0),
                compliancePercent = root.optDoubleOrNull("compliance_percent"),
                alertsEncountered = root.optInt("alerts_encountered", 0),
                noteEs = root.optString("note_es", "Resumen privado del conductor")
            )
        }
    }

    suspend fun fetchOfflineRegions(): ApiResult<List<OfflineRegionPackage>> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/offline/regions")
            .get()
            .build()
        executeGetJson(request) { root ->
            val arr = root.optJSONArray("regions") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        OfflineRegionPackage(
                            regionId = o.getString("region_code"),
                            nameEs = o.optString("name_es", o.getString("region_code")),
                            packageVersion = o.optString("package_version", "1.0.0"),
                            sizeBytes = o.optLong("size_bytes", 0L),
                            sha256Checksum = o.optString("sha256_checksum"),
                            updatedAtIso = o.optString("updated_at"),
                            downloadUrl = if (o.isNull("download_url")) null else o.optString("download_url")
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchVehicles(userId: String): ApiResult<List<VehicleProfile>> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/vehicles?user_id=${URLEncoder.encode(userId, Charsets.UTF_8.name())}")
            .get()
            .build()
        executeGetJson(request) { root ->
            val arr = root.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        VehicleProfile(
                            id = o.optString("id", "veh-$i"),
                            name = o.optString("name", "Vehículo"),
                            type = runCatching { VehicleType.valueOf(o.optString("type", "CAR")) }.getOrDefault(VehicleType.CAR),
                            heightMeters = o.optDouble("height_m", 1.65),
                            widthMeters = o.optDouble("width_m", 1.95),
                            lengthMeters = o.optDouble("length_m", 4.45),
                            weightKg = o.optInt("weight_kg", 1600),
                            fuelType = runCatching { FuelType.valueOf(o.optString("fuel_type", "GASOLINE")) }.getOrDefault(FuelType.GASOLINE),
                            consumptionLPer100Km = o.optDoubleOrNull("consumption_l_100km"),
                            zbeBadge = runCatching { ZbeBadge.valueOf(o.optString("zbe_badge", "C")) }.getOrDefault(ZbeBadge.C),
                            avoidTolls = o.optBoolean("avoid_tolls", false),
                            avoidMotorways = o.optBoolean("avoid_motorways", false),
                            avoidFerries = o.optBoolean("avoid_ferries", false),
                            isDefault = o.optBoolean("is_default", false)
                        )
                    )
                }
            }
        }
    }

    suspend fun upsertVehicle(userId: String, vehicle: VehicleProfile): ApiResult<VehicleProfile> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("user_id", userId)
                put("id", vehicle.id)
                put("name", vehicle.name)
                put("type", vehicle.type.name)
                put("height_m", vehicle.heightMeters)
                put("width_m", vehicle.widthMeters)
                put("length_m", vehicle.lengthMeters)
                put("weight_kg", vehicle.weightKg)
                put("fuel_type", vehicle.fuelType.name)
                if (vehicle.consumptionLPer100Km != null) put("consumption_l_100km", vehicle.consumptionLPer100Km)
                put("zbe_badge", vehicle.zbeBadge.name)
                put("avoid_tolls", vehicle.avoidTolls)
                put("avoid_motorways", vehicle.avoidMotorways)
                put("avoid_ferries", vehicle.avoidFerries)
            }
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/vehicles")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            executeGetJson(request) { vehicle }
        }

    suspend fun fetchSubscription(userId: String): ApiResult<ApiSubscriptionState> =
        withContext(Dispatchers.IO) {
            val encodedUid = URLEncoder.encode(userId, Charsets.UTF_8.name())
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/subscriptions?user_id=$encodedUid")
                .get()
                .build()
            executeGetJson(request) { root ->
                parseSubscriptionState(root, userId = userId)
            }
        }

    suspend fun updateSubscription(
        userId: String,
        tier: SubscriptionTier,
        billingPeriod: BillingPeriod = BillingPeriod.NONE,
        status: String = "ACTIVE",
        productId: String? = null,
        purchaseToken: String? = null
    ): ApiResult<ApiSubscriptionState> = withContext(Dispatchers.IO) {
        val normalizedPeriod = if (tier == SubscriptionTier.FREE) BillingPeriod.NONE else billingPeriod
        val payload = JSONObject().apply {
            put("user_id", userId)
            put("tier", tier.name)
            put("status", status)
            put("billing_period", normalizedPeriod.name)
            if (!productId.isNullOrBlank()) put("product_id", productId)
            if (!purchaseToken.isNullOrBlank()) put("purchase_token", purchaseToken)
        }
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/subscriptions")
            .put(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        executeGetJson(request) { root ->
            parseSubscriptionState(
                root = root,
                userId = userId,
                fallbackBillingPeriod = normalizedPeriod
            )
        }
    }

    suspend fun calculateRoute(
        origin: GeoPoint,
        destination: GeoPoint
    ): ApiResult<RouteCalculationResult> {
        return when (val cmp = compareRoutes(origin, destination)) {
            is ApiResult.Success -> {
                val primary = cmp.data.firstOrNull()
                if (primary != null) {
                    ApiResult.Success(
                        RouteCalculationResult(
                            polyline = primary.polyline,
                            distanceMeters = primary.distanceMeters,
                            etaMinutes = (primary.durationSeconds / 60).coerceAtLeast(1),
                            nextManeuverText = "Continúe por la ruta (${primary.labelEs})"
                        )
                    )
                } else {
                    ApiResult.Error("No se encontraron rutas disponibles")
                }
            }
            is ApiResult.Error -> cmp
        }
    }

    private fun <T> executeGetJson(request: Request, mapper: (JSONObject) -> T): ApiResult<T> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return ApiResult.Error("HTTP ${response.code}", response.code)
                }
                val root = if (body.isBlank()) JSONObject() else JSONObject(body)
                ApiResult.Success(mapper(root))
            }
        } catch (ex: IOException) {
            ApiResult.Error("Sin conexión al servidor: ${ex.message}")
        } catch (ex: Exception) {
            ApiResult.Error("Error procesando respuesta: ${ex.message}")
        }
    }

    private suspend fun executeElementQuery(
        url: String,
        isEnforcement: Boolean
    ): ApiResult<List<RoadElement>> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).get().build()
        executeGetJson(request) { root ->
            val items = root.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until items.length()) {
                    parseRoadElement(items.getJSONObject(i), isEnforcement)?.let(::add)
                }
            }
        }
    }

    private suspend fun executeIncidentQuery(url: String): ApiResult<List<RoadElement>> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).get().build()
            executeGetJson(request) { root ->
                val items = root.optJSONArray("items") ?: JSONArray()
                buildList {
                    for (i in 0 until items.length()) {
                        val obj = items.getJSONObject(i)
                        val point = extractGeoPoint(obj) ?: continue
                        val trust = obj.optJSONObject("trust")
                        add(
                            RoadElement(
                                id = obj.getString("id"),
                                category = SignCategory.DANGER,
                                enforcementCategory = null,
                                position = point,
                                bearingDegrees = obj.optDoubleOrNull("bearing_deg"),
                                bidirectional = obj.optBoolean("bidirectional", true),
                                roadName = cleanRoadName(
                                    obj.optString(
                                        "road_code",
                                        obj.optString("title_es", "Incidencia vial")
                                    )
                                ),
                                speedLimitKmh = null,
                                speedLimitKind = SpeedLimitKind.UNKNOWN,
                                source = parseSourceKind(
                                    trust?.optString("source_category")
                                        ?: obj.optString("source_category")
                                ),
                                sourceLabel = trust?.optString("attribution_text")
                                    ?: obj.optString("source_code", "Fuente oficial"),
                                verificationState = parseVerificationState(
                                    trust?.optString("verification_status")
                                        ?: obj.optString("verification_status")
                                ),
                                confidenceScore = trust?.optDouble("confidence_score")
                                    ?: obj.optDouble("confidence_score", 0.85),
                                updatedAtIso = trust?.optString("source_updated_at")
                                    ?: obj.optString("updated_at")
                            )
                        )
                    }
                }
            }
        }

    private fun parseRoadElement(obj: JSONObject, isEnforcement: Boolean): RoadElement? {
        val point = extractGeoPoint(obj) ?: return null
        val trust = obj.optJSONObject("trust")

        val enforcement = if (isEnforcement) {
            when (obj.optString("device_category")) {
                "RADAR" -> EnforcementCategory.RADAR
                "CAMERA" -> EnforcementCategory.CAMERA
                "CONTROL" -> EnforcementCategory.CONTROL
                else -> EnforcementCategory.RADAR
            }
        } else {
            null
        }

        val category = if (isEnforcement) {
            if (enforcement == EnforcementCategory.RADAR) SignCategory.SPEED_LIMIT else SignCategory.OTHER
        } else {
            mapSignCategory(
                obj.optString("sign_category", obj.optString("es_sign_code", obj.optString("sign_code")))
            )
        }

        val rawLimit = when {
            obj.has("speed_limit_kmh") && !obj.isNull("speed_limit_kmh") -> obj.optInt("speed_limit_kmh")
            obj.has("maxspeed_kmh") && !obj.isNull("maxspeed_kmh") -> obj.optInt("maxspeed_kmh")
            else -> null
        }

        val rawKind = obj.optString("speed_limit_kind", obj.optString("speed_limit_origin"))
        val limitKind = if (rawLimit == null || rawLimit <= 0) {
            SpeedLimitKind.UNKNOWN
        } else {
            when (rawKind.uppercase()) {
                "TEMPORARY" -> SpeedLimitKind.TEMPORARY
                "VARIABLE" -> SpeedLimitKind.VARIABLE
                "GENERAL", "GENERAL_RGC" -> SpeedLimitKind.GENERAL
                else -> SpeedLimitKind.SPECIFIC
            }
        }

        val sourceCategory = trust?.optString("source_category") ?: obj.optString("source_category")
        val verification = trust?.optString("verification_status") ?: obj.optString("verification_status")
        val confidence = trust?.optDouble("confidence_score") ?: obj.optDouble("confidence_score", 0.9)
        val updated = trust?.optString("source_updated_at") ?: obj.optString("updated_at")
        val label = trust?.optString("attribution_text")
            ?: obj.optString("source_code", "Origen abierto")
        val roadName = cleanRoadName(
            obj.optString("road_code", obj.optString("road_way_ref", "Vía sin nombre"))
        )

        return RoadElement(
            id = obj.getString("id"),
            category = category,
            enforcementCategory = enforcement,
            position = point,
            bearingDegrees = obj.optDoubleOrNull("bearing_deg"),
            bidirectional = obj.optBoolean("bidirectional", false),
            roadName = roadName,
            speedLimitKmh = rawLimit?.takeIf { it > 0 },
            speedLimitKind = limitKind,
            source = parseSourceKind(sourceCategory),
            sourceLabel = label,
            verificationState = parseVerificationState(verification),
            confidenceScore = confidence,
            updatedAtIso = updated
        )
    }

    private fun cleanRoadName(raw: String): String {
        val value = raw.trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) {
            "Vía sin nombre"
        } else {
            value
        }
    }

    private fun extractGeoPoint(obj: JSONObject): GeoPoint? {
        val loc = obj.optJSONObject("location")
        return if (loc != null && loc.has("lat") && loc.has("lon")) {
            GeoPoint(loc.getDouble("lat"), loc.getDouble("lon"))
        } else if (obj.has("lat") && obj.has("lon") && !obj.isNull("lat") && !obj.isNull("lon")) {
            GeoPoint(obj.getDouble("lat"), obj.getDouble("lon"))
        } else {
            null
        }
    }

    private fun routeModeLabelEs(mode: String): String = when (mode.uppercase()) {
        "FASTEST" -> "Más rápida"
        "SHORTEST" -> "Más corta / Eficiente"
        "NO_TOLLS" -> "Sin peajes"
        else -> if (mode.uppercase().startsWith("ALTERNATIVE")) "Alternativa" else mode
    }

    private fun mapSignCategory(signCode: String): SignCategory = when {
        signCode.equals("STOP", ignoreCase = true) || signCode.contains("R-2") -> SignCategory.STOP
        signCode.contains("GIVE_WAY", ignoreCase = true) || signCode.contains("R-1") -> SignCategory.GIVE_WAY
        signCode.contains("PEDESTRIAN", ignoreCase = true) || signCode.contains("S-13") -> SignCategory.PEDESTRIAN_CROSSING
        signCode.contains("TRAFFIC_LIGHT", ignoreCase = true) -> SignCategory.TRAFFIC_LIGHT
        signCode.contains("SPEED", ignoreCase = true) || signCode.contains("R-301") -> SignCategory.SPEED_LIMIT
        signCode.contains("DANGER", ignoreCase = true) || signCode.contains("P-") -> SignCategory.DANGER
        else -> SignCategory.OTHER
    }

    private fun parseSourceKind(raw: String?): SourceKind = when (raw) {
        "OFFICIAL" -> SourceKind.OFFICIAL
        "OPEN_MAP" -> SourceKind.OPEN_MAP
        "COMMUNITY" -> SourceKind.COMMUNITY
        "INFERRED" -> SourceKind.INFERRED
        "VISUAL_AI" -> SourceKind.VISUAL_AI
        else -> SourceKind.OPEN_MAP
    }

    private fun parseVerificationState(raw: String?): VerificationState = when (raw) {
        "VERIFIED", "CONFIRMED" -> VerificationState.CONFIRMED
        "INFERRED" -> VerificationState.INFERRED
        else -> VerificationState.PENDING
    }

    private fun parseSubscriptionState(
        root: JSONObject,
        userId: String,
        fallbackBillingPeriod: BillingPeriod = BillingPeriod.NONE
    ): ApiSubscriptionState {
        val tier = runCatching {
            SubscriptionTier.valueOf(root.optString("tier", SubscriptionTier.FREE.name).uppercase())
        }.getOrDefault(SubscriptionTier.FREE)
        val effectiveTier = runCatching {
            SubscriptionTier.valueOf(root.optString("effective_tier", tier.name).uppercase())
        }.getOrDefault(tier)
        val rawPeriod = root.optString("billing_period", "")
        val billingPeriod = when {
            effectiveTier == SubscriptionTier.FREE -> BillingPeriod.NONE
            rawPeriod.isNotBlank() -> runCatching {
                BillingPeriod.valueOf(rawPeriod.uppercase())
            }.getOrDefault(fallbackBillingPeriod)
            else -> fallbackBillingPeriod
        }
        return ApiSubscriptionState(
            userId = root.optString("user_id", userId).ifBlank { userId },
            tier = tier,
            effectiveTier = effectiveTier,
            billingPeriod = billingPeriod,
            status = root.optString("status", "ACTIVE"),
            invasiveAdsEnabled = root.optBoolean("invasive_ads_enabled", false),
            essentialSafetyLocked = root.optBoolean("essential_safety_locked", false),
            updatedAtIso = root.optString("updated_at", "")
        )
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        return if (has(key) && !isNull(key)) optDouble(key) else null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }
}
