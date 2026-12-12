"""Motor de Confianza (Trust Engine — Parte 22.2), Reputación y Anti-Abuso.

Implementa exactamente la fórmula de 7 factores y compuerta de veto V_gate
especificada en `docs/07_evaluacion_fuentes_senalizacion.md`.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any

from .models import ConfidenceBreakdown, SourceCategory, VerificationStatus
from .spatial import angular_diff_degrees, haversine_meters

# Pesos de combinación convexa (suma = 1.00) conforme a Parte 22.2
WEIGHT_SOURCE = 0.28
WEIGHT_AGE = 0.16
WEIGHT_CONFIRMATIONS = 0.16
WEIGHT_MAP = 0.12
WEIGHT_DIRECTION = 0.12
WEIGHT_VALIDITY = 0.08
WEIGHT_HISTORY = 0.08

# Vidas medias (segundos) por defecto
DEFAULT_HALF_LIFE_EPHEMERAL_S = 45 * 60       # 45 min para reportes efímeros
DEFAULT_HALF_LIFE_SRTI_STALE_S = 30 * 60      # 30 min si feed SRTI deja de refrescar
DEFAULT_HALF_LIFE_STATIC_S = 365 * 24 * 3600  # 365 días para señales/radares fijos

MAX_PLAUSIBLE_SPEED_KMH = 220.0
DUPLICATE_RADIUS_M = 120.0
DUPLICATE_BEARING_DIFF_DEG = 45.0
MAX_REPORTS_PER_10MIN = 3


def parse_iso_utc(value: str | datetime | None) -> datetime | None:
    """Convierte cadena ISO-8601 a datetime aware en UTC."""
    if value is None or value == "":
        return None
    if isinstance(value, datetime):
        return value.astimezone(timezone.utc) if value.tzinfo else value.replace(tzinfo=timezone.utc)
    normalized = value.strip()
    if normalized.endswith("Z"):
        normalized = normalized[:-1] + "+00:00"
    dt = datetime.fromisoformat(normalized)
    return dt.astimezone(timezone.utc) if dt.tzinfo else dt.replace(tzinfo=timezone.utc)


def utc_now_iso() -> str:
    """Devuelve timestamp UTC ISO-8601 acabado en Z."""
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def compute_source_factor(
    source_category: SourceCategory,
    user_reputation: float = 0.5,
    visual_frames: int = 3,
) -> float:
    """F_source in [0, 1] según categoría de fuente."""
    if source_category == SourceCategory.OFFICIAL:
        return 0.95
    if source_category == SourceCategory.OPEN_MAP:
        return 0.82
    if source_category == SourceCategory.VISUAL_AI:
        return 0.65 if visual_frames >= 3 else 0.45
    if source_category == SourceCategory.INFERRED:
        return 0.45
    rep = max(0.0, min(1.0, user_reputation))
    return round(0.35 + 0.35 * rep, 4)


def compute_age_factor(age_seconds: float, half_life_seconds: float) -> float:
    """F_age = exp(-ln(2) * dt / T_1/2) acotado a [0, 1]."""
    if age_seconds <= 0.0:
        return 1.0
    if half_life_seconds <= 0.0:
        return 0.0
    val = math.exp(-math.log(2.0) * (age_seconds / half_life_seconds))
    return max(0.0, min(1.0, val))


def compute_confirmation_factor(
    positive_weight: float,
    negative_weight: float,
    alpha: float = 1.0,
    beta: float = 0.6,
) -> float:
    """F_conf = (P + alpha) / (P + N + alpha + beta)."""
    p = max(0.0, positive_weight)
    n = max(0.0, negative_weight)
    denom = p + n + alpha + beta
    if denom <= 0.0:
        return 0.5
    return max(0.0, min(1.0, (p + alpha) / denom))


def compute_map_coherence_factor(
    perpendicular_dist_m: float = 0.0,
    road_class_coherent: bool = True,
) -> float:
    """F_map en [0, 1] por distancia lateral al eje y coherencia funcional de vía."""
    d = max(0.0, perpendicular_dist_m)
    if d <= 12.0:
        geom_score = 1.0
    elif d >= 40.0:
        geom_score = 0.2
    else:
        geom_score = 1.0 - 0.8 * ((d - 12.0) / (40.0 - 12.0))

    if not road_class_coherent:
        geom_score = min(geom_score, 0.30)
    return max(0.0, min(1.0, geom_score))


def compute_direction_factor(
    angular_diff_deg: float | None = 0.0,
    is_bidirectional: bool = False,
) -> float:
    """F_dir en [0, 1] con corte estricto > 60 grados en vías direccionales."""
    if is_bidirectional or angular_diff_deg is None:
        return 1.0
    diff = abs(angular_diff_deg)
    if diff <= 25.0:
        return 1.0
    if diff > 60.0:
        return 0.0
    return max(0.0, min(1.0, 1.0 - (diff - 25.0) / 35.0))


def compute_validity_factor(
    now: datetime | None = None,
    valid_from: str | datetime | None = None,
    valid_to: str | datetime | None = None,
    lifecycle_status: str = "ACTIVE",
    schedule_active: bool = True,
    unverified_schedule: bool = False,
) -> float:
    """F_valid en {0.0, 0.5, 1.0} según vigencia temporal y estado administrativo."""
    if lifecycle_status in ("INACTIVE", "ARCHIVED"):
        return 0.0
    if not schedule_active:
        return 0.0

    current = parse_iso_utc(now) or datetime.now(timezone.utc)
    vf = parse_iso_utc(valid_from)
    vt = parse_iso_utc(valid_to)

    if vf is not None and current < vf:
        return 0.0
    if vt is not None and current > vt:
        return 0.0
    if unverified_schedule:
        return 0.5
    return 1.0


def compute_history_factor(error_count: int = 0, total_count: int = 0) -> float:
    """F_hist = 1 - min(0.80, 0.80 * (E_err + 0.5) / (E_total + 5.0))."""
    err = max(0, error_count)
    tot = max(err, total_count)
    penalty = min(0.80, 0.80 * ((err + 0.5) / (tot + 5.0)))
    return max(0.0, min(1.0, 1.0 - penalty))


def evaluate_trust(
    *,
    source_category: SourceCategory,
    user_reputation: float = 0.5,
    visual_frames: int = 3,
    age_seconds: float = 0.0,
    half_life_seconds: float = DEFAULT_HALF_LIFE_EPHEMERAL_S,
    positive_weight: float = 0.0,
    negative_weight: float = 0.0,
    perpendicular_dist_m: float = 0.0,
    road_class_coherent: bool = True,
    angular_diff_deg: float | None = 0.0,
    is_bidirectional: bool = False,
    now: datetime | None = None,
    valid_from: str | datetime | None = None,
    valid_to: str | datetime | None = None,
    lifecycle_status: str = "ACTIVE",
    schedule_active: bool = True,
    unverified_schedule: bool = False,
    error_count: int = 0,
    total_count: int = 0,
    explicit_status: VerificationStatus | None = None,
) -> tuple[ConfidenceBreakdown, VerificationStatus]:
    """Calcula la puntuación Parte 22.2 y el estado de verificación resultante."""
    f_source = compute_source_factor(source_category, user_reputation=user_reputation, visual_frames=visual_frames)
    f_age = compute_age_factor(age_seconds, half_life_seconds)
    f_conf = compute_confirmation_factor(positive_weight, negative_weight)
    f_map = compute_map_coherence_factor(perpendicular_dist_m, road_class_coherent=road_class_coherent)
    f_dir = compute_direction_factor(angular_diff_deg, is_bidirectional=is_bidirectional)
    f_valid = compute_validity_factor(
        now=now,
        valid_from=valid_from,
        valid_to=valid_to,
        lifecycle_status=lifecycle_status,
        schedule_active=schedule_active,
        unverified_schedule=unverified_schedule,
    )
    f_hist = compute_history_factor(error_count, total_count)

    rejected = explicit_status == VerificationStatus.REJECTED
    veto_gate = 1 if (f_valid > 0.0 and f_dir > 0.0 and not rejected) else 0

    raw_score = (
        WEIGHT_SOURCE * f_source
        + WEIGHT_AGE * f_age
        + WEIGHT_CONFIRMATIONS * f_conf
        + WEIGHT_MAP * f_map
        + WEIGHT_DIRECTION * f_dir
        + WEIGHT_VALIDITY * f_valid
        + WEIGHT_HISTORY * f_hist
    )
    total_score = max(0.0, min(1.0, veto_gate * raw_score))

    if rejected:
        status = VerificationStatus.REJECTED
    elif veto_gate == 0:
        status = VerificationStatus.EXPIRED if f_valid == 0.0 else VerificationStatus.REJECTED
    elif total_score >= 0.800:
        status = VerificationStatus.VERIFIED
    elif total_score >= 0.550:
        status = VerificationStatus.PENDING
    elif total_score >= 0.300:
        status = VerificationStatus.DISPUTED
    else:
        status = VerificationStatus.EXPIRED if negative_weight <= positive_weight else VerificationStatus.REJECTED

    breakdown = ConfidenceBreakdown(
        source=f_source,
        age=f_age,
        confirmations=f_conf,
        map_coherence=f_map,
        direction=f_dir,
        validity=f_valid,
        history=f_hist,
        veto_gate=veto_gate,
        total_score=round(total_score, 3),
    )
    return breakdown, status


def update_user_reputation(
    current_reputation: float,
    *,
    accurate: bool,
    is_duplicate_or_spam: bool = False,
    consistency_streak: int = 0,
    total_verified_events: int = 0,
    total_rejected_events: int = 0,
) -> float:
    """Actualiza la reputación comunitaria por calidad y consistencia, NUNCA por volumen bruto.

    - Los reportes duplicados o en ráfaga (`is_duplicate_or_spam=True`) no aumentan
      jamás la reputación aunque el evento exista, evitando *farming* de volumen.
    - Los errores/falsos positivos penalizan con mayor pendiente que la ganancia unitaria.
    """
    rep = max(0.05, min(0.99, current_reputation))

    if is_duplicate_or_spam:
        if not accurate:
            return round(max(0.05, rep - 0.08), 3)
        # Cero recompensa por volumen repetitivo/duplicado
        return round(rep, 3)

    prior_good = 3.0
    prior_bad = 3.0
    quality_ratio = (total_verified_events + prior_good) / (
        total_verified_events + total_rejected_events + prior_good + prior_bad
    )

    if accurate:
        streak_bonus = min(0.02, max(0, consistency_streak) * 0.004)
        candidate = rep * 0.82 + quality_ratio * 0.18 + 0.025 + streak_bonus
        # Amortiguación cerca del techo para exigir consistencia sostenida
        updated = min(0.98, max(rep, candidate))
    else:
        updated = max(0.05, rep * 0.72 + quality_ratio * 0.10 - 0.09)

    return round(updated, 3)


def expire_stale_incidents(
    incidents: list[dict[str, Any]],
    *,
    now: datetime | None = None,
    ephemeral_ttl_seconds: float = 3 * 3600,
) -> list[str]:
    """Marca automáticamente como EXPIRED las incidencias caducadas por tiempo o confianza < 0.30.

    Modifica los diccionarios in-place si procede y devuelve la lista de IDs caducados.
    """
    current = parse_iso_utc(now) or datetime.now(timezone.utc)
    expired_ids: list[str] = []

    for inc in incidents:
        if inc.get("verification_status") in (VerificationStatus.EXPIRED.value, VerificationStatus.REJECTED.value):
            continue

        valid_to = parse_iso_utc(inc.get("valid_to"))
        updated_at = parse_iso_utc(inc.get("updated_at") or inc.get("valid_from"))
        source_cat = inc.get("source_category", SourceCategory.COMMUNITY.value)

        should_expire = False
        if valid_to is not None and current > valid_to:
            should_expire = True
        elif float(inc.get("confidence_score", 1.0)) < 0.300:
            should_expire = True
        elif source_cat == SourceCategory.COMMUNITY.value and updated_at is not None:
            age_s = (current - updated_at).total_seconds()
            if age_s > ephemeral_ttl_seconds:
                should_expire = True

        if should_expire:
            inc["verification_status"] = VerificationStatus.EXPIRED.value
            inc["lifecycle_status"] = "ARCHIVED"
            expired_ids.append(str(inc["id"]))

    return expired_ids


@dataclass(slots=True)
class SpamCheckResult:
    """Resultado de validación anti-duplicado, anti-spam y plausibilidad cinemática."""

    allowed: bool
    is_duplicate: bool
    reason_code: str | None = None
    detail_es: str | None = None
    duplicate_target_id: str | None = None


def detect_spam_or_duplicate(
    *,
    lat: float,
    lon: float,
    report_category: str,
    bearing_deg: int | None,
    captured_at: datetime,
    existing_active_items: list[dict[str, Any]],
    user_recent_reports: list[dict[str, Any]],
) -> SpamCheckResult:
    """Evalúa plausibilidad cinemática, ráfaga de spam y duplicados espaciales."""
    now_utc = parse_iso_utc(captured_at) or datetime.now(timezone.utc)

    # 1. Validación de plausibilidad cinemática y ráfagas del mismo usuario
    recent_10m_count = 0
    for prev in user_recent_reports:
        prev_dt = parse_iso_utc(prev.get("created_at"))
        if prev_dt is None:
            continue
        dt_s = abs((now_utc - prev_dt).total_seconds())
        dist_m = haversine_meters(lat, lon, float(prev["lat"]), float(prev["lon"]))

        if dt_s <= 600.0:
            recent_10m_count += 1
        # Evita falso positivo si la marca temporal es casi idéntica dentro del margen GPS (~80m)
        if dt_s >= 5.0 and dist_m > 80.0:
            implied_kmh = (dist_m / 1000.0) / (dt_s / 3600.0)
            if implied_kmh > MAX_PLAUSIBLE_SPEED_KMH:
                return SpamCheckResult(
                    allowed=False,
                    is_duplicate=False,
                    reason_code="KINEMATIC_ANOMALY",
                    detail_es=(
                        f"Desplazamiento implausible detectado ({round(implied_kmh)} km/h entre reportes). "
                        "Reporte bloqueado por protección anti-abuso."
                    ),
                )

        if dt_s <= 900.0 and dist_m <= DUPLICATE_RADIUS_M and prev.get("report_category") == report_category:
            return SpamCheckResult(
                allowed=False,
                is_duplicate=True,
                reason_code="USER_DUPLICATE_COOLDOWN",
                detail_es="Ya enviaste un reporte equivalente en esta zona recientemente.",
                duplicate_target_id=str(prev["id"]),
            )

    if recent_10m_count >= MAX_REPORTS_PER_10MIN:
        return SpamCheckResult(
            allowed=False,
            is_duplicate=False,
            reason_code="RATE_SPAM_BURST",
            detail_es="Límite temporal de reportes comunitarios alcanzado. Inténtalo más tarde.",
        )

    # 2. Detección de duplicado activo en misma celda y sentido para fusionar/confirmar
    for item in existing_active_items:
        item_cat = item.get("report_category") or item.get("incident_type")
        if item_cat != report_category:
            continue
        dist_m = haversine_meters(lat, lon, float(item["lat"]), float(item["lon"]))
        if dist_m > DUPLICATE_RADIUS_M:
            continue
        item_bearing = item.get("bearing_deg")
        if bearing_deg is not None and item_bearing is not None:
            if angular_diff_degrees(float(bearing_deg), float(item_bearing)) > DUPLICATE_BEARING_DIFF_DEG:
                continue
        return SpamCheckResult(
            allowed=True,
            is_duplicate=True,
            reason_code="DUPLICATE_MERGED",
            detail_es="Reporte fusionado con elemento activo existente en la misma ubicación y sentido.",
            duplicate_target_id=str(item["id"]),
        )

    return SpamCheckResult(allowed=True, is_duplicate=False)
