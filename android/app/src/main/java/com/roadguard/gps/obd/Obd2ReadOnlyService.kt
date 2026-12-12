package com.roadguard.gps.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.roadguard.core.Obd2ReadOnlyParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Servicio de lectura pasiva OBD-II Bluetooth (ELM327 SPP) en modo ESTRICTAMENTE SOLO LECTURA.
 * Valida cada comando saliente mediante Obd2ReadOnlyParser.isAllowedOutboundCommand(),
 * impidiendo físicamente enviar comandos de escritura, borrado de DTC o control de actuadores.
 */
class Obd2ReadOnlyService(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _telemetryFlow = MutableStateFlow(Obd2ReadOnlyParser.Obd2TelemetryState())
    val telemetryFlow: StateFlow<Obd2ReadOnlyParser.Obd2TelemetryState> = _telemetryFlow.asStateFlow()

    private var pollingJob: Job? = null
    private var activeSocket: BluetoothSocket? = null

    fun hasBluetoothPermissions(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun listPairedObdCandidates(): List<Pair<String, String>> {
        if (!hasBluetoothPermissions()) return emptyList()
        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return emptyList()
        val adapter = btManager.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices
                .filter { dev ->
                    val n = dev.name.orEmpty().uppercase()
                    n.contains("OBD") || n.contains("ELM") || n.contains("VGATE") || n.contains("OBDLINK")
                }
                .map { (it.name ?: "Adaptador OBD-II") to it.address }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun startPassivePolling(deviceAddress: String) {
        if (!hasBluetoothPermissions()) return
        stop()

        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
        val adapter = btManager.adapter ?: return
        val device = runCatching { adapter.getRemoteDevice(deviceAddress) }.getOrNull() ?: return

        pollingJob = scope.launch {
            var socket: BluetoothSocket? = null
            try {
                socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                activeSocket = socket
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.BLUETOOTH_SCAN
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    runCatching { adapter.cancelDiscovery() }
                }
                socket.connect()

                _telemetryFlow.update {
                    it.copy(
                        connected = true,
                        deviceName = device.name ?: deviceAddress,
                        readOnlyEnforced = true
                    )
                }

                val input = socket.inputStream
                val output = socket.outputStream

                // Secuencia de inicialización pasiva segura
                for (atCmd in listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")) {
                    sendReadOnlyCommand(output, input, atCmd)
                    delay(120L)
                }

                // Sondeo cíclico exclusivamente de los 5 PIDs de solo lectura
                while (isActive && socket.isConnected) {
                    for (pid in Obd2ReadOnlyParser.READ_ONLY_PIDS) {
                        if (!isActive) break
                        val raw = sendReadOnlyCommand(output, input, pid)
                        if (raw != null) {
                            ingestRawHexFrame(raw)
                        }
                        delay(200L)
                    }
                    delay(500L)
                }
            } catch (_: Exception) {
                _telemetryFlow.update { it.copy(connected = false) }
            } finally {
                runCatching { socket?.close() }
                activeSocket = null
                _telemetryFlow.update { it.copy(connected = false) }
            }
        }
    }

    /**
     * Ingiere una trama hexadecimal ELM327 de solo lectura (útil también para pruebas/demo).
     */
    fun ingestRawHexFrame(rawFrame: String): Obd2ReadOnlyParser.Obd2Reading? {
        val parsed = Obd2ReadOnlyParser.parseHexFrame(rawFrame) ?: return null
        val now = System.currentTimeMillis()
        _telemetryFlow.update { current ->
            when (parsed) {
                is Obd2ReadOnlyParser.Obd2Reading.SpeedKmh ->
                    current.copy(speedKmh = parsed.kmh, lastUpdatedEpochMs = now)
                is Obd2ReadOnlyParser.Obd2Reading.EngineRpm ->
                    current.copy(rpm = parsed.rpm, lastUpdatedEpochMs = now)
                is Obd2ReadOnlyParser.Obd2Reading.CoolantTempCelsius ->
                    current.copy(coolantTempCelsius = parsed.celsius, lastUpdatedEpochMs = now)
                is Obd2ReadOnlyParser.Obd2Reading.FuelLevelPercent ->
                    current.copy(fuelLevelPercent = parsed.percent, lastUpdatedEpochMs = now)
                is Obd2ReadOnlyParser.Obd2Reading.ControlModuleVoltage ->
                    current.copy(batteryVoltage = parsed.volts, lastUpdatedEpochMs = now)
            }
        }
        return parsed
    }

    private fun sendReadOnlyCommand(
        output: OutputStream,
        input: InputStream,
        command: String
    ): String? {
        // Barrera de seguridad: prohibir cualquier comando fuera de la lista blanca de solo lectura
        if (!Obd2ReadOnlyParser.isAllowedOutboundCommand(command)) {
            throw SecurityException("Comando OBD-II rechazado por política de solo lectura: $command")
        }
        output.write((command + "\r").toByteArray(Charsets.US_ASCII))
        output.flush()

        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + READ_TIMEOUT_MS
        val buffer = ByteArray(128)
        while (System.currentTimeMillis() < deadline) {
            if (input.available() > 0) {
                val read = input.read(buffer)
                if (read > 0) {
                    val chunk = String(buffer, 0, read, Charsets.US_ASCII)
                    sb.append(chunk)
                    if (chunk.contains(">")) break
                }
            } else {
                Thread.sleep(25L)
            }
        }
        return sb.toString()
    }

    fun stop() {
        pollingJob?.cancel()
        pollingJob = null
        runCatching { activeSocket?.close() }
        activeSocket = null
        _telemetryFlow.update { it.copy(connected = false) }
    }

    fun shutdown() {
        stop()
        scope.cancel()
    }

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val READ_TIMEOUT_MS = 1200L
    }
}
