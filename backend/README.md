# ROADGUARD GPS — Backend Python 3.12 (Fases 1–6)

Backend geoespacial, de seguridad vial, enrutamiento y sincronización en tiempo real de **ROADGUARD GPS (España)**.

> **Cero dependencias externas obligatorias en ejecución local:** todo el paquete `roadguard_api/` funciona al **100 % con la biblioteca estándar de Python 3.12** (`sqlite3`, `http.server`, `xml.etree.ElementTree`, `json`, `math`, `hashlib`, `hmac`, `secrets`, `gzip`). El archivo [requirements.txt](requirements.txt) recoge dependencias opcionales para un futuro despliegue sobre FastAPI/PostgreSQL+PostGIS/Redis.

---

## 1. Arquitectura modular (`roadguard_api/` — 19 módulos)

| # | Módulo | Responsabilidad principal |
| :-: | :--- | :--- |
| 1 | [__init__.py](roadguard_api/__init__.py) | Exportaciones públicas del paquete y versión (`__version__`). |
| 2 | [models.py](roadguard_api/models.py) | Enumeraciones y *dataclasses* de dominio: `SourceCategory`, `VerificationStatus`, `LifecycleStatus`, `EnforcementCategory` (`RADAR`, `CAMERA`, `CONTROL` con subtipos disjuntos), `SpeedLimitKind` (`GENERAL`, `SPECIFIC`, `TEMPORARY`, `VARIABLE`, `UNKNOWN`), `SignCategory`, `GeoComplianceCountry` (`ES`, `FR`, `DE`, `CH`), `ConfidenceBreakdown`, `FORBIDDEN_REPORT_CATEGORIES`. |
| 3 | [spatial.py](roadguard_api/spatial.py) | Matemática geoespacial (`haversine_meters`, `initial_bearing_degrees`, `angular_diff_degrees`, `point_to_segment_distance_meters`, `lateral_offset_meters`), filtrado por sentido y corredor paralelo (`max_lateral_m`, `max_bearing_diff_deg`), evaluación de velocidad con márgenes `(0, 3, 5, 10, 15)` sin inventar límites si `UNKNOWN`, y `auto_alert_distance_meters`. |
| 4 | [trust_engine.py](roadguard_api/trust_engine.py) | Motor de confianza Parte 22.2: 7 factores ($F_{source}, F_{age}, F_{conf}, F_{map}, F_{dir}, F_{valid}, F_{hist}$) + compuerta de veto $V_{gate}$, reputación comunitaria por calidad/consistencia (nunca por volumen bruto), caducidad automática de incidencias y detección anti-duplicados/spam/anomalía cinemática. |
| 5 | [datex2_parser.py](roadguard_api/datex2_parser.py) | Parser `ElementTree` de XML **DATEX II v3.7** (separando radares/INVIVE, cámaras CCTV/cinturón e incidencias SRTI) y normalizador OSM `traffic_sign=ES:*` (`ES:R-2`, `ES:R-1`, `ES:R-301:*`, `ES:P-3`, `ES:S-13`, `ES:P-20`, `ES:P-18`, `ES:R-100`, `ES:S-17`). |
| 6 | [ingestor.py](roadguard_api/ingestor.py) | Pipeline de ingesta unificada: `ingest_datex2_xml` (DGT/SCT/DT-GV), `parse_aemet_cap_xml` (AEMET OpenData CAP v1.2) y `normalize_osm_graph_and_signs` (Overpass JSON → nodos, aristas con `maxspeed`, `lanes`, `toll`, `highway`, `maxheight_m`, `maxweight_t`, `zbe_zone`, `curvature`, `slope_pct` y señales). |
| 7 | [routing_engine.py](roadguard_api/routing_engine.py) | Motor **A* / Dijkstra** sobre grafo viario (`RoadGraphRouter`) con exclusión de peajes/autopistas/ferris, preferencias (`FASTEST`, `SHORTEST`, `EFFICIENT`, `NO_TOLLS`), restricciones de vehículo (`height_m`, `width_m`, `weight_t`, `vehicle_type`, `zbe_badge`), maniobras paso a paso, guía de carriles, desglose urbano/autopista y estimación energética (`is_estimated=True`) + adaptador HTTP opcional `ValhallaAdapter` (`ROADGUARD_VALHALLA_URL`). |
| 8 | [predict_engine.py](roadguard_api/predict_engine.py) | **ROADGUARD PREDICT**: radio de curvatura de Menger sobre 3 puntos, cálculo de pendiente (%) desde altitudes reales y anticipación contextual fundamentada exclusivamente en geometría o datos reales (`is_inferred=True`). |
| 9 | [road_intelligence.py](roadguard_api/road_intelligence.py) | Inspección previa de características del corredor/ruta (`inspect_corridor_intelligence`: carriles, sentido, límites vs huecos `UNKNOWN`, curvatura, pendiente, pasos de peatones, zonas escolares, obras y frescura). |
| 10 | [auth.py](roadguard_api/auth.py) | Seguridad y cuentas: hash `PBKDF2-HMAC-SHA256` con *salt* aleatoria de 16 bytes, tokens JWT `HS256` (`access_token` 15 min) y `refresh_token` rotatorio con revocación y detección de reutilización de familia completa. |
| 11 | [realtime.py](roadguard_api/realtime.py) | Broker pub/sub *thread-safe* (`RealtimeBroker`) para difusión de incidencias/alertas y formato SSE (`format_sse_event`) con filtrado por `bbox` y caducidad automática. |
| 12 | [offline_manager.py](roadguard_api/offline_manager.py) | Generador de paquetes descargables comprimidos (`gzip` JSON) por CC.AA. (`ES-MD`, `ES-CT`, `ES-AN`, `ES-PV`, `ES-VC`, `ES-GA` y `ES-ALL`) con `SHA-256` determinista verificable. |
| 13 | [stats_engine.py](roadguard_api/stats_engine.py) | **Road Stats**: registro y agregaciones diarias, semanales, mensuales y anuales, por vehículo y vía urbana/interurbana, con consumos/costes marcados como estimación y sin juicios sobre el conductor. |
| 14 | [services_poi.py](roadguard_api/services_poi.py) | POIs y servicios (12 categorías: gasolineras, carga eléctrica, aparcamientos, áreas de descanso/servicio, talleres, hospitales, farmacias, restaurantes, hoteles, aseos, fuentes y turísticos) con regla anti-invención (`fuel_price_eur_l=None`, `available_spots=None` / `"Disponibilidad no confirmada"`). |
| 15 | [road_ai_fusion.py](roadguard_api/road_ai_fusion.py) | Fusión multi-sensor ROAD AI diferenciando estrictamente 5 orígenes (`VISUAL_AI`, `OPEN_MAP`/`OFFICIAL`, `COMMUNITY`, `INFERRED`, `UNVERIFIED`) y detección de discrepancias sin anular la primacía física. |
| 16 | [obd2_parser.py](roadguard_api/obd2_parser.py) | Parser ELM327 OBD-II **estrictamente solo-lectura** para PIDs Modo 01 (`010D`, `010C`, `0105`, `012F`, `0142`), bloqueando comandos de escritura/borrado DTC (`04`, `08`, `2E`, `ATSH`, etc.). |
| 17 | [subscriptions.py](roadguard_api/subscriptions.py) | Catálogo ético (`FREE`, `PREMIUM`, `PREMIUM_PLUS`), precios mensuales/anuales, límites de vehículos (`1`/`3`/ilimitados) y restauración garantizando que las alertas esenciales de seguridad vial nunca se bloquean ni muestran publicidad invasiva. |
| 18 | [storage.py](roadguard_api/storage.py) | Capa de persistencia SQLite (`:memory:` o disco con modo WAL y `RLock`), carga del catálogo de referencia, deduplicación por `Idempotency-Key`, bloqueo legal `LO 4/2015`, geo-cumplimiento (`ES`/`FR`/`DE`/`CH`), exportación y borrado/anonimización RGPD. |
| 19 | [server.py](roadguard_api/server.py) | Servidor HTTP REST + SSE sobre `ThreadingHTTPServer` (`create_app`, `run_server`, `build_arg_parser`, `main`). |

---

## 2. Datos sintéticos de referencia (`data/`)

Los datos en `backend/data/` son exclusivamente **datasets controlados de referencia para pruebas reproducibles** (`"is_demo_reference": true`, `"synthetic": true`), nunca tráfico ni radares en vivo de la DGT:

- [spain_reference_catalog.json](data/spain_reference_catalog.json): catálogo sintético sobre corredor Madrid (M-30 / A-6 / Chamartín), grafo conectado con túnel de gálibo `3.8 m` y variante de peaje sintética, 12 categorías de POIs y regiones offline.
- [sample_dgt_datex2_synthetic.xml](data/sample_dgt_datex2_synthetic.xml): muestra XML DATEX II v3.7 sintética (radares fijos/tramo INVIVE, cámaras CCTV/cinturón e incidencias SRTI).
- [sample_aemet_cap_synthetic.xml](data/sample_aemet_cap_synthetic.xml): muestra XML CAP v1.2 sintética (aviso amarillo de niebla en Madrid Norte).

---

## 3. Esquema PostgreSQL 16 + PostGIS 3.4

El archivo [sql/schema_postgis.sql](sql/schema_postgis.sql) define el DDL completo de producción coherente con [docs/04_modelo_datos.md](../docs/04_modelo_datos.md):
- Las **16 entidades independientes** de la Parte 24 + la tabla inmutable de auditoría `entity_change_history`.
- Índices espaciales `GIST` sobre geometrías WGS84 (`SRID 4326`).
- Restricción `chk_strict_enforcement_taxonomy` que impide mezclar semánticas de `RADAR`, `CAMERA` y `CONTROL`.
- Restricción `CHECK` en `community_reports` que bloquea categorías policiales prohibidas en España.

Este script se monta automáticamente en `/docker-entrypoint-initdb.d/01_schema_postgis.sql` al levantar [../docker-compose.yml](../docker-compose.yml).

---

## 4. Ejecución local mediante CLI (`argparse`) y Docker

### 4.1 Ejecución directa con Python 3.12+ (SQLite local o en memoria)

Ver opciones de ayuda:

```bash
# Linux / macOS
PYTHONPATH=backend python -m roadguard_api.server --help
```

```powershell
# Windows PowerShell (desde la raíz del repositorio)
$env:PYTHONPATH = "backend"
python -m roadguard_api.server --help
```

Opciones soportadas por `roadguard_api.server`:
- `--host`: dirección de escucha (por defecto `os.environ.get("ROADGUARD_HOST", "0.0.0.0")`).
- `--port`: puerto TCP entero (por defecto `int(os.environ.get("ROADGUARD_PORT", "8000"))`).
- `--db`: ruta al archivo SQLite o `:memory:` (por defecto `os.environ.get("ROADGUARD_DB_PATH", ":memory:")`).
- `--no-catalog`: desactiva la carga automática del catálogo sintético de referencia (por defecto se carga).

Ejemplo de arranque en desarrollo local con persistencia en disco:

```bash
PYTHONPATH=backend python -m roadguard_api.server --host 127.0.0.1 --port 8080 --db backend/roadguard_dev.sqlite3
```

Ejemplo sin catálogo sintético (base de datos vacía):

```bash
PYTHONPATH=backend python -m roadguard_api.server --host 127.0.0.1 --port 8080 --db :memory: --no-catalog
```

### 4.2 Ejecución en Docker / Docker Compose

Construcción y arranque individual del contenedor (`backend/Dockerfile`):

```bash
docker build -t roadguard-api ./backend
docker run --rm -p 8000:8000 -e ROADGUARD_JWT_SECRET="changeme_local_dev_jwt" roadguard-api
```

Arranque completo de pila (`roadguard-api` + `postgres/postgis` + `redis`) desde la raíz del proyecto:

```bash
docker compose up --build
```

---

## 5. Variables de entorno

| Variable | Defecto | Descripción |
| :--- | :--- | :--- |
| `ROADGUARD_HOST` | `0.0.0.0` | Interfaz de escucha del servidor HTTP. |
| `ROADGUARD_PORT` | `8000` | Puerto TCP del servidor HTTP. |
| `ROADGUARD_DB_PATH` | `:memory:` (CLI) / `/var/lib/roadguard/roadguard_phase1.db` (Docker) | Ruta del fichero SQLite o `:memory:`. |
| `ROADGUARD_JWT_SECRET` | Secreto efímero aleatorio en memoria si se omite | Secreto HMAC-SHA256 para firmar JWT de acceso (inyectar secreto robusto en despliegue real). |
| `ROADGUARD_VALHALLA_URL` | *(vacío)* | URL base opcional de una instancia externa Valhalla (p. ej. `http://valhalla:8002`). |

---

## 6. Endpoints REST y SSE expuestos (`server.py`)

| Grupo | Método y ruta | Notas clave |
| :--- | :--- | :--- |
| **Salud** | `GET /health` | Estado de servicio, versión y marca temporal UTC. |
| **Vía y Seguridad (Fase 1)** | `GET /v1/signs/nearby?lat=..&lon=..&radius_m=..&bearing=..` | Señales `ES:*`, filtrado por rumbo/paralelas y regla `UNKNOWN`. |
| | `GET /v1/enforcement/nearby?lat=..&lon=..&radius_m=..&bearing=..&country=ES` | Separación estricta `RADAR`/`CAMERA`/`CONTROL` + geo-compliance `ES`/`FR`/`DE`/`CH`. |
| | `GET /v1/incidents/nearby?lat=..&lon=..&radius_m=..` | Incidencias SRTI, avisos AEMET y comunidad vigente. |
| **Comunidad y Confianza** | `POST /v1/reports` | Requiere cabecera `Idempotency-Key`; bloqueo legal `LO 4/2015` (`422`) y anti-abuso. |
| | `POST /v1/reports/{report_id}/confirm` | Votos `STILL_PRESENT`, `RESOLVED`, `INCORRECT_LOCATION` con recálculo Parte 22.2. |
| **Rutas y Road Intelligence** | `POST /v1/routes/compare` | A*/Dijkstra multi-modo (`FASTEST`, `SHORTEST`, `NO_TOLLS`, `EFFICIENT`), restricciones físicas/ZBE y `is_estimated: true`. |
| | `GET` / `POST /v1/predict/corridor` | `ROADGUARD PREDICT` (curvatura Menger, pendiente y contexto `INFERRED`). |
| | `GET` / `POST /v1/roads/intelligence` | Resumen de carriles, límites, pasos de peatones, obras y frescura. |
| **Búsqueda, POIs y Usuario** | `GET /v1/search?q=..&lat=..&lon=..&user_id=..` | Búsqueda unificada en vías, señales, POIs, regiones y favoritos. |
| | `GET /v1/services/nearby?lat=..&lon=..&radius_m=..&category=..` | 12 categorías POI sin inventar precios ni plazas disponibles. |
| | `GET` / `POST /v1/favorites`, `DELETE /v1/favorites/{id}` | Gestión de favoritos del usuario. |
| | `GET` / `POST /v1/vehicles` | Perfiles físicos y distintivo ambiental DGT (`0`, `ECO`, `C`, `B`, `NONE`). |
| | `GET` / `PUT /v1/settings` | Preferencias (`speed_margin_kmh` en `0, 3, 5, 10, 15`, audio, Bluetooth). |
| **Autenticación y Planes** | `POST /v1/auth/register`, `login`, `refresh`, `logout`, `GET /v1/auth/me` | PBKDF2-HMAC-SHA256 + Bearer JWT (15 min) + rotación y detección de reutilización. |
| | `GET /v1/subscriptions/catalog`, `GET` / `PUT /v1/subscriptions`, `POST /v1/subscriptions/restore`, `GET /v1/subscriptions/check` | Catálogo `FREE`/`PREMIUM`/`PREMIUM_PLUS`, actualización con hash `SHA-256` del token y restauración sin bloqueo de seguridad básica. |
| **Offline, Stats, AI, OBD, SSE** | `GET /v1/offline/regions` | Catálogo CC.AA. (`ES-MD`, `ES-CT`, `ES-AN`, `ES-PV`, `ES-VC`, `ES-GA`, `ES-ALL`). |
| | `GET /v1/offline/regions/{region_id}/download` | Paquete `application/gzip` con cabecera `X-Package-Sha256`. |
| | `GET` / `POST /v1/stats/trips` | Agregación `daily`/`weekly`/`monthly`/`annual` por vehículo y vía. |
| | `POST /v1/ai/fusion` | Fusión multi-fuente (5 categorías) sin anular señal física. |
| | `POST /v1/obd/parse` | Decodificación ELM327 solo-lectura (`422` ante comandos de escritura). |
| | `GET /v1/stream/events?bbox=minLon,minLat,maxLon,maxLat` | Stream **SSE** (`text/event-stream`) filtrado geográficamente (`once=1` soportado para lectura finita). |
| **Ingesta y RGPD** | `POST /v1/ingest/datex2`, `/v1/ingest/aemet`, `/v1/ingest/osm` | Ingesta de XML DATEX II v3.7, CAP v1.2 y JSON Overpass. |
| | `GET /v1/privacy/export?user_id=..`, `POST /v1/privacy/erase` | Portabilidad (`Art. 15/20 RGPD`) y borrado/anonimización (`Art. 17 RGPD`). |

---

## 7. Pruebas unitarias y de integración

Desde la raíz del repositorio:

```bash
python -m unittest discover -s tests -p "test_*.py" -v
```

Suites cubiertas:
- `tests/test_backend_api.py` — Integración HTTP Fase 1 (señales, separación `RADAR`/`CAMERA`, `ES`/`FR`/`DE`/`CH`, idempotencia, bloqueo legal `LO 4/2015`, rutas, offline y RGPD).
- `tests/test_datex2_and_trust.py` — Parser DATEX II v3.7, normalizador OSM `ES:*`, 7 factores + veto `V_gate`, reputación anti-volumen, anti-spam y caducidad.
- `tests/test_spatial_corridors.py` — Banco sintético `SYNTH-01..SYNTH-05` anti-paralelas, sentido contrario, márgenes y `auto_alert_distance_meters`.
- `tests/test_phases_2_to_6_backend.py` — Pruebas unitarias e HTTP de los módulos de Fases 2–6 (ingesta AEMET/OSM, A*/Valhalla, curvatura Menger, PBKDF2/JWT rotación, SSE por `bbox`, gzip SHA-256, `Road Stats`, POIs, fusión ROAD AI, OBD-II solo lectura y suscripciones).
