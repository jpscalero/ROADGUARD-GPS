"""ROADGUARD PREDICT — Motor de análisis geométrico y contextual de riesgos.

Calcula curvatura de Menger sobre 3 puntos, pendiente porcentual desde altitudes
reales y anticipación contextual (curvas, cambios de límite, túneles, puentes,
estrechamientos, obras, glorietas y entorno urbano) sin inventar peligros sin base
geométrica o de datos verificables.
"""

from __future__ import annotations

import math
from typing import Any

from .models import SourceCategory
from .spatial import EARTH_RADIUS_M, haversine_meters

GRAVITY_MPS2 = 9.81


def menger_curvature_radius_meters(
    p1: tuple[float, float],
    p2: tuple[float, float],
    p3: tuple[float, float],
) -> float | None:
    """Calcula el radio de curvatura de Menger (m) a partir de 3 coordenadas WGS84.

    Devuelve `None` cuando los 3 puntos son prácticamente colineales (tramo recto).
    """
    lat1, lon1 = p1
    lat2, lon2 = p2
    lat3, lon3 = p3

    meters_per_deg_lat = EARTH_RADIUS_M * math.pi / 180.0
    meters_per_deg_lon = meters_per_deg_lat * max(0.01, math.cos(math.radians(lat2)))

    x1 = (lon1 - lon2) * meters_per_deg_lon
    y1 = (lat1 - lat2) * meters_per_deg_lat
    x2, y2 = 0.0, 0.0
    x3 = (lon3 - lon2) * meters_per_deg_lon
    y3 = (lat3 - lat2) * meters_per_deg_lat

    a = math.hypot(x2 - x1, y2 - y1)
    b = math.hypot(x3 - x2, y3 - y2)
    c = math.hypot(x3 - x1, y3 - y1)

    if a < 1.0 or b < 1.0 or c < 1.0:
        return None

    twice_area = abs((x2 - x1) * (y3 - y1) - (y2 - y1) * (x3 - x1))
    if twice_area <= 1e-3:
        return None

    radius = (a * b * c) / (2.0 * twice_area)
    if radius > 100_000.0:
        return None
    return round(radius, 2)


def compute_slope_percent(
    lat1: float,
    lon1: float,
    ele1_m: float | None,
    lat2: float,
    lon2: float,
    ele2_m: float | None,
) -> float | None:
    """Calcula la pendiente porcentual (%) entre dos puntos con altitud real.

    Cumple la regla anti-invención: si falta cualquiera de las altitudes devuelve `None`.
    """
    if ele1_m is None or ele2_m is None:
        return None
    horiz_m = haversine_meters(lat1, lon1, lat2, lon2)
    if horiz_m < 1.0:
        return 0.0
    slope = ((float(ele2_m) - float(ele1_m)) / horiz_m) * 100.0
    return round(slope, 2)


def _advisory_curve_speed_kmh(
    radius_m: float,
    *,
    weather: str | None = None,
    vehicle_type: str = "CAR",
) -> int:
    # Coeficiente lateral confortable base para turismo en seco (conservador)
    mu_lat = 0.28
    if weather:
        w = weather.strip().upper()
        if w in ("RAIN", "WET", "LLUVIA"):
            mu_lat = 0.19
        elif w in ("SNOW", "ICE", "NIEVE", "HIELO"):
            mu_lat = 0.11
        elif w in ("FOG", "NIEBLA"):
            mu_lat = 0.22

    vtype = (vehicle_type or "CAR").upper()
    if vtype in ("TRUCK", "CAMPER"):
        mu_lat *= 0.72
    elif vtype == "VAN":
        mu_lat *= 0.85

    v_mps = math.sqrt(max(1.0, mu_lat * GRAVITY_MPS2 * radius_m))
    v_kmh = v_mps * 3.6
    # Redondeo al múltiplo de 10 inferior o más cercano en rango vial [20, 120]
    rounded = int(max(20, min(120, (v_kmh // 10) * 10)))
    return rounded


def analyze_corridor_predictions(
    *,
    points: list[dict[str, Any]] | None = None,
    edges: list[dict[str, Any]] | None = None,
    signs: list[dict[str, Any]] | None = None,
    incidents: list[dict[str, Any]] | None = None,
    current_speed_kmh: float | None = None,
    weather: str | None = None,
    vehicle_type: str = "CAR",
    weight_t: float | None = None,
) -> dict[str, Any]:
    """Genera alertas predictivas fundamentadas exclusivamente en geometría o datos reales.

    Todas las salidas llevan `source_category = "INFERRED"` e indicación de base
    geométrica/datos (`evidence_basis`), sin sustituir jamás a la señalización física.
    """
    pts = points or []
    edgs = edges or []
    sgns = signs or []
    incs = incidents or []

    predictions: list[dict[str, Any]] = []
    heavy_vehicle = (vehicle_type or "CAR").upper() in ("TRUCK", "CAMPER") or (weight_t is not None and weight_t > 3.5)

    # 1. Curvas peligrosas por curvatura de Menger sobre 3 puntos reales
    for idx in range(1, len(pts) - 1):
        p1, p2, p3 = pts[idx - 1], pts[idx], pts[idx + 1]
        radius_m = menger_curvature_radius_meters(
            (float(p1["lat"]), float(p1["lon"])),
            (float(p2["lat"]), float(p2["lon"])),
            (float(p3["lat"]), float(p3["lon"])),
        )
        if radius_m is None:
            continue

        # Umbral contextual según si el punto/tramo es urbano o carretera
        is_urban = bool(p2.get("is_urban", False))
        threshold_m = 45.0 if is_urban else 140.0
        if radius_m <= threshold_m:
            advisory = _advisory_curve_speed_kmh(radius_m, weather=weather, vehicle_type=vehicle_type)
            speed_excess = current_speed_kmh is not None and current_speed_kmh > advisory
            severity = "HIGH" if (radius_m <= threshold_m * 0.5 or speed_excess) else "MEDIUM"
            predictions.append(
                {
                    "prediction_type": "DANGEROUS_CURVE",
                    "severity": severity,
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "GEOMETRIC_MENGER_CURVATURE",
                    "lat": float(p2["lat"]),
                    "lon": float(p2["lon"]),
                    "curve_radius_m": radius_m,
                    "advisory_speed_kmh": advisory,
                    "title_es": f"Curva pronunciada estimada (radio ~{round(radius_m)} m)",
                    "recommendation_es": f"Velocidad orientativa recomendada {advisory} km/h según trazado y contexto. Prioriza la señal física.",
                }
            )

    # 2. Pendientes significativas desde altitudes reales (puntos o aristas)
    for idx in range(len(pts) - 1):
        a, b = pts[idx], pts[idx + 1]
        slope = compute_slope_percent(
            float(a["lat"]),
            float(a["lon"]),
            a.get("elevation_m"),
            float(b["lat"]),
            float(b["lon"]),
            b.get("elevation_m"),
        )
        if slope is not None and abs(slope) >= 6.0:
            sev = "HIGH" if (heavy_vehicle and abs(slope) >= 7.0) or abs(slope) >= 10.0 else "MEDIUM"
            direction_txt = "descenso pronunciado" if slope < 0 else "ascenso pronunciado"
            predictions.append(
                {
                    "prediction_type": "STEEP_GRADIENT",
                    "severity": sev,
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "ELEVATION_SLOPE",
                    "lat": float(b["lat"]),
                    "lon": float(b["lon"]),
                    "slope_pct": slope,
                    "title_es": f"Tramo con {direction_txt} ({slope:+.1f} %)",
                    "recommendation_es": "Prevé retención de marcha/freno motor especialmente en vehículos pesados." if heavy_vehicle else "Adapta la marcha a la pendiente.",
                }
            )

    # 3. Análisis sobre atributos reales de aristas (cambios de límite, túneles, puentes, estrechamientos, glorietas, urbano)
    prev_limit: int | None = None
    for edge in edgs:
        lat = float(edge.get("lat") or edge.get("mid_lat") or 0.0)
        lon = float(edge.get("lon") or edge.get("mid_lon") or 0.0)

        edge_slope = edge.get("slope_pct")
        if edge_slope is not None and abs(float(edge_slope)) >= 6.0:
            predictions.append(
                {
                    "prediction_type": "STEEP_GRADIENT",
                    "severity": "HIGH" if (heavy_vehicle or abs(float(edge_slope)) >= 9.0) else "MEDIUM",
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "GRAPH_ELEVATION_ATTR",
                    "lat": lat,
                    "lon": lon,
                    "slope_pct": float(edge_slope),
                    "title_es": f"Pendiente del {float(edge_slope):+.1f} % en {edge.get('name') or edge.get('road_ref') or 'tramo'}",
                    "recommendation_es": "Controla velocidad de descenso y distancia de seguridad.",
                }
            )

        cur_limit = edge.get("maxspeed_kmh")
        if prev_limit is not None and cur_limit is not None and (int(prev_limit) - int(cur_limit)) >= 20:
            predictions.append(
                {
                    "prediction_type": "SPEED_LIMIT_DROP",
                    "severity": "HIGH" if (int(prev_limit) - int(cur_limit)) >= 40 else "MEDIUM",
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "MAP_SPEED_TRANSITION",
                    "lat": lat,
                    "lon": lon,
                    "from_limit_kmh": int(prev_limit),
                    "to_limit_kmh": int(cur_limit),
                    "title_es": f"Reducción de límite de {prev_limit} a {cur_limit} km/h",
                    "recommendation_es": "Reduce progresivamente antes de la señal R-301.",
                }
            )
        if cur_limit is not None:
            prev_limit = int(cur_limit)

        if edge.get("tunnel"):
            predictions.append(
                {
                    "prediction_type": "TUNNEL_AHEAD",
                    "severity": "MEDIUM",
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "GRAPH_ATTRIBUTE",
                    "lat": lat,
                    "lon": lon,
                    "title_es": f"Túnel en {edge.get('name') or edge.get('road_ref') or 'corredor'}",
                    "recommendation_es": "Enciende alumbrado de cruce y mantén distancia de seguridad reglamentaria.",
                }
            )
        if edge.get("bridge"):
            predictions.append(
                {
                    "prediction_type": "BRIDGE_EXPOSED",
                    "severity": "MEDIUM" if weather and weather.upper() in ("WIND", "ICE", "SNOW") else "LOW",
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "GRAPH_ATTRIBUTE",
                    "lat": lat,
                    "lon": lon,
                    "title_es": f"Puente o viaducto en {edge.get('name') or edge.get('road_ref') or 'corredor'}",
                    "recommendation_es": "Precaución ante posible viento lateral o helada superficial.",
                }
            )
        if edge.get("narrowing") or (edge.get("lanes") == 1 and edge.get("highway") in ("secondary", "tertiary", "unclassified")):
            predictions.append(
                {
                    "prediction_type": "ROAD_NARROWING",
                    "severity": "MEDIUM" if heavy_vehicle else "LOW",
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "GRAPH_ATTRIBUTE",
                    "lat": lat,
                    "lon": lon,
                    "title_es": f"Calzada estrecha o un carril en {edge.get('name') or edge.get('road_ref') or 'tramo'}",
                    "recommendation_es": "Vigila anchura y cruces con vehículos en sentido contrario.",
                }
            )
        if edge.get("is_roundabout"):
            predictions.append(
                {
                    "prediction_type": "ROUNDABOUT_AHEAD",
                    "severity": "LOW",
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "GRAPH_ATTRIBUTE",
                    "lat": lat,
                    "lon": lon,
                    "title_es": f"Glorieta próxima en {edge.get('name') or 'intersección'}",
                    "recommendation_es": "Anticipa carril de salida y cede el paso al interior.",
                }
            )
        if edge.get("is_urban"):
            predictions.append(
                {
                    "prediction_type": "URBAN_TRANSITION",
                    "severity": "LOW",
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "GRAPH_ATTRIBUTE",
                    "lat": lat,
                    "lon": lon,
                    "title_es": f"Tramo urbano con posible presencia de peatones ({edge.get('name') or 'vía urbana'})",
                    "recommendation_es": "Modera la velocidad y atiende a pasos de peatones y semáforos.",
                }
            )

    # 4. Obras e incidencias reales presentes en el corredor
    for inc in incs:
        itype = str(inc.get("incident_type") or "")
        if itype in ("ROADWORK", "ACCIDENT", "ROAD_CLOSURE", "WEATHER_AEMET"):
            predictions.append(
                {
                    "prediction_type": f"CONTEXT_{itype}",
                    "severity": str(inc.get("severity") or "MEDIUM"),
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": f"INCIDENT_CONTEXT_{inc.get('source_category', 'OFFICIAL')}",
                    "lat": float(inc["lat"]),
                    "lon": float(inc["lon"]),
                    "title_es": f"Riesgo contextual por {inc.get('title_es') or itype}",
                    "recommendation_es": "Adapta la velocidad con antelación ante posible retención o estrechamiento.",
                }
            )

    # 5. Señales temporales/obras en corredor
    for sgn in sgns:
        if sgn.get("es_sign_code") == "ES:P-18" or sgn.get("speed_limit_kind") == "TEMPORARY":
            predictions.append(
                {
                    "prediction_type": "TEMPORARY_WORKZONE",
                    "severity": "MEDIUM",
                    "source_category": SourceCategory.INFERRED.value,
                    "is_inferred": True,
                    "evidence_basis": "SIGN_P18_TEMPORARY",
                    "lat": float(sgn["lat"]),
                    "lon": float(sgn["lon"]),
                    "title_es": "Zona de obras señalizada en corredor",
                    "recommendation_es": "Prevalece siempre la señalización circunstancial de obra sobre la vía.",
                }
            )

    return {
        "engine": "ROADGUARD_PREDICT",
        "source_category": SourceCategory.INFERRED.value,
        "is_inferred": True,
        "context": {
            "current_speed_kmh": current_speed_kmh,
            "weather": weather,
            "vehicle_type": vehicle_type,
            "weight_t": weight_t,
        },
        "count": len(predictions),
        "predictions": predictions,
        "disclaimer_es": (
            "Las alertas ROADGUARD PREDICT son estimaciones inferidas basadas en geometría y datos disponibles; "
            "no sustituyen nunca a las señales físicas ni a la atención del conductor."
        ),
    }
