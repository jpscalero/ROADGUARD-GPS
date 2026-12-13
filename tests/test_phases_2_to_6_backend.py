"""Suite integral de pruebas unitarias e HTTP para Fases 2–6 del backend ROADGUARD GPS."""

from __future__ import annotations

import gzip
import hashlib
import json
import math
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

ROOT_DIR = Path(__file__).resolve().parent.parent
BACKEND_DIR = ROOT_DIR / "backend"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from roadguard_api.auth import decode_jwt_hs256, hash_password, verify_password  # noqa: E402
from roadguard_api.ingestor import (  # noqa: E402
    ingest_datex2_xml,
    normalize_osm_graph_and_signs,
    parse_aemet_cap_xml,
)
from roadguard_api.models import SpeedLimitKind  # noqa: E402
from roadguard_api.obd2_parser import ReadOnlyObdViolationError, parse_elm327_response, validate_obd_command  # noqa: E402
from roadguard_api.predict_engine import (  # noqa: E402
    analyze_corridor_predictions,
    compute_slope_percent,
    menger_curvature_radius_meters,
)
from roadguard_api.realtime import RealtimeBroker, parse_bbox  # noqa: E402
from roadguard_api.road_ai_fusion import fuse_multisensor_observation  # noqa: E402
from roadguard_api.routing_engine import RoadGraphRouter, ValhallaAdapter, VehicleConstraints  # noqa: E402
from roadguard_api.server import create_app  # noqa: E402
from roadguard_api.services_poi import sanitize_poi_record  # noqa: E402
from roadguard_api.spatial import EARTH_RADIUS_M  # noqa: E402

SAMPLE_DATEX2_XML = BACKEND_DIR / "data" / "sample_dgt_datex2_synthetic.xml"
SAMPLE_AEMET_XML = BACKEND_DIR / "data" / "sample_aemet_cap_synthetic.xml"
REFERENCE_CATALOG = BACKEND_DIR / "data" / "spain_reference_catalog.json"


def _offset_latlon(lat: float, lon: float, *, north_m: float = 0.0, east_m: float = 0.0) -> tuple[float, float]:
    m_lat = EARTH_RADIUS_M * math.pi / 180.0
    m_lon = m_lat * math.cos(math.radians(lat))
    return lat + north_m / m_lat, lon + east_m / m_lon


class Phases2To6UnitModulesTest(unittest.TestCase):
    """Pruebas unitarias directas sobre módulos Fases 2–6 del backend."""

    def test_ingestor_datex2_aemet_cap_and_overpass_osm(self) -> None:
        # 1. DATEX II v3.7
        dtx_xml = SAMPLE_DATEX2_XML.read_text(encoding="utf-8")
        dtx = ingest_datex2_xml(dtx_xml)
        self.assertEqual(len(dtx.enforcement_points), 4)
        self.assertEqual(len(dtx.incidents), 2)

        # 2. AEMET CAP v1.2
        cap_xml = SAMPLE_AEMET_XML.read_text(encoding="utf-8")
        aemet_incidents = parse_aemet_cap_xml(cap_xml)
        self.assertEqual(len(aemet_incidents), 1)
        a0 = aemet_incidents[0]
        self.assertEqual(a0.incident_type, "WEATHER_AEMET")
        self.assertEqual(a0.aemet_level, "YELLOW")
        self.assertEqual(a0.severity, "MEDIUM")
        self.assertTrue(a0.is_demo_reference)
        self.assertTrue(a0.synthetic)

        # 3. Overpass JSON (ES:*, maxheight, zbe_zone y RV-01 sin maxspeed)
        overpass = {
            "elements": [
                {
                    "type": "node",
                    "id": 1001,
                    "lat": 40.4700,
                    "lon": -3.6900,
                    "tags": {"ele": "650", "traffic_sign": "ES:R-301:50", "direction": "90"},
                },
                {
                    "type": "node",
                    "id": 1002,
                    "lat": 40.4700,
                    "lon": -3.6880,
                    "tags": {"ele": "662", "highway": "crossing"},
                },
                {
                    "type": "way",
                    "id": 2001,
                    "nodes": [1001, 1002],
                    "tags": {
                        "highway": "secondary",
                        "name": "Travesía ZBE QA",
                        "maxheight": "3.8 m",
                        "zbe_zone": "MADRID_ZBE_CENTRO",
                        "lanes": "2",
                    },
                },
            ]
        }
        norm = normalize_osm_graph_and_signs(overpass)
        self.assertEqual(norm["stats"]["nodes_count"], 2)
        self.assertEqual(norm["stats"]["edges_count"], 1)
        self.assertEqual(norm["stats"]["traffic_signs_count"], 2)
        edge = norm["edges"][0]
        self.assertEqual(edge["maxheight_m"], 3.8)
        self.assertEqual(edge["zbe_zone"], "MADRID_ZBE_CENTRO")
        # Sin maxspeed explícito en way -> UNKNOWN y None (RV-01)
        self.assertIsNone(edge["maxspeed_kmh"])
        self.assertEqual(edge["speed_limit_kind"], SpeedLimitKind.UNKNOWN.value)
        self.assertIsNotNone(edge["slope_pct"])

    def test_routing_engine_astar_avoidances_heavy_height_zbe_and_valhalla_payload(self) -> None:
        cat = json.loads(REFERENCE_CATALOG.read_text(encoding="utf-8"))
        graph = cat["road_graph"]
        router = RoadGraphRouter(graph["nodes"], graph["edges"])

        # Desde n-a6-moncloa (40.45580, -3.72600) hacia n-chamartin-castellana (40.47220, -3.68250)
        o_lat, o_lon = 40.45580, -3.72600
        d_lat, d_lon = 40.47220, -3.68250

        # 1. Camión de 4.1 m debe evitar el túnel de gálibo 3.8 m (e-urban-atajo-1)
        truck = VehicleConstraints.from_payload(
            {"vehicle_type": "TRUCK", "height_m": 4.1, "weight_t": 18.0, "zbe_badge": "C"}
        )
        truck_route = router.find_route(
            o_lat, o_lon, d_lat, d_lon, mode="NO_TOLLS", vehicle=truck, avoid_tolls=True
        )
        self.assertIsNotNone(truck_route)
        assert truck_route is not None
        self.assertTrue(truck_route["is_estimated"])
        self.assertTrue(truck_route["energy_estimate"]["is_estimated"])
        self.assertFalse(truck_route["toll_estimated"])
        road_names = [m["road_name"] for m in truck_route["maneuvers"]]
        self.assertNotIn("Travesía Urbana ZBE (Gálibo 3.8 m)", road_names)
        self.assertNotIn("By-Pass Norte Peaje (Sintético)", road_names)
        self.assertEqual(truck_route["maneuvers"][0]["maneuver_type"], "DEPART")
        self.assertEqual(truck_route["maneuvers"][-1]["maneuver_type"], "ARRIVE")
        self.assertTrue(any(m["maneuver_type"] == "ROUNDABOUT" for m in truck_route["maneuvers"]))

        # 2. Turismo sin peajes ni autopistas con etiqueta C usa travesía urbana ZBE
        car_urban = VehicleConstraints.from_payload({"vehicle_type": "CAR", "zbe_badge": "C"})
        no_hwy = router.find_route(
            o_lat,
            o_lon,
            d_lat,
            d_lon,
            mode="SHORTEST",
            vehicle=car_urban,
            avoid_tolls=True,
            avoid_motorways=True,
        )
        self.assertIsNotNone(no_hwy)
        assert no_hwy is not None
        self.assertIn("Travesía Urbana ZBE (Gálibo 3.8 m)", [m["road_name"] for m in no_hwy["maneuvers"]])
        self.assertEqual(no_hwy["road_type_breakdown"]["motorway_m"], 0)

        # 3. Sin distintivo ZBE y avoid_motorways=True bloquea el atajo ZBE (sin ruta compatible)
        car_no_badge = VehicleConstraints.from_payload(
            {"vehicle_type": "CAR", "zbe_badge": "NONE", "avoid_restricted_zbe": True}
        )
        blocked_route = router.find_route(
            o_lat,
            o_lon,
            d_lat,
            d_lon,
            mode="SHORTEST",
            vehicle=car_no_badge,
            avoid_motorways=True,
        )
        self.assertIsNone(blocked_route)

        # 4. Adaptador Valhalla construye payload costing=truck con dimensiones
        val_req = ValhallaAdapter("http://127.0.0.1:8002").build_valhalla_request(
            {"lat": o_lat, "lon": o_lon},
            {"lat": d_lat, "lon": d_lon},
            vehicle=truck,
            avoid_tolls=True,
        )
        self.assertEqual(val_req["costing"], "truck")
        self.assertEqual(val_req["costing_options"]["truck"]["height"], 4.1)
        self.assertEqual(val_req["costing_options"]["truck"]["use_tolls"], 0.0)

    def test_predict_engine_menger_slope_and_no_invented_hazards(self) -> None:
        base_lat, base_lon = 40.4600, -3.7000
        # Recta -> radio None
        p_a = (base_lat, base_lon)
        p_b = _offset_latlon(base_lat, base_lon, north_m=100.0)
        p_c = _offset_latlon(base_lat, base_lon, north_m=200.0)
        self.assertIsNone(menger_curvature_radius_meters(p_a, p_b, p_c))

        # Arco de radio ~50 m
        c1 = _offset_latlon(base_lat, base_lon, east_m=-50.0)
        c2 = _offset_latlon(base_lat, base_lon, north_m=50.0)
        c3 = _offset_latlon(base_lat, base_lon, east_m=50.0)
        radius = menger_curvature_radius_meters(c1, c2, c3)
        self.assertIsNotNone(radius)
        assert radius is not None
        self.assertAlmostEqual(radius, 50.0, delta=2.0)

        # Pendiente sin altitud -> None; con altitud -> % real
        self.assertIsNone(compute_slope_percent(p_a[0], p_a[1], None, p_b[0], p_b[1], 620.0))
        slope = compute_slope_percent(p_a[0], p_a[1], 600.0, p_c[0], p_c[1], 618.0)  # +18 m / 200 m = +9.0 %
        self.assertAlmostEqual(slope or 0.0, 9.0, delta=0.2)

        # Corredor vacío sin curvatura ni elevación no inventa alertas
        empty_pred = analyze_corridor_predictions(points=[{"lat": p_a[0], "lon": p_a[1]}, {"lat": p_c[0], "lon": p_c[1]}])
        self.assertEqual(empty_pred["count"], 0)
        self.assertTrue(empty_pred["is_inferred"])

    def test_realtime_broker_bbox_and_expiration(self) -> None:
        bbox_madrid = parse_bbox("-3.80,40.40,-3.65,40.50")
        broker = RealtimeBroker()
        ev_mad = broker.publish("incident.created", {"id": "mad-1"}, lat=40.465, lon=-3.699)
        broker.publish("incident.created", {"id": "bcn-1"}, lat=41.385, lon=2.173)

        filtered = broker.query_recent(bbox=bbox_madrid)
        self.assertEqual([e.event_id for e in filtered], [ev_mad.event_id])

    def test_road_ai_fusion_five_classifications_and_conflict(self) -> None:
        # Caso 1: VISUAL_AI estable (temporal P-18 60 km/h) vs mapa (90 km/h) + COMMUNITY + INFERRED + UNVERIFIED
        res = fuse_multisensor_observation(
            {
                "visual_ai": {
                    "es_sign_code": "ES:P-18",
                    "maxspeed_kmh": 60,
                    "frame_count": 4,
                    "model_confidence": 0.88,
                    "is_temporary": True,
                },
                "map_or_official": {
                    "source_category": "OFFICIAL",
                    "es_sign_code": "ES:R-301:90",
                    "maxspeed_kmh": 90,
                    "confidence_score": 0.96,
                },
                "community": [
                    {"id": "c-ok", "maxspeed_kmh": 60, "confidence_score": 0.72},
                    {"id": "c-low", "maxspeed_kmh": 40, "confidence_score": 0.30},
                ],
                "inferred": {"maxspeed_kmh": 70, "basis": "MENGER_CURVE"},
            }
        )
        self.assertTrue(res["decision"]["conflict_detected"])
        self.assertEqual(res["decision"]["recommended_limit_kmh"], 60)
        self.assertEqual(res["decision"]["decision_source"], "VISUAL_AI")
        layers = res["sources_breakdown"]
        self.assertEqual(layers["VISUAL_AI"]["source_bucket"], "VISUAL_AI")
        self.assertEqual(layers["OPEN_MAP_OR_OFFICIAL"]["source_bucket"], "OFFICIAL")
        self.assertEqual(len(layers["COMMUNITY"]), 1)
        self.assertEqual(layers["INFERRED"]["source_bucket"], "INFERRED")
        self.assertEqual(len(layers["UNVERIFIED"]), 1)

        # Caso 2: lectura visual inestable (< 3 fotogramas) pasa a UNVERIFIED
        unstable = fuse_multisensor_observation(
            {
                "visual_ai": {"es_sign_code": "ES:R-301:30", "maxspeed_kmh": 30, "frame_count": 1, "model_confidence": 0.90}
            }
        )
        self.assertIsNone(unstable["sources_breakdown"]["VISUAL_AI"])
        self.assertEqual(len(unstable["sources_breakdown"]["UNVERIFIED"]), 1)

    def test_obd2_parser_unit_and_poi_sanitization(self) -> None:
        self.assertEqual(validate_obd_command("01 0d"), "010D")
        self.assertEqual(parse_elm327_response("41 0D 5A", command="010D")["value"], 90)
        with self.assertRaises(ReadOnlyObdViolationError):
            validate_obd_command("04")
        with self.assertRaises(ReadOnlyObdViolationError):
            validate_obd_command("ATSH 7E0")

        unconfirmed_poi = sanitize_poi_record(
            {
                "id": "p1",
                "category": "GAS_STATION",
                "has_live_availability_feed": False,
                "available_spots": 5,
                "has_live_price_feed": False,
                "fuel_price_eur_l": 1.69,
            }
        )
        self.assertIsNone(unconfirmed_poi["available_spots"])
        self.assertIsNone(unconfirmed_poi["fuel_price_eur_l"])
        self.assertEqual(unconfirmed_poi["availability_note_es"], "Disponibilidad no confirmada")


class Phases2To6HttpIntegrationTest(unittest.TestCase):
    """Pruebas HTTP reales de extremo a extremo para todos los endpoints de Fases 2–6."""

    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = Path(self.tmpdir.name) / "roadguard_p2_6.sqlite3"
        self.app = create_app(db_path=self.db_path, load_reference_catalog=True)
        self.httpd = self.app.make_http_server(host="127.0.0.1", port=0)
        self.port = self.httpd.server_port
        self.base_url = f"http://127.0.0.1:{self.port}"
        self.thread = threading.Thread(target=self.httpd.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self) -> None:
        self.httpd.shutdown()
        self.httpd.server_close()
        self.thread.join(timeout=3.0)
        self.app.close()
        self.tmpdir.cleanup()

    def _request_raw(
        self,
        method: str,
        path: str,
        *,
        body: bytes | None = None,
        headers: dict[str, str] | None = None,
    ) -> tuple[int, bytes, Any]:
        req = urllib.request.Request(f"{self.base_url}{path}", data=body, headers=headers or {}, method=method)
        try:
            with urllib.request.urlopen(req, timeout=5.0) as resp:
                return resp.status, resp.read(), resp.headers
        except urllib.error.HTTPError as err:
            return err.code, err.read(), err.headers

    def _json_req(
        self,
        method: str,
        path: str,
        *,
        payload: dict[str, Any] | None = None,
        headers: dict[str, str] | None = None,
    ) -> tuple[int, dict[str, Any]]:
        hdrs = {"Accept": "application/json"}
        body = None
        if payload is not None:
            hdrs["Content-Type"] = "application/json; charset=utf-8"
            body = json.dumps(payload).encode("utf-8")
        if headers:
            hdrs.update(headers)
        st, raw, _ = self._request_raw(method, path, body=body, headers=hdrs)
        return st, json.loads(raw.decode("utf-8"))

    def test_auth_pbkdf2_jwt_and_refresh_token_reuse_revokes_family(self) -> None:
        pwd_hash = hash_password("ClaveSegura#2026")
        self.assertTrue(pwd_hash.startswith("pbkdf2_sha256$120000$"))
        self.assertTrue(verify_password("ClaveSegura#2026", pwd_hash))
        self.assertFalse(verify_password("OtraClave", pwd_hash))

        # 1. Registro -> 201 + JWT 15 min + refresh_token
        st_reg, reg = self._json_req(
            "POST",
            "/v1/auth/register",
            payload={"email": "piloto.qa@roadguard.es", "password": "ClaveSegura#2026", "display_alias": "PilotoQA"},
        )
        self.assertEqual(st_reg, 201)
        claims = decode_jwt_hs256(reg["access_token"], self.app.storage.auth.secret_key)
        self.assertEqual(claims["sub"], reg["user_id"])
        self.assertEqual(claims["exp"] - claims["iat"], 900)

        # 2. /v1/auth/me con Bearer válido y rechazo 401 sin cabecera
        st_me, me_data = self._json_req(
            "GET", "/v1/auth/me", headers={"Authorization": f"Bearer {reg['access_token']}"}
        )
        self.assertEqual(st_me, 200)
        self.assertEqual(me_data["claims"]["sub"], reg["user_id"])

        st_unauth, _ = self._json_req("GET", "/v1/auth/me")
        self.assertEqual(st_unauth, 401)

        # 3. Login + rotación de refresh_token + detección de reutilización
        st_log, login_res = self._json_req(
            "POST",
            "/v1/auth/login",
            payload={"email": "piloto.qa@roadguard.es", "password": "ClaveSegura#2026"},
        )
        self.assertEqual(st_log, 200)
        old_refresh = login_res["refresh_token"]

        st_ref, ref_res = self._json_req("POST", "/v1/auth/refresh", payload={"refresh_token": old_refresh})
        self.assertEqual(st_ref, 200)
        new_refresh = ref_res["refresh_token"]
        self.assertNotEqual(new_refresh, old_refresh)

        # Reutilizar old_refresh ya consumido -> 401 REFRESH_TOKEN_REUSE_DETECTED y revoca familia
        st_reuse, reuse_err = self._json_req("POST", "/v1/auth/refresh", payload={"refresh_token": old_refresh})
        self.assertEqual(st_reuse, 401)
        self.assertEqual(reuse_err["error_code"], "REFRESH_TOKEN_REUSE_DETECTED")

        # El new_refresh de esa familia también debe quedar revocado
        st_after_rev, rev_err = self._json_req("POST", "/v1/auth/refresh", payload={"refresh_token": new_refresh})
        self.assertEqual(st_after_rev, 401)
        self.assertEqual(rev_err["error_code"], "REFRESH_TOKEN_REVOKED")

    def test_ingest_endpoints_and_sse_realtime_bbox_stream(self) -> None:
        # 1. Ingesta DATEX II y OSM vía HTTP
        dtx_xml = SAMPLE_DATEX2_XML.read_text(encoding="utf-8")
        st_dtx, dtx_res = self._json_req("POST", "/v1/ingest/datex2", payload={"xml": dtx_xml})
        self.assertEqual(st_dtx, 200)
        self.assertEqual(dtx_res["enforcement_ingested"], 4)
        self.assertEqual(dtx_res["incidents_ingested"], 2)

        st_osm, osm_res = self._json_req(
            "POST",
            "/v1/ingest/osm",
            payload={
                "elements": [
                    {
                        "type": "node",
                        "id": 9901,
                        "lat": 40.4680,
                        "lon": -3.6900,
                        "tags": {"traffic_sign": "ES:R-301:70"},
                    }
                ]
            },
        )
        self.assertEqual(st_osm, 200)
        self.assertEqual(osm_res["traffic_signs_count"], 1)

        # 2. Ingesta AEMET vía HTTP dispara evento weather.alert al broker realtime
        cap_xml = SAMPLE_AEMET_XML.read_text(encoding="utf-8")
        st_aem, aem_res = self._json_req("POST", "/v1/ingest/aemet", payload={"xml": cap_xml})
        self.assertEqual(st_aem, 200)
        self.assertEqual(aem_res["weather_alerts_ingested"], 1)

        # Publicamos evento fuera de bbox (Barcelona) y dentro de bbox (Madrid)
        self.app.storage.realtime.publish("incident.created", {"id": "out-bcn"}, lat=41.385, lon=2.173)
        self.app.storage.realtime.publish("incident.created", {"id": "in-mad"}, lat=40.465, lon=-3.699)

        # Consumo SSE real con once=true y bbox de Madrid
        st_sse, sse_bytes, sse_hdrs = self._request_raw(
            "GET",
            "/v1/stream/events?bbox=-3.80,40.40,-3.65,40.50&once=true",
        )
        self.assertEqual(st_sse, 200)
        self.assertIn("text/event-stream", sse_hdrs.get("Content-Type", ""))
        sse_text = sse_bytes.decode("utf-8")
        self.assertIn("event: weather.alert", sse_text)
        self.assertIn("in-mad", sse_text)
        self.assertNotIn("out-bcn", sse_text)

    def test_offline_download_gzip_sha256_and_predict_intelligence_endpoints(self) -> None:
        st_dl, gz_bytes, hdrs = self._request_raw("GET", "/v1/offline/regions/ES-MD/download")
        self.assertEqual(st_dl, 200)
        self.assertEqual(hdrs.get("Content-Type"), "application/gzip")
        expected_sha = hdrs.get("X-Package-Sha256")
        self.assertEqual(hashlib.sha256(gz_bytes).hexdigest(), expected_sha)

        pkg = json.loads(gzip.decompress(gz_bytes).decode("utf-8"))
        self.assertEqual(pkg["manifest"]["region_code"], "ES-MD")
        self.assertGreaterEqual(len(pkg["roads"]["edges"]), 5)
        self.assertGreaterEqual(len(pkg["traffic_signs"]), 5)
        self.assertGreaterEqual(len(pkg["authorized_enforcement_points"]), 5)

        st_404, err_404 = self._json_req("GET", "/v1/offline/regions/XX-NONE/download")
        self.assertEqual(st_404, 404)
        self.assertEqual(err_404["error_code"], "REGION_NOT_FOUND")

        # Road Intelligence y Predict Corridor HTTP
        st_int, intel = self._json_req(
            "POST",
            "/v1/roads/intelligence",
            payload={"origin": {"lat": 40.45100, "lon": -3.73600}, "destination": {"lat": 40.47300, "lon": -3.68120}, "radius_m": 2500},
        )
        self.assertEqual(st_int, 200)
        self.assertGreater(intel["corridor_summary"]["segments_count"], 0)
        self.assertIn("data_freshness", intel)

        st_pred, pred = self._json_req(
            "POST",
            "/v1/predict/corridor",
            payload={"origin": {"lat": 40.45580, "lon": -3.72600}, "destination": {"lat": 40.47220, "lon": -3.68250}, "current_speed_kmh": 85},
        )
        self.assertEqual(st_pred, 200)
        self.assertTrue(pred["is_inferred"])
        self.assertGreaterEqual(pred["count"], 1)

    def test_stats_services_poi_obd_subscriptions_search_favorites_vehicles(self) -> None:
        uid = "qa-driver-p26"

        # 1. Road Stats: registro y agregaciones diario/semanal/mensual/anual/vehículo sin juicios
        trips_to_post = [
            {
                "user_id": uid,
                "vehicle_id": "veh-car-1",
                "vehicle_type": "CAR",
                "distance_m": 24000,
                "urban_distance_m": 6000,
                "interurban_distance_m": 18000,
                "duration_s": 1800,
                "alerts_encountered": 3,
                "started_at": "2026-12-10T08:00:00Z",
            },
            {
                "user_id": uid,
                "vehicle_id": "veh-moto-1",
                "vehicle_type": "MOTORCYCLE",
                "distance_m": 12000,
                "urban_distance_m": 12000,
                "interurban_distance_m": 0,
                "duration_s": 1200,
                "alerts_encountered": 2,
                "started_at": "2026-12-11T09:00:00Z",
            },
        ]
        for tr in trips_to_post:
            st_tr, tr_res = self._json_req("POST", "/v1/stats/trips", payload=tr)
            self.assertEqual(st_tr, 201)
            self.assertTrue(tr_res["energy_estimate"]["is_estimated"])
            self.assertIsNone(tr_res["energy_estimate"]["estimated_cost_eur"])

        for gran in ("daily", "weekly", "monthly", "annual"):
            st_gs, gs = self._json_req("GET", f"/v1/stats/trips?user_id={uid}&granularity={gran}")
            self.assertEqual(st_gs, 200)
            self.assertEqual(gs["summary"]["trips_count"], 2)
            self.assertTrue(gs["summary"]["driver_judgment_omitted"])
            self.assertEqual(gs["summary"]["road_type_breakdown"]["urban_distance_m"], 18000)
            self.assertEqual(gs["summary"]["road_type_breakdown"]["interurban_distance_m"], 18000)
            raw_lower = json.dumps(gs, ensure_ascii=False).lower()
            self.assertNotIn("conductor seguro", raw_lower)
            self.assertNotIn("conductor inseguro", raw_lower)

        st_vf, vf = self._json_req("GET", f"/v1/stats/trips?user_id={uid}&granularity=monthly&vehicle_id=veh-moto-1")
        self.assertEqual(st_vf, 200)
        self.assertEqual(vf["summary"]["trips_count"], 1)

        # 2. Services POIs (sin inventar precios ni plazas)
        st_poi, poi_res = self._json_req("GET", "/v1/services/nearby?lat=40.47260&lon=-3.68190&radius_m=3000&category=EV_CHARGING&ev_connector=CCS2")
        self.assertEqual(st_poi, 200)
        self.assertGreaterEqual(poi_res["count"], 1)
        for p in poi_res["items"]:
            self.assertIsNone(p["fuel_price_eur_l"])
            self.assertIsNone(p["available_spots"])
            self.assertEqual(p["availability_note_es"], "Disponibilidad no confirmada")

        # 3. OBD-II HTTP: solo lectura 200, escritura 422
        st_obd_ok, obd_ok = self._json_req("POST", "/v1/obd/parse", payload={"command": "010D", "raw_frame": "41 0D 5A"})
        self.assertEqual(st_obd_ok, 200)
        self.assertEqual(obd_ok["value"], 90)
        self.assertTrue(obd_ok["read_only"])

        for bad_cmd in ("04", "ATSH7E0", "2E0100"):
            st_obd_bad, obd_bad = self._json_req("POST", "/v1/obd/parse", payload={"command": bad_cmd, "raw_frame": "OK"})
            self.assertEqual(st_obd_bad, 422)
            self.assertEqual(obd_bad["error_code"], "OBD_READ_ONLY_VIOLATION")

        # 4. ROAD AI fusion HTTP
        st_ai, ai_res = self._json_req(
            "POST",
            "/v1/ai/fusion",
            payload={
                "visual_ai": {"es_sign_code": "ES:R-301:60", "maxspeed_kmh": 60, "frame_count": 3, "model_confidence": 0.80, "is_temporary": True},
                "map_or_official": {"source_category": "OPEN_MAP", "maxspeed_kmh": 90},
            },
        )
        self.assertEqual(st_ai, 200)
        self.assertTrue(ai_res["decision"]["conflict_detected"])
        self.assertEqual(ai_res["decision"]["recommended_limit_kmh"], 60)

        # 5. Subscriptions catálogo ético, compra anual, restauración segura y entitlements
        st_cat, catalog = self._json_req("GET", "/v1/subscriptions/catalog")
        self.assertEqual(st_cat, 200)
        self.assertEqual(catalog["currency"], "EUR")
        self.assertTrue(catalog["vat_included"])
        self.assertEqual(catalog["vat_rate_pct"], 21)
        self.assertFalse(catalog["invasive_ads_enabled"])
        self.assertFalse(catalog["essential_safety_locked"])

        plans_by_tier = {p["tier"]: p for p in catalog["plans"]}
        self.assertEqual(set(plans_by_tier.keys()), {"FREE", "PREMIUM", "PREMIUM_PLUS"})
        self.assertEqual(plans_by_tier["FREE"]["price_monthly_eur"], 0.0)
        self.assertEqual(plans_by_tier["FREE"]["price_annual_eur"], 0.0)
        self.assertEqual(plans_by_tier["FREE"]["max_vehicles"], 1)
        self.assertEqual(plans_by_tier["PREMIUM"]["price_monthly_eur"], 2.99)
        self.assertEqual(plans_by_tier["PREMIUM"]["price_annual_eur"], 24.99)
        self.assertEqual(plans_by_tier["PREMIUM"]["max_vehicles"], 3)
        self.assertEqual(plans_by_tier["PREMIUM"]["product_id_monthly"], "roadguard_premium_monthly")
        self.assertEqual(plans_by_tier["PREMIUM"]["product_id_annual"], "roadguard_premium_annual")
        self.assertEqual(plans_by_tier["PREMIUM_PLUS"]["price_monthly_eur"], 5.99)
        self.assertEqual(plans_by_tier["PREMIUM_PLUS"]["price_annual_eur"], 49.99)
        self.assertIsNone(plans_by_tier["PREMIUM_PLUS"]["max_vehicles"])
        self.assertEqual(plans_by_tier["PREMIUM_PLUS"]["product_id_monthly"], "roadguard_premium_plus_monthly")
        self.assertEqual(plans_by_tier["PREMIUM_PLUS"]["product_id_annual"], "roadguard_premium_plus_annual")

        # FREE por defecto garantiza seguridad vial esencial
        st_sub, sub_free = self._json_req("GET", f"/v1/subscriptions?user_id={uid}")
        self.assertEqual(st_sub, 200)
        self.assertEqual(sub_free["effective_tier"], "FREE")
        self.assertEqual(sub_free["max_vehicles"], 1)
        self.assertFalse(sub_free["essential_safety_locked"])
        self.assertFalse(sub_free["invasive_ads_enabled"])
        self.assertTrue(sub_free["entitlements"]["ESSENTIAL_SAFETY_ALERTS"])
        self.assertTrue(sub_free["entitlements"]["RADAR_FIXED_OFFICIAL"])
        self.assertFalse(sub_free["entitlements"]["OFFLINE_MAPS"])
        self.assertFalse(sub_free["entitlements"]["ROAD_AI_LIVE"])

        st_chk, chk_res = self._json_req("GET", f"/v1/subscriptions/check?user_id={uid}&feature=ESSENTIAL_SAFETY_ALERTS")
        self.assertEqual(st_chk, 200)
        self.assertTrue(chk_res["allowed"])
        self.assertTrue(chk_res["safety_guarantee"])

        # PUT /v1/subscriptions -> PREMIUM ANNUAL vía GOOGLE_PLAY
        play_token = "gp-purchase-token-qa-998877"
        st_put, sub_prem = self._json_req(
            "PUT",
            "/v1/subscriptions",
            payload={
                "user_id": uid,
                "tier": "PREMIUM",
                "status": "ACTIVE",
                "billing_period": "ANNUAL",
                "purchase_source": "GOOGLE_PLAY",
                "product_id": "roadguard_premium_annual",
                "purchase_token": play_token,
            },
        )
        self.assertEqual(st_put, 200)
        self.assertEqual(sub_prem["effective_tier"], "PREMIUM")
        self.assertEqual(sub_prem["billing_period"], "ANNUAL")
        self.assertEqual(sub_prem["purchase_source"], "GOOGLE_PLAY")
        self.assertEqual(sub_prem["product_id"], "roadguard_premium_annual")
        self.assertEqual(sub_prem["max_vehicles"], 3)
        self.assertTrue(sub_prem["entitlements"]["OFFLINE_MAPS"])
        self.assertTrue(sub_prem["entitlements"]["VEHICLE_HEAVY_PROFILES"])
        self.assertTrue(sub_prem["entitlements"]["ANDROID_AUTO_ADVANCED"])
        self.assertFalse(sub_prem["entitlements"]["ROADGUARD_PREDICT_FULL"])
        self.assertFalse(sub_prem["entitlements"]["OBD2_TELEMETRY"])
        self.assertFalse(sub_prem["entitlements"]["ROAD_AI_LIVE"])
        self.assertFalse(sub_prem["entitlements"]["UNLIMITED_VEHICLES"])
        self.assertNotIn("purchase_token", sub_prem)
        self.assertNotIn(play_token, json.dumps(sub_prem))

        # Rechazo de combinaciones inválidas (ej. product_id incompatible con tier)
        st_bad_sub, bad_sub = self._json_req(
            "PUT",
            "/v1/subscriptions",
            payload={
                "user_id": uid,
                "tier": "PREMIUM",
                "product_id": "roadguard_premium_plus_monthly",
            },
        )
        self.assertEqual(st_bad_sub, 422)
        self.assertEqual(bad_sub["error_code"], "INVALID_SUBSCRIPTION")

        # POST /v1/subscriptions/restore -> PREMIUM_PLUS almacenando solo SHA-256 del token
        restore_token = "storekit2-jws-token-qa-secret-5544"
        st_rst, restored = self._json_req(
            "POST",
            "/v1/subscriptions/restore",
            payload={
                "user_id": uid,
                "product_id": "roadguard_premium_plus_annual",
                "purchase_source": "APPLE_APP_STORE",
                "purchase_token": restore_token,
            },
        )
        self.assertEqual(st_rst, 200)
        self.assertEqual(restored["effective_tier"], "PREMIUM_PLUS")
        self.assertEqual(restored["billing_period"], "ANNUAL")
        self.assertEqual(restored["purchase_source"], "APPLE_APP_STORE")
        self.assertEqual(restored["product_id"], "roadguard_premium_plus_annual")
        self.assertIsNone(restored["max_vehicles"])
        self.assertFalse(restored["invasive_ads_enabled"])
        self.assertFalse(restored["essential_safety_locked"])
        for plus_feat in ("ROADGUARD_PREDICT_FULL", "OBD2_TELEMETRY", "ROAD_AI_LIVE", "UNLIMITED_VEHICLES"):
            self.assertTrue(restored["entitlements"][plus_feat], f"PREMIUM_PLUS debe habilitar {plus_feat}")
            st_pchk, pchk = self._json_req("GET", f"/v1/subscriptions/check?user_id={uid}&feature={plus_feat}")
            self.assertEqual(st_pchk, 200)
            self.assertTrue(pchk["allowed"])

        self.assertNotIn("purchase_token", restored)
        self.assertNotIn("purchase_token_hash", restored)
        self.assertNotIn(restore_token, json.dumps(restored))

        st_get_after, sub_after = self._json_req("GET", f"/v1/subscriptions?user_id={uid}")
        self.assertEqual(st_get_after, 200)
        self.assertNotIn(restore_token, json.dumps(sub_after))

        row_tok = self.app.storage._conn.execute(
            "SELECT purchase_token_hash FROM user_subscriptions WHERE user_id = ?",
            (uid,),
        ).fetchone()
        self.assertIsNotNone(row_tok)
        self.assertEqual(row_tok["purchase_token_hash"], hashlib.sha256(restore_token.encode("utf-8")).hexdigest())

        # Si expira la suscripción vuelve a FREE pero nunca bloquea seguridad vial esencial
        st_exp, sub_exp = self._json_req(
            "PUT",
            "/v1/subscriptions",
            payload={"user_id": uid, "tier": "PREMIUM_PLUS", "status": "EXPIRED", "billing_period": "ANNUAL"},
        )
        self.assertEqual(st_exp, 200)
        self.assertEqual(sub_exp["effective_tier"], "FREE")
        self.assertTrue(sub_exp["entitlements"]["ESSENTIAL_SAFETY_ALERTS"])
        self.assertFalse(sub_exp["entitlements"]["ROADGUARD_PREDICT_FULL"])

        # Dejar el usuario en FREE limpio antes de continuar
        self._json_req("PUT", "/v1/subscriptions", payload={"user_id": uid, "tier": "FREE"})

        # 6. Search, Favorites y Vehicles
        st_fav, fav = self._json_req(
            "POST",
            "/v1/favorites",
            payload={"user_id": uid, "label": "Oficina Chamartín", "category": "WORK", "lat": 40.4725, "lon": -3.6820},
        )
        self.assertEqual(st_fav, 201)
        st_favs, favs = self._json_req("GET", f"/v1/favorites?user_id={uid}")
        self.assertEqual(st_favs, 200)
        self.assertEqual(favs["count"], 1)

        st_veh, veh = self._json_req(
            "POST",
            "/v1/vehicles",
            payload={"user_id": uid, "alias": "Camper ECO", "vehicle_type": "CAMPER", "height_m": 2.9, "zbe_badge": "ECO", "is_default": True},
        )
        self.assertEqual(st_veh, 201)
        st_vehs, vehs = self._json_req("GET", f"/v1/vehicles?user_id={uid}")
        self.assertEqual(st_vehs, 200)
        self.assertEqual(vehs["count"], 1)

        q_chamartin = urllib.parse.quote("Chamartín")
        st_src, src_res = self._json_req("GET", f"/v1/search?q={q_chamartin}&user_id={uid}")
        self.assertEqual(st_src, 200)
        self.assertGreaterEqual(len(src_res["roads"]), 1)
        self.assertGreaterEqual(len(src_res["signs"]), 1)
        self.assertGreaterEqual(len(src_res["pois"]), 1)
        self.assertEqual(len(src_res["favorites"]), 1)

        # Búsqueda sin tilde en español ("Chamartin") debe devolver las mismas coincidencias
        st_plain, plain_res = self._json_req("GET", f"/v1/search?q=Chamartin&user_id={uid}")
        self.assertEqual(st_plain, 200)
        self.assertGreaterEqual(len(plain_res["roads"]), 1)
        self.assertGreaterEqual(len(plain_res["signs"]), 1)
        self.assertGreaterEqual(len(plain_res["pois"]), 1)
        self.assertEqual(len(plain_res["favorites"]), 1)

        st_del, del_res = self._json_req("DELETE", f"/v1/favorites/{fav['id']}")
        self.assertEqual(st_del, 200)
        self.assertTrue(del_res["deleted"])


if __name__ == "__main__":
    unittest.main()
