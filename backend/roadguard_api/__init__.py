"""Paquete principal del backend Fase 1 de ROADGUARD GPS (España).

Implementado íntegramente con la biblioteca estándar de Python 3.12.
"""

from __future__ import annotations

from .models import (
    ConfidenceBreakdown,
    ConfirmationVote,
    EnforcementCategory,
    EnforcementPoint,
    EnforcementSubtype,
    GeoComplianceCountry,
    Incident,
    LifecycleStatus,
    OfflineRegion,
    SignCategory,
    SourceCategory,
    SpeedLimitKind,
    TrafficSign,
    UserSettings,
    VerificationStatus,
)

__version__ = "1.0.0-phase1"

__all__ = [
    "__version__",
    "ConfidenceBreakdown",
    "ConfirmationVote",
    "EnforcementCategory",
    "EnforcementPoint",
    "EnforcementSubtype",
    "GeoComplianceCountry",
    "Incident",
    "LifecycleStatus",
    "OfflineRegion",
    "SignCategory",
    "SourceCategory",
    "SpeedLimitKind",
    "TrafficSign",
    "UserSettings",
    "VerificationStatus",
]
