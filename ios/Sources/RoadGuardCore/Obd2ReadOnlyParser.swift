import Foundation

/// Parser OBD-II ELM327 estrictamente de SOLO LECTURA para asistencia de velocidad en túneles (RT-09).
///
/// Mitigaciones de seguridad:
/// - Lista blanca estricta de comandos AT y PIDs Mode 01 (`010D`, `010C`, `0105`, `ATRV`, etc.).
/// - Bloquea cualquier comando de escritura, borrado de DTCs (`04`), programación o frames CAN arbitrarios.
/// - Maneja respuestas defectuosas de dongles clones (`NO DATA`, `CAN ERROR`, `?`, timeouts)
///   indicando fallback inmediato a GNSS/Dead Reckoning sin bloquear el bus CAN del vehículo.
public enum Obd2ReadOnlyParser {

    public static let allowedReadOnlyCommands: Set<String> = [
        "ATZ", "ATE0", "ATL0", "ATS0", "ATSP0", "ATH0", "ATRV",
        "0100", "0105", "010C", "010D"
    ]

    public static func isReadOnlyCommandAllowed(_ rawCommand: String) -> Bool {
        let normalized = normalizeToken(rawCommand)
        return allowedReadOnlyCommands.contains(normalized)
    }

    public static func buildReadOnlyCommandPayload(_ rawCommand: String) -> String? {
        let normalized = normalizeToken(rawCommand)
        guard allowedReadOnlyCommands.contains(normalized) else {
            return nil
        }
        return "\(normalized)\r"
    }

    /// Valida antes de transmitir y parsea una respuesta textual ELM327 de un comando autorizado.
    public static func parseResponse(
        rawResponse: String,
        forCommand command: String? = nil
    ) -> Obd2ParseOutcome {
        if let command, !isReadOnlyCommandAllowed(command) {
            return .failure(reason: .WRITE_COMMAND_BLOCKED, shouldFallbackToGnss: true)
        }

        let lines = rawResponse
            .replacingOccurrences(of: "\r", with: "\n")
            .split(separator: "\n")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ">", with: "").trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        guard !lines.isEmpty else {
            return .failure(reason: .MALFORMED_RESPONSE, shouldFallbackToGnss: true)
        }

        for line in lines {
            let upper = line.uppercased()
            if upper.contains("SEARCHING") || upper == "OK" || upper.hasPrefix("ELM327") {
                continue
            }
            if upper.contains("NO DATA") {
                return .failure(reason: .NO_DATA, shouldFallbackToGnss: true)
            }
            if upper.contains("UNABLE TO CONNECT") {
                return .failure(reason: .UNABLE_TO_CONNECT, shouldFallbackToGnss: true)
            }
            if upper.contains("ERROR") || upper == "?" || upper.contains("STOPPED") {
                return .failure(reason: .BUS_OR_CAN_ERROR, shouldFallbackToGnss: true)
            }

            if let voltageOutcome = tryParseVoltageLine(upper) {
                return voltageOutcome
            }

            if let pidOutcome = tryParseMode01HexLine(upper) {
                return pidOutcome
            }
        }

        return .failure(reason: .MALFORMED_RESPONSE, shouldFallbackToGnss: true)
    }

    private static func tryParseVoltageLine(_ upperLine: String) -> Obd2ParseOutcome? {
        guard upperLine.hasSuffix("V") else { return nil }
        let numericPart = upperLine
            .dropLast()
            .trimmingCharacters(in: .whitespaces)
            .replacingOccurrences(of: ",", with: ".")
        guard let volts = Double(numericPart), volts > 0.0, volts < 32.0 else {
            return nil
        }
        return .success(.batteryVoltage(volts))
    }

    private static func tryParseMode01HexLine(_ upperLine: String) -> Obd2ParseOutcome? {
        let hexCompact = upperLine.filter { $0.isHexDigit }
        guard hexCompact.count >= 4, hexCompact.count % 2 == 0 else {
            return nil
        }

        let bytes = stride(from: 0, to: hexCompact.count, by: 2).compactMap { offset -> UInt8? in
            let start = hexCompact.index(hexCompact.startIndex, offsetBy: offset)
            let end = hexCompact.index(start, offsetBy: 2)
            return UInt8(hexCompact[start..<end], radix: 16)
        }

        guard bytes.count >= 3, bytes[0] == 0x41 else {
            return nil
        }

        let pid = bytes[1]
        switch pid {
        case 0x0D:
            // PID 0x0D: Velocidad del vehículo en km/h = A (0..255)
            let speedKmh = Int(bytes[2])
            return .success(.speedKmh(speedKmh))

        case 0x0C:
            // PID 0x0C: RPM motor = ((A * 256) + B) / 4
            guard bytes.count >= 4 else {
                return .failure(reason: .MALFORMED_RESPONSE, shouldFallbackToGnss: true)
            }
            let a = Int(bytes[2])
            let b = Int(bytes[3])
            let rpm = Double(a * 256 + b) / 4.0
            return .success(.engineRpm(rpm))

        case 0x05:
            // PID 0x05: Temperatura refrigerante °C = A - 40
            let tempC = Int(bytes[2]) - 40
            return .success(.coolantTempCelsius(tempC))

        case 0x00:
            guard bytes.count >= 6 else {
                return .failure(reason: .MALFORMED_RESPONSE, shouldFallbackToGnss: true)
            }
            let maskHex = bytes[2...5].map { String(format: "%02X", $0) }.joined()
            return .success(.supportedPidsMask(maskHex))

        default:
            return .failure(reason: .MALFORMED_RESPONSE, shouldFallbackToGnss: true)
        }
    }

    private static func normalizeToken(_ raw: String) -> String {
        raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: " ", with: "")
            .uppercased()
    }
}
