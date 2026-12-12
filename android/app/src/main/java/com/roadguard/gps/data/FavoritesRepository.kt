package com.roadguard.gps.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

private val Context.favoritesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "roadguard_favorites"
)

data class FavoritePlace(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val address: String = "",
    val createdAtIso: String = ""
)

data class RecentDestination(
    val label: String,
    val lat: Double,
    val lon: Double,
    val visitedAtEpochMs: Long
)

data class TripHistoryEntry(
    val id: String,
    val roadSummary: String,
    val distanceMeters: Int,
    val durationMinutes: Int,
    val recordedAtEpochMs: Long
)

/**
 * Repositorio local de lugares favoritos, destinos recientes e historial de viajes
 * estrictamente sujeto a consentimiento del conductor (RGPD).
 */
class FavoritesRepository(context: Context) {

    private val dataStore = context.applicationContext.favoritesDataStore

    val favoritesFlow: Flow<List<FavoritePlace>> = dataStore.data.map { prefs ->
        decodeFavorites(prefs[KEY_FAVORITES_JSON].orEmpty())
    }

    val recentsFlow: Flow<List<RecentDestination>> = dataStore.data.map { prefs ->
        decodeRecents(prefs[KEY_RECENTS_JSON].orEmpty())
    }

    val tripHistoryFlow: Flow<List<TripHistoryEntry>> = dataStore.data.map { prefs ->
        decodeTrips(prefs[KEY_TRIPS_JSON].orEmpty())
    }

    val historyConsentFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_HISTORY_CONSENT] ?: false
    }

    suspend fun saveFavorite(
        label: String,
        lat: Double,
        lon: Double,
        address: String = ""
    ): FavoritePlace {
        val item = FavoritePlace(
            id = "fav-${UUID.randomUUID().toString().take(8)}",
            name = label.trim().ifBlank { "Lugar guardado" },
            latitude = lat,
            longitude = lon,
            address = address,
            createdAtIso = currentUtcIso()
        )
        dataStore.edit { prefs ->
            val current = decodeFavorites(prefs[KEY_FAVORITES_JSON].orEmpty())
                .filterNot { it.name.equals(item.name, ignoreCase = true) }
            val updated = (listOf(item) + current).take(MAX_FAVORITES)
            prefs[KEY_FAVORITES_JSON] = encodeFavorites(updated)
        }
        return item
    }

    suspend fun replaceFavoritesFromRemote(items: List<FavoritePlace>) {
        dataStore.edit { prefs ->
            prefs[KEY_FAVORITES_JSON] = encodeFavorites(items.take(MAX_FAVORITES))
        }
    }

    suspend fun removeFavorite(id: String) {
        dataStore.edit { prefs ->
            val updated = decodeFavorites(prefs[KEY_FAVORITES_JSON].orEmpty())
                .filterNot { it.id == id }
            prefs[KEY_FAVORITES_JSON] = encodeFavorites(updated)
        }
    }

    suspend fun setHistoryConsent(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_HISTORY_CONSENT] = enabled
            if (!enabled) {
                prefs.remove(KEY_RECENTS_JSON)
                prefs.remove(KEY_TRIPS_JSON)
            }
        }
    }

    suspend fun recordRecentDestinationIfConsented(label: String, lat: Double, lon: Double) {
        dataStore.edit { prefs ->
            if (prefs[KEY_HISTORY_CONSENT] != true) return@edit
            val entry = RecentDestination(
                label = label.trim().ifBlank { "Destino" },
                lat = lat,
                lon = lon,
                visitedAtEpochMs = System.currentTimeMillis()
            )
            val existing = decodeRecents(prefs[KEY_RECENTS_JSON].orEmpty())
                .filterNot { it.label.equals(entry.label, ignoreCase = true) }
            prefs[KEY_RECENTS_JSON] = encodeRecents((listOf(entry) + existing).take(MAX_RECENTS))
        }
    }

    suspend fun recordTripIfConsented(roadSummary: String, distanceMeters: Int, durationMinutes: Int) {
        dataStore.edit { prefs ->
            if (prefs[KEY_HISTORY_CONSENT] != true) return@edit
            val entry = TripHistoryEntry(
                id = "trip-${UUID.randomUUID().toString().take(8)}",
                roadSummary = roadSummary,
                distanceMeters = distanceMeters.coerceAtLeast(0),
                durationMinutes = durationMinutes.coerceAtLeast(1),
                recordedAtEpochMs = System.currentTimeMillis()
            )
            val existing = decodeTrips(prefs[KEY_TRIPS_JSON].orEmpty())
            prefs[KEY_TRIPS_JSON] = encodeTrips((listOf(entry) + existing).take(MAX_TRIPS))
        }
    }

    suspend fun clearAllHistory() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_RECENTS_JSON)
            prefs.remove(KEY_TRIPS_JSON)
        }
    }

    private fun encodeFavorites(items: List<FavoritePlace>): String {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("latitude", item.latitude)
                    put("longitude", item.longitude)
                    put("address", item.address)
                    put("createdAtIso", item.createdAtIso)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeFavorites(raw: String): List<FavoritePlace> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        FavoritePlace(
                            id = o.getString("id"),
                            name = o.optString("name", o.optString("label", "Lugar guardado")),
                            latitude = if (o.has("latitude")) o.getDouble("latitude") else o.getDouble("lat"),
                            longitude = if (o.has("longitude")) o.getDouble("longitude") else o.getDouble("lon"),
                            address = o.optString("address"),
                            createdAtIso = o.optString("createdAtIso")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeRecents(items: List<RecentDestination>): String {
        val arr = JSONArray()
        items.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("label", r.label)
                    put("lat", r.lat)
                    put("lon", r.lon)
                    put("visitedAtEpochMs", r.visitedAtEpochMs)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeRecents(raw: String): List<RecentDestination> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        RecentDestination(
                            label = o.getString("label"),
                            lat = o.getDouble("lat"),
                            lon = o.getDouble("lon"),
                            visitedAtEpochMs = o.optLong("visitedAtEpochMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeTrips(items: List<TripHistoryEntry>): String {
        val arr = JSONArray()
        items.forEach { t ->
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("roadSummary", t.roadSummary)
                    put("distanceMeters", t.distanceMeters)
                    put("durationMinutes", t.durationMinutes)
                    put("recordedAtEpochMs", t.recordedAtEpochMs)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeTrips(raw: String): List<TripHistoryEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        TripHistoryEntry(
                            id = o.getString("id"),
                            roadSummary = o.getString("roadSummary"),
                            distanceMeters = o.optInt("distanceMeters", 0),
                            durationMinutes = o.optInt("durationMinutes", 0),
                            recordedAtEpochMs = o.optLong("recordedAtEpochMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private val KEY_FAVORITES_JSON = stringPreferencesKey("favorites_json")
        private val KEY_RECENTS_JSON = stringPreferencesKey("recents_json")
        private val KEY_TRIPS_JSON = stringPreferencesKey("trips_json")
        private val KEY_HISTORY_CONSENT = booleanPreferencesKey("history_consent_opt_in")
        private const val MAX_FAVORITES = 50
        private const val MAX_RECENTS = 25
        private const val MAX_TRIPS = 100

        private fun currentUtcIso(): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date())
        }
    }
}
