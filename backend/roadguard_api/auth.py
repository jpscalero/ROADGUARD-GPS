"""Autenticación segura en biblioteca estándar (PBKDF2-HMAC-SHA256 + JWT HS256).

Incluye access_token (15 minutos) y refresh_token rotatorio con revocación y
detección de reutilización sobre la familia completa de tokens.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
import secrets
import sqlite3
import threading
import time
import uuid
from datetime import datetime, timezone
from typing import Any

PBKDF2_ITERATIONS = 120_000
ACCESS_TOKEN_TTL_S = 15 * 60          # 15 minutos
REFRESH_TOKEN_TTL_S = 30 * 24 * 3600  # 30 días


class AuthError(ValueError):
    """Error de autenticación, firma JWT o reutilización de refresh token."""

    def __init__(self, message: str, error_code: str = "AUTH_ERROR", status_code: int = 401) -> None:
        super().__init__(message)
        self.error_code = error_code
        self.status_code = status_code


def _b64url_encode(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def _b64url_decode(val: str) -> bytes:
    pad = "=" * (-len(val) % 4)
    return base64.urlsafe_b64decode(val + pad)


def hash_password(password: str, *, iterations: int = PBKDF2_ITERATIONS) -> str:
    """Genera hash PBKDF2-HMAC-SHA256 con salt aleatoria de 16 bytes."""
    if not password or len(password) < 8:
        raise AuthError("La contraseña debe tener al menos 8 caracteres.", "WEAK_PASSWORD", 400)
    salt = secrets.token_bytes(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, iterations)
    return f"pbkdf2_sha256${iterations}${_b64url_encode(salt)}${_b64url_encode(digest)}"


def verify_password(password: str, stored_hash: str) -> bool:
    """Verifica contraseña en tiempo constante con `hmac.compare_digest`."""
    try:
        scheme, iter_s, salt_b64, hash_b64 = stored_hash.split("$", 3)
        if scheme != "pbkdf2_sha256":
            return False
        iterations = int(iter_s)
        salt = _b64url_decode(salt_b64)
        expected = _b64url_decode(hash_b64)
    except Exception:
        return False

    computed = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, iterations)
    return hmac.compare_digest(computed, expected)


def create_jwt_hs256(
    *,
    subject: str,
    role: str,
    tier: str,
    secret_key: str,
    ttl_seconds: int = ACCESS_TOKEN_TTL_S,
    now_ts: int | None = None,
) -> str:
    """Firma un JWT HMAC-SHA256 con caducidad corta (15 minutos por defecto)."""
    issued_at = int(time.time()) if now_ts is None else int(now_ts)
    header = {"alg": "HS256", "typ": "JWT"}
    payload = {
        "sub": subject,
        "role": role,
        "tier": tier,
        "iat": issued_at,
        "exp": issued_at + ttl_seconds,
        "jti": str(uuid.uuid4()),
    }
    h_b64 = _b64url_encode(json.dumps(header, separators=(",", ":"), sort_keys=True).encode("utf-8"))
    p_b64 = _b64url_encode(json.dumps(payload, separators=(",", ":"), sort_keys=True).encode("utf-8"))
    signing_input = f"{h_b64}.{p_b64}".encode("ascii")
    sig = hmac.new(secret_key.encode("utf-8"), signing_input, hashlib.sha256).digest()
    return f"{h_b64}.{p_b64}.{_b64url_encode(sig)}"


def decode_jwt_hs256(token: str, secret_key: str, *, now_ts: int | None = None) -> dict[str, Any]:
    """Verifica firma HS256 y caducidad del JWT."""
    parts = token.strip().split(".")
    if len(parts) != 3:
        raise AuthError("Formato de token JWT inválido.", "INVALID_TOKEN", 401)
    h_b64, p_b64, s_b64 = parts
    signing_input = f"{h_b64}.{p_b64}".encode("ascii")
    expected_sig = hmac.new(secret_key.encode("utf-8"), signing_input, hashlib.sha256).digest()
    try:
        actual_sig = _b64url_decode(s_b64)
        header = json.loads(_b64url_decode(h_b64).decode("utf-8"))
        payload = json.loads(_b64url_decode(p_b64).decode("utf-8"))
    except Exception as exc:
        raise AuthError("Token JWT corrupto.", "INVALID_TOKEN", 401) from exc

    if header.get("alg") != "HS256" or not hmac.compare_digest(expected_sig, actual_sig):
        raise AuthError("Firma JWT inválida.", "INVALID_TOKEN_SIGNATURE", 401)

    current = int(time.time()) if now_ts is None else int(now_ts)
    exp = payload.get("exp")
    if not isinstance(exp, int) or current >= exp:
        raise AuthError("El token de acceso ha expirado.", "TOKEN_EXPIRED", 401)

    return payload


def _token_digest(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def _ts_to_iso(ts: int) -> str:
    return datetime.fromtimestamp(ts, tz=timezone.utc).isoformat().replace("+00:00", "Z")


class AuthService:
    """Servicio de cuentas, sesiones JWT (15 min) y refresh tokens rotatorios."""

    def __init__(self, conn: sqlite3.Connection, lock: threading.RLock, *, secret_key: str | None = None) -> None:
        self._conn = conn
        self._lock = lock
        # En despliegue se inyecta ROADGUARD_JWT_SECRET; en memoria genera secreto fuerte efímero por instancia
        self.secret_key = secret_key or os.environ.get("ROADGUARD_JWT_SECRET") or secrets.token_urlsafe(48)
        self._init_tables()

    def _init_tables(self) -> None:
        with self._lock:
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS auth_accounts (
                    user_id TEXT PRIMARY KEY,
                    email_norm TEXT NOT NULL UNIQUE,
                    password_hash TEXT NOT NULL,
                    display_alias TEXT NOT NULL,
                    role TEXT NOT NULL DEFAULT 'driver',
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS refresh_tokens (
                    token_hash TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    family_id TEXT NOT NULL,
                    used_at INTEGER,
                    revoked_at INTEGER,
                    expires_at INTEGER NOT NULL,
                    created_at INTEGER NOT NULL
                );

                CREATE INDEX IF NOT EXISTS idx_refresh_family ON refresh_tokens(family_id);
                """
            )
            self._conn.commit()

    def register(
        self,
        *,
        email: str,
        password: str,
        display_alias: str | None = None,
        role: str = "driver",
        tier: str = "FREE",
    ) -> dict[str, Any]:
        email_norm = (email or "").strip().lower()
        if "@" not in email_norm or len(email_norm) < 5:
            raise AuthError("Correo electrónico inválido.", "INVALID_EMAIL", 400)

        pwd_hash = hash_password(password)
        user_id = f"usr-{uuid.uuid4()}"
        alias = (display_alias or email_norm.split("@")[0])[:64]
        now_ts = int(time.time())

        with self._lock:
            exists = self._conn.execute("SELECT user_id FROM auth_accounts WHERE email_norm = ?", (email_norm,)).fetchone()
            if exists is not None:
                raise AuthError("El correo electrónico ya está registrado.", "EMAIL_ALREADY_EXISTS", 409)

            self._conn.execute(
                """
                INSERT INTO auth_accounts (user_id, email_norm, password_hash, display_alias, role, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (user_id, email_norm, pwd_hash, alias, role, _ts_to_iso(now_ts)),
            )
            family_id = str(uuid.uuid4())
            tokens = self._issue_session_pair(user_id=user_id, role=role, tier=tier, family_id=family_id, now_ts=now_ts)
            self._conn.commit()

        return {
            "user_id": user_id,
            "email": email_norm,
            "display_alias": alias,
            "role": role,
            **tokens,
        }

    def login(self, *, email: str, password: str, tier_lookup: Any = None) -> dict[str, Any]:
        email_norm = (email or "").strip().lower()
        with self._lock:
            row = self._conn.execute("SELECT * FROM auth_accounts WHERE email_norm = ?", (email_norm,)).fetchone()
            if row is None or not verify_password(password, row["password_hash"]):
                raise AuthError("Credenciales inválidas.", "INVALID_CREDENTIALS", 401)
            user_id = str(row["user_id"])
            role = str(row["role"])
            tier = tier_lookup(user_id) if callable(tier_lookup) else "FREE"
            family_id = str(uuid.uuid4())
            tokens = self._issue_session_pair(user_id=user_id, role=role, tier=tier, family_id=family_id, now_ts=int(time.time()))
            self._conn.commit()

        return {
            "user_id": user_id,
            "email": email_norm,
            "display_alias": str(row["display_alias"]),
            "role": role,
            **tokens,
        }

    def refresh(self, *, refresh_token: str, tier_lookup: Any = None, now_ts: int | None = None) -> dict[str, Any]:
        if not refresh_token:
            raise AuthError("refresh_token obligatorio.", "MISSING_REFRESH_TOKEN", 400)
        thash = _token_digest(refresh_token)
        current = int(time.time()) if now_ts is None else int(now_ts)

        with self._lock:
            row = self._conn.execute("SELECT * FROM refresh_tokens WHERE token_hash = ?", (thash,)).fetchone()
            if row is None:
                raise AuthError("Refresh token desconocido.", "INVALID_REFRESH_TOKEN", 401)

            family_id = str(row["family_id"])
            # Detección de reutilización: si ya fue usado, revoca toda la familia de inmediato
            if row["used_at"] is not None:
                self._conn.execute(
                    "UPDATE refresh_tokens SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL",
                    (current, family_id),
                )
                self._conn.commit()
                raise AuthError(
                    "Reutilización de refresh_token detectada; sesión de familia revocada por seguridad.",
                    "REFRESH_TOKEN_REUSE_DETECTED",
                    401,
                )

            if row["revoked_at"] is not None or current >= int(row["expires_at"]):
                raise AuthError("Refresh token revocado o caducado.", "REFRESH_TOKEN_REVOKED", 401)

            user_id = str(row["user_id"])
            acc = self._conn.execute("SELECT role FROM auth_accounts WHERE user_id = ?", (user_id,)).fetchone()
            if acc is None:
                raise AuthError("Cuenta inexistente.", "INVALID_ACCOUNT", 401)

            self._conn.execute("UPDATE refresh_tokens SET used_at = ? WHERE token_hash = ?", (current, thash))
            tier = tier_lookup(user_id) if callable(tier_lookup) else "FREE"
            tokens = self._issue_session_pair(
                user_id=user_id,
                role=str(acc["role"]),
                tier=tier,
                family_id=family_id,
                now_ts=current,
            )
            self._conn.commit()

        return {"user_id": user_id, **tokens}

    def logout(self, *, refresh_token: str) -> dict[str, Any]:
        if not refresh_token:
            raise AuthError("refresh_token obligatorio.", "MISSING_REFRESH_TOKEN", 400)
        thash = _token_digest(refresh_token)
        now_ts = int(time.time())
        with self._lock:
            row = self._conn.execute("SELECT family_id FROM refresh_tokens WHERE token_hash = ?", (thash,)).fetchone()
            if row is not None:
                self._conn.execute(
                    "UPDATE refresh_tokens SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL",
                    (now_ts, str(row["family_id"])),
                )
                self._conn.commit()
        return {"status": "REVOKED", "revoked_at": _ts_to_iso(now_ts)}

    def verify_access_token(self, token: str) -> dict[str, Any]:
        return decode_jwt_hs256(token, self.secret_key)

    def _issue_session_pair(
        self,
        *,
        user_id: str,
        role: str,
        tier: str,
        family_id: str,
        now_ts: int,
    ) -> dict[str, Any]:
        access_token = create_jwt_hs256(
            subject=user_id,
            role=role,
            tier=tier,
            secret_key=self.secret_key,
            ttl_seconds=ACCESS_TOKEN_TTL_S,
            now_ts=now_ts,
        )
        raw_refresh = secrets.token_urlsafe(48)
        self._conn.execute(
            """
            INSERT INTO refresh_tokens (token_hash, user_id, family_id, used_at, revoked_at, expires_at, created_at)
            VALUES (?, ?, ?, NULL, NULL, ?, ?)
            """,
            (_token_digest(raw_refresh), user_id, family_id, now_ts + REFRESH_TOKEN_TTL_S, now_ts),
        )
        return {
            "token_type": "Bearer",
            "access_token": access_token,
            "expires_in": ACCESS_TOKEN_TTL_S,
            "refresh_token": raw_refresh,
            "refresh_expires_in": REFRESH_TOKEN_TTL_S,
        }
