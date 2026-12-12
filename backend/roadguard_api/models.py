"""Modelos de dominio y enumeraciones de ROADGUARD GPS (Fase 1).

Incluye separación estricta entre RADAR, CAMERA y CONTROL, reglas de veracidad
para límites desconocidos (SpeedLimitKind.UNKNOWN) y categorías geo-legales.
"""

from __future__ import annotations

from dataclasses import asdict, dataclass, field
from enum import Enum
from typing import Any


class SourceCategory(str, Enum):
    """Clasificación obligatoria del origen de cada dato vial."""

    OFFICIAL = "OFFICIAL"
    OPEN_MAP = "OPEN_MAP"
    COMMUNITY = "COMMUNITY"
    INFERRED = "INFERRED"
    VISUAL_AI = "VISUAL_AI"


class VerificationStatus(str, Enum):
    """Estado de verificación calculado o asignado al elemento."""

    VERIFIED = "VERIFIED"
    PENDING = "PENDING"
    DISPUTED = "DISPUTED"
    EXPIRED = "EXPIRED"
    REJECTED = "REJECTED"


class LifecycleStatus(str, Enum):
    """Ciclo de vida operativo del elemento."""

    ACTIVE = "ACTIVE"
    TEMPORARY = "TEMPORARY"
    INACTIVE = "INACTIVE"
    ARCHIVED = "ARCHIVED"


class EnforcementCategory(str, Enum):
    """Diferenciación estricta entre cinemómetro, cámara y control."""

    RADAR = "RADAR"
    CAMERA = "CAMERA"
    CONTROL = "CONTROL"


class EnforcementSubtype(str, Enum):
    """Subtipos disjuntos vinculados a cada EnforcementCategory."""

    # RADAR
    RADAR_FIXED = "RADAR_FIXED"
    RADAR_SECTION_START = "RADAR_SECTION_START"
    RADAR_SECTION_END = "RADAR_SECTION_END"
    RADAR_RED_LIGHT = "RADAR_RED_LIGHT"
    RADAR_MOBILE_REPORTED = "RADAR_MOBILE_REPORTED"
    # CAMERA
    CAMERA_TRAFFIC_DGT = "CAMERA_TRAFFIC_DGT"
    CAMERA_SEATBELT_PHONE = "CAMERA_SEATBELT_PHONE"
    CAMERA_OCR_ZBE = "CAMERA_OCR_ZBE"
    # CONTROL
    CONTROL_ZBE_BOUNDARY = "CONTROL_ZBE_BOUNDARY"
    CONTROL_WEIGHT_ADR = "CONTROL_WEIGHT_ADR"


RADAR_SUBTYPES = frozenset({
    EnforcementSubtype.RADAR_FIXED,
    EnforcementSubtype.RADAR_SECTION_START,
    EnforcementSubtype.RADAR_SECTION_END,
    EnforcementSubtype.RADAR_RED_LIGHT,
    EnforcementSubtype.RADAR_MOBILE_REPORTED,
})

CAMERA_SUBTYPES = frozenset({
    EnforcementSubtype.CAMERA_TRAFFIC_DGT,
    EnforcementSubtype.CAMERA_SEATBELT_PHONE,
    EnforcementSubtype.CAMERA_OCR_ZBE,
})

CONTROL_SUBTYPES = frozenset({
    EnforcementSubtype.CONTROL_ZBE_BOUNDARY,
    EnforcementSubtype.CONTROL_WEIGHT_ADR,
})


class SpeedLimitKind(str, Enum):
    """Naturaleza verificable del límite de velocidad."""

    GENERAL = "GENERAL"
    SPECIFIC = "SPECIFIC"
    TEMPORARY = "TEMPORARY"
    VARIABLE = "VARIABLE"
    UNKNOWN = "UNKNOWN"


class SignCategory(str, Enum):
    """Familias de señalización vial española."""

    SPEED_LIMIT = "SPEED_LIMIT"
    PROHIBITION = "PROHIBITION"
    PRIORITY = "PRIORITY"
    WARNING = "WARNING"
    INDICATION = "INDICATION"
    OBLIGATION = "OBLIGATION"
    PEDESTRIAN = "PEDESTRIAN"
    TRAFFIC_LIGHT = "TRAFFIC_LIGHT"
    OTHER = "OTHER"


class GeoComplianceCountry(str, Enum):
    """Jurisdicciones soportadas por el motor geo-legal transfronterizo."""

    ES = "ES"
    FR = "FR"
    DE = "DE"
    CH = "CH"


class ConfirmationVote(str, Enum):
    """Votos permitidos para confirmar o refutar un reporte o incidencia."""

    STILL_PRESENT = "STILL_PRESENT"
    RESOLVED = "RESOLVED"
    INCORRECT_LOCATION = "INCORRECT_LOCATION"


FORBIDDEN_REPORT_CATEGORIES = frozenset({
    "ALCOHOL_CHECKPOINT",
    "DRUG_CHECKPOINT",
    "POLICE_CONTROL",
})

ALLOWED_COMMUNITY_REPORT_CATEGORIES = frozenset({
    "MOBILE_RADAR",
    "ACCIDENT",
    "ROADWORK",
    "CONGESTION",
    "OBSTACLE",
    "SIGN_DISCREPANCY",
    "WEATHER_HAZARD",
})


@dataclass(slots=True)
class ConfidenceBreakdown:
    """Desglose transparente de los 7 factores y compuerta de veto (Parte 22.2)."""

    source: float
    age: float
    confirmations: float
    map_coherence: float
    direction: float
    validity: float
    history: float
    veto_gate: int
    total_score: float

    def to_dict(self) -> dict[str, Any]:
        return {
            "source": round(self.source, 3),
            "age": round(self.age, 3),
            "confirmations": round(self.confirmations, 3),
            "map_coherence": round(self.map_coherence, 3),
            "direction": round(self.direction, 3),
            "validity": round(self.validity, 3),
            "history": round(self.history, 3),
            "veto_gate": self.veto_gate,
            "total_score": round(self.total_score, 3),
        }


@dataclass(slots=True)
class TrafficSign:
    """Señal vial georreferenciada con trazabilidad de fuente y límite."""

    id: str
    source_code: str
    source_category: SourceCategory
    es_sign_code: str
    sign_category: SignCategory
    lat: float
    lon: float
    osm_highway_tag: str | None = None
    maxspeed_kmh: int | None = None
    speed_limit_kind: SpeedLimitKind = SpeedLimitKind.UNKNOWN
    road_way_ref: str | None = None
    bearing_deg: int | None = None
    verification_status: VerificationStatus = VerificationStatus.VERIFIED
    lifecycle_status: LifecycleStatus = LifecycleStatus.ACTIVE
    confidence_score: float = 0.82
    updated_at: str = ""
    is_demo_reference: bool = False
    synthetic: bool = False

    def __post_init__(self) -> None:
        if self.speed_limit_kind == SpeedLimitKind.UNKNOWN and self.maxspeed_kmh is not None:
            raise ValueError("Si speed_limit_kind es UNKNOWN, maxspeed_kmh debe ser None (RV-01).")
        if self.sign_category == SignCategory.SPEED_LIMIT and self.maxspeed_kmh is None and self.speed_limit_kind != SpeedLimitKind.UNKNOWN:
            raise ValueError("Una señal SPEED_LIMIT sin maxspeed_kmh debe marcarse como UNKNOWN.")

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "source_code": self.source_code,
            "source_category": self.source_category.value,
            "es_sign_code": self.es_sign_code,
            "sign_category": self.sign_category.value,
            "osm_highway_tag": self.osm_highway_tag,
            "maxspeed_kmh": self.maxspeed_kmh,
            "speed_limit_kind": self.speed_limit_kind.value,
            "road_way_ref": self.road_way_ref,
            "lat": self.lat,
            "lon": self.lon,
            "bearing_deg": self.bearing_deg,
            "verification_status": self.verification_status.value,
            "lifecycle_status": self.lifecycle_status.value,
            "confidence_score": round(self.confidence_score, 3),
            "updated_at": self.updated_at,
            "is_demo_reference": self.is_demo_reference,
            "synthetic": self.synthetic,
        }


@dataclass(slots=True)
class EnforcementPoint:
    """Punto de vigilancia con invariante estricto RADAR / CAMERA / CONTROL."""

    id: str
    source_code: str
    source_category: SourceCategory
    device_category: EnforcementCategory
    device_subtype: EnforcementSubtype
    lat: float
    lon: float
    paired_point_id: str | None = None
    is_invive_zone: bool = False
    road_code: str | None = None
    kilometer_point_km: float | None = None
    speed_limit_kmh: int | None = None
    bearing_deg: int | None = None
    camera_purpose_note: str | None = None
    control_scope_note: str | None = None
    verification_status: VerificationStatus = VerificationStatus.VERIFIED
    lifecycle_status: LifecycleStatus = LifecycleStatus.ACTIVE
    confidence_score: float = 0.95
    updated_at: str = ""
    is_demo_reference: bool = False
    synthetic: bool = False

    def __post_init__(self) -> None:
        if self.device_category == EnforcementCategory.RADAR:
            if self.device_subtype not in RADAR_SUBTYPES:
                raise ValueError(f"Subtipo inválido para RADAR: {self.device_subtype}")
            if self.camera_purpose_note or self.control_scope_note:
                raise ValueError("Un RADAR no puede incluir notas exclusivas de CAMERA o CONTROL.")
        elif self.device_category == EnforcementCategory.CAMERA:
            if self.device_subtype not in CAMERA_SUBTYPES:
                raise ValueError(f"Subtipo inválido para CAMERA: {self.device_subtype}")
            if self.speed_limit_kmh is not None:
                raise ValueError("Una CAMERA de observación o cinturón/móvil no debe tener speed_limit_kmh.")
            if self.control_scope_note:
                raise ValueError("Una CAMERA no puede incluir control_scope_note.")
        elif self.device_category == EnforcementCategory.CONTROL:
            if self.device_subtype not in CONTROL_SUBTYPES:
                raise ValueError(f"Subtipo inválido para CONTROL: {self.device_subtype}")
            if self.speed_limit_kmh is not None or self.camera_purpose_note:
                raise ValueError("Un CONTROL no puede incluir speed_limit_kmh ni camera_purpose_note.")

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "source_code": self.source_code,
            "source_category": self.source_category.value,
            "device_category": self.device_category.value,
            "device_subtype": self.device_subtype.value,
            "paired_point_id": self.paired_point_id,
            "is_invive_zone": self.is_invive_zone,
            "road_code": self.road_code,
            "kilometer_point_km": self.kilometer_point_km,
            "speed_limit_kmh": self.speed_limit_kmh,
            "bearing_deg": self.bearing_deg,
            "camera_purpose_note": self.camera_purpose_note,
            "control_scope_note": self.control_scope_note,
            "lat": self.lat,
            "lon": self.lon,
            "verification_status": self.verification_status.value,
            "lifecycle_status": self.lifecycle_status.value,
            "confidence_score": round(self.confidence_score, 3),
            "updated_at": self.updated_at,
            "is_demo_reference": self.is_demo_reference,
            "synthetic": self.synthetic,
        }


@dataclass(slots=True)
class Incident:
    """Incidencia vial SRTI, meteorológica AEMET o comunitaria consolidada."""

    id: str
    source_code: str
    source_category: SourceCategory
    incident_type: str
    severity: str
    title_es: str
    lat: float
    lon: float
    description_es: str | None = None
    road_code: str | None = None
    aemet_level: str | None = None
    valid_from: str = ""
    valid_to: str | None = None
    verification_status: VerificationStatus = VerificationStatus.VERIFIED
    lifecycle_status: LifecycleStatus = LifecycleStatus.ACTIVE
    confidence_score: float = 0.90
    updated_at: str = ""
    is_demo_reference: bool = False
    synthetic: bool = False

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "source_code": self.source_code,
            "source_category": self.source_category.value,
            "incident_type": self.incident_type,
            "severity": self.severity,
            "title_es": self.title_es,
            "description_es": self.description_es,
            "road_code": self.road_code,
            "aemet_level": self.aemet_level,
            "lat": self.lat,
            "lon": self.lon,
            "valid_from": self.valid_from,
            "valid_to": self.valid_to,
            "verification_status": self.verification_status.value,
            "lifecycle_status": self.lifecycle_status.value,
            "confidence_score": round(self.confidence_score, 3),
            "updated_at": self.updated_at,
            "is_demo_reference": self.is_demo_reference,
            "synthetic": self.synthetic,
        }


@dataclass(slots=True)
class UserSettings:
    """Preferencias del conductor almacenadas en backend Fase 1."""

    user_id: str
    language_code: str = "es-ES"
    alert_audio_mode: str = "FULL_VOICE"
    bluetooth_channel: str = "A2DP_DUCKING"
    speed_margin_kmh: int = 0
    radar_alert_distance_m: int | None = None
    show_inferred_layers: bool = True
    show_generic_rgc_hint: bool = False
    collect_trip_stats: bool = False
    country_override: str | None = None
    updated_at: str = ""

    def __post_init__(self) -> None:
        if self.speed_margin_kmh not in (0, 3, 5, 10, 15):
            raise ValueError("speed_margin_kmh debe ser uno de (0, 3, 5, 10, 15).")

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(slots=True)
class OfflineRegion:
    """Paquete regional offline descargable para España."""

    region_code: str
    name_es: str
    package_version: str
    size_bytes: int
    sha256_checksum: str
    updated_at: str
    includes_routing_tiles: bool = True
    includes_vector_tiles: bool = True
    includes_signs_sqlite: bool = True
    is_demo_reference: bool = False
    synthetic: bool = False

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(slots=True)
class RouteAlternative:
    """Alternativa de ruta comparada en Fase 1 (etiquetada si es estimada)."""

    route_id: str
    profile_mode: str
    distance_m: int
    duration_s: int
    toll_estimated: bool
    incidents_on_route: int
    signs_on_route: int
    enforcement_summary: dict[str, int]
    map_quality: str
    is_estimated: bool = True
    estimation_disclaimer: str = (
        "Estimación orientativa de Fase 1 sobre corredor de referencia; no sustituye a un grafo Valhalla completo ni a la señalización física."
    )
    missing_restriction_warnings: list[str] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)
