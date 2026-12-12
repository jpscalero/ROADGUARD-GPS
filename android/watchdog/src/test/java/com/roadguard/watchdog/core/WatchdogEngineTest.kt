package com.roadguard.watchdog.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchdogEngineTest {

    private val cleanSettings = SecuritySettings(
        accessibilityServices = emptySet(),
        notificationListeners = emptySet(),
        deviceAdmins = emptySet(),
        installerApps = emptySet(),
        adbEnabled = false,
        devOptionsEnabled = false
    )

    private fun app(
        pkg: String,
        permissions: Set<String> = emptySet(),
        granted: Set<String> = emptySet(),
        installer: String? = "com.android.vending",
        system: Boolean = false,
        versionCode: Long = 1L,
        signature: String? = "firma123",
        hasLauncher: Boolean = true,
        enabled: Boolean = true,
        label: String = pkg,
        targetSdk: Int = 35
    ) = InstalledAppInfo(
        packageName = pkg,
        label = label,
        versionCode = versionCode,
        versionName = "1.0",
        firstInstallTime = 0L,
        lastUpdateTime = 0L,
        installerPackage = installer,
        isSystem = system,
        targetSdk = targetSdk,
        permissions = permissions,
        grantedPermissions = granted,
        signature = signature,
        hasLauncher = hasLauncher,
        enabled = enabled
    )

    private fun snapshot(
        apps: List<InstalledAppInfo>,
        settings: SecuritySettings = cleanSettings
    ) = SecuritySnapshot(
        capturedAt = 1_000L,
        apps = apps.associateBy { it.packageName },
        settings = settings
    )

    @Test
    fun `una app de la tienda sin permisos no suma riesgo`() {
        val assessment = AppRiskAnalyzer.assess(app("com.example.ok"), cleanSettings)
        assertEquals(0, assessment.score)
        assertEquals(Severity.INFO, assessment.severity)
    }

    @Test
    fun `una app instalada a mano suma riesgo`() {
        val assessment = AppRiskAnalyzer.assess(
            app("com.example.side", installer = null),
            cleanSettings
        )
        assertTrue(assessment.findings.any { it.code == "sideload" })
        assertTrue(assessment.score >= 25)
    }

    @Test
    fun `una version artificial muy alta suma riesgo`() {
        val assessment = AppRiskAnalyzer.assess(
            app("com.example.mod", installer = null, versionCode = 999_999_999L),
            cleanSettings
        )
        assertTrue(assessment.findings.any { it.code == "anomalous_version" })
    }

    @Test
    fun `un versionCode alto normal no se marca como anomalo`() {
        val assessment = AppRiskAnalyzer.assess(
            app("com.example.normal", versionCode = 300_000_000L),
            cleanSettings
        )
        assertTrue(assessment.findings.none { it.code == "anomalous_version" })
    }

    @Test
    fun `una app sin icono en el menu suma riesgo`() {
        val assessment = AppRiskAnalyzer.assess(
            app("com.example.hidden", installer = null, hasLauncher = false),
            cleanSettings
        )
        assertTrue(assessment.findings.any { it.code == "no_launcher" })
    }

    @Test
    fun `una app de la lista conocida es critica`() {
        val assessment = AppRiskAnalyzer.assess(
            app("com.instapro.android", installer = null),
            cleanSettings
        )
        assertTrue(assessment.findings.any { it.code == "known_risky" })
        assertEquals(Severity.CRITICAL, assessment.severity)
    }

    @Test
    fun `instalar una app nueva genera un aviso`() {
        val before = snapshot(emptyList())
        val after = snapshot(listOf(app("com.example.new", installer = null)))

        val alerts = WatchdogEngine.diff(before, after)

        assertEquals(1, alerts.size)
        assertEquals("install:com.example.new", alerts.first().id)
        assertEquals(Severity.HIGH, alerts.first().severity)
    }

    @Test
    fun `una app nueva de la tienda sin riesgo no genera aviso alto`() {
        val before = snapshot(emptyList())
        val after = snapshot(listOf(app("com.example.new")))

        val alerts = WatchdogEngine.diff(before, after)

        assertEquals(Severity.INFO, alerts.first().severity)
    }

    @Test
    fun `activar accesibilidad es critico`() {
        val before = snapshot(emptyList())
        val after = snapshot(
            emptyList(),
            cleanSettings.copy(accessibilityServices = setOf("com.bad/.SpyService"))
        )

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.severity == Severity.CRITICAL })
    }

    @Test
    fun `un permiso nuevo en una actualizacion genera aviso`() {
        val before = snapshot(
            listOf(app("com.example.a", permissions = setOf("android.permission.INTERNET")))
        )
        val after = snapshot(
            listOf(
                app(
                    "com.example.a",
                    permissions = setOf(
                        "android.permission.INTERNET",
                        "android.permission.READ_SMS"
                    ),
                    versionCode = 2L
                )
            )
        )

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id.startsWith("perm:com.example.a") })
    }

    @Test
    fun `una app muy peligrosa baja la puntuacion`() {
        val dangerousPermissions = setOf(
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.BIND_ACCESSIBILITY_SERVICE",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.MANAGE_EXTERNAL_STORAGE"
        )
        val first = app("com.example.risk1", permissions = dangerousPermissions, installer = null)
        val second = app("com.example.risk2", permissions = dangerousPermissions, installer = null)

        val score = WatchdogEngine.securityScore(snapshot(listOf(first, second)))

        assertTrue(score <= 70)
    }

    @Test
    fun `una app que puede instalar APKs genera un aviso`() {
        val before = snapshot(emptyList())
        val after = snapshot(
            emptyList(),
            cleanSettings.copy(installerApps = setOf("com.bad.installer"))
        )

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id == "installer:com.bad.installer" })
    }

    @Test
    fun `sin apps instaladoras no hay orígenes desconocidos`() {
        val snapshot = snapshot(emptyList())

        assertTrue(!snapshot.settings.unknownSourcesEnabled)
    }

    @Test
    fun `la depuracion usb activada resta puntos`() {
        val withoutAdb = WatchdogEngine.securityScore(snapshot(emptyList()))
        val withAdb = WatchdogEngine.securityScore(
            snapshot(emptyList(), cleanSettings.copy(adbEnabled = true))
        )

        assertTrue(withAdb < withoutAdb)
        assertEquals(100, withoutAdb)
    }

    @Test
    fun `cambiar la firma de una app es critico`() {
        val before = snapshot(listOf(app("com.example.a", signature = "firmaVieja")))
        val after = snapshot(listOf(app("com.example.a", signature = "firmaNueva")))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.severity == Severity.CRITICAL && it.id.startsWith("sig:com.example.a") })
    }

    @Test
    fun `una app que pierde el icono genera aviso`() {
        val before = snapshot(listOf(app("com.example.a")))
        val after = snapshot(listOf(app("com.example.a", hasLauncher = false)))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id.startsWith("hidden:com.example.a") })
    }

    @Test
    fun `cambiar el teclado genera aviso`() {
        val before = snapshot(emptyList(), cleanSettings.copy(activeKeyboard = "com.a/.Key"))
        val after = snapshot(emptyList(), cleanSettings.copy(activeKeyboard = "com.bad/.Key"))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id.startsWith("ime:") })
    }

    @Test
    fun `una app de confianza no resta puntos`() {
        val risky = app(
            "com.example.mod",
            installer = null,
            permissions = setOf("android.permission.REQUEST_INSTALL_PACKAGES")
        )
        val snapshot = snapshot(listOf(risky))

        assertEquals(100, WatchdogEngine.securityScore(snapshot, setOf("com.example.mod")))
        assertTrue(WatchdogEngine.securityScore(snapshot) < 100)
    }

    @Test
    fun `conceder la camara genera aviso`() {
        val before = snapshot(listOf(app("com.example.cam")))
        val after = snapshot(
            listOf(app("com.example.cam", granted = setOf("android.permission.CAMERA")))
        )

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id == "grant:com.example.cam:android.permission.CAMERA" })
    }

    @Test
    fun `quitar el bloqueo de pantalla es critico`() {
        val before = snapshot(emptyList(), cleanSettings.copy(screenLockSecure = true))
        val after = snapshot(emptyList(), cleanSettings.copy(screenLockSecure = false))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id == "lock_disabled" && it.severity == Severity.CRITICAL })
        assertTrue(WatchdogEngine.securityScore(after) < WatchdogEngine.securityScore(before))
    }

    @Test
    fun `un parche de seguridad viejo resta puntos`() {
        val fixedNow = 1_800_000_000_000L
        val oldPatch = snapshot(emptyList(), cleanSettings.copy(securityPatch = "2020-01-01"))
        val newPatch = snapshot(emptyList(), cleanSettings.copy(securityPatch = "2026-11-01"))

        assertTrue(
            WatchdogEngine.securityScore(oldPatch, now = fixedNow) <
                WatchdogEngine.securityScore(newPatch, now = fixedNow)
        )
    }

    @Test
    fun `una app que se hace pasar por el sistema suma riesgo`() {
        val assessment = AppRiskAnalyzer.assess(
            app("com.fakeupdater.pro", label = "System Update", installer = null),
            cleanSettings
        )

        assertTrue(assessment.findings.any { it.code == "fake_system" })
    }

    @Test
    fun `un cambio de instalador genera aviso`() {
        val before = snapshot(listOf(app("com.example.a", installer = "com.android.vending")))
        val after = snapshot(listOf(app("com.example.a", installer = "com.brave.browser")))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id.startsWith("installer_changed:com.example.a") })
    }

    @Test
    fun `bajar targetSdk genera aviso`() {
        val before = snapshot(listOf(app("com.example.a", targetSdk = 35)))
        val after = snapshot(listOf(app("com.example.a", targetSdk = 28)))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id.startsWith("downgrade:com.example.a") })
    }

    @Test
    fun `el informe incluye la nota y las apps riesgosas`() {
        val snapshot = snapshot(listOf(app("com.happymod.apk", installer = null)))

        val report = ReportBuilder.build(snapshot, emptySet(), emptyList())

        assertTrue(report.contains("ROADGUARD CENTINELA"))
        assertTrue(report.contains("com.happymod.apk"))
    }

    @Test
    fun `una app con ubicacion falsa resta puntos y avisa`() {
        val before = snapshot(emptyList())
        val after = snapshot(
            emptyList(),
            cleanSettings.copy(mockLocationApps = setOf("com.example.mock"))
        )

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id == "mock:com.example.mock" })
        assertTrue(WatchdogEngine.securityScore(after) < WatchdogEngine.securityScore(before))
    }

    @Test
    fun `el root detectado resta puntos y avisa`() {
        val before = snapshot(emptyList())
        val after = snapshot(emptyList(), cleanSettings.copy(rootDetected = true))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id == "root_detected" && it.severity == Severity.CRITICAL })
        assertTrue(WatchdogEngine.securityScore(after) < WatchdogEngine.securityScore(before))
    }

    @Test
    fun `una app que imita una marca suma riesgo`() {
        val fake = AppRiskAnalyzer.assess(
            app("com.fake.whatsapp", label = "WhatsApp Plus", installer = null),
            cleanSettings
        )
        val official = AppRiskAnalyzer.assess(
            app("com.whatsapp", label = "WhatsApp"),
            cleanSettings
        )

        assertTrue(fake.findings.any { it.code == "fake_brand" })
        assertTrue(official.findings.none { it.code == "fake_brand" })
    }

    @Test
    fun `volver a una version anterior genera aviso`() {
        val before = snapshot(listOf(app("com.example.a", versionCode = 5L)))
        val after = snapshot(listOf(app("com.example.a", versionCode = 4L)))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id.startsWith("version_down:com.example.a") })
    }

    @Test
    fun `una app reactivada genera aviso`() {
        val before = snapshot(listOf(app("com.example.a", enabled = false)))
        val after = snapshot(listOf(app("com.example.a", enabled = true)))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id.startsWith("reactivated:com.example.a") })
    }

    @Test
    fun `apagar la ubicacion del sistema genera aviso`() {
        val before = snapshot(emptyList(), cleanSettings.copy(locationEnabled = true))
        val after = snapshot(emptyList(), cleanSettings.copy(locationEnabled = false))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id == "location_off" })
    }

    @Test
    fun `confiar en una app sube la nota`() {
        val risky = app(
            "com.example.mod",
            installer = null,
            permissions = setOf("android.permission.REQUEST_INSTALL_PACKAGES")
        )
        val snapshot = snapshot(listOf(risky))

        val without = WatchdogEngine.securityScore(snapshot)
        val with = WatchdogEngine.securityScore(snapshot, setOf("com.example.mod"))

        assertTrue(with > without)
        assertEquals(3, WatchdogEngine.trustCredit(snapshot, setOf("com.example.mod")))
    }

    @Test
    fun `la confianza tiene tope de 15 puntos`() {
        val apps = (1..10).map { app("com.example.app$it") }
        val snapshot = snapshot(apps)
        val trusted = apps.map { it.packageName }.toSet()

        assertEquals(15, WatchdogEngine.trustCredit(snapshot, trusted))
    }

    @Test
    fun `el descuento por apps se puede consultar aparte`() {
        val risky = app(
            "com.example.risk",
            installer = null,
            permissions = setOf(
                "android.permission.BIND_ACCESSIBILITY_SERVICE",
                "android.permission.SYSTEM_ALERT_WINDOW"
            )
        )

        assertTrue(WatchdogEngine.appsPenalty(snapshot(listOf(risky))) >= 18)
    }

    @Test
    fun `desactivar la verificacion de apps resta puntos y avisa`() {
        val before = snapshot(emptyList(), cleanSettings.copy(verifierEnabled = true))
        val after = snapshot(emptyList(), cleanSettings.copy(verifierEnabled = false))

        val alerts = WatchdogEngine.diff(before, after)

        assertTrue(alerts.any { it.id == "verifier_off" })
        assertTrue(WatchdogEngine.securityScore(after) < WatchdogEngine.securityScore(before))
    }
}
