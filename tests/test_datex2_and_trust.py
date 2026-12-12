"""Pruebas unitarias para el parser DATEX II / OSM y el motor Trust Engine (Parte 22.2)."""

from __future__ import annotations

import sys
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
BACKEND_DIR = ROOT_DIR / "backend"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from roadguard_api.datex2_parser import normalize_osm_traffic_signs, parse_datex2_file  # noqa: E402
from roadguard_api.models import (  # noqa: E402
    EnforcementCategory,
    EnforcementPoint,
    EnforcementSubtype,
    LifecycleStatus,
    SignCategory,
    SourceCategory,
    SpeedLimitKind,
    VerificationStatus,
)
from roadguard_api.trust_engine import (  # noqa: E402
    WEIGHT_AGE,
    WEIGHT_CONFIRMATIONS,
    WEIGHT_DIRECTION,
    WEIGHT_HISTORY,
    WEIGHT_MAP,
    WEIGHT_SOURCE,
    WEIGHT_VALIDITY,
    compute_age_factor,
    compute_confirmation_factor,
    compute_direction_factor,
    compute_history_factor,
    compute_map_coherence_factor,
    compute_source_factor,
    compute_validity_factor,
    detect_spam_or_duplicate,
    evaluate_trust,
    expire_stale_incidents,
    update_user_reputation,
)

SAMPLE_DATEX2_XML = BACKEND_DIR / "data" / "sample_dgt_datex2_synthetic.xml"


class Datex2ParserAndOsmTest(unittest.TestCase):
    """Valida ingesta DATEX II v3.7 sintética y normalización OSM `traffic_sign=ES:*`."""

    def test_parse_synthetic_datex2_xml_separates_radars_cameras_and_incidents(self) -> None:
        self.assertTrue(SAMPLE_DATEX2_XML.exists(), f"Falta {SAMPLE_DATEX2_XML}")
        parsed = parse_datex2_file(SAMPLE_DATEX2_XML)

        self.assertEqual(parsed.source_identifier, "DGT-NAP-SYNTHETIC-QA")
        self.assertTrue(parsed.is_demo_reference)
        self.assertTrue(parsed.synthetic)

        self.assertEqual(len(parsed.enforcement_points), 4)
        by_id = {ep.id: ep for ep in parsed.enforcement_points}

        radar_m30 = by_id["SYNTH_DGT_RADAR_M30_E"]
        self.assertEqual(radar_m30.device_category, EnforcementCategory.RADAR)
        self.assertEqual(radar_m30.device_subtype, EnforcementSubtype.RADAR_FIXED)
        self.assertTrue(radar_m30.is_invive_zone)
        self.assertEqual(radar_m30.speed_limit_kmh, 90)
        self.assertIsNone(radar_m30.camera_purpose_note)

        radar_section = by_id["SYNTH_DGT_SECTION_A6_START"]
        self.assertEqual(radar_section.device_category, EnforcementCategory.RADAR)
        self.assertEqual(radar_section.device_subtype, EnforcementSubtype.RADAR_SECTION_START)
        self.assertEqual(radar_section.paired_point_id, "SYNTH_DGT_SECTION_A6_END")
        self.assertEqual(radar_section.speed_limit_kmh, 100)

        cam_cctv = by_id["SYNTH_DGT_CCTV_M30"]
        self.assertEqual(cam_cctv.device_category, EnforcementCategory.CAMERA)
        self.assertEqual(cam_cctv.device_subtype, EnforcementSubtype.CAMERA_TRAFFIC_DGT)
        self.assertIsNone(cam_cctv.speed_limit_kmh)
        self.assertIn("no cinemómetro", (cam_cctv.camera_purpose_note or "").lower())

        cam_seatbelt = by_id["SYNTH_DGT_CAM_SEATBELT_A6"]
        self.assertEqual(cam_seatbelt.device_category, EnforcementCategory.CAMERA)
        self.assertEqual(cam_seatbelt.device_subtype, EnforcementSubtype.CAMERA_SEATBELT_PHONE)
        self.assertIsNone(cam_seatbelt.speed_limit_kmh)

        # Incidencias SRTI
        self.assertEqual(len(parsed.incidents), 2)
        inc_by_id = {inc.id: inc for inc in parsed.incidents}
        self.assertEqual(inc_by_id["SYNTH_SRTI_M30_OBRAS_01"].incident_type, "ROADWORK")
        self.assertEqual(inc_by_id["SYNTH_SRTI_A6_RETENCION_01"].incident_type, "CONGESTION")
        self.assertEqual(inc_by_id["SYNTH_SRTI_A6_RETENCION_01"].severity, "HIGH")

    def test_enforcement_model_forbids_mixing_camera_with_speed_limit(self) -> None:
        with self.assertRaises(ValueError):
            EnforcementPoint(
                id="bad-cam",
                source_code="TEST",
                source_category=SourceCategory.OFFICIAL,
                device_category=EnforcementCategory.CAMERA,
                device_subtype=EnforcementSubtype.CAMERA_TRAFFIC_DGT,
                lat=40.46,
                lon=-3.69,
                speed_limit_kmh=90,
            )

    def test_normalize_osm_traffic_signs_spanish_catalog_and_unknown_limits(self) -> None:
        # Señales explícitas R-301, R-2, P-18 temporal
        signs = normalize_osm_traffic_signs(
            {"traffic_sign": "ES:R-301:80;ES:R-2;ES:P-18", "maxspeed": "60", "ref": "A-6"},
            element_id="osm-node-1",
            lat=40.451,
            lon=-3.736,
            bearing_deg=315,
        )
        self.assertEqual(len(signs), 3)
        self.assertEqual(signs[0].es_sign_code, "ES:R-301:80")
        self.assertEqual(signs[0].sign_category, SignCategory.SPEED_LIMIT)
        self.assertEqual(signs[0].maxspeed_kmh, 80)
        self.assertEqual(signs[0].speed_limit_kind, SpeedLimitKind.SPECIFIC)

        self.assertEqual(signs[1].es_sign_code, "ES:R-2")
        self.assertEqual(signs[1].sign_category, SignCategory.PRIORITY)

        self.assertEqual(signs[2].es_sign_code, "ES:P-18")
        self.assertEqual(signs[2].sign_category, SignCategory.WARNING)
        self.assertEqual(signs[2].speed_limit_kind, SpeedLimitKind.TEMPORARY)
        self.assertEqual(signs[2].lifecycle_status, LifecycleStatus.TEMPORARY)
        self.assertEqual(signs[2].maxspeed_kmh, 60)

        # Regla RV-01: sin número explícito (p. ej. ES:urban / none) no inventa límite
        unknown_signs = normalize_osm_traffic_signs(
            {"traffic_sign": "ES:S-13", "maxspeed": "ES:urban", "highway": "crossing"},
            element_id="osm-node-2",
            lat=40.472,
            lon=-3.682,
        )
        self.assertEqual(len(unknown_signs), 1)
        self.assertEqual(unknown_signs[0].es_sign_code, "ES:S-13")
        self.assertEqual(unknown_signs[0].speed_limit_kind, SpeedLimitKind.UNKNOWN)
        self.assertIsNone(unknown_signs[0].maxspeed_kmh)

        # Inferencia estructural segura por highway=stop sin traffic_sign
        hw_signs = normalize_osm_traffic_signs(
            {"highway": "stop"},
            element_id="osm-node-3",
            lat=40.473,
            lon=-3.681,
        )
        self.assertEqual(len(hw_signs), 1)
        self.assertEqual(hw_signs[0].es_sign_code, "ES:R-2")
        self.assertEqual(hw_signs[0].speed_limit_kind, SpeedLimitKind.UNKNOWN)
        self.assertIsNone(hw_signs[0].maxspeed_kmh)


class TrustEngineTest(unittest.TestCase):
    """Valida los 7 factores, compuerta V_gate, reputación, anti-spam y expiración."""

    def test_convex_weights_and_seven_factors(self) -> None:
        weight_sum = (
            WEIGHT_SOURCE
            + WEIGHT_AGE
            + WEIGHT_CONFIRMATIONS
            + WEIGHT_MAP
            + WEIGHT_DIRECTION
            + WEIGHT_VALIDITY
            + WEIGHT_HISTORY
        )
        self.assertAlmostEqual(weight_sum, 1.0, places=6)

        self.assertGreater(compute_source_factor(SourceCategory.OFFICIAL), compute_source_factor(SourceCategory.OPEN_MAP))
        self.assertAlmostEqual(compute_age_factor(0.0, 1800.0), 1.0, places=6)
        self.assertAlmostEqual(compute_age_factor(1800.0, 1800.0), 0.5, places=6)
        self.assertGreater(compute_confirmation_factor(5.0, 0.0), compute_confirmation_factor(0.0, 3.0))
        self.assertEqual(compute_map_coherence_factor(10.0, True), 1.0)
        self.assertLessEqual(compute_map_coherence_factor(10.0, False), 0.30)
        self.assertEqual(compute_direction_factor(15.0, False), 1.0)
        self.assertEqual(compute_direction_factor(65.0, False), 0.0)
        self.assertEqual(compute_direction_factor(180.0, True), 1.0)
        self.assertGreater(compute_history_factor(0, 20), compute_history_factor(5, 20))

        now = datetime(2026, 12, 11, 12, 0, 0, tzinfo=timezone.utc)
        self.assertEqual(
            compute_validity_factor(now=now, valid_to=now - timedelta(minutes=1)),
            0.0,
        )
        self.assertEqual(
            compute_validity_factor(now=now, valid_to=now + timedelta(minutes=30), unverified_schedule=True),
            0.5,
        )

    def test_v_gate_vetos_opposite_direction_and_expired_elements(self) -> None:
        now = datetime(2026, 12, 11, 12, 0, 0, tzinfo=timezone.utc)

        # F_dir = 0 (> 60° en vía direccional) -> veto_gate = 0 -> total_score = 0.0 y REJECTED
        bd_dir, st_dir = evaluate_trust(
            source_category=SourceCategory.OFFICIAL,
            angular_diff_deg=75.0,
            is_bidirectional=False,
            now=now,
        )
        self.assertEqual(bd_dir.direction, 0.0)
        self.assertEqual(bd_dir.veto_gate, 0)
        self.assertEqual(bd_dir.total_score, 0.0)
        self.assertEqual(st_dir, VerificationStatus.REJECTED)

        # F_valid = 0 (caducado) -> veto_gate = 0 -> EXPIRED
        bd_exp, st_exp = evaluate_trust(
            source_category=SourceCategory.OFFICIAL,
            angular_diff_deg=0.0,
            now=now,
            valid_to=now - timedelta(seconds=10),
        )
        self.assertEqual(bd_exp.validity, 0.0)
        self.assertEqual(bd_exp.veto_gate, 0)
        self.assertEqual(bd_exp.total_score, 0.0)
        self.assertEqual(st_exp, VerificationStatus.EXPIRED)

        # Elemento oficial vigente y coherente -> VERIFIED >= 0.800
        bd_ok, st_ok = evaluate_trust(
            source_category=SourceCategory.OFFICIAL,
            positive_weight=2.0,
            angular_diff_deg=5.0,
            now=now,
            valid_from=now - timedelta(minutes=10),
            valid_to=now + timedelta(hours=2),
        )
        self.assertEqual(bd_ok.veto_gate, 1)
        self.assertGreaterEqual(bd_ok.total_score, 0.800)
        self.assertEqual(st_ok, VerificationStatus.VERIFIED)

    def test_reputation_rewards_quality_consistency_never_raw_volume(self) -> None:
        rep = 0.500
        # Farming de duplicados o spam aunque sea cierto NO sube la reputación jamás
        for _ in range(10):
            rep_after_spam = update_user_reputation(
                rep,
                accurate=True,
                is_duplicate_or_spam=True,
                consistency_streak=20,
                total_verified_events=100,
            )
            self.assertEqual(rep_after_spam, rep)

        # Reporte verificado consistente sí incrementa calidad
        rep_up = update_user_reputation(
            rep,
            accurate=True,
            is_duplicate_or_spam=False,
            consistency_streak=3,
            total_verified_events=4,
            total_rejected_events=0,
        )
        self.assertGreater(rep_up, rep)

        # Falso positivo penaliza más fuerte que una ganancia unitaria
        rep_down = update_user_reputation(
            rep,
            accurate=False,
            is_duplicate_or_spam=False,
            consistency_streak=0,
            total_verified_events=4,
            total_rejected_events=1,
        )
        self.assertLess(rep_down, rep)
        self.assertGreater(rep - rep_down, rep_up - rep)

    def test_spam_duplicate_detection_and_incident_expiration(self) -> None:
        now = datetime(2026, 12, 11, 12, 0, 0, tzinfo=timezone.utc)

        # 1. Anomalía cinemática (> 220 km/h)
        kinematic = detect_spam_or_duplicate(
            lat=41.3851,
            lon=2.1734,  # Barcelona
            report_category="OBSTACLE",
            bearing_deg=90,
            captured_at=now,
            existing_active_items=[],
            user_recent_reports=[
                {
                    "id": "r-prev",
                    "report_category": "OBSTACLE",
                    "lat": 40.4168,
                    "lon": -3.7038,  # Madrid 60s antes
                    "created_at": (now - timedelta(seconds=60)).isoformat(),
                }
            ],
        )
        self.assertFalse(kinematic.allowed)
        self.assertEqual(kinematic.reason_code, "KINEMATIC_ANOMALY")

        # 2. Duplicado comunitario fusionado de otro usuario en <= 120 m y mismo rumbo
        merged = detect_spam_or_duplicate(
            lat=40.46485,
            lon=-3.69940,
            report_category="ACCIDENT",
            bearing_deg=95,
            captured_at=now,
            existing_active_items=[
                {
                    "id": "active-acc-1",
                    "report_category": "ACCIDENT",
                    "lat": 40.46480,
                    "lon": -3.69950,
                    "bearing_deg": 90,
                }
            ],
            user_recent_reports=[],
        )
        self.assertTrue(merged.allowed)
        self.assertTrue(merged.is_duplicate)
        self.assertEqual(merged.reason_code, "DUPLICATE_MERGED")
        self.assertEqual(merged.duplicate_target_id, "active-acc-1")

        # 3. Ráfaga anti-spam (>= 3 reportes en 10 min)
        recent_3 = [
            {
                "id": f"r-{i}",
                "report_category": "ROADWORK",
                "lat": 40.4500 + i * 0.005,
                "lon": -3.7000,
                "created_at": (now - timedelta(seconds=120 + i * 90)).isoformat(),
            }
            for i in range(3)
        ]
        burst = detect_spam_or_duplicate(
            lat=40.4700,
            lon=-3.7000,
            report_category="OBSTACLE",
            bearing_deg=0,
            captured_at=now,
            existing_active_items=[],
            user_recent_reports=recent_3,
        )
        self.assertFalse(burst.allowed)
        self.assertEqual(burst.reason_code, "RATE_SPAM_BURST")

        # 4. Caducidad automática de incidencias
        incidents = [
            {
                "id": "inc-expired-time",
                "source_category": SourceCategory.OFFICIAL.value,
                "valid_to": (now - timedelta(minutes=5)).isoformat(),
                "confidence_score": 0.95,
                "verification_status": VerificationStatus.VERIFIED.value,
                "lifecycle_status": LifecycleStatus.ACTIVE.value,
            },
            {
                "id": "inc-stale-community",
                "source_category": SourceCategory.COMMUNITY.value,
                "updated_at": (now - timedelta(hours=4)).isoformat(),
                "confidence_score": 0.65,
                "verification_status": VerificationStatus.PENDING.value,
                "lifecycle_status": LifecycleStatus.TEMPORARY.value,
            },
            {
                "id": "inc-low-conf",
                "source_category": SourceCategory.COMMUNITY.value,
                "updated_at": (now - timedelta(minutes=10)).isoformat(),
                "confidence_score": 0.25,
                "verification_status": VerificationStatus.DISPUTED.value,
                "lifecycle_status": LifecycleStatus.TEMPORARY.value,
            },
            {
                "id": "inc-active-ok",
                "source_category": SourceCategory.OFFICIAL.value,
                "valid_to": (now + timedelta(hours=2)).isoformat(),
                "updated_at": (now - timedelta(minutes=2)).isoformat(),
                "confidence_score": 0.95,
                "verification_status": VerificationStatus.VERIFIED.value,
                "lifecycle_status": LifecycleStatus.ACTIVE.value,
            },
        ]
        expired = expire_stale_incidents(incidents, now=now, ephemeral_ttl_seconds=3 * 3600)
        self.assertEqual(set(expired), {"inc-expired-time", "inc-stale-community", "inc-low-conf"})
        self.assertEqual(incidents[-1]["verification_status"], VerificationStatus.VERIFIED.value)


if __name__ == "__main__":
    unittest.main()
