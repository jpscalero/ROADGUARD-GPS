package com.roadguard.watchdog.core

/**
 * Puntúa una app con reglas fijas y explicables. No usa internet ni listas opacas:
 * cada punto tiene un motivo que el usuario puede leer.
 */
object AppRiskAnalyzer {

    private const val PLAY_STORE = "com.android.vending"

    private const val P_INSTALL_PACKAGES = "android.permission.REQUEST_INSTALL_PACKAGES"
    private const val P_ACCESSIBILITY = "android.permission.BIND_ACCESSIBILITY_SERVICE"
    private const val P_OVERLAY = "android.permission.SYSTEM_ALERT_WINDOW"
    private const val P_READ_SMS = "android.permission.READ_SMS"
    private const val P_RECEIVE_SMS = "android.permission.RECEIVE_SMS"
    private const val P_READ_CALL_LOG = "android.permission.READ_CALL_LOG"
    private const val P_ALL_FILES = "android.permission.MANAGE_EXTERNAL_STORAGE"
    private const val P_NOTIFICATION_LISTENER = "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
    private const val P_INTERNET = "android.permission.INTERNET"
    private const val P_CAMERA = "android.permission.CAMERA"
    private const val P_RECORD_AUDIO = "android.permission.RECORD_AUDIO"
    private const val P_FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
    private const val P_DEVICE_ADMIN = "android.permission.BIND_DEVICE_ADMIN"

    /** Prefijos de paquetes de fabricantes: no son apps falsas aunque su nombre suene a sistema. */
    private val OFFICIAL_PREFIXES = listOf(
        "com.android.",
        "com.google.",
        "com.miui.",
        "com.mi.",
        "com.xiaomi.",
        "com.sec.",
        "com.samsung.",
        "com.huawei.",
        "com.oppo.",
        "com.vivo.",
        "com.oneplus.",
        "com.transsion.",
        "org.lineageos."
    )

    private val SYSTEM_WORDS = listOf(
        "system",
        "sistema",
        "update",
        "actualización",
        "actualizacion",
        "security",
        "seguridad"
    )

    /** Marcas que se copian con nombres como "WhatsApp Plus" o "Instagram Pro". */
    private val BRANDS = mapOf(
        "whatsapp" to setOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to setOf("com.instagram.android", "com.instagram.lite"),
        "facebook" to setOf("com.facebook.katana", "com.facebook.lite"),
        "telegram" to setOf("org.telegram.messenger", "org.telegram.messenger.web"),
        "youtube" to setOf("com.google.android.youtube"),
        "gmail" to setOf("com.google.android.gm"),
        "chrome" to setOf("com.android.chrome"),
        "tiktok" to setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "spotify" to setOf("com.spotify.music"),
        "paypal" to setOf("com.paypal.android.p2pmobile"),
        "netflix" to setOf("com.netflix.mediaclient")
    )

    private val FAKE_SUFFIXES = setOf(
        "plus", "pro", "update", "premium", "mod", "gold", "blue", "gb", "yo", "fm", "og"
    )

    /**
     * Apps conocidas por hacerse pasar por otras o por saltarse la tienda.
     * Lista corta y revisable: no es un antivirus, es una alarma.
     */
    private val KNOWN_RISKY = mapOf(
        "com.instapro.android" to "InstaPro, copia no oficial de Instagram",
        "com.happymod.apk" to "HappyMod, tienda de apps modificadas",
        "com.gbwhatsapp" to "GB WhatsApp, copia no oficial de WhatsApp",
        "com.gbwhatsapp2" to "GB WhatsApp, copia no oficial de WhatsApp",
        "com.yowhatsapp" to "Yo WhatsApp, copia no oficial de WhatsApp",
        "com.fmwhatsapp" to "FM WhatsApp, copia no oficial de WhatsApp",
        "com.ogwhatsapp" to "OG WhatsApp, copia no oficial de WhatsApp"
    )

    fun assess(app: InstalledAppInfo, settings: SecuritySettings): AppAssessment {
        val findings = mutableListOf<Finding>()
        val perms = app.permissions

        KNOWN_RISKY[app.packageName]?.let { description ->
            findings += Finding(
                "known_risky",
                "App de riesgo conocido",
                "$description. Puede robar la cuenta o mostrar publicidad oculta.",
                50
            )
        }

        fakeBrand(app)?.let { brand ->
            findings += Finding(
                "fake_brand",
                "Se hace pasar por $brand",
                "El nombre imita una app conocida, pero el paquete no es el oficial.",
                30
            )
        }

        if (!app.isSystem && app.installerPackage != null &&
            app.installerPackage in settings.installerApps &&
            app.installerPackage != PLAY_STORE
        ) {
            findings += Finding(
                "installed_by_app",
                "Instalada por otra app",
                "La instaló ${app.installerPackage}, no la tienda.",
                10
            )
        }

        if (looksLikeFakeSystemApp(app)) {
            findings += Finding(
                "fake_system",
                "Se presenta como app del sistema",
                "Su nombre suena a sistema o actualización, pero se instaló a mano.",
                25
            )
        }

        if (!app.isSystem && app.installerPackage != PLAY_STORE) {
            val origin = app.installerPackage ?: "desconocido"
            findings += Finding(
                "sideload",
                "Instalada fuera de Google Play",
                "Origen: $origin. No pasó la revisión de la tienda.",
                25
            )
        }

        if (perms.contains(P_INSTALL_PACKAGES)) {
            findings += Finding(
                "install_packages",
                "Puede instalar otras apps",
                "Con este permiso puede pedirte instalar APKs sin abrir la tienda.",
                20
            )
        }

        if (perms.contains(P_ACCESSIBILITY)) {
            findings += Finding(
                "accessibility",
                "Ofrece servicio de accesibilidad",
                "La accesibilidad permite leer toda la pantalla y pulsar botones por ti.",
                30
            )
        }

        if (perms.contains(P_ACCESSIBILITY) && app.installerPackage != PLAY_STORE && !app.isSystem) {
            findings += Finding(
                "accessibility_sideload",
                "Accesibilidad en app fuera de la tienda",
                "Puede leer la pantalla de la banca y pulsar por ti sin revisión de Google.",
                20
            )
        }

        if (perms.contains(P_ACCESSIBILITY) && perms.contains(P_INTERNET) && !app.isSystem) {
            findings += Finding(
                "accessibility_net",
                "Puede enviar tu pantalla fuera",
                "Combina accesibilidad con internet: lo que lee puede salir del teléfono.",
                10
            )
        }

        if (perms.contains(P_OVERLAY) && perms.contains(P_ACCESSIBILITY)) {
            findings += Finding(
                "overlay_accessibility",
                "Puede tapar la pantalla y leerla",
                "La combinación de ventanas encima y accesibilidad es la usada por troyanos bancarios.",
                30
            )
        }

        if ((perms.contains(P_READ_SMS) || perms.contains(P_RECEIVE_SMS)) &&
            perms.contains(P_INTERNET) && !app.isSystem
        ) {
            findings += Finding(
                "sms_net",
                "Lee SMS y tiene internet",
                "Podría leer códigos de verificación y enviarlos fuera.",
                25
            )
        }

        if (perms.contains(P_ACCESSIBILITY) &&
            (perms.contains(P_READ_SMS) || perms.contains(P_READ_CALL_LOG)) && !app.isSystem
        ) {
            findings += Finding(
                "accessibility_messages",
                "Lee mensajes y controla la pantalla",
                "Puede leer códigos SMS y usarlos en la pantalla que controla.",
                20
            )
        }

        if (perms.contains(P_CAMERA) &&
            perms.contains(P_RECORD_AUDIO) &&
            perms.contains(P_FINE_LOCATION) &&
            perms.contains(P_INTERNET) && !app.isSystem
        ) {
            findings += Finding(
                "sensors_net",
                "Puede verte, oírte y localizarte",
                "Tiene cámara, micrófono, ubicación e internet a la vez.",
                20
            )
        }

        if (perms.contains(P_READ_CALL_LOG) && !app.isSystem) {
            findings += Finding(
                "call_log",
                "Lee el registro de llamadas",
                "Ve a quién llamas y cuándo.",
                15
            )
        }

        if (perms.contains(P_ALL_FILES)) {
            findings += Finding(
                "all_files",
                "Acceso a todos los archivos",
                "Puede leer fotos, descargas y documentos del almacenamiento.",
                15
            )
        }

        if (perms.contains(P_OVERLAY) && !app.isSystem) {
            findings += Finding(
                "overlay",
                "Puede dibujar encima de otras apps",
                "Una ventana encima puede imitar la pantalla de tu banco o de la tienda.",
                10
            )
        }

        if (perms.contains(P_NOTIFICATION_LISTENER)) {
            findings += Finding(
                "notification_listener",
                "Lee tus notificaciones",
                "Ve mensajes y códigos que llegan a la barra de notificaciones.",
                10
            )
        }

        if (perms.contains(P_DEVICE_ADMIN) && !app.isSystem) {
            findings += Finding(
                "device_admin",
                "Puede ser administrador del teléfono",
                "Con este permiso puede bloquear o borrar el dispositivo.",
                15
            )
        }

        // Solo el truco clásico de bloquear actualizaciones. Un versionCode alto es normal
        // en apps de la tienda (Instagram, TikTok y otras pasan de 100 millones).
        if (app.versionCode == 999_999_999L || app.versionCode == Int.MAX_VALUE.toLong()) {
            findings += Finding(
                "anomalous_version",
                "Número de versión anómalo",
                "Usa el máximo de versión para que la tienda no pueda actualizarla.",
                20
            )
        }

        // Sin icono solo es raro si no vino de la tienda: los módulos de Play no muestran icono.
        if (!app.isSystem && app.enabled && !app.hasLauncher && app.installerPackage != PLAY_STORE) {
            findings += Finding(
                "no_launcher",
                "No muestra icono en el menú",
                "Corre en segundo plano sin icono visible. Las apps normales muestran uno.",
                15
            )
        }

        if (!app.isSystem && app.targetSdk in 1..29) {
            findings += Finding(
                "old_target",
                "Sin adaptar a Android moderno",
                "Compila para API ${app.targetSdk}; Android le aplica menos restricciones.",
                10
            )
        }

        if (app.isSystem && settings.accessibilityServices.any { it.startsWith(app.packageName) }) {
            findings += Finding(
                "system_accessibility",
                "Servicio de accesibilidad de sistema activo",
                "Revisa que sea un componente oficial del fabricante.",
                5
            )
        }

        return AppAssessment(app, findings.sortedByDescending { it.weight })
    }

    private fun fakeBrand(app: InstalledAppInfo): String? {
        if (app.isSystem) return null
        val label = app.label.lowercase().trim()
        for ((brand, official) in BRANDS) {
            if (app.packageName in official) continue
            if (label == brand) return brand
            if (!label.startsWith("$brand ")) continue
            val suffix = label.removePrefix("$brand ").trim()
            if (suffix in FAKE_SUFFIXES) return brand
        }
        return null
    }

    private fun looksLikeFakeSystemApp(app: InstalledAppInfo): Boolean {
        if (app.isSystem || app.installerPackage == PLAY_STORE) return false
        val pkg = app.packageName
        if (OFFICIAL_PREFIXES.any { pkg.startsWith(it) }) return false
        if (pkg.contains("google") || pkg.contains("android")) return false
        val label = app.label.lowercase()
        return SYSTEM_WORDS.any { label.contains(it) }
    }
}
