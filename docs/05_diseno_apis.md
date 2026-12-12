# ROADGUARD GPS — Diseño de APIs (REST + SSE / WebSockets)

**Versión:** 1.0 (Fase de Diseño — Parte 28)  
**Especificación OpenAPI 3.1:** [openapi.yaml](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/api/openapi.yaml)  
**Protocolo base:** HTTPS / TLS 1.3 (`JSON` UTF-8 + `application/problem+json` RFC 9457) y `text/event-stream` (SSE) / `wss://` (WebSockets).

---

## 1. Principios de diseño del contrato API

1. **Veracidad obligatoria en respuestas:** Todo recurso vial (`/v1/signs`, `/v1/enforcement-points`, `/v1/incidents`, `/v1/sync/delta`) incluye el bloque `trust` (`source_code`, `source_category`, `attribution_text`, `source_updated_at`, `verification_status`, `lifecycle_status`, `confidence_score`, `version`).
2. **Prohibición de invención (`RV-01` / `RV-02`):** Cuando una señal o tramo carece de límite de velocidad verificado, la API devuelve explícitamente `"maxspeed_kmh": null` y `"speed_limit_origin": "NONE"`.
3. **Diferenciación estricta:** `/v1/enforcement-points` exige distinguir siempre `device_category` entre `RADAR`, `CAMERA` y `CONTROL` con atributos mutuamente excluyentes.
4. **Cero muros en seguridad básica:** El acceso de lectura a señales, radares fijos oficiales e incidencias SRTI es accesible incluso con token de sesión de invitado (`guest`), sin exigir registro previo para alertas esenciales.

---

## 2. Seguridad, Autenticación Bearer JWT y Scopes

- **Esquema:** `Authorization: Bearer <JWT>` firmado con algoritmo asimétrico **`EdDSA` (Ed25519)** o **`RS256`**, rotación periódica de claves públicas vía JWKS interno y *access tokens* de corta duración (p. ej. 15 minutos) con *refresh token rotation* revocable por dispositivo.
- **Modo invitado sin fricción (`guest`):** Al primer arranque, el cliente obtiene un token JWT anónimo con rol `guest` vinculado a una identidad efímera de sesión para poder consultar alertas básicas de seguridad vial aplicando *rate limiting* sin exponer datos personales ni exigir cuenta.

| Rol / Scope | Alcance permitido |
| :--- | :--- |
| `guest` | Lectura de `/v1/signs`, `/v1/enforcement-points`, `/v1/incidents`, cálculo básico de rutas, canal SSE de seguridad vial. |
| `driver` (`FREE`) | Todo `guest` + `POST /v1/reports`, confirmaciones, correcciones propuestas, vehículos/favoritos/configuración, sincronización delta/batch, estadísticas básicas y derechos RGPD. |
| `premium` / `premium_plus` | Todo `driver` + `/v1/offline/regions/*` (descarga regional), comparador multi-ruta avanzado con restricciones camión/ZBE y analítica extendida. |
| `moderator` | `PATCH /v1/elements/{elementType}/{elementId}` con control de concurrencia `If-Match` y registro obligatorio en `entity_change_history`. |

---

## 3. Rate Limiting y Protección Anti-Abuso

### 3.1 Rate Limiting distribuido (Redis Sliding Window)
Todas las respuestas devuelven cabeceras estándar:
- `X-RateLimit-Limit`
- `X-RateLimit-Remaining`
- `X-RateLimit-Reset`
- En HTTP `429 Too Many Requests`: `Retry-After` y cuerpo `application/problem+json` (RFC 9457).

| Grupo de endpoints | Cuota base recomendada | Clave de partición |
| :--- | :--- | :--- |
| Consultas espaciales (`/v1/signs`, `/v1/enforcement-points`, `/v1/incidents`) | 60 req/min por dispositivo/usuario | `sub` + `ip_subnet` |
| Cálculo de rutas (`/v1/routes/calculate`) | 20 req/min (ráfagas de recalculo controladas) | `sub` |
| Creación de reportes (`POST /v1/reports`) | 6 reportes/hora y 1 por celda H3 cada 10 min | `sub` + `h3_cell_res8` |
| Confirmaciones (`POST .../confirmations`) | 30 votos/hora y máximo 1 voto por `target_id` y usuario | `sub` + `target_id` |
| Descargas offline (`/v1/offline/regions/*/download`) | 10 descargas/día por región + límite de conexiones paralelas (Range) | `sub` + `region_code` |
| Solicitudes RGPD (`POST /v1/privacy/*`) | 3 solicitudes/día por usuario | `sub` |

### 3.2 Controles anti-abuso específicos de conducción
1. **Idempotencia estricta (`Idempotency-Key`):** Obligatoria en `POST /v1/reports`, confirmaciones, propuestas de corrección, `POST /v1/sync/batch` y solicitudes RGPD. Reutilizar la misma clave con distinto cuerpo JSON devuelve `409 Conflict`.
2. **Plausibilidad cinemática (anti-spoofing / anti-teletransporte):** Antes de aceptar un reporte o confirmación, el servidor evalúa la distancia geodésica respecto a la última posición válida del mismo sujeto. Si la velocidad implícita excede un umbral físicamente imposible para tráfico terrestre, rechaza con `422 Unprocessable Entity` (`error_code: "KINEMATIC_ANOMALY"`).
3. **Proximidad espacial en confirmaciones:** Las confirmaciones `STILL_PRESENT` o `RESOLVED` exigen que `voter_location` esté dentro del radio válido respecto al evento (p. ej. ≤ 500 m en tiempo real), salvo en correcciones cartográficas diferidas (`POST /v1/elements/.../corrections`).
4. **Control de brigading y peso dinámico:** Múltiples cuentas nuevas votando sobre el mismo punto en segundos ven su peso marginal amortiguado por el `Trust Engine` y pueden disparar bloqueo preventivo de promoción sin afectar alertas oficiales existentes.

---

## 4. Mapa completo de endpoints REST

| Caso de uso | Método y ruta | Propósito clave |
| :--- | :--- | :--- |
| **Buscar señales** | `GET /v1/signs` | Búsqueda por `bbox` o `lat/lon/radius_m`, filtro `sign_code` (`ES:R-301`, `ES:R-100`, `ES:P-18`, `ES:S-17`) y `min_confidence`. |
| **Consultar radares** | `GET /v1/enforcement-points` | Consulta estrictamente tipificada por `device_category` (`RADAR`, `CAMERA`, `CONTROL`) y filtro `invive_only`. |
| **Consultar incidencias** | `GET /v1/incidents` | Consulta incidencias SRTI (DGT/SCT/DT-GV), obras, PMV, ZBE y avisos AEMET CAP. |
| **Crear reportes** | `POST /v1/reports` | Alta rápida de reporte comunitario con `Idempotency-Key`, rumbo y validación cinemática. |
| **Confirmar incidencias** | `POST /v1/incidents/{incidentId}/confirmations` | Voto `STILL_PRESENT`, `RESOLVED`, `INCORRECT_LOCATION` o `WRONG_TYPE` con recálculo de confianza. |
| **Confirmar reportes** | `POST /v1/reports/{reportId}/confirmations` | Voto sobre reporte comunitario abierto antes de consolidarse. |
| **Actualizar elementos** | `PATCH /v1/elements/{elementType}/{elementId}` | Moderación/actualización con `If-Match` y auditoría en `entity_change_history`. |
| **Proponer correcciones** | `POST /v1/elements/{elementType}/{elementId}/corrections` | Propuesta estructurada de conductor ante señal errónea o categoría incorrecta. |
| **Actualizar preferencias/vehículo/favorito** | `PATCH /v1/user/settings`, `PATCH /v1/vehicles/{vehicleId}`, `PATCH /v1/favorites/{favoriteId}` | Actualización parcial de recursos personales del usuario. |
| **Descargar regiones offline** | `GET /v1/offline/regions`, `GET /v1/offline/regions/{regionCode}/manifest`, `GET /v1/offline/regions/{regionCode}/download` | Catálogo, manifiesto con checksum `SHA-256` y descarga resumible HTTP `Range` (`206 Partial Content`). |
| **Calcular rutas** | `POST /v1/routes/calculate` | Comparador hasta 3 rutas con restricciones físicas (altura, peso, ejes, ADR, ZBE), carriles y advertencias de tramos sin gálibo OSM. |
| **Consultar estadísticas** | `GET /v1/stats/summary`, `GET /v1/stats/trips` | Métricas privadas agregadas y paginadas por trayecto. |
| **Sincronizar información** | `GET /v1/sync/delta`, `POST /v1/sync/batch`, `GET /v1/stream/events` | Delta incremental con cursor/`ETag`, subida *outbox* idempotente y SSE en tiempo real. |
| **Derechos RGPD** | `POST/GET /v1/privacy/export-requests`, `POST/GET /v1/privacy/erasure-requests`, `PUT /v1/privacy/consents` | Portabilidad (Art. 15/20), supresión/anonimización (Art. 17) y gestión granular de consentimientos. |

---

## 5. Comunicación en Tiempo Real: SSE y WebSockets

### 5.1 Server-Sent Events (`GET /v1/stream/events`) — Canal principal de alertas
Se adopta **SSE** como canal por defecto hacia móviles en conducción por su simplicidad sobre HTTP/2, soporte nativo de reconexión (`Last-Event-ID`) y menor sobrecarga ante cambios constantes de red celular (4G/5G/túneles).

- **Tipos de eventos emitidos (`event:`):**
  - `incident.critical`: Nuevo corte de calzada, accidente grave o vehículo en sentido contrario (SRTI).
  - `weather.alert`: Aviso meteorológico AEMET de nivel naranja/rojo sobre el `bbox` suscrito.
  - `trust.update`: Cambio de estado o caducidad de una incidencia/reporte relevante en el corredor.
  - `heartbeat`: Latido cada 25 segundos para mantener viva la conexión a través de operadores móviles.

### 5.2 Canal WebSocket (`wss://api.roadguard.es/v1/ws/live`) — Canal bidireccional de sesión activa
Reservado opcionalmente para sesiones de navegación activa continua donde el cliente actualiza dinámicamente el polígono/corredor de interés sin reabrir conexión HTTP:

| Dirección | Mensaje JSON (`type`) | Contenido |
| :--- | :--- | :--- |
| Cliente → Servidor | `subscribe_corridor` | Lista de celdas H3 o `bbox` del tramo delantero (próximos 30 km) + filtros (`min_confidence`). |
| Cliente → Servidor | `ping` | Marca temporal para medir latencia de enlace. |
| Servidor → Cliente | `corridor_event` | Mismo payload estructurado que SSE (`incident.critical`, `trust.update`, `weather.alert`). |
| Servidor → Cliente | `error` | Error estructurado (p. ej. suscripción inválida o token próximo a expirar). |

---

## 6. Ejemplos de contrato con dataset sintético de referencia

> **Aviso de veracidad:** Los ejemplos JSON siguientes utilizan coordenadas y datos **sintéticos de prueba (dataset de laboratorio)**. No representan radares reales ni incidencias reales en explotación.

### 6.1 Respuesta de `GET /v1/enforcement-points` (diferenciación estricta)
```json
{
  "count": 2,
  "items": [
    {
      "id": "10000000-0000-4000-8000-000000000001",
      "device_category": "RADAR",
      "device_subtype": "RADAR_FIXED",
      "paired_point_id": null,
      "is_invive_zone": true,
      "road_code": "QA-1",
      "kilometer_point_km": 12.5,
      "speed_limit_kmh": 100,
      "camera_purpose_note": null,
      "control_scope_note": null,
      "bearing_deg": 90,
      "location": { "lat": 40.400000, "lon": -3.700000 },
      "section_path": null,
      "trust": {
        "source_code": "DGT_NAP_DATEX2",
        "source_name": "DGT Punto de Acceso Nacional (Sintético QA)",
        "source_category": "OFFICIAL",
        "attribution_text": "Dirección General de Tráfico — NAP",
        "source_updated_at": "2026-12-11T10:00:00Z",
        "verified_at": "2026-12-11T10:01:00Z",
        "verification_status": "VERIFIED",
        "lifecycle_status": "ACTIVE",
        "confidence_score": 0.96,
        "version": 1
      }
    },
    {
      "id": "10000000-0000-4000-8000-000000000002",
      "device_category": "CAMERA",
      "device_subtype": "CAMERA_SEATBELT_PHONE",
      "paired_point_id": null,
      "is_invive_zone": false,
      "road_code": "QA-1",
      "kilometer_point_km": 14.0,
      "speed_limit_kmh": null,
      "camera_purpose_note": "Control automatizado de cinturón y teléfono móvil",
      "control_scope_note": null,
      "bearing_deg": 90,
      "location": { "lat": 40.401000, "lon": -3.705000 },
      "section_path": null,
      "trust": {
        "source_code": "DGT_NAP_DATEX2",
        "source_name": "DGT Punto de Acceso Nacional (Sintético QA)",
        "source_category": "OFFICIAL",
        "attribution_text": "Dirección General de Tráfico — NAP",
        "source_updated_at": "2026-12-11T10:00:00Z",
        "verified_at": "2026-12-11T10:01:00Z",
        "verification_status": "VERIFIED",
        "lifecycle_status": "ACTIVE",
        "confidence_score": 0.94,
        "version": 1
      }
    }
  ]
}
```

### 6.2 Respuesta de error `422 Unprocessable Entity` (RFC 9457 — Anti-abuso)
```json
{
  "type": "https://api.roadguard.es/errors/kinematic-anomaly",
  "title": "Validación anti-abuso rechazada",
  "status": 422,
  "detail": "La ubicación declarada resulta incompatible con la trayectoria reciente del dispositivo.",
  "instance": "/v1/reports",
  "error_code": "KINEMATIC_ANOMALY"
}
```
