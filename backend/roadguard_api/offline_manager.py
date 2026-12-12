"""Gestor de paquetes regionales offline (gzip JSON + verificación SHA-256)."""

from __future__ import annotations

import gzip
import hashlib
import json
from typing import Any

from .trust_engine import utc_now_iso

SPANISH_OFFLINE_REGIONS: tuple[dict[str, Any], ...] = (
    {
        "region_code": "ES-MD",
        "name_es": "Comunidad de Madrid",
        "bbox": [-4.58, 39.88, -3.05, 41.17],
        "package_version": "2026.12.1",
        "updated_at": "2026-12-11T04:00:00Z",
    },
    {
        "region_code": "ES-CT",
        "name_es": "Cataluña (incluye catálogo SCT)",
        "bbox": [0.15, 40.52, 3.33, 42.86],
        "package_version": "2026.12.1",
        "updated_at": "2026-12-11T04:00:00Z",
    },
    {
        "region_code": "ES-AN",
        "name_es": "Andalucía",
        "bbox": [-7.53, 36.00, -1.63, 38.73],
        "package_version": "2026.12.1",
        "updated_at": "2026-12-11T04:00:00Z",
    },
    {
        "region_code": "ES-PV",
        "name_es": "País Vasco / Euskadi (incluye DT-GV CC BY)",
        "bbox": [-3.45, 42.47, -1.73, 43.46],
        "package_version": "2026.12.1",
        "updated_at": "2026-12-11T04:00:00Z",
    },
    {
        "region_code": "ES-VC",
        "name_es": "Comunidad Valenciana",
        "bbox": [-1.53, 37.84, 0.52, 40.79],
        "package_version": "2026.12.1",
        "updated_at": "2026-12-11T04:00:00Z",
    },
    {
        "region_code": "ES-GA",
        "name_es": "Galicia",
        "bbox": [-9.30, 41.80, -6.73, 43.79],
        "package_version": "2026.12.1",
        "updated_at": "2026-12-11T04:00:00Z",
    },
    {
        "region_code": "ES-ALL",
        "name_es": "España Completa (Red Estatal + CCAA)",
        "bbox": [-18.20, 27.60, 4.35, 43.85],
        "package_version": "2026.12.1",
        "updated_at": "2026-12-11T04:00:00Z",
    },
)


def _in_bbox(lat: float, lon: float, bbox: list[float]) -> bool:
    min_lon, min_lat, max_lon, max_lat = bbox
    return min_lon <= lon <= max_lon and min_lat <= lat <= max_lat


class OfflinePackageBuilder:
    """Construye paquetes offline deterministas gzip+JSON con SHA-256 verificable."""

    def __init__(
        self,
        *,
        signs: list[dict[str, Any]],
        enforcement_points: list[dict[str, Any]],
        pois: list[dict[str, Any]],
        road_nodes: list[dict[str, Any]],
        road_edges: list[dict[str, Any]],
    ) -> None:
        self.signs = signs
        self.enforcement_points = enforcement_points
        self.pois = pois
        self.road_nodes = road_nodes
        self.road_edges = road_edges
        self._cache: dict[str, tuple[dict[str, Any], bytes]] = {}

    def build_region_package(self, region_code: str) -> tuple[dict[str, Any], bytes]:
        code_u = region_code.upper()
        if code_u in self._cache:
            return self._cache[code_u]

        meta = next((r for r in SPANISH_OFFLINE_REGIONS if r["region_code"] == code_u), None)
        if meta is None:
            raise KeyError(f"Región offline desconocida: {region_code}")

        bbox = meta["bbox"]
        reg_signs = [s for s in self.signs if _in_bbox(float(s["lat"]), float(s["lon"]), bbox)]
        # Solo puntos autorizados legales (nunca controles policiales comunitarios)
        reg_enfs = [
            e
            for e in self.enforcement_points
            if _in_bbox(float(e["lat"]), float(e["lon"]), bbox)
            and e.get("device_category") in ("RADAR", "CAMERA", "CONTROL")
        ]
        reg_pois = [p for p in self.pois if _in_bbox(float(p["lat"]), float(p["lon"]), bbox)]
        reg_nodes = [n for n in self.road_nodes if _in_bbox(float(n["lat"]), float(n["lon"]), bbox)]
        node_ids = {str(n["id"]) for n in reg_nodes}
        reg_edges = [
            e for e in self.road_edges if str(e["from_node"]) in node_ids and str(e["to_node"]) in node_ids
        ]

        package_doc = {
            "manifest": {
                "region_code": meta["region_code"],
                "name_es": meta["name_es"],
                "package_version": meta["package_version"],
                "updated_at": meta["updated_at"],
                "generated_format": "roadguard-offline-json-v1",
                "is_demo_reference": True,
                "synthetic": True,
                "attributions": [
                    "© OpenStreetMap contributors (ODbL 1.0)",
                    "Dirección General de Tráfico — NAP",
                    "Servei Català de Trànsit (SCT)",
                    "Dirección de Tráfico del Gobierno Vasco (DT-GV, CC BY)",
                ],
            },
            "roads": {
                "nodes": reg_nodes,
                "edges": reg_edges,
            },
            "traffic_signs": reg_signs,
            "authorized_enforcement_points": reg_enfs,
            "services_pois": reg_pois,
        }
        raw_json = json.dumps(package_doc, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
        gz_bytes = gzip.compress(raw_json, compresslevel=6, mtime=0)
        sha256_hex = hashlib.sha256(gz_bytes).hexdigest()

        summary = {
            "region_code": meta["region_code"],
            "name_es": meta["name_es"],
            "package_version": meta["package_version"],
            "size_bytes": len(gz_bytes),
            "sha256_checksum": sha256_hex,
            "updated_at": meta["updated_at"],
            "includes_routing_tiles": True,
            "includes_vector_tiles": True,
            "includes_signs_sqlite": True,
            "roads_edges_count": len(reg_edges),
            "signs_count": len(reg_signs),
            "authorized_enforcement_count": len(reg_enfs),
            "pois_count": len(reg_pois),
            "is_demo_reference": True,
            "synthetic": True,
        }
        self._cache[code_u] = (summary, gz_bytes)
        return summary, gz_bytes

    def list_regions(self) -> list[dict[str, Any]]:
        return [self.build_region_package(r["region_code"])[0] for r in SPANISH_OFFLINE_REGIONS]
