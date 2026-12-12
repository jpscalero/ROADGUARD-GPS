"""Conectores de datos reales para ROADGUARD GPS.

Fuentes en línea:
- Nominatim (búsqueda de direcciones y lugares de OpenStreetMap).
- OSRM público (rutas reales sobre la red OSM).
- Overpass (señales, límites de velocidad y servicios OSM).
- Feed abierto "Radares Anunciados" (DGT, SCT, DT-GV y ayuntamientos).

Se activan solo con `ROADGUARD_REAL_DATA=1` o `--real-data`. En tests y CI el
backend sigue usando el catálogo de referencia determinista, sin red.
Todas las funciones degradan a vacío/None si la fuente no responde.
"""

from __future__ import annotations

import json
import math
import os
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from typing import Any

from .models import SourceCategory
from .spatial import haversine_meters, initial_bearing_degrees

USER_AGENT = "RoadGuardGPS/2.0 (cliente de navegacion; uso bajo volumen)"
NOMINATIM_URL = "https://nominatim.openstreetmap.org/search"
OSRM_ROUTE_URL = "https://router.project-osrm.org/route/v1/driving"
OSM_MAP_URL = "https://api.openstreetmap.org/api/0.6/map"
OVERPASS_ENDPOINTS = (
    "https://overpass.private.coffee/api/interpreter",
    "https://overpass-api.de/api/interpreter",
    "https://overpass.osm.ch/api/interpreter",
)
RADAR_FEED_URL = "https://geiserx.github.io/radares-anunciados-ha/feed.geojson"

_OSM_ATTRIBUTION = "© OpenStreetMap contributors (ODbL 1.0)"


def real_data_enabled() -> bool:
    """Indica si el backend debe usar fuentes reales en línea."""
    return os.environ.get("ROADGUARD_REAL_DATA", "0").strip() == "1"


def _utc_now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


# --- Caché en memoria con TTL -------------------------------------------------

_CACHE: dict[str, tuple[float, Any]] = {}
_CACHE_LOCK = threading.Lock()


def _cache_get(key: str, ttl_s: float) -> Any | None:
    with _CACHE_LOCK:
        entry = _CACHE.get(key)
        if entry is None:
            return None
        saved_at, value = entry
        if time.monotonic() - saved_at > ttl_s:
            _CACHE.pop(key, None)
            return None
        return value


def _cache_set(key: str, value: Any) -> None:
    with _CACHE_LOCK:
        if len(_CACHE) > 40:
            _CACHE.clear()
        _CACHE[key] = (time.monotonic(), value)


# --- HTTP --------------------------------------------------------------------

def _http_get_json(url: str, *, timeout: float = 8.0) -> Any:
    request = urllib.request.Request(
        url,
        headers={"User-Agent": USER_AGENT, "Accept": "application/json"},
    )
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return json.loads(response.read().decode("utf-8"))


def _overpass_query(query: str, *, timeout: float = 8.0) -> list[dict[str, Any]]:
    """Ejecuta una consulta Overpass probando varios servidores públicos."""
    payload = urllib.parse.urlencode({"data": query}).encode("utf-8")
    for endpoint in OVERPASS_ENDPOINTS:
        try:
            request = urllib.request.Request(
                endpoint,
                data=payload,
                headers={
                    "User-Agent": USER_AGENT,
                    "Content-Type": "application/x-www-form-urlencoded",
                    "Accept": "application/json",
                },
                method="POST",
            )
            with urllib.request.urlopen(request, timeout=timeout) as response:
                data = json.loads(response.read().decode("utf-8"))
            elements = data.get("elements") if isinstance(data, dict) else None
            if isinstance(elements, list):
                return elements
        except Exception:
            continue
    return []


# --- Nominatim ---------------------------------------------------------------

_NOMINATIM_LOCK = threading.Lock()
_NOMINATIM_LAST_CALL = 0.0
_NOMINATIM_MIN_INTERVAL_S = 1.1


def nominatim_search(
    query: str,
    *,
    lat: float | None = None,
    lon: float | None = None,
    limit: int = 6,
) -> list[dict[str, Any]]:
    """Busca direcciones y lugares reales en España con Nominatim (OSM)."""
    global _NOMINATIM_LAST_CALL
    text = (query or "").strip()
    if len(text) < 3:
        return []

    cache_key = f"nominatim:{text.lower()}:{lat}:{lon}:{limit}"
    cached = _cache_get(cache_key, ttl_s=600.0)
    if cached is not None:
        return list(cached)

    params = {
        "q": text,
        "format": "jsonv2",
        "limit": str(max(1, min(10, limit))),
        "countrycodes": "es",
        "addressdetails": "1",
        "accept-language": "es",
    }
    if lat is not None and lon is not None:
        dlat = 0.6
        dlon = 0.6 / max(0.2, math.cos(math.radians(lat)))
        params["viewbox"] = (
            f"{lon - dlon:.6f},{lat - dlat:.6f},{lon + dlon:.6f},{lat + dlat:.6f}"
        )
        params["bounded"] = "0"
    url = f"{NOMINATIM_URL}?{urllib.parse.urlencode(params)}"

    try:
        with _NOMINATIM_LOCK:
            wait_s = _NOMINATIM_MIN_INTERVAL_S - (time.monotonic() - _NOMINATIM_LAST_CALL)
            if wait_s > 0:
                time.sleep(wait_s)
            _NOMINATIM_LAST_CALL = time.monotonic()
            rows = _http_get_json(url, timeout=7.0)
    except Exception:
        return []

    items: list[dict[str, Any]] = []
    for row in rows or []:
        try:
            r_lat = float(row["lat"])
            r_lon = float(row["lon"])
        except (KeyError, TypeError, ValueError):
            continue
        name = str(row.get("name") or "").strip()
        display_name = str(row.get("display_name") or "").strip()
        if not name:
            name = display_name.split(",")[0].strip() or text
        address = display_name if display_name != name else ""
        osm_type = str(row.get("osm_type") or "node")
        osm_id = str(row.get("osm_id") or "")
        items.append(
            {
                "id": f"osm-{osm_type}-{osm_id}" if osm_id else f"osm-{r_lat:.5f}-{r_lon:.5f}",
                "name": name,
                "address": address,
                "location": {"lat": r_lat, "lon": r_lon},
                "lat": r_lat,
                "lon": r_lon,
                "category": str(row.get("category") or "ADDRESS"),
                "source_label": "OSM / Nominatim",
            }
        )
    _cache_set(cache_key, items)
    return items


# --- OSRM --------------------------------------------------------------------

def _osrm_instruction_es(
    maneuver_type: str,
    modifier: str,
    road_name: str,
    exit_number: int | None,
) -> str:
    """Convierte un paso de OSRM en una instrucción breve en castellano."""
    m_type = maneuver_type.lower().strip()
    mod = modifier.lower().strip()
    target = f" hacia {road_name}" if road_name else ""

    if m_type == "depart":
        return f"Salga hacia {road_name}" if road_name else "Comience el recorrido"
    if m_type == "arrive":
        return "Llegada al destino"
    if m_type in ("roundabout", "rotary", "roundabout turn"):
        exit_txt = f" {exit_number}" if exit_number is not None else ""
        return f"En la glorieta, tome la salida{exit_txt}{target}"
    if m_type == "merge":
        if "left" in mod:
            return f"Incorpórese por la izquierda{target}"
        if "right" in mod:
            return f"Incorpórese por la derecha{target}"
        return f"Incorpórese{target}"
    if m_type == "on ramp":
        return f"Tome la incorporación{target}"
    if m_type == "off ramp":
        return f"Tome la salida{target}"
    if m_type == "fork":
        if "left" in mod:
            return f"En la bifurcación, manténgase a la izquierda{target}"
        if "right" in mod:
            return f"En la bifurcación, manténgase a la derecha{target}"
        return "En la bifurcación, siga la vía principal"
    if m_type == "end of road":
        if "left" in mod:
            return f"Al final de la vía, gire a la izquierda{target}"
        if "right" in mod:
            return f"Al final de la vía, gire a la derecha{target}"
        return f"Al final de la vía, siga las indicaciones{target}"
    if m_type in ("turn", "new name", "continue"):
        if "uturn" in mod:
            return "Dé la vuelta en U"
        if "sharp left" in mod:
            return f"Gire cerrado a la izquierda{target}"
        if "sharp right" in mod:
            return f"Gire cerrado a la derecha{target}"
        if "slight left" in mod:
            return f"Manténgase ligeramente a la izquierda{target}"
        if "slight right" in mod:
            return f"Manténgase ligeramente a la derecha{target}"
        if "left" in mod:
            return f"Gire a la izquierda{target}"
        if "right" in mod:
            return f"Gire a la derecha{target}"
        if road_name:
            return f"Continúe por {road_name}"
        return "Continúe recto"
    if road_name:
        return f"Continúe por {road_name}"
    return "Continúe recto"


def osrm_routes(
    origin: dict[str, float],
    destination: dict[str, float],
    *,
    avoid_tolls: bool = False,
    avoid_motorways: bool = False,
    avoid_ferries: bool = False,
    alternatives: int = 3,
) -> list[dict[str, Any]] | None:
    """Calcula rutas reales de coche con OSRM público sobre OpenStreetMap."""
    o_lat, o_lon = float(origin["lat"]), float(origin["lon"])
    d_lat, d_lon = float(destination["lat"]), float(destination["lon"])

    excludes: list[str] = []
    if avoid_motorways:
        excludes.append("motorway")
    if avoid_tolls:
        excludes.append("toll")
    if avoid_ferries:
        excludes.append("ferry")

    params: dict[str, str] = {
        "overview": "full",
        "geometries": "geojson",
        "alternatives": str(max(1, min(3, alternatives))),
        "steps": "true",
    }
    if excludes:
        params["exclude"] = ",".join(excludes)

    cache_key = (
        f"osrm:{o_lat:.4f}:{o_lon:.4f}:{d_lat:.4f}:{d_lon:.4f}:"
        f"{','.join(excludes)}:{max(1, min(3, alternatives))}"
    )
    cached = _cache_get(cache_key, ttl_s=120.0)
    if cached is not None:
        return list(cached)

    url = (
        f"{OSRM_ROUTE_URL}/{o_lon:.6f},{o_lat:.6f};{d_lon:.6f},{d_lat:.6f}"
        f"?{urllib.parse.urlencode(params)}"
    )
    data: Any = None
    for attempt in range(2):
        try:
            data = _http_get_json(url, timeout=10.0)
            break
        except Exception:
            if attempt == 0:
                time.sleep(0.6)
    if data is None:
        return None

    if not isinstance(data, dict) or data.get("code") != "Ok":
        return None

    raw_routes = data.get("routes") or []
    if not raw_routes:
        return None

    results: list[dict[str, Any]] = []
    for index, route in enumerate(raw_routes[:3]):
        geometry = (route.get("geometry") or {}).get("coordinates") or []
        polyline = [[float(pt[1]), float(pt[0])] for pt in geometry if len(pt) >= 2]
        if len(polyline) < 2:
            continue
        distance_m = int(round(float(route.get("distance") or 0.0)))
        duration_s = int(round(float(route.get("duration") or 0.0)))
        if distance_m <= 0 or duration_s <= 0:
            continue

        steps: list[dict[str, Any]] = []
        for leg in route.get("legs") or []:
            steps.extend(leg.get("steps") or [])
        turns_count = 0
        merges_count = 0
        for step in steps:
            maneuver_type = str((step.get("maneuver") or {}).get("type") or "")
            if maneuver_type in ("turn", "fork", "roundabout", "end of road", "continue"):
                turns_count += 1
            elif maneuver_type in ("merge", "on ramp", "off ramp"):
                merges_count += 1

        maneuvers: list[dict[str, Any]] = []
        along_m = 0.0
        for step_index, step in enumerate(steps):
            step_distance = float(step.get("distance") or 0.0)
            start_along = along_m
            along_m += step_distance
            maneuver = step.get("maneuver") or {}
            step_type = str(maneuver.get("type") or "")
            modifier = str(maneuver.get("modifier") or "")
            road_name = str(step.get("name") or "").strip()
            exit_value = maneuver.get("exit")
            exit_number: int | None = None
            if isinstance(exit_value, (int, float)) and not isinstance(exit_value, bool):
                exit_number = int(exit_value)
            elif isinstance(exit_value, str) and exit_value.strip().isdigit():
                exit_number = int(exit_value.strip())
            maneuvers.append(
                {
                    "step_index": step_index,
                    "maneuver_type": step_type,
                    "modifier": modifier,
                    "instruction_es": _osrm_instruction_es(
                        step_type, modifier, road_name, exit_number
                    ),
                    "road_name": road_name,
                    "distance_m": int(round(step_distance)),
                    "duration_s": int(round(float(step.get("duration") or 0.0))),
                    "start_along_m": round(start_along, 2),
                    "end_along_m": round(along_m, 2),
                    "exit_number": exit_number,
                }
            )

        mode = "FASTEST" if index == 0 else f"ALTERNATIVE_{index}"
        est_liters = round(distance_m / 1000.0 * 0.061, 2)
        warnings = [
            "Ruta calculada con OSRM público y cartografía OpenStreetMap; la duración es una estimación de tráfico libre.",
            "Peajes no verificados: confirma la señalización física antes de tomar una decisión.",
        ]
        results.append(
            {
                "route_id": f"osrm-{mode.lower()}-{o_lat:.5f}-{o_lon:.5f}-{d_lat:.5f}-{d_lon:.5f}",
                "profile_mode": mode,
                "distance_m": distance_m,
                "duration_s": duration_s,
                "toll_estimated": False,
                "polyline": polyline,
                "maneuvers": maneuvers,
                "road_type_breakdown": {"urban_m": 0, "motorway_m": 0, "interurban_m": 0},
                "road_type_note_es": "Tipo de vía no disponible en OSRM público",
                "turns_count": turns_count,
                "merges_count": merges_count,
                "toll_info_es": "Peajes no verificados",
                "traffic_summary_es": "Sin datos de tráfico en vivo",
                "energy_estimate": {
                    "estimated_fuel_liters": est_liters,
                    "estimated_co2_kg": round(est_liters * 2.35, 2),
                    "is_estimated": True,
                    "note_es": "Estimación orientativa de consumo; no es una medición real.",
                },
                "incidents_on_route": 0,
                "signs_on_route": 0,
                "enforcement_summary": {"radars": 0, "cameras": 0, "controls": 0},
                "map_quality": "OSM_OSRM_LIVE",
                "is_estimated": True,
                "missing_restriction_warnings": warnings,
                "source_label": "OSRM / © OpenStreetMap contributors",
            }
        )

    if not results:
        return None
    _cache_set(cache_key, results)
    return results


# --- OSM API oficial: recuadro local ---------------------------------------

_OSM_API_LOCK = threading.Lock()
_OSM_API_LAST_CALL = 0.0
_OSM_API_MIN_INTERVAL_S = 1.1


def _osm_map_text(lat: float, lon: float, radius_m: float = 500.0) -> str | None:
    """Descarga un recuadro pequeño de la API oficial de OpenStreetMap."""
    global _OSM_API_LAST_CALL
    for attempt_radius in (radius_m, 350.0):
        cache_key = f"osmmap:{lat:.3f}:{lon:.3f}:{int(attempt_radius)}"
        cached = _cache_get(cache_key, ttl_s=240.0)
        if cached is not None:
            return str(cached)

        dlat = attempt_radius / 111320.0
        dlon = attempt_radius / (111320.0 * max(0.2, math.cos(math.radians(lat))))
        bbox = f"{lon - dlon:.6f},{lat - dlat:.6f},{lon + dlon:.6f},{lat + dlat:.6f}"
        url = f"{OSM_MAP_URL}?bbox={bbox}"
        request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        try:
            with _OSM_API_LOCK:
                wait_s = _OSM_API_MIN_INTERVAL_S - (time.monotonic() - _OSM_API_LAST_CALL)
                if wait_s > 0:
                    time.sleep(wait_s)
                _OSM_API_LAST_CALL = time.monotonic()
                with urllib.request.urlopen(request, timeout=15.0) as response:
                    text = response.read().decode("utf-8")
            _cache_set(cache_key, text)
            return text
        except urllib.error.HTTPError:
            continue
        except Exception:
            return None
    return None


def _osm_map_elements(lat: float, lon: float, radius_m: float = 500.0) -> list[dict[str, Any]]:
    """Convierte el XML oficial de OSM al formato de elementos Overpass."""
    text = _osm_map_text(lat, lon, radius_m)
    if not text:
        return []
    try:
        root = ET.fromstring(text)
    except ET.ParseError:
        return []

    nodes: dict[str, dict[str, Any]] = {}
    for node in root.findall("node"):
        try:
            node_id = str(node.get("id"))
            nodes[node_id] = {
                "type": "node",
                "id": node_id,
                "lat": float(node.get("lat")),
                "lon": float(node.get("lon")),
                "tags": {tag.get("k"): tag.get("v") for tag in node.findall("tag")},
            }
        except (TypeError, ValueError):
            continue

    elements: list[dict[str, Any]] = list(nodes.values())
    for way in root.findall("way"):
        try:
            refs = [str(nd.get("ref")) for nd in way.findall("nd")]
            geometry = [
                {"lat": nodes[ref]["lat"], "lon": nodes[ref]["lon"]}
                for ref in refs
                if ref in nodes
            ]
            if len(geometry) < 2:
                continue
            elements.append(
                {
                    "type": "way",
                    "id": str(way.get("id")),
                    "tags": {tag.get("k"): tag.get("v") for tag in way.findall("tag")},
                    "geometry": geometry,
                }
            )
        except (TypeError, ValueError):
            continue
    return elements


# --- Overpass: señales y límites ---------------------------------------------

_SPANISH_SIGN_MAP = {
    "ES:R-2": "STOP",
    "ES:R-1": "GIVE_WAY",
    "ES:S-13": "PEDESTRIAN_CROSSING",
    "ES:R-301": "SPEED_LIMIT",
}


def _parse_kmh(raw: Any) -> int | None:
    if raw is None:
        return None
    text = str(raw).strip().lower()
    if not text or text in ("walk", "none", "signals", "variable", "urban", "rural"):
        return None
    digits = ""
    for char in text:
        if char.isdigit():
            digits += char
        else:
            break
    if not digits:
        return None
    value = int(digits)
    return value if 5 <= value <= 140 else None


def _closest_point_on_way(
    lat: float,
    lon: float,
    geometry: list[dict[str, Any]],
) -> tuple[float, float, float, float] | None:
    """Punto más cercano de una geometría de vía OSM y rumbo del tramo."""
    if len(geometry) < 2:
        return None
    kx = 111320.0 * math.cos(math.radians(lat))
    best: tuple[float, float, float, float] | None = None
    for idx in range(len(geometry) - 1):
        a, b = geometry[idx], geometry[idx + 1]
        try:
            a_lat, a_lon = float(a["lat"]), float(a["lon"])
            b_lat, b_lon = float(b["lat"]), float(b["lon"])
        except (KeyError, TypeError, ValueError):
            continue
        ax = (a_lon - lon) * kx
        ay = (a_lat - lat) * 110540.0
        bx = (b_lon - lon) * kx
        by = (b_lat - lat) * 110540.0
        dx, dy = bx - ax, by - ay
        denom = dx * dx + dy * dy
        t = 0.0 if denom == 0 else max(0.0, min(1.0, -(ax * dx + ay * dy) / denom))
        px, py = ax + t * dx, ay + t * dy
        dist = math.hypot(px, py)
        if best is None or dist < best[2]:
            p_lat = lat + py / 110540.0
            p_lon = lon + px / kx
            bearing = initial_bearing_degrees(a_lat, a_lon, b_lat, b_lon)
            best = (p_lat, p_lon, dist, bearing)
    return best


def overpass_signs(
    lat: float,
    lon: float,
    radius_m: float = 1500.0,
) -> list[dict[str, Any]]:
    """Señales reales OSM (STOP, ceda, pasos, semáforos) y límites de vías."""
    radius = int(max(150.0, min(3000.0, radius_m)))
    cache_key = f"signs:{lat:.3f}:{lon:.3f}:{radius}"
    cached = _cache_get(cache_key, ttl_s=300.0)
    if cached is not None:
        return list(cached)

    query = f"""
    [out:json][timeout:20];
    (
      node(around:{radius},{lat},{lon})[highway=stop];
      node(around:{radius},{lat},{lon})[highway=give_way];
      node(around:{radius},{lat},{lon})[highway=crossing];
      node(around:{radius},{lat},{lon})[highway=traffic_signals];
      node(around:{radius},{lat},{lon})[traffic_sign~"^ES:"];
      way(around:90,{lat},{lon})[highway][maxspeed];
    );
    out body geom;
    """
    elements = _osm_map_elements(lat, lon, radius_m=500.0)
    if not elements:
        elements = _overpass_query(query, timeout=4.0)
    now_iso = _utc_now_iso()
    items: dict[str, dict[str, Any]] = {}

    for element in elements:
        try:
            tags = {str(k): str(v) for k, v in (element.get("tags") or {}).items()}
            if element.get("type") == "node":
                e_lat, e_lon = float(element["lat"]), float(element["lon"])
                highway = tags.get("highway", "")
                traffic_sign = tags.get("traffic_sign", "")
                category: str | None = None
                sign_code = "OSM"
                if highway == "stop" or "R-2" in traffic_sign:
                    category, sign_code = "STOP", "ES:R-2"
                elif highway == "give_way" or "R-1" in traffic_sign:
                    category, sign_code = "GIVE_WAY", "ES:R-1"
                elif highway == "crossing" or "S-13" in traffic_sign:
                    category, sign_code = "PEDESTRIAN_CROSSING", "ES:S-13"
                elif highway == "traffic_signals":
                    category, sign_code = "TRAFFIC_LIGHT", "SEMAFORO"
                elif "R-301" in traffic_sign:
                    category, sign_code = "SPEED_LIMIT", "ES:R-301"
                elif "P-" in traffic_sign:
                    category, sign_code = "DANGER", "ES:P"
                if category is None:
                    continue
                kmh = _parse_kmh(tags.get("maxspeed"))
                item_id = f"osm-node-{element.get('id')}-{sign_code.replace(':', '-')}"
                items[item_id] = {
                    "id": item_id,
                    "source_code": "OSM_ES",
                    "source_category": SourceCategory.OPEN_MAP.value,
                    "es_sign_code": sign_code,
                    "sign_category": category,
                    "osm_highway_tag": highway or None,
                    "maxspeed_kmh": kmh,
                    "speed_limit_kind": "SPECIFIC" if kmh is not None else "UNKNOWN",
                    "road_way_ref": tags.get("name") or tags.get("ref"),
                    "lat": e_lat,
                    "lon": e_lon,
                    "bearing_deg": None,
                    "verification_status": "PENDING",
                    "lifecycle_status": "ACTIVE",
                    "confidence_score": 0.82,
                    "updated_at": now_iso,
                    "is_demo_reference": False,
                    "synthetic": False,
                    "trust": {
                        "source_category": SourceCategory.OPEN_MAP.value,
                        "attribution_text": _OSM_ATTRIBUTION,
                        "verification_status": "PENDING",
                        "confidence_score": 0.82,
                        "source_updated_at": now_iso,
                    },
                }
            elif element.get("type") == "way":
                kmh = _parse_kmh(tags.get("maxspeed"))
                if kmh is None:
                    continue
                closest = _closest_point_on_way(lat, lon, element.get("geometry") or [])
                if closest is None:
                    continue
                p_lat, p_lon, dist, bearing = closest
                if dist > 90.0:
                    continue
                road_ref = tags.get("ref") or tags.get("name") or f"OSM way {element.get('id')}"
                item_id = f"osm-way-speed-{element.get('id')}"
                items[item_id] = {
                    "id": item_id,
                    "source_code": "OSM_ES",
                    "source_category": SourceCategory.OPEN_MAP.value,
                    "es_sign_code": "OSM:maxspeed",
                    "sign_category": "SPEED_LIMIT",
                    "osm_highway_tag": tags.get("highway"),
                    "maxspeed_kmh": kmh,
                    "speed_limit_kind": "SPECIFIC",
                    "road_way_ref": road_ref,
                    "lat": p_lat,
                    "lon": p_lon,
                    "bearing_deg": round(bearing, 1),
                    "verification_status": "PENDING",
                    "lifecycle_status": "ACTIVE",
                    "confidence_score": 0.86,
                    "updated_at": now_iso,
                    "is_demo_reference": False,
                    "synthetic": False,
                    "trust": {
                        "source_category": SourceCategory.OPEN_MAP.value,
                        "attribution_text": _OSM_ATTRIBUTION,
                        "verification_status": "PENDING",
                        "confidence_score": 0.86,
                        "source_updated_at": now_iso,
                    },
                }
        except (KeyError, TypeError, ValueError):
            continue

    result = list(items.values())
    _cache_set(cache_key, result)
    return result


# --- Overpass: servicios y POIs ----------------------------------------------

_SERVICE_LABELS = {
    "GAS_STATION": "Gasolinera",
    "PARKING": "Aparcamiento",
    "EV_CHARGING": "Punto de carga eléctrica",
    "REST_AREA": "Área de descanso",
    "SERVICE_AREA": "Área de servicio",
}


def overpass_services(
    lat: float,
    lon: float,
    radius_m: float = 3000.0,
) -> list[dict[str, Any]]:
    """Gasolineras, aparcamientos, carga EV y áreas de descanso reales de OSM."""
    radius = int(max(500.0, min(5000.0, radius_m)))
    cache_key = f"services:{lat:.3f}:{lon:.3f}:{radius}"
    cached = _cache_get(cache_key, ttl_s=300.0)
    if cached is not None:
        return list(cached)

    query = f"""
    [out:json][timeout:20];
    (
      nwr(around:{radius},{lat},{lon})[amenity=fuel];
      nwr(around:{radius},{lat},{lon})[amenity=parking];
      nwr(around:{radius},{lat},{lon})[amenity=charging_station];
      nwr(around:{radius},{lat},{lon})[highway~"^(services|rest_area)$"];
    );
    out center tags;
    """
    elements = _osm_map_elements(lat, lon, radius_m=500.0)
    if not elements:
        elements = _overpass_query(query, timeout=4.0)
    now_iso = _utc_now_iso()
    items: list[dict[str, Any]] = []

    for element in elements:
        try:
            tags = {str(k): str(v) for k, v in (element.get("tags") or {}).items()}
            if element.get("type") == "node":
                s_lat, s_lon = float(element["lat"]), float(element["lon"])
            else:
                center = element.get("center") or {}
                if center:
                    s_lat, s_lon = float(center["lat"]), float(center["lon"])
                else:
                    geometry = element.get("geometry") or []
                    if not geometry:
                        continue
                    s_lat = sum(float(p["lat"]) for p in geometry) / len(geometry)
                    s_lon = sum(float(p["lon"]) for p in geometry) / len(geometry)

            amenity = tags.get("amenity", "")
            highway = tags.get("highway", "")
            if amenity == "fuel":
                category = "GAS_STATION"
            elif amenity == "parking":
                category = "PARKING"
            elif amenity == "charging_station":
                category = "EV_CHARGING"
            elif highway == "services":
                category = "SERVICE_AREA"
            elif highway == "rest_area":
                category = "REST_AREA"
            else:
                continue

            name = (
                tags.get("name")
                or tags.get("brand")
                or tags.get("operator")
                or _SERVICE_LABELS.get(category, "Servicio")
            )
            address_parts = [
                tags.get("addr:street", ""),
                tags.get("addr:housenumber", ""),
                tags.get("addr:city", ""),
            ]
            address = " ".join(part for part in address_parts if part).strip()
            opening = tags.get("opening_hours", "")
            items.append(
                {
                    "id": f"osm-service-{element.get('type')}-{element.get('id')}",
                    "category": category,
                    "name_es": name,
                    "road_code": tags.get("ref") or highway or None,
                    "address_es": address or tags.get("addr:city") or "OpenStreetMap",
                    "lat": s_lat,
                    "lon": s_lon,
                    "open_24h": "24/7" in opening,
                    "ev_connectors": [],
                    "power_kw": None,
                    "has_live_price_feed": False,
                    "fuel_price_eur_l": None,
                    "has_live_availability_feed": False,
                    "available_spots": None,
                    "is_demo_reference": False,
                    "synthetic": False,
                    "source_label": _OSM_ATTRIBUTION,
                    "updated_at": now_iso,
                }
            )
        except (KeyError, TypeError, ValueError):
            continue

    _cache_set(cache_key, items)
    return items


# --- Radares oficiales (feed abierto) ----------------------------------------

_RADAR_KINDS = {"fixed", "section", "trailer"}

_SOURCE_CODES = {
    "sct": "SCT_DATEX2",
    "euskadi": "DTGV_DATEX2",
    "dt_gv": "DTGV_DATEX2",
    "trafikoa": "DTGV_DATEX2",
    "navarra": "NAVARRA_OPEN_DATA",
    "madrid": "MADRID_OPEN_DATA",
    "barcelona": "BARCELONA_OPEN_DATA",
    "salamanca": "SALAMANCA_OPEN_DATA",
    "donostia": "DONOSTIA_OPEN_DATA",
    "leon": "LEON_OPEN_DATA",
    "murcia": "MURCIA_OPEN_DATA",
    "osm": "OSM_ES",
}


def _radar_source(raw: str) -> tuple[str, str, str, float]:
    source = (raw or "").strip().lower()
    if source.startswith("dgt"):
        return "DGT_NAP_DATEX2", SourceCategory.OFFICIAL.value, "VERIFIED", 0.95
    for key, code in _SOURCE_CODES.items():
        if source.startswith(key):
            if code == "OSM_ES":
                return code, SourceCategory.OPEN_MAP.value, "PENDING", 0.75
            return code, SourceCategory.OFFICIAL.value, "VERIFIED", 0.92
    return "MUNICIPAL_OPEN_DATA", SourceCategory.OFFICIAL.value, "VERIFIED", 0.9


def fetch_radar_feed() -> list[dict[str, Any]]:
    """Descarga radares fijos, de tramo y remolque del feed abierto."""
    cached = _cache_get("radar_feed", ttl_s=1800.0)
    if cached is not None:
        return list(cached)

    try:
        data = _http_get_json(RADAR_FEED_URL, timeout=20.0)
    except Exception:
        return []

    features = data.get("features") if isinstance(data, dict) else None
    if not isinstance(features, list):
        return []

    now_iso = _utc_now_iso()
    points: list[dict[str, Any]] = []
    for feature in features:
        try:
            props = feature.get("properties") or {}
            if props.get("active") is False:
                continue
            kind = str(props.get("kind") or "")
            if kind not in _RADAR_KINDS:
                continue
            geometry = feature.get("geometry") or {}
            if geometry.get("type") != "Point":
                continue
            coords = geometry.get("coordinates") or []
            if len(coords) < 2:
                continue
            r_lon, r_lat = float(coords[0]), float(coords[1])
            source_code, source_category, verification, confidence = _radar_source(
                str(props.get("source") or "")
            )
            subtype = "RADAR_SECTION_START" if kind == "section" else "RADAR_FIXED"
            feature_id = str(feature.get("id") or f"{r_lat:.6f}-{r_lon:.6f}")
            points.append(
                {
                    "id": f"feed-{feature_id}"[:120],
                    "source_code": source_code,
                    "source_category": source_category,
                    "device_category": "RADAR",
                    "device_subtype": subtype,
                    "paired_point_id": None,
                    "is_invive_zone": False,
                    "road_code": props.get("road"),
                    "kilometer_point_km": None,
                    "speed_limit_kmh": _parse_kmh(props.get("maxspeed")),
                    "bearing_deg": None,
                    "camera_purpose_note": None,
                    "control_scope_note": None,
                    "lat": r_lat,
                    "lon": r_lon,
                    "verification_status": verification,
                    "lifecycle_status": "ACTIVE",
                    "confidence_score": confidence,
                    "updated_at": now_iso,
                    "is_demo_reference": False,
                    "synthetic": False,
                    "attribution_text": str(props.get("attribution") or ""),
                    "feed_name_es": str(props.get("name") or ""),
                }
            )
        except (KeyError, TypeError, ValueError):
            continue

    _cache_set("radar_feed", points)
    return points
