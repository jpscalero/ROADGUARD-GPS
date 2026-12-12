package com.roadguard.watchdog.core

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.io.File
import java.security.MessageDigest

/** Lee el estado real del teléfono con las APIs públicas de Android. */
object SecurityScanner {

    private const val REQUEST_INSTALL_PACKAGES = "android.permission.REQUEST_INSTALL_PACKAGES"
    private const val PACKAGE_VERIFIER_ENABLE = "package_verifier_enable"

    /** MiUI y otros fabricantes ponen apps de fábrica en /product/data-app sin marcarlas como sistema. */
    private val PREINSTALLED_PREFIXES = listOf(
        "/system/",
        "/system_ext/",
        "/product/",
        "/vendor/",
        "/odm/",
        "/oem/",
        "/preload/",
        "/cust/"
    )

    fun scan(context: Context): SecuritySnapshot {
        val pm = context.packageManager
        val apps = LinkedHashMap<String, InstalledAppInfo>()
        val launcherPackages = launcherPackages(pm)

        val packages = try {
            pm.getInstalledPackages(PackageManager.GET_PERMISSIONS or signingFlag())
        } catch (_: Exception) {
            emptyList()
        }

        for (info in packages) {
            val appInfo = info.applicationInfo ?: continue
            val label = try {
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                appInfo.packageName
            }

            val installer = try {
                pm.getInstallerPackageName(appInfo.packageName)
            } catch (_: Exception) {
                null
            }

            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }

            val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
            val isSystem = (appInfo.flags and systemFlags) != 0 || isPreinstalled(appInfo)

            val granted = readGrantedPermissions(info)

            apps[appInfo.packageName] = InstalledAppInfo(
                packageName = appInfo.packageName,
                label = label,
                versionCode = versionCode,
                versionName = info.versionName.orEmpty(),
                firstInstallTime = info.firstInstallTime,
                lastUpdateTime = info.lastUpdateTime,
                installerPackage = installer,
                isSystem = isSystem,
                targetSdk = appInfo.targetSdkVersion,
                permissions = info.requestedPermissions?.toHashSet() ?: emptySet(),
                grantedPermissions = granted,
                uid = appInfo.uid,
                signature = readSignature(info),
                hasLauncher = launcherPackages.contains(appInfo.packageName),
                enabled = appInfo.enabled
            )
        }

        // Android 8+ no tiene "orígenes desconocidos" global: el permiso es por app.
        val installerApps = apps.values
            .asSequence()
            .filter { !it.isSystem && it.packageName != context.packageName }
            .filter { it.permissions.contains(REQUEST_INSTALL_PACKAGES) }
            .map { it.packageName }
            .toSet()

        return SecuritySnapshot(
            capturedAt = System.currentTimeMillis(),
            apps = apps,
            settings = readSettings(context, installerApps, apps)
        )
    }

    /** Permisos peligrosos ya concedidos (no solo declarados en el manifiesto). */
    private fun readGrantedPermissions(info: PackageInfo): Set<String> {
        val requested = info.requestedPermissions ?: return emptySet()
        val flags = info.requestedPermissionsFlags ?: return emptySet()
        val granted = mutableSetOf<String>()
        for (index in requested.indices) {
            val flag = flags.getOrNull(index) ?: continue
            if ((flag and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                granted += requested[index]
            }
        }
        return granted
    }

    private fun isPreinstalled(appInfo: ApplicationInfo): Boolean {
        val path = appInfo.sourceDir ?: return false
        return PREINSTALLED_PREFIXES.any { path.startsWith(it) }
    }

    @Suppress("DEPRECATION")
    private fun signingFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

    /** Huella del certificado que firma el APK instalado. */
    private fun readSignature(info: PackageInfo): String? = try {
        val signer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()
        }
        signer?.toByteArray()?.let { bytes ->
            MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
        }
    } catch (_: Exception) {
        null
    }

    private fun launcherPackages(pm: PackageManager): Set<String> = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()
    } catch (_: Exception) {
        emptySet()
    }

    private fun readSettings(
        context: Context,
        installerApps: Set<String>,
        apps: Map<String, InstalledAppInfo>
    ): SecuritySettings {
        val resolver = context.contentResolver

        val accessibility = readComponentList(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        // No hay constante pública para esta clave; el nombre es estable en Android.
        val listeners = readComponentList(resolver, "enabled_notification_listeners")

        val admins = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                dpm.activeAdmins.orEmpty().map { it.flattenToShortString() }.toSet()
            } catch (_: Exception) {
                emptySet()
            }
        } else {
            emptySet()
        }

        val keyboard = try {
            Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        } catch (_: Exception) {
            null
        }

        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val location = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

        return SecuritySettings(
            accessibilityServices = accessibility,
            notificationListeners = listeners,
            deviceAdmins = admins,
            installerApps = installerApps,
            adbEnabled = readInt(resolver, Settings.Global.ADB_ENABLED) == 1,
            devOptionsEnabled = readInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED) == 1,
            activeKeyboard = keyboard,
            launcherPackage = activeLauncher(context),
            verifierEnabled = readInt(resolver, PACKAGE_VERIFIER_ENABLE, 1) == 1,
            screenLockSecure = keyguard?.isDeviceSecure ?: true,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            locationEnabled = locationEnabled(location),
            gpsEnabled = providerEnabled(location, LocationManager.GPS_PROVIDER),
            // Claves estables de Android; las constantes públicas no existen en SDK 35.
            wifiScanAlways = readInt(resolver, "wifi_scan_always_enabled") == 1,
            bleScanAlways = readInt(resolver, "ble_scan_always_enabled") == 1,
            mockLocationApps = readMockLocationApps(context, apps),
            airplaneMode = readInt(resolver, Settings.Global.AIRPLANE_MODE_ON) == 1,
            powerSaveMode = power?.isPowerSaveMode == true,
            rootDetected = rootDetected(),
            testKeys = Build.TAGS?.contains("test-keys") == true,
            adbWifiEnabled = readInt(resolver, "adb_wifi_enabled") == 1
        )
    }

    private fun locationEnabled(manager: LocationManager?): Boolean {
        if (manager == null) return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.isLocationEnabled
            } else {
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun providerEnabled(manager: LocationManager?, provider: String): Boolean = try {
        manager?.isProviderEnabled(provider) == true
    } catch (_: Exception) {
        false
    }

    /** Apps a las que el sistema deja simular la ubicación. */
    private fun readMockLocationApps(
        context: Context,
        apps: Map<String, InstalledAppInfo>
    ): Set<String> {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return emptySet()
        val result = mutableSetOf<String>()
        for (app in apps.values) {
            if (app.isSystem) continue
            try {
                val mode = appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    app.uid,
                    app.packageName
                )
                if (mode == AppOpsManager.MODE_ALLOWED) result += app.packageName
            } catch (_: Exception) {
                // Sin acceso a AppOps para esa app
            }
        }
        return result
    }

    private fun rootDetected(): Boolean {
        val paths = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/data/local/su",
            "/data/local/bin/su",
            "/data/local/xbin/su"
        )
        return paths.any { path -> try { File(path).exists() } catch (_: Exception) { false } }
    }

    private fun activeLauncher(context: Context): String? = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager
            .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
            ?.packageName
    } catch (_: Exception) {
        null
    }

    private fun readComponentList(
        resolver: android.content.ContentResolver,
        key: String
    ): Set<String> = try {
        Settings.Secure.getString(resolver, key)
            .orEmpty()
            .split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    } catch (_: Exception) {
        emptySet()
    }

    private fun readInt(
        resolver: android.content.ContentResolver,
        key: String,
        default: Int = 0
    ): Int = try {
        Settings.Global.getInt(resolver, key, default)
    } catch (_: Exception) {
        default
    }
}
