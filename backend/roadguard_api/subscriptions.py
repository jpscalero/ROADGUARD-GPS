"""Gestión ética de suscripciones (FREE / PREMIUM / PREMIUM_PLUS).

Garantiza que las alertas esenciales de seguridad vial nunca quedan bloqueadas
tras muro de pago y que no existe publicidad invasiva en conducción.
"""

from __future__ import annotations

import copy
import hashlib
import sqlite3
import threading
from typing import Any

from .trust_engine import utc_now_iso

VALID_TIERS = ("FREE", "PREMIUM", "PREMIUM_PLUS")
TIER_RANK = {"FREE": 0, "PREMIUM": 1, "PREMIUM_PLUS": 2}
VALID_STATUSES = ("ACTIVE", "GRACE_PERIOD", "CANCELED", "EXPIRED")
VALID_BILLING_PERIODS = ("NONE", "MONTHLY", "ANNUAL")
VALID_PURCHASE_SOURCES = ("NONE", "GOOGLE_PLAY", "APPLE_APP_STORE", "DEV_EVALUATION")
RESTORE_PURCHASE_SOURCES = frozenset({"GOOGLE_PLAY", "APPLE_APP_STORE", "DEV_EVALUATION"})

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
    "NAVIGATION_CORE": "FREE",
    "OFFLINE_MAPS": "PREMIUM",
    "VEHICLE_HEAVY_PROFILES": "PREMIUM",
    "ROUTE_COMPARATOR_ADVANCED": "PREMIUM",
    "AEMET_FULL_CORRIDOR": "PREMIUM",
    "ROAD_STATS_EXPORT": "PREMIUM",
    "ANDROID_AUTO_ADVANCED": "PREMIUM",
    "ROADGUARD_PREDICT_FULL": "PREMIUM_PLUS",
    "ROAD_AI_LIVE": "PREMIUM_PLUS",
    "OBD2_TELEMETRY": "PREMIUM_PLUS",
    "UNLIMITED_VEHICLES": "PREMIUM_PLUS",
}

SUBSCRIPTION_PLANS_CATALOG: dict[str, dict[str, Any]] = {
    "FREE": {
        "tier": "FREE",
        "title_es": "Gratis (FREE)",
        "price_monthly_eur": 0.0,
        "price_annual_eur": 0.0,
        "net_monthly_est_eur": 0.0,
        "net_annual_monthly_eq_eur": 0.0,
        "max_vehicles": 1,
        "product_id_monthly": None,
        "product_id_annual": None,
        "highlights_es": [
            "Seguridad vial esencial 100 % desbloqueada: límites de velocidad, STOP, Ceda el paso, pasos de peatones y semáforos",
            "Radares fijos oficiales (DGT, SCT, DT-GV), incidencias SRTI críticas y peligros comunitarios",
            "Navegación núcleo (turn-by-turn y Free Drive) y geovallado legal ES/FR/DE/CH",
            "Cero publicidad invasiva y 1 perfil de vehículo estándar",
        ],
    },
    "PREMIUM": {
        "tier": "PREMIUM",
        "title_es": "Premium",
        "price_monthly_eur": 2.99,
        "price_annual_eur": 24.99,
        "net_monthly_est_eur": 2.10,
        "net_annual_monthly_eq_eur": 1.76,
        "max_vehicles": 3,
        "product_id_monthly": "roadguard_premium_monthly",
        "product_id_annual": "roadguard_premium_annual",
        "highlights_es": [
            "Todo lo incluido en Gratis (FREE), con 0 anuncios invasivos",
            "Mapas regionales offline gzip + verificación SHA-256",
            "Perfiles pesados con restricciones de gálibo, masa y ZBE (hasta 3 vehículos)",
            "Comparador multi-ruta avanzado y corredor meteorológico AEMET completo",
            "Estadísticas exportables (GPX/CSV/JSON) y Android Auto avanzado",
        ],
    },
    "PREMIUM_PLUS": {
        "tier": "PREMIUM_PLUS",
        "title_es": "Premium Plus",
        "price_monthly_eur": 5.99,
        "price_annual_eur": 49.99,
        "net_monthly_est_eur": 4.20,
        "net_annual_monthly_eq_eur": 3.51,
        "max_vehicles": None,
        "product_id_monthly": "roadguard_premium_plus_monthly",
        "product_id_annual": "roadguard_premium_plus_annual",
        "highlights_es": [
            "Todo lo incluido en Premium, con 0 anuncios invasivos",
            "ROADGUARD PREDICT completo en tiempo real y planificación de corredor",
            "ROAD AI en vivo cuando el usuario lo active (100 % local, sin subida de vídeo)",
            "Telemetría pasiva OBD-II de solo lectura",
            "Perfiles de vehículos ilimitados",
        ],
    },
}

PRODUCT_ID_TO_PLAN: dict[str, tuple[str, str]] = {}
for _tier_key, _plan_meta in SUBSCRIPTION_PLANS_CATALOG.items():
    if _plan_meta["product_id_monthly"]:
        PRODUCT_ID_TO_PLAN[str(_plan_meta["product_id_monthly"])] = (_tier_key, "MONTHLY")
    if _plan_meta["product_id_annual"]:
        PRODUCT_ID_TO_PLAN[str(_plan_meta["product_id_annual"])] = (_tier_key, "ANNUAL")


def _hash_purchase_token(token: str | None) -> str | None:
    cleaned = (token or "").strip()
    if not cleaned:
        return None
    return hashlib.sha256(cleaned.encode("utf-8")).hexdigest()


def get_catalog() -> dict[str, Any]:
    """Devuelve el catálogo completo del modelo ético de suscripciones."""
    return {
        "plans": [copy.deepcopy(SUBSCRIPTION_PLANS_CATALOG[tier]) for tier in VALID_TIERS],
        "currency": "EUR",
        "vat_included": True,
        "vat_rate_pct": 21,
        "invasive_ads_enabled": False,
        "essential_safety_locked": False,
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
                    billing_period TEXT NOT NULL DEFAULT 'NONE',
                    purchase_source TEXT NOT NULL DEFAULT 'NONE',
                    product_id TEXT,
                    purchase_token_hash TEXT,
                    updated_at TEXT NOT NULL
                );
                """
            )
            cols_info = self._conn.execute("PRAGMA table_info(user_subscriptions)").fetchall()
            existing_cols = {
                str(r["name"] if hasattr(r, "keys") else r[1])
                for r in cols_info
            }
            migrations: tuple[tuple[str, str], ...] = (
                ("billing_period", "TEXT NOT NULL DEFAULT 'NONE'"),
                ("purchase_source", "TEXT NOT NULL DEFAULT 'NONE'"),
                ("product_id", "TEXT"),
                ("purchase_token_hash", "TEXT"),
            )
            for col_name, col_def in migrations:
                if col_name not in existing_cols:
                    self._conn.execute(f"ALTER TABLE user_subscriptions ADD COLUMN {col_name} {col_def}")
            self._conn.commit()

    @staticmethod
    def get_catalog() -> dict[str, Any]:
        return get_catalog()

    def get_subscription(self, user_id: str) -> dict[str, Any]:
        uid = (user_id or "").strip() or "guest"
        with self._lock:
            row = self._conn.execute(
                """
                SELECT user_id, tier, status, billing_period, purchase_source, product_id, updated_at
                FROM user_subscriptions
                WHERE user_id = ?
                """,
                (uid,),
            ).fetchone()
        if row is not None:
            if hasattr(row, "keys"):
                tier = str(row["tier"])
                status = str(row["status"])
                billing_period = str(row["billing_period"] or "NONE")
                purchase_source = str(row["purchase_source"] or "NONE")
                product_id = str(row["product_id"]) if row["product_id"] is not None else None
                updated_at = str(row["updated_at"])
            else:
                tier = str(row[1])
                status = str(row[2])
                billing_period = str(row[3] or "NONE")
                purchase_source = str(row[4] or "NONE")
                product_id = str(row[5]) if row[5] is not None else None
                updated_at = str(row[6])
        else:
            tier = "FREE"
            status = "ACTIVE"
            billing_period = "NONE"
            purchase_source = "NONE"
            product_id = None
            updated_at = utc_now_iso()

        # Aunque el pago esté caducado, el nivel efectivo vuelve a FREE (nunca corta seguridad básica)
        effective_tier = tier if status in ("ACTIVE", "GRACE_PERIOD") else "FREE"
        if effective_tier not in SUBSCRIPTION_PLANS_CATALOG:
            effective_tier = "FREE"
        plan_details = copy.deepcopy(SUBSCRIPTION_PLANS_CATALOG[effective_tier])
        entitlements = {
            feat: self.check_entitlement(effective_tier, feat)["allowed"]
            for feat in sorted(FEATURE_MIN_TIER)
        }
        return {
            "user_id": uid,
            "tier": tier,
            "effective_tier": effective_tier,
            "status": status,
            "billing_period": billing_period,
            "purchase_source": purchase_source,
            "product_id": product_id,
            "max_vehicles": plan_details["max_vehicles"],
            "plan_details": plan_details,
            "invasive_ads_enabled": False,
            "essential_safety_locked": False,
            "entitlements": entitlements,
            "updated_at": updated_at,
        }

    def set_subscription(
        self,
        *,
        user_id: str,
        tier: str,
        status: str = "ACTIVE",
        billing_period: str | None = None,
        purchase_source: str | None = None,
        product_id: str | None = None,
        purchase_token: str | None = None,
    ) -> dict[str, Any]:
        uid = (user_id or "").strip()
        if not uid:
            raise ValueError("user_id obligatorio.")
        tier_u = (tier or "").strip().upper()
        if tier_u not in VALID_TIERS:
            raise ValueError(f"Tier inválido '{tier_u}'. Permitidos: {VALID_TIERS}")
        status_u = (status or "ACTIVE").strip().upper()
        if status_u not in VALID_STATUSES:
            raise ValueError("status de suscripción inválido.")

        billing_raw = (billing_period or "").strip().upper()
        if billing_raw and billing_raw not in VALID_BILLING_PERIODS:
            raise ValueError(
                f"billing_period inválido '{billing_raw}'. Permitidos: {VALID_BILLING_PERIODS}"
            )

        source_u = (purchase_source or "").strip().upper() or "NONE"
        if source_u not in VALID_PURCHASE_SOURCES:
            raise ValueError(
                f"purchase_source inválido '{source_u}'. Permitidos: {VALID_PURCHASE_SOURCES}"
            )

        product_clean = (product_id or "").strip() or None
        if product_clean is not None:
            if product_clean not in PRODUCT_ID_TO_PLAN:
                raise ValueError(f"product_id desconocido '{product_clean}'.")
            prod_tier, prod_period = PRODUCT_ID_TO_PLAN[product_clean]
            if prod_tier != tier_u:
                raise ValueError(
                    f"product_id '{product_clean}' corresponde al plan '{prod_tier}', no a '{tier_u}'."
                )
            if billing_raw and billing_raw != "NONE" and billing_raw != prod_period:
                raise ValueError(
                    f"billing_period '{billing_raw}' incompatible con product_id '{product_clean}' ({prod_period})."
                )
            billing_u = prod_period
        else:
            billing_u = billing_raw or "NONE"

        if tier_u == "FREE" and billing_u != "NONE":
            raise ValueError("El plan FREE no admite billing_period distinto de 'NONE'.")

        token_hash = _hash_purchase_token(purchase_token) if tier_u != "FREE" else None
        now_iso = utc_now_iso()
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO user_subscriptions (
                    user_id, tier, status, billing_period, purchase_source, product_id, purchase_token_hash, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET
                    tier=excluded.tier,
                    status=excluded.status,
                    billing_period=excluded.billing_period,
                    purchase_source=excluded.purchase_source,
                    product_id=excluded.product_id,
                    purchase_token_hash=excluded.purchase_token_hash,
                    updated_at=excluded.updated_at
                """,
                (uid, tier_u, status_u, billing_u, source_u, product_clean, token_hash, now_iso),
            )
            self._conn.commit()
        return self.get_subscription(uid)

    def restore_subscription(
        self,
        user_id: str,
        *,
        purchase_token: str | None = None,
        product_id: str | None = None,
        purchase_source: str | None = None,
    ) -> dict[str, Any]:
        """Restaura una compra válida del catálogo guardando solo el hash SHA-256 del token."""
        uid = (user_id or "").strip()
        if not uid:
            raise ValueError("user_id obligatorio.")
        pid = (product_id or "").strip()
        src = (purchase_source or "").strip().upper()
        if pid in PRODUCT_ID_TO_PLAN and src in RESTORE_PURCHASE_SOURCES:
            tier, billing_period = PRODUCT_ID_TO_PLAN[pid]
            return self.set_subscription(
                user_id=uid,
                tier=tier,
                status="ACTIVE",
                billing_period=billing_period,
                purchase_source=src,
                product_id=pid,
                purchase_token=purchase_token,
            )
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
