package com.roadguard.gps.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.roadguard.core.AlertPreferences
import com.roadguard.core.AudioOutputMode
import com.roadguard.core.BillingPeriod
import com.roadguard.core.EnforcementCategory
import com.roadguard.core.FuelType
import com.roadguard.core.GeoPoint
import com.roadguard.core.RoadElement
import com.roadguard.core.RoadProfile
import com.roadguard.core.SignCategory
import com.roadguard.core.SourceKind
import com.roadguard.core.SpeedLimitKind
import com.roadguard.core.SubscriptionTier
import com.roadguard.core.VehicleProfile
import com.roadguard.core.VehicleType
import com.roadguard.core.VerificationState
import com.roadguard.core.ZbeBadge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.roadGuardDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "roadguard_settings"
)

/**
 * Repositorio local persistente (DataStore + JSON) para preferencias de conducción,
 * caché offline de elementos viales (con catálogo DEMO claramente etiquetado si no hay backend)
 * y utilidades de exportación/borrado RGPD en dispositivo.
 */
class RoadGuardSettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.roadGuardDataStore

    val preferencesFlow: Flow<AlertPreferences> = dataStore.data.map { prefs ->
        prefs[KEY_PREFERENCES_JSON]?.let(::decodePreferences) ?: AlertPreferences()
    }

    val audioOutputModeFlow: Flow<AudioOutputMode> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_AUDIO_MODE] ?: AudioOutputMode.AUTO_A2DP.name
        runCatching { AudioOutputMode.valueOf(raw) }.getOrDefault(AudioOutputMode.AUTO_A2DP)
    }

    val subscriptionTierFlow: Flow<SubscriptionTier> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_SUBSCRIPTION_TIER] ?: SubscriptionTier.FREE.name
        runCatching { SubscriptionTier.valueOf(raw) }.getOrDefault(SubscriptionTier.FREE)
    }

    val billingPeriodFlow: Flow<BillingPeriod> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_BILLING_PERIOD] ?: BillingPeriod.NONE.name
        runCatching { BillingPeriod.valueOf(raw) }.getOrDefault(BillingPeriod.NONE)
    }

    val vehiclesFlow: Flow<List<VehicleProfile>> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_VEHICLES_JSON]
        if (raw.isNullOrBlank()) DEFAULT_VEHICLES else decodeVehicles(raw).ifEmpty { DEFAULT_VEHICLES }
    }

    val activeVehicleIdFlow: Flow<String> = dataStore.data.map { prefs ->
        prefs[KEY_ACTIVE_VEHICLE_ID] ?: DEFAULT_VEHICLES.first().id
    }

    suspend fun setSubscriptionTier(tier: SubscriptionTier) {
        dataStore.edit { prefs ->
            prefs[KEY_SUBSCRIPTION_TIER] = tier.name
        }
    }

    suspend fun setBillingPeriod(period: BillingPeriod) {
        dataStore.edit { prefs ->
            prefs[KEY_BILLING_PERIOD] = period.name
        }
    }

    suspend fun setSubscription(tier: SubscriptionTier, period: BillingPeriod) {
        val normalizedPeriod = if (tier == SubscriptionTier.FREE) BillingPeriod.NONE else period
        dataStore.edit { prefs ->
            prefs[KEY_SUBSCRIPTION_TIER] = tier.name
            prefs[KEY_BILLING_PERIOD] = normalizedPeriod.name
        }
    }

    suspend fun saveVehicles(vehicles: List<VehicleProfile>, activeId: String) {
        dataStore.edit { prefs ->
            prefs[KEY_VEHICLES_JSON] = encodeVehicles(vehicles)
            prefs[KEY_ACTIVE_VEHICLE_ID] = activeId
        }
    }

    suspend fun setActiveVehicleId(vehicleId: String) {
        dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_VEHICLE_ID] = vehicleId
        }
    }

    suspend fun updatePreferences(transform: (AlertPreferences) -> AlertPreferences): AlertPreferences {
        var updated = AlertPreferences()
        dataStore.edit { prefs ->
            val current = prefs[KEY_PREFERENCES_JSON]?.let(::decodePreferences) ?: AlertPreferences()
            updated = transform(current)
            prefs[KEY_PREFERENCES_JSON] = encodePreferences(updated)
        }
        return updated
    }

    suspend fun updateAudioOutputMode(mode: AudioOutputMode) {
        dataStore.edit { prefs ->
            prefs[KEY_AUDIO_MODE] = mode.name
        }
    }

    suspend fun saveOfflineCatalog(elements: List<RoadElement>) {
        val arr = JSONArray()
        elements.forEach { arr.put(encodeRoadElement(it)) }
        dataStore.edit { prefs ->
            prefs[KEY_OFFLINE_CATALOG_JSON] = arr.toString()
        }
    }

    suspend fun loadOfflineCatalogOrDemo(): OfflineCatalogResult {
        val snapshot = dataStore.data.first()
        val rawCatalog = snapshot[KEY_OFFLINE_CATALOG_JSON]
        if (!rawCatalog.isNullOrBlank()) {
            val parsed = decodeRoadElements(rawCatalog)
            if (parsed.isNotEmpty()) {
                return OfflineCatalogResult(
                    elements = parsed,
                    isDemoReference = false
                )
            }
        }
        return OfflineCatalogResult(
            elements = DEMO_REFERENCE_CATALOG,
            isDemoReference = true
        )
    }

    suspend fun appendLocalHistoryEvent(summaryLine: String) {
        dataStore.edit { prefs ->
            val currentArr = prefs[KEY_LOCAL_HISTORY_JSON]?.let {
                runCatching { JSONArray(it) }.getOrNull()
            } ?: JSONArray()
            val entry = JSONObject().apply {
                put("timestampMs", System.currentTimeMillis())
                put("summary", summaryLine)
            }
            currentArr.put(entry)
            // Mantener acotado a los últimos 100 eventos locales
            val trimmed = JSONArray()
            val startIdx = (currentArr.length() - 100).coerceAtLeast(0)
            for (i in startIdx until currentArr.length()) {
                trimmed.put(currentArr.get(i))
            }
            prefs[KEY_LOCAL_HISTORY_JSON] = trimmed.toString()
        }
    }

    suspend fun buildGdprExportSummary(): String {
        val snapshot = dataStore.data.first()
        val prefs = snapshot[KEY_PREFERENCES_JSON]?.let(::decodePreferences) ?: AlertPreferences()
        val history = snapshot[KEY_LOCAL_HISTORY_JSON]?.let {
            runCatching { JSONArray(it) }.getOrNull()
        } ?: JSONArray()
        val cachedElements = snapshot[KEY_OFFLINE_CATALOG_JSON]?.let(::decodeRoadElements)?.size ?: 0

        return JSONObject().apply {
            put("app", "ROADGUARD GPS")
            put("rgpd_policy", "Procesamiento local prioritario; sin almacenamiento permanente de trazas GPS personales en servidor")
            put("preferences", JSONObject(encodePreferences(prefs)))
            put("audio_output_mode", snapshot[KEY_AUDIO_MODE] ?: AudioOutputMode.AUTO_A2DP.name)
            put("subscription_tier", snapshot[KEY_SUBSCRIPTION_TIER] ?: SubscriptionTier.FREE.name)
            put("subscription_billing_period", snapshot[KEY_BILLING_PERIOD] ?: BillingPeriod.NONE.name)
            put("cached_offline_elements_count", cachedElements)
            put("local_history_entries_count", history.length())
            put("local_history", history)
        }.toString(2)
    }

    suspend fun clearLocalHistory() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_LOCAL_HISTORY_JSON)
        }
    }

    private fun encodePreferences(p: AlertPreferences): String {
        return JSONObject().apply {
            put("enabledCategories", JSONArray(p.enabledCategories.map { it.name }))
            put("enforcementAlertsEnabled", p.enforcementAlertsEnabled)
            put("cameraAlertsEnabled", p.cameraAlertsEnabled)
            if (p.distanceMeters != null) put("distanceMeters", p.distanceMeters) else put("distanceMeters", JSONObject.NULL)
            put("speedMarginKmh", p.speedMarginKmh)
            put("voiceEnabled", p.voiceEnabled)
            put("soundEnabled", p.soundEnabled)
            put("vibrationEnabled", p.vibrationEnabled)
            put("activeRouteOnly", p.activeRouteOnly)
            put("directionOnly", p.directionOnly)
            put("minCooldownSeconds", p.minCooldownSeconds)
            put("profile", p.profile.name)
            put("darkModePreferred", p.darkModePreferred)
        }.toString()
    }

    private fun decodePreferences(raw: String): AlertPreferences {
        return runCatching {
            val obj = JSONObject(raw)
            val catArr = obj.optJSONArray("enabledCategories")
            val categories = if (catArr != null) {
                buildSet {
                    for (i in 0 until catArr.length()) {
                        runCatching { SignCategory.valueOf(catArr.getString(i)) }
                            .getOrNull()?.let(::add)
                    }
                }
            } else {
                AlertPreferences().enabledCategories
            }
            val distance = if (obj.isNull("distanceMeters")) null else obj.optInt("distanceMeters")
            val profile = runCatching {
                RoadProfile.valueOf(obj.optString("profile", RoadProfile.URBAN.name))
            }.getOrDefault(RoadProfile.URBAN)

            AlertPreferences(
                enabledCategories = categories,
                enforcementAlertsEnabled = obj.optBoolean("enforcementAlertsEnabled", true),
                cameraAlertsEnabled = obj.optBoolean("cameraAlertsEnabled", false),
                distanceMeters = distance,
                speedMarginKmh = obj.optInt("speedMarginKmh", 5),
                voiceEnabled = obj.optBoolean("voiceEnabled", true),
                soundEnabled = obj.optBoolean("soundEnabled", true),
                vibrationEnabled = obj.optBoolean("vibrationEnabled", true),
                activeRouteOnly = obj.optBoolean("activeRouteOnly", true),
                directionOnly = obj.optBoolean("directionOnly", true),
                minCooldownSeconds = obj.optInt("minCooldownSeconds", 20),
                profile = profile,
                darkModePreferred = obj.optBoolean("darkModePreferred", true)
            )
        }.getOrDefault(AlertPreferences())
    }

    private fun encodeRoadElement(e: RoadElement): JSONObject {
        val enfCategory = e.enforcementCategory
        val alt = e.position.altitudeMeters
        val bearing = e.bearingDegrees
        val limit = e.speedLimitKmh
        return JSONObject().apply {
            put("id", e.id)
            put("category", e.category.name)
            if (enfCategory != null) {
                put("enforcementCategory", enfCategory.name)
            } else {
                put("enforcementCategory", JSONObject.NULL)
            }
            put("lat", e.position.lat)
            put("lon", e.position.lon)
            if (alt != null) put("alt", alt)
            if (bearing != null) put("bearingDegrees", bearing) else put("bearingDegrees", JSONObject.NULL)
            put("bidirectional", e.bidirectional)
            put("roadName", e.roadName)
            if (limit != null) put("speedLimitKmh", limit) else put("speedLimitKmh", JSONObject.NULL)
            put("speedLimitKind", e.speedLimitKind.name)
            put("source", e.source.name)
            put("sourceLabel", e.sourceLabel)
            put("verificationState", e.verificationState.name)
            put("confidenceScore", e.confidenceScore)
            put("updatedAtIso", e.updatedAtIso)
        }
    }

    private fun decodeRoadElements(raw: String): List<RoadElement> {
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val enfRaw = if (obj.isNull("enforcementCategory")) null else obj.optString("enforcementCategory")
                    val enforcement = enfRaw?.let { runCatching { EnforcementCategory.valueOf(it) }.getOrNull() }
                    val limit = if (obj.isNull("speedLimitKmh")) null else obj.optInt("speedLimitKmh")
                    val bearing = if (obj.isNull("bearingDegrees")) null else obj.optDouble("bearingDegrees")
                    val alt = if (obj.has("alt") && !obj.isNull("alt")) obj.optDouble("alt") else null

                    add(
                        RoadElement(
                            id = obj.getString("id"),
                            category = SignCategory.valueOf(obj.getString("category")),
                            enforcementCategory = enforcement,
                            position = GeoPoint(obj.getDouble("lat"), obj.getDouble("lon"), alt),
                            bearingDegrees = bearing,
                            bidirectional = obj.optBoolean("bidirectional", false),
                            roadName = obj.optString("roadName", "Vía sin nombre"),
                            speedLimitKmh = limit,
                            speedLimitKind = SpeedLimitKind.valueOf(obj.getString("speedLimitKind")),
                            source = SourceKind.valueOf(obj.getString("source")),
                            sourceLabel = obj.optString("sourceLabel", "Caché local"),
                            verificationState = VerificationState.valueOf(obj.getString("verificationState")),
                            confidenceScore = obj.optDouble("confidenceScore", 0.9),
                            updatedAtIso = obj.optString("updatedAtIso", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeVehicles(vehicles: List<VehicleProfile>): String {
        val arr = JSONArray()
        for (v in vehicles) {
            arr.put(
                JSONObject().apply {
                    put("id", v.id)
                    put("name", v.name)
                    put("type", v.type.name)
                    put("heightMeters", v.heightMeters)
                    put("widthMeters", v.widthMeters)
                    put("lengthMeters", v.lengthMeters)
                    put("weightKg", v.weightKg)
                    put("fuelType", v.fuelType.name)
                    if (v.consumptionLPer100Km != null) put("consumptionLPer100Km", v.consumptionLPer100Km)
                    put("zbeBadge", v.zbeBadge.name)
                    put("avoidTolls", v.avoidTolls)
                    put("avoidMotorways", v.avoidMotorways)
                    put("avoidFerries", v.avoidFerries)
                    put("isDefault", v.isDefault)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeVehicles(raw: String): List<VehicleProfile> {
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        VehicleProfile(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            type = runCatching { VehicleType.valueOf(o.optString("type", "CAR")) }.getOrDefault(VehicleType.CAR),
                            heightMeters = o.optDouble("heightMeters", 1.65),
                            widthMeters = o.optDouble("widthMeters", 1.95),
                            lengthMeters = o.optDouble("lengthMeters", 4.45),
                            weightKg = o.optInt("weightKg", 1600),
                            fuelType = runCatching { FuelType.valueOf(o.optString("fuelType", "GASOLINE")) }.getOrDefault(FuelType.GASOLINE),
                            consumptionLPer100Km = if (o.has("consumptionLPer100Km") && !o.isNull("consumptionLPer100Km")) o.optDouble("consumptionLPer100Km") else null,
                            zbeBadge = runCatching { ZbeBadge.valueOf(o.optString("zbeBadge", "C")) }.getOrDefault(ZbeBadge.C),
                            avoidTolls = o.optBoolean("avoidTolls", false),
                            avoidMotorways = o.optBoolean("avoidMotorways", false),
                            avoidFerries = o.optBoolean("avoidFerries", false),
                            isDefault = o.optBoolean("isDefault", false)
                        )
                    )
                }
            }
        }.getOrDefault(DEFAULT_VEHICLES)
    }

    data class OfflineCatalogResult(
        val elements: List<RoadElement>,
        val isDemoReference: Boolean
    )

    companion object {
        private val KEY_PREFERENCES_JSON = stringPreferencesKey("preferences_json")
        private val KEY_AUDIO_MODE = stringPreferencesKey("audio_output_mode")
        private val KEY_OFFLINE_CATALOG_JSON = stringPreferencesKey("offline_catalog_json")
        private val KEY_LOCAL_HISTORY_JSON = stringPreferencesKey("local_history_json")
        private val KEY_SUBSCRIPTION_TIER = stringPreferencesKey("subscription_tier")
        private val KEY_BILLING_PERIOD = stringPreferencesKey("subscription_billing_period")
        private val KEY_VEHICLES_JSON = stringPreferencesKey("vehicles_json")
        private val KEY_ACTIVE_VEHICLE_ID = stringPreferencesKey("active_vehicle_id")

        val DEFAULT_VEHICLES: List<VehicleProfile> = listOf(
            VehicleProfile(
                id = "veh-turismo-default",
                name = "Turismo Principal (Etiqueta C)",
                type = VehicleType.CAR,
                heightMeters = 1.55,
                widthMeters = 1.85,
                lengthMeters = 4.40,
                weightKg = 1520,
                fuelType = FuelType.GASOLINE,
                consumptionLPer100Km = 6.1,
                zbeBadge = ZbeBadge.C,
                isDefault = true
            )
        )

        /**
         * Catálogo de referencia DEMO (sintético) para funcionamiento offline inicial cuando no
         * existe conexión con el backend real. Marcado explícitamente como DEMO (Regla RV-03).
         */
        val DEMO_REFERENCE_CATALOG: List<RoadElement> = listOf(
            RoadElement(
                id = "demo-radar-m30-tronco",
                category = SignCategory.SPEED_LIMIT,
                enforcementCategory = EnforcementCategory.RADAR,
                position = GeoPoint(40.4208, -3.6625),
                bearingDegrees = 0.0,
                bidirectional = false,
                roadName = "M-30 Calzada Central (DEMO)",
                speedLimitKmh = 90,
                speedLimitKind = SpeedLimitKind.SPECIFIC,
                source = SourceKind.OFFICIAL,
                sourceLabel = "DEMO · DGT NAP Referencia",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.98,
                updatedAtIso = "2026-12-11T10:00:00Z"
            ),
            RoadElement(
                id = "demo-radar-m30-sentido-contrario",
                category = SignCategory.SPEED_LIMIT,
                enforcementCategory = EnforcementCategory.RADAR,
                position = GeoPoint(40.4215, -3.6627),
                bearingDegrees = 180.0,
                bidirectional = false,
                roadName = "M-30 Sentido Contrario (DEMO)",
                speedLimitKmh = 90,
                speedLimitKind = SpeedLimitKind.SPECIFIC,
                source = SourceKind.OFFICIAL,
                sourceLabel = "DEMO · DGT NAP Referencia",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.98,
                updatedAtIso = "2026-12-11T10:00:00Z"
            ),
            RoadElement(
                id = "demo-radar-via-servicio-paralela",
                category = SignCategory.SPEED_LIMIT,
                enforcementCategory = EnforcementCategory.RADAR,
                position = GeoPoint(40.4212, -3.6621), // ~34 m lateral fuera de tronco
                bearingDegrees = 0.0,
                bidirectional = false,
                roadName = "Vía de Servicio Lateral (DEMO)",
                speedLimitKmh = 50,
                speedLimitKind = SpeedLimitKind.SPECIFIC,
                source = SourceKind.OFFICIAL,
                sourceLabel = "DEMO · OSM Referencia",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.95,
                updatedAtIso = "2026-12-11T10:00:00Z"
            ),
            RoadElement(
                id = "demo-stop-incorporacion",
                category = SignCategory.STOP,
                enforcementCategory = null,
                position = GeoPoint(40.4255, -3.6625),
                bearingDegrees = 0.0,
                bidirectional = false,
                roadName = "Enlace Urbano Norte (DEMO)",
                speedLimitKmh = 40,
                speedLimitKind = SpeedLimitKind.GENERAL,
                source = SourceKind.OPEN_MAP,
                sourceLabel = "DEMO · OSM ES",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.92,
                updatedAtIso = "2026-12-11T10:00:00Z"
            ),
            RoadElement(
                id = "demo-paso-peatones",
                category = SignCategory.PEDESTRIAN_CROSSING,
                enforcementCategory = null,
                position = GeoPoint(40.4272, -3.6625),
                bearingDegrees = 0.0,
                bidirectional = true,
                roadName = "Travesía Norte (DEMO)",
                speedLimitKmh = 30,
                speedLimitKind = SpeedLimitKind.SPECIFIC,
                source = SourceKind.OPEN_MAP,
                sourceLabel = "DEMO · OSM ES",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.91,
                updatedAtIso = "2026-12-11T10:00:00Z"
            ),
            RoadElement(
                id = "demo-semaforo-urbano",
                category = SignCategory.TRAFFIC_LIGHT,
                enforcementCategory = null,
                position = GeoPoint(40.4290, -3.6625),
                bearingDegrees = 0.0,
                bidirectional = false,
                roadName = "Glorieta Acceso (DEMO)",
                speedLimitKmh = null,
                speedLimitKind = SpeedLimitKind.UNKNOWN,
                source = SourceKind.OPEN_MAP,
                sourceLabel = "DEMO · OSM ES",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.90,
                updatedAtIso = "2026-12-11T10:00:00Z"
            ),
            RoadElement(
                id = "demo-camara-cinturon",
                category = SignCategory.OTHER,
                enforcementCategory = EnforcementCategory.CAMERA,
                position = GeoPoint(40.4235, -3.6625),
                bearingDegrees = 0.0,
                bidirectional = false,
                roadName = "M-30 Pórtico Vigilancia (DEMO)",
                speedLimitKmh = null,
                speedLimitKind = SpeedLimitKind.UNKNOWN,
                source = SourceKind.OFFICIAL,
                sourceLabel = "DEMO · Cámara DGT (NO es radar)",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.97,
                updatedAtIso = "2026-12-11T10:00:00Z"
            )
        )
    }
}
