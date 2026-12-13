"""Servidor HTTP REST + SSE (Fases 1–6) para ROADGUARD GPS (stdlib Python 3.12).

Expone `create_app(db_path)` y `run_server(host, port, db_path)` sobre
`http.server.ThreadingHTTPServer` sin dependencias externas.
"""

from __future__ import annotations

import argparse
import json
import os
import queue
import re
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlsplit

from . import __version__
from .auth import AuthError
from .models import EnforcementCategory, GeoComplianceCountry
from .obd2_parser import ReadOnlyObdViolationError
from .realtime import format_sse_event, parse_bbox
from .storage import (
    IdempotencyConflictError,
    LegalComplianceError,
    NotFoundError,
    RoadguardStorage,
    ValidationError,
)
from .trust_engine import utc_now_iso

CONFIRM_PATH_RE = re.compile(r"^/v1/reports/([^/]+)/confirm$")
OFFLINE_DL_PATH_RE = re.compile(r"^/v1/offline/regions/([^/]+)/download$")
FAVORITE_DEL_RE = re.compile(r"^/v1/favorites/([^/]+)$")


def _problem(status: int, title: str, detail: str, error_code: str, instance: str) -> dict[str, Any]:
    return {
        "type": f"https://api.roadguard.es/errors/{error_code.lower().replace('_', '-')}",
        "title": title,
        "status": status,
        "detail": detail,
        "instance": instance,
        "error_code": error_code,
    }


def _get_header_ci(headers: dict[str, str] | Any, target_name: str) -> str | None:
    if hasattr(headers, "get"):
        direct = headers.get(target_name)
        if direct is not None:
            return str(direct)
        target_lower = target_name.lower()
        for k, v in headers.items():
            if str(k).lower() == target_lower:
                return str(v)
    return None


def _parse_float_param(
    query: dict[str, list[str]],
    name: str,
    *,
    required: bool = False,
    default: float | None = None,
) -> float | None:
    vals = query.get(name)
    if not vals or vals[0] == "":
        if required:
            raise ValidationError(f"Parámetro '{name}' obligatorio.", "MISSING_PARAMETER")
        return default
    try:
        return float(vals[0])
    except ValueError as exc:
        raise ValidationError(f"Parámetro '{name}' debe ser numérico.", "INVALID_PARAMETER") from exc


def _parse_bool_param(query: dict[str, list[str]], name: str) -> bool | None:
    vals = query.get(name)
    if not vals or vals[0] == "":
        return None
    return vals[0].strip().lower() in ("true", "1", "yes", "si", "sí")


def _opt_str(payload: dict[str, Any], key: str) -> str | None:
    val = payload.get(key)
    return str(val) if val is not None else None


class RoadguardApp:
    """Aplicación REST + SSE desacoplada del transporte HTTP."""

    def __init__(
        self,
        db_path: str | Path = ":memory:",
        *,
        load_reference_catalog: bool = True,
        catalog_path: str | Path | None = None,
        real_data: bool | None = None,
    ) -> None:
        self.storage = RoadguardStorage(
            db_path=db_path,
            load_reference_catalog=load_reference_catalog,
            catalog_path=catalog_path,
            real_data=real_data,
        )

    def close(self) -> None:
        self.storage.close()

    def _require_bearer_claims(self, hdrs: dict[str, str]) -> dict[str, Any]:
        auth_header = _get_header_ci(hdrs, "Authorization") or ""
        if not auth_header.lower().startswith("bearer "):
            raise AuthError("Cabecera Authorization Bearer requerida.", "MISSING_BEARER_TOKEN", 401)
        token = auth_header.split(" ", 1)[1].strip()
        return self.storage.auth.verify_access_token(token)

    def dispatch(
        self,
        method: str,
        raw_target: str,
        *,
        headers: dict[str, str] | None = None,
        body_bytes: bytes | None = None,
    ) -> tuple[int, dict[str, Any]]:
        """Despacha rutas JSON devolviendo `(status_code, dict_body)`."""
        parsed = urlsplit(raw_target)
        path = parsed.path.rstrip("/") or "/"
        query = parse_qs(parsed.query, keep_blank_values=False)
        hdrs = headers or {}
        method_u = method.upper()

        try:
            # --- Salud ---
            if method_u == "GET" and path == "/health":
                return HTTPStatus.OK, {
                    "status": "ok",
                    "service": "roadguard-api",
                    "version": __version__,
                    "timestamp": utc_now_iso(),
                }

            # --- Señales, Radares/Cámaras/Controles e Incidencias (Fase 1) ---
            if method_u == "GET" and path == "/v1/signs/nearby":
                lat = _parse_float_param(query, "lat", required=True)
                lon = _parse_float_param(query, "lon", required=True)
                radius_m = _parse_float_param(query, "radius_m", default=1500.0)
                bearing = _parse_float_param(query, "bearing", default=None)
                max_lateral = _parse_float_param(query, "max_lateral_m", default=40.0)
                assert lat is not None and lon is not None and radius_m is not None and max_lateral is not None
                if bearing is not None:
                    bearing = bearing % 360.0
                items = self.storage.query_signs_nearby(
                    lat=lat,
                    lon=lon,
                    radius_m=max(10.0, min(50000.0, radius_m)),
                    bearing_deg=bearing,
                    max_lateral_m=max_lateral,
                )
                return HTTPStatus.OK, {
                    "items": items,
                    "count": len(items),
                    "disclaimer_es": "La señalización física vigente en la vía prevalece siempre sobre los datos digitales.",
                }

            if method_u == "GET" and path == "/v1/enforcement/nearby":
                lat = _parse_float_param(query, "lat", required=True)
                lon = _parse_float_param(query, "lon", required=True)
                radius_m = _parse_float_param(query, "radius_m", default=1500.0)
                bearing = _parse_float_param(query, "bearing", default=None)
                max_lateral = _parse_float_param(query, "max_lateral_m", default=35.0)
                country_raw = (query.get("country", ["ES"])[0] or "ES").upper()
                try:
                    country = GeoComplianceCountry(country_raw)
                except ValueError as exc:
                    raise ValidationError(f"País no soportado: '{country_raw}'. Permitidos: ES, FR, DE, CH.", "INVALID_COUNTRY") from exc

                cat_raw = query.get("device_category", [None])[0]
                device_cat: EnforcementCategory | None = None
                if cat_raw:
                    try:
                        device_cat = EnforcementCategory(cat_raw.upper())
                    except ValueError as exc:
                        raise ValidationError("device_category debe ser RADAR, CAMERA o CONTROL.", "INVALID_CATEGORY") from exc

                assert lat is not None and lon is not None and radius_m is not None and max_lateral is not None
                if bearing is not None:
                    bearing = bearing % 360.0

                result = self.storage.query_enforcement_nearby(
                    lat=lat,
                    lon=lon,
                    radius_m=max(10.0, min(50000.0, radius_m)),
                    bearing_deg=bearing,
                    country=country,
                    device_category=device_cat,
                    max_lateral_m=max_lateral,
                )
                return HTTPStatus.OK, result

            if method_u == "GET" and path == "/v1/incidents/nearby":
                lat = _parse_float_param(query, "lat", required=True)
                lon = _parse_float_param(query, "lon", required=True)
                radius_m = _parse_float_param(query, "radius_m", default=5000.0)
                assert lat is not None and lon is not None and radius_m is not None
                items = self.storage.query_incidents_nearby(
                    lat=lat,
                    lon=lon,
                    radius_m=max(50.0, min(100000.0, radius_m)),
                )
                return HTTPStatus.OK, {"items": items, "count": len(items)}

            # --- Reportes y Confirmaciones ---
            if method_u == "POST" and path == "/v1/reports":
                payload = self._decode_json(body_bytes)
                idem_key = _get_header_ci(hdrs, "Idempotency-Key") or ""
                return self.storage.create_report(payload=payload, idempotency_key=idem_key)

            if method_u == "POST":
                match_confirm = CONFIRM_PATH_RE.match(path)
                if match_confirm:
                    report_id = match_confirm.group(1)
                    payload = self._decode_json(body_bytes)
                    idem_key = _get_header_ci(hdrs, "Idempotency-Key") or ""
                    return self.storage.confirm_report(
                        report_id=report_id,
                        payload=payload,
                        idempotency_key=idem_key,
                    )

            # --- Enrutamiento (A* / Dijkstra + Valhalla opcional) ---
            if method_u == "POST" and path == "/v1/routes/compare":
                payload = self._decode_json(body_bytes)
                return HTTPStatus.OK, self.storage.compare_routes(payload)

            # --- Offline Regions ---
            if method_u == "GET" and path == "/v1/offline/regions":
                regions = self.storage.list_offline_regions()
                return HTTPStatus.OK, {
                    "regions": regions,
                    "count": len(regions),
                    "attributions": [
                        "© OpenStreetMap contributors (ODbL 1.0)",
                        "Dirección General de Tráfico — Punto de Acceso Nacional (NAP)",
                    ],
                }

            # --- RGPD / Settings ---
            if method_u == "GET" and path == "/v1/privacy/export":
                user_id = (query.get("user_id", [""])[0] or "").strip()
                return HTTPStatus.OK, self.storage.export_user_data(user_id)

            if method_u == "POST" and path == "/v1/privacy/erase":
                payload = self._decode_json(body_bytes) if body_bytes else {}
                user_id = str(payload.get("user_id") or (query.get("user_id", [""])[0] or "")).strip()
                return HTTPStatus.OK, self.storage.erase_user_data(user_id)

            if method_u == "GET" and path == "/v1/settings":
                user_id = (query.get("user_id", [""])[0] or "").strip()
                return HTTPStatus.OK, self.storage.get_user_settings(user_id)

            if method_u == "PUT" and path == "/v1/settings":
                payload = self._decode_json(body_bytes)
                if not payload.get("user_id") and query.get("user_id"):
                    payload["user_id"] = query["user_id"][0]
                return HTTPStatus.OK, self.storage.upsert_user_settings(payload)

            # --- Autenticación y Cuentas (Fase 2-6) ---
            if method_u == "POST" and path == "/v1/auth/register":
                payload = self._decode_json(body_bytes)
                res = self.storage.auth.register(
                    email=str(payload.get("email") or ""),
                    password=str(payload.get("password") or ""),
                    display_alias=payload.get("display_alias"),
                )
                return HTTPStatus.CREATED, res

            if method_u == "POST" and path == "/v1/auth/login":
                payload = self._decode_json(body_bytes)
                res = self.storage.auth.login(
                    email=str(payload.get("email") or ""),
                    password=str(payload.get("password") or ""),
                    tier_lookup=lambda uid: self.storage.subscriptions.get_subscription(uid)["effective_tier"],
                )
                return HTTPStatus.OK, res

            if method_u == "POST" and path == "/v1/auth/refresh":
                payload = self._decode_json(body_bytes)
                res = self.storage.auth.refresh(
                    refresh_token=str(payload.get("refresh_token") or ""),
                    tier_lookup=lambda uid: self.storage.subscriptions.get_subscription(uid)["effective_tier"],
                )
                return HTTPStatus.OK, res

            if method_u == "POST" and path == "/v1/auth/logout":
                payload = self._decode_json(body_bytes)
                return HTTPStatus.OK, self.storage.auth.logout(
                    refresh_token=str(payload.get("refresh_token") or ""),
                )

            if method_u == "GET" and path == "/v1/auth/me":
                claims = self._require_bearer_claims(hdrs)
                sub = self.storage.subscriptions.get_subscription(str(claims["sub"]))
                return HTTPStatus.OK, {"claims": claims, "subscription": sub}

            # --- Búsqueda unificada, Favoritos y Vehículos ---
            if method_u == "GET" and path == "/v1/search":
                q_text = (query.get("q", [""])[0] or "").strip()
                lat = _parse_float_param(query, "lat", default=None)
                lon = _parse_float_param(query, "lon", default=None)
                uid = (query.get("user_id", [""])[0] or "").strip() or None
                return HTTPStatus.OK, self.storage.search_all(query_text=q_text, lat=lat, lon=lon, user_id=uid)

            if method_u == "GET" and path == "/v1/favorites":
                uid = (query.get("user_id", [""])[0] or "").strip()
                items = self.storage.list_favorites(uid)
                return HTTPStatus.OK, {"items": items, "count": len(items)}

            if method_u == "POST" and path == "/v1/favorites":
                payload = self._decode_json(body_bytes)
                return HTTPStatus.CREATED, self.storage.create_favorite(payload)

            if method_u == "DELETE":
                m_fav = FAVORITE_DEL_RE.match(path)
                if m_fav:
                    return HTTPStatus.OK, self.storage.delete_favorite(m_fav.group(1))

            if method_u == "GET" and path == "/v1/vehicles":
                uid = (query.get("user_id", [""])[0] or "").strip()
                items = self.storage.list_vehicles(uid)
                return HTTPStatus.OK, {"items": items, "count": len(items)}

            if method_u == "POST" and path == "/v1/vehicles":
                payload = self._decode_json(body_bytes)
                return HTTPStatus.CREATED, self.storage.create_vehicle(payload)

            # --- ROADGUARD PREDICT & Road Intelligence ---
            if path == "/v1/predict/corridor":
                if method_u == "POST":
                    payload = self._decode_json(body_bytes)
                elif method_u == "GET":
                    lat = _parse_float_param(query, "lat", default=None)
                    lon = _parse_float_param(query, "lon", default=None)
                    spd = _parse_float_param(query, "speed_kmh", default=None)
                    weather = query.get("weather", [None])[0]
                    payload = {"lat": lat, "lon": lon, "current_speed_kmh": spd, "weather": weather}
                else:
                    payload = {}
                return HTTPStatus.OK, self.storage.predict_corridor(payload)

            if path == "/v1/roads/intelligence":
                if method_u == "POST":
                    payload = self._decode_json(body_bytes)
                    return HTTPStatus.OK, self.storage.road_intelligence(
                        lat=payload.get("lat"),
                        lon=payload.get("lon"),
                        origin=payload.get("origin"),
                        destination=payload.get("destination"),
                        radius_m=float(payload.get("radius_m") or 2000.0),
                    )
                if method_u == "GET":
                    lat = _parse_float_param(query, "lat", default=None)
                    lon = _parse_float_param(query, "lon", default=None)
                    radius_m = _parse_float_param(query, "radius_m", default=2000.0)
                    assert radius_m is not None
                    return HTTPStatus.OK, self.storage.road_intelligence(lat=lat, lon=lon, radius_m=radius_m)

            # --- POIs y Servicios ---
            if method_u == "GET" and path == "/v1/services/nearby":
                lat = _parse_float_param(query, "lat", default=None)
                lon = _parse_float_param(query, "lon", default=None)
                radius_m = _parse_float_param(query, "radius_m", default=5000.0)
                category = query.get("category", [None])[0]
                open_24h = _parse_bool_param(query, "open_24h")
                ev_conn = query.get("ev_connector", [None])[0]
                q_txt = query.get("q", [None])[0]
                assert radius_m is not None
                return HTTPStatus.OK, self.storage.query_services_nearby(
                    lat=lat,
                    lon=lon,
                    radius_m=radius_m,
                    category=category,
                    open_24h=open_24h,
                    ev_connector=ev_conn,
                    query_text=q_txt,
                )

            # --- Road Stats ---
            if method_u == "GET" and path == "/v1/stats/trips":
                uid = (query.get("user_id", [""])[0] or "").strip()
                granularity = (query.get("granularity", ["monthly"])[0] or "monthly").strip()
                vid = (query.get("vehicle_id", [""])[0] or "").strip() or None
                try:
                    return HTTPStatus.OK, self.storage.stats.query_stats(
                        user_id=uid, granularity=granularity, vehicle_id=vid
                    )
                except ValueError as exc:
                    raise ValidationError(str(exc), "INVALID_STATS_QUERY") from exc

            if method_u == "POST" and path == "/v1/stats/trips":
                payload = self._decode_json(body_bytes)
                try:
                    return HTTPStatus.CREATED, self.storage.stats.record_trip(payload)
                except ValueError as exc:
                    raise ValidationError(str(exc), "INVALID_TRIP_STATS") from exc

            # --- ROAD AI Fusión, OBD-II solo lectura y Suscripciones ---
            if method_u == "POST" and path == "/v1/ai/fusion":
                payload = self._decode_json(body_bytes)
                return HTTPStatus.OK, self.storage.run_ai_fusion(payload)

            if method_u == "POST" and path == "/v1/obd/parse":
                payload = self._decode_json(body_bytes)
                try:
                    return HTTPStatus.OK, self.storage.parse_obd_frame(payload)
                except ReadOnlyObdViolationError as exc:
                    return HTTPStatus.UNPROCESSABLE_ENTITY, _problem(
                        HTTPStatus.UNPROCESSABLE_ENTITY,
                        "Comando OBD-II bloqueado por política solo-lectura",
                        str(exc),
                        exc.error_code,
                        path,
                    )
                except ValueError as exc:
                    raise ValidationError(str(exc), "INVALID_OBD_FRAME") from exc

            if method_u == "GET" and path == "/v1/subscriptions":
                uid = (query.get("user_id", ["guest"])[0] or "guest").strip()
                return HTTPStatus.OK, self.storage.subscriptions.get_subscription(uid)

            if method_u == "GET" and path == "/v1/subscriptions/catalog":
                return HTTPStatus.OK, self.storage.subscriptions.get_catalog()

            if method_u == "PUT" and path == "/v1/subscriptions":
                payload = self._decode_json(body_bytes)
                try:
                    return HTTPStatus.OK, self.storage.subscriptions.set_subscription(
                        user_id=str(payload.get("user_id") or ""),
                        tier=str(payload.get("tier") or ""),
                        status=str(payload.get("status") or "ACTIVE"),
                        billing_period=_opt_str(payload, "billing_period"),
                        purchase_source=_opt_str(payload, "purchase_source"),
                        product_id=_opt_str(payload, "product_id"),
                        purchase_token=_opt_str(payload, "purchase_token"),
                    )
                except ValueError as exc:
                    raise ValidationError(str(exc), "INVALID_SUBSCRIPTION") from exc

            if method_u == "POST" and path == "/v1/subscriptions/restore":
                payload = self._decode_json(body_bytes) if body_bytes else {}
                uid = str(payload.get("user_id") or (query.get("user_id", [""])[0] or "")).strip()
                try:
                    return HTTPStatus.OK, self.storage.subscriptions.restore_subscription(
                        user_id=uid,
                        purchase_token=_opt_str(payload, "purchase_token"),
                        product_id=_opt_str(payload, "product_id"),
                        purchase_source=_opt_str(payload, "purchase_source"),
                    )
                except ValueError as exc:
                    raise ValidationError(str(exc), "INVALID_SUBSCRIPTION") from exc

            if method_u == "GET" and path == "/v1/subscriptions/check":
                uid = (query.get("user_id", ["guest"])[0] or "guest").strip()
                feat = (query.get("feature", [""])[0] or "").strip()
                sub = self.storage.subscriptions.get_subscription(uid)
                return HTTPStatus.OK, self.storage.subscriptions.check_entitlement(sub["effective_tier"], feat)

            # --- Endpoints de Ingesta (DATEX II / AEMET CAP / OSM Overpass) ---
            if method_u == "POST" and path == "/v1/ingest/datex2":
                xml_str = self._extract_xml_payload(body_bytes)
                src = (query.get("source_code", ["DGT_NAP_DATEX2"])[0] or "DGT_NAP_DATEX2").strip()
                return HTTPStatus.OK, self.storage.ingest_datex2(xml_str, source_code=src)

            if method_u == "POST" and path == "/v1/ingest/aemet":
                xml_str = self._extract_xml_payload(body_bytes)
                src = (query.get("source_code", ["AEMET_CAP"])[0] or "AEMET_CAP").strip()
                return HTTPStatus.OK, self.storage.ingest_aemet(xml_str, source_code=src)

            if method_u == "POST" and path == "/v1/ingest/osm":
                payload = self._decode_json(body_bytes)
                return HTTPStatus.OK, self.storage.ingest_osm(payload)

            return HTTPStatus.NOT_FOUND, _problem(
                HTTPStatus.NOT_FOUND,
                "Ruta no encontrada",
                f"No existe el endpoint {method_u} {path}.",
                "ENDPOINT_NOT_FOUND",
                path,
            )

        except AuthError as exc:
            return exc.status_code, _problem(
                exc.status_code,
                "Error de autenticación",
                str(exc),
                exc.error_code,
                path,
            )
        except LegalComplianceError as exc:
            return HTTPStatus.UNPROCESSABLE_ENTITY, _problem(
                HTTPStatus.UNPROCESSABLE_ENTITY,
                "Operación bloqueada por cumplimiento normativo",
                str(exc),
                exc.error_code,
                path,
            )
        except IdempotencyConflictError as exc:
            return HTTPStatus.CONFLICT, _problem(
                HTTPStatus.CONFLICT,
                "Conflicto de idempotencia",
                str(exc),
                exc.error_code,
                path,
            )
        except NotFoundError as exc:
            return HTTPStatus.NOT_FOUND, _problem(
                HTTPStatus.NOT_FOUND,
                "Recurso no encontrado",
                str(exc),
                "RESOURCE_NOT_FOUND",
                path,
            )
        except ValidationError as exc:
            status = (
                HTTPStatus.BAD_REQUEST
                if exc.error_code in ("MISSING_PARAMETER", "INVALID_PARAMETER", "INVALID_JSON")
                else HTTPStatus.UNPROCESSABLE_ENTITY
            )
            return status, _problem(
                status,
                "Error de validación",
                str(exc),
                exc.error_code,
                path,
            )
        except Exception as exc:  # pragma: no cover - defensa ante fallo inesperado
            return HTTPStatus.INTERNAL_SERVER_ERROR, _problem(
                HTTPStatus.INTERNAL_SERVER_ERROR,
                "Error interno del servidor",
                str(exc),
                "INTERNAL_ERROR",
                path,
            )

    @staticmethod
    def _decode_json(body_bytes: bytes | None) -> dict[str, Any]:
        if not body_bytes:
            raise ValidationError("Se esperaba un cuerpo JSON no vacío.", "INVALID_JSON")
        try:
            data = json.loads(body_bytes.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ValidationError("El cuerpo JSON no es válido.", "INVALID_JSON") from exc
        if not isinstance(data, dict):
            raise ValidationError("El cuerpo JSON debe ser un objeto.", "INVALID_JSON")
        return data

    @staticmethod
    def _extract_xml_payload(body_bytes: bytes | None) -> str:
        if not body_bytes:
            raise ValidationError("Se esperaba un cuerpo XML o JSON con clave 'xml'.", "INVALID_XML")
        raw_str = body_bytes.decode("utf-8").strip()
        if raw_str.startswith("{"):
            obj = json.loads(raw_str)
            if isinstance(obj, dict) and isinstance(obj.get("xml"), str):
                return obj["xml"]
        if "<" in raw_str:
            return raw_str
        raise ValidationError("Formato XML inválido.", "INVALID_XML")

    def make_http_server(self, host: str = "127.0.0.1", port: int = 8000) -> ThreadingHTTPServer:
        """Crea una instancia `ThreadingHTTPServer` conectada a esta app."""
        app = self

        class RoadguardRequestHandler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
                return

            def _send_json_response(self, status: int, payload: dict[str, Any]) -> None:
                raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
                self.send_response(int(status))
                ctype = (
                    "application/problem+json; charset=utf-8"
                    if int(status) >= 400
                    else "application/json; charset=utf-8"
                )
                self.send_header("Content-Type", ctype)
                self.send_header("Content-Length", str(len(raw)))
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                self.wfile.write(raw)

            def _handle_offline_download(self, region_code: str) -> None:
                try:
                    summary, gz_bytes = app.storage.download_offline_region(region_code)
                except NotFoundError as exc:
                    self._send_json_response(
                        HTTPStatus.NOT_FOUND,
                        _problem(HTTPStatus.NOT_FOUND, "Región no encontrada", str(exc), "REGION_NOT_FOUND", self.path),
                    )
                    return

                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", "application/gzip")
                self.send_header("Content-Length", str(len(gz_bytes)))
                self.send_header("X-Package-Sha256", summary["sha256_checksum"])
                self.send_header("X-Package-Version", summary["package_version"])
                self.send_header("Content-Disposition", f'attachment; filename="{summary["region_code"]}.rgpkg.json.gz"')
                self.end_headers()
                self.wfile.write(gz_bytes)

            def _handle_sse_stream(self, parsed_query: dict[str, list[str]]) -> None:
                bbox_tuple: tuple[float, float, float, float] | None = None
                raw_bbox = (parsed_query.get("bbox", [""])[0] or "").strip()
                if raw_bbox:
                    try:
                        bbox_tuple = parse_bbox(raw_bbox)
                    except ValueError as exc:
                        self._send_json_response(
                            HTTPStatus.BAD_REQUEST,
                            _problem(HTTPStatus.BAD_REQUEST, "bbox inválido", str(exc), "INVALID_BBOX", self.path),
                        )
                        return

                last_id_raw = _get_header_ci(self.headers, "Last-Event-ID") or parsed_query.get("since_id", [None])[0]
                since_id = int(last_id_raw) if last_id_raw and str(last_id_raw).isdigit() else None
                once_mode = (parsed_query.get("once", ["false"])[0] or "false").lower() in ("true", "1", "yes")
                max_events_raw = parsed_query.get("max_events", [None])[0]
                max_events = int(max_events_raw) if max_events_raw and max_events_raw.isdigit() else None

                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", "text/event-stream; charset=utf-8")
                self.send_header("Cache-Control", "no-cache")
                self.send_header("Connection", "close")
                self.end_headers()

                sent_count = 0
                recent = app.storage.realtime.query_recent(bbox=bbox_tuple, since_id=since_id)
                for ev in recent:
                    frame = format_sse_event(ev.event_id, ev.event_type, ev.payload).encode("utf-8")
                    self.wfile.write(frame)
                    self.wfile.flush()
                    sent_count += 1
                    if max_events is not None and sent_count >= max_events:
                        return

                if once_mode:
                    if sent_count == 0:
                        hb = format_sse_event("hb", "heartbeat", {"timestamp": utc_now_iso()}).encode("utf-8")
                        self.wfile.write(hb)
                        self.wfile.flush()
                    return

                sub_id, q = app.storage.realtime.subscribe(bbox=bbox_tuple)
                try:
                    while True:
                        try:
                            ev = q.get(timeout=5.0)
                            frame = format_sse_event(ev.event_id, ev.event_type, ev.payload).encode("utf-8")
                            self.wfile.write(frame)
                            self.wfile.flush()
                            sent_count += 1
                            if max_events is not None and sent_count >= max_events:
                                return
                        except queue.Empty:
                            hb = format_sse_event("hb", "heartbeat", {"timestamp": utc_now_iso()}).encode("utf-8")
                            self.wfile.write(hb)
                            self.wfile.flush()
                except (BrokenPipeError, ConnectionResetError, OSError):
                    return
                finally:
                    app.storage.realtime.unsubscribe(sub_id)

            def _handle(self, method: str) -> None:
                parsed = urlsplit(self.path)
                clean_path = parsed.path.rstrip("/") or "/"
                parsed_query = parse_qs(parsed.query, keep_blank_values=False)

                if method == "GET":
                    dl_match = OFFLINE_DL_PATH_RE.match(clean_path)
                    if dl_match:
                        self._handle_offline_download(dl_match.group(1))
                        return
                    if clean_path == "/v1/stream/events":
                        self._handle_sse_stream(parsed_query)
                        return

                length_raw = self.headers.get("Content-Length")
                body: bytes | None = None
                if length_raw:
                    try:
                        length = int(length_raw)
                    except ValueError:
                        length = 0
                    if length > 0:
                        body = self.rfile.read(length)

                status, payload = app.dispatch(
                    method,
                    self.path,
                    headers=dict(self.headers.items()),
                    body_bytes=body,
                )
                self._send_json_response(int(status), payload)

            def do_GET(self) -> None:
                self._handle("GET")

            def do_POST(self) -> None:
                self._handle("POST")

            def do_PUT(self) -> None:
                self._handle("PUT")

            def do_DELETE(self) -> None:
                self._handle("DELETE")

            def do_OPTIONS(self) -> None:
                self.send_response(HTTPStatus.NO_CONTENT)
                self.send_header("Allow", "GET, POST, PUT, DELETE, OPTIONS")
                self.send_header("Content-Length", "0")
                self.end_headers()

        return ThreadingHTTPServer((host, port), RoadguardRequestHandler)


def create_app(
    db_path: str | Path = ":memory:",
    *,
    load_reference_catalog: bool = True,
    catalog_path: str | Path | None = None,
    real_data: bool | None = None,
) -> RoadguardApp:
    """Factoría principal de la aplicación ROADGUARD (Fases 1–6)."""
    return RoadguardApp(
        db_path=db_path,
        load_reference_catalog=load_reference_catalog,
        catalog_path=catalog_path,
        real_data=real_data,
    )


def run_server(
    host: str = "127.0.0.1",
    port: int = 8000,
    db_path: str | Path = ":memory:",
    *,
    load_reference_catalog: bool = True,
    real_data: bool = False,
) -> None:
    """Arranca el servidor HTTP multi-hilo en el host y puerto indicados."""
    app = create_app(
        db_path=db_path,
        load_reference_catalog=load_reference_catalog,
        real_data=real_data,
    )
    if real_data:
        try:
            sync = app.storage.sync_radars_feed()
            print(f"[ROADGUARD] Radares oficiales sincronizados: {sync['count']} puntos.")
        except Exception as exc:
            print(f"[ROADGUARD] Aviso: no se pudieron sincronizar radares: {exc}")
    httpd = app.make_http_server(host=host, port=port)
    try:
        httpd.serve_forever()
    finally:
        httpd.server_close()
        app.close()


def build_arg_parser() -> argparse.ArgumentParser:
    """Construye el parser CLI de arranque para `python -m roadguard_api.server`."""
    parser = argparse.ArgumentParser(
        prog="roadguard_api.server",
        description="Servidor HTTP REST + SSE de ROADGUARD GPS (España).",
    )
    parser.add_argument(
        "--host",
        default=os.environ.get("ROADGUARD_HOST", "0.0.0.0"),
        help="Dirección de escucha (por defecto ROADGUARD_HOST o 0.0.0.0).",
    )
    parser.add_argument(
        "--port",
        type=int,
        default=int(os.environ.get("ROADGUARD_PORT", "8000")),
        help="Puerto TCP de escucha (por defecto ROADGUARD_PORT o 8000).",
    )
    parser.add_argument(
        "--db",
        default=os.environ.get("ROADGUARD_DB_PATH", ":memory:"),
        help="Ruta a la base de datos SQLite o ':memory:' (por defecto ROADGUARD_DB_PATH o :memory:).",
    )
    parser.add_argument(
        "--no-catalog",
        action="store_true",
        help="Desactiva la carga automática del catálogo sintético de referencia.",
    )
    parser.add_argument(
        "--real-data",
        action="store_true",
        help="Usa fuentes reales en línea: OSM/Nominatim, OSRM, Overpass y radares oficiales.",
    )
    return parser


def main(argv: list[str] | None = None) -> None:
    """Punto de entrada CLI con soporte de argumentos y variables de entorno."""
    args = build_arg_parser().parse_args(argv)
    run_server(
        host=args.host,
        port=args.port,
        db_path=args.db,
        load_reference_catalog=not args.no_catalog,
        real_data=bool(args.real_data),
    )


if __name__ == "__main__":
    main()
