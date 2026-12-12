"""Pipeline de ingesta oficial y cartográfica (Fases 1–6).

Soporta:
1. DGT NAP DATEX II v3.7 (radares fijos, tramos INVIVE, cámaras CCTV, incidencias SRTI).
2. AEMET OpenData CAP v1.2 (avisos meteorológicos adversos Meteoalerta).
3. OpenStreetMap Overpass JSON / elementos OSM (grafo viario + señales `traffic_sign=ES:*`).
"""

from __future__ import annotations

import re
import xml.etree.ElementTree as ET
from typing import Any

from .datex2_parser import Datex2ParseResult, normalize_osm_traffic_signs, parse_datex2_xml
from .models import Incident, LifecycleStatus, SourceCategory, SpeedLimitKind, VerificationStatus
from .predict_engine import compute_slope_percent, menger_curvature_radius_meters
from .spatial import haversine_meters
from .trust_engine import utc_now_iso

MAXHEIGHT_RE = re.compile(r"^\s*(\d+(?:\.\d+)?)\s*(m|cm)?\s*$", re.IGNORECASE)
MAXWEIGHT_RE = re.compile(r"^\s*(\d+(?:\.\d+)?)\s*(t|tonnes|tons|kg)?\s*$", re.IGNORECASE)
INCLINE_RE = re.compile(r"^\s*([+-]?\d+(?:\.\d+)?)\s*%?\s*$")


def _local(tag: str) -> str:
    return tag.split("}", 1)[1] if "}" in tag else tag


def _child_text(elem: ET.Element, name: str) -> str | None:
    for ch in elem:
        if _local(ch.tag) == name and ch.text and ch.text.strip():
            return ch.text.strip()
    return None


def _parse_bool_flag(val: str | None) -> bool:
    return (val or "").strip().lower() in ("true", "1", "yes", "si", "sí")


def ingest_datex2_xml(xml_content: str, *, source_code: str = "DGT_NAP_DATEX2") -> Datex2ParseResult:
    """Ingesta normalizada de XML DATEX II v3.7 (DGT, SCT o DT-GV)."""
    return parse_datex2_xml(xml_content, source_code=source_code)


def _extract_cap_centroid(area_elem: ET.Element) -> tuple[float | None, float | None]:
    circle = _child_text(area_elem, "circle")
    if circle:
        # Formato CAP: "lat,lon radius"
        coords_part = circle.split()[0]
        parts = coords_part.split(",")
        if len(parts) == 2:
            try:
                return float(parts[0]), float(parts[1])
            except ValueError:
                pass

    polygon = _child_text(area_elem, "polygon")
    if polygon:
        pts: list[tuple[float, float]] = []
        for token in polygon.split():
            parts = token.split(",")
            if len(parts) == 2:
                try:
                    pts.append((float(parts[0]), float(parts[1])))
                except ValueError:
                    continue
        if pts:
            return (
                round(sum(p[0] for p in pts) / len(pts), 6),
                round(sum(p[1] for p in pts) / len(pts), 6),
            )
    return None, None


def _map_aemet_level(raw_level: str | None, cap_severity: str | None) -> tuple[str, str]:
    lvl = (raw_level or "").strip().lower()
    if lvl in ("rojo", "red"):
        return "RED", "CRITICAL"
    if lvl in ("naranja", "orange"):
        return "ORANGE", "HIGH"
    if lvl in ("amarillo", "yellow"):
        return "YELLOW", "MEDIUM"
    if lvl in ("verde", "green"):
        return "GREEN", "LOW"

    sev = (cap_severity or "moderate").strip().lower()
    if sev == "extreme":
        return "RED", "CRITICAL"
    if sev == "severe":
        return "ORANGE", "HIGH"
    if sev == "minor":
        return "GREEN", "LOW"
    return "YELLOW", "MEDIUM"


def parse_aemet_cap_xml(xml_content: str, *, source_code: str = "AEMET_CAP") -> list[Incident]:
    """Parser real `xml.etree.ElementTree` para avisos meteorológicos CAP v1.2 de AEMET."""
    root = ET.fromstring(xml_content)
    is_demo = _parse_bool_flag(root.attrib.get("isDemoReference") or root.attrib.get("is_demo_reference"))
    is_synth = _parse_bool_flag(root.attrib.get("synthetic"))

    identifier = _child_text(root, "identifier") or f"aemet-{utc_now_iso()}"
    sent_at = _child_text(root, "sent") or utc_now_iso()

    info_blocks = [el for el in root if _local(el.tag) == "info"]
    if not info_blocks:
        return []

    # Prioriza bloque en español de España (es-ES / es)
    selected_info = info_blocks[0]
    for info in info_blocks:
        lang = (_child_text(info, "language") or "").lower()
        if lang.startswith("es"):
            selected_info = info
            break

    event = _child_text(selected_info, "event") or "Aviso meteorológico AEMET"
    headline = _child_text(selected_info, "headline") or event
    description = _child_text(selected_info, "description") or ""
    cap_severity = _child_text(selected_info, "severity")
    effective = _child_text(selected_info, "effective") or _child_text(selected_info, "onset") or sent_at
    expires = _child_text(selected_info, "expires")

    nivel_val: str | None = None
    for param in selected_info:
        if _local(param.tag) == "parameter":
            vname = (_child_text(param, "valueName") or "").strip().lower()
            vval = _child_text(param, "value")
            if vname in ("nivel", "level", "aemet_level", "color") and vval:
                nivel_val = vval
                break

    aemet_level, severity = _map_aemet_level(nivel_val, cap_severity)

    incidents: list[Incident] = []
    areas = [el for el in selected_info if _local(el.tag) == "area"]
    for idx, area in enumerate(areas):
        lat, lon = _extract_cap_centroid(area)
        if lat is None or lon is None:
            continue
        area_desc = _child_text(area, "areaDesc") or "Zona AEMET"
        incidents.append(
            Incident(
                id=f"{identifier}#area-{idx}",
                source_code=source_code,
                source_category=SourceCategory.OFFICIAL,
                incident_type="WEATHER_AEMET",
                severity=severity,
                title_es=f"{headline[:130]} — {area_desc[:40]}",
                description_es=f"{description} (Fuente: AEMET OpenData CAP v1.2)".strip(),
                road_code=area_desc,
                aemet_level=aemet_level,
                lat=lat,
                lon=lon,
                valid_from=effective,
                valid_to=expires,
                verification_status=VerificationStatus.VERIFIED,
                lifecycle_status=LifecycleStatus.ACTIVE,
                confidence_score=0.94,
                updated_at=sent_at,
                is_demo_reference=is_demo,
                synthetic=is_synth,
            )
        )

    return incidents


def _parse_dimension_meters(raw: str | None) -> float | None:
    if not raw:
        return None
    m = MAXHEIGHT_RE.match(raw)
    if not m:
        return None
    val = float(m.group(1))
    unit = (m.group(2) or "m").lower()
    if unit == "cm":
        val /= 100.0
    return round(val, 2)


def _parse_weight_tonnes(raw: str | None) -> float | None:
    if not raw:
        return None
    m = MAXWEIGHT_RE.match(raw)
    if not m:
        return None
    val = float(m.group(1))
    unit = (m.group(2) or "t").lower()
    if unit == "kg":
        val /= 1000.0
    return round(val, 2)


def _parse_osm_maxspeed(tags: dict[str, str]) -> tuple[int | None, SpeedLimitKind]:
    raw = (tags.get("maxspeed") or "").strip().lower()
    if not raw or raw in ("none", "unknown", "es:urban", "es:rural", "es:motorway"):
        return None, SpeedLimitKind.UNKNOWN
    if raw in ("signals", "variable"):
        return None, SpeedLimitKind.VARIABLE
    m = re.match(r"^(\d{1,3})(?:\s*km/h)?$", raw)
    if not m:
        return None, SpeedLimitKind.UNKNOWN
    kmh = int(m.group(1))
    if 5 <= kmh <= 130:
        return kmh, SpeedLimitKind.SPECIFIC
    return None, SpeedLimitKind.UNKNOWN


def _parse_incline_pct(raw: str | None) -> float | None:
    if not raw:
        return None
    val_s = raw.strip().lower()
    if val_s in ("up", "down"):
        return None
    m = INCLINE_RE.match(val_s)
    if not m:
        return None
    return round(float(m.group(1)), 2)


def normalize_osm_graph_and_signs(overpass_data: dict[str, Any]) -> dict[str, Any]:
    """Normaliza elementos OSM Overpass JSON en nodos, aristas de grafo y señales `ES:*`.

    Mantiene la regla RV-01: si `maxspeed`, `maxheight` o `maxweight` faltan o no son
    explícitos, se preservan como `None` / `UNKNOWN` para no inventar restricciones.
    """
    elements = overpass_data.get("elements") or []
    nodes_by_id: dict[str, dict[str, Any]] = {}
    traffic_signs: list[dict[str, Any]] = []
    edges: list[dict[str, Any]] = []
    now_iso = utc_now_iso()

    # Primera pasada: nodos y señales
    for elem in elements:
        if elem.get("type") != "node":
            continue
        nid = str(elem["id"])
        lat = float(elem["lat"])
        lon = float(elem["lon"])
        tags = {str(k): str(v) for k, v in (elem.get("tags") or {}).items()}
        ele_raw = tags.get("ele")
        ele_m: float | None = None
        if ele_raw is not None:
            try:
                ele_m = float(ele_raw)
            except ValueError:
                ele_m = None

        nodes_by_id[nid] = {
            "id": f"osm-n-{nid}",
            "osm_id": nid,
            "lat": lat,
            "lon": lon,
            "elevation_m": ele_m,
            "is_roundabout": tags.get("junction") == "roundabout",
            "is_traffic_signal": tags.get("highway") == "traffic_signals",
        }

        if any(k in tags for k in ("traffic_sign", "highway", "maxspeed")):
            bearing_raw = tags.get("direction")
            bearing: int | None = None
            if bearing_raw and bearing_raw.isdigit():
                bearing = int(bearing_raw) % 360
            parsed = normalize_osm_traffic_signs(
                tags,
                element_id=f"osm-node-{nid}",
                lat=lat,
                lon=lon,
                bearing_deg=bearing,
                updated_at=now_iso,
            )
            for s in parsed:
                traffic_signs.append(s.to_dict())

    # Segunda pasada: aristas de grafo viario desde `way`
    for elem in elements:
        if elem.get("type") != "way":
            continue
        wid = str(elem["id"])
        tags = {str(k): str(v) for k, v in (elem.get("tags") or {}).items()}
        highway = tags.get("highway")
        is_ferry = tags.get("route") == "ferry"
        if not highway and not is_ferry:
            continue

        # Resuelve vértices desde `nodes` o `geometry` inline
        way_nodes: list[dict[str, Any]] = []
        if elem.get("geometry"):
            for idx, pt in enumerate(elem["geometry"]):
                syn_id = f"osm-wg-{wid}-{idx}"
                nobj = {
                    "id": syn_id,
                    "osm_id": syn_id,
                    "lat": float(pt["lat"]),
                    "lon": float(pt["lon"]),
                    "elevation_m": None,
                    "is_roundabout": tags.get("junction") == "roundabout",
                    "is_traffic_signal": False,
                }
                nodes_by_id.setdefault(syn_id, nobj)
                way_nodes.append(nobj)
        else:
            for ref_id in elem.get("nodes") or []:
                nobj = nodes_by_id.get(str(ref_id))
                if nobj is not None:
                    way_nodes.append(nobj)

        if len(way_nodes) < 2:
            continue

        maxspeed_kmh, speed_kind = _parse_osm_maxspeed(tags)
        lanes: int | None = None
        if tags.get("lanes") and tags["lanes"].isdigit():
            lanes = int(tags["lanes"])

        toll = tags.get("toll", "").lower() in ("yes", "true", "1")
        maxheight_m = _parse_dimension_meters(tags.get("maxheight"))
        maxwidth_m = _parse_dimension_meters(tags.get("maxwidth"))
        maxweight_t = _parse_weight_tonnes(tags.get("maxweight"))
        zbe_zone = tags.get("zbe_zone") or tags.get("low_emission_zone") or tags.get("environmental_zone")
        incline_tag = _parse_incline_pct(tags.get("incline"))
        oneway = tags.get("oneway", "").lower() in ("yes", "true", "1") or highway in ("motorway", "motorway_link") or tags.get("junction") == "roundabout"
        is_roundabout = tags.get("junction") == "roundabout"
        is_urban = highway in ("residential", "living_street", "tertiary", "unclassified", "pedestrian")
        tunnel = tags.get("tunnel", "").lower() in ("yes", "true", "1")
        bridge = tags.get("bridge", "").lower() in ("yes", "true", "1")

        # Curvatura mínima por Menger sobre la polilínea del way
        min_radius: float | None = None
        if tags.get("curvature"):
            try:
                min_radius = float(tags["curvature"])
            except ValueError:
                min_radius = None
        if min_radius is None and len(way_nodes) >= 3:
            radii = []
            for idx in range(1, len(way_nodes) - 1):
                r = menger_curvature_radius_meters(
                    (way_nodes[idx - 1]["lat"], way_nodes[idx - 1]["lon"]),
                    (way_nodes[idx]["lat"], way_nodes[idx]["lon"]),
                    (way_nodes[idx + 1]["lat"], way_nodes[idx + 1]["lon"]),
                )
                if r is not None:
                    radii.append(r)
            if radii:
                min_radius = min(radii)

        for seg_idx in range(len(way_nodes) - 1):
            u = way_nodes[seg_idx]
            v = way_nodes[seg_idx + 1]
            length_m = round(haversine_meters(u["lat"], u["lon"], v["lat"], v["lon"]), 2)
            slope_pct = compute_slope_percent(
                u["lat"], u["lon"], u.get("elevation_m"),
                v["lat"], v["lon"], v.get("elevation_m"),
            )
            if slope_pct is None:
                slope_pct = incline_tag

            edges.append(
                {
                    "id": f"osm-w-{wid}-{seg_idx}",
                    "way_id": wid,
                    "from_node": u["id"],
                    "to_node": v["id"],
                    "name": tags.get("name") or tags.get("ref") or f"Vía {wid}",
                    "road_ref": tags.get("ref"),
                    "highway": "ferry" if is_ferry else highway,
                    "oneway": oneway,
                    "maxspeed_kmh": maxspeed_kmh,
                    "speed_limit_kind": speed_kind.value,
                    "lanes": lanes,
                    "toll": toll,
                    "ferry": is_ferry,
                    "maxheight_m": maxheight_m,
                    "maxwidth_m": maxwidth_m,
                    "maxweight_t": maxweight_t,
                    "zbe_zone": zbe_zone,
                    "curvature": min_radius,
                    "slope_pct": slope_pct,
                    "length_m": length_m,
                    "tunnel": tunnel,
                    "bridge": bridge,
                    "is_roundabout": is_roundabout,
                    "is_urban": is_urban,
                    "mid_lat": round((u["lat"] + v["lat"]) / 2.0, 6),
                    "mid_lon": round((u["lon"] + v["lon"]) / 2.0, 6),
                }
            )

    return {
        "nodes": list(nodes_by_id.values()),
        "edges": edges,
        "traffic_signs": traffic_signs,
        "stats": {
            "nodes_count": len(nodes_by_id),
            "edges_count": len(edges),
            "traffic_signs_count": len(traffic_signs),
        },
    }
