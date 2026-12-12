"""Motor de enrutamiento real A* / Dijkstra sobre grafo viario y adaptador Valhalla.

Soporta restricciones de vehículo (altura, anchura, masa, distintivo ZBE),
exclusión de peajes/autopistas/ferris, maniobras paso a paso, guía de carriles,
desglose urbano/autopista y estimaciones energéticas etiquetadas `is_estimated=True`.
"""

from __future__ import annotations

import heapq
import json
import math
import os
import urllib.error
import urllib.request
import uuid
from dataclasses import dataclass, field
from typing import Any

from .predict_engine import analyze_corridor_predictions
from .spatial import angular_diff_degrees, haversine_meters, initial_bearing_degrees, point_to_segment_distance_meters

ZBE_BADGE_RANK: dict[str, int] = {
    "NONE": 0,
    "B": 1,
    "C": 2,
    "ECO": 3,
    "0": 4,
}


@dataclass(slots=True)
class VehicleConstraints:
    """Restricciones físicas y ambientales del vehículo para el enrutamiento."""

    vehicle_type: str = "CAR"
    height_m: float | None = None
    width_m: float | None = None
    weight_t: float | None = None
    zbe_badge: str = "NONE"
    avoid_restricted_zbe: bool = True

    @classmethod
    def from_payload(cls, raw: dict[str, Any] | None) -> "VehicleConstraints":
        data = raw or {}
        height_m = data.get("height_m")
        if height_m is None and data.get("height_cm") is not None:
            height_m = float(data["height_cm"]) / 100.0

        width_m = data.get("width_m")
        if width_m is None and data.get("width_cm") is not None:
            width_m = float(data["width_cm"]) / 100.0

        weight_t = data.get("weight_t")
        if weight_t is None and data.get("weight_kg") is not None:
            weight_t = float(data["weight_kg"]) / 1000.0

        badge = str(data.get("zbe_badge") or data.get("dgt_env_label") or "NONE").upper()
        if badge not in ZBE_BADGE_RANK:
            badge = "NONE"

        return cls(
            vehicle_type=str(data.get("vehicle_type") or "CAR").upper(),
            height_m=float(height_m) if height_m is not None else None,
            width_m=float(width_m) if width_m is not None else None,
            weight_t=float(weight_t) if weight_t is not None else None,
            zbe_badge=badge,
            avoid_restricted_zbe=bool(data.get("avoid_restricted_zbe", True)),
        )

    @property
    def is_heavy(self) -> bool:
        return (
            self.vehicle_type in ("TRUCK", "CAMPER")
            or (self.height_m is not None and self.height_m > 2.5)
            or (self.weight_t is not None and self.weight_t > 3.5)
        )


def _assumed_speed_kmh(edge: dict[str, Any], vehicle: VehicleConstraints) -> float:
    """Velocidad de tránsito de arista respetando límite físico o velocidad típica del grafo sin inventar señal."""
    if edge.get("maxspeed_kmh") is not None:
        base = float(edge["maxspeed_kmh"])
    else:
        hw = str(edge.get("highway") or "").lower()
        defaults = {
            "motorway": 105.0,
            "motorway_link": 60.0,
            "trunk": 90.0,
            "primary": 75.0,
            "secondary": 60.0,
            "tertiary": 45.0,
            "residential": 30.0,
            "living_street": 20.0,
            "ferry": 18.0,
        }
        base = defaults.get(hw, 45.0)
    if vehicle.is_heavy:
        base = min(base, 85.0)
    if edge.get("is_roundabout"):
        base = min(base, 30.0)
    return max(10.0, base)


def _classify_road_bucket(edge: dict[str, Any]) -> str:
    hw = str(edge.get("highway") or "").lower()
    if hw in ("motorway", "motorway_link", "trunk"):
        return "motorway"
    if edge.get("is_urban") or hw in ("residential", "living_street", "tertiary", "unclassified"):
        return "urban"
    return "interurban"


class RoadGraphRouter:
    """Enrutador A* / Dijkstra sobre grafo viario dirigido/bidireccional."""

    def __init__(self, nodes: list[dict[str, Any]] | None = None, edges: list[dict[str, Any]] | None = None) -> None:
        self.nodes: dict[str, dict[str, Any]] = {}
        self.adj: dict[str, list[dict[str, Any]]] = {}
        self.edges: list[dict[str, Any]] = []
        if nodes or edges:
            self.load_graph(nodes or [], edges or [])

    def load_graph(self, nodes: list[dict[str, Any]], edges: list[dict[str, Any]]) -> None:
        self.nodes = {str(n["id"]): dict(n) for n in nodes}
        self.adj = {nid: [] for nid in self.nodes}
        self.edges = []

        for raw_e in edges:
            u = str(raw_e["from_node"])
            v = str(raw_e["to_node"])
            if u not in self.nodes or v not in self.nodes:
                continue
            nu, nv = self.nodes[u], self.nodes[v]
            length_m = float(raw_e.get("length_m") or haversine_meters(nu["lat"], nu["lon"], nv["lat"], nv["lon"]))
            fwd = dict(raw_e)
            fwd["length_m"] = length_m
            fwd["bearing_deg"] = round(initial_bearing_degrees(nu["lat"], nu["lon"], nv["lat"], nv["lon"]), 1)
            self.adj[u].append(fwd)
            self.edges.append(fwd)

            if not raw_e.get("oneway", False):
                rev = dict(raw_e)
                rev["id"] = f"{raw_e['id']}#rev"
                rev["from_node"] = v
                rev["to_node"] = u
                rev["length_m"] = length_m
                rev["bearing_deg"] = round(initial_bearing_degrees(nv["lat"], nv["lon"], nu["lat"], nu["lon"]), 1)
                if rev.get("slope_pct") is not None:
                    rev["slope_pct"] = -float(rev["slope_pct"])
                self.adj[v].append(rev)

    def nearest_node(self, lat: float, lon: float) -> tuple[str | None, float]:
        best_id: str | None = None
        best_d = float("inf")
        for nid, node in self.nodes.items():
            d = haversine_meters(lat, lon, float(node["lat"]), float(node["lon"]))
            if d < best_d:
                best_d = d
                best_id = nid
        return best_id, best_d

    def _edge_allowed(
        self,
        edge: dict[str, Any],
        vehicle: VehicleConstraints,
        *,
        avoid_tolls: bool,
        avoid_motorways: bool,
        avoid_ferries: bool,
    ) -> tuple[bool, str | None]:
        hw = str(edge.get("highway") or "").lower()
        if avoid_tolls and edge.get("toll"):
            return False, "TOLL"
        if avoid_motorways and hw in ("motorway", "motorway_link"):
            return False, "MOTORWAY"
        if avoid_ferries and (edge.get("ferry") or hw == "ferry"):
            return False, "FERRY"

        if vehicle.height_m is not None and edge.get("maxheight_m") is not None:
            if vehicle.height_m > float(edge["maxheight_m"]):
                return False, "MAXHEIGHT"
        if vehicle.width_m is not None and edge.get("maxwidth_m") is not None:
            if vehicle.width_m > float(edge["maxwidth_m"]):
                return False, "MAXWIDTH"
        if vehicle.weight_t is not None and edge.get("maxweight_t") is not None:
            if vehicle.weight_t > float(edge["maxweight_t"]):
                return False, "MAXWEIGHT"

        req_badge = str(edge.get("zbe_min_badge") or "").upper()
        if req_badge in ZBE_BADGE_RANK and vehicle.avoid_restricted_zbe:
            if ZBE_BADGE_RANK.get(vehicle.zbe_badge, 0) < ZBE_BADGE_RANK[req_badge]:
                return False, "ZBE"
        elif edge.get("zbe_zone") and vehicle.zbe_badge == "NONE" and vehicle.avoid_restricted_zbe:
            return False, "ZBE"

        return True, None

    def _edge_cost(
        self,
        edge: dict[str, Any],
        mode: str,
        vehicle: VehicleConstraints,
        *,
        blocked_incidents: list[dict[str, Any]] | None = None,
    ) -> tuple[float, float, float]:
        """Devuelve `(weight_cost, duration_s, energy_score)`."""
        length_m = float(edge["length_m"])
        speed_kmh = _assumed_speed_kmh(edge, vehicle)
        duration_s = length_m / (speed_kmh / 3.6)

        # Penalización moderada por incidencia en arista (no bloquea salvo corte total)
        inc_penalty_s = 0.0
        if blocked_incidents:
            u = self.nodes[edge["from_node"]]
            v = self.nodes[edge["to_node"]]
            for inc in blocked_incidents:
                d_seg = point_to_segment_distance_meters(
                    float(inc["lat"]), float(inc["lon"]),
                    float(u["lat"]), float(u["lon"]),
                    float(v["lat"]), float(v["lon"]),
                )
                if d_seg <= 120.0:
                    if inc.get("incident_type") == "ROAD_CLOSURE":
                        inc_penalty_s += 86_400.0
                    else:
                        inc_penalty_s += 120.0

        # Factor energético orientativo (subidas, exceso de velocidad, congestión)
        slope = float(edge.get("slope_pct") or 0.0)
        slope_factor = 1.0 + max(-0.20, min(0.60, slope * 0.05))
        aero_factor = 1.0 + max(0.0, (speed_kmh - 80.0) * 0.006)
        energy_cost = (length_m / 1000.0) * slope_factor * aero_factor

        mode_u = mode.upper()
        if mode_u == "SHORTEST":
            cost = length_m + inc_penalty_s * 10.0
        elif mode_u == "EFFICIENT":
            # Prioriza menor consumo energético + fluidez sin autopistas de alta velocidad ni pendientes fuertes
            cost = energy_cost * 1000.0 + duration_s * 0.35 + inc_penalty_s * 10.0
        else:  # FASTEST o NO_TOLLS
            cost = duration_s + inc_penalty_s

        return cost, duration_s, energy_cost

    def find_route(
        self,
        origin_lat: float,
        origin_lon: float,
        dest_lat: float,
        dest_lon: float,
        *,
        mode: str = "FASTEST",
        vehicle: VehicleConstraints | None = None,
        avoid_tolls: bool = False,
        avoid_motorways: bool = False,
        avoid_ferries: bool = False,
        incidents: list[dict[str, Any]] | None = None,
        signs: list[dict[str, Any]] | None = None,
        enforcement_points: list[dict[str, Any]] | None = None,
    ) -> dict[str, Any] | None:
        """Ejecuta búsqueda A* entre origen y destino sobre el grafo cargado."""
        if not self.nodes:
            return None

        veh = vehicle or VehicleConstraints()
        start_id, start_snap_m = self.nearest_node(origin_lat, origin_lon)
        goal_id, goal_snap_m = self.nearest_node(dest_lat, dest_lon)
        if start_id is None or goal_id is None:
            return None

        # Modo NO_TOLLS equivale a FASTEST forzando avoid_tolls=True
        eff_avoid_tolls = avoid_tolls or (mode.upper() == "NO_TOLLS")

        goal_node = self.nodes[goal_id]
        goal_lat, goal_lon = float(goal_node["lat"]), float(goal_node["lon"])

        def heuristic(nid: str) -> float:
            nd = self.nodes[nid]
            d = haversine_meters(float(nd["lat"]), float(nd["lon"]), goal_lat, goal_lon)
            if mode.upper() == "SHORTEST":
                return d
            if mode.upper() == "EFFICIENT":
                return (d / 1000.0) * 600.0
            return d / (120.0 / 3.6)

        open_heap: list[tuple[float, float, str]] = [(heuristic(start_id), 0.0, start_id)]
        g_score: dict[str, float] = {start_id: 0.0}
        came_from: dict[str, tuple[str, dict[str, Any]]] = {}

        while open_heap:
            _, cur_g, cur = heapq.heappop(open_heap)
            if cur == goal_id:
                break
            if cur_g > g_score.get(cur, float("inf")):
                continue

            for edge in self.adj.get(cur, []):
                ok, _ = self._edge_allowed(
                    edge,
                    veh,
                    avoid_tolls=eff_avoid_tolls,
                    avoid_motorways=avoid_motorways,
                    avoid_ferries=avoid_ferries,
                )
                if not ok:
                    continue

                step_cost, _, _ = self._edge_cost(edge, mode, veh, blocked_incidents=incidents)
                nxt = edge["to_node"]
                tentative_g = cur_g + step_cost
                if tentative_g < g_score.get(nxt, float("inf")):
                    g_score[nxt] = tentative_g
                    came_from[nxt] = (cur, edge)
                    heapq.heappush(open_heap, (tentative_g + heuristic(nxt), tentative_g, nxt))

        if goal_id != start_id and goal_id not in came_from:
            return None

        # Reconstrucción de aristas
        path_edges: list[dict[str, Any]] = []
        cursor = goal_id
        while cursor in came_from:
            prev_node, edge = came_from[cursor]
            path_edges.append(edge)
            cursor = prev_node
        path_edges.reverse()

        polyline: list[list[float]] = []
        if path_edges:
            first_n = self.nodes[path_edges[0]["from_node"]]
            polyline.append([float(first_n["lat"]), float(first_n["lon"])])
            for ed in path_edges:
                to_n = self.nodes[ed["to_node"]]
                polyline.append([float(to_n["lat"]), float(to_n["lon"])])
        else:
            n0 = self.nodes[start_id]
            polyline.append([float(n0["lat"]), float(n0["lon"])])

        total_dist_m = int(round(sum(float(e["length_m"]) for e in path_edges) + start_snap_m + goal_snap_m))
        total_dur_s = 0.0
        total_energy = 0.0
        toll_estimated = False
        urban_m = 0
        motorway_m = 0
        interurban_m = 0
        missing_attr_edges = 0
        zbe_zones_seen: set[str] = set()

        for ed in path_edges:
            _, dur_s, en = self._edge_cost(ed, mode, veh, blocked_incidents=incidents)
            total_dur_s += dur_s
            total_energy += en
            if ed.get("toll"):
                toll_estimated = True
            if ed.get("zbe_zone"):
                zbe_zones_seen.add(str(ed["zbe_zone"]))
            if ed.get("maxheight_m") is None or ed.get("maxweight_t") is None:
                missing_attr_edges += 1
            bucket = _classify_road_bucket(ed)
            seg_len = int(round(float(ed["length_m"])))
            if bucket == "urban":
                urban_m += seg_len
            elif bucket == "motorway":
                motorway_m += seg_len
            else:
                interurban_m += seg_len

        maneuvers = self._build_maneuvers(path_edges, veh)
        warnings: list[str] = []
        if veh.is_heavy and missing_attr_edges > 0:
            warnings.append(
                f"Sin atributo de gálibo/masa verificado en cartografía abierta en {missing_attr_edges} tramos; verifica señales físicas."
            )
        if start_snap_m > 250.0 or goal_snap_m > 250.0:
            warnings.append("Origen o destino enlazados al grafo vial de referencia más próximo.")
        if zbe_zones_seen:
            warnings.append(
                f"Corredor atraviesa zona ZBE ({', '.join(sorted(zbe_zones_seen))}); comprueba ordenanza vigente para distintivo '{veh.zbe_badge}'."
            )

        # Conteo de señales, incidencias y radares a lo largo de las aristas
        corridor_signs = self._filter_near_polyline(signs or [], polyline, max_dist_m=60.0)
        corridor_incs = self._filter_near_polyline(incidents or [], polyline, max_dist_m=120.0)
        corridor_enfs = self._filter_near_polyline(enforcement_points or [], polyline, max_dist_m=60.0)

        unknown_signs = sum(1 for s in corridor_signs if s.get("speed_limit_kind") == "UNKNOWN")
        if unknown_signs > 0:
            warnings.append(f"{unknown_signs} señales/tramos sin límite verificado (UNKNOWN) en corredor.")

        map_quality = (
            "PARTIAL_OSM_WITH_GAPS"
            if (missing_attr_edges > 0 or unknown_signs > 0)
            else "VERIFIED_REFERENCE_CORRIDOR"
        )

        # Estimación energética claramente marcada como estimación
        liters_per_100 = 8.5 if veh.vehicle_type in ("TRUCK", "CAMPER") else (4.2 if veh.vehicle_type == "MOTORCYCLE" else 6.1)
        est_liters = round(total_energy * (liters_per_100 / 100.0), 2)
        est_co2_kg = round(est_liters * 2.35, 2)

        return {
            "route_id": str(uuid.uuid5(uuid.NAMESPACE_DNS, f"{mode}-{origin_lat}-{origin_lon}-{dest_lat}-{dest_lon}")),
            "profile_mode": mode.upper(),
            "distance_m": max(100, total_dist_m),
            "duration_s": max(10, int(round(total_dur_s))),
            "toll_estimated": toll_estimated,
            "polyline": polyline,
            "maneuvers": maneuvers,
            "road_type_breakdown": {
                "urban_m": urban_m,
                "motorway_m": motorway_m,
                "interurban_m": interurban_m,
            },
            "energy_estimate": {
                "estimated_fuel_liters": est_liters,
                "estimated_co2_kg": est_co2_kg,
                "is_estimated": True,
                "note_es": "Estimación orientativa según distancia, pendiente estimada y perfil genérico de vehículo.",
            },
            "incidents_on_route": len(corridor_incs),
            "signs_on_route": len(corridor_signs),
            "enforcement_summary": {
                "radars": sum(1 for e in corridor_enfs if e.get("device_category") == "RADAR"),
                "cameras": sum(1 for e in corridor_enfs if e.get("device_category") == "CAMERA"),
                "controls": sum(1 for e in corridor_enfs if e.get("device_category") == "CONTROL"),
            },
            "map_quality": map_quality,
            "is_estimated": True,
            "missing_restriction_warnings": warnings,
        }

    def _build_maneuvers(self, path_edges: list[dict[str, Any]], vehicle: VehicleConstraints) -> list[dict[str, Any]]:
        if not path_edges:
            return []

        maneuvers: list[dict[str, Any]] = []
        prev_bearing: float | None = None
        for idx, edge in enumerate(path_edges):
            u = self.nodes[edge["from_node"]]
            bearing = float(edge["bearing_deg"])
            lanes_cnt = int(edge.get("lanes") or 1)
            road_name = str(edge.get("name") or edge.get("road_ref") or "vía sin nombre")
            hw = str(edge.get("highway") or "")

            if idx == 0:
                m_type = "DEPART"
                instr = f"Inicia el recorrido por {road_name}."
                rec_lanes = list(range(1, lanes_cnt + 1))
            elif edge.get("is_roundabout"):
                m_type = "ROUNDABOUT"
                instr = f"Entra en la glorieta hacia {road_name}."
                rec_lanes = [lanes_cnt] if lanes_cnt > 1 else [1]
            elif hw == "motorway_link":
                m_type = "MERGE"
                instr = f"Toma el carril de incorporación / enlace hacia {road_name}."
                rec_lanes = [lanes_cnt]
            elif edge.get("tunnel"):
                m_type = "TUNNEL"
                instr = f"Accede al túnel por {road_name}."
                rec_lanes = list(range(1, lanes_cnt + 1))
            elif prev_bearing is not None and angular_diff_degrees(prev_bearing, bearing) >= 35.0:
                delta = (bearing - prev_bearing + 360.0) % 360.0
                if delta < 180.0:
                    m_type = "TURN_RIGHT"
                    instr = f"Gira a la derecha hacia {road_name}."
                    rec_lanes = [lanes_cnt]
                else:
                    m_type = "TURN_LEFT"
                    instr = f"Gira a la izquierda hacia {road_name}."
                    rec_lanes = [1]
            else:
                m_type = "CONTINUE"
                instr = f"Continúa por {road_name}."
                rec_lanes = list(range(1, lanes_cnt + 1))

            maneuvers.append(
                {
                    "step_index": idx,
                    "maneuver_type": m_type,
                    "instruction_es": instr,
                    "road_name": road_name,
                    "road_ref": edge.get("road_ref"),
                    "road_class": _classify_road_bucket(edge).upper(),
                    "distance_m": int(round(float(edge["length_m"]))),
                    "duration_s": max(1, int(round(float(edge["length_m"]) / (_assumed_speed_kmh(edge, vehicle) / 3.6)))),
                    "lanes_count": lanes_cnt,
                    "recommended_lanes": rec_lanes,
                    "is_roundabout": bool(edge.get("is_roundabout", False)),
                    "lat": float(u["lat"]),
                    "lon": float(u["lon"]),
                }
            )
            prev_bearing = bearing

        last_n = self.nodes[path_edges[-1]["to_node"]]
        maneuvers.append(
            {
                "step_index": len(path_edges),
                "maneuver_type": "ARRIVE",
                "instruction_es": "Has llegado a tu destino.",
                "road_name": str(path_edges[-1].get("name") or "Destino"),
                "road_ref": path_edges[-1].get("road_ref"),
                "road_class": _classify_road_bucket(path_edges[-1]).upper(),
                "distance_m": 0,
                "duration_s": 0,
                "lanes_count": 1,
                "recommended_lanes": [1],
                "is_roundabout": False,
                "lat": float(last_n["lat"]),
                "lon": float(last_n["lon"]),
            }
        )
        return maneuvers

    @staticmethod
    def _filter_near_polyline(items: list[dict[str, Any]], polyline: list[list[float]], *, max_dist_m: float) -> list[dict[str, Any]]:
        if len(polyline) < 2:
            return []
        matched: list[dict[str, Any]] = []
        for item in items:
            ilat, ilon = float(item["lat"]), float(item["lon"])
            for i in range(len(polyline) - 1):
                d = point_to_segment_distance_meters(
                    ilat, ilon,
                    polyline[i][0], polyline[i][1],
                    polyline[i + 1][0], polyline[i + 1][1],
                )
                if d <= max_dist_m:
                    matched.append(item)
                    break
        return matched


class ValhallaAdapter:
    """Adaptador HTTP opcional hacia servidor Valhalla externo (`ROADGUARD_VALHALLA_URL`)."""

    def __init__(self, base_url: str | None = None, timeout_s: float = 4.0) -> None:
        self.base_url = (base_url or os.environ.get("ROADGUARD_VALHALLA_URL") or "").rstrip("/")
        self.timeout_s = timeout_s

    @property
    def is_configured(self) -> bool:
        return bool(self.base_url)

    def build_valhalla_request(
        self,
        origin: dict[str, float],
        destination: dict[str, float],
        *,
        vehicle: VehicleConstraints,
        avoid_tolls: bool = False,
        avoid_highways: bool = False,
        avoid_ferries: bool = False,
    ) -> dict[str, Any]:
        costing = "truck" if vehicle.is_heavy else ("motorcycle" if vehicle.vehicle_type == "MOTORCYCLE" else "auto")
        costing_opts: dict[str, Any] = {
            "use_tolls": 0.0 if avoid_tolls else 1.0,
            "use_highways": 0.0 if avoid_highways else 1.0,
            "use_ferry": 0.0 if avoid_ferries else 1.0,
        }
        if costing == "truck":
            if vehicle.height_m is not None:
                costing_opts["height"] = vehicle.height_m
            if vehicle.width_m is not None:
                costing_opts["width"] = vehicle.width_m
            if vehicle.weight_t is not None:
                costing_opts["weight"] = vehicle.weight_t

        return {
            "locations": [
                {"lat": origin["lat"], "lon": origin["lon"]},
                {"lat": destination["lat"], "lon": destination["lon"]},
            ],
            "costing": costing,
            "costing_options": {costing: costing_opts},
            "directions_options": {"units": "kilometers", "language": "es-ES"},
        }

    def route(
        self,
        origin: dict[str, float],
        destination: dict[str, float],
        *,
        vehicle: VehicleConstraints,
        avoid_tolls: bool = False,
        avoid_highways: bool = False,
        avoid_ferries: bool = False,
    ) -> dict[str, Any]:
        if not self.is_configured:
            raise RuntimeError("ROADGUARD_VALHALLA_URL no configurado.")
        payload = self.build_valhalla_request(
            origin,
            destination,
            vehicle=vehicle,
            avoid_tolls=avoid_tolls,
            avoid_highways=avoid_highways,
            avoid_ferries=avoid_ferries,
        )
        req = urllib.request.Request(
            f"{self.base_url}/route",
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=self.timeout_s) as resp:
            return json.loads(resp.read().decode("utf-8"))
