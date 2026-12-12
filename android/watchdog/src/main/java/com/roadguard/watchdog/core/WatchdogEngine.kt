package com.roadguard.watchdog.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Motor de decisión. Compara dos fotos del teléfono y devuelve avisos.
 * Es código puro: no toca Android y se puede probar sin emulador.
 */
object WatchdogEngine {

    private const val PLAY_STORE = "com.android.vending"

    fun evaluate(snapshot: SecuritySnapshot): List<AppAssessment> =
        snapshot.apps.values
            .map { AppRiskAnalyzer.assess(it, snapshot.settings) }
            .sortedWith(compareByDescending<AppAssessment> { it.score }.thenBy { it.app.label })

    /** 100 = sin riesgos conocidos, 0 = el teléfono tiene problemas graves. */
    fun securityScore(
        snapshot: SecuritySnapshot,
        trusted: Set<String> = emptySet(),
        now: Long = System.currentTimeMillis()
    ): Int {
        // Topes: la nota baja con fuerza, pero no se queda siempre a cero.
        val total = appsPenalty(snapshot, trusted).coerceAtMost(50) +
            settingsPenalty(snapshot.settings, now).coerceAtMost(20)
        // La confianza del usuario devuelve puntos visibles: 3 por app, tope 15.
        return (100 - total + trustCredit(snapshot, trusted)).coerceIn(0, 100)
    }

    /** Puntos que devuelve cada app marcada como de confianza. */
    fun trustCredit(snapshot: SecuritySnapshot, trusted: Set<String>): Int =
        (trusted.count { it in snapshot.apps } * 3).coerceAtMost(15)

    /** Suma de descuentos por apps, antes del tope de 50. */
    fun appsPenalty(snapshot: SecuritySnapshot, trusted: Set<String> = emptySet()): Int {
        var sum = 0
        for (assessment in evaluate(snapshot)) {
            if (assessment.app.isSystem) continue
            // Una app de confianza no resta, pero sus avisos de cambios siguen llegando.
            if (assessment.app.packageName in trusted) continue
            sum += when {
                assessment.score >= 60 -> 18
                assessment.score >= 35 -> 8
                assessment.score >= 20 -> 2
                else -> 0
            }
        }
        return sum
    }

    fun settingsPenalty(settings: SecuritySettings, now: Long = System.currentTimeMillis()): Int {
        var penalty = 0
        if (settings.accessibilityServices.isNotEmpty()) penalty += 20
        if (settings.deviceAdmins.isNotEmpty()) penalty += 10
        if (settings.unknownSourcesEnabled) penalty += 10
        if (settings.adbEnabled) penalty += 10
        if (settings.notificationListeners.isNotEmpty()) penalty += 5
        if (settings.devOptionsEnabled) penalty += 5
        if (!settings.verifierEnabled) penalty += 10
        if (!settings.screenLockSecure) penalty += 15
        if (settings.rootDetected) penalty += 10
        if (settings.testKeys) penalty += 5
        if (settings.adbWifiEnabled) penalty += 10
        if (settings.mockLocationApps.isNotEmpty()) penalty += 10
        penalty += when (val age = patchAgeDays(settings.securityPatch, now)) {
            null -> 0
            else -> when {
                age > 730 -> 10
                age > 365 -> 6
                age > 180 -> 3
                else -> 0
            }
        }
        return penalty
    }

    /** Días desde el parche de seguridad de Android. null si no hay fecha legible. */
    fun patchAgeDays(patch: String?, now: Long = System.currentTimeMillis()): Long? {
        if (patch.isNullOrBlank()) return null
        return try {
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
                .parse(patch) ?: return null
            ((now - date.time) / 86_400_000L).coerceAtLeast(0L)
        } catch (_: Exception) {
            null
        }
    }

    fun diff(previous: SecuritySnapshot?, current: SecuritySnapshot): List<Alert> {
        val now = current.capturedAt

        if (previous == null) {
            return listOf(
                Alert(
                    id = "baseline",
                    timestamp = now,
                    severity = Severity.INFO,
                    title = "Primera auditoría completada",
                    detail = "Se guardó el estado actual como referencia para detectar cambios."
                )
            )
        }

        val alerts = mutableListOf<Alert>()

        for ((pkg, app) in current.apps) {
            val old = previous.apps[pkg]

            if (old == null) {
                val assessment = AppRiskAnalyzer.assess(app, current.settings)
                val severity = when {
                    assessment.severity == Severity.CRITICAL -> Severity.CRITICAL
                    app.isSystem -> Severity.INFO
                    assessment.score >= 20 -> Severity.HIGH
                    app.installerPackage != PLAY_STORE -> Severity.HIGH
                    else -> Severity.INFO
                }
                alerts += Alert(
                    id = "install:$pkg",
                    timestamp = now,
                    severity = severity,
                    title = "App instalada: ${app.label}",
                    detail = describeInstall(app, assessment),
                    packageName = pkg
                )
                continue
            }

            if (old.signature != null && app.signature != null && old.signature != app.signature) {
                alerts += Alert(
                    id = "sig:$pkg:${app.signature}",
                    timestamp = now,
                    severity = Severity.CRITICAL,
                    title = "Firma de app cambiada: ${app.label}",
                    detail = "La nueva versión está firmada por otro desarrollador. " +
                        "Si tú no actualizaste, desinstálala.",
                    packageName = pkg
                )
            }

            if (app.versionCode < old.versionCode) {
                alerts += Alert(
                    id = "version_down:$pkg:${app.versionCode}",
                    timestamp = now,
                    severity = Severity.HIGH,
                    title = "${app.label} volvió a una versión anterior",
                    detail = "${old.versionCode} → ${app.versionCode}. Una app legítima no baja de versión.",
                    packageName = pkg
                )
            }

            if (!old.enabled && app.enabled) {
                alerts += Alert(
                    id = "reactivated:$pkg:${app.versionCode}",
                    timestamp = now,
                    severity = Severity.MEDIUM,
                    title = "App reactivada: ${app.label}",
                    detail = "Estaba desactivada y volvió a estar activa.",
                    packageName = pkg
                )
            }

            if (old.installerPackage != app.installerPackage) {
                alerts += Alert(
                    id = "installer_changed:$pkg:${app.installerPackage}",
                    timestamp = now,
                    severity = Severity.HIGH,
                    title = "Cambió el origen de ${app.label}",
                    detail = "Antes: ${old.installerPackage ?: "a mano"} · " +
                        "Ahora: ${app.installerPackage ?: "a mano"}.",
                    packageName = pkg
                )
            }

            if (app.targetSdk < old.targetSdk) {
                alerts += Alert(
                    id = "downgrade:$pkg:${app.targetSdk}",
                    timestamp = now,
                    severity = Severity.HIGH,
                    title = "${app.label} bajó de versión de Android",
                    detail = "API ${old.targetSdk} → ${app.targetSdk}. Las apps viejas tienen menos defensas.",
                    packageName = pkg
                )
            }

            if (previous.formatVersion >= SecuritySnapshot.SNAPSHOT_VERSION) {
                val newlyGranted = app.grantedPermissions - old.grantedPermissions
                for (permission in newlyGranted.sorted()) {
                    val label = PermissionLabels.SENSITIVE[permission] ?: continue
                    alerts += Alert(
                        id = "grant:$pkg:$permission",
                        timestamp = now,
                        severity = Severity.HIGH,
                        title = "Nuevo permiso activo: $label",
                        detail = "${app.label} ya puede usar $label. Si no lo diste tú, revísala.",
                        packageName = pkg
                    )
                }
            }

            if (previous.formatVersion >= SecuritySnapshot.SNAPSHOT_VERSION &&
                old.hasLauncher && !app.hasLauncher && !app.isSystem
            ) {
                alerts += Alert(
                    id = "hidden:$pkg:${app.versionCode}",
                    timestamp = now,
                    severity = Severity.HIGH,
                    title = "App ocultó su icono: ${app.label}",
                    detail = "Ya no aparece en el menú. Sigue instalada y puede correr en segundo plano.",
                    packageName = pkg
                )
            }

            if (old.versionCode != app.versionCode) {
                val added = app.permissions - old.permissions
                if (added.isNotEmpty()) {
                    alerts += Alert(
                        id = "perm:$pkg:${added.sorted().joinToString(",")}",
                        timestamp = now,
                        severity = Severity.HIGH,
                        title = "Permisos nuevos en ${app.label}",
                        detail = "Versión ${old.versionCode} → ${app.versionCode}. " +
                            "Pide ahora: ${added.joinToString { shortPermission(it) }}",
                        packageName = pkg
                    )
                } else {
                    alerts += Alert(
                        id = "update:$pkg:${app.versionCode}",
                        timestamp = now,
                        severity = Severity.INFO,
                        title = "App actualizada: ${app.label}",
                        detail = "${old.versionName.ifBlank { old.versionCode.toString() }} → " +
                            app.versionName.ifBlank { app.versionCode.toString() },
                        packageName = pkg
                    )
                }
            } else {
                val added = app.permissions - old.permissions
                if (added.isNotEmpty()) {
                    alerts += Alert(
                        id = "perm:$pkg:${added.sorted().joinToString(",")}",
                        timestamp = now,
                        severity = Severity.HIGH,
                        title = "Permisos nuevos en ${app.label}",
                        detail = "Pide ahora: ${added.joinToString { shortPermission(it) }}",
                        packageName = pkg
                    )
                }
            }
        }

        for ((pkg, old) in previous.apps) {
            if (current.apps.containsKey(pkg)) continue
            alerts += Alert(
                id = "remove:$pkg",
                timestamp = now,
                severity = Severity.INFO,
                title = "App desinstalada: ${old.label}",
                detail = pkg,
                packageName = pkg
            )
        }

        val oldSettings = previous.settings
        val newSettings = current.settings

        for (service in newSettings.accessibilityServices - oldSettings.accessibilityServices) {
            alerts += Alert(
                id = "access:$service",
                timestamp = now,
                severity = Severity.CRITICAL,
                title = "Accesibilidad activada",
                detail = "$service puede leer toda la pantalla y pulsar por ti."
            )
        }

        for (admin in newSettings.deviceAdmins - oldSettings.deviceAdmins) {
            alerts += Alert(
                id = "admin:$admin",
                timestamp = now,
                severity = Severity.CRITICAL,
                title = "Nuevo administrador del teléfono",
                detail = "$admin puede borrar datos o bloquear el dispositivo."
            )
        }

        for (listener in newSettings.notificationListeners - oldSettings.notificationListeners) {
            alerts += Alert(
                id = "listener:$listener",
                timestamp = now,
                severity = Severity.HIGH,
                title = "Nuevo lector de notificaciones",
                detail = listener
            )
        }

        for (installer in newSettings.installerApps - oldSettings.installerApps) {
            alerts += Alert(
                id = "installer:$installer",
                timestamp = now,
                severity = Severity.HIGH,
                title = "Nueva app que puede instalar APKs",
                detail = "$installer puede pedirte instalar paquetes fuera de la tienda.",
                packageName = installer
            )
        }

        if (!oldSettings.adbEnabled && newSettings.adbEnabled) {
            alerts += Alert(
                id = "adb_enabled",
                timestamp = now,
                severity = Severity.HIGH,
                title = "Depuración USB activada",
                detail = "Un ordenador conectado puede controlar el teléfono."
            )
        }

        // Solo si antes había un valor: la primera foto tras actualizar no debe avisar.
        if (!oldSettings.activeKeyboard.isNullOrBlank() &&
            oldSettings.activeKeyboard != newSettings.activeKeyboard &&
            !newSettings.activeKeyboard.isNullOrBlank()
        ) {
            alerts += Alert(
                id = "ime:${newSettings.activeKeyboard}",
                timestamp = now,
                severity = Severity.HIGH,
                title = "Teclado activo cambiado",
                detail = "${shortComponent(newSettings.activeKeyboard)} puede leer todo lo que escribes."
            )
        }

        if (!oldSettings.launcherPackage.isNullOrBlank() &&
            oldSettings.launcherPackage != newSettings.launcherPackage &&
            !newSettings.launcherPackage.isNullOrBlank()
        ) {
            alerts += Alert(
                id = "home:${newSettings.launcherPackage}",
                timestamp = now,
                severity = Severity.HIGH,
                title = "Pantalla de inicio cambiada",
                detail = "Ahora abre ${newSettings.launcherPackage}. Al desbloquear verás lo que muestre."
            )
        }

        if (previous.formatVersion >= SecuritySnapshot.SNAPSHOT_VERSION) {
            for (mock in newSettings.mockLocationApps - oldSettings.mockLocationApps) {
                alerts += Alert(
                    id = "mock:$mock",
                    timestamp = now,
                    severity = Severity.HIGH,
                    title = "App de ubicación falsa activada",
                    detail = "$mock puede simular el GPS y moverte a otro sitio.",
                    packageName = mock
                )
            }
        }

        if (!oldSettings.rootDetected && newSettings.rootDetected) {
            alerts += Alert(
                id = "root_detected",
                timestamp = now,
                severity = Severity.CRITICAL,
                title = "Acceso root detectado",
                detail = "Hay binarios de root visibles. Cualquier app con permiso puede saltarse Android."
            )
        }

        if (!oldSettings.adbWifiEnabled && newSettings.adbWifiEnabled) {
            alerts += Alert(
                id = "adb_wifi",
                timestamp = now,
                severity = Severity.HIGH,
                title = "Depuración inalámbrica activada",
                detail = "Un equipo en la misma red puede intentar controlar el teléfono."
            )
        }

        if (oldSettings.locationEnabled && !newSettings.locationEnabled) {
            alerts += Alert(
                id = "location_off",
                timestamp = now,
                severity = Severity.MEDIUM,
                title = "Ubicación del sistema desactivada",
                detail = "El GPS y las apps de mapas no pueden obtener posición."
            )
        }

        if (oldSettings.gpsEnabled && !newSettings.gpsEnabled) {
            alerts += Alert(
                id = "gps_off",
                timestamp = now,
                severity = Severity.MEDIUM,
                title = "Proveedor GPS desactivado",
                detail = "Solo queda ubicación aproximada por red o Wi-Fi."
            )
        }

        if (oldSettings.screenLockSecure && !newSettings.screenLockSecure) {
            alerts += Alert(
                id = "lock_disabled",
                timestamp = now,
                severity = Severity.CRITICAL,
                title = "Bloqueo de pantalla desactivado",
                detail = "Sin PIN, patrón o huella, cualquiera que tenga el teléfono puede usarlo."
            )
        }

        if (oldSettings.verifierEnabled && !newSettings.verifierEnabled) {
            alerts += Alert(
                id = "verifier_off",
                timestamp = now,
                severity = Severity.HIGH,
                title = "Verificación de apps desactivada",
                detail = "Android ya no revisa las apps al instalarlas. Vuelve a activarla en Play Store."
            )
        }

        return alerts
    }

    private fun describeInstall(app: InstalledAppInfo, assessment: AppAssessment): String {
        val origin = when (app.installerPackage) {
            null -> "APK instalado a mano"
            "com.google.android.packageinstaller" -> "instalador de Android (APK a mano)"
            else -> app.installerPackage
        }
        if (assessment.findings.isEmpty()) {
            return "Origen: $origin. Sin permisos de riesgo."
        }
        return "Origen: $origin. " + assessment.findings
            .take(3)
            .joinToString(" · ") { it.title }
    }

    private fun shortComponent(value: String): String =
        value.substringAfterLast('/').ifBlank { value }

    private fun shortPermission(permission: String): String =
        permission.removePrefix("android.permission.").replace('_', ' ').lowercase()
}
