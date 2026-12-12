"""Road Intelligence — Inspección previa de características viales por corredor/ruta."""

from __future__ import annotations

from typing import Any

from .predict_engine import analyze_corridor_predictions
from .spatial import haversine_meters, point_to_segment_distance_meters


def inspect_corridor_intelligence(
    *,
    edges: list[dict[str, Any]],
    nodes: dict[str, dict[str, Any]],
    signs: list[dict[str, Any]],
    incidents: list[dict[str, Any]],
    lat: float | None = None,
    lon: float | None = None,
    origin: dict[str, float] | None = None,
    destination: dict[str, float] | None = None,
    radius_m: float = 2000.0,
) -> dict[str, Any]:
    """Inspecciona carriles, sentido, límites, curvatura, pendiente, pasos de peatones,

    zonas escolares, obras y estado de frescura cartográfica sobre el corredor.
    """
    selected_edges: list[dict[str, Any]] = []
    if origin and destination:
        o_lat, o_lon = float(origin["lat"]), float(origin["lon"])
        d_lat, d_lon = float(destination["lat"]), float(destination["lon"])
        for edge in edges:
            mid_lat = float(edge.get("mid_lat") or nodes.get(edge["from_node"], {}).get("lat", 0.0))
            mid_lon = float(edge.get("mid_lon") or nodes.get(edge["from_node"], {}).get("lon", 0.0))
            if point_to_segment_distance_meters(mid_lat, mid_lon, o_lat, o_lon, d_lat, d_lon) <= radius_m:
                selected_edges.append(edge)
    elif lat is not None and lon is not None:
        for edge in edges:
            mid_lat = float(edge.get("mid_lat") or nodes.get(edge["from_node"], {}).get("lat", 0.0))
            mid_lon = float(edge.get("mid_lon") or nodes.get(edge["from_node"], {}).get("lon", 0.0))
            if haversine_meters(lat, lon, mid_lat, mid_lon) <= radius_m:
                selected_edges.append(edge)
    else:
        selected_edges = list(edges)

    def _in_scope(item: dict[str, Any]) -> bool:
        ilat, ilon = float(item["lat"]), float(item["lon"])
        if origin and destination:
            return point_to_segment_distance_meters(
                ilat, ilon,
                float(origin["lat"]), float(origin["lon"]),
                float(destination["lat"]), float(destination["lon"]),
            ) <= radius_m
        if lat is not None and lon is not None:
            return haversine_meters(lat, lon, ilat, ilon) <= radius_m
        return True

    scoped_signs = [s for s in signs if _in_scope(s)]
    scoped_incidents = [i for i in incidents if _in_scope(i)]

    pedestrian_crossings = [
        s for s in scoped_signs
        if s.get("es_sign_code") in ("ES:S-13", "ES:P-20") or s.get("osm_highway_tag") == "crossing"
    ]
    school_zones = [
        s for s in scoped_signs
        if "escolar" in str(s.get("road_way_ref") or "").lower()
        or s.get("es_sign_code") == "ES:P-21"
    ]
    roadworks = [
        i for i in scoped_incidents if i.get("incident_type") == "ROADWORK"
    ] + [
        s for s in scoped_signs if s.get("es_sign_code") == "ES:P-18"
    ]

    lanes_vals = [int(e["lanes"]) for e in selected_edges if e.get("lanes") is not None]
    limits_vals = [int(e["maxspeed_kmh"]) for e in selected_edges if e.get("maxspeed_kmh") is not None]
    slopes_vals = [float(e["slope_pct"]) for e in selected_edges if e.get("slope_pct") is not None]
    curvatures = [float(e["curvature"]) for e in selected_edges if e.get("curvature") is not None]

    unknown_limit_edges = sum(1 for e in selected_edges if e.get("maxspeed_kmh") is None)
    unknown_limit_signs = sum(1 for s in scoped_signs if s.get("speed_limit_kind") == "UNKNOWN")
    oneway_edges = sum(1 for e in selected_edges if e.get("oneway"))

    latest_update = max(
        [str(s.get("updated_at") or "") for s in scoped_signs]
        + [str(i.get("updated_at") or "") for i in scoped_incidents]
        + [""],
    )

    predict_res = analyze_corridor_predictions(
        edges=selected_edges,
        signs=scoped_signs,
        incidents=scoped_incidents,
    )

    segments_summary = [
        {
            "edge_id": e.get("id"),
            "name": e.get("name"),
            "road_ref": e.get("road_ref"),
            "highway": e.get("highway"),
            "oneway": bool(e.get("oneway", False)),
            "lanes": e.get("lanes"),
            "maxspeed_kmh": e.get("maxspeed_kmh"),
            "speed_limit_kind": e.get("speed_limit_kind", "UNKNOWN"),
            "curvature_radius_m": e.get("curvature"),
            "slope_pct": e.get("slope_pct"),
            "zbe_zone": e.get("zbe_zone"),
            "tunnel": bool(e.get("tunnel", False)),
            "bridge": bool(e.get("bridge", False)),
        }
        for e in selected_edges
    ]

    return {
        "corridor_summary": {
            "segments_count": len(selected_edges),
            "oneway_segments": oneway_edges,
            "bidirectional_segments": len(selected_edges) - oneway_edges,
            "lanes_min": min(lanes_vals) if lanes_vals else None,
            "lanes_max": max(lanes_vals) if lanes_vals else None,
            "speed_limits_kmh_range": [min(limits_vals), max(limits_vals)] if limits_vals else None,
            "segments_without_verified_limit": unknown_limit_edges,
            "signs_without_verified_limit": unknown_limit_signs,
            "min_curvature_radius_m": min(curvatures) if curvatures else None,
            "max_abs_slope_pct": max((abs(v) for v in slopes_vals), default=None),
            "pedestrian_crossings_count": len(pedestrian_crossings),
            "school_zones_count": len(school_zones),
            "roadworks_count": len(roadworks),
            "zbe_zones": sorted({str(e["zbe_zone"]) for e in selected_edges if e.get("zbe_zone")}),
        },
        "data_freshness": {
            "last_updated_at": latest_update or None,
            "verified_limits_ratio": round(
                (len(selected_edges) - unknown_limit_edges) / len(selected_edges), 3
            )
            if selected_edges
            else None,
            "status": "UPDATED" if latest_update else "NO_RECENT_UPDATES",
        },
        "segments": segments_summary,
        "pedestrian_crossings": pedestrian_crossings,
        "school_zones": school_zones,
        "roadworks": roadworks,
        "predictive_highlights": predict_res["predictions"],
    }
