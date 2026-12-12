"""Gestión ética de suscripciones (FREE / PREMIUM / PREMIUM_PLUS).

Garantiza que las alertas esenciales de seguridad vial nunca quedan bloqueadas
tras muro de pago y que no existe publicidad invasiva en conducción.
"""

from __future__ import annotations

import sqlite3
import threading
from typing import Any

from .trust_engine import utc_now_iso

VALID_TIERS = ("FREE", "PREMIUM", "PREMIUM_PLUS")
TIER_RANK = {"FREE": 0, "PREMIUM": 1, "PREMIUM_PLUS": 2}

ESSENTIAL_SAFETY_FEATURES = frozenset({
    "ESSENTIAL_SAFETY_ALERTS",
    "RADAR_FIXED_OFFICIAL",
    "SRTI_CRITICAL",
    "SPEED_LIMIT_DISPLAY",
    "HAZARD_WARNING",
    "COMMUNITY_SAFETY_ALERTS",
    "GEO_COMPLIANCE",
})

FEATURE_MIN_TIER: dict[str, str] = {
    "ESSENTIAL_SAFETY_ALERTS": "FREE",
    "RADAR_FIXED_OFFICIAL": "FREE",
    "SRTI_CRITICAL": "FREE",
    "SPEED_LIMIT_DISPLAY": "FREE",
    "HAZARD_WARNING": "FREE",
    "COMMUNITY_SAFETY_ALERTS": "FREE",
    "GEO_COMPLIANCE": "FREE",
    "OFFLINE_MAPS": "PREMIUM",
    "VEHICLE_HEAVY_PROFILES": "PREMIUM",
    "ROUTE_COMPARATOR_ADVANCED": "PREMIUM",
    "AEMET_FULL_CORRIDOR": "PREMIUM",
    "ROAD_STATS_EXPORT": "PREMIUM",
    "ROADGUARD_PREDICT_FULL": "PREMIUM_PLUS",
    "ROAD_AI_LIVE": "PREMIUM_PLUS",
    "UNLIMITED_VEHICLES": "PREMIUM_PLUS",
}


class SubscriptionPolicyService:
    """Política de niveles sin bloqueo de seguridad vial básica."""

    def __init__(self, conn: sqlite3.Connection, lock: threading.RLock) -> None:
        self._conn = conn
        self._lock = lock
        self._init_table()

    def _init_table(self) -> None:
        with self._lock:
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS user_subscriptions (
                    user_id TEXT PRIMARY KEY,
                    tier TEXT NOT NULL DEFAULT 'FREE' CHECK (tier IN ('FREE', 'PREMIUM', 'PREMIUM_PLUS')),
                    status TEXT NOT NULL DEFAULT 'ACTIVE',
                    updated_at TEXT NOT NULL
                );
                """
            )
            self._conn.commit()

    def get_subscription(self, user_id: str) -> dict[str, Any]:
        uid = (user_id or "guest").strip()
        with self._lock:
            row = self._conn.execute("SELECT * FROM user_subscriptions WHERE user_id = ?", (uid,)).fetchone()
        tier = str(row["tier"]) if row else "FREE"
        status = str(row["status"]) if row else "ACTIVE"
        updated_at = str(row["updated_at"]) if row else utc_now_iso()

        # Aunque el pago esté caducado, el nivel efectivo vuelve a FREE (nunca corta seguridad básica)
        effective_tier = tier if status in ("ACTIVE", "GRACE_PERIOD") else "FREE"
        entitlements = {
            feat: self.check_entitlement(effective_tier, feat)["allowed"]
            for feat in sorted(FEATURE_MIN_TIER)
        }
        return {
            "user_id": uid,
            "tier": tier,
            "effective_tier": effective_tier,
            "status": status,
            "invasive_ads_enabled": False,
            "essential_safety_locked": False,
            "entitlements": entitlements,
            "updated_at": updated_at,
        }

    def set_subscription(self, *, user_id: str, tier: str, status: str = "ACTIVE") -> dict[str, Any]:
        uid = (user_id or "").strip()
        if not uid:
            raise ValueError("user_id obligatorio.")
        tier_u = (tier or "").strip().upper()
        if tier_u not in VALID_TIERS:
            raise ValueError(f"Tier inválido '{tier_u}'. Permitidos: {VALID_TIERS}")
        status_u = (status or "ACTIVE").strip().upper()
        if status_u not in ("ACTIVE", "GRACE_PERIOD", "CANCELED", "EXPIRED"):
            raise ValueError("status de suscripción inválido.")

        now_iso = utc_now_iso()
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO user_subscriptions (user_id, tier, status, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET
                    tier=excluded.tier,
                    status=excluded.status,
                    updated_at=excluded.updated_at
                """,
                (uid, tier_u, status_u, now_iso),
            )
            self._conn.commit()
        return self.get_subscription(uid)

    @staticmethod
    def check_entitlement(tier: str, feature: str) -> dict[str, Any]:
        feat_u = (feature or "").strip().upper()
        tier_u = (tier or "FREE").strip().upper()
        if tier_u not in TIER_RANK:
            tier_u = "FREE"

        # Garantía incondicional de seguridad vial básica
        if feat_u in ESSENTIAL_SAFETY_FEATURES:
            return {
                "feature": feat_u,
                "tier": tier_u,
                "required_tier": "FREE",
                "allowed": True,
                "safety_guarantee": True,
            }

        req_tier = FEATURE_MIN_TIER.get(feat_u, "PREMIUM")
        allowed = TIER_RANK[tier_u] >= TIER_RANK[req_tier]
        return {
            "feature": feat_u,
            "tier": tier_u,
            "required_tier": req_tier,
            "allowed": allowed,
            "safety_guarantee": False,
        }
