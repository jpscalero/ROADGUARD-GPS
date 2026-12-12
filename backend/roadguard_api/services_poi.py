"""Parking, Servicios y POIs con regla estricta anti-invención (RV-02).

Cubre: gasolineras, carga eléctrica, aparcamientos, áreas de descanso/servicio,
talleres, hospitales, farmacias, restaurantes, hoteles, aseos, fuentes y POIs turísticos.
Si no existe fuente en vivo fiable, jamás inventa precios ni plazas libres.
"""

from __future__ import annotations

from typing import Any
import unicodedata

from .spatial import haversine_meters


def _fold_spanish_text(text: str | None) -> str:
    """Normaliza mayúsculas y elimina tildes/diacríticos para búsquedas en español."""
    raw = (text or "").strip().lower()
    decomposed = unicodedata.normalize("NFKD", raw)
    return "".join(ch for ch in decomposed if not unicodedata.combining(ch))

POI_CATEGORIES = frozenset({
    "GAS_STATION",
    "EV_CHARGING",
    "PARKING",
    "REST_AREA",
    "SERVICE_AREA",
    "WORKSHOP",
    "HOSPITAL",
    "PHARMACY",
    "RESTAURANT",
    "HOTEL",
    "TOILET",
    "DRINKING_WATER",
    "TOURIST_POI",
})


def sanitize_poi_record(raw: dict[str, Any]) -> dict[str, Any]:
    """Aplica invariante anti-invención sobre precios y disponibilidad en tiempo real."""
    item = dict(raw)
    live_avail = bool(item.get("has_live_availability_feed", False))
    live_price = bool(item.get("has_live_price_feed", False))

    if not live_avail or item.get("available_spots") is None:
        item["available_spots"] = None
        item["availability_status"] = "UNCONFIRMED"
        item["availability_note_es"] = "Disponibilidad no confirmada"
    else:
        item["availability_status"] = "LIVE_VERIFIED"
        item["availability_note_es"] = f"{item['available_spots']} plazas/tomas reportadas en tiempo real"

    if not live_price or item.get("fuel_price_eur_l") is None:
        item["fuel_price_eur_l"] = None
        item["price_status"] = "UNCONFIRMED"
    else:
        item["price_status"] = "LIVE_VERIFIED"

    return item


def search_services_pois(
    pois: list[dict[str, Any]],
    *,
    lat: float | None = None,
    lon: float | None = None,
    radius_m: float = 5000.0,
    category: str | None = None,
    open_24h: bool | None = None,
    ev_connector: str | None = None,
    query_text: str | None = None,
) -> list[dict[str, Any]]:
    """Filtra y ordena POIs de servicio garantizando ausencia de datos inventados."""
    cat_filter = category.strip().upper() if category else None
    if cat_filter and cat_filter not in POI_CATEGORIES:
        raise ValueError(f"Categoría POI inválida: '{cat_filter}'.")

    q_norm = _fold_spanish_text(query_text) if query_text else None
    conn_norm = ev_connector.strip().upper() if ev_connector else None

    results: list[dict[str, Any]] = []
    for raw in pois:
        if cat_filter and str(raw.get("category") or "").upper() != cat_filter:
            continue
        if open_24h is True and not raw.get("open_24h"):
            continue
        if conn_norm:
            connectors = [str(c).upper() for c in (raw.get("ev_connectors") or [])]
            if conn_norm not in connectors:
                continue
        if q_norm:
            haystack = _fold_spanish_text(
                f"{raw.get('name_es', '')} {raw.get('category', '')} {raw.get('road_code', '')} {raw.get('address_es', '')}"
            )
            if q_norm not in haystack:
                continue

        sanitized = sanitize_poi_record(raw)
        if lat is not None and lon is not None:
            dist_m = haversine_meters(lat, lon, float(raw["lat"]), float(raw["lon"]))
            if dist_m > radius_m:
                continue
            sanitized["distance_m"] = round(dist_m, 1)
        results.append(sanitized)

    if lat is not None and lon is not None:
        results.sort(key=lambda x: x["distance_m"])
    return results
