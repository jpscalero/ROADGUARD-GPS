# Registro de Cambios (Changelog) — ROADGUARD GPS

Todos los cambios notables de este proyecto se documentan en este archivo siguiendo el formato [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y el versionado semántico [SemVer](https://semver.org/lang/es/).

---

## [Sin publicar]

### Añadido y Mejorado — Modelo Real de Suscripciones Éticas (`FREE` / `PREMIUM` / `PREMIUM_PLUS`)
- **Backend (`backend/roadguard_api/subscriptions.py`, `server.py`):**
  - Catálogo oficial `SUBSCRIPTION_PLANS_CATALOG` con precios orientativos IVA 21 % incl. (`0,00 €`, `2,99 €/mes` o `24,99 €/año`, `5,99 €/mes` o `49,99 €/año`), estimación neta tras IVA y tasa 15 % SBP, límites de vehículos (`1`, `3`, ilimitados) y asignación de `ROADGUARD PREDICT` (`PREDICT_CORRIDOR`), `ROAD AI` en vivo y `OBD-II` en `PREMIUM_PLUS`, manteniendo la seguridad vial esencial `100 %` desbloqueada en `FREE` y `0` anuncios en conducción.
  - Nuevos endpoints `GET /v1/subscriptions/catalog`, `POST /v1/subscriptions/restore` y extensión de `PUT /v1/subscriptions` con `billing_period`, `purchase_source`, `product_id` y `purchase_token` (almacenado en SQLite únicamente como hash `SHA-256` mediante migración segura `ALTER TABLE`).
- **Cliente Android (`:core-navigation`, `:app`):**
  - `SubscriptionModels.kt`: añadidos `BillingPeriod`, `SubscriptionPlanSpec`, `SubscriptionCatalog`, `FeatureKey.AEMET_FULL_CORRIDOR`, `FeatureKey.UNLIMITED_VEHICLES` y límites reales por plan en `EntitlementPolicy`.
  - [RoadGuardBillingManager.kt](android/app/src/main/java/com/roadguard/gps/billing/RoadGuardBillingManager.kt): integración real con Google Play Billing (`com.android.billingclient:billing-ktx:7.1.1`, `BillingClient`, consulta de SKUs `roadguard_premium_*` / `roadguard_premium_plus_*`, flujo de compra, reconocimiento y restauración de compras); en compilaciones `release` exige compra verificada de Play Store y solo permite evaluación local sin coste cuando `BuildConfig.DEBUG` es `true`.
  - `NavigationViewModel.kt`, `RoadGuardSettingsRepository.kt`, `RoadGuardApiClient.kt` e interfaz Jetpack Compose (`ServicesStatsOfflineScreen.kt`, `HomeScreen.kt`, `SearchAndRoutesScreen.kt`, `SignalsPredictScreen.kt`): conmutador `Mensual`/`Anual`, tarjetas de planes, matriz comparativa, restauración de compras, bloqueo funcional en utilidades de pago (`offline`, vehículos adicionales, multi-ruta, `PREDICT`, `OBD-II`) con `100 %` de seguridad vial abierta en `FREE` y paridad bilingüe (`169` claves en `values/` y `values-en/`).
- **Cliente iOS (`ios/`):**
  - `RoadGuardCore/SubscriptionModels.swift` (catálogo y `EntitlementPolicy`), `RoadGuardApp/StoreKitSubscriptionManager.swift` (integración **StoreKit 2** bajo `#if canImport(StoreKit)`) y `RoadGuardApp/SubscriptionsView.swift` enlazada en `SettingsView.swift`.
  - Ampliación de `Localizable.xcstrings` a `77` claves en los `5` idiomas (`es-ES`, `ca`, `eu`, `gl`, `en`).
- **Prototipo Offline (`prototype/app.js`):** actualización de `SUBSCRIPTION_PLANS` y modal de suscripciones con selector mensual/anual y matriz comparativa fiel a los planes reales.
- **Pruebas:** actualización y verificación de Python `unittest` (`29/29`), Node `node --test` (`13/13`), Android JUnit 5 (`68/68` totales: `21/21` en `:core-navigation:test`, `12/12` en `:road-ai:testDebugUnitTest`, `35/35` en `:watchdog:testDebugUnitTest`) + `:app:assembleDebug` (`BUILD SUCCESSFUL`), y `RoadGuardCoreTests.swift` (`6` tests `XCTest` preparados para CI en `macos-latest`).

---

## [1.0.0-alpha] — 2026-12-12

Primera versión completa de arquitectura, documentación normativa, prototipo interactivo, backend modular (Fases 1–6), clientes móviles Android/iOS y suites automatizadas de QA.

### Añadido

#### Documentación de Diseño, Legal, Privacidad y QA (`docs/`)
- 16 entregables técnicos completos ([docs/01_documento_requisitos.md](docs/01_documento_requisitos.md) a [docs/16_estrategia_despliegue.md](docs/16_estrategia_despliegue.md)) e índice [docs/INDEX.md](docs/INDEX.md).
- Especificación OpenAPI 3.1.0 en [docs/api/openapi.yaml](docs/api/openapi.yaml) (25 rutas y 47 esquemas) con trazabilidad de fuentes, regla anti-invención (`RV-01` / `RV-02`) y separación `RADAR` / `CAMERA` / `CONTROL`.
- Análisis jurídico España/UE ([docs/14_riesgos_legales.md](docs/14_riesgos_legales.md)): distinción art. 13.6 LTSV (avisadores vs detectores e inhibidores), bloqueo de controles de alcohol/drogas (LO 4/2015 art. 36.23), cumplimiento art. 18 RGC, geovallado transfronterizo (`ES`, `FR`, `DE`, `CH`) y licencias ODbL 1.0 / DGT NAP / SCT / DT-GV / AEMET.
- Estrategia de Privacidad desde el Diseño y Ciberseguridad ([docs/15_estrategia_privacidad.md](docs/15_estrategia_privacidad.md)) conforme a RGPD, LOPDGDD, EIPD (art. 35 RGPD) y OWASP MASVS v2.1 / ASVS.
- Plan integral de QA y validación ([docs/11_plan_pruebas.md](docs/11_plan_pruebas.md)) con pirámide de pruebas, corredores sintéticos `SYNTH-*`, KPIs matemáticos y protocolo de pruebas de campo con copiloto.

#### Prototipo Interactivo Offline (`prototype/`)
- Prototipo estático autónomo en Vanilla HTML/CSS/JS sin dependencias ni URLs externas ([prototype/index.html](prototype/index.html), [prototype/styles.css](prototype/styles.css), [prototype/app.js](prototype/app.js)):
  - 6 perfiles de conducción (`urbano`, `convencional`, `autovia`, `autopista`, `nocturno`, `personalizado`), distancias configurables (`100..2000 m + Auto`) y márgenes `0/3/5/10/15 km/h`.
  - Diferenciación estricta entre Cámara CCTV (no mide velocidad) y Radar, bloqueo art. 18 RGC en movimiento y etiqueta permanente `SIMULACIÓN DE PROTOTIPO · Datos ficticios`.

#### Backend Modular Fases 1–6 (`backend/`)
- Servidor REST + SSE sobre biblioteca estándar de Python 3.12 (`ThreadingHTTPServer`, sin dependencias obligatorias externas) y esquema DDL [backend/sql/schema_postgis.sql](backend/sql/schema_postgis.sql).
- **Fase 1:** ingesta DATEX II v3.7 y OSM `traffic_sign=ES:*` ([datex2_parser.py](backend/roadguard_api/datex2_parser.py)), filtrado espacial/direccional anti-paralelas ([spatial.py](backend/roadguard_api/spatial.py)), `Trust Engine` de 7 factores + compuerta `V_gate` ([trust_engine.py](backend/roadguard_api/trust_engine.py)), reportes idempotentes, bloqueo legal de controles policiales, geo-cumplimiento `ES/FR/DE/CH` y endpoints RGPD `/v1/privacy/export` y `/v1/privacy/erase`.
- **Fases 2–6:**
  - [ingestor.py](backend/roadguard_api/ingestor.py): ingesta DATEX II v3.7, AEMET OpenData CAP v1.2 y Overpass OSM (`ES:*`, `maxheight`, `zbe_zone`, sin inventar `maxspeed`).
  - [routing_engine.py](backend/roadguard_api/routing_engine.py): router A*/Dijkstra con gálibo, masa, ZBE, peajes, autopistas, maniobras paso a paso y adaptador Valhalla; más conectores reales opt-in `--real-data` para Nominatim, OSRM, Overpass y radares anunciados en [online_sources.py](backend/roadguard_api/online_sources.py).
  - [predict_engine.py](backend/roadguard_api/predict_engine.py) y [road_intelligence.py](backend/roadguard_api/road_intelligence.py): curvatura de Menger, pendiente porcentual (solo con altitud real) y análisis previo de corredor `INFERRED`.
  - [auth.py](backend/roadguard_api/auth.py): PBKDF2-HMAC-SHA256 (`120.000` iteraciones), JWT HS256 (15 min) y *refresh tokens* rotatorios con revocación de familia ante reutilización.
  - [realtime.py](backend/roadguard_api/realtime.py): broker Pub/Sub y streaming SSE `/v1/stream/events` filtrado por `bbox`.
  - [offline_manager.py](backend/roadguard_api/offline_manager.py): generación y descarga `gzip` + JSON por CC.AA. verificable por `SHA-256`.
  - [stats_engine.py](backend/roadguard_api/stats_engine.py), [services_poi.py](backend/roadguard_api/services_poi.py) (anti-invención de precios/plazas `RV-02`), [road_ai_fusion.py](backend/roadguard_api/road_ai_fusion.py) (5 fuentes + conflictos), [obd2_parser.py](backend/roadguard_api/obd2_parser.py) (estrictamente solo lectura) y [subscriptions.py](backend/roadguard_api/subscriptions.py) (`FREE` garantiza seguridad vial esencial).
- Datasets sintéticos de prueba controlados en `backend/data/` (`spain_reference_catalog.json`, `sample_dgt_datex2_synthetic.xml`, `sample_aemet_cap_synthetic.xml`).

#### Cliente Android (`android/`)
- Módulo puro Kotlin `:core-navigation` (`SpatialMath`, `AlertFilterEngine`, `SpeedLimitEvaluator`, `RoadGuardPredictEngine`, `TurnByTurnTracker`, `VehicleProfileModels`, `SubscriptionModels`, `Obd2ReadOnlyParser`).
- Módulo `:road-ai` (CameraX en memoria volátil + runtime Google LiteRT + gobernador térmico, sin pesos `.tflite` incluidos).
- Aplicación `:app` con Jetpack Compose Material 3, MapLibre Native `13.8.0`, servicio de ubicación en primer plano, TTS `es-ES` con foco de audio Bluetooth, proyección Android Auto (`RoadGuardCarAppService`) y localización (`values` + `values-en`).

#### Cliente iOS y CarPlay (`ios/`)
- Paquete Swift `RoadGuardCore` (espejo de `:core-navigation`: `SpatialMath`, `AlertFilterEngine`, `SpeedLimitEvaluator`, `RoadGuardPredictEngine`, `Obd2ReadOnlyParser`) y suite `RoadGuardCoreTests`.
- Aplicación `RoadGuardApp` en SwiftUI con `LocationManagerService`, `VoiceAlertService`, `MapLibreMapView`, `CarPlaySceneDelegate.swift` y catálogo multi-idioma `Localizable.xcstrings`.

#### Pruebas Automatizadas y Gobierno del Repositorio
- Suites Python `unittest` (`test_backend_api.py`, `test_datex2_and_trust.py`, `test_spatial_corridors.py`, `test_phases_2_to_6_backend.py`) y suites Node (`test_prototype_and_contracts.mjs`, `test_full_roadmap_structure.mjs`).
- Suites unitarias móviles (`SpatialAndAlertEngineTest.kt`, `RoadGuardPhase2To6CoreTest.kt`, `RoadGuardCoreTests.swift`) y workflow CI [.github/workflows/roadguard-ci.yml](.github/workflows/roadguard-ci.yml).
- Gobernanza pública del repositorio: [LICENSE](LICENSE) (Apache-2.0), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), [SECURITY.md](SECURITY.md) y [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

### Verificado en Entorno Local / CI
- **Python (`python -m unittest discover -s tests -p "test_*.py" -v`):** 29/29 pruebas aprobadas (incluyendo banco sintético `SYNTH-05` con `Recall=1.0000`, `MissRate=0.0000`, `FPR=0.0000`).
- **Node (`node --test tests/test_prototype_and_contracts.mjs`):** 7/7 pruebas aprobadas.
- **Node (`node --test tests/test_full_roadmap_structure.mjs`):** 5/5 pruebas aprobadas (cero credenciales hardcodeadas, OBD-II solo lectura, bloqueo de controles policiales, módulos Fases 1–6 y localización multi-idioma).
- **Android JUnit 5 (`./gradlew :core-navigation:test :app:assembleDebug`):** verificado previamente en el entorno Android de desarrollo según registro de entrega ([ANTIGRAVITY_HANDOFF.md](ANTIGRAVITY_HANDOFF.md)) y configurado en GitHub Actions CI.

### Pendiente (Despliegue, Modelos y Validación en Hardware Real)
- **Pesos binarios `.tflite` de `ROAD AI`:** entrenar y verificar modelo de señalización vial española con dataset etiquetado propio (no incluido en el repositorio).
- **Compilación y pruebas Swift/Xcode en macOS:** ejecutar `swift test` en `ios/`, vincular proyecto Xcode con MapLibre Native iOS y gestionar el *entitlement* de navegación CarPlay con Apple Developer.
- **Infraestructura de producción UE:** desplegar stack FastAPI + PostgreSQL 16/PostGIS + Redis + Valhalla bajo TLS 1.3 con *Certificate Pinning* SPKI y conectores oficiales con credenciales de producción (DGT NAP, SCT, DT-GV, AEMET).
- **Validación en carretera real y publicación legal:** pruebas de campo controladas con copiloto/operador (fix GPS en movimiento, audio Bluetooth real del vehículo, consumo energético/térmico en rutas largas), firma de la EIPD (art. 35 RGPD), auditoría externa OWASP MASVS/ASVS y revisión jurídica colegiada final.
