"""Road Stats — Registro y agregación privada de estadísticas de trayecto.

Soporta agregaciones diarias, semanales, mensuales y anuales, desglose por
vehículo y tipo de vía (urbano vs interurbano) y estimación energética marcada
explícitamente como estimación, sin emitir juicios de «conductor seguro/inseguro».
"""

from __future__ import annotations

import sqlite3
import threading
import uuid
from datetime import datetime, timezone
from typing import Any

from .trust_engine import parse_iso_utc, utc_now_iso

DEFAULT_FUEL_CONSUMPTION_L_PER_100KM: dict[str, float] = {
    "MOTORCYCLE": 4.2,
    "CAR": 6.2,
    "VAN": 7.8,
    "CAMPER": 9.8,
    "TRUCK": 26.0,
}


class StatsEngine:
    """Motor privado de estadísticas de trayecto sobre SQLite."""

    def __init__(self, conn: sqlite3.Connection, lock: threading.RLock) -> None:
        self._conn = conn
        self._lock = lock
        self._init_table()

    def _init_table(self) -> None:
        with self._lock:
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS trip_stats_records (
                    trip_id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    vehicle_id TEXT,
                    vehicle_type TEXT NOT NULL DEFAULT 'CAR',
                    distance_m INTEGER NOT NULL,
                    urban_distance_m INTEGER NOT NULL DEFAULT 0,
                    interurban_distance_m INTEGER NOT NULL DEFAULT 0,
                    duration_s INTEGER NOT NULL,
                    avg_speed_kmh REAL NOT NULL,
                    alerts_encountered INTEGER NOT NULL DEFAULT 0,
                    verified_limit_compliance_pct REAL,
                    fuel_price_eur_per_l REAL,
                    started_at TEXT NOT NULL,
                    ended_at TEXT NOT NULL
                );
                CREATE INDEX IF NOT EXISTS idx_trip_stats_user_start ON trip_stats_records(user_id, started_at DESC);
                """
            )
            self._conn.commit()

    def record_trip(self, payload: dict[str, Any]) -> dict[str, Any]:
        user_id = str(payload.get("user_id") or "").strip()
        if not user_id:
            raise ValueError("user_id obligatorio para registrar estadísticas.")

        distance_m = int(payload.get("distance_m") or 0)
        duration_s = int(payload.get("duration_s") or 0)
        if distance_m < 0 or duration_s < 0:
            raise ValueError("distance_m y duration_s no pueden ser negativos.")

        urban_m = int(payload.get("urban_distance_m") or 0)
        interurban_m = int(payload.get("interurban_distance_m") or max(0, distance_m - urban_m))
        avg_speed = float(
            payload.get("avg_speed_kmh")
            if payload.get("avg_speed_kmh") is not None
            else ((distance_m / 1000.0) / (duration_s / 3600.0) if duration_s > 0 else 0.0)
        )
        started_at = str(payload.get("started_at") or utc_now_iso())
        ended_at = str(payload.get("ended_at") or started_at)
        trip_id = str(payload.get("trip_id") or uuid.uuid4())
        vehicle_id = str(payload.get("vehicle_id")) if payload.get("vehicle_id") else None
        vehicle_type = str(payload.get("vehicle_type") or "CAR").upper()
        alerts_cnt = int(payload.get("alerts_encountered") or 0)
        compliance_pct = (
            float(payload["verified_limit_compliance_pct"])
            if payload.get("verified_limit_compliance_pct") is not None
            else None
        )
        fuel_price = (
            float(payload["fuel_price_eur_per_l"])
            if payload.get("fuel_price_eur_per_l") is not None
            else None
        )

        with self._lock:
            self._conn.execute(
                """
                INSERT OR REPLACE INTO trip_stats_records (
                    trip_id, user_id, vehicle_id, vehicle_type, distance_m, urban_distance_m,
                    interurban_distance_m, duration_s, avg_speed_kmh, alerts_encountered,
                    verified_limit_compliance_pct, fuel_price_eur_per_l, started_at, ended_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    trip_id,
                    user_id,
                    vehicle_id,
                    vehicle_type,
                    distance_m,
                    urban_m,
                    interurban_m,
                    duration_s,
                    round(avg_speed, 2),
                    alerts_cnt,
                    compliance_pct,
                    fuel_price,
                    started_at,
                    ended_at,
                ),
            )
            self._conn.commit()

        return self._estimate_trip_metrics(
            {
                "trip_id": trip_id,
                "user_id": user_id,
                "vehicle_id": vehicle_id,
                "vehicle_type": vehicle_type,
                "distance_m": distance_m,
                "urban_distance_m": urban_m,
                "interurban_distance_m": interurban_m,
                "duration_s": duration_s,
                "avg_speed_kmh": round(avg_speed, 2),
                "alerts_encountered": alerts_cnt,
                "verified_limit_compliance_pct": compliance_pct,
                "fuel_price_eur_per_l": fuel_price,
                "started_at": started_at,
                "ended_at": ended_at,
            }
        )

    @staticmethod
    def _estimate_trip_metrics(row: dict[str, Any]) -> dict[str, Any]:
        dist_km = float(row["distance_m"]) / 1000.0
        base_l_100 = DEFAULT_FUEL_CONSUMPTION_L_PER_100KM.get(row["vehicle_type"], 6.2)
        # Urbano consume ~20 % más que ciclo medio
        urban_km = float(row["urban_distance_m"]) / 1000.0
        inter_km = float(row["interurban_distance_m"]) / 1000.0
        est_liters = round(((urban_km * 1.20 + inter_km * 0.92) * base_l_100) / 100.0, 2)
        price = row.get("fuel_price_eur_per_l")
        est_cost = round(est_liters * float(price), 2) if price is not None else None

        enriched = dict(row)
        enriched["energy_estimate"] = {
            "estimated_fuel_liters": est_liters,
            "estimated_cost_eur": est_cost,
            "is_estimated": True,
            "cost_note_es": (
                "Coste estimado usando precio proporcionado por el usuario."
                if est_cost is not None
                else "Precio de combustible no disponible en tiempo real (coste omitido sin inventar tarifa)."
            ),
        }
        return enriched

    @staticmethod
    def _bucket_key(dt: datetime, granularity: str) -> str:
        g = granularity.lower()
        if g in ("day", "daily"):
            return dt.strftime("%Y-%m-%d")
        if g in ("week", "weekly"):
            iso_y, iso_w, _ = dt.isocalendar()
            return f"{iso_y}-W{iso_w:02d}"
        if g in ("month", "monthly"):
            return dt.strftime("%Y-%m")
        if g in ("year", "annual", "yearly"):
            return dt.strftime("%Y")
        raise ValueError("granularity debe ser daily, weekly, monthly o annual.")

    def query_stats(
        self,
        *,
        user_id: str,
        granularity: str = "monthly",
        vehicle_id: str | None = None,
    ) -> dict[str, Any]:
        if not user_id:
            raise ValueError("user_id obligatorio.")
        with self._lock:
            sql = "SELECT * FROM trip_stats_records WHERE user_id = ?"
            params: list[Any] = [user_id]
            if vehicle_id:
                sql += " AND vehicle_id = ?"
                params.append(vehicle_id)
            sql += " ORDER BY started_at DESC"
            rows = [dict(r) for r in self._conn.execute(sql, params).fetchall()]

        trips = [self._estimate_trip_metrics(r) for r in rows]
        buckets: dict[str, dict[str, Any]] = {}
        by_vehicle: dict[str, dict[str, Any]] = {}

        total_dist = 0
        total_urban = 0
        total_inter = 0
        total_dur = 0
        total_alerts = 0
        total_est_liters = 0.0

        for tr in trips:
            dt = parse_iso_utc(tr["started_at"]) or datetime.now(timezone.utc)
            bkey = self._bucket_key(dt, granularity)
            b = buckets.setdefault(
                bkey,
                {
                    "period_key": bkey,
                    "trips_count": 0,
                    "distance_m": 0,
                    "urban_distance_m": 0,
                    "interurban_distance_m": 0,
                    "duration_s": 0,
                    "estimated_fuel_liters": 0.0,
                    "is_estimated": True,
                },
            )
            b["trips_count"] += 1
            b["distance_m"] += tr["distance_m"]
            b["urban_distance_m"] += tr["urban_distance_m"]
            b["interurban_distance_m"] += tr["interurban_distance_m"]
            b["duration_s"] += tr["duration_s"]
            b["estimated_fuel_liters"] = round(b["estimated_fuel_liters"] + tr["energy_estimate"]["estimated_fuel_liters"], 2)

            vkey = tr.get("vehicle_id") or tr["vehicle_type"]
            vb = by_vehicle.setdefault(
                vkey,
                {
                    "vehicle_key": vkey,
                    "trips_count": 0,
                    "distance_m": 0,
                    "duration_s": 0,
                    "estimated_fuel_liters": 0.0,
                },
            )
            vb["trips_count"] += 1
            vb["distance_m"] += tr["distance_m"]
            vb["duration_s"] += tr["duration_s"]
            vb["estimated_fuel_liters"] = round(vb["estimated_fuel_liters"] + tr["energy_estimate"]["estimated_fuel_liters"], 2)

            total_dist += tr["distance_m"]
            total_urban += tr["urban_distance_m"]
            total_inter += tr["interurban_distance_m"]
            total_dur += tr["duration_s"]
            total_alerts += tr["alerts_encountered"]
            total_est_liters = round(total_est_liters + tr["energy_estimate"]["estimated_fuel_liters"], 2)

        return {
            "user_id": user_id,
            "granularity": granularity,
            "summary": {
                "trips_count": len(trips),
                "total_distance_m": total_dist,
                "road_type_breakdown": {
                    "urban_distance_m": total_urban,
                    "interurban_distance_m": total_inter,
                },
                "total_duration_s": total_dur,
                "alerts_encountered": total_alerts,
                "estimated_fuel_liters": total_est_liters,
                "is_estimated": True,
                "estimation_note_es": "Consumos y costes estimados estadísticamente; no representan telemetría certificada de surtidor.",
                "driver_judgment_omitted": True,
            },
            "periods": list(buckets.values()),
            "by_vehicle": list(by_vehicle.values()),
            "trips": trips,
        }
