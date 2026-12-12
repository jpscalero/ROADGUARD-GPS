"""Capa de persistencia SQLite (Fases 1–6) con soporte :memory:, geo-cumplimiento,
grafo viario, autenticación, estadísticas, offline gzip y RGPD.

Funciona al 100 % sobre `sqlite3` de la biblioteca estándar de Python 3.12.
"""

from __future__ import annotations

import hashlib
import json
import re
import sqlite3
import threading
import unicodedata
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

from .auth import AuthError, AuthService
from .models import (
    ALLOWED_COMMUNITY_REPORT_CATEGORIES,
    FORBIDDEN_REPORT_CATEGORIES,
    ConfirmationVote,
    EnforcementCategory,
    GeoComplianceCountry,
    SourceCategory,
    UserSettings,
    VerificationStatus,
)
from .ingestor import ingest_datex2_xml, normalize_osm_graph_and_signs, parse_aemet_cap_xml
from .obd2_parser import parse_elm327_response
from .offline_manager import OfflinePackageBuilder
from .online_sources import (
    fetch_radar_feed,
    nominatim_search,
    osrm_routes,
    overpass_services,
    overpass_signs,
    real_data_enabled,
)
from .predict_engine import analyze_corridor_predictions
from .realtime import RealtimeBroker
from .road_ai_fusion import fuse_multisensor_observation
from .road_intelligence import inspect_corridor_intelligence
from .routing_engine import RoadGraphRouter, ValhallaAdapter, VehicleConstraints
from .services_poi import sanitize_poi_record, search_services_pois
from .spatial import (
    filter_points_in_corridor,
    haversine_meters,
    initial_bearing_degrees,
    point_to_segment_distance_meters,
)
from .stats_engine import StatsEngine
from .subscriptions import SubscriptionPolicyService
from .trust_engine import (
    DEFAULT_HALF_LIFE_EPHEMERAL_S,
    detect_spam_or_duplicate,
    evaluate_trust,
    expire_stale_incidents,
    parse_iso_utc,
    update_user_reputation,
    utc_now_iso,
)

DEFAULT_CATALOG_PATH = Path(__file__).resolve().parent.parent / "data" / "spain_reference_catalog.json"

FORBIDDEN_LEXICAL_PATTERN = re.compile(
    r"(alcoholemia|alcohol|drogas|estupefacientes|control\s+policial|guardia\s+civil|mossos|ertzaintza|policia)",
    re.IGNORECASE,
)


class LegalComplianceError(ValueError):
    """Error de cumplimiento normativo (p. ej. controles policiales prohibidos en España)."""

    def __init__(self, message: str, error_code: str = "LEGAL_CATEGORY_FORBIDDEN") -> None:
        super().__init__(message)
        self.error_code = error_code


class ValidationError(ValueError):
    """Error de validación funcional o anti-abuso."""

    def __init__(self, message: str, error_code: str = "VALIDATION_ERROR") -> None:
        super().__init__(message)
        self.error_code = error_code


class IdempotencyConflictError(ValueError):
    """Conflicto al reutilizar Idempotency-Key con un cuerpo diferente."""

    def __init__(self, message: str = "Idempotency-Key reutilizada con una petición distinta.") -> None:
        super().__init__(message)
        self.error_code = "IDEMPOTENCY_CONFLICT"


class NotFoundError(KeyError):
    """Recurso no localizado en la base de datos."""


def _canonical_hash(payload: dict[str, Any]) -> str:
    serialized = json.dumps(payload, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
    return hashlib.sha256(serialized.encode("utf-8")).hexdigest()


class RoadguardStorage:
    """Almacén SQLite seguro para concurrencia en servidor HTTP multi-hilo."""

    def __init__(
        self,
        db_path: str | Path = ":memory:",
        *,
        load_reference_catalog: bool = True,
        catalog_path: str | Path | None = None,
        real_data: bool | None = None,
    ) -> None:
        self.db_path = str(db_path)
        self.real_data = real_data_enabled() if real_data is None else bool(real_data)
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(self.db_path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row

        with self._lock:
            self._conn.execute("PRAGMA foreign_keys = ON")
            if self.db_path != ":memory:":
                self._conn.execute("PRAGMA journal_mode = WAL")
            self._init_schema()
            if load_reference_catalog:
                self._load_reference_catalog_if_empty(Path(catalog_path) if catalog_path else DEFAULT_CATALOG_PATH)

        self.auth = AuthService(self._conn, self._lock)
        self.realtime = RealtimeBroker()
        self.stats = StatsEngine(self._conn, self._lock)
        self.subscriptions = SubscriptionPolicyService(self._conn, self._lock)
        self.valhalla = ValhallaAdapter()
        self.router = RoadGraphRouter()
        self.offline_builder: OfflinePackageBuilder | None = None
        self._refresh_in_memory_engines()

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    def _init_schema(self) -> None:
        self._conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS traffic_signs (
                id TEXT PRIMARY KEY,
                source_code TEXT NOT NULL,
                source_category TEXT NOT NULL,
                es_sign_code TEXT NOT NULL,
                sign_category TEXT NOT NULL,
                osm_highway_tag TEXT,
                maxspeed_kmh INTEGER,
                speed_limit_kind TEXT NOT NULL,
                road_way_ref TEXT,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                bearing_deg INTEGER,
                verification_status TEXT NOT NULL,
                lifecycle_status TEXT NOT NULL,
                confidence_score REAL NOT NULL,
                updated_at TEXT NOT NULL,
                is_demo_reference INTEGER NOT NULL DEFAULT 0,
                synthetic INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS enforcement_points (
                id TEXT PRIMARY KEY,
                source_code TEXT NOT NULL,
                source_category TEXT NOT NULL,
                device_category TEXT NOT NULL CHECK (device_category IN ('RADAR', 'CAMERA', 'CONTROL')),
                device_subtype TEXT NOT NULL,
                paired_point_id TEXT,
                is_invive_zone INTEGER NOT NULL DEFAULT 0,
                road_code TEXT,
                kilometer_point_km REAL,
                speed_limit_kmh INTEGER,
                bearing_deg INTEGER,
                camera_purpose_note TEXT,
                control_scope_note TEXT,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                verification_status TEXT NOT NULL,
                lifecycle_status TEXT NOT NULL,
                confidence_score REAL NOT NULL,
                updated_at TEXT NOT NULL,
                is_demo_reference INTEGER NOT NULL DEFAULT 0,
                synthetic INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS incidents (
                id TEXT PRIMARY KEY,
                source_code TEXT NOT NULL,
                source_category TEXT NOT NULL,
                incident_type TEXT NOT NULL,
                severity TEXT NOT NULL,
                title_es TEXT NOT NULL,
                description_es TEXT,
                road_code TEXT,
                aemet_level TEXT,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                valid_from TEXT NOT NULL,
                valid_to TEXT,
                verification_status TEXT NOT NULL,
                lifecycle_status TEXT NOT NULL,
                confidence_score REAL NOT NULL,
                updated_at TEXT NOT NULL,
                is_demo_reference INTEGER NOT NULL DEFAULT 0,
                synthetic INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS user_reputation (
                user_id TEXT PRIMARY KEY,
                reputation_score REAL NOT NULL DEFAULT 0.500,
                accurate_count INTEGER NOT NULL DEFAULT 0,
                rejected_count INTEGER NOT NULL DEFAULT 0,
                consistency_streak INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS user_settings (
                user_id TEXT PRIMARY KEY,
                language_code TEXT NOT NULL DEFAULT 'es-ES',
                alert_audio_mode TEXT NOT NULL DEFAULT 'FULL_VOICE',
                bluetooth_channel TEXT NOT NULL DEFAULT 'A2DP_DUCKING',
                speed_margin_kmh INTEGER NOT NULL DEFAULT 0 CHECK (speed_margin_kmh IN (0, 3, 5, 10, 15)),
                radar_alert_distance_m INTEGER,
                show_inferred_layers INTEGER NOT NULL DEFAULT 1,
                show_generic_rgc_hint INTEGER NOT NULL DEFAULT 0,
                collect_trip_stats INTEGER NOT NULL DEFAULT 0,
                country_override TEXT,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS community_reports (
                id TEXT PRIMARY KEY,
                user_id TEXT,
                idempotency_key TEXT NOT NULL UNIQUE,
                report_category TEXT NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                bearing_deg INTEGER,
                reporter_speed_kmh REAL,
                note_es TEXT,
                positive_weight REAL NOT NULL DEFAULT 0.0,
                negative_weight REAL NOT NULL DEFAULT 0.0,
                verification_status TEXT NOT NULL,
                lifecycle_status TEXT NOT NULL,
                confidence_score REAL NOT NULL,
                confidence_breakdown_json TEXT NOT NULL,
                created_at TEXT NOT NULL,
                expires_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS report_confirmations (
                id TEXT PRIMARY KEY,
                target_id TEXT NOT NULL,
                target_type TEXT NOT NULL,
                user_id TEXT,
                idempotency_key TEXT NOT NULL UNIQUE,
                vote TEXT NOT NULL CHECK (vote IN ('STILL_PRESENT', 'RESOLVED', 'INCORRECT_LOCATION')),
                voter_lat REAL NOT NULL,
                voter_lon REAL NOT NULL,
                distance_to_target_m INTEGER NOT NULL,
                user_weight REAL NOT NULL,
                created_at TEXT NOT NULL
            );

            CREATE UNIQUE INDEX IF NOT EXISTS uq_conf_user_target
            ON report_confirmations(user_id, target_id)
            WHERE user_id IS NOT NULL;

            CREATE TABLE IF NOT EXISTS offline_regions (
                region_code TEXT PRIMARY KEY,
                name_es TEXT NOT NULL,
                package_version TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                sha256_checksum TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                includes_routing_tiles INTEGER NOT NULL DEFAULT 1,
                includes_vector_tiles INTEGER NOT NULL DEFAULT 1,
                includes_signs_sqlite INTEGER NOT NULL DEFAULT 1,
                is_demo_reference INTEGER NOT NULL DEFAULT 0,
                synthetic INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS road_nodes (
                id TEXT PRIMARY KEY,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                elevation_m REAL,
                is_roundabout INTEGER NOT NULL DEFAULT 0,
                is_traffic_signal INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS road_edges (
                id TEXT PRIMARY KEY,
                from_node TEXT NOT NULL,
                to_node TEXT NOT NULL,
                name TEXT NOT NULL,
                road_ref TEXT,
                highway TEXT NOT NULL,
                oneway INTEGER NOT NULL DEFAULT 0,
                maxspeed_kmh INTEGER,
                speed_limit_kind TEXT NOT NULL DEFAULT 'UNKNOWN',
                lanes INTEGER,
                toll INTEGER NOT NULL DEFAULT 0,
                ferry INTEGER NOT NULL DEFAULT 0,
                maxheight_m REAL,
                maxweight_t REAL,
                maxwidth_m REAL,
                zbe_zone TEXT,
                zbe_min_badge TEXT,
                tunnel INTEGER NOT NULL DEFAULT 0,
                bridge INTEGER NOT NULL DEFAULT 0,
                is_roundabout INTEGER NOT NULL DEFAULT 0,
                is_urban INTEGER NOT NULL DEFAULT 0,
                slope_pct REAL,
                curvature REAL,
                length_m REAL,
                mid_lat REAL,
                mid_lon REAL
            );

            CREATE TABLE IF NOT EXISTS services_pois (
                id TEXT PRIMARY KEY,
                category TEXT NOT NULL,
                name_es TEXT NOT NULL,
                road_code TEXT,
                address_es TEXT,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                open_24h INTEGER NOT NULL DEFAULT 0,
                ev_connectors_json TEXT,
                power_kw REAL,
                has_live_price_feed INTEGER NOT NULL DEFAULT 0,
                fuel_price_eur_l REAL,
                has_live_availability_feed INTEGER NOT NULL DEFAULT 0,
                available_spots INTEGER,
                is_demo_reference INTEGER NOT NULL DEFAULT 0,
                synthetic INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS favorites (
                id TEXT PRIMARY KEY,
                user_id TEXT NOT NULL,
                label TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT 'CUSTOM',
                address_text TEXT,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS vehicles (
                id TEXT PRIMARY KEY,
                user_id TEXT NOT NULL,
                alias TEXT NOT NULL,
                vehicle_type TEXT NOT NULL DEFAULT 'CAR',
                height_m REAL,
                width_m REAL,
                weight_t REAL,
                zbe_badge TEXT NOT NULL DEFAULT 'NONE',
                is_default INTEGER NOT NULL DEFAULT 0,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS idempotency_keys (
                endpoint TEXT NOT NULL,
                idempotency_key TEXT NOT NULL,
                request_hash TEXT NOT NULL,
                status_code INTEGER NOT NULL,
                response_json TEXT NOT NULL,
                created_at TEXT NOT NULL,
                PRIMARY KEY (endpoint, idempotency_key)
            );

            CREATE TABLE IF NOT EXISTS audit_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                event_type TEXT NOT NULL,
                target_id TEXT,
                detail_json TEXT NOT NULL,
                created_at TEXT NOT NULL
            );
            """
        )
        self._conn.commit()

    def _load_reference_catalog_if_empty(self, path: Path) -> None:
        if not path.exists():
            return
        cur = self._conn.execute("SELECT COUNT(*) FROM traffic_signs")
        if cur.fetchone()[0] > 0:
            return

        data = json.loads(path.read_text(encoding="utf-8"))
        for sign in data.get("traffic_signs", []):
            self._insert_sign_row(sign)

        for enf in data.get("enforcement_points", []):
            self._insert_enforcement_row(enf)

        for inc in data.get("incidents", []):
            self._insert_incident_row(inc)

        for reg in data.get("offline_regions", []):
            self._conn.execute(
                """
                INSERT OR IGNORE INTO offline_regions (
                    region_code, name_es, package_version, size_bytes, sha256_checksum,
                    updated_at, includes_routing_tiles, includes_vector_tiles,
                    includes_signs_sqlite, is_demo_reference, synthetic
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    reg["region_code"],
                    reg["name_es"],
                    reg["package_version"],
                    reg["size_bytes"],
                    reg["sha256_checksum"],
                    reg["updated_at"],
                    int(bool(reg.get("includes_routing_tiles", True))),
                    int(bool(reg.get("includes_vector_tiles", True))),
                    int(bool(reg.get("includes_signs_sqlite", True))),
                    int(bool(reg.get("is_demo_reference", False))),
                    int(bool(reg.get("synthetic", False))),
                ),
            )

        graph = data.get("road_graph") or {}
        for nd in graph.get("nodes", []):
            self._insert_node_row(nd)
        for ed in graph.get("edges", []):
            self._insert_edge_row(ed)

        for poi in data.get("services_pois", []):
            self._conn.execute(
                """
                INSERT OR IGNORE INTO services_pois (
                    id, category, name_es, road_code, address_es, lat, lon, open_24h,
                    ev_connectors_json, power_kw, has_live_price_feed, fuel_price_eur_l,
                    has_live_availability_feed, available_spots, is_demo_reference, synthetic
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    poi["id"],
                    poi["category"],
                    poi["name_es"],
                    poi.get("road_code"),
                    poi.get("address_es"),
                    poi["lat"],
                    poi["lon"],
                    int(bool(poi.get("open_24h", False))),
                    json.dumps(poi.get("ev_connectors") or []),
                    poi.get("power_kw"),
                    int(bool(poi.get("has_live_price_feed", False))),
                    poi.get("fuel_price_eur_l"),
                    int(bool(poi.get("has_live_availability_feed", False))),
                    poi.get("available_spots"),
                    int(bool(poi.get("is_demo_reference", False))),
                    int(bool(poi.get("synthetic", False))),
                ),
            )
        self._conn.commit()

    def _insert_sign_row(self, sign: dict[str, Any]) -> None:
        self._conn.execute(
            """
            INSERT OR REPLACE INTO traffic_signs (
                id, source_code, source_category, es_sign_code, sign_category, osm_highway_tag,
                maxspeed_kmh, speed_limit_kind, road_way_ref, lat, lon, bearing_deg,
                verification_status, lifecycle_status, confidence_score, updated_at,
                is_demo_reference, synthetic
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                sign["id"],
                sign["source_code"],
                sign["source_category"],
                sign["es_sign_code"],
                sign["sign_category"],
                sign.get("osm_highway_tag"),
                sign.get("maxspeed_kmh"),
                sign["speed_limit_kind"],
                sign.get("road_way_ref"),
                sign["lat"],
                sign["lon"],
                sign.get("bearing_deg"),
                sign["verification_status"],
                sign["lifecycle_status"],
                sign["confidence_score"],
                sign["updated_at"],
                int(bool(sign.get("is_demo_reference", False))),
                int(bool(sign.get("synthetic", False))),
            ),
        )

    def _insert_enforcement_row(self, enf: dict[str, Any]) -> None:
        self._conn.execute(
            """
            INSERT OR REPLACE INTO enforcement_points (
                id, source_code, source_category, device_category, device_subtype, paired_point_id,
                is_invive_zone, road_code, kilometer_point_km, speed_limit_kmh, bearing_deg,
                camera_purpose_note, control_scope_note, lat, lon, verification_status,
                lifecycle_status, confidence_score, updated_at, is_demo_reference, synthetic
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                enf["id"],
                enf["source_code"],
                enf["source_category"],
                enf["device_category"],
                enf["device_subtype"],
                enf.get("paired_point_id"),
                int(bool(enf.get("is_invive_zone", False))),
                enf.get("road_code"),
                enf.get("kilometer_point_km"),
                enf.get("speed_limit_kmh"),
                enf.get("bearing_deg"),
                enf.get("camera_purpose_note"),
                enf.get("control_scope_note"),
                enf["lat"],
                enf["lon"],
                enf["verification_status"],
                enf["lifecycle_status"],
                enf["confidence_score"],
                enf["updated_at"],
                int(bool(enf.get("is_demo_reference", False))),
                int(bool(enf.get("synthetic", False))),
            ),
        )

    def _insert_incident_row(self, inc: dict[str, Any]) -> None:
        self._conn.execute(
            """
            INSERT OR REPLACE INTO incidents (
                id, source_code, source_category, incident_type, severity, title_es,
                description_es, road_code, aemet_level, lat, lon, valid_from, valid_to,
                verification_status, lifecycle_status, confidence_score, updated_at,
                is_demo_reference, synthetic
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                inc["id"],
                inc["source_code"],
                inc["source_category"],
                inc["incident_type"],
                inc["severity"],
                inc["title_es"],
                inc.get("description_es"),
                inc.get("road_code"),
                inc.get("aemet_level"),
                inc["lat"],
                inc["lon"],
                inc["valid_from"],
                inc.get("valid_to"),
                inc["verification_status"],
                inc["lifecycle_status"],
                inc["confidence_score"],
                inc["updated_at"],
                int(bool(inc.get("is_demo_reference", False))),
                int(bool(inc.get("synthetic", False))),
            ),
        )

    def _insert_node_row(self, nd: dict[str, Any]) -> None:
        self._conn.execute(
            """
            INSERT OR REPLACE INTO road_nodes (id, lat, lon, elevation_m, is_roundabout, is_traffic_signal)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            (
                nd["id"],
                nd["lat"],
                nd["lon"],
                nd.get("elevation_m"),
                int(bool(nd.get("is_roundabout", False))),
                int(bool(nd.get("is_traffic_signal", False))),
            ),
        )

    def _insert_edge_row(self, ed: dict[str, Any]) -> None:
        self._conn.execute(
            """
            INSERT OR REPLACE INTO road_edges (
                id, from_node, to_node, name, road_ref, highway, oneway, maxspeed_kmh,
                speed_limit_kind, lanes, toll, ferry, maxheight_m, maxweight_t, maxwidth_m,
                zbe_zone, zbe_min_badge, tunnel, bridge, is_roundabout, is_urban,
                slope_pct, curvature, length_m, mid_lat, mid_lon
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                ed["id"],
                ed["from_node"],
                ed["to_node"],
                ed["name"],
                ed.get("road_ref"),
                ed["highway"],
                int(bool(ed.get("oneway", False))),
                ed.get("maxspeed_kmh"),
                ed.get("speed_limit_kind", "UNKNOWN"),
                ed.get("lanes"),
                int(bool(ed.get("toll", False))),
                int(bool(ed.get("ferry", False))),
                ed.get("maxheight_m"),
                ed.get("maxweight_t"),
                ed.get("maxwidth_m"),
                ed.get("zbe_zone"),
                ed.get("zbe_min_badge"),
                int(bool(ed.get("tunnel", False))),
                int(bool(ed.get("bridge", False))),
                int(bool(ed.get("is_roundabout", False))),
                int(bool(ed.get("is_urban", False))),
                ed.get("slope_pct"),
                ed.get("curvature"),
                ed.get("length_m"),
                ed.get("mid_lat"),
                ed.get("mid_lon"),
            ),
        )

    def _refresh_in_memory_engines(self) -> None:
        with self._lock:
            nodes = [
                {
                    "id": r["id"],
                    "lat": r["lat"],
                    "lon": r["lon"],
                    "elevation_m": r["elevation_m"],
                    "is_roundabout": bool(r["is_roundabout"]),
                    "is_traffic_signal": bool(r["is_traffic_signal"]),
                }
                for r in self._conn.execute("SELECT * FROM road_nodes").fetchall()
            ]
            edges = [
                {
                    "id": r["id"],
                    "from_node": r["from_node"],
                    "to_node": r["to_node"],
                    "name": r["name"],
                    "road_ref": r["road_ref"],
                    "highway": r["highway"],
                    "oneway": bool(r["oneway"]),
                    "maxspeed_kmh": r["maxspeed_kmh"],
                    "speed_limit_kind": r["speed_limit_kind"],
                    "lanes": r["lanes"],
                    "toll": bool(r["toll"]),
                    "ferry": bool(r["ferry"]),
                    "maxheight_m": r["maxheight_m"],
                    "maxweight_t": r["maxweight_t"],
                    "maxwidth_m": r["maxwidth_m"],
                    "zbe_zone": r["zbe_zone"],
                    "zbe_min_badge": r["zbe_min_badge"],
                    "tunnel": bool(r["tunnel"]),
                    "bridge": bool(r["bridge"]),
                    "is_roundabout": bool(r["is_roundabout"]),
                    "is_urban": bool(r["is_urban"]),
                    "slope_pct": r["slope_pct"],
                    "curvature": r["curvature"],
                    "length_m": r["length_m"],
                    "mid_lat": r["mid_lat"],
                    "mid_lon": r["mid_lon"],
                }
                for r in self._conn.execute("SELECT * FROM road_edges").fetchall()
            ]
            signs = [self._row_to_sign(r) for r in self._conn.execute("SELECT * FROM traffic_signs").fetchall()]
            enfs = [self._row_to_enforcement(r) for r in self._conn.execute("SELECT * FROM enforcement_points").fetchall()]
            pois = [self._row_to_poi(r) for r in self._conn.execute("SELECT * FROM services_pois").fetchall()]

        self.router.load_graph(nodes, edges)
        self.offline_builder = OfflinePackageBuilder(
            signs=signs,
            enforcement_points=enfs,
            pois=pois,
            road_nodes=nodes,
            road_edges=edges,
        )

    def _row_to_sign(self, row: sqlite3.Row) -> dict[str, Any]:
        return {
            "id": row["id"],
            "source_code": row["source_code"],
            "source_category": row["source_category"],
            "es_sign_code": row["es_sign_code"],
            "sign_category": row["sign_category"],
            "osm_highway_tag": row["osm_highway_tag"],
            "maxspeed_kmh": row["maxspeed_kmh"],
            "speed_limit_kind": row["speed_limit_kind"],
            "road_way_ref": row["road_way_ref"],
            "lat": row["lat"],
            "lon": row["lon"],
            "bearing_deg": row["bearing_deg"],
            "verification_status": row["verification_status"],
            "lifecycle_status": row["lifecycle_status"],
            "confidence_score": row["confidence_score"],
            "updated_at": row["updated_at"],
            "is_demo_reference": bool(row["is_demo_reference"]),
            "synthetic": bool(row["synthetic"]),
        }

    def _row_to_enforcement(self, row: sqlite3.Row) -> dict[str, Any]:
        return {
            "id": row["id"],
            "source_code": row["source_code"],
            "source_category": row["source_category"],
            "device_category": row["device_category"],
            "device_subtype": row["device_subtype"],
            "paired_point_id": row["paired_point_id"],
            "is_invive_zone": bool(row["is_invive_zone"]),
            "road_code": row["road_code"],
            "kilometer_point_km": row["kilometer_point_km"],
            "speed_limit_kmh": row["speed_limit_kmh"],
            "bearing_deg": row["bearing_deg"],
            "camera_purpose_note": row["camera_purpose_note"],
            "control_scope_note": row["control_scope_note"],
            "lat": row["lat"],
            "lon": row["lon"],
            "verification_status": row["verification_status"],
            "lifecycle_status": row["lifecycle_status"],
            "confidence_score": row["confidence_score"],
            "updated_at": row["updated_at"],
            "is_demo_reference": bool(row["is_demo_reference"]),
            "synthetic": bool(row["synthetic"]),
        }

    def _row_to_incident(self, row: sqlite3.Row) -> dict[str, Any]:
        return {
            "id": row["id"],
            "source_code": row["source_code"],
            "source_category": row["source_category"],
            "incident_type": row["incident_type"],
            "severity": row["severity"],
            "title_es": row["title_es"],
            "description_es": row["description_es"],
            "road_code": row["road_code"],
            "aemet_level": row["aemet_level"],
            "lat": row["lat"],
            "lon": row["lon"],
            "valid_from": row["valid_from"],
            "valid_to": row["valid_to"],
            "verification_status": row["verification_status"],
            "lifecycle_status": row["lifecycle_status"],
            "confidence_score": row["confidence_score"],
            "updated_at": row["updated_at"],
            "is_demo_reference": bool(row["is_demo_reference"]),
            "synthetic": bool(row["synthetic"]),
        }

    def _row_to_poi(self, row: sqlite3.Row) -> dict[str, Any]:
        return sanitize_poi_record(
            {
                "id": row["id"],
                "category": row["category"],
                "name_es": row["name_es"],
                "road_code": row["road_code"],
                "address_es": row["address_es"],
                "lat": row["lat"],
                "lon": row["lon"],
                "open_24h": bool(row["open_24h"]),
                "ev_connectors": json.loads(row["ev_connectors_json"] or "[]"),
                "power_kw": row["power_kw"],
                "has_live_price_feed": bool(row["has_live_price_feed"]),
                "fuel_price_eur_l": row["fuel_price_eur_l"],
                "has_live_availability_feed": bool(row["has_live_availability_feed"]),
                "available_spots": row["available_spots"],
                "is_demo_reference": bool(row["is_demo_reference"]),
                "synthetic": bool(row["synthetic"]),
            }
        )

    def query_signs_nearby(
        self,
        lat: float,
        lon: float,
        radius_m: float = 1500.0,
        *,
        bearing_deg: float | None = None,
        max_lateral_m: float = 40.0,
        max_bearing_diff_deg: float = 45.0,
    ) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM traffic_signs WHERE lifecycle_status IN ('ACTIVE', 'TEMPORARY')"
            ).fetchall()
            items = [self._row_to_sign(r) for r in rows]

        if self.real_data:
            items = [
                item
                for item in items
                if not (item.get("is_demo_reference") or item.get("synthetic"))
            ]
            try:
                items.extend(overpass_signs(lat, lon, radius_m=min(radius_m, 3000.0)))
            except Exception:
                pass

        merged = {str(item.get("id")): item for item in items}
        return filter_points_in_corridor(
            list(merged.values()),
            user_lat=lat,
            user_lon=lon,
            radius_m=radius_m,
            user_bearing_deg=bearing_deg,
            max_lateral_m=max_lateral_m,
            max_bearing_diff_deg=max_bearing_diff_deg,
        )

    def _apply_geo_compliance(
        self,
        items: list[dict[str, Any]],
        country: GeoComplianceCountry,
    ) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        if country == GeoComplianceCountry.ES:
            return items, {
                "country": "ES",
                "compliance_mode": "ES_AVISADOR_LEGAL",
                "alerts_disabled": False,
                "purged": False,
                "legal_notice_es": "Avisador legal conforme al art. 13.6 LTSV. La señalización física prevalece siempre.",
            }

        if country == GeoComplianceCountry.FR:
            transformed: list[dict[str, Any]] = []
            for item in items:
                if item["device_category"] == EnforcementCategory.RADAR.value:
                    limit = item.get("speed_limit_kmh") or 90
                    zone_radius = 300 if limit <= 50 else (2000 if limit <= 90 else 4000)
                    digest = int(hashlib.sha256(item["id"].encode("utf-8")).hexdigest()[:8], 16)
                    jitter_lat = ((digest % 200) - 100) * 0.00001
                    jitter_lon = (((digest >> 8) % 200) - 100) * 0.00001
                    zone = dict(item)
                    zone["device_subtype"] = "FR_ZONE_DE_DANGER"
                    zone["lat"] = round(float(item["lat"]) + jitter_lat, 4)
                    zone["lon"] = round(float(item["lon"]) + jitter_lon, 4)
                    zone["zone_radius_m"] = zone_radius
                    zone["exact_pin_suppressed"] = True
                    transformed.append(zone)
                else:
                    transformed.append(item)
            return transformed, {
                "country": "FR",
                "compliance_mode": "FR_ZONES_DE_DANGER",
                "alerts_disabled": False,
                "purged": False,
                "legal_notice_es": "Modo Francia (Décret 2012-3): ubicación puntual de radares reemplazada por Zones de danger.",
            }

        if country == GeoComplianceCountry.DE:
            return [], {
                "country": "DE",
                "compliance_mode": "DE_DISABLED_STVO_23_1C",
                "alerts_disabled": True,
                "purged": False,
                "legal_notice_es": "Modo Alemania (StVO § 23 Abs. 1c): alertas de radares desactivadas automáticamente.",
            }

        return [], {
            "country": "CH",
            "compliance_mode": "CH_PURGED_SVG_57B",
            "alerts_disabled": True,
            "purged": True,
            "legal_notice_es": "Modo Suiza (SVG Art. 57b): capa de radares purgada y desactivada por normativa local.",
        }

    def query_enforcement_nearby(
        self,
        lat: float,
        lon: float,
        radius_m: float = 1500.0,
        *,
        bearing_deg: float | None = None,
        country: GeoComplianceCountry = GeoComplianceCountry.ES,
        device_category: EnforcementCategory | None = None,
        max_lateral_m: float = 35.0,
        max_bearing_diff_deg: float = 45.0,
    ) -> dict[str, Any]:
        if country in (GeoComplianceCountry.DE, GeoComplianceCountry.CH):
            compliant_items, meta = self._apply_geo_compliance([], country)
            return {"items": compliant_items, "count": 0, **meta}

        with self._lock:
            query = "SELECT * FROM enforcement_points WHERE lifecycle_status IN ('ACTIVE', 'TEMPORARY')"
            params: list[Any] = []
            if device_category is not None:
                query += " AND device_category = ?"
                params.append(device_category.value)
            rows = self._conn.execute(query, params).fetchall()
            items = [self._row_to_enforcement(r) for r in rows]

            if device_category in (None, EnforcementCategory.RADAR):
                rep_rows = self._conn.execute(
                    """
                    SELECT * FROM community_reports
                    WHERE report_category = 'MOBILE_RADAR'
                      AND verification_status IN ('VERIFIED', 'PENDING')
                      AND lifecycle_status IN ('ACTIVE', 'TEMPORARY')
                    """
                ).fetchall()
                for rr in rep_rows:
                    items.append(
                        {
                            "id": rr["id"],
                            "source_code": "COMMUNITY",
                            "source_category": SourceCategory.COMMUNITY.value,
                            "device_category": EnforcementCategory.RADAR.value,
                            "device_subtype": "RADAR_MOBILE_REPORTED",
                            "paired_point_id": None,
                            "is_invive_zone": False,
                            "road_code": None,
                            "kilometer_point_km": None,
                            "speed_limit_kmh": None,
                            "bearing_deg": rr["bearing_deg"],
                            "camera_purpose_note": None,
                            "control_scope_note": None,
                            "lat": rr["lat"],
                            "lon": rr["lon"],
                            "verification_status": rr["verification_status"],
                            "lifecycle_status": rr["lifecycle_status"],
                            "confidence_score": rr["confidence_score"],
                            "updated_at": rr["updated_at"],
                            "is_demo_reference": False,
                            "synthetic": False,
                        }
                    )

        if self.real_data:
            items = [
                item
                for item in items
                if not (item.get("is_demo_reference") or item.get("synthetic"))
            ]

        filtered = filter_points_in_corridor(
            items,
            user_lat=lat,
            user_lon=lon,
            radius_m=radius_m,
            user_bearing_deg=bearing_deg,
            max_lateral_m=max_lateral_m,
            max_bearing_diff_deg=max_bearing_diff_deg,
        )
        compliant_items, meta = self._apply_geo_compliance(filtered, country)
        return {"items": compliant_items, "count": len(compliant_items), **meta}

    def query_incidents_nearby(
        self,
        lat: float,
        lon: float,
        radius_m: float = 5000.0,
        *,
        now: datetime | None = None,
    ) -> list[dict[str, Any]]:
        with self._lock:
            inc_rows = self._conn.execute(
                "SELECT * FROM incidents WHERE lifecycle_status IN ('ACTIVE', 'TEMPORARY')"
            ).fetchall()
            items = [self._row_to_incident(r) for r in inc_rows]

            rep_rows = self._conn.execute(
                """
                SELECT * FROM community_reports
                WHERE report_category <> 'MOBILE_RADAR'
                  AND verification_status IN ('VERIFIED', 'PENDING')
                  AND lifecycle_status IN ('ACTIVE', 'TEMPORARY')
                """
            ).fetchall()
            for rr in rep_rows:
                items.append(
                    {
                        "id": rr["id"],
                        "source_code": "COMMUNITY",
                        "source_category": SourceCategory.COMMUNITY.value,
                        "incident_type": rr["report_category"],
                        "severity": "MEDIUM",
                        "title_es": f"Alerta comunitaria: {rr['report_category']}",
                        "description_es": rr["note_es"],
                        "road_code": None,
                        "aemet_level": None,
                        "lat": rr["lat"],
                        "lon": rr["lon"],
                        "valid_from": rr["created_at"],
                        "valid_to": rr["expires_at"],
                        "verification_status": rr["verification_status"],
                        "lifecycle_status": rr["lifecycle_status"],
                        "confidence_score": rr["confidence_score"],
                        "updated_at": rr["updated_at"],
                        "is_demo_reference": False,
                        "synthetic": False,
                    }
                )

        expired = expire_stale_incidents(items, now=now)
        if expired:
            with self._lock:
                for eid in expired:
                    self._conn.execute(
                        "UPDATE incidents SET verification_status='EXPIRED', lifecycle_status='ARCHIVED' WHERE id=?",
                        (eid,),
                    )
                    self._conn.execute(
                        "UPDATE community_reports SET verification_status='EXPIRED', lifecycle_status='ARCHIVED' WHERE id=?",
                        (eid,),
                    )
                self._conn.commit()

        active_items = [it for it in items if it["verification_status"] not in ("EXPIRED", "REJECTED")]
        return filter_points_in_corridor(
            active_items,
            user_lat=lat,
            user_lon=lon,
            radius_m=radius_m,
            user_bearing_deg=None,
            max_lateral_m=None,
        )

    def _get_or_init_user_reputation(self, user_id: str) -> sqlite3.Row:
        row = self._conn.execute("SELECT * FROM user_reputation WHERE user_id = ?", (user_id,)).fetchone()
        if row is not None:
            return row
        now_iso = utc_now_iso()
        self._conn.execute(
            """
            INSERT INTO user_reputation (user_id, reputation_score, accurate_count, rejected_count, consistency_streak, updated_at)
            VALUES (?, 0.500, 0, 0, 0, ?)
            """,
            (user_id, now_iso),
        )
        return self._conn.execute("SELECT * FROM user_reputation WHERE user_id = ?", (user_id,)).fetchone()

    def create_report(
        self,
        *,
        payload: dict[str, Any],
        idempotency_key: str,
    ) -> tuple[int, dict[str, Any]]:
        if not idempotency_key or len(idempotency_key) < 8:
            raise ValidationError("La cabecera Idempotency-Key es obligatoria (mínimo 8 caracteres).", "MISSING_IDEMPOTENCY_KEY")

        req_hash = _canonical_hash(payload)
        with self._lock:
            existing_idem = self._conn.execute(
                "SELECT request_hash, status_code, response_json FROM idempotency_keys WHERE endpoint = 'POST:/v1/reports' AND idempotency_key = ?",
                (idempotency_key,),
            ).fetchone()
            if existing_idem is not None:
                if existing_idem["request_hash"] != req_hash:
                    raise IdempotencyConflictError()
                return int(existing_idem["status_code"]), json.loads(existing_idem["response_json"])

            category = str(payload.get("report_category") or "").strip().upper()
            note_es = payload.get("note_es")

            if category in FORBIDDEN_REPORT_CATEGORIES:
                raise LegalComplianceError(
                    f"La categoría '{category}' está legalmente prohibida en España (LO 4/2015 art. 36.23).",
                    error_code="LEGAL_CATEGORY_FORBIDDEN",
                )
            if note_es and FORBIDDEN_LEXICAL_PATTERN.search(str(note_es)):
                raise LegalComplianceError(
                    "El texto contiene referencias prohibidas a controles policiales, alcohol o drogas.",
                    error_code="LEGAL_CONTENT_FORBIDDEN",
                )
            if category not in ALLOWED_COMMUNITY_REPORT_CATEGORIES:
                raise ValidationError(
                    f"Categoría de reporte no soportada: '{category}'. Permitidas: {sorted(ALLOWED_COMMUNITY_REPORT_CATEGORIES)}",
                    "INVALID_REPORT_CATEGORY",
                )

            try:
                lat = float(payload["lat"])
                lon = float(payload["lon"])
            except (KeyError, TypeError, ValueError) as exc:
                raise ValidationError("Coordenadas lat/lon obligatorias y válidas.", "INVALID_COORDINATES") from exc
            if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
                raise ValidationError("Coordenadas fuera de rango WGS84.", "INVALID_COORDINATES")

            bearing_deg = int(payload["bearing_deg"]) if payload.get("bearing_deg") is not None else None
            if bearing_deg is not None and not (0 <= bearing_deg <= 359):
                raise ValidationError("bearing_deg debe estar en [0, 359].", "INVALID_BEARING")

            user_id = str(payload.get("user_id") or "anonymous-driver")
            captured_dt = parse_iso_utc(payload.get("captured_at")) or datetime.now(timezone.utc)
            captured_iso = captured_dt.isoformat().replace("+00:00", "Z")

            rep_row = self._get_or_init_user_reputation(user_id)
            user_rep = float(rep_row["reputation_score"])

            recent_rows = self._conn.execute(
                "SELECT id, report_category, lat, lon, bearing_deg, created_at FROM community_reports WHERE user_id = ? ORDER BY created_at DESC LIMIT 20",
                (user_id,),
            ).fetchall()
            user_recent = [dict(r) for r in recent_rows]

            active_rows = self._conn.execute(
                """
                SELECT id, report_category, lat, lon, bearing_deg FROM community_reports
                WHERE verification_status IN ('VERIFIED', 'PENDING') AND lifecycle_status IN ('ACTIVE', 'TEMPORARY')
                """
            ).fetchall()
            active_items = [dict(r) for r in active_rows]

            spam_check = detect_spam_or_duplicate(
                lat=lat,
                lon=lon,
                report_category=category,
                bearing_deg=bearing_deg,
                captured_at=captured_dt,
                existing_active_items=active_items,
                user_recent_reports=user_recent,
            )
            if not spam_check.allowed:
                raise ValidationError(spam_check.detail_es or "Reporte rechazado por anti-abuso.", spam_check.reason_code or "ANTI_ABUSE")

            if spam_check.is_duplicate and spam_check.duplicate_target_id:
                target_id = spam_check.duplicate_target_id
                target_row = self._conn.execute("SELECT * FROM community_reports WHERE id = ?", (target_id,)).fetchone()
                if target_row is not None:
                    new_pos = float(target_row["positive_weight"]) + max(0.3, user_rep)
                    created_dt = parse_iso_utc(target_row["created_at"]) or captured_dt
                    age_s = max(0.0, (captured_dt - created_dt).total_seconds())
                    breakdown, new_status = evaluate_trust(
                        source_category=SourceCategory.COMMUNITY,
                        user_reputation=user_rep,
                        age_seconds=age_s,
                        half_life_seconds=DEFAULT_HALF_LIFE_EPHEMERAL_S,
                        positive_weight=new_pos,
                        negative_weight=float(target_row["negative_weight"]),
                        angular_diff_deg=0.0,
                        now=captured_dt,
                        valid_from=created_dt,
                        valid_to=parse_iso_utc(target_row["expires_at"]),
                    )
                    self._conn.execute(
                        """
                        UPDATE community_reports
                        SET positive_weight = ?, verification_status = ?, confidence_score = ?,
                            confidence_breakdown_json = ?, updated_at = ?
                        WHERE id = ?
                        """,
                        (
                            new_pos,
                            new_status.value,
                            breakdown.total_score,
                            json.dumps(breakdown.to_dict()),
                            captured_iso,
                            target_id,
                        ),
                    )
                    resp_dup = {
                        "report_id": target_id,
                        "moderation_status": "MERGED",
                        "verification_status": new_status.value,
                        "confidence_score": breakdown.total_score,
                        "confidence_breakdown": breakdown.to_dict(),
                        "expires_at": target_row["expires_at"],
                        "is_duplicate_merged": True,
                    }
                    self._store_idempotency("POST:/v1/reports", idempotency_key, req_hash, 201, resp_dup)
                    self._conn.commit()
                    self.realtime.publish("report.updated", resp_dup, lat=lat, lon=lon, ttl_seconds=7200)
                    return 201, resp_dup

            breakdown, ver_status = evaluate_trust(
                source_category=SourceCategory.COMMUNITY,
                user_reputation=user_rep,
                age_seconds=0.0,
                half_life_seconds=DEFAULT_HALF_LIFE_EPHEMERAL_S,
                positive_weight=0.0,
                negative_weight=0.0,
                angular_diff_deg=0.0,
                now=captured_dt,
                valid_from=captured_dt,
                valid_to=captured_dt + timedelta(hours=2),
                error_count=int(rep_row["rejected_count"]),
                total_count=int(rep_row["accurate_count"]) + int(rep_row["rejected_count"]),
            )
            report_id = str(uuid.uuid4())
            expires_iso = (captured_dt + timedelta(hours=2)).isoformat().replace("+00:00", "Z")
            self._conn.execute(
                """
                INSERT INTO community_reports (
                    id, user_id, idempotency_key, report_category, lat, lon, bearing_deg,
                    reporter_speed_kmh, note_es, positive_weight, negative_weight,
                    verification_status, lifecycle_status, confidence_score,
                    confidence_breakdown_json, created_at, expires_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0.0, 0.0, ?, 'TEMPORARY', ?, ?, ?, ?, ?)
                """,
                (
                    report_id,
                    user_id,
                    idempotency_key,
                    category,
                    lat,
                    lon,
                    bearing_deg,
                    payload.get("reporter_speed_kmh"),
                    note_es,
                    ver_status.value,
                    breakdown.total_score,
                    json.dumps(breakdown.to_dict()),
                    captured_iso,
                    expires_iso,
                    captured_iso,
                ),
            )
            response = {
                "report_id": report_id,
                "report_category": category,
                "moderation_status": "OPEN",
                "verification_status": ver_status.value,
                "confidence_score": breakdown.total_score,
                "confidence_breakdown": breakdown.to_dict(),
                "expires_at": expires_iso,
                "is_duplicate_merged": False,
            }
            self._store_idempotency("POST:/v1/reports", idempotency_key, req_hash, 201, response)
            self._conn.commit()
            self.realtime.publish(
                "report.created",
                {"report_id": report_id, "report_category": category, "lat": lat, "lon": lon, "confidence_score": breakdown.total_score},
                lat=lat,
                lon=lon,
                ttl_seconds=7200,
            )
            return 201, response

    def confirm_report(
        self,
        *,
        report_id: str,
        payload: dict[str, Any],
        idempotency_key: str,
    ) -> tuple[int, dict[str, Any]]:
        if not idempotency_key or len(idempotency_key) < 8:
            raise ValidationError("La cabecera Idempotency-Key es obligatoria.", "MISSING_IDEMPOTENCY_KEY")

        req_hash = _canonical_hash({"report_id": report_id, **payload})
        endpoint_key = f"POST:/v1/reports/{report_id}/confirm"

        with self._lock:
            existing_idem = self._conn.execute(
                "SELECT request_hash, status_code, response_json FROM idempotency_keys WHERE endpoint = ? AND idempotency_key = ?",
                (endpoint_key, idempotency_key),
            ).fetchone()
            if existing_idem is not None:
                if existing_idem["request_hash"] != req_hash:
                    raise IdempotencyConflictError()
                return int(existing_idem["status_code"]), json.loads(existing_idem["response_json"])

            try:
                vote = ConfirmationVote(str(payload.get("vote") or "").upper())
            except ValueError as exc:
                raise ValidationError("Voto inválido. Permitidos: STILL_PRESENT, RESOLVED, INCORRECT_LOCATION.", "INVALID_VOTE") from exc

            try:
                voter_lat = float(payload["lat"])
                voter_lon = float(payload["lon"])
            except (KeyError, TypeError, ValueError) as exc:
                raise ValidationError("Ubicación del votante (lat/lon) obligatoria.", "INVALID_COORDINATES") from exc

            user_id = str(payload.get("user_id") or f"anon-{uuid.uuid4()}")
            captured_dt = parse_iso_utc(payload.get("captured_at")) or datetime.now(timezone.utc)
            captured_iso = captured_dt.isoformat().replace("+00:00", "Z")

            row = self._conn.execute("SELECT * FROM community_reports WHERE id = ?", (report_id,)).fetchone()
            target_type = "COMMUNITY_REPORT"
            if row is None:
                row = self._conn.execute("SELECT * FROM incidents WHERE id = ?", (report_id,)).fetchone()
                target_type = "INCIDENT"
            if row is None:
                raise NotFoundError(f"Reporte o incidencia '{report_id}' no encontrado.")

            dist_m = int(round(haversine_meters(voter_lat, voter_lon, float(row["lat"]), float(row["lon"]))))
            if dist_m > 1000:
                raise ValidationError(
                    f"Demasiado lejos ({dist_m} m > 1000 m) para confirmar el evento en sitio.",
                    "PROXIMITY_VALIDATION_FAILED",
                )

            dup_vote = self._conn.execute(
                "SELECT id FROM report_confirmations WHERE user_id = ? AND target_id = ?",
                (user_id, report_id),
            ).fetchone()
            if dup_vote is not None:
                raise ValidationError("El usuario ya votó sobre este elemento.", "DUPLICATE_VOTE")

            rep_row = self._get_or_init_user_reputation(user_id)
            voter_weight = max(0.25, float(rep_row["reputation_score"]))
            conf_id = str(uuid.uuid4())
            self._conn.execute(
                """
                INSERT INTO report_confirmations (
                    id, target_id, target_type, user_id, idempotency_key, vote,
                    voter_lat, voter_lon, distance_to_target_m, user_weight, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (conf_id, report_id, target_type, user_id, idempotency_key, vote.value, voter_lat, voter_lon, dist_m, voter_weight, captured_iso),
            )

            if target_type == "COMMUNITY_REPORT":
                pos_w = float(row["positive_weight"])
                neg_w = float(row["negative_weight"])
                if vote == ConfirmationVote.STILL_PRESENT:
                    pos_w += voter_weight
                else:
                    neg_w += voter_weight

                created_dt = parse_iso_utc(row["created_at"]) or captured_dt
                age_s = max(0.0, (captured_dt - created_dt).total_seconds())
                author_rep = 0.5
                if row["user_id"]:
                    arow = self._get_or_init_user_reputation(str(row["user_id"]))
                    author_rep = float(arow["reputation_score"])
                    if vote == ConfirmationVote.STILL_PRESENT:
                        new_acc = int(arow["accurate_count"]) + 1
                        new_streak = int(arow["consistency_streak"]) + 1
                        new_rep = update_user_reputation(
                            author_rep,
                            accurate=True,
                            consistency_streak=new_streak,
                            total_verified_events=new_acc,
                            total_rejected_events=int(arow["rejected_count"]),
                        )
                        self._conn.execute(
                            "UPDATE user_reputation SET reputation_score=?, accurate_count=?, consistency_streak=?, updated_at=? WHERE user_id=?",
                            (new_rep, new_acc, new_streak, captured_iso, str(row["user_id"])),
                        )
                    elif vote == ConfirmationVote.INCORRECT_LOCATION and neg_w > pos_w + 0.5:
                        new_rej = int(arow["rejected_count"]) + 1
                        new_rep = update_user_reputation(
                            author_rep,
                            accurate=False,
                            consistency_streak=0,
                            total_verified_events=int(arow["accurate_count"]),
                            total_rejected_events=new_rej,
                        )
                        self._conn.execute(
                            "UPDATE user_reputation SET reputation_score=?, rejected_count=?, consistency_streak=0, updated_at=? WHERE user_id=?",
                            (new_rep, new_rej, captured_iso, str(row["user_id"])),
                        )

                breakdown, new_status = evaluate_trust(
                    source_category=SourceCategory.COMMUNITY,
                    user_reputation=author_rep,
                    age_seconds=age_s,
                    half_life_seconds=DEFAULT_HALF_LIFE_EPHEMERAL_S,
                    positive_weight=pos_w,
                    negative_weight=neg_w,
                    angular_diff_deg=0.0,
                    now=captured_dt,
                    valid_from=created_dt,
                    valid_to=parse_iso_utc(row["expires_at"]),
                )
                new_lifecycle = "ARCHIVED" if new_status in (VerificationStatus.EXPIRED, VerificationStatus.REJECTED) else row["lifecycle_status"]
                self._conn.execute(
                    """
                    UPDATE community_reports
                    SET positive_weight=?, negative_weight=?, verification_status=?, lifecycle_status=?,
                        confidence_score=?, confidence_breakdown_json=?, updated_at=?
                    WHERE id=?
                    """,
                    (
                        pos_w,
                        neg_w,
                        new_status.value,
                        new_lifecycle,
                        breakdown.total_score,
                        json.dumps(breakdown.to_dict()),
                        captured_iso,
                        report_id,
                    ),
                )
            else:
                pos_w = voter_weight if vote == ConfirmationVote.STILL_PRESENT else 0.0
                neg_w = voter_weight if vote != ConfirmationVote.STILL_PRESENT else 0.0
                breakdown, new_status = evaluate_trust(
                    source_category=SourceCategory(row["source_category"]),
                    positive_weight=pos_w,
                    negative_weight=neg_w,
                    now=captured_dt,
                    valid_from=parse_iso_utc(row["valid_from"]),
                    valid_to=parse_iso_utc(row["valid_to"]),
                )
                self._conn.execute(
                    "UPDATE incidents SET confidence_score=?, verification_status=?, updated_at=? WHERE id=?",
                    (breakdown.total_score, new_status.value, captured_iso, report_id),
                )
                new_lifecycle = row["lifecycle_status"]

            response = {
                "confirmation_id": conf_id,
                "target_id": report_id,
                "vote": vote.value,
                "distance_to_target_m": dist_m,
                "updated_confidence_score": breakdown.total_score,
                "updated_verification_status": new_status.value,
                "updated_lifecycle_status": new_lifecycle,
                "confidence_breakdown": breakdown.to_dict(),
            }
            self._store_idempotency(endpoint_key, idempotency_key, req_hash, 200, response)
            self._conn.commit()
            self.realtime.publish(
                "trust.update",
                {"target_id": report_id, "confidence_score": breakdown.total_score, "verification_status": new_status.value},
                lat=float(row["lat"]),
                lon=float(row["lon"]),
                ttl_seconds=3600,
            )
            return 200, response

    def _store_idempotency(
        self,
        endpoint: str,
        idempotency_key: str,
        req_hash: str,
        status_code: int,
        response: dict[str, Any],
    ) -> None:
        self._conn.execute(
            """
            INSERT OR REPLACE INTO idempotency_keys (endpoint, idempotency_key, request_hash, status_code, response_json, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            (endpoint, idempotency_key, req_hash, status_code, json.dumps(response, ensure_ascii=False), utc_now_iso()),
        )

    def compare_routes(self, payload: dict[str, Any]) -> dict[str, Any]:
        """Calcula rutas comparables usando RoadGraphRouter (A* / Dijkstra) y restricciones reales."""
        try:
            origin = payload["origin"]
            destination = payload["destination"]
            o_lat, o_lon = float(origin["lat"]), float(origin["lon"])
            d_lat, d_lon = float(destination["lat"]), float(destination["lon"])
        except (KeyError, TypeError, ValueError) as exc:
            raise ValidationError("Se requieren origin y destination con lat/lon válidos.", "INVALID_ROUTE_REQUEST") from exc

        prefs = payload.get("preferences") or {}
        avoid_tolls = bool(prefs.get("avoid_tolls", False))
        avoid_motorways = bool(prefs.get("avoid_motorways", False))
        avoid_ferries = bool(prefs.get("avoid_ferries", False))
        vehicle = VehicleConstraints.from_payload(payload.get("vehicle"))

        requested_modes = prefs.get("modes")
        if not requested_modes:
            modes = ["FASTEST", "SHORTEST", "NO_TOLLS"]
            if prefs.get("include_efficient"):
                modes.append("EFFICIENT")
        else:
            modes = [str(m).upper() for m in requested_modes]

        if self.real_data:
            live_routes = osrm_routes(
                {"lat": o_lat, "lon": o_lon},
                {"lat": d_lat, "lon": d_lon},
                avoid_tolls=avoid_tolls,
                avoid_motorways=avoid_motorways,
                avoid_ferries=avoid_ferries,
                alternatives=len(modes),
            )
            if live_routes:
                if vehicle.is_heavy:
                    for alt in live_routes:
                        alt.setdefault("missing_restriction_warnings", []).append(
                            "Vehículo pesado: OSRM no aplica gálibo, anchura ni masa; verifica la señalización física."
                        )
                return {
                    "routing_engine": "OSRM_PUBLIC",
                    "real_data": True,
                    "is_estimated": True,
                    "estimation_disclaimer_es": (
                        "Ruta real sobre OpenStreetMap. La duración y el consumo son estimaciones; "
                        "la señalización física prevalece siempre."
                    ),
                    "bearing_deg": round(initial_bearing_degrees(o_lat, o_lon, d_lat, d_lon), 1),
                    "alternatives": live_routes,
                }

        with self._lock:
            signs = [self._row_to_sign(r) for r in self._conn.execute("SELECT * FROM traffic_signs").fetchall()]
            enfs = [self._row_to_enforcement(r) for r in self._conn.execute("SELECT * FROM enforcement_points").fetchall()]
            incs = [self._row_to_incident(r) for r in self._conn.execute("SELECT * FROM incidents WHERE lifecycle_status IN ('ACTIVE','TEMPORARY')").fetchall()]

        alternatives: list[dict[str, Any]] = []
        _, o_snap_m = self.router.nearest_node(o_lat, o_lon)
        _, d_snap_m = self.router.nearest_node(d_lat, d_lon)
        inside_graph_coverage = self.router.nodes and o_snap_m <= 5000.0 and d_snap_m <= 5000.0

        if inside_graph_coverage:
            for m in modes:
                alt = self.router.find_route(
                    o_lat,
                    o_lon,
                    d_lat,
                    d_lon,
                    mode=m,
                    vehicle=vehicle,
                    avoid_tolls=avoid_tolls,
                    avoid_motorways=avoid_motorways,
                    avoid_ferries=avoid_ferries,
                    incidents=incs,
                    signs=signs,
                    enforcement_points=enfs,
                )
                if alt is not None:
                    alternatives.append(alt)

        if not alternatives and inside_graph_coverage:
            raise ValidationError(
                "Ninguna ruta del grafo cumple las restricciones físicas/ZBE o de exclusión solicitadas.",
                "NO_COMPATIBLE_ROUTE",
            )

        # Contingencia solo cuando el origen/destino cae fuera del grafo cargado de referencia
        if not alternatives:
            direct_m = max(100.0, haversine_meters(o_lat, o_lon, d_lat, d_lon))
            corridor_signs = [s for s in signs if point_to_segment_distance_meters(s["lat"], s["lon"], o_lat, o_lon, d_lat, d_lon) <= 1200.0]
            corridor_enfs = [e for e in enfs if point_to_segment_distance_meters(e["lat"], e["lon"], o_lat, o_lon, d_lat, d_lon) <= 1200.0]
            corridor_incs = [i for i in incs if point_to_segment_distance_meters(i["lat"], i["lon"], o_lat, o_lon, d_lat, d_lon) <= 1200.0]
            enf_summary = {
                "radars": sum(1 for e in corridor_enfs if e["device_category"] == "RADAR"),
                "cameras": sum(1 for e in corridor_enfs if e["device_category"] == "CAMERA"),
                "controls": sum(1 for e in corridor_enfs if e["device_category"] == "CONTROL"),
            }
            for m, factor, spd in (("FASTEST", 1.18, 72.0), ("SHORTEST", 1.11, 54.0), ("NO_TOLLS", 1.24, 62.0)):
                if m not in modes:
                    continue
                dist_m = int(round(direct_m * factor))
                dur_s = int(round((dist_m / 1000.0) / spd * 3600.0 + len(corridor_incs) * 150))
                alternatives.append(
                    {
                        "route_id": str(uuid.uuid5(uuid.NAMESPACE_DNS, f"fallback-{m}-{o_lat}-{o_lon}-{d_lat}-{d_lon}")),
                        "profile_mode": m,
                        "distance_m": dist_m,
                        "duration_s": dur_s,
                        "toll_estimated": (m == "FASTEST") and (not avoid_tolls) and (dist_m > 25000),
                        "polyline": [[o_lat, o_lon], [d_lat, d_lon]],
                        "maneuvers": [],
                        "road_type_breakdown": {"urban_m": 0, "motorway_m": 0, "interurban_m": dist_m},
                        "energy_estimate": {"estimated_fuel_liters": round(dist_m / 1000.0 * 0.061, 2), "is_estimated": True},
                        "incidents_on_route": len(corridor_incs),
                        "signs_on_route": len(corridor_signs),
                        "enforcement_summary": enf_summary,
                        "map_quality": "PARTIAL_OSM_WITH_GAPS",
                        "is_estimated": True,
                        "missing_restriction_warnings": [
                            "Coordenadas fuera del grafo local de referencia; estimación orientativa sin atributos de gálibo."
                        ],
                    }
                )

        return {
            "routing_engine": "VALHALLA_ADAPTER" if (self.valhalla.is_configured and payload.get("use_valhalla")) else "ROADGUARD_ASTAR_GRAPH",
            "is_estimated": True,
            "estimation_disclaimer_es": "Las duraciones, consumos y peajes mostrados son estimaciones orientativas; prioriza siempre la señalización física.",
            "bearing_deg": round(initial_bearing_degrees(o_lat, o_lon, d_lat, d_lon), 1),
            "alternatives": alternatives,
        }

    def sync_radars_feed(self) -> dict[str, Any]:
        """Sincroniza los radares oficiales del feed abierto dentro de SQLite."""
        if not self.real_data:
            return {"skipped": True, "reason": "real_data_disabled", "count": 0}
        points = fetch_radar_feed()
        if not points:
            raise RuntimeError("El feed de radares no devolvió puntos utilizables.")
        with self._lock:
            self._conn.execute("DELETE FROM enforcement_points WHERE id LIKE 'feed-%'")
            for point in points:
                self._insert_enforcement_row(point)
            self._conn.commit()
            self._refresh_in_memory_engines()
        return {"skipped": False, "count": len(points)}

    def list_offline_regions(self) -> list[dict[str, Any]]:
        assert self.offline_builder is not None
        return self.offline_builder.list_regions()

    def download_offline_region(self, region_code: str) -> tuple[dict[str, Any], bytes]:
        assert self.offline_builder is not None
        try:
            return self.offline_builder.build_region_package(region_code)
        except KeyError as exc:
            raise NotFoundError(str(exc)) from exc

    def predict_corridor(self, payload: dict[str, Any]) -> dict[str, Any]:
        points = payload.get("points")
        origin = payload.get("origin")
        destination = payload.get("destination")

        with self._lock:
            signs = [self._row_to_sign(r) for r in self._conn.execute("SELECT * FROM traffic_signs").fetchall()]
            incs = [self._row_to_incident(r) for r in self._conn.execute("SELECT * FROM incidents WHERE lifecycle_status IN ('ACTIVE','TEMPORARY')").fetchall()]

        edges = self.router.edges
        if points is None and origin and destination:
            alt = self.router.find_route(
                float(origin["lat"]),
                float(origin["lon"]),
                float(destination["lat"]),
                float(destination["lon"]),
                vehicle=VehicleConstraints.from_payload(payload.get("vehicle")),
            )
            if alt and alt.get("polyline"):
                points = [{"lat": pt[0], "lon": pt[1]} for pt in alt["polyline"]]

        return analyze_corridor_predictions(
            points=points,
            edges=edges,
            signs=signs,
            incidents=incs,
            current_speed_kmh=payload.get("current_speed_kmh"),
            weather=payload.get("weather"),
            vehicle_type=str((payload.get("vehicle") or {}).get("vehicle_type") or payload.get("vehicle_type") or "CAR"),
            weight_t=(payload.get("vehicle") or {}).get("weight_t") or payload.get("weight_t"),
        )

    def road_intelligence(
        self,
        *,
        lat: float | None = None,
        lon: float | None = None,
        origin: dict[str, float] | None = None,
        destination: dict[str, float] | None = None,
        radius_m: float = 2000.0,
    ) -> dict[str, Any]:
        with self._lock:
            signs = [self._row_to_sign(r) for r in self._conn.execute("SELECT * FROM traffic_signs").fetchall()]
            incs = [self._row_to_incident(r) for r in self._conn.execute("SELECT * FROM incidents WHERE lifecycle_status IN ('ACTIVE','TEMPORARY')").fetchall()]

        return inspect_corridor_intelligence(
            edges=self.router.edges,
            nodes=self.router.nodes,
            signs=signs,
            incidents=incs,
            lat=lat,
            lon=lon,
            origin=origin,
            destination=destination,
            radius_m=radius_m,
        )

    def query_services_nearby(
        self,
        *,
        lat: float | None = None,
        lon: float | None = None,
        radius_m: float = 5000.0,
        category: str | None = None,
        open_24h: bool | None = None,
        ev_connector: str | None = None,
        query_text: str | None = None,
    ) -> dict[str, Any]:
        with self._lock:
            pois = [self._row_to_poi(r) for r in self._conn.execute("SELECT * FROM services_pois").fetchall()]
        if self.real_data:
            pois = [
                poi
                for poi in pois
                if not (poi.get("is_demo_reference") or poi.get("synthetic"))
            ]
            if lat is not None and lon is not None:
                try:
                    pois.extend(overpass_services(lat, lon, radius_m=min(radius_m, 4000.0)))
                except Exception:
                    pass
        try:
            items = search_services_pois(
                pois,
                lat=lat,
                lon=lon,
                radius_m=radius_m,
                category=category,
                open_24h=open_24h,
                ev_connector=ev_connector,
                query_text=query_text,
            )
        except ValueError as exc:
            raise ValidationError(str(exc), "INVALID_POI_CATEGORY") from exc
        return {"items": items, "count": len(items)}

    @staticmethod
    def _fold_text(value: str | None) -> str:
        raw = (value or "").strip().lower()
        decomposed = unicodedata.normalize("NFKD", raw)
        return "".join(ch for ch in decomposed if not unicodedata.combining(ch))

    def search_all(
        self,
        *,
        query_text: str,
        lat: float | None = None,
        lon: float | None = None,
        user_id: str | None = None,
    ) -> dict[str, Any]:
        q = self._fold_text(query_text)
        if not q:
            raise ValidationError("Parámetro de búsqueda 'q' obligatorio.", "MISSING_QUERY")

        with self._lock:
            signs = [self._row_to_sign(r) for r in self._conn.execute("SELECT * FROM traffic_signs").fetchall()]
            pois = [self._row_to_poi(r) for r in self._conn.execute("SELECT * FROM services_pois").fetchall()]
            favs: list[dict[str, Any]] = []
            if user_id:
                favs = [
                    dict(r)
                    for r in self._conn.execute("SELECT * FROM favorites WHERE user_id = ?", (user_id,)).fetchall()
                ]

        matched_roads: list[dict[str, Any]] = []
        seen_roads: set[str] = set()
        for ed in self.router.edges:
            hay = self._fold_text(f"{ed.get('name', '')} {ed.get('road_ref', '')}")
            if q in hay and ed["name"] not in seen_roads:
                seen_roads.add(ed["name"])
                matched_roads.append(
                    {
                        "type": "ROAD",
                        "name": ed["name"],
                        "road_ref": ed.get("road_ref"),
                        "lat": ed.get("mid_lat"),
                        "lon": ed.get("mid_lon"),
                    }
                )

        matched_signs = [
            s for s in signs
            if q in self._fold_text(s["es_sign_code"]) or q in self._fold_text(str(s.get("road_way_ref") or ""))
        ]
        matched_pois = search_services_pois(pois, lat=lat, lon=lon, radius_m=50000.0, query_text=q)
        matched_regions = [
            r for r in self.list_offline_regions()
            if q in self._fold_text(r["name_es"]) or q in self._fold_text(r["region_code"])
        ]
        matched_favs = [
            f for f in favs
            if q in self._fold_text(f["label"]) or q in self._fold_text(str(f.get("address_text") or ""))
        ]

        items: list[dict[str, Any]] = []
        if self.real_data:
            try:
                items.extend(nominatim_search(query_text, lat=lat, lon=lon, limit=6))
            except Exception:
                pass
            for fav in matched_favs:
                items.append(
                    {
                        "id": f"fav-{fav['id']}",
                        "name": fav.get("label") or "Favorito",
                        "address": fav.get("address_text") or "Favorito guardado",
                        "location": {"lat": fav["lat"], "lon": fav["lon"]},
                        "category": "FAVORITE",
                        "source_label": "Favorito local",
                    }
                )
            matched_roads = []
            matched_signs = []
            matched_pois = []
            matched_regions = []
        else:
            for road in matched_roads:
                if road.get("lat") is None or road.get("lon") is None:
                    continue
                items.append(
                    {
                        "id": f"road-{road.get('name')}",
                        "name": road.get("name") or "Vía",
                        "address": road.get("road_ref") or "",
                        "location": {"lat": road["lat"], "lon": road["lon"]},
                        "category": "ROAD",
                        "source_label": "Catálogo de referencia",
                    }
                )
            for poi in matched_pois:
                if poi.get("lat") is None or poi.get("lon") is None:
                    continue
                items.append(
                    {
                        "id": f"poi-{poi.get('id')}",
                        "name": poi.get("name_es") or "Punto de interés",
                        "address": poi.get("address_es") or poi.get("road_code") or "",
                        "location": {"lat": poi["lat"], "lon": poi["lon"]},
                        "category": poi.get("category"),
                        "source_label": "Catálogo de referencia",
                    }
                )
            for fav in matched_favs:
                items.append(
                    {
                        "id": f"fav-{fav['id']}",
                        "name": fav.get("label") or "Favorito",
                        "address": fav.get("address_text") or "Favorito guardado",
                        "location": {"lat": fav["lat"], "lon": fav["lon"]},
                        "category": "FAVORITE",
                        "source_label": "Favorito local",
                    }
                )

        deduped: list[dict[str, Any]] = []
        seen_ids: set[str] = set()
        for item in items:
            item_id = str(item.get("id") or "")
            if not item_id or item_id in seen_ids:
                continue
            seen_ids.add(item_id)
            deduped.append(item)

        return {
            "query": query_text,
            "roads": matched_roads,
            "signs": matched_signs,
            "pois": matched_pois,
            "offline_regions": matched_regions,
            "favorites": matched_favs,
            "items": deduped,
            "real_data": self.real_data,
        }

    # --- Favoritos ---
    def list_favorites(self, user_id: str) -> list[dict[str, Any]]:
        if not user_id:
            raise ValidationError("user_id obligatorio.", "MISSING_USER_ID")
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM favorites WHERE user_id = ? ORDER BY updated_at DESC",
                (user_id,),
            ).fetchall()
        return [dict(r) for r in rows]

    def create_favorite(self, payload: dict[str, Any]) -> dict[str, Any]:
        user_id = str(payload.get("user_id") or "").strip()
        label = str(payload.get("label") or "").strip()
        if not user_id or not label:
            raise ValidationError("user_id y label son obligatorios.", "INVALID_FAVORITE")
        try:
            lat = float(payload["lat"])
            lon = float(payload["lon"])
        except (KeyError, TypeError, ValueError) as exc:
            raise ValidationError("lat/lon obligatorios.", "INVALID_COORDINATES") from exc

        fav_id = str(uuid.uuid4())
        now_iso = utc_now_iso()
        cat = str(payload.get("category") or "CUSTOM").upper()
        addr = payload.get("address_text")
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO favorites (id, user_id, label, category, address_text, lat, lon, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (fav_id, user_id, label[:100], cat, addr, lat, lon, now_iso, now_iso),
            )
            self._conn.commit()
        return {
            "id": fav_id,
            "user_id": user_id,
            "label": label[:100],
            "category": cat,
            "address_text": addr,
            "lat": lat,
            "lon": lon,
            "created_at": now_iso,
            "updated_at": now_iso,
        }

    def delete_favorite(self, favorite_id: str) -> dict[str, Any]:
        with self._lock:
            cur = self._conn.execute("DELETE FROM favorites WHERE id = ?", (favorite_id,))
            self._conn.commit()
        if cur.rowcount == 0:
            raise NotFoundError(f"Favorito '{favorite_id}' no encontrado.")
        return {"deleted": True, "id": favorite_id}

    # --- Vehículos ---
    def list_vehicles(self, user_id: str) -> list[dict[str, Any]]:
        if not user_id:
            raise ValidationError("user_id obligatorio.", "MISSING_USER_ID")
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM vehicles WHERE user_id = ? ORDER BY is_default DESC, updated_at DESC",
                (user_id,),
            ).fetchall()
        out = []
        for r in rows:
            d = dict(r)
            d["is_default"] = bool(d["is_default"])
            out.append(d)
        return out

    def create_vehicle(self, payload: dict[str, Any]) -> dict[str, Any]:
        user_id = str(payload.get("user_id") or "").strip()
        alias = str(payload.get("alias") or "").strip()
        if not user_id or not alias:
            raise ValidationError("user_id y alias son obligatorios.", "INVALID_VEHICLE")
        vtype = str(payload.get("vehicle_type") or "CAR").upper()
        if vtype not in ("CAR", "MOTORCYCLE", "VAN", "TRUCK", "CAMPER"):
            raise ValidationError("vehicle_type inválido.", "INVALID_VEHICLE_TYPE")

        badge = str(payload.get("zbe_badge") or "NONE").upper()
        if badge not in ("0", "ECO", "C", "B", "NONE"):
            raise ValidationError("zbe_badge inválido (0, ECO, C, B, NONE).", "INVALID_ZBE_BADGE")

        veh_id = str(uuid.uuid4())
        now_iso = utc_now_iso()
        is_def = bool(payload.get("is_default", False))
        with self._lock:
            if is_def:
                self._conn.execute("UPDATE vehicles SET is_default = 0 WHERE user_id = ?", (user_id,))
            self._conn.execute(
                """
                INSERT INTO vehicles (
                    id, user_id, alias, vehicle_type, height_m, width_m, weight_t, zbe_badge, is_default, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    veh_id,
                    user_id,
                    alias[:80],
                    vtype,
                    payload.get("height_m"),
                    payload.get("width_m"),
                    payload.get("weight_t"),
                    badge,
                    int(is_def),
                    now_iso,
                    now_iso,
                ),
            )
            self._conn.commit()
        return {
            "id": veh_id,
            "user_id": user_id,
            "alias": alias[:80],
            "vehicle_type": vtype,
            "height_m": payload.get("height_m"),
            "width_m": payload.get("width_m"),
            "weight_t": payload.get("weight_t"),
            "zbe_badge": badge,
            "is_default": is_def,
            "created_at": now_iso,
            "updated_at": now_iso,
        }

    # --- Ingesta Dinámica ---
    def ingest_datex2(self, xml_content: str, *, source_code: str = "DGT_NAP_DATEX2") -> dict[str, Any]:
        parsed = ingest_datex2_xml(xml_content, source_code=source_code)
        with self._lock:
            for ep in parsed.enforcement_points:
                self._insert_enforcement_row(ep.to_dict())
            for inc in parsed.incidents:
                inc_dict = inc.to_dict()
                self._insert_incident_row(inc_dict)
                self.realtime.publish("incident.created", inc_dict, lat=inc.lat, lon=inc.lon, ttl_seconds=7200)
            self._conn.commit()
        self._refresh_in_memory_engines()
        return {
            "source_identifier": parsed.source_identifier,
            "publication_time": parsed.publication_time,
            "enforcement_ingested": len(parsed.enforcement_points),
            "incidents_ingested": len(parsed.incidents),
            "is_demo_reference": parsed.is_demo_reference,
            "synthetic": parsed.synthetic,
        }

    def ingest_aemet(self, xml_content: str, *, source_code: str = "AEMET_CAP") -> dict[str, Any]:
        incidents = parse_aemet_cap_xml(xml_content, source_code=source_code)
        with self._lock:
            for inc in incidents:
                inc_dict = inc.to_dict()
                self._insert_incident_row(inc_dict)
                self.realtime.publish("weather.alert", inc_dict, lat=inc.lat, lon=inc.lon, ttl_seconds=14400)
            self._conn.commit()
        return {
            "source_code": source_code,
            "weather_alerts_ingested": len(incidents),
            "items": [i.to_dict() for i in incidents],
        }

    def ingest_osm(self, overpass_data: dict[str, Any]) -> dict[str, Any]:
        normalized = normalize_osm_graph_and_signs(overpass_data)
        with self._lock:
            for s in normalized["traffic_signs"]:
                self._insert_sign_row(s)
            for nd in normalized["nodes"]:
                self._insert_node_row(nd)
            for ed in normalized["edges"]:
                self._insert_edge_row(ed)
            self._conn.commit()
        self._refresh_in_memory_engines()
        return normalized["stats"]

    # --- Settings ---
    def get_user_settings(self, user_id: str) -> dict[str, Any]:
        if not user_id:
            raise ValidationError("user_id es obligatorio.", "MISSING_USER_ID")
        with self._lock:
            row = self._conn.execute("SELECT * FROM user_settings WHERE user_id = ?", (user_id,)).fetchone()
            if row is None:
                return UserSettings(user_id=user_id, updated_at=utc_now_iso()).to_dict()
            return {
                "user_id": row["user_id"],
                "language_code": row["language_code"],
                "alert_audio_mode": row["alert_audio_mode"],
                "bluetooth_channel": row["bluetooth_channel"],
                "speed_margin_kmh": row["speed_margin_kmh"],
                "radar_alert_distance_m": row["radar_alert_distance_m"],
                "show_inferred_layers": bool(row["show_inferred_layers"]),
                "show_generic_rgc_hint": bool(row["show_generic_rgc_hint"]),
                "collect_trip_stats": bool(row["collect_trip_stats"]),
                "country_override": row["country_override"],
                "updated_at": row["updated_at"],
            }

    def upsert_user_settings(self, payload: dict[str, Any]) -> dict[str, Any]:
        user_id = str(payload.get("user_id") or "").strip()
        if not user_id:
            raise ValidationError("user_id es obligatorio.", "MISSING_USER_ID")

        current = self.get_user_settings(user_id)
        try:
            settings = UserSettings(
                user_id=user_id,
                language_code=str(payload.get("language_code", current["language_code"])),
                alert_audio_mode=str(payload.get("alert_audio_mode", current["alert_audio_mode"])),
                bluetooth_channel=str(payload.get("bluetooth_channel", current["bluetooth_channel"])),
                speed_margin_kmh=int(payload.get("speed_margin_kmh", current["speed_margin_kmh"])),
                radar_alert_distance_m=payload.get("radar_alert_distance_m", current["radar_alert_distance_m"]),
                show_inferred_layers=bool(payload.get("show_inferred_layers", current["show_inferred_layers"])),
                show_generic_rgc_hint=bool(payload.get("show_generic_rgc_hint", current["show_generic_rgc_hint"])),
                collect_trip_stats=bool(payload.get("collect_trip_stats", current["collect_trip_stats"])),
                country_override=payload.get("country_override", current["country_override"]),
                updated_at=utc_now_iso(),
            )
        except (TypeError, ValueError) as exc:
            raise ValidationError(str(exc), "INVALID_SETTINGS") from exc

        with self._lock:
            self._conn.execute(
                """
                INSERT INTO user_settings (
                    user_id, language_code, alert_audio_mode, bluetooth_channel, speed_margin_kmh,
                    radar_alert_distance_m, show_inferred_layers, show_generic_rgc_hint,
                    collect_trip_stats, country_override, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET
                    language_code=excluded.language_code,
                    alert_audio_mode=excluded.alert_audio_mode,
                    bluetooth_channel=excluded.bluetooth_channel,
                    speed_margin_kmh=excluded.speed_margin_kmh,
                    radar_alert_distance_m=excluded.radar_alert_distance_m,
                    show_inferred_layers=excluded.show_inferred_layers,
                    show_generic_rgc_hint=excluded.show_generic_rgc_hint,
                    collect_trip_stats=excluded.collect_trip_stats,
                    country_override=excluded.country_override,
                    updated_at=excluded.updated_at
                """,
                (
                    settings.user_id,
                    settings.language_code,
                    settings.alert_audio_mode,
                    settings.bluetooth_channel,
                    settings.speed_margin_kmh,
                    settings.radar_alert_distance_m,
                    int(settings.show_inferred_layers),
                    int(settings.show_generic_rgc_hint),
                    int(settings.collect_trip_stats),
                    settings.country_override,
                    settings.updated_at,
                ),
            )
            self._conn.commit()
        return settings.to_dict()

    # --- RGPD ---
    def export_user_data(self, user_id: str) -> dict[str, Any]:
        if not user_id:
            raise ValidationError("user_id es obligatorio.", "MISSING_USER_ID")
        with self._lock:
            settings = self.get_user_settings(user_id)
            rep_row = self._conn.execute("SELECT * FROM user_reputation WHERE user_id = ?", (user_id,)).fetchone()
            reports = [
                dict(r)
                for r in self._conn.execute(
                    "SELECT id, report_category, lat, lon, bearing_deg, verification_status, confidence_score, created_at, expires_at FROM community_reports WHERE user_id = ?",
                    (user_id,),
                ).fetchall()
            ]
            confirmations = [
                dict(r)
                for r in self._conn.execute(
                    "SELECT id, target_id, target_type, vote, distance_to_target_m, created_at FROM report_confirmations WHERE user_id = ?",
                    (user_id,),
                ).fetchall()
            ]
            favorites = self.list_favorites(user_id)
            vehicles = self.list_vehicles(user_id)
            stats_summary = self.stats.query_stats(user_id=user_id, granularity="monthly")

        return {
            "user_id": user_id,
            "exported_at": utc_now_iso(),
            "gdpr_articles": ["Art. 15 RGPD", "Art. 20 RGPD"],
            "settings": settings,
            "reputation": dict(rep_row) if rep_row else None,
            "favorites": favorites,
            "vehicles": vehicles,
            "trip_statistics": stats_summary,
            "community_reports": reports,
            "confirmations": confirmations,
        }

    def erase_user_data(self, user_id: str) -> dict[str, Any]:
        if not user_id:
            raise ValidationError("user_id es obligatorio.", "MISSING_USER_ID")
        now_iso = utc_now_iso()
        with self._lock:
            cur_rep = self._conn.execute(
                "UPDATE community_reports SET user_id = NULL, note_es = NULL, updated_at = ? WHERE user_id = ?",
                (now_iso, user_id),
            )
            cur_conf = self._conn.execute(
                "UPDATE report_confirmations SET user_id = NULL WHERE user_id = ?",
                (user_id,),
            )
            cur_set = self._conn.execute("DELETE FROM user_settings WHERE user_id = ?", (user_id,))
            cur_score = self._conn.execute("DELETE FROM user_reputation WHERE user_id = ?", (user_id,))
            self._conn.execute("DELETE FROM favorites WHERE user_id = ?", (user_id,))
            self._conn.execute("DELETE FROM vehicles WHERE user_id = ?", (user_id,))
            self._conn.execute("DELETE FROM trip_stats_records WHERE user_id = ?", (user_id,))
            self._conn.execute("DELETE FROM user_subscriptions WHERE user_id = ?", (user_id,))
            self._conn.execute("DELETE FROM refresh_tokens WHERE user_id = ?", (user_id,))
            self._conn.execute("DELETE FROM auth_accounts WHERE user_id = ?", (user_id,))
            self._conn.execute(
                "INSERT INTO audit_log (event_type, target_id, detail_json, created_at) VALUES (?, ?, ?, ?)",
                (
                    "GDPR_ERASURE",
                    None,
                    json.dumps(
                        {
                            "anonymized_reports": cur_rep.rowcount,
                            "anonymized_confirmations": cur_conf.rowcount,
                            "deleted_settings": cur_set.rowcount,
                            "deleted_reputation": cur_score.rowcount,
                        }
                    ),
                    now_iso,
                ),
            )
            self._conn.commit()
        return {
            "status": "COMPLETED",
            "gdpr_article": "Art. 17 RGPD",
            "erased_at": now_iso,
            "anonymized_reports": cur_rep.rowcount,
            "anonymized_confirmations": cur_conf.rowcount,
            "deleted_settings": cur_set.rowcount,
            "deleted_reputation": cur_score.rowcount,
        }

    # --- Helpers directos de módulos Fase 4/5/6 ---
    def run_ai_fusion(self, payload: dict[str, Any]) -> dict[str, Any]:
        return fuse_multisensor_observation(payload)

    def parse_obd_frame(self, payload: dict[str, Any]) -> dict[str, Any]:
        return parse_elm327_response(str(payload.get("raw_frame") or ""), command=payload.get("command"))
