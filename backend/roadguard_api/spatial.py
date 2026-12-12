"""Utilidades geoespaciales, filtrado direccional/paralelo y evaluación de velocidad.

Implementado con matemática esférica/local en biblioteca estándar Python.
"""

from __future__ import annotations

import math
from typing import Any

from .models import SpeedLimitKind

EARTH_RADIUS_M = 6_371_000.0
ALLOWED_SPEED_MARGINS_KMH: tuple[int, ...] = (0, 3, 5, 10, 15)


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Calcula la distancia geodésica en metros entre dos coordenadas WGS84."""
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlambda = math.radians(lon2 - lon1)

    a = (
        math.sin(dphi / 2.0) ** 2
        + math.cos(phi1) * math.cos(phi2) * (math.sin(dlambda / 2.0) ** 2)
    )
    c = 2.0 * math.atan2(math.sqrt(a), math.sqrt(max(0.0, 1.0 - a)))
    return EARTH_RADIUS_M * c


def initial_bearing_degrees(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Calcula el rumbo inicial en grados [0, 360) desde el punto 1 hacia el punto 2."""
    if math.isclose(lat1, lat2, abs_tol=1e-12) and math.isclose(lon1, lon2, abs_tol=1e-12):
        return 0.0

    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    dlambda = math.radians(lon2 - lon1)

    y = math.sin(dlambda) * math.cos(phi2)
    x = math.cos(phi1) * math.sin(phi2) - math.sin(phi1) * math.cos(phi2) * math.cos(dlambda)
    theta = math.degrees(math.atan2(y, x))
    return (theta + 360.0) % 360.0


def angular_diff_degrees(angle_a: float, angle_b: float) -> float:
    """Diferencia angular mínima [0, 180] entre dos rumbos en grados."""
    diff = abs((angle_a - angle_b + 180.0) % 360.0 - 180.0)
    return diff


def point_to_segment_distance_meters(
    point_lat: float,
    point_lon: float,
    seg_start_lat: float,
    seg_start_lon: float,
    seg_end_lat: float,
    seg_end_lon: float,
) -> float:
    """Distancia perpendicular mínima en metros desde un punto a un segmento [A, B]."""
    ref_lat = (seg_start_lat + seg_end_lat) * 0.5
    meters_per_deg_lat = EARTH_RADIUS_M * math.pi / 180.0
    meters_per_deg_lon = meters_per_deg_lat * max(0.01, math.cos(math.radians(ref_lat)))

    bx = (seg_end_lon - seg_start_lon) * meters_per_deg_lon
    by = (seg_end_lat - seg_start_lat) * meters_per_deg_lat
    px = (point_lon - seg_start_lon) * meters_per_deg_lon
    py = (point_lat - seg_start_lat) * meters_per_deg_lat

    seg_len2 = bx * bx + by * by
    if seg_len2 < 1e-9:
        return haversine_meters(point_lat, point_lon, seg_start_lat, seg_start_lon)

    t = max(0.0, min(1.0, (px * bx + py * by) / seg_len2))
    proj_x = t * bx
    proj_y = t * by
    return math.hypot(px - proj_x, py - proj_y)


def lateral_offset_meters(
    ref_lat: float,
    ref_lon: float,
    ref_bearing_deg: float,
    target_lat: float,
    target_lon: float,
) -> tuple[float, float]:
    """Descompone la posición objetivo respecto al rumbo del vehículo.

    Devuelve `(along_m, lateral_m)`:
    - `along_m`: desplazamiento longitudinal en metros (> 0 delante, < 0 detrás).
    - `lateral_m`: distancia lateral perpendicular en metros (>= 0) al eje de marcha.
    """
    meters_per_deg_lat = EARTH_RADIUS_M * math.pi / 180.0
    meters_per_deg_lon = meters_per_deg_lat * max(0.01, math.cos(math.radians(ref_lat)))

    dx_east = (target_lon - ref_lon) * meters_per_deg_lon
    dy_north = (target_lat - ref_lat) * meters_per_deg_lat

    rad = math.radians(ref_bearing_deg)
    fwd_x = math.sin(rad)
    fwd_y = math.cos(rad)
    right_x = math.cos(rad)
    right_y = -math.sin(rad)

    along_m = dx_east * fwd_x + dy_north * fwd_y
    lateral_m = abs(dx_east * right_x + dy_north * right_y)
    return along_m, lateral_m


def is_in_corridor(
    user_lat: float,
    user_lon: float,
    user_bearing_deg: float | None,
    target_lat: float,
    target_lon: float,
    target_bearing_deg: float | None,
    *,
    radius_m: float = 1500.0,
    max_lateral_m: float | None = 35.0,
    max_bearing_diff_deg: float = 45.0,
    allow_behind: bool = True,
) -> tuple[bool, dict[str, float | None]]:
    """Evalúa si un punto pertenece al corredor de marcha del conductor.

    Filtra sentido contrario (`angular_diff_degrees > max_bearing_diff_deg`) y
    vías paralelas (`lateral_m > max_lateral_m`) cuando existe rumbo válido.
    """
    dist_m = haversine_meters(user_lat, user_lon, target_lat, target_lon)
    if dist_m > radius_m:
        return False, {"distance_m": dist_m, "bearing_diff_deg": None, "lateral_m": None, "along_m": None}

    if user_bearing_deg is None:
        return True, {"distance_m": dist_m, "bearing_diff_deg": None, "lateral_m": None, "along_m": None}

    along_m, lateral_m = lateral_offset_meters(user_lat, user_lon, user_bearing_deg, target_lat, target_lon)
    if not allow_behind and along_m < -25.0:
        return False, {"distance_m": dist_m, "bearing_diff_deg": None, "lateral_m": lateral_m, "along_m": along_m}

    bearing_diff: float | None = None
    if target_bearing_deg is not None:
        bearing_diff = angular_diff_degrees(user_bearing_deg, target_bearing_deg)
        if bearing_diff > max_bearing_diff_deg:
            return False, {
                "distance_m": dist_m,
                "bearing_diff_deg": bearing_diff,
                "lateral_m": lateral_m,
                "along_m": along_m,
            }

    if max_lateral_m is not None and lateral_m > max_lateral_m:
        return False, {
            "distance_m": dist_m,
            "bearing_diff_deg": bearing_diff,
            "lateral_m": lateral_m,
            "along_m": along_m,
        }

    return True, {
        "distance_m": dist_m,
        "bearing_diff_deg": bearing_diff,
        "lateral_m": lateral_m,
        "along_m": along_m,
    }


def filter_points_in_corridor(
    items: list[dict[str, Any]],
    user_lat: float,
    user_lon: float,
    radius_m: float,
    *,
    user_bearing_deg: float | None = None,
    max_lateral_m: float | None = 35.0,
    max_bearing_diff_deg: float = 45.0,
) -> list[dict[str, Any]]:
    """Filtra y ordena una lista de diccionarios con `lat`, `lon` y opcional `bearing_deg`."""
    results: list[dict[str, Any]] = []
    for item in items:
        ok, metrics = is_in_corridor(
            user_lat=user_lat,
            user_lon=user_lon,
            user_bearing_deg=user_bearing_deg,
            target_lat=float(item["lat"]),
            target_lon=float(item["lon"]),
            target_bearing_deg=float(item["bearing_deg"]) if item.get("bearing_deg") is not None else None,
            radius_m=radius_m,
            max_lateral_m=max_lateral_m,
            max_bearing_diff_deg=max_bearing_diff_deg,
        )
        if ok:
            enriched = dict(item)
            enriched["distance_m"] = round(metrics["distance_m"] or 0.0, 2)
            if metrics["bearing_diff_deg"] is not None:
                enriched["bearing_diff_deg"] = round(metrics["bearing_diff_deg"], 1)
            if metrics["lateral_m"] is not None:
                enriched["lateral_m"] = round(metrics["lateral_m"], 2)
            if metrics["along_m"] is not None:
                enriched["along_m"] = round(metrics["along_m"], 2)
            results.append(enriched)

    results.sort(key=lambda x: x["distance_m"])
    return results


def evaluate_speed_limit(
    current_speed_kmh: float,
    limit_kmh: int | None,
    limit_kind: SpeedLimitKind,
    margin_kmh: int = 0,
) -> dict[str, Any]:
    """Evalúa la velocidad actual frente al límite con márgenes permitidos (0, 3, 5, 10, 15).

    Cumple estrictamente la regla RV-01: si `limit_kind == UNKNOWN` o `limit_kmh is None`,
    no inventa ningún límite numérico.
    """
    if margin_kmh not in ALLOWED_SPEED_MARGINS_KMH:
        raise ValueError(f"Margen de velocidad inválido ({margin_kmh}). Permitidos: {ALLOWED_SPEED_MARGINS_KMH}")
    if current_speed_kmh < 0:
        raise ValueError("current_speed_kmh no puede ser negativo.")

    if limit_kind == SpeedLimitKind.UNKNOWN or limit_kmh is None:
        return {
            "status": "UNKNOWN",
            "limit_kmh": None,
            "limit_kind": SpeedLimitKind.UNKNOWN.value,
            "margin_kmh": margin_kmh,
            "effective_threshold_kmh": None,
            "current_speed_kmh": round(current_speed_kmh, 1),
            "excess_kmh": None,
            "is_overspeed": False,
            "message_es": "Límite no disponible en cartografía verificada. Verifica la señal física.",
        }

    effective_threshold = limit_kmh + margin_kmh
    excess_over_limit = round(current_speed_kmh - limit_kmh, 1)
    is_overspeed = current_speed_kmh > effective_threshold
    if is_overspeed:
        status = "OVERSPEED"
        msg = f"Velocidad por encima del umbral ({round(current_speed_kmh)} km/h > {effective_threshold} km/h)."
    elif current_speed_kmh > limit_kmh:
        status = "WITHIN_MARGIN"
        msg = f"Velocidad dentro del margen configurado (+{margin_kmh} km/h sobre {limit_kmh} km/h)."
    else:
        status = "COMPLIANT"
        msg = f"Dentro del límite ({limit_kmh} km/h)."

    return {
        "status": status,
        "limit_kmh": limit_kmh,
        "limit_kind": limit_kind.value,
        "margin_kmh": margin_kmh,
        "effective_threshold_kmh": effective_threshold,
        "current_speed_kmh": round(current_speed_kmh, 1),
        "excess_kmh": max(0.0, excess_over_limit),
        "is_overspeed": is_overspeed,
        "message_es": msg,
    }


def auto_alert_distance_meters(speed_kmh: float) -> int:
    """Calcula la distancia automática de preaviso en metros según la velocidad actual.

    Escala progresivamente desde entorno urbano (~200-450 m) hasta autovía (~870 m)
    con límites seguros [200 m, 1200 m].
    """
    safe_speed = max(0.0, min(200.0, speed_kmh))
    distance = int(round(150.0 + safe_speed * 6.0))
    return max(200, min(1200, distance))
