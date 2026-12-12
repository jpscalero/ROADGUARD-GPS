"""Fusión multi-sensor ROAD AI diferenciando las 5 fuentes de veracidad.

Distingue explícitamente:
- `VISUAL_AI` (detección estable por cámara en dispositivo)
- `OPEN_MAP` / `OFFICIAL` (cartografía base y feeds oficiales)
- `COMMUNITY` (reportes comunitarios)
- `INFERRED` (estimación contextual/regla genérica)
- `UNVERIFIED` (candidatos inestables o bajo umbral)
"""

from __future__ import annotations

from typing import Any

VISUAL_MIN_FRAMES = 3
VISUAL_MIN_MODEL_CONFIDENCE = 0.65


def fuse_multisensor_observation(payload: dict[str, Any]) -> dict[str, Any]:
    """Evalúa y fusiona lecturas de cámara ROAD AI frente a mapa/oficial, comunidad e inferencia."""
    visual_obs = payload.get("visual_ai")
    map_obs = payload.get("map_or_official")
    community_obs = payload.get("community") or []
    inferred_obs = payload.get("inferred")

    classified_layers: dict[str, Any] = {
        "VISUAL_AI": None,
        "OPEN_MAP_OR_OFFICIAL": None,
        "COMMUNITY": [],
        "INFERRED": None,
        "UNVERIFIED": [],
    }

    # 1. Clasificación de observación visual ROAD AI
    if visual_obs:
        frames = int(visual_obs.get("frame_count") or 1)
        m_conf = float(visual_obs.get("model_confidence") or 0.0)
        sign_code = str(visual_obs.get("es_sign_code") or "UNKNOWN")
        speed_val = visual_obs.get("maxspeed_kmh")
        if frames >= VISUAL_MIN_FRAMES and m_conf >= VISUAL_MIN_MODEL_CONFIDENCE:
            classified_layers["VISUAL_AI"] = {
                "source_bucket": "VISUAL_AI",
                "es_sign_code": sign_code,
                "maxspeed_kmh": int(speed_val) if speed_val is not None else None,
                "frame_count": frames,
                "model_confidence": round(m_conf, 3),
                "processed_locally_only": True,
            }
        else:
            classified_layers["UNVERIFIED"].append(
                {
                    "source_bucket": "UNVERIFIED",
                    "origin_hint": "VISUAL_AI_LOW_STABILITY",
                    "es_sign_code": sign_code,
                    "maxspeed_kmh": int(speed_val) if speed_val is not None else None,
                    "frame_count": frames,
                    "model_confidence": round(m_conf, 3),
                    "reason": "Menos de 3 fotogramas coherentes o confianza < 0.65.",
                }
            )

    # 2. Clasificación de mapa / oficial
    if map_obs:
        src_cat = str(map_obs.get("source_category") or "OPEN_MAP").upper()
        if src_cat not in ("OFFICIAL", "OPEN_MAP"):
            src_cat = "OPEN_MAP"
        classified_layers["OPEN_MAP_OR_OFFICIAL"] = {
            "source_bucket": src_cat,
            "es_sign_code": map_obs.get("es_sign_code"),
            "maxspeed_kmh": int(map_obs["maxspeed_kmh"]) if map_obs.get("maxspeed_kmh") is not None else None,
            "confidence_score": float(map_obs.get("confidence_score") or 0.85),
        }

    # 3. Reportes comunitarios (verificados vs no verificados)
    for c in community_obs:
        conf = float(c.get("confidence_score") or 0.5)
        entry = {
            "source_bucket": "COMMUNITY" if conf >= 0.55 else "UNVERIFIED",
            "id": c.get("id"),
            "es_sign_code": c.get("es_sign_code"),
            "maxspeed_kmh": int(c["maxspeed_kmh"]) if c.get("maxspeed_kmh") is not None else None,
            "confidence_score": round(conf, 3),
        }
        if conf >= 0.55:
            classified_layers["COMMUNITY"].append(entry)
        else:
            classified_layers["UNVERIFIED"].append(entry)

    # 4. Capa inferida
    if inferred_obs:
        classified_layers["INFERRED"] = {
            "source_bucket": "INFERRED",
            "maxspeed_kmh": int(inferred_obs["maxspeed_kmh"]) if inferred_obs.get("maxspeed_kmh") is not None else None,
            "basis": inferred_obs.get("basis") or "CONTEXTUAL_INFERENCE",
        }

    # 5. Resolución transparente de conflictos sin ocultar discrepancias ni inventar límites
    vis_spd = classified_layers["VISUAL_AI"]["maxspeed_kmh"] if classified_layers["VISUAL_AI"] else None
    map_spd = classified_layers["OPEN_MAP_OR_OFFICIAL"]["maxspeed_kmh"] if classified_layers["OPEN_MAP_OR_OFFICIAL"] else None
    vis_code = classified_layers["VISUAL_AI"]["es_sign_code"] if classified_layers["VISUAL_AI"] else None

    conflict_detected = False
    decision_source = "NONE"
    recommended_limit_kmh: int | None = None
    advisory_es = "Sin límite verificado disponible. Verifica la señal física."

    if classified_layers["VISUAL_AI"] and classified_layers["OPEN_MAP_OR_OFFICIAL"]:
        if vis_spd is not None and map_spd is not None and vis_spd != map_spd:
            conflict_detected = True
            # En discrepancia, prevalece la advertencia más restrictiva si es señal temporal/obra o se muestra dualidad
            is_temp_work = vis_code == "ES:P-18" or bool(visual_obs and visual_obs.get("is_temporary"))
            if is_temp_work or vis_spd < map_spd:
                recommended_limit_kmh = vis_spd
                decision_source = "VISUAL_AI"
                advisory_es = (
                    f"Discrepancia detectada: señal visual temporal ({vis_spd} km/h) distinta del mapa ({map_spd} km/h). "
                    "Atiende prioritariamente a la señal física vigente."
                )
            else:
                recommended_limit_kmh = map_spd
                decision_source = classified_layers["OPEN_MAP_OR_OFFICIAL"]["source_bucket"]
                advisory_es = (
                    f"Discrepancia entre mapa ({map_spd} km/h) y lectura visual ({vis_spd} km/h). "
                    "Verifica la señal física en la vía."
                )
        else:
            recommended_limit_kmh = map_spd if map_spd is not None else vis_spd
            decision_source = classified_layers["OPEN_MAP_OR_OFFICIAL"]["source_bucket"] if map_spd is not None else "VISUAL_AI"
            advisory_es = (
                f"Coincidencia verificada: límite {recommended_limit_kmh} km/h."
                if recommended_limit_kmh is not None
                else "Señal registrada sin cambio numérico de velocidad."
            )
    elif classified_layers["OPEN_MAP_OR_OFFICIAL"] and map_spd is not None:
        recommended_limit_kmh = map_spd
        decision_source = classified_layers["OPEN_MAP_OR_OFFICIAL"]["source_bucket"]
        advisory_es = f"Límite de referencia según {decision_source}: {map_spd} km/h."
    elif classified_layers["VISUAL_AI"] and vis_spd is not None:
        recommended_limit_kmh = vis_spd
        decision_source = "VISUAL_AI"
        advisory_es = f"Detección visual local ROAD AI: {vis_spd} km/h (requiere atención a señal física)."
    elif classified_layers["COMMUNITY"]:
        c_spd = next((c["maxspeed_kmh"] for c in classified_layers["COMMUNITY"] if c.get("maxspeed_kmh") is not None), None)
        if c_spd is not None:
            recommended_limit_kmh = c_spd
            decision_source = "COMMUNITY"
            advisory_es = f"Referencia comunitaria pendiente de verificación oficial: {c_spd} km/h."
    elif classified_layers["INFERRED"] and classified_layers["INFERRED"]["maxspeed_kmh"] is not None:
        recommended_limit_kmh = classified_layers["INFERRED"]["maxspeed_kmh"]
        decision_source = "INFERRED"
        advisory_es = f"Valor inferido orientativo ({recommended_limit_kmh} km/h); no sustituye señal física."

    return {
        "decision": {
            "recommended_limit_kmh": recommended_limit_kmh,
            "decision_source": decision_source,
            "conflict_detected": conflict_detected,
            "advisory_es": advisory_es,
        },
        "sources_breakdown": classified_layers,
        "physical_sign_primacy_es": "La señalización física en la carretera prevalece siempre sobre sensores o mapas.",
    }
