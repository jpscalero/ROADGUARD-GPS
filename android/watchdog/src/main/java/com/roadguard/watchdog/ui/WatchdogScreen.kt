package com.roadguard.watchdog.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.roadguard.watchdog.core.Alert
import com.roadguard.watchdog.core.AppAssessment
import com.roadguard.watchdog.core.PermissionLabels
import com.roadguard.watchdog.core.ScorePoint
import com.roadguard.watchdog.core.SecuritySettings
import com.roadguard.watchdog.core.SecuritySnapshot
import com.roadguard.watchdog.core.Severity
import com.roadguard.watchdog.core.WatchdogEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Good = Color(0xFF37E27A)
private val Warning = Color(0xFFFFB74D)
private val Bad = Color(0xFFFF5252)
private val Neutral = Color(0xFF81C784)

private const val STALE_MS = 15 * 60 * 1000L

@Composable
fun WatchdogScreen(vm: WatchdogViewModel = viewModel()) {
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val trusted by vm.trusted.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val running by vm.running.collectAsStateWithLifecycle()
    val serviceError by vm.serviceError.collectAsStateWithLifecycle()
    val intervalMinutes by vm.intervalMinutes.collectAsStateWithLifecycle()
    val alertsSeenAt by vm.alertsSeenAt.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showClearDialog by remember { mutableStateOf(false) }

    LaunchedEffect(tab) {
        if (tab == 2) vm.markAlertsSeen()
    }

    val unread = alerts.count {
        it.timestamp > alertsSeenAt && it.severity != Severity.INFO
    }
    val score = snapshot?.let { WatchdogEngine.securityScore(it, trusted) }
    val riskyApps = snapshot?.let {
        WatchdogEngine.evaluate(it)
            .count { assessment ->
                !assessment.app.isSystem &&
                    assessment.score > 0 &&
                    assessment.app.packageName !in trusted
            }
    } ?: 0
    val trustedCount = snapshot?.let { current -> trusted.count { it in current.apps } } ?: 0

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Centinela",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (running) {
                            "Vigilancia activa · sin internet"
                        } else {
                            "Vigilancia detenida · sin internet"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (running) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            Warning
                        }
                    )
                }
                if (score != null) {
                    ScoreChip(score)
                }
            }

            TabRow(
                selectedTabIndex = tab,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Estado") })
                Tab(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    text = { Text(if (riskyApps > 0) "Apps ($riskyApps)" else "Apps") }
                )
                Tab(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    text = { Text(if (unread > 0) "Avisos ($unread)" else "Avisos") }
                )
            }

            when (tab) {
                0 -> StatusTab(
                    snapshot = snapshot,
                    trusted = trusted,
                    trustedCount = trustedCount,
                    history = history,
                    scanning = scanning,
                    running = running,
                    serviceError = serviceError,
                    intervalMinutes = intervalMinutes,
                    onInterval = vm::setInterval,
                    onScan = vm::refresh,
                    onStart = vm::startGuard,
                    onStop = vm::stopGuard,
                    onTestNotification = vm::testNotification,
                    onShareReport = {
                        shareReport(context, vm.buildReport())
                    },
                    onCopyReport = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as? ClipboardManager
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("Informe Centinela", vm.buildReport())
                        )
                        Toast.makeText(context, "Informe copiado", Toast.LENGTH_SHORT).show()
                    }
                )
                1 -> AppsTab(
                    snapshot = snapshot,
                    trusted = trusted,
                    alerts = alerts,
                    scanning = scanning,
                    onScan = vm::refresh,
                    onTrust = vm::toggleTrust
                )
                else -> AlertsTab(alerts = alerts, onClear = { showClearDialog = true })
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Borrar avisos") },
            text = {
                Text("Se borrarán todos los avisos guardados. La vigilancia sigue activa.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.clearAlerts()
                        showClearDialog = false
                    }
                ) {
                    Text("Borrar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun ScoreChip(score: Int) {
    val color = scoreColor(score)
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = "$score/100",
            color = color,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun StatusTab(
    snapshot: SecuritySnapshot?,
    trusted: Set<String>,
    trustedCount: Int,
    history: List<ScorePoint>,
    scanning: Boolean,
    running: Boolean,
    serviceError: String?,
    intervalMinutes: Int,
    onInterval: (Int) -> Unit,
    onScan: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onTestNotification: () -> Unit,
    onShareReport: () -> Unit,
    onCopyReport: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { ControlCard(running, serviceError, intervalMinutes, onInterval, onStart, onStop) }

        if (snapshot == null) {
            item {
                Text(
                    text = "Analizando el teléfono…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val score = WatchdogEngine.securityScore(snapshot, trusted)
            val assessments = WatchdogEngine.evaluate(snapshot)
                .filter { !it.app.isSystem && it.app.packageName !in trusted }
            val risky = assessments.count { it.score > 0 }
            val critical = assessments.count { it.score >= 60 }
            val high = assessments.count { it.score in 35..59 }
            val appsPenalty = WatchdogEngine.appsPenalty(snapshot, trusted).coerceAtMost(50)
            val settingsPenalty = WatchdogEngine.settingsPenalty(snapshot.settings).coerceAtMost(20)
            val trustCredit = WatchdogEngine.trustCredit(snapshot, trusted)

            item {
                ScoreCard(
                    score = score,
                    risky = risky,
                    critical = critical,
                    high = high,
                    trustedCount = trustedCount,
                    appsPenalty = appsPenalty,
                    settingsPenalty = settingsPenalty,
                    trustCredit = trustCredit,
                    history = history
                )
            }
            item { HealthCard(snapshot, running, onScan, onTestNotification) }
            item { SystemCard(snapshot.settings) }
            item { SettingsCard(snapshot.settings, snapshot.capturedAt) }
            item {
                Button(
                    onClick = onScan,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !scanning
                ) {
                    Text(if (scanning) "Analizando…" else "Analizar ahora")
                }
            }
            item {
                OutlinedButton(
                    onClick = onCopyReport,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Copiar informe")
                }
            }
            item {
                OutlinedButton(
                    onClick = onShareReport,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Compartir informe")
                }
            }
            item {
                Text(
                    text = "Esta app no tiene permiso de internet. Ningún dato sale del teléfono.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ControlCard(
    running: Boolean,
    error: String?,
    intervalMinutes: Int,
    onInterval: (Int) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(if (running) Good else Warning, CircleShape)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (running) "Vigilancia activa" else "Vigilancia detenida",
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onStart,
                    enabled = !running,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Iniciar")
                }
                OutlinedButton(
                    onClick = onStop,
                    enabled = running,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Detener")
                }
            }

            Text(
                text = "Revisar cada",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 5, 15).forEach { minutes ->
                    FilterChip(
                        selected = intervalMinutes == minutes,
                        onClick = { onInterval(minutes) },
                        label = { Text("$minutes min") }
                    )
                }
            }

            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun ScoreCard(
    score: Int,
    risky: Int,
    critical: Int,
    high: Int,
    trustedCount: Int,
    appsPenalty: Int,
    settingsPenalty: Int,
    trustCredit: Int,
    history: List<ScorePoint>
) {
    val color = scoreColor(score)
    val previous = history.dropLast(1).lastOrNull()?.score
    val delta = previous?.let { score - it }
    val values = history.takeLast(24).map { it.score }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "$score",
                    fontSize = 60.sp,
                    fontWeight = FontWeight.Bold,
                    color = color
                )
                Text(
                    text = "/100",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
            Text(
                text = scoreLabel(score),
                fontWeight = FontWeight.SemiBold,
                color = color
            )

            if (delta != null && delta != 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (delta > 0) {
                        "▲ +$delta desde la revisión anterior"
                    } else {
                        "▼ $delta desde la revisión anterior"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (delta > 0) Good else Bad
                )
            }

            if (values.size >= 2) {
                Spacer(Modifier.height(10.dp))
                Sparkline(
                    values = values,
                    color = color,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                )
            }

            Spacer(Modifier.height(8.dp))
            if (risky > 0) {
                Text(
                    text = "$risky app(s) con riesgo · $critical graves · $high altas",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (trustedCount > 0) {
                Text(
                    text = "$trustedCount app(s) de confianza no restan nota",
                    style = MaterialTheme.typography.bodySmall,
                    color = Neutral
                )
            }
            Text(
                text = "Descuento: apps −$appsPenalty · ajustes −$settingsPenalty" +
                    if (trustCredit > 0) " · confianza +$trustCredit" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Revisado ${relativeTime(history.lastOrNull()?.timestamp ?: 0L)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Sparkline(values: List<Int>, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (values.size < 2 || size.width <= 0f || size.height <= 0f) return@Canvas
        val step = size.width / (values.size - 1)
        var previous: Offset? = null
        values.forEachIndexed { index, value ->
            val x = index * step
            val y = size.height - (value.coerceIn(0, 100) / 100f) * size.height
            val point = Offset(x, y)
            previous?.let { start ->
                drawLine(
                    color = color.copy(alpha = 0.7f),
                    start = start,
                    end = point,
                    strokeWidth = 3f
                )
            }
            previous = point
        }
        previous?.let { last -> drawCircle(color = color, radius = 4f, center = last) }
    }
}

@Composable
private fun HealthCard(
    snapshot: SecuritySnapshot,
    running: Boolean,
    onScan: () -> Unit,
    onTestNotification: () -> Unit
) {
    val context = LocalContext.current
    val notificationsOn = remember(snapshot.capturedAt) {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val batteryFree = remember(snapshot.capturedAt) {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        power?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val lastScan = snapshot.capturedAt
    val stale = running && System.currentTimeMillis() - lastScan > STALE_MS

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Salud del vigilante", fontWeight = FontWeight.SemiBold)

            HealthRow(
                ok = notificationsOn,
                name = "Notificaciones",
                value = if (notificationsOn) {
                    "Puede avisarte"
                } else {
                    "Bloqueadas: no verás avisos"
                },
                actionLabel = if (notificationsOn) null else "Abrir",
                action = { openNotificationSettings(context) }
            )
            HealthRow(
                ok = batteryFree,
                name = "Batería",
                value = if (batteryFree) {
                    "Sin restricción"
                } else {
                    "MIUI puede dormir Centinela"
                },
                actionLabel = if (batteryFree) null else "Abrir",
                action = { openBatterySettings(context) }
            )
            HealthRow(
                ok = !stale,
                name = "Última revisión",
                value = relativeTime(lastScan),
                actionLabel = if (stale) "Revisar" else null,
                action = onScan
            )

            TextButton(onClick = onTestNotification) {
                Text("Probar aviso", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SystemCard(settings: SecuritySettings) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Sistema y GPS", fontWeight = FontWeight.SemiBold)

            SettingRow(
                name = "Ubicación",
                value = if (settings.locationEnabled) "Activada" else "Desactivada",
                ok = settings.locationEnabled
            )
            SettingRow(
                name = "GPS",
                value = if (settings.gpsEnabled) "Activado" else "Desactivado",
                ok = settings.gpsEnabled
            )
            SettingRow(
                name = "Escaneo Wi-Fi",
                value = if (settings.wifiScanAlways) "Activado" else "Desactivado",
                ok = settings.wifiScanAlways
            )
            SettingRow(
                name = "Escaneo Bluetooth",
                value = if (settings.bleScanAlways) "Activado" else "Desactivado",
                ok = settings.bleScanAlways
            )
            SettingRow(
                name = "Ubicación falsa",
                value = if (settings.mockLocationApps.isEmpty()) "Ninguna" else "${settings.mockLocationApps.size} app(s)",
                ok = settings.mockLocationApps.isEmpty()
            )
            SettingRow(
                name = "Modo avión",
                value = if (settings.airplaneMode) "Activado" else "Desactivado",
                ok = !settings.airplaneMode
            )
            SettingRow(
                name = "Ahorro de batería",
                value = if (settings.powerSaveMode) "Activado" else "Desactivado",
                ok = !settings.powerSaveMode
            )
        }
    }
}

@Composable
private fun HealthRow(
    ok: Boolean,
    name: String,
    value: String,
    actionLabel: String?,
    action: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(if (ok) Good else Warning, CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else Warning
            )
        }
        if (actionLabel != null) {
            TextButton(onClick = action) {
                Text(actionLabel, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SettingsCard(settings: SecuritySettings, capturedAt: Long) {
    val patchAge = WatchdogEngine.patchAgeDays(settings.securityPatch)
    val patchOk = patchAge == null || patchAge <= 365

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Protecciones", fontWeight = FontWeight.SemiBold)

            SettingRow(
                name = "Accesibilidad",
                value = describeSet(settings.accessibilityServices),
                ok = settings.accessibilityServices.isEmpty()
            )
            SettingRow(
                name = "Lectores de notificaciones",
                value = describeSet(settings.notificationListeners),
                ok = settings.notificationListeners.isEmpty()
            )
            SettingRow(
                name = "Administradores",
                value = if (settings.deviceAdmins.isEmpty()) "Ninguno" else "${settings.deviceAdmins.size}",
                ok = settings.deviceAdmins.isEmpty()
            )
            SettingRow(
                name = "Apps que instalan APKs",
                value = if (settings.installerApps.isEmpty()) "Ninguna" else "${settings.installerApps.size} app(s)",
                ok = settings.installerApps.isEmpty()
            )
            SettingRow(
                name = "Teclado activo",
                value = shortComponent(settings.activeKeyboard),
                ok = null
            )
            SettingRow(
                name = "Pantalla de inicio",
                value = settings.launcherPackage ?: "—",
                ok = null
            )
            SettingRow(
                name = "Verificación de apps",
                value = if (settings.verifierEnabled) "Activada" else "Desactivada",
                ok = settings.verifierEnabled
            )
            SettingRow(
                name = "Depuración USB",
                value = if (settings.adbEnabled) "Activada" else "Desactivada",
                ok = !settings.adbEnabled
            )
            SettingRow(
                name = "ADB por Wi-Fi",
                value = if (settings.adbWifiEnabled) "Activado" else "Desactivado",
                ok = !settings.adbWifiEnabled
            )
            SettingRow(
                name = "Root",
                value = if (settings.rootDetected) "Detectado" else "No detectado",
                ok = !settings.rootDetected
            )
            SettingRow(
                name = "ROM de pruebas",
                value = if (settings.testKeys) "Sí" else "No",
                ok = !settings.testKeys
            )
            SettingRow(
                name = "Opciones de desarrollo",
                value = if (settings.devOptionsEnabled) "Activadas" else "Desactivadas",
                ok = !settings.devOptionsEnabled
            )
            SettingRow(
                name = "Bloqueo de pantalla",
                value = if (settings.screenLockSecure) "Activado" else "SIN BLOQUEO",
                ok = settings.screenLockSecure
            )
            SettingRow(
                name = "Parche de seguridad",
                value = describePatch(settings.securityPatch, patchAge),
                ok = patchOk
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.surface)
            Text(
                text = "Última revisión: ${relativeTime(capturedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingRow(name: String, value: String, ok: Boolean?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(
                    when (ok) {
                        true -> Good
                        false -> Warning
                        null -> Neutral
                    },
                    CircleShape
                )
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = if (ok == false) Warning else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AppsTab(
    snapshot: SecuritySnapshot?,
    trusted: Set<String>,
    alerts: List<Alert>,
    scanning: Boolean,
    onScan: () -> Unit,
    onTrust: (String) -> Unit
) {
    if (snapshot == null) {
        EmptyState("Analizando el teléfono…")
        return
    }

    val assessments = remember(snapshot, trusted) { WatchdogEngine.evaluate(snapshot) }
    var query by rememberSaveable { mutableStateOf("") }
    var onlyRisky by rememberSaveable { mutableStateOf(true) }
    var onlyNew by rememberSaveable { mutableStateOf(false) }
    val cleanQuery = query.trim()
    val weekAgo = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000

    val filtered = assessments.filter { assessment ->
        val matchesQuery = cleanQuery.isBlank() ||
            assessment.app.label.contains(cleanQuery, ignoreCase = true) ||
            assessment.app.packageName.contains(cleanQuery, ignoreCase = true)
        matchesQuery
    }

    val shown = filtered.filter { assessment ->
        when {
            onlyNew -> assessment.app.firstInstallTime >= weekAgo
            onlyRisky -> assessment.score > 0 || assessment.app.packageName in trusted
            else -> true
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Buscar app o paquete") },
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null)
                }
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = onlyRisky && !onlyNew,
                    onClick = {
                        onlyRisky = true
                        onlyNew = false
                    },
                    label = { Text("Con riesgo") }
                )
                FilterChip(
                    selected = !onlyRisky && !onlyNew,
                    onClick = {
                        onlyRisky = false
                        onlyNew = false
                    },
                    label = { Text("Todas") }
                )
                FilterChip(
                    selected = onlyNew,
                    onClick = { onlyNew = true },
                    label = { Text("Nuevas") }
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onScan, enabled = !scanning) {
                    Text(if (scanning) "Analizando…" else "Revisar")
                }
            }
        }

        if (shown.isEmpty()) {
            EmptyState(
                when {
                    onlyNew -> "Sin apps nuevas esta semana."
                    onlyRisky -> "Ninguna app con permisos de riesgo."
                    else -> "Sin resultados."
                }
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(shown, key = { it.app.packageName }) { assessment ->
                    AppCard(
                        assessment = assessment,
                        trusted = assessment.app.packageName in trusted,
                        alertCount = alerts.count { it.packageName == assessment.app.packageName },
                        onTrust = onTrust
                    )
                }
            }
        }
    }
}

@Composable
private fun AppCard(
    assessment: AppAssessment,
    trusted: Boolean,
    alertCount: Int,
    onTrust: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val color = if (trusted) Neutral else severityColor(assessment.severity)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = assessment.app.label,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = assessment.app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (alertCount > 0) {
                    Tag("$alertCount aviso(s)", Warning)
                    Spacer(Modifier.width(6.dp))
                }
                if (trusted) {
                    Tag("Confianza")
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = if (trusted) "—" else "${assessment.score}",
                    color = color,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }

            if (assessment.findings.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                val findings = if (expanded) assessment.findings.take(4) else assessment.findings.take(2)
                findings.forEach { finding ->
                    Text(
                        text = "· ${finding.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = color
                    )
                    if (expanded) {
                        Text(
                            text = finding.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 10.dp, bottom = 4.dp)
                        )
                    }
                }
                if (!expanded && assessment.findings.size > 2) {
                    Text(
                        text = "+${assessment.findings.size - 2} motivo(s) más",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!assessment.app.enabled) {
                Spacer(Modifier.height(6.dp))
                Tag("Desactivada")
            }

            if (expanded) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.surface)
                Spacer(Modifier.height(8.dp))
                MetaLine(
                    "Versión",
                    assessment.app.versionName.ifBlank { assessment.app.versionCode.toString() }
                )
                MetaLine("Origen", describeInstaller(assessment.app.installerPackage))
                MetaLine("Instalada", formatDate(assessment.app.firstInstallTime))
                MetaLine("Firma", assessment.app.signature?.take(16) ?: "No disponible")
                MetaLine("Android", "API ${assessment.app.targetSdk}")
                val granted = PermissionLabels.grantedNames(assessment.app)
                if (granted.isNotEmpty()) {
                    MetaLine("Concedidos", granted.joinToString(", "))
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { openAppSettings(context, assessment.app.packageName) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Ajustes")
                    }
                    if (!assessment.app.isSystem) {
                        Button(
                            onClick = { onTrust(assessment.app.packageName) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (trusted) "Quitar" else "Confiar")
                        }
                    }
                }
                if (!assessment.app.isSystem) {
                    TextButton(
                        onClick = { uninstallApp(context, assessment.app.packageName) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Desinstalar app", color = Bad, fontSize = 12.sp)
                    }
                }
            } else {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Toca para ver el detalle",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AlertsTab(alerts: List<Alert>, onClear: () -> Unit) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val cleanQuery = query.trim()
    val shown = alerts.filter { alert ->
        val matchesFilter = when (filter) {
            1 -> alert.severity == Severity.CRITICAL
            2 -> alert.severity == Severity.HIGH
            else -> true
        }
        val matchesQuery = cleanQuery.isBlank() ||
            alert.title.contains(cleanQuery, ignoreCase = true) ||
            alert.detail.contains(cleanQuery, ignoreCase = true)
        matchesFilter && matchesQuery
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val critical = alerts.count { it.severity == Severity.CRITICAL }
            val high = alerts.count { it.severity == Severity.HIGH }
            Text(
                text = "${shown.size} de ${alerts.size} · $critical críticos · $high altos",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (alerts.isNotEmpty()) {
                TextButton(onClick = onClear) {
                    Text("Borrar todo")
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            singleLine = true,
            placeholder = { Text("Buscar aviso") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) }
        )

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = filter == 0,
                onClick = { filter = 0 },
                label = { Text("Todos") }
            )
            FilterChip(
                selected = filter == 1,
                onClick = { filter = 1 },
                label = { Text("Críticos") }
            )
            FilterChip(
                selected = filter == 2,
                onClick = { filter = 2 },
                label = { Text("Altos") }
            )
        }

        Spacer(Modifier.height(6.dp))

        if (shown.isEmpty()) {
            EmptyState("Sin avisos en este filtro.")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(shown, key = { it.id }) { AlertCard(it) }
            }
        }
    }
}

@Composable
private fun AlertCard(alert: Alert) {
    val color = severityColor(alert.severity)
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(color)
            )
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = severityLabel(alert.severity),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = color
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = relativeTime(alert.timestamp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(alert.title, fontWeight = FontWeight.SemiBold)
                Text(
                    text = alert.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (alert.packageName != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { openAppSettings(context, alert.packageName) }
                        ) {
                            Text("Abrir app", fontSize = 12.sp)
                        }
                        TextButton(
                            onClick = { uninstallApp(context, alert.packageName) }
                        ) {
                            Text("Desinstalar", fontSize = 12.sp, color = Bad)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color = Neutral) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@Composable
private fun MetaLine(name: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun EmptyState(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun openNotificationSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        // Sin pantalla de ajustes disponible
    }
}

private fun openBatterySettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        // Sin pantalla de ajustes disponible
    }
}

private fun shareReport(context: Context, text: String) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Informe Centinela")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(
            Intent.createChooser(intent, "Compartir informe")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        // Sin apps para compartir
    }
}

private fun uninstallApp(context: Context, packageName: String) {
    try {
        context.startActivity(
            Intent(
                Intent.ACTION_DELETE,
                Uri.fromParts("package", packageName, null)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        // Sin pantalla de desinstalación disponible
    }
}

private fun openAppSettings(context: Context, packageName: String) {
    try {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        // Sin pantalla de ajustes disponible
    }
}

private fun scoreColor(score: Int): Color = when {
    score >= 75 -> Good
    score >= 45 -> Warning
    else -> Bad
}

private fun scoreLabel(score: Int): String = when {
    score >= 75 -> "Protección alta"
    score >= 45 -> "Protección media"
    else -> "Protección baja"
}

private fun severityColor(severity: Severity): Color = when (severity) {
    Severity.CRITICAL -> Bad
    Severity.HIGH -> Warning
    Severity.MEDIUM -> Color(0xFFFFD54F)
    Severity.INFO -> Neutral
}

private fun severityLabel(severity: Severity): String = when (severity) {
    Severity.CRITICAL -> "CRÍTICO"
    Severity.HIGH -> "ALTO"
    Severity.MEDIUM -> "MEDIO"
    Severity.INFO -> "INFO"
}

private fun describeSet(values: Set<String>): String =
    if (values.isEmpty()) "Ninguno" else "${values.size} activo(s)"

private fun describePatch(patch: String?, ageDays: Long?): String {
    if (patch.isNullOrBlank()) return "Desconocido"
    val months = ageDays?.div(30)
    return if (months == null) patch else "$patch (${months} mes(es))"
}

private fun shortComponent(value: String?): String {
    if (value.isNullOrBlank()) return "—"
    return value.substringAfterLast('/').ifBlank { value }
}

private fun describeInstaller(pkg: String?): String = when {
    pkg == null -> "APK instalado a mano"
    pkg == "com.android.vending" -> "Google Play"
    else -> pkg
}

private fun relativeTime(timestamp: Long): String {
    if (timestamp <= 0L) return "—"
    val delta = System.currentTimeMillis() - timestamp
    return when {
        delta < 60_000L -> "ahora"
        delta < 3_600_000L -> "hace ${delta / 60_000L} min"
        delta < 86_400_000L -> "hace ${delta / 3_600_000L} h"
        delta < 172_800_000L -> "ayer"
        else -> SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date(timestamp))
    }
}

private fun formatDate(timestamp: Long): String =
    if (timestamp <= 0L) "—" else SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(timestamp))
