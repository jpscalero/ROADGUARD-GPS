"""Banco controlado de corredores sintéticos (SYNTH-01..SYNTH-05) para `roadguard_api.spatial`."""

from __future__ import annotations

import math
import sys
import unittest
from pathlib import Path
from typing import Any

ROOT_DIR = Path(__file__).resolve().parent.parent
BACKEND_DIR = ROOT_DIR / "backend"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from roadguard_api.models import SpeedLimitKind  # noqa: E402
from roadguard_api.spatial import (  # noqa: E402
    ALLOWED_SPEED_MARGINS_KMH,
    EARTH_RADIUS_M,
    angular_diff_degrees,
    auto_alert_distance_meters,
    evaluate_speed_limit,
    filter_points_in_corridor,
    haversine_meters,
    initial_bearing_degrees,
    is_in_corridor,
    lateral_offset_meters,
    point_to_segment_distance_meters,
)


def _offset_wgs84(lat: float, lon: float, *, north_m: float = 0.0, east_m: float = 0.0) -> tuple[float, float]:
    meters_per_deg_lat = EARTH_RADIUS_M * math.pi / 180.0
    meters_per_deg_lon = meters_per_deg_lat * math.cos(math.radians(lat))
    return lat + north_m / meters_per_deg_lat, lon + east_m / meters_per_deg_lon


class SyntheticSpatialCorridorsTest(unittest.TestCase):
    """Pruebas espaciales y de evaluación de velocidad sobre corredores sintéticos identificados."""

    M30_ORIGIN = (40.46480, -3.70400)  # Corredor sintético M-30 rumbo Este (90°)
    A6_ORIGIN = (40.45100, -3.73600)   # Corredor sintético A-6 rumbo NO (315°)

    def test_synth_01_parallel_service_road_vs_main_carriageway_m30_and_a6(self) -> None:
        """SYNTH-01: vía de servicio paralela no dispara falso positivo; tronco principal sí."""
        m30_lat, m30_lon = self.M30_ORIGIN
        main_1_lat, main_1_lon = _offset_wgs84(m30_lat, m30_lon, east_m=350.0, north_m=2.0)
        main_2_lat, main_2_lon = _offset_wgs84(m30_lat, m30_lon, east_m=900.0, north_m=-4.0)
        svc_1_lat, svc_1_lon = _offset_wgs84(m30_lat, m30_lon, east_m=400.0, north_m=48.0)   # Paralela a 48 m
        svc_2_lat, svc_2_lon = _offset_wgs84(m30_lat, m30_lon, east_m=700.0, north_m=-60.0)  # Paralela a 60 m

        synth_01_corridor = {
            "corridor_id": "SYNTH-01",
            "synthetic": True,
            "is_demo_reference": True,
            "items": [
                {"id": "synth-m30-main-1", "lat": main_1_lat, "lon": main_1_lon, "bearing_deg": 90, "expected": True, "synthetic": True},
                {"id": "synth-m30-main-2", "lat": main_2_lat, "lon": main_2_lon, "bearing_deg": 92, "expected": True, "synthetic": True},
                {"id": "synth-m30-svc-1", "lat": svc_1_lat, "lon": svc_1_lon, "bearing_deg": 90, "expected": False, "synthetic": True},
                {"id": "synth-m30-svc-2", "lat": svc_2_lat, "lon": svc_2_lon, "bearing_deg": 90, "expected": False, "synthetic": True},
            ],
        }
        self.assertTrue(synth_01_corridor["synthetic"])

        matched = filter_points_in_corridor(
            synth_01_corridor["items"],
            user_lat=m30_lat,
            user_lon=m30_lon,
            radius_m=1500.0,
            user_bearing_deg=90.0,
            max_lateral_m=35.0,
            max_bearing_diff_deg=45.0,
        )
        matched_ids = [m["id"] for m in matched]
        self.assertEqual(matched_ids, ["synth-m30-main-1", "synth-m30-main-2"])

        # Corredor oblicuo A-6 (rumbo 315°): desplazamiento lateral perpendicular de 50 m hacia NE (+45°)
        a6_lat, a6_lon = self.A6_ORIGIN
        fwd_rad = math.radians(315.0)
        lat_rad = math.radians(45.0)
        a6_main = _offset_wgs84(
            a6_lat,
            a6_lon,
            north_m=500.0 * math.cos(fwd_rad),
            east_m=500.0 * math.sin(fwd_rad),
        )
        a6_parallel = _offset_wgs84(
            a6_lat,
            a6_lon,
            north_m=500.0 * math.cos(fwd_rad) + 50.0 * math.cos(lat_rad),
            east_m=500.0 * math.sin(fwd_rad) + 50.0 * math.sin(lat_rad),
        )
        ok_main, _ = is_in_corridor(a6_lat, a6_lon, 315.0, a6_main[0], a6_main[1], 315.0, max_lateral_m=35.0)
        ok_para, metrics_para = is_in_corridor(a6_lat, a6_lon, 315.0, a6_parallel[0], a6_parallel[1], 315.0, max_lateral_m=35.0)
        self.assertTrue(ok_main)
        self.assertFalse(ok_para)
        self.assertGreater(metrics_para["lateral_m"] or 0.0, 45.0)

    def test_synth_02_opposite_direction_180_and_oblique_gt_45_rejected(self) -> None:
        """SYNTH-02: rechazo estricto de sentido contrario (Δθ=180°) y ángulos > 45°."""
        lat0, lon0 = self.M30_ORIGIN
        ahead_lat, ahead_lon = _offset_wgs84(lat0, lon0, east_m=450.0)
        behind_lat, behind_lon = _offset_wgs84(lat0, lon0, east_m=-120.0)

        self.assertAlmostEqual(angular_diff_degrees(90.0, 270.0), 180.0, places=6)
        self.assertAlmostEqual(initial_bearing_degrees(lat0, lon0, ahead_lat, ahead_lon), 90.0, delta=0.1)
        self.assertAlmostEqual(haversine_meters(lat0, lon0, ahead_lat, ahead_lon), 450.0, delta=0.5)

        seg_dist = point_to_segment_distance_meters(
            *_offset_wgs84(lat0, lon0, east_m=225.0, north_m=20.0),
            lat0,
            lon0,
            ahead_lat,
            ahead_lon,
        )
        self.assertAlmostEqual(seg_dist, 20.0, delta=0.5)

        along, lateral = lateral_offset_meters(lat0, lon0, 90.0, ahead_lat, ahead_lon)
        self.assertAlmostEqual(along, 450.0, delta=0.5)
        self.assertAlmostEqual(lateral, 0.0, delta=0.2)

        # Sentido contrario exacto (180°)
        ok_opp, m_opp = is_in_corridor(lat0, lon0, 90.0, ahead_lat, ahead_lon, 270.0)
        self.assertFalse(ok_opp)
        self.assertAlmostEqual(m_opp["bearing_diff_deg"] or 0.0, 180.0, delta=0.1)

        # Desviación oblicua 50° (> 45°)
        ok_obl, _ = is_in_corridor(lat0, lon0, 90.0, ahead_lat, ahead_lon, 140.0)
        self.assertFalse(ok_obl)

        # Elemento detrás del vehículo con allow_behind=False
        ok_behind, _ = is_in_corridor(lat0, lon0, 90.0, behind_lat, behind_lon, 90.0, allow_behind=False)
        self.assertFalse(ok_behind)

        # Elemento alineado (5° diff) y omnidireccional (None)
        ok_aligned, _ = is_in_corridor(lat0, lon0, 90.0, ahead_lat, ahead_lon, 95.0)
        ok_omni, _ = is_in_corridor(lat0, lon0, 90.0, ahead_lat, ahead_lon, None)
        self.assertTrue(ok_aligned)
        self.assertTrue(ok_omni)

    def test_synth_03_speed_limit_unknown_never_invents_and_margins_0_3_5_10_15(self) -> None:
        """SYNTH-03: SpeedLimitKind.UNKNOWN nunca inventa límite y márgenes 0/3/5/10/15 exactos."""
        self.assertEqual(ALLOWED_SPEED_MARGINS_KMH, (0, 3, 5, 10, 15))

        for margin in ALLOWED_SPEED_MARGINS_KMH:
            for spd in (30.0, 80.0, 140.0):
                res_unk = evaluate_speed_limit(spd, None, SpeedLimitKind.UNKNOWN, margin_kmh=margin)
                self.assertEqual(res_unk["status"], "UNKNOWN")
                self.assertIsNone(res_unk["limit_kmh"])
                self.assertIsNone(res_unk["effective_threshold_kmh"])
                self.assertIsNone(res_unk["excess_kmh"])
                self.assertFalse(res_unk["is_overspeed"])

                # Incluso si llegara un número con tipo UNKNOWN, jamás se expone ni dispara exceso
                res_unk_num = evaluate_speed_limit(spd, 50, SpeedLimitKind.UNKNOWN, margin_kmh=margin)
                self.assertEqual(res_unk_num["status"], "UNKNOWN")
                self.assertIsNone(res_unk_num["limit_kmh"])
                self.assertFalse(res_unk_num["is_overspeed"])

        for kind, limit in (
            (SpeedLimitKind.GENERAL, 90),
            (SpeedLimitKind.SPECIFIC, 100),
            (SpeedLimitKind.TEMPORARY, 60),
            (SpeedLimitKind.VARIABLE, 80),
        ):
            for margin in ALLOWED_SPEED_MARGINS_KMH:
                threshold = limit + margin
                at_bound = evaluate_speed_limit(float(threshold), limit, kind, margin_kmh=margin)
                self.assertFalse(at_bound["is_overspeed"])
                self.assertEqual(at_bound["limit_kind"], kind.value)
                self.assertEqual(at_bound["effective_threshold_kmh"], threshold)
                if margin == 0:
                    self.assertEqual(at_bound["status"], "COMPLIANT")
                else:
                    self.assertEqual(at_bound["status"], "WITHIN_MARGIN")

                over = evaluate_speed_limit(float(threshold + 1), limit, kind, margin_kmh=margin)
                self.assertTrue(over["is_overspeed"])
                self.assertEqual(over["status"], "OVERSPEED")
                self.assertEqual(over["excess_kmh"], float(margin + 1))

        with self.assertRaises(ValueError):
            evaluate_speed_limit(90.0, 90, SpeedLimitKind.GENERAL, margin_kmh=7)

    def test_synth_04_auto_alert_distance_scales_monotonically_across_speeds(self) -> None:
        """SYNTH-04: auto_alert_distance_meters en urbano (30-50) hasta autovía (120+) y topes."""
        speeds = [0.0, 30.0, 50.0, 70.0, 90.0, 100.0, 120.0, 150.0, 200.0]
        distances = [auto_alert_distance_meters(s) for s in speeds]

        self.assertEqual(distances[0], 200)   # Clamped mínimo 200 m
        self.assertEqual(distances[1], 330)   # 30 km/h urbano -> 330 m
        self.assertEqual(distances[2], 450)   # 50 km/h urbano -> 450 m
        self.assertEqual(distances[4], 690)   # 90 km/h convencional -> 690 m
        self.assertEqual(distances[6], 870)   # 120 km/h autovía -> 870 m
        self.assertEqual(distances[-1], 1200) # Clamped máximo 1200 m

        for d in distances:
            self.assertGreaterEqual(d, 200)
            self.assertLessEqual(d, 1200)
        for i in range(len(distances) - 1):
            self.assertLessEqual(distances[i], distances[i + 1])

    def test_synth_05_controlled_benchmark_metrics_recall_miss_rate_fpr(self) -> None:
        """SYNTH-05: banco sintético etiquetado calculando Recall, Miss Rate y FPR observados."""
        lat0, lon0 = self.M30_ORIGIN
        cases: list[dict[str, Any]] = [
            # Positivos verdaderos en corredor (bearing 90°, dentro de radio 1500 m y lateral <= 35 m)
            {"id": "S5-TP-1", "latlon": _offset_wgs84(lat0, lon0, east_m=200.0, north_m=1.0), "bearing": 90.0, "expected": True, "synthetic": True},
            {"id": "S5-TP-2", "latlon": _offset_wgs84(lat0, lon0, east_m=600.0, north_m=-8.0), "bearing": 85.0, "expected": True, "synthetic": True},
            {"id": "S5-TP-3", "latlon": _offset_wgs84(lat0, lon0, east_m=1100.0, north_m=12.0), "bearing": 100.0, "expected": True, "synthetic": True},
            {"id": "S5-TP-4", "latlon": _offset_wgs84(lat0, lon0, east_m=1400.0, north_m=0.0), "bearing": None, "expected": True, "synthetic": True},
            # Negativos verdaderos: paralelas, sentido contrario, oblicuos > 45°, detrás o fuera de radio
            {"id": "S5-TN-PARA-1", "latlon": _offset_wgs84(lat0, lon0, east_m=300.0, north_m=42.0), "bearing": 90.0, "expected": False, "synthetic": True},
            {"id": "S5-TN-PARA-2", "latlon": _offset_wgs84(lat0, lon0, east_m=750.0, north_m=-55.0), "bearing": 90.0, "expected": False, "synthetic": True},
            {"id": "S5-TN-OPP-1", "latlon": _offset_wgs84(lat0, lon0, east_m=500.0, north_m=5.0), "bearing": 270.0, "expected": False, "synthetic": True},
            {"id": "S5-TN-OBL-1", "latlon": _offset_wgs84(lat0, lon0, east_m=400.0, north_m=0.0), "bearing": 145.0, "expected": False, "synthetic": True},
            {"id": "S5-TN-BEHIND", "latlon": _offset_wgs84(lat0, lon0, east_m=-80.0, north_m=0.0), "bearing": 90.0, "expected": False, "synthetic": True},
            {"id": "S5-TN-FAR", "latlon": _offset_wgs84(lat0, lon0, east_m=1800.0, north_m=0.0), "bearing": 90.0, "expected": False, "synthetic": True},
        ]

        tp = fp = fn = tn = 0
        for case in cases:
            self.assertTrue(case["synthetic"])
            t_lat, t_lon = case["latlon"]
            predicted, _ = is_in_corridor(
                user_lat=lat0,
                user_lon=lon0,
                user_bearing_deg=90.0,
                target_lat=t_lat,
                target_lon=t_lon,
                target_bearing_deg=case["bearing"],
                radius_m=1500.0,
                max_lateral_m=35.0,
                max_bearing_diff_deg=45.0,
                allow_behind=False,
            )
            expected = bool(case["expected"])
            if predicted and expected:
                tp += 1
            elif predicted and not expected:
                fp += 1
            elif not predicted and expected:
                fn += 1
            else:
                tn += 1

        recall = tp / (tp + fn) if (tp + fn) else 0.0
        miss_rate = fn / (tp + fn) if (tp + fn) else 0.0
        fpr = fp / (fp + tn) if (fp + tn) else 0.0

        print(
            f"\n[SYNTHETIC CORRIDOR METRICS SYNTH-05] "
            f"TP={tp} FP={fp} FN={fn} TN={tn} | "
            f"Recall={recall:.4f} MissRate={miss_rate:.4f} FPR={fpr:.4f}"
        )

        self.assertEqual(tp, 4)
        self.assertEqual(fp, 0)
        self.assertEqual(fn, 0)
        self.assertEqual(tn, 6)
        self.assertEqual(recall, 1.0)
        self.assertEqual(miss_rate, 0.0)
        self.assertEqual(fpr, 0.0)


if __name__ == "__main__":
    unittest.main()
