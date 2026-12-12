package com.roadguard.watchdog.core

/** Datos de una app instalada que el vigilante necesita para puntuarla. */
data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val versionCode: Long,
    val versionName: String,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
    val installerPackage: String?,
    val isSystem: Boolean,
    val targetSdk: Int,
    val permissions: Set<String>,
    /** Permisos peligrosos ya concedidos, no solo pedidos. */
    val grantedPermissions: Set<String> = emptySet(),
    /** UID del proceso: hace falta para consultar AppOps (ubicación falsa). */
    val uid: Int = 0,
    /** Huella SHA-256 del certificado. Cambia si la app es falsa o republicada. */
    val signature: String? = null,
    /** Si muestra icono en el menú. Una app sin icono vive escondida. */
    val hasLauncher: Boolean = true,
    val enabled: Boolean = true
)

/** Ajustes del sistema que abren la puerta a ataques. */
data class SecuritySettings(
    val accessibilityServices: Set<String>,
    val notificationListeners: Set<String>,
    val deviceAdmins: Set<String>,
    /** Apps de usuario que pueden instalar APKs (permiso REQUEST_INSTALL_PACKAGES). */
    val installerApps: Set<String>,
    val adbEnabled: Boolean,
    val devOptionsEnabled: Boolean,
    /** Teclado activo: puede leer todo lo que escribes. */
    val activeKeyboard: String? = null,
    /** Pantalla de inicio activa: puede cambiar lo que ves al desbloquear. */
    val launcherPackage: String? = null,
    /** Verificación de apps (Play Protect). Si está apagada, nadie revisa instalaciones. */
    val verifierEnabled: Boolean = true,
    /** PIN, patrón o huella configurados. Sin bloqueo, cualquiera abre el teléfono. */
    val screenLockSecure: Boolean = true,
    /** Fecha del parche de seguridad de Android, formato AAAA-MM-DD. */
    val securityPatch: String? = null,
    /** Ubicación del sistema activada. */
    val locationEnabled: Boolean = true,
    /** Proveedor GPS activado. */
    val gpsEnabled: Boolean = true,
    /** Escaneo Wi-Fi para ubicación (mejora el GPS bajo techo). */
    val wifiScanAlways: Boolean = false,
    /** Escaneo Bluetooth para ubicación. */
    val bleScanAlways: Boolean = false,
    /** Apps con ubicación simulada permitida: pueden falsear el GPS. */
    val mockLocationApps: Set<String> = emptySet(),
    val airplaneMode: Boolean = false,
    val powerSaveMode: Boolean = false,
    /** Binarios `su` visibles o ROM de pruebas. */
    val rootDetected: Boolean = false,
    val testKeys: Boolean = false,
    /** Depuración inalámbrica: cualquiera en la red puede intentar entrar. */
    val adbWifiEnabled: Boolean = false
) {
    /** Desde Android 8 no hay interruptor global: hay que mirar qué apps pueden instalar. */
    val unknownSourcesEnabled: Boolean get() = installerApps.isNotEmpty()
}

/** Foto completa del teléfono en un momento dado. */
data class SecuritySnapshot(
    val capturedAt: Long,
    val apps: Map<String, InstalledAppInfo>,
    val settings: SecuritySettings,
    val formatVersion: Int = SNAPSHOT_VERSION
) {
    companion object {
        /** Sube cuando se añaden campos: evita avisos falsos al migrar. */
        const val SNAPSHOT_VERSION = 4
    }
}

/** Punto del historial de la nota de protección. */
data class ScorePoint(
    val timestamp: Long,
    val score: Int
)

enum class Severity { CRITICAL, HIGH, MEDIUM, INFO }

/** Motivo concreto por el que una app suma riesgo. */
data class Finding(
    val code: String,
    val title: String,
    val detail: String,
    val weight: Int
)

data class AppAssessment(
    val app: InstalledAppInfo,
    val findings: List<Finding>
) {
    val score: Int
        get() = findings.sumOf { it.weight }.coerceAtMost(100)

    val severity: Severity
        get() = when {
            score >= 60 -> Severity.CRITICAL
            score >= 35 -> Severity.HIGH
            score >= 20 -> Severity.MEDIUM
            else -> Severity.INFO
        }
}

/** Aviso generado al comparar dos fotos del teléfono. */
data class Alert(
    val id: String,
    val timestamp: Long,
    val severity: Severity,
    val title: String,
    val detail: String,
    val packageName: String? = null
)

/** true si dos fotos tienen los mismos datos, aunque cambie la hora. */
fun SecuritySnapshot.sameContent(other: SecuritySnapshot?): Boolean =
    other != null && apps == other.apps && settings == other.settings
