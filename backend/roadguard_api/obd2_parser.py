"""Parser ELM327 OBD-II estrictamente solo-lectura.

Soporta exclusivamente PIDs de lectura de Modo 01:
- `010D`: Velocidad del vehículo (km/h)
- `010C`: Régimen del motor (rpm)
- `0105`: Temperatura del refrigerante (°C)
- `012F`: Nivel de combustible (%)
- `0142`: Tensión del módulo de control (V)

Rechaza tajantemente cualquier comando de escritura, borrado de códigos o actuación.
"""

from __future__ import annotations

import re
from typing import Any

READ_ONLY_PIDS = frozenset({"010D", "010C", "0105", "012F", "0142"})

FORBIDDEN_OBD_PREFIXES = (
    "02",  # Freeze frame / escritura según fabricante
    "04",  # Clear DTCs (escritura/borrado)
    "08",  # Control de actuadores a bordo
    "2E",  # WriteDataByIdentifier (UDS)
    "2F",  # InputOutputControlByIdentifier (UDS)
    "31",  # RoutineControl (UDS)
    "3B",  # WriteDataByLocalIdentifier
    "ATSH",
    "ATSET",
    "ATSP",
    "ATZ",
)

HEX_BYTE_RE = re.compile(r"^[0-9A-F]{2}$")


class ReadOnlyObdViolationError(ValueError):
    """Error lanzado ante cualquier intento de comando OBD-II de escritura o control."""

    def __init__(self, message: str) -> None:
        super().__init__(message)
        self.error_code = "OBD_READ_ONLY_VIOLATION"


def validate_obd_command(command: str) -> str:
    """Valida que un comando OBD-II pertenezca a la lista blanca de lectura permitida."""
    normalized = re.sub(r"\s+", "", (command or "").upper())
    if not normalized:
        raise ValueError("Comando OBD-II vacío.")

    if any(normalized.startswith(pref) for pref in FORBIDDEN_OBD_PREFIXES):
        raise ReadOnlyObdViolationError(
            f"Comando '{normalized}' rechazado: el módulo OBD-II es estrictamente de solo lectura."
        )

    if normalized not in READ_ONLY_PIDS:
        raise ReadOnlyObdViolationError(
            f"PID '{normalized}' fuera de la lista blanca solo-lectura ({sorted(READ_ONLY_PIDS)})."
        )
    return normalized


def parse_elm327_response(raw_frame: str, *, command: str | None = None) -> dict[str, Any]:
    """Decodifica una trama de respuesta ELM327 de Modo 01 (respuesta `41 <PID> <BYTES>`)."""
    if command is not None:
        validate_obd_command(command)

    cleaned = (raw_frame or "").replace(">", " ").strip().upper()
    tokens = [tok for tok in re.split(r"[\s:]+", cleaned) if tok]
    if not tokens:
        raise ValueError("Trama ELM327 vacía.")

    # Si el usuario envió un comando completo de escritura en lugar de respuesta
    joined = "".join(tokens)
    if any(joined.startswith(pref) for pref in FORBIDDEN_OBD_PREFIXES):
        raise ReadOnlyObdViolationError(
            f"Trama '{joined}' rechazada: prohibido enviar comandos de escritura o control al vehículo."
        )

    # Si llegan tokens compactos tipo "410D5A", trocear de 2 en 2
    if len(tokens) == 1 and len(tokens[0]) >= 6 and len(tokens[0]) % 2 == 0:
        tokens = [tokens[0][i : i + 2] for i in range(0, len(tokens[0]), 2)]

    if len(tokens) < 3 or not all(HEX_BYTE_RE.match(t) for t in tokens):
        raise ValueError(f"Formato ELM327 inválido: '{raw_frame}'.")

    mode_resp = tokens[0]
    if mode_resp != "41":
        raise ReadOnlyObdViolationError(
            f"Modo de respuesta '{mode_resp}' no permitido; solo se aceptan respuestas de lectura Modo 01 ('41')."
        )

    pid = f"01{tokens[1]}"
    if pid not in READ_ONLY_PIDS:
        raise ReadOnlyObdViolationError(
            f"PID '{pid}' no soportado en modo solo-lectura ({sorted(READ_ONLY_PIDS)})."
        )

    data_bytes = [int(b, 16) for b in tokens[2:]]
    if pid == "010D":
        val = data_bytes[0]
        return {"pid": pid, "metric": "vehicle_speed_kmh", "value": val, "unit": "km/h", "read_only": True}

    if pid == "010C":
        if len(data_bytes) < 2:
            raise ValueError("PID 010C requiere 2 bytes de datos (A y B).")
        rpm = round(((data_bytes[0] * 256) + data_bytes[1]) / 4.0, 1)
        return {"pid": pid, "metric": "engine_rpm", "value": rpm, "unit": "rpm", "read_only": True}

    if pid == "0105":
        temp_c = data_bytes[0] - 40
        return {"pid": pid, "metric": "coolant_temp_c", "value": temp_c, "unit": "C", "read_only": True}

    if pid == "012F":
        fuel_pct = round((data_bytes[0] * 100.0) / 255.0, 2)
        return {"pid": pid, "metric": "fuel_level_pct", "value": fuel_pct, "unit": "%", "read_only": True}

    # PID 0142
    if len(data_bytes) < 2:
        raise ValueError("PID 0142 requiere 2 bytes de datos (A y B).")
    volts = round(((data_bytes[0] * 256) + data_bytes[1]) / 1000.0, 3)
    return {"pid": pid, "metric": "control_module_voltage_v", "value": volts, "unit": "V", "read_only": True}
