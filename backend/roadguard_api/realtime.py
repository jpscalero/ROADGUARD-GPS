"""Broker Pub/Sub en memoria thread-safe y formateador SSE para eventos en tiempo real."""

from __future__ import annotations

import json
import queue
import threading
import time
from collections import deque
from dataclasses import dataclass
from typing import Any

from .trust_engine import utc_now_iso


def parse_bbox(raw_bbox: str) -> tuple[float, float, float, float]:
    """Parsea `minLon,minLat,maxLon,maxLat` validando orden y rango WGS84."""
    parts = [p.strip() for p in (raw_bbox or "").split(",")]
    if len(parts) != 4:
        raise ValueError("bbox debe tener formato 'minLon,minLat,maxLon,maxLat'.")
    min_lon, min_lat, max_lon, max_lat = (float(x) for x in parts)
    if not (-180.0 <= min_lon <= max_lon <= 180.0 and -90.0 <= min_lat <= max_lat <= 90.0):
        raise ValueError("Coordenadas bbox fuera de rango WGS84.")
    return min_lon, min_lat, max_lon, max_lat


def point_in_bbox(lat: float | None, lon: float | None, bbox: tuple[float, float, float, float] | None) -> bool:
    if bbox is None or lat is None or lon is None:
        return True
    min_lon, min_lat, max_lon, max_lat = bbox
    return min_lon <= float(lon) <= max_lon and min_lat <= float(lat) <= max_lat


def format_sse_event(event_id: int | str, event_type: str, data: dict[str, Any]) -> str:
    """Formatea un frame Server-Sent Events conforme a RFC/HTML Living Standard."""
    payload = json.dumps(data, ensure_ascii=False)
    return f"id: {event_id}\nevent: {event_type}\ndata: {payload}\n\n"


@dataclass(slots=True)
class RealtimeEvent:
    """Evento almacenado en buffer temporal con caducidad."""

    event_id: int
    event_type: str
    lat: float | None
    lon: float | None
    payload: dict[str, Any]
    created_at_ts: float
    expires_at_ts: float


class RealtimeBroker:
    """Broker thread-safe Pub/Sub con filtrado geográfico y caducidad automática."""

    def __init__(self, *, max_history: int = 500) -> None:
        self._lock = threading.RLock()
        self._seq = 0
        self._history: deque[RealtimeEvent] = deque(maxlen=max_history)
        self._subscribers: dict[int, tuple[tuple[float, float, float, float] | None, queue.Queue[RealtimeEvent]]] = {}
        self._sub_seq = 0

    def publish(
        self,
        event_type: str,
        payload: dict[str, Any],
        *,
        lat: float | None = None,
        lon: float | None = None,
        ttl_seconds: float = 1800.0,
    ) -> RealtimeEvent:
        now = time.time()
        with self._lock:
            self._prune_expired_locked(now)
            self._seq += 1
            enriched = dict(payload)
            enriched.setdefault("published_at", utc_now_iso())
            ev = RealtimeEvent(
                event_id=self._seq,
                event_type=event_type,
                lat=lat,
                lon=lon,
                payload=enriched,
                created_at_ts=now,
                expires_at_ts=now + max(1.0, ttl_seconds),
            )
            self._history.append(ev)
            for bbox, q in self._subscribers.values():
                if point_in_bbox(ev.lat, ev.lon, bbox):
                    try:
                        q.put_nowait(ev)
                    except queue.Full:
                        pass
            return ev

    def _prune_expired_locked(self, now_ts: float | None = None) -> int:
        now = time.time() if now_ts is None else now_ts
        before = len(self._history)
        self._history = deque(
            (ev for ev in self._history if ev.expires_at_ts > now),
            maxlen=self._history.maxlen,
        )
        return before - len(self._history)

    def prune_expired(self) -> int:
        with self._lock:
            return self._prune_expired_locked()

    def query_recent(
        self,
        *,
        bbox: tuple[float, float, float, float] | None = None,
        since_id: int | None = None,
    ) -> list[RealtimeEvent]:
        now = time.time()
        with self._lock:
            self._prune_expired_locked(now)
            out: list[RealtimeEvent] = []
            for ev in self._history:
                if since_id is not None and ev.event_id <= since_id:
                    continue
                if point_in_bbox(ev.lat, ev.lon, bbox):
                    out.append(ev)
            return out

    def subscribe(
        self,
        *,
        bbox: tuple[float, float, float, float] | None = None,
        max_queue: int = 100,
    ) -> tuple[int, queue.Queue[RealtimeEvent]]:
        with self._lock:
            self._sub_seq += 1
            sub_id = self._sub_seq
            q: queue.Queue[RealtimeEvent] = queue.Queue(maxsize=max_queue)
            self._subscribers[sub_id] = (bbox, q)
            return sub_id, q

    def unsubscribe(self, sub_id: int) -> None:
        with self._lock:
            self._subscribers.pop(sub_id, None)
