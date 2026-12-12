package com.roadguard.watchdog.core

/** Nombres cortos en español para los permisos que de verdad importan. */
object PermissionLabels {

    /** Permisos peligrosos: si se conceden, la app ya puede usarlos. */
    val SENSITIVE: Map<String, String> = linkedMapOf(
        "android.permission.CAMERA" to "cámara",
        "android.permission.RECORD_AUDIO" to "micrófono",
        "android.permission.ACCESS_FINE_LOCATION" to "ubicación precisa",
        "android.permission.ACCESS_COARSE_LOCATION" to "ubicación aproximada",
        "android.permission.ACCESS_BACKGROUND_LOCATION" to "ubicación en segundo plano",
        "android.permission.READ_SMS" to "leer SMS",
        "android.permission.RECEIVE_SMS" to "recibir SMS",
        "android.permission.SEND_SMS" to "enviar SMS",
        "android.permission.READ_CALL_LOG" to "registro de llamadas",
        "android.permission.CALL_PHONE" to "hacer llamadas",
        "android.permission.READ_CONTACTS" to "contactos",
        "android.permission.READ_PHONE_STATE" to "estado del teléfono",
        "android.permission.MANAGE_EXTERNAL_STORAGE" to "todos los archivos",
        "android.permission.READ_EXTERNAL_STORAGE" to "archivos",
        "android.permission.BODY_SENSORS" to "sensores del cuerpo"
    )

    /** Permisos peligrosos que la app tiene concedidos ahora mismo. */
    fun grantedNames(app: InstalledAppInfo): List<String> =
        SENSITIVE.entries
            .filter { (permission, _) ->
                permission in app.permissions && permission in app.grantedPermissions
            }
            .map { it.value }

    fun nameOf(permission: String): String = SENSITIVE[permission] ?: permission
}
