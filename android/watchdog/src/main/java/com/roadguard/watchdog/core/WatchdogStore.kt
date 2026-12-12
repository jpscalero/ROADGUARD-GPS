package com.roadguard.watchdog.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Guarda la última foto y los avisos en el propio teléfono. Sin nube. */
object WatchdogStore {

    private const val PREFS = "watchdog_store"
    private const val KEY_SNAPSHOT = "snapshot"
    private const val KEY_ALERTS = "alerts"
    private const val KEY_TRUSTED = "trusted"
    private const val KEY_HISTORY = "history"
    private const val KEY_INTERVAL = "interval_minutes"
    private const val KEY_SEEN = "alerts_seen_at"
    private const val MAX_ALERTS = 200
    private const val MAX_HISTORY = 48

    const val DEFAULT_INTERVAL_MINUTES = 2

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadSnapshot(context: Context): SecuritySnapshot? {
        val raw = prefs(context).getString(KEY_SNAPSHOT, null) ?: return null
        return try {
            decodeSnapshot(JSONObject(raw))
        } catch (_: Exception) {
            null
        }
    }

    fun saveSnapshot(context: Context, snapshot: SecuritySnapshot) {
        try {
            prefs(context).edit().putString(KEY_SNAPSHOT, encodeSnapshot(snapshot).toString()).apply()
        } catch (_: Exception) {
            // Si falla el guardado, el siguiente escaneo lo reintenta.
        }
    }

    fun loadAlerts(context: Context): List<Alert> {
        val raw = prefs(context).getString(KEY_ALERTS, null) ?: return emptyList()
        return try {
            decodeAlerts(JSONArray(raw))
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAlerts(context: Context, alerts: List<Alert>) {
        try {
            prefs(context)
                .edit()
                .putString(KEY_ALERTS, encodeAlerts(alerts.take(MAX_ALERTS)).toString())
                .apply()
        } catch (_: Exception) {
            // Ignorado
        }
    }

    fun loadTrusted(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_TRUSTED, null) ?: return emptySet()
        return try {
            val array = JSONArray(raw)
            val values = mutableSetOf<String>()
            for (i in 0 until array.length()) {
                values += array.getString(i)
            }
            values
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun saveTrusted(context: Context, packages: Set<String>) {
        try {
            prefs(context)
                .edit()
                .putString(KEY_TRUSTED, encodeSet(packages).toString())
                .apply()
        } catch (_: Exception) {
            // Ignorado
        }
    }

    fun loadIntervalMinutes(context: Context): Int =
        try {
            prefs(context).getInt(KEY_INTERVAL, DEFAULT_INTERVAL_MINUTES)
        } catch (_: Exception) {
            DEFAULT_INTERVAL_MINUTES
        }

    fun saveIntervalMinutes(context: Context, minutes: Int) {
        try {
            prefs(context).edit().putInt(KEY_INTERVAL, minutes.coerceIn(1, 60)).apply()
        } catch (_: Exception) {
            // Ignorado
        }
    }

    fun loadAlertsSeenAt(context: Context): Long =
        try {
            prefs(context).getLong(KEY_SEEN, 0L)
        } catch (_: Exception) {
            0L
        }

    fun saveAlertsSeenAt(context: Context, timestamp: Long) {
        try {
            prefs(context).edit().putLong(KEY_SEEN, timestamp).apply()
        } catch (_: Exception) {
            // Ignorado
        }
    }

    fun loadHistory(context: Context): List<ScorePoint> {
        val raw = prefs(context).getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            decodeHistory(JSONArray(raw))
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveHistory(context: Context, history: List<ScorePoint>) {
        val trimmed = history.takeLast(MAX_HISTORY)
        try {
            prefs(context)
                .edit()
                .putString(KEY_HISTORY, encodeHistory(trimmed).toString())
                .apply()
        } catch (_: Exception) {
            // Ignorado
        }
    }

    private fun encodeSnapshot(snapshot: SecuritySnapshot): JSONObject {
        val apps = JSONArray()
        for (app in snapshot.apps.values) {
            val permissions = JSONArray()
            app.permissions.forEach { permissions.put(it) }
            val granted = JSONArray()
            app.grantedPermissions.forEach { granted.put(it) }
            apps.put(
                JSONObject()
                    .put("pkg", app.packageName)
                    .put("label", app.label)
                    .put("vc", app.versionCode)
                    .put("vn", app.versionName)
                    .put("first", app.firstInstallTime)
                    .put("last", app.lastUpdateTime)
                    .put("installer", app.installerPackage ?: JSONObject.NULL)
                    .put("system", app.isSystem)
                    .put("target", app.targetSdk)
                    .put("perms", permissions)
                    .put("granted", granted)
                    .put("uid", app.uid)
                    .put("sig", app.signature ?: JSONObject.NULL)
                    .put("launcher", app.hasLauncher)
                    .put("enabled", app.enabled)
            )
        }

        val settings = JSONObject()
            .put("access", encodeSet(snapshot.settings.accessibilityServices))
            .put("listeners", encodeSet(snapshot.settings.notificationListeners))
            .put("admins", encodeSet(snapshot.settings.deviceAdmins))
            .put("installers", encodeSet(snapshot.settings.installerApps))
            .put("adb", snapshot.settings.adbEnabled)
            .put("dev", snapshot.settings.devOptionsEnabled)
            .put("ime", snapshot.settings.activeKeyboard ?: JSONObject.NULL)
            .put("home", snapshot.settings.launcherPackage ?: JSONObject.NULL)
            .put("verifier", snapshot.settings.verifierEnabled)
            .put("lock", snapshot.settings.screenLockSecure)
            .put("patch", snapshot.settings.securityPatch ?: JSONObject.NULL)
            .put("loc", snapshot.settings.locationEnabled)
            .put("gps", snapshot.settings.gpsEnabled)
            .put("wifiscan", snapshot.settings.wifiScanAlways)
            .put("blescan", snapshot.settings.bleScanAlways)
            .put("mock", encodeSet(snapshot.settings.mockLocationApps))
            .put("air", snapshot.settings.airplaneMode)
            .put("power", snapshot.settings.powerSaveMode)
            .put("root", snapshot.settings.rootDetected)
            .put("testkeys", snapshot.settings.testKeys)
            .put("adbwifi", snapshot.settings.adbWifiEnabled)

        return JSONObject()
            .put("v", snapshot.formatVersion)
            .put("at", snapshot.capturedAt)
            .put("apps", apps)
            .put("settings", settings)
    }

    private fun decodeSnapshot(json: JSONObject): SecuritySnapshot {
        val apps = LinkedHashMap<String, InstalledAppInfo>()
        val array = json.optJSONArray("apps") ?: JSONArray()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val permissions = mutableSetOf<String>()
            val perms = item.optJSONArray("perms") ?: JSONArray()
            for (j in 0 until perms.length()) {
                permissions += perms.getString(j)
            }
            val granted = mutableSetOf<String>()
            val grantedArray = item.optJSONArray("granted") ?: JSONArray()
            for (j in 0 until grantedArray.length()) {
                granted += grantedArray.getString(j)
            }
            val pkg = item.getString("pkg")
            apps[pkg] = InstalledAppInfo(
                packageName = pkg,
                label = item.optString("label", pkg),
                versionCode = item.optLong("vc", 0L),
                versionName = item.optString("vn", ""),
                firstInstallTime = item.optLong("first", 0L),
                lastUpdateTime = item.optLong("last", 0L),
                installerPackage = if (item.isNull("installer")) null else item.optString("installer"),
                isSystem = item.optBoolean("system", false),
                targetSdk = item.optInt("target", 0),
                permissions = permissions,
                grantedPermissions = granted,
                uid = item.optInt("uid", 0),
                signature = if (item.isNull("sig")) null else item.optString("sig").ifBlank { null },
                hasLauncher = item.optBoolean("launcher", true),
                enabled = item.optBoolean("enabled", true)
            )
        }

        val settingsJson = json.optJSONObject("settings") ?: JSONObject()
        val settings = SecuritySettings(
            accessibilityServices = decodeSet(settingsJson.optJSONArray("access")),
            notificationListeners = decodeSet(settingsJson.optJSONArray("listeners")),
            deviceAdmins = decodeSet(settingsJson.optJSONArray("admins")),
            installerApps = decodeSet(settingsJson.optJSONArray("installers")),
            adbEnabled = settingsJson.optBoolean("adb", false),
            devOptionsEnabled = settingsJson.optBoolean("dev", false),
            activeKeyboard = if (settingsJson.isNull("ime")) null else settingsJson.optString("ime").ifBlank { null },
            launcherPackage = if (settingsJson.isNull("home")) null else settingsJson.optString("home").ifBlank { null },
            verifierEnabled = settingsJson.optBoolean("verifier", true),
            screenLockSecure = settingsJson.optBoolean("lock", true),
            securityPatch = if (settingsJson.isNull("patch")) null else settingsJson.optString("patch").ifBlank { null },
            locationEnabled = settingsJson.optBoolean("loc", true),
            gpsEnabled = settingsJson.optBoolean("gps", true),
            wifiScanAlways = settingsJson.optBoolean("wifiscan", false),
            bleScanAlways = settingsJson.optBoolean("blescan", false),
            mockLocationApps = decodeSet(settingsJson.optJSONArray("mock")),
            airplaneMode = settingsJson.optBoolean("air", false),
            powerSaveMode = settingsJson.optBoolean("power", false),
            rootDetected = settingsJson.optBoolean("root", false),
            testKeys = settingsJson.optBoolean("testkeys", false),
            adbWifiEnabled = settingsJson.optBoolean("adbwifi", false)
        )

        return SecuritySnapshot(
            capturedAt = json.optLong("at", 0L),
            apps = apps,
            settings = settings,
            formatVersion = json.optInt("v", 0)
        )
    }

    private fun encodeAlerts(alerts: List<Alert>): JSONArray {
        val array = JSONArray()
        for (alert in alerts) {
            array.put(
                JSONObject()
                    .put("id", alert.id)
                    .put("ts", alert.timestamp)
                    .put("sev", alert.severity.name)
                    .put("title", alert.title)
                    .put("detail", alert.detail)
                    .put("pkg", alert.packageName ?: JSONObject.NULL)
            )
        }
        return array
    }

    private fun decodeAlerts(array: JSONArray): List<Alert> {
        val alerts = mutableListOf<Alert>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            alerts += Alert(
                id = item.getString("id"),
                timestamp = item.optLong("ts", 0L),
                severity = runCatching { Severity.valueOf(item.getString("sev")) }.getOrDefault(Severity.INFO),
                title = item.optString("title", ""),
                detail = item.optString("detail", ""),
                packageName = if (item.isNull("pkg")) null else item.optString("pkg")
            )
        }
        return alerts
    }

    private fun encodeHistory(history: List<ScorePoint>): JSONArray {
        val array = JSONArray()
        for (point in history) {
            array.put(JSONArray().put(point.timestamp).put(point.score))
        }
        return array
    }

    private fun decodeHistory(array: JSONArray): List<ScorePoint> {
        val history = mutableListOf<ScorePoint>()
        for (i in 0 until array.length()) {
            val pair = array.optJSONArray(i) ?: continue
            history += ScorePoint(timestamp = pair.optLong(0, 0L), score = pair.optInt(1, 0))
        }
        return history
    }

    private fun encodeSet(values: Set<String>): JSONArray {
        val array = JSONArray()
        values.forEach { array.put(it) }
        return array
    }

    private fun decodeSet(array: JSONArray?): Set<String> {
        if (array == null) return emptySet()
        val values = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            values += array.getString(i)
        }
        return values
    }
}
