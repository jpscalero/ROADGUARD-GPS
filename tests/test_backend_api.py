"""Suite de pruebas de integración HTTP sobre el backend Fase 1 de ROADGUARD GPS."""

from __future__ import annotations

import json
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

ROOT_DIR = Path(__file__).resolve().parent.parent
BACKEND_DIR = ROOT_DIR / "backend"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from roadguard_api.server import create_app  # noqa: E402


class BackendApiIntegrationTest(unittest.TestCase):
    """Levanta `roadguard_api.server` en 127.0.0.1:0 con SQLite temporal por caso."""

    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = Path(self.tmpdir.name) / "roadguard_test.sqlite3"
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

    def _request(
        self,
        method: str,
        path: str,
        *,
        payload: dict[str, Any] | None = None,
        headers: dict[str, str] | None = None,
    ) -> tuple[int, dict[str, Any], str]:
        url = f"{self.base_url}{path}"
        body = json.dumps(payload).encode("utf-8") if payload is not None else None
        req_headers = {"Accept": "application/json"}
        if body is not None:
            req_headers["Content-Type"] = "application/json; charset=utf-8"
        if headers:
            req_headers.update(headers)

        req = urllib.request.Request(url, data=body, headers=req_headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=5.0) as resp:
                raw = resp.read().decode("utf-8")
                return resp.status, json.loads(raw), resp.headers.get("Content-Type", "")
        except urllib.error.HTTPError as err:
            raw = err.read().decode("utf-8")
            return err.code, json.loads(raw), err.headers.get("Content-Type", "")

    def test_health_and_signs_nearby_preserve_unknown_limit_rule(self) -> None:
        status, health, _ = self._request("GET", "/health")
        self.assertEqual(status, 200)
        self.assertEqual(health["status"], "ok")
        self.assertEqual(health["service"], "roadguard-api")

        # Zona Chamartín rumbo Este (90°)
        status, signs_data, _ = self._request(
            "GET",
            "/v1/signs/nearby?lat=40.47300&lon=-3.68210&radius_m=1200&bearing=90&max_lateral_m=150",
        )
        self.assertEqual(status, 200)
        self.assertGreaterEqual(signs_data["count"], 1)
        self.assertIn("prevalece siempre", signs_data["disclaimer_es"].lower())

        by_id = {item["id"]: item for item in signs_data["items"]}
        self.assertIn("sign-chamartin-unknown-limit", by_id)
        unknown_sign = by_id["sign-chamartin-unknown-limit"]
        self.assertEqual(unknown_sign["speed_limit_kind"], "UNKNOWN")
        self.assertIsNone(unknown_sign["maxspeed_kmh"])

    def test_enforcement_strictly_separates_radar_and_camera(self) -> None:
        # Solo RADAR en M-30 sentido Este
        status, radar_res, _ = self._request(
            "GET",
            "/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=ES&device_category=RADAR",
        )
        self.assertEqual(status, 200)
        self.assertGreaterEqual(radar_res["count"], 1)
        radar_ids = {item["id"] for item in radar_res["items"]}
        self.assertIn("enf-m30-radar-fixed-e", radar_ids)
        # Sentido contrario (270°) y vía de servicio paralela (~89 m lateral > 35 m) no deben entrar
        self.assertNotIn("enf-m30-radar-fixed-w", radar_ids)
        self.assertNotIn("enf-m30-parallel-service-radar", radar_ids)
        for item in radar_res["items"]:
            self.assertEqual(item["device_category"], "RADAR")
            self.assertIsNone(item["camera_purpose_note"])

        # Solo CAMERA en M-30 sentido Este (sin speed_limit_kmh inventado)
        status, cam_res, _ = self._request(
            "GET",
            "/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=ES&device_category=CAMERA",
        )
        self.assertEqual(status, 200)
        self.assertGreaterEqual(cam_res["count"], 1)
        cam_ids = {item["id"] for item in cam_res["items"]}
        self.assertIn("enf-m30-camera-cctv", cam_ids)
        self.assertNotIn("enf-m30-radar-fixed-e", cam_ids)
        for cam in cam_res["items"]:
            self.assertEqual(cam["device_category"], "CAMERA")
            self.assertIsNone(cam["speed_limit_kmh"])
            self.assertTrue(bool(cam["camera_purpose_note"]))

    def test_enforcement_geo_compliance_es_fr_de_ch(self) -> None:
        base_q = "/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90"

        # España: avisador legal con pines exactos
        st_es, es_data, _ = self._request("GET", f"{base_q}&country=ES")
        self.assertEqual(st_es, 200)
        self.assertEqual(es_data["compliance_mode"], "ES_AVISADOR_LEGAL")
        self.assertFalse(es_data["alerts_disabled"])
        self.assertFalse(es_data["purged"])
        self.assertGreaterEqual(es_data["count"], 2)

        # Francia: Décret 2012-3 -> radares transformados en Zones de danger sin pin exacto
        st_fr, fr_data, _ = self._request("GET", f"{base_q}&country=FR")
        self.assertEqual(st_fr, 200)
        self.assertEqual(fr_data["compliance_mode"], "FR_ZONES_DE_DANGER")
        self.assertFalse(fr_data["alerts_disabled"])
        fr_radars = [x for x in fr_data["items"] if x["device_category"] == "RADAR"]
        self.assertGreaterEqual(len(fr_radars), 1)
        for zr in fr_radars:
            self.assertEqual(zr["device_subtype"], "FR_ZONE_DE_DANGER")
            self.assertTrue(zr["exact_pin_suppressed"])
            self.assertGreaterEqual(zr["zone_radius_m"], 300)

        # Alemania: StVO § 23 Abs. 1c -> alertas bloqueadas en marcha
        st_de, de_data, _ = self._request("GET", f"{base_q}&country=DE")
        self.assertEqual(st_de, 200)
        self.assertEqual(de_data["compliance_mode"], "DE_DISABLED_STVO_23_1C")
        self.assertTrue(de_data["alerts_disabled"])
        self.assertFalse(de_data["purged"])
        self.assertEqual(de_data["count"], 0)
        self.assertEqual(de_data["items"], [])

        # Suiza: SVG Art. 57b -> bloqueo estricto + purga
        st_ch, ch_data, _ = self._request("GET", f"{base_q}&country=CH")
        self.assertEqual(st_ch, 200)
        self.assertEqual(ch_data["compliance_mode"], "CH_PURGED_SVG_57B")
        self.assertTrue(ch_data["alerts_disabled"])
        self.assertTrue(ch_data["purged"])
        self.assertEqual(ch_data["count"], 0)
        self.assertEqual(ch_data["items"], [])

    def test_incidents_nearby_returns_seeded_srti_and_aemet(self) -> None:
        status, data, _ = self._request(
            "GET",
            "/v1/incidents/nearby?lat=40.46600&lon=-3.69400&radius_m=10000",
        )
        self.assertEqual(status, 200)
        ids = {inc["id"] for inc in data["items"]}
        self.assertIn("inc-m30-obras-srti", ids)
        self.assertIn("inc-a6-retencion-srti", ids)
        self.assertIn("inc-chamartin-aemet-niebla", ids)

    def test_reports_idempotency_conflict_legal_block_and_confirmations(self) -> None:
        valid_payload = {
            "user_id": "driver-author-1",
            "report_category": "OBSTACLE",
            "lat": 40.46500,
            "lon": -3.69800,
            "bearing_deg": 90,
            "note_es": "Objeto caído en arcén derecho",
        }
        idem_key = "idem-report-0001"

        # Creación inicial 201
        st1, rep1, _ = self._request(
            "POST",
            "/v1/reports",
            payload=valid_payload,
            headers={"Idempotency-Key": idem_key},
        )
        self.assertEqual(st1, 201)
        report_id = rep1["report_id"]
        self.assertEqual(rep1["report_category"], "OBSTACLE")
        self.assertIn("confidence_breakdown", rep1)
        self.assertEqual(rep1["confidence_breakdown"]["veto_gate"], 1)

        # Repetición idempotente con mismo payload devuelve mismo report_id
        st_replay, rep_replay, _ = self._request(
            "POST",
            "/v1/reports",
            payload=valid_payload,
            headers={"Idempotency-Key": idem_key},
        )
        self.assertEqual(st_replay, 201)
        self.assertEqual(rep_replay["report_id"], report_id)

        # Misma Idempotency-Key con distinto payload -> 409 Conflict
        changed_payload = dict(valid_payload, note_es="Texto distinto con misma clave")
        st_conflict, err_conflict, ctype = self._request(
            "POST",
            "/v1/reports",
            payload=changed_payload,
            headers={"Idempotency-Key": idem_key},
        )
        self.assertEqual(st_conflict, 409)
        self.assertEqual(err_conflict["error_code"], "IDEMPOTENCY_CONFLICT")
        self.assertIn("application/problem+json", ctype)

        # Rechazo legal estricto de categorías prohibidas
        for forbidden_cat in ("ALCOHOL_CHECKPOINT", "DRUG_CHECKPOINT", "POLICE_CONTROL"):
            st_forb, err_forb, _ = self._request(
                "POST",
                "/v1/reports",
                payload={
                    "user_id": "driver-author-1",
                    "report_category": forbidden_cat,
                    "lat": 40.46500,
                    "lon": -3.69800,
                },
                headers={"Idempotency-Key": f"idem-forb-{forbidden_cat}"},
            )
            self.assertEqual(st_forb, 422)
            self.assertEqual(err_forb["error_code"], "LEGAL_CATEGORY_FORBIDDEN")

        # Rechazo léxico en nota aunque categoría sea válida
        st_lex, err_lex, _ = self._request(
            "POST",
            "/v1/reports",
            payload={
                "user_id": "driver-author-2",
                "report_category": "OBSTACLE",
                "lat": 40.46500,
                "lon": -3.69800,
                "note_es": "Ojo control policial y alcoholemia",
            },
            headers={"Idempotency-Key": "idem-forb-lexical-1"},
        )
        self.assertEqual(st_lex, 422)
        self.assertEqual(err_lex["error_code"], "LEGAL_CONTENT_FORBIDDEN")

        # Confirmación STILL_PRESENT dentro de radio permitido
        st_conf1, conf1, _ = self._request(
            "POST",
            f"/v1/reports/{report_id}/confirm",
            payload={
                "user_id": "voter-1",
                "vote": "STILL_PRESENT",
                "lat": 40.46510,
                "lon": -3.69805,
            },
            headers={"Idempotency-Key": "idem-confirm-0001"},
        )
        self.assertEqual(st_conf1, 200)
        self.assertEqual(conf1["vote"], "STILL_PRESENT")
        self.assertGreater(conf1["updated_confidence_score"], rep1["confidence_score"])

        # Refutación RESOLVED por otro usuario reduce confianza
        st_conf2, conf2, _ = self._request(
            "POST",
            f"/v1/reports/{report_id}/confirm",
            payload={
                "user_id": "voter-2",
                "vote": "RESOLVED",
                "lat": 40.46512,
                "lon": -3.69802,
            },
            headers={"Idempotency-Key": "idem-confirm-0002"},
        )
        self.assertEqual(st_conf2, 200)
        self.assertEqual(conf2["vote"], "RESOLVED")
        self.assertLess(conf2["updated_confidence_score"], conf1["updated_confidence_score"])

    def test_routes_compare_and_offline_regions(self) -> None:
        st_rt, rt_data, _ = self._request(
            "POST",
            "/v1/routes/compare",
            payload={
                "origin": {"lat": 40.45100, "lon": -3.73600},
                "destination": {"lat": 40.47300, "lon": -3.68120},
                "vehicle": {"height_cm": 410, "weight_kg": 18000},
                "preferences": {"avoid_tolls": False},
            },
        )
        self.assertEqual(st_rt, 200)
        self.assertTrue(rt_data["is_estimated"])
        self.assertIn("estimaciones orientativas", rt_data["estimation_disclaimer_es"].lower())
        modes = {alt["profile_mode"] for alt in rt_data["alternatives"]}
        self.assertEqual(modes, {"FASTEST", "SHORTEST", "NO_TOLLS"})
        for alt in rt_data["alternatives"]:
            self.assertTrue(alt["is_estimated"])
            self.assertGreater(alt["distance_m"], 0)
            self.assertGreater(alt["duration_s"], 0)
            self.assertIn("radars", alt["enforcement_summary"])
            self.assertIn("cameras", alt["enforcement_summary"])
            self.assertGreaterEqual(len(alt["missing_restriction_warnings"]), 1)

        st_off, off_data, _ = self._request("GET", "/v1/offline/regions")
        self.assertEqual(st_off, 200)
        self.assertGreaterEqual(off_data["count"], 5)
        for region in off_data["regions"]:
            self.assertEqual(len(region["sha256_checksum"]), 64)
            int(region["sha256_checksum"], 16)  # Verifica hexadecimal válido

    def test_settings_and_gdpr_export_erase_lifecycle(self) -> None:
        uid = "driver-gdpr-qa"

        # 1. Settings GET + PUT
        st_get0, cfg0, _ = self._request("GET", f"/v1/settings?user_id={uid}")
        self.assertEqual(st_get0, 200)
        self.assertEqual(cfg0["speed_margin_kmh"], 0)

        st_put, cfg_updated, _ = self._request(
            "PUT",
            "/v1/settings",
            payload={
                "user_id": uid,
                "speed_margin_kmh": 10,
                "radar_alert_distance_m": 750,
                "alert_audio_mode": "BEEP_ONLY",
                "collect_trip_stats": False,
            },
        )
        self.assertEqual(st_put, 200)
        self.assertEqual(cfg_updated["speed_margin_kmh"], 10)
        self.assertEqual(cfg_updated["radar_alert_distance_m"], 750)

        st_get1, cfg1, _ = self._request("GET", f"/v1/settings?user_id={uid}")
        self.assertEqual(st_get1, 200)
        self.assertEqual(cfg1["speed_margin_kmh"], 10)

        # 2. Actividad comunitaria del usuario para validar portabilidad y borrado RGPD
        st_rep, rep, _ = self._request(
            "POST",
            "/v1/reports",
            payload={
                "user_id": uid,
                "report_category": "ROADWORK",
                "lat": 40.47000,
                "lon": -3.68600,
                "bearing_deg": 90,
                "note_es": "Conos en carril derecho",
            },
            headers={"Idempotency-Key": "idem-gdpr-rep-1"},
        )
        self.assertEqual(st_rep, 201)

        # 3. Exportación RGPD (Art. 15 y 20)
        st_exp, exp_data, _ = self._request("GET", f"/v1/privacy/export?user_id={uid}")
        self.assertEqual(st_exp, 200)
        self.assertEqual(exp_data["user_id"], uid)
        self.assertIn("Art. 20 RGPD", exp_data["gdpr_articles"])
        self.assertEqual(exp_data["settings"]["speed_margin_kmh"], 10)
        self.assertEqual(len(exp_data["community_reports"]), 1)
        self.assertEqual(exp_data["community_reports"][0]["id"], rep["report_id"])

        # 4. Borrado y anonimización RGPD (Art. 17)
        st_erase, erase_data, _ = self._request(
            "POST",
            "/v1/privacy/erase",
            payload={"user_id": uid},
        )
        self.assertEqual(st_erase, 200)
        self.assertEqual(erase_data["status"], "COMPLETED")
        self.assertEqual(erase_data["gdpr_article"], "Art. 17 RGPD")
        self.assertEqual(erase_data["anonymized_reports"], 1)
        self.assertEqual(erase_data["deleted_settings"], 1)
        self.assertEqual(erase_data["deleted_reputation"], 1)

        # Tras borrado, la exportación ya no contiene reportes ni preferencias previas vinculadas
        st_exp_after, exp_after, _ = self._request("GET", f"/v1/privacy/export?user_id={uid}")
        self.assertEqual(st_exp_after, 200)
        self.assertIsNone(exp_after["reputation"])
        self.assertEqual(exp_after["community_reports"], [])
        self.assertEqual(exp_after["settings"]["speed_margin_kmh"], 0)


if __name__ == "__main__":
    unittest.main()
