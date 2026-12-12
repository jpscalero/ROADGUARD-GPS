"""Parser XML DATEX II v3.7 (stdlib ElementTree) y normalizador OSM `traffic_sign=ES:*`.

Distingue estrictamente entre radares fijos/INVIVE (`RADAR`), cámaras CCTV/cinturón
(`CAMERA`, sin límite de velocidad) e incidencias SRTI (`Incident`).
"""

from __future__ import annotations

import re
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from .models import (
    EnforcementCategory,
    EnforcementPoint,
    EnforcementSubtype,
    Incident,
    LifecycleStatus,
    SignCategory,
    SourceCategory,
    SpeedLimitKind,
    TrafficSign,
    VerificationStatus,
)
from .trust_engine import utc_now_iso

XSI_TYPE_ATTR = "{http://www.w3.org/2001/XMLSchema-instance}type"
R301_PATTERN = re.compile(r"^ES:R-?301[:\-](\d{1,3})$", re.IGNORECASE)


def _local_name(tag: str) -> str:
    if "}" in tag:
        return tag.split("}", 1)[1]
    return tag


def _find_first_text(elem: ET.Element, target_local_name: str) -> str | None:
    for node in elem.iter():
        if _local_name(node.tag) == target_local_name and node.text and node.text.strip():
            return node.text.strip()
    return None


def _get_xsi_type(elem: ET.Element) -> str:
    return (
        elem.attrib.get(XSI_TYPE_ATTR)
        or elem.attrib.get("xsiType")
        or elem.attrib.get("type")
        or ""
    )


def _parse_bool(val: str | None) -> bool:
    if val is None:
        return False
    return val.strip().lower() in ("true", "1", "yes", "si", "sí")


def _parse_float(val: str | None) -> float | None:
    if val is None:
        return None
    try:
        return float(val.strip())
    except ValueError:
        return None


def _parse_int(val: str | None) -> int | None:
    if val is None:
        return None
    try:
        return int(float(val.strip()))
    except ValueError:
        return None


@dataclass(slots=True)
class Datex2ParseResult:
    """Resultado estructurado de parsear una publicación DATEX II v3.7."""

    source_identifier: str
    publication_time: str
    is_demo_reference: bool
    synthetic: bool
    enforcement_points: list[EnforcementPoint] = field(default_factory=list)
    incidents: list[Incident] = field(default_factory=list)


def parse_datex2_xml(xml_content: str, *, source_code: str = "DGT_NAP_DATEX2") -> Datex2ParseResult:
    """Parsea un documento XML DATEX II v3.7 separando radares, cámaras e incidencias SRTI."""
    root = ET.fromstring(xml_content)
    is_demo = _parse_bool(root.attrib.get("isDemoReference") or root.attrib.get("is_demo_reference"))
    is_synth = _parse_bool(root.attrib.get("synthetic"))

    supplier_id = _find_first_text(root, "nationalIdentifier") or source_code
    pub_time = _find_first_text(root, "publicationTime") or utc_now_iso()

    enforcement_points: list[EnforcementPoint] = []
    incidents: list[Incident] = []

    for site in root.iter():
        if _local_name(site.tag) != "measurementSiteRecord":
            continue
        site_id = site.attrib.get("id") or f"dtx-site-{len(enforcement_points) + 1}"
        equip = (_find_first_text(site, "measurementEquipmentTypeUsed") or "").lower()
        name = _find_first_text(site, "value") or site_id
        lat = _parse_float(_find_first_text(site, "latitude"))
        lon = _parse_float(_find_first_text(site, "longitude"))
        if lat is None or lon is None:
            continue

        is_invive = _parse_bool(_find_first_text(site, "inviveZone"))
        road_code = _find_first_text(site, "roadNumber")
        km_point = _parse_float(_find_first_text(site, "kilometerPoint"))
        bearing = _parse_int(_find_first_text(site, "bearingDegrees"))
        paired_id = _find_first_text(site, "pairedSiteId")
        speed_limit = _parse_int(_find_first_text(site, "speedLimitKmh"))
        cam_purpose = _find_first_text(site, "cameraPurpose")

        # Clasificación estricta entre RADAR y CAMERA
        if "cctv" in equip or "camera" in equip or "seatbelt" in equip:
            if "seatbelt" in equip or "phone" in equip or "cinturon" in equip:
                subtype = EnforcementSubtype.CAMERA_SEATBELT_PHONE
                default_note = "Cámara automatizada de cinturón/móvil (sin cinemómetro)"
            elif "ocr" in equip or "zbe" in equip:
                subtype = EnforcementSubtype.CAMERA_OCR_ZBE
                default_note = "Cámara lectora OCR de acceso ZBE (sin cinemómetro)"
            else:
                subtype = EnforcementSubtype.CAMERA_TRAFFIC_DGT
                default_note = "Cámara CCTV de observación de tráfico (sin cinemómetro)"

            enforcement_points.append(
                EnforcementPoint(
                    id=site_id,
                    source_code=source_code,
                    source_category=SourceCategory.OFFICIAL,
                    device_category=EnforcementCategory.CAMERA,
                    device_subtype=subtype,
                    paired_point_id=None,
                    is_invive_zone=False,
                    road_code=road_code,
                    kilometer_point_km=km_point,
                    speed_limit_kmh=None,
                    bearing_deg=bearing,
                    camera_purpose_note=cam_purpose or default_note,
                    control_scope_note=None,
                    lat=lat,
                    lon=lon,
                    verification_status=VerificationStatus.VERIFIED,
                    lifecycle_status=LifecycleStatus.ACTIVE,
                    confidence_score=0.95,
                    updated_at=pub_time,
                    is_demo_reference=is_demo,
                    synthetic=is_synth,
                )
            )
        else:
            if "section" in equip and "end" in equip:
                subtype = EnforcementSubtype.RADAR_SECTION_END
            elif "section" in equip:
                subtype = EnforcementSubtype.RADAR_SECTION_START
            elif "redlight" in equip or "red_light" in equip:
                subtype = EnforcementSubtype.RADAR_RED_LIGHT
            else:
                subtype = EnforcementSubtype.RADAR_FIXED

            enforcement_points.append(
                EnforcementPoint(
                    id=site_id,
                    source_code=source_code,
                    source_category=SourceCategory.OFFICIAL,
                    device_category=EnforcementCategory.RADAR,
                    device_subtype=subtype,
                    paired_point_id=paired_id,
                    is_invive_zone=is_invive,
                    road_code=road_code,
                    kilometer_point_km=km_point,
                    speed_limit_kmh=speed_limit,
                    bearing_deg=bearing,
                    camera_purpose_note=None,
                    control_scope_note=None,
                    lat=lat,
                    lon=lon,
                    verification_status=VerificationStatus.VERIFIED,
                    lifecycle_status=LifecycleStatus.ACTIVE,
                    confidence_score=0.96,
                    updated_at=pub_time,
                    is_demo_reference=is_demo,
                    synthetic=is_synth,
                )
            )

    for sit_rec in root.iter():
        if _local_name(sit_rec.tag) != "situationRecord":
            continue
        rec_id = sit_rec.attrib.get("id") or f"dtx-inc-{len(incidents) + 1}"
        xsi_type = _get_xsi_type(sit_rec).lower()
        lat = _parse_float(_find_first_text(sit_rec, "latitude"))
        lon = _parse_float(_find_first_text(sit_rec, "longitude"))
        if lat is None or lon is None:
            continue

        if "maintenance" in xsi_type or "works" in xsi_type or "roadworks" in xsi_type:
            inc_type = "ROADWORK"
        elif "abnormaltraffic" in xsi_type or "congestion" in xsi_type:
            inc_type = "CONGESTION"
        elif "accident" in xsi_type:
            inc_type = "ACCIDENT"
        elif "obstruction" in xsi_type or "vehicleobstruction" in xsi_type:
            inc_type = "OBSTACLE"
        elif "weather" in xsi_type or "poor" in xsi_type:
            inc_type = "WEATHER_AEMET"
        elif "closure" in xsi_type or "roadorcarriageway" in xsi_type:
            inc_type = "ROAD_CLOSURE"
        else:
            inc_type = "OTHER_SRTI"

        raw_sev = (_find_first_text(sit_rec, "severity") or "medium").upper()
        severity = raw_sev if raw_sev in ("LOW", "MEDIUM", "HIGH", "CRITICAL") else "MEDIUM"
        comment = _find_first_text(sit_rec, "value") or f"Incidencia SRTI ({inc_type})"
        road_code = _find_first_text(sit_rec, "roadNumber")
        valid_from = _find_first_text(sit_rec, "overallStartTime") or _find_first_text(sit_rec, "situationRecordCreationTime") or pub_time
        valid_to = _find_first_text(sit_rec, "overallEndTime")
        updated_at = _find_first_text(sit_rec, "situationRecordVersionTime") or pub_time

        incidents.append(
            Incident(
                id=rec_id,
                source_code=source_code,
                source_category=SourceCategory.OFFICIAL,
                incident_type=inc_type,
                severity=severity,
                title_es=comment[:180],
                description_es=comment,
                road_code=road_code,
                lat=lat,
                lon=lon,
                valid_from=valid_from,
                valid_to=valid_to,
                verification_status=VerificationStatus.VERIFIED,
                lifecycle_status=LifecycleStatus.ACTIVE,
                confidence_score=0.95,
                updated_at=updated_at,
                is_demo_reference=is_demo,
                synthetic=is_synth,
            )
        )

    return Datex2ParseResult(
        source_identifier=supplier_id,
        publication_time=pub_time,
        is_demo_reference=is_demo,
        synthetic=is_synth,
        enforcement_points=enforcement_points,
        incidents=incidents,
    )


def parse_datex2_file(path: str | Path, *, source_code: str = "DGT_NAP_DATEX2") -> Datex2ParseResult:
    """Lee un archivo XML DATEX II v3.7 desde disco y lo parsea."""
    content = Path(path).read_text(encoding="utf-8")
    return parse_datex2_xml(content, source_code=source_code)


def _parse_numeric_maxspeed(raw_maxspeed: str | None) -> tuple[int | None, SpeedLimitKind]:
    if not raw_maxspeed:
        return None, SpeedLimitKind.UNKNOWN
    cleaned = raw_maxspeed.strip().lower()
    if cleaned in ("none", "unknown", "signals", "variable"):
        kind = SpeedLimitKind.VARIABLE if cleaned == "variable" else SpeedLimitKind.UNKNOWN
        return None, kind
    # Nota: en España RD 970/2020 fija 20/30/50 según tipología urbana; si no hay número explícito no inventamos.
    if cleaned in ("es:urban", "es:rural", "es:motorway"):
        return None, SpeedLimitKind.UNKNOWN
    m = re.match(r"^(\d{1,3})(\s*km/h)?$", cleaned)
    if not m:
        return None, SpeedLimitKind.UNKNOWN
    val = int(m.group(1))
    if 5 <= val <= 130:
        return val, SpeedLimitKind.SPECIFIC
    return None, SpeedLimitKind.UNKNOWN


def normalize_osm_traffic_signs(
    tags: dict[str, str],
    *,
    element_id: str,
    lat: float,
    lon: float,
    bearing_deg: int | None = None,
    updated_at: str = "",
) -> list[TrafficSign]:
    """Normaliza etiquetas OSM españolas (`traffic_sign=ES:*`, `highway=*`, `maxspeed=*`).

    Códigos españoles soportados directamente:
    - `ES:R-2` (Detención obligatoria / STOP)
    - `ES:R-1` (Ceda el paso)
    - `ES:R-301:<kmh>` (Velocidad máxima permitida)
    - `ES:P-3` (Semáforos)
    - `ES:S-13` (Situación paso de peatones)
    - `ES:P-20` (Peligro por proximidad de paso de peatones)
    - `ES:P-18` (Obras)
    - `ES:R-100` (Circulación prohibida)
    - `ES:S-17` (Estacionamiento)
    """
    signs: list[TrafficSign] = []
    ts_value = (tags.get("traffic_sign") or "").strip()
    highway_tag = (tags.get("highway") or "").strip().lower() or None
    parsed_speed, parsed_kind = _parse_numeric_maxspeed(tags.get("maxspeed"))
    road_ref = tags.get("ref") or tags.get("name")
    ts_iso = updated_at or utc_now_iso()

    tokens = [tok.strip() for tok in re.split(r"[;,]", ts_value) if tok.strip()]
    seen_codes: set[str] = set()

    for idx, raw_tok in enumerate(tokens):
        tok_upper = raw_tok.upper()
        r301_match = R301_PATTERN.match(tok_upper)
        if r301_match:
            speed_val = int(r301_match.group(1))
            canonical = f"ES:R-301:{speed_val}"
            seen_codes.add(canonical)
            signs.append(
                TrafficSign(
                    id=f"{element_id}#{idx}",
                    source_code="OSM_ES",
                    source_category=SourceCategory.OPEN_MAP,
                    es_sign_code=canonical,
                    sign_category=SignCategory.SPEED_LIMIT,
                    osm_highway_tag=highway_tag,
                    maxspeed_kmh=speed_val if 5 <= speed_val <= 130 else None,
                    speed_limit_kind=SpeedLimitKind.SPECIFIC if 5 <= speed_val <= 130 else SpeedLimitKind.UNKNOWN,
                    road_way_ref=road_ref,
                    lat=lat,
                    lon=lon,
                    bearing_deg=bearing_deg,
                    verification_status=VerificationStatus.VERIFIED,
                    lifecycle_status=LifecycleStatus.ACTIVE,
                    confidence_score=0.84,
                    updated_at=ts_iso,
                )
            )
            continue

        code_norm = tok_upper
        if code_norm == "ES:R-2":
            cat = SignCategory.PRIORITY
        elif code_norm == "ES:R-1":
            cat = SignCategory.PRIORITY
        elif code_norm == "ES:P-3":
            cat = SignCategory.TRAFFIC_LIGHT
        elif code_norm in ("ES:S-13", "ES:P-20"):
            cat = SignCategory.PEDESTRIAN
        elif code_norm == "ES:P-18":
            cat = SignCategory.WARNING
        elif code_norm == "ES:R-100":
            cat = SignCategory.PROHIBITION
        elif code_norm == "ES:S-17":
            cat = SignCategory.INDICATION
        elif code_norm.startswith("ES:R-"):
            cat = SignCategory.PROHIBITION
        elif code_norm.startswith("ES:P-"):
            cat = SignCategory.WARNING
        elif code_norm.startswith("ES:S-"):
            cat = SignCategory.INDICATION
        else:
            cat = SignCategory.OTHER

        seen_codes.add(code_norm)
        is_work_temp = code_norm == "ES:P-18"
        sign_speed = parsed_speed if (parsed_speed is not None and parsed_kind != SpeedLimitKind.UNKNOWN) else None
        sign_kind = (
            SpeedLimitKind.TEMPORARY
            if (is_work_temp and sign_speed is not None)
            else (parsed_kind if sign_speed is not None else SpeedLimitKind.UNKNOWN)
        )
        signs.append(
            TrafficSign(
                id=f"{element_id}#{idx}",
                source_code="OSM_ES",
                source_category=SourceCategory.OPEN_MAP,
                es_sign_code=code_norm,
                sign_category=cat,
                osm_highway_tag=highway_tag,
                maxspeed_kmh=sign_speed,
                speed_limit_kind=sign_kind,
                road_way_ref=road_ref,
                lat=lat,
                lon=lon,
                bearing_deg=bearing_deg,
                verification_status=VerificationStatus.VERIFIED,
                lifecycle_status=LifecycleStatus.TEMPORARY if is_work_temp else LifecycleStatus.ACTIVE,
                confidence_score=0.82,
                updated_at=ts_iso,
            )
        )

    # Inferencia estructural segura desde etiquetas highway=* cuando no existía traffic_sign=ES:*
    if not tokens and highway_tag:
        highway_map = {
            "stop": ("ES:R-2", SignCategory.PRIORITY),
            "give_way": ("ES:R-1", SignCategory.PRIORITY),
            "traffic_signals": ("ES:P-3", SignCategory.TRAFFIC_LIGHT),
            "crossing": ("ES:S-13", SignCategory.PEDESTRIAN),
        }
        if highway_tag in highway_map:
            es_code, cat = highway_map[highway_tag]
            signs.append(
                TrafficSign(
                    id=f"{element_id}#hw",
                    source_code="OSM_ES",
                    source_category=SourceCategory.OPEN_MAP,
                    es_sign_code=es_code,
                    sign_category=cat,
                    osm_highway_tag=highway_tag,
                    maxspeed_kmh=parsed_speed,
                    speed_limit_kind=parsed_kind if parsed_speed is not None else SpeedLimitKind.UNKNOWN,
                    road_way_ref=road_ref,
                    lat=lat,
                    lon=lon,
                    bearing_deg=bearing_deg,
                    verification_status=VerificationStatus.VERIFIED,
                    lifecycle_status=LifecycleStatus.ACTIVE,
                    confidence_score=0.82,
                    updated_at=ts_iso,
                )
            )
        elif parsed_speed is not None:
            signs.append(
                TrafficSign(
                    id=f"{element_id}#spd",
                    source_code="OSM_ES",
                    source_category=SourceCategory.OPEN_MAP,
                    es_sign_code=f"ES:R-301:{parsed_speed}",
                    sign_category=SignCategory.SPEED_LIMIT,
                    osm_highway_tag=highway_tag,
                    maxspeed_kmh=parsed_speed,
                    speed_limit_kind=parsed_kind,
                    road_way_ref=road_ref,
                    lat=lat,
                    lon=lon,
                    bearing_deg=bearing_deg,
                    verification_status=VerificationStatus.VERIFIED,
                    lifecycle_status=LifecycleStatus.ACTIVE,
                    confidence_score=0.82,
                    updated_at=ts_iso,
                )
            )

    return signs
