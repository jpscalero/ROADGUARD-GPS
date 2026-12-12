# ROADGUARD GPS — Modelo de Datos Independiente y Esquema PostgreSQL / PostGIS

**Versión:** 1.0 (Fase de Diseño — Parte 28 / Parte 24)  
**Motor objetivo:** PostgreSQL 16+ con PostGIS 3.4+ (`SRID 4326` WGS84 para interoperabilidad geoespacial y proyecciones métricas bajo demanda con `geography` o `SRID 25830` ETRS89 / UTM 30N en cálculos de precisión peninsular).  
**Principio de independencia (Parte 24):** Ninguna tabla núcleo acopla su estructura a los formatos externos de entrada (DATEX II v3.7, CAP v1.2 o etiquetas XML de OSM); los conectores normalizan hacia un esquema propio auditable.

---

## 1. Catálogo de las 16 entidades independientes (Parte 24)

| # | Entidad (Parte 24) | Tabla SQL principal | Propósito e independencia de diseño |
| :-: | :--- | :--- | :--- |
| **1** | `Usuarios` | `users` | Identidad, rol, reputación interna anti-abuso, estado de consentimiento RGPD y ciclo de vida de cuenta. |
| **2** | `Vehículos` | `vehicles` | Perfil dimensional/físico (altura, anchura, longitud, masa, ejes, ADR) y distintivo ambiental DGT (`0`, `ECO`, `C`, `B`, `NONE`). |
| **3** | `Rutas` | `routes` | Rutas planificadas/calculadas (comparador multi-alternativa, geometría, peajes, incidencias y afección ZBE). |
| **4** | `Trayectos` | `trips` | Sesiones de conducción ejecutadas (con recorte de privacidad y desvinculación opcional). |
| **5** | `Señales` | `traffic_signs` | Señalización española normalizada (`ES:R-100`, `ES:R-301`, `ES:P-18`, `ES:S-17`, `stop`, `give_way`, `crossing`), dirección y límite explícito sin invención. |
| **6** | `Radares` | `enforcement_points` | Entidad unificada con **diferenciación estricta mediante `CHECK` y subtipos disjuntos** entre `RADAR` (cinemómetro), `CAMERA` (cámara de tráfico o cinturón/móvil) y `CONTROL` (control policial/ZBE/pesaje). |
| **7** | `Incidencias` | `incidents` | Eventos dinámicos SRTI (DGT/SCT/DT-GV), obras, retenciones, obstáculos, PMV relevantes y avisos meteorológicos AEMET CAP. |
| **8** | `Reportes` | `community_reports` | Aportaciones colaborativas brutas antes/durante su consolidación por el `Trust Engine`. |
| **9** | `Confirmaciones` | `report_confirmations` | Validaciones o refutaciones de usuarios sobre reportes, incidencias o señales temporales. |
| **10** | `Fuentes` | `data_sources` | Registro maestro de orígenes (DGT NAP, SCT, DT-GV, AEMET, OSM, Comunidad, ROAD AI, ROADGUARD PREDICT), licencia, atribución y fiabilidad base. |
| **11** | `Estadísticas` | `trip_statistics` | Métricas agregadas privadas por trayecto/periodo del conductor (distancia, cumplimiento de límites verificados, alertas). |
| **12** | `Favoritos` | `favorites` | Ubicaciones guardadas del usuario (`Casa`, `Trabajo`, paradas frecuentes). |
| **13** | `Mapas` | `offline_map_regions` | Regiones descargables por CCAA/provincia (teselas, grafo, versión, tamaño, checksum `SHA-256`, vigencia). |
| **14** | `Alertas` | `alert_events` | Registro auditable de alertas emitidas o reglas activas de prioridad/notificación en conducción. |
| **15** | `Configuraciones` | `user_settings` | Preferencias granulares por usuario (voz TTS, umbrales de aviso, Bluetooth HFP/A2DP, privacidad, unidades). |
| **16** | `Suscripciones` | `subscriptions` | Nivel de servicio (`FREE`, `PREMIUM`, `PREMIUM_PLUS`), estado de facturación nativa y periodo de gracia. |
| **—** | *Auditoría / Historial* | `entity_change_history` | Tabla transversal de trazabilidad inmutable exigida para registrar historial de cambios y auditoría de confianza de señales, radares, incidencias y ZBE. |

---

## 2. Diagrama Entidad-Relación (`erDiagram` Mermaid)

```mermaid
erDiagram
    USERS ||--o{ VEHICLES : "owns"
    USERS ||--|| USER_SETTINGS : "configures"
    USERS ||--o{ SUBSCRIPTIONS : "holds"
    USERS ||--o{ FAVORITES : "saves"
    USERS ||--o{ ROUTES : "requests"
    USERS ||--o{ TRIPS : "drives"
    USERS ||--o{ COMMUNITY_REPORTS : "submits"
    USERS ||--o{ REPORT_CONFIRMATIONS : "votes"
    USERS ||--o{ TRIP_STATISTICS : "aggregates"

    VEHICLES ||--o{ ROUTES : "constrains"
    VEHICLES ||--o{ TRIPS : "used_in"

    ROUTES ||--o{ TRIPS : "instantiates"
    TRIPS ||--|| TRIP_STATISTICS : "summarizes"
    TRIPS ||--o{ ALERT_EVENTS : "triggers"

    DATA_SOURCES ||--o{ TRAFFIC_SIGNS : "provides"
    DATA_SOURCES ||--o{ ENFORCEMENT_POINTS : "provides"
    DATA_SOURCES ||--o{ INCIDENTS : "provides"
    DATA_SOURCES ||--o{ OFFLINE_MAP_REGIONS : "builds"

    COMMUNITY_REPORTS ||--o{ REPORT_CONFIRMATIONS : "receives"
    INCIDENTS ||--o{ REPORT_CONFIRMATIONS : "receives"
    TRAFFIC_SIGNS ||--o{ REPORT_CONFIRMATIONS : "receives"

    ENFORCEMENT_POINTS ||--o{ ALERT_EVENTS : "generates"
    TRAFFIC_SIGNS ||--o{ ALERT_EVENTS : "generates"
    INCIDENTS ||--o{ ALERT_EVENTS : "generates"

    USERS {
        uuid id PK
        string external_auth_sub
        string role
        numeric reputation_score
        jsonb gdpr_consents
        string account_status
        timestamptz deleted_at
    }
    VEHICLES {
        uuid id PK
        uuid user_id FK
        string vehicle_type
        int height_cm
        int width_cm
        int length_cm
        int weight_kg
        int axle_load_kg
        boolean adr_hazmat
        string dgt_env_label
    }
    USER_SETTINGS {
        uuid user_id PK_FK
        string alert_audio_mode
        string bluetooth_channel
        boolean show_inferred_layers
        boolean road_ai_enabled
        boolean collect_trip_stats
    }
    SUBSCRIPTIONS {
        uuid id PK
        uuid user_id FK
        string tier
        string store_provider
        string status
        timestamptz current_period_end
    }
    FAVORITES {
        uuid id PK
        uuid user_id FK
        string label
        string category
        geometry geom_point
    }
    ROUTES {
        uuid id PK
        uuid user_id FK
        uuid vehicle_id FK
        string routing_engine
        jsonb preference_flags
        int distance_m
        int duration_s
        geometry geom_line
    }
    TRIPS {
        uuid id PK
        uuid user_id FK
        uuid vehicle_id FK
        uuid route_id FK
        timestamptz started_at
        timestamptz ended_at
        geometry trimmed_path_geom
    }
    TRIP_STATISTICS {
        uuid id PK
        uuid trip_id FK
        uuid user_id FK
        int distance_m
        int duration_s
        numeric avg_speed_kmh
        numeric verified_limit_compliance_pct
        int alerts_encountered
    }
    DATA_SOURCES {
        uuid id PK
        string code
        string source_category
        string license_name
        string attribution_text
        numeric base_reliability
        int expected_refresh_sec
    }
    TRAFFIC_SIGNS {
        uuid id PK
        uuid source_id FK
        string source_category
        string es_sign_code
        string osm_highway_tag
        int maxspeed_kmh
        string speed_limit_origin
        smallint bearing_deg
        string verification_status
        string lifecycle_status
        numeric confidence_score
        geometry geom_point
    }
    ENFORCEMENT_POINTS {
        uuid id PK
        uuid source_id FK
        string source_category
        string device_category
        string device_subtype
        boolean is_invive_zone
        int speed_limit_kmh
        smallint bearing_deg
        string verification_status
        string lifecycle_status
        numeric confidence_score
        geometry geom_point
        geometry section_geom
    }
    INCIDENTS {
        uuid id PK
        uuid source_id FK
        string source_category
        string incident_type
        string severity
        string datex2_situation_id
        timestamptz valid_from
        timestamptz valid_to
        string verification_status
        string lifecycle_status
        numeric confidence_score
        geometry geom_point
        geometry area_geom
    }
    COMMUNITY_REPORTS {
        uuid id PK
        uuid user_id FK
        string report_category
        string target_device_category
        smallint bearing_deg
        string moderation_status
        uuid promoted_incident_id
        geometry geom_point
    }
    REPORT_CONFIRMATIONS {
        uuid id PK
        uuid user_id FK
        string target_type
        uuid target_id
        string vote
        int distance_to_target_m
        numeric user_weight
    }
    OFFLINE_MAP_REGIONS {
        uuid id PK
        uuid source_id FK
        string region_code
        string name_es
        string package_version
        bigint size_bytes
        string sha256_checksum
        geometry boundary_geom
    }
    ALERT_EVENTS {
        uuid id PK
        uuid trip_id FK
        string target_type
        uuid target_id
        smallint priority_level
        string source_category_snapshot
        numeric confidence_snapshot
        timestamptz triggered_at
    }
```

---

## 3. Regla estructural estricta: Cámara vs. Radar vs. Control

Para evitar errores legales, informativos o de seguridad vial, la entidad `enforcement_points` (correspondiente a **Radares** de la Parte 24) aplica **categorización disyuntiva estricta** respaldada por restricciones `CHECK` en PostgreSQL:

| `device_category` | Significado real y legal en España | Subtipos permitidos (`device_subtype`) | Restricciones de negocio en BD |
| :--- | :--- | :--- | :--- |
| **`RADAR`** | Cinemómetro homologado o reportado para control de velocidad o cruce en rojo. | `RADAR_FIXED`, `RADAR_SECTION_START`, `RADAR_SECTION_END`, `RADAR_RED_LIGHT`, `RADAR_MOBILE_REPORTED` | Solo `RADAR` puede definir `speed_limit_kmh` de control cinemómetro o `section_geom` (radar de tramo). Nunca puede usar subtipos de cámara o control policial. |
| **`CAMERA`** | Cámara de observación de tráfico o control automatizado de uso de cinturón / teléfono móvil / lector OCR de ZBE (sin medición Doppler/láser de velocidad como función principal). | `CAMERA_TRAFFIC_DGT`, `CAMERA_SEATBELT_PHONE`, `CAMERA_OCR_ZBE` | Prohibido etiquetar `CAMERA` con subtipos de radar o presentar aviso vocal como *"Radar de velocidad"*. `speed_limit_kmh` debe ser `NULL`. |
| **`CONTROL`** | Punto de inspección policial, control de alcoholemia/drogas, control físico de acceso ZBE, o control de pesaje/ADR. | `CONTROL_POLICE`, `CONTROL_ALCOHOL_DRUGS`, `CONTROL_WEIGHT_ADR`, `CONTROL_ZBE_BOUNDARY` | Prohibido etiquetar como radar o cámara fija. Puede asociarse a un polígono ZBE o punto de inspección temporal con TTL corto. |

---

## 4. Esquema SQL / PostGIS completo (PostgreSQL 16+ / PostGIS 3.4+)

```sql
-- =============================================================================
-- ROADGUARD GPS (España) — Esquema Maestro PostgreSQL 16+ / PostGIS 3.4+
-- Fase de Diseño (Parte 28 / Parte 24)
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- -----------------------------------------------------------------------------
-- 1. TIPOS ENUMERADOS DE DOMINIO Y VERACIDAD
-- -----------------------------------------------------------------------------
CREATE TYPE source_category_enum AS ENUM (
    'OFFICIAL',      -- DGT NAP DATEX II v3.7, SCT, DT-GV, AEMET, BOE/Ordenanzas
    'OPEN_MAP',      -- OpenStreetMap España (ODbL)
    'COMMUNITY',     -- Reportes colaborativos de conductores
    'INFERRED',      -- ROADGUARD PREDICT / Regla genérica RGC (siempre etiquetado)
    'VISUAL_AI'      -- ROAD AI en dispositivo (LiteRT, Fase 5)
);

CREATE TYPE verification_status_enum AS ENUM (
    'VERIFIED',
    'PENDING',
    'DISPUTED',
    'EXPIRED',
    'REJECTED'
);

CREATE TYPE lifecycle_status_enum AS ENUM (
    'ACTIVE',
    'TEMPORARY',
    'INACTIVE',
    'ARCHIVED'
);

CREATE TYPE enforcement_category_enum AS ENUM (
    'RADAR',
    'CAMERA',
    'CONTROL'
);

CREATE TYPE enforcement_subtype_enum AS ENUM (
    -- Subtipos estrictos de RADAR
    'RADAR_FIXED',
    'RADAR_SECTION_START',
    'RADAR_SECTION_END',
    'RADAR_RED_LIGHT',
    'RADAR_MOBILE_REPORTED',
    -- Subtipos estrictos de CAMERA
    'CAMERA_TRAFFIC_DGT',
    'CAMERA_SEATBELT_PHONE',
    'CAMERA_OCR_ZBE',
    -- Subtipos estrictos de CONTROL
    'CONTROL_POLICE',
    'CONTROL_ALCOHOL_DRUGS',
    'CONTROL_WEIGHT_ADR',
    'CONTROL_ZBE_BOUNDARY'
);

CREATE TYPE dgt_env_label_enum AS ENUM ('0', 'ECO', 'C', 'B', 'NONE');
CREATE TYPE vehicle_type_enum AS ENUM ('CAR', 'MOTORCYCLE', 'VAN', 'TRUCK', 'CAMPER');
CREATE TYPE subscription_tier_enum AS ENUM ('FREE', 'PREMIUM', 'PREMIUM_PLUS');

-- -----------------------------------------------------------------------------
-- 2. ENTIDAD 10: FUENTES (data_sources)
-- -----------------------------------------------------------------------------
CREATE TABLE data_sources (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code                VARCHAR(64) NOT NULL UNIQUE, -- ej: 'DGT_NAP_DATEX2', 'SCT_DATEX2', 'DTGV_DATEX2', 'OSM_ES', 'AEMET_CAP', 'COMMUNITY', 'ROAD_AI'
    display_name        VARCHAR(160) NOT NULL,
    source_category     source_category_enum NOT NULL,
    authority_country   CHAR(2) NOT NULL DEFAULT 'ES',
    endpoint_url        TEXT,
    protocol_format     VARCHAR(64) NOT NULL, -- ej: 'DATEX_II_V3_7', 'CAP_V1_2', 'OSM_PBF', 'INTERNAL'
    license_name        VARCHAR(120) NOT NULL, -- ej: 'CC BY 4.0', 'ODbL 1.0', 'DGT Free of charge', 'Ley 18/2015'
    attribution_text    TEXT NOT NULL,
    base_reliability    NUMERIC(4,3) NOT NULL CHECK (base_reliability >= 0.000 AND base_reliability <= 1.000),
    expected_refresh_s  INTEGER CHECK (expected_refresh_s > 0),
    last_successful_at  TIMESTAMPTZ,
    is_active           BOOLEAN NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- -----------------------------------------------------------------------------
-- 3. ENTIDAD 1: USUARIOS (users)
-- -----------------------------------------------------------------------------
CREATE TABLE users (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    external_auth_sub       VARCHAR(255) UNIQUE NOT NULL,
    email_hash              BYTEA UNIQUE, -- SHA-256 opcional para recuperación sin exponer texto plano en índices secundarios
    display_alias           VARCHAR(64) NOT NULL,
    role                    VARCHAR(32) NOT NULL DEFAULT 'driver'
                            CHECK (role IN ('guest', 'driver', 'moderator', 'admin')),
    reputation_score        NUMERIC(4,3) NOT NULL DEFAULT 0.500
                            CHECK (reputation_score >= 0.000 AND reputation_score <= 1.000),
    trust_reports_accepted  INTEGER NOT NULL DEFAULT 0 CHECK (trust_reports_accepted >= 0),
    trust_reports_rejected  INTEGER NOT NULL DEFAULT 0 CHECK (trust_reports_rejected >= 0),
    gdpr_consents           JSONB NOT NULL DEFAULT '{"telemetry_agg": false, "trip_stats": false, "road_ai_meta": false}'::jsonb,
    account_status          VARCHAR(32) NOT NULL DEFAULT 'ACTIVE'
                            CHECK (account_status IN ('ACTIVE', 'SUSPENDED', 'PENDING_ERASURE', 'DELETED')),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at              TIMESTAMPTZ
);

-- -----------------------------------------------------------------------------
-- 4. ENTIDAD 15: CONFIGURACIONES (user_settings)
-- -----------------------------------------------------------------------------
CREATE TABLE user_settings (
    user_id                 UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    language_code           VARCHAR(10) NOT NULL DEFAULT 'es-ES',
    distance_unit           VARCHAR(10) NOT NULL DEFAULT 'METRIC' CHECK (distance_unit IN ('METRIC')),
    alert_audio_mode        VARCHAR(24) NOT NULL DEFAULT 'FULL_VOICE'
                            CHECK (alert_audio_mode IN ('FULL_VOICE', 'CHIMES_ONLY', 'OVERSPEED_ONLY', 'VISUAL_ONLY')),
    bluetooth_channel       VARCHAR(24) NOT NULL DEFAULT 'A2DP_DUCKING'
                            CHECK (bluetooth_channel IN ('A2DP_DUCKING', 'HFP_SCO', 'PHONE_SPEAKER')),
    radar_alert_distance_m  INTEGER NOT NULL DEFAULT 600 CHECK (radar_alert_distance_m BETWEEN 150 AND 2000),
    show_inferred_layers    BOOLEAN NOT NULL DEFAULT TRUE,
    show_generic_rgc_hint   BOOLEAN NOT NULL DEFAULT FALSE, -- Si TRUE, muestra norma RGC etiquetada como inferida cuando falta señal verificada
    road_ai_enabled         BOOLEAN NOT NULL DEFAULT FALSE,
    collect_trip_stats      BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- -----------------------------------------------------------------------------
-- 5. ENTIDAD 16: SUSCRIPCIONES (subscriptions)
-- -----------------------------------------------------------------------------
CREATE TABLE subscriptions (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    tier                    subscription_tier_enum NOT NULL DEFAULT 'FREE',
    store_provider          VARCHAR(32) NOT NULL DEFAULT 'NONE'
                            CHECK (store_provider IN ('NONE', 'GOOGLE_PLAY', 'APPLE_APPSTORE', 'PROMO')),
    external_tx_ref         VARCHAR(255),
    status                  VARCHAR(32) NOT NULL DEFAULT 'ACTIVE'
                            CHECK (status IN ('ACTIVE', 'GRACE_PERIOD', 'CANCELED', 'EXPIRED')),
    started_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    current_period_end      TIMESTAMPTZ,
    grace_until             TIMESTAMPTZ,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_subscriptions_user_status ON subscriptions(user_id, status);

-- -----------------------------------------------------------------------------
-- 6. ENTIDAD 2: VEHÍCULOS (vehicles)
-- -----------------------------------------------------------------------------
CREATE TABLE vehicles (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    alias                   VARCHAR(80) NOT NULL,
    vehicle_type            vehicle_type_enum NOT NULL DEFAULT 'CAR',
    height_cm               INTEGER CHECK (height_cm IS NULL OR height_cm BETWEEN 80 AND 500),
    width_cm                INTEGER CHECK (width_cm IS NULL OR width_cm BETWEEN 50 AND 350),
    length_cm               INTEGER CHECK (length_cm IS NULL OR length_cm BETWEEN 120 AND 2600),
    weight_kg               INTEGER CHECK (weight_kg IS NULL OR weight_kg BETWEEN 100 AND 60000),
    axle_load_kg            INTEGER CHECK (axle_load_kg IS NULL OR axle_load_kg BETWEEN 50 AND 15000),
    adr_hazmat              BOOLEAN NOT NULL DEFAULT FALSE,
    dgt_env_label           dgt_env_label_enum NOT NULL DEFAULT 'NONE',
    is_default              BOOLEAN NOT NULL DEFAULT FALSE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_vehicles_user ON vehicles(user_id);

-- -----------------------------------------------------------------------------
-- 7. ENTIDAD 12: FAVORITOS (favorites)
-- -----------------------------------------------------------------------------
CREATE TABLE favorites (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    label                   VARCHAR(100) NOT NULL,
    category                VARCHAR(32) NOT NULL DEFAULT 'CUSTOM'
                            CHECK (category IN ('HOME', 'WORK', 'CHARGING', 'PARKING', 'CUSTOM')),
    address_text            TEXT,
    geom_point              geometry(Point, 4326) NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_favorites_geom ON favorites USING GIST (geom_point);
CREATE INDEX idx_favorites_user ON favorites(user_id);

-- -----------------------------------------------------------------------------
-- 8. ENTIDAD 3: RUTAS (routes)
-- -----------------------------------------------------------------------------
CREATE TABLE routes (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID REFERENCES users(id) ON DELETE SET NULL,
    vehicle_id              UUID REFERENCES vehicles(id) ON DELETE SET NULL,
    routing_engine          VARCHAR(32) NOT NULL CHECK (routing_engine IN ('VALHALLA_SERVER', 'VALHALLA_OFFLINE', 'GRAPHHOPPER_OFFLINE')),
    profile_mode            VARCHAR(32) NOT NULL CHECK (profile_mode IN ('FASTEST', 'SHORTEST', 'ECONOMIC', 'NO_TOLLS', 'TRUCK_SAFE')),
    preference_flags        JSONB NOT NULL DEFAULT '{}'::jsonb,
    origin_geom             geometry(Point, 4326) NOT NULL,
    destination_geom        geometry(Point, 4326) NOT NULL,
    geom_line               geometry(LineString, 4326) NOT NULL,
    distance_m              INTEGER NOT NULL CHECK (distance_m >= 0),
    duration_s              INTEGER NOT NULL CHECK (duration_s >= 0),
    toll_estimated          BOOLEAN NOT NULL DEFAULT FALSE,
    zbe_warnings            JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_routes_geom_line ON routes USING GIST (geom_line);
CREATE INDEX idx_routes_user_created ON routes(user_id, created_at DESC);

-- -----------------------------------------------------------------------------
-- 9. ENTIDAD 4: TRAYECTOS (trips)
-- -----------------------------------------------------------------------------
CREATE TABLE trips (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID REFERENCES users(id) ON DELETE SET NULL,
    vehicle_id              UUID REFERENCES vehicles(id) ON DELETE SET NULL,
    route_id                UUID REFERENCES routes(id) ON DELETE SET NULL,
    started_at              TIMESTAMPTZ NOT NULL,
    ended_at                TIMESTAMPTZ,
    is_anonymized           BOOLEAN NOT NULL DEFAULT FALSE,
    -- Traza recortada en inicio/fin (p.ej. 300m) para privacidad si el usuario activa historial
    trimmed_path_geom       geometry(LineString, 4326),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (ended_at IS NULL OR ended_at >= started_at)
);

CREATE INDEX idx_trips_path_geom ON trips USING GIST (trimmed_path_geom);
CREATE INDEX idx_trips_user_started ON trips(user_id, started_at DESC);

-- -----------------------------------------------------------------------------
-- 10. ENTIDAD 11: ESTADÍSTICAS (trip_statistics)
-- -----------------------------------------------------------------------------
CREATE TABLE trip_statistics (
    id                              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    trip_id                         UUID NOT NULL UNIQUE REFERENCES trips(id) ON DELETE CASCADE,
    user_id                         UUID REFERENCES users(id) ON DELETE SET NULL,
    distance_m                      INTEGER NOT NULL CHECK (distance_m >= 0),
    duration_s                      INTEGER NOT NULL CHECK (duration_s >= 0),
    avg_speed_kmh                   NUMERIC(5,2) NOT NULL CHECK (avg_speed_kmh >= 0),
    verified_limit_compliance_pct   NUMERIC(5,2) CHECK (verified_limit_compliance_pct BETWEEN 0 AND 100),
    verified_limit_coverage_pct     NUMERIC(5,2) CHECK (verified_limit_coverage_pct BETWEEN 0 AND 100), -- % del trayecto con límite verificado real (Regla RV-01)
    alerts_encountered              INTEGER NOT NULL DEFAULT 0 CHECK (alerts_encountered >= 0),
    created_at                      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_trip_stats_user ON trip_statistics(user_id, created_at DESC);

-- -----------------------------------------------------------------------------
-- 11. ENTIDAD 5: SEÑALES (traffic_signs)
-- -----------------------------------------------------------------------------
CREATE TABLE traffic_signs (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               UUID NOT NULL REFERENCES data_sources(id),
    source_category         source_category_enum NOT NULL,
    external_ref_id         VARCHAR(128), -- p.ej. 'osm:node/123456789' o 'roadai:evt:...'
    es_sign_code            VARCHAR(40) NOT NULL, -- p.ej. 'ES:R-301:100', 'ES:R-100', 'ES:P-18', 'ES:S-17', 'OSM:STOP'
    sign_family             VARCHAR(32) NOT NULL CHECK (sign_family IN ('SPEED_LIMIT', 'PROHIBITION', 'WARNING', 'PRIORITY', 'INDICATION', 'OBLIGATION')),
    osm_highway_tag         VARCHAR(40), -- 'stop', 'give_way', 'crossing', 'traffic_signals'
    maxspeed_kmh            SMALLINT CHECK (maxspeed_kmh IS NULL OR maxspeed_kmh BETWEEN 5 AND 130),
    speed_limit_origin      VARCHAR(32) NOT NULL DEFAULT 'NONE'
                            CHECK (speed_limit_origin IN ('NONE', 'VERIFIED_SIGN', 'OSM_MAXSPEED', 'OFFICIAL_VARIABLE', 'VISUAL_AI_CANDIDATE')),
    conditional_rule        TEXT, -- ej: 'Mo-Fr 08:00-09:30' o 'wet'
    road_way_ref            VARCHAR(64), -- ej: 'A-6', 'M-30'
    bearing_deg             SMALLINT CHECK (bearing_deg IS NULL OR bearing_deg BETWEEN 0 AND 359),
    direction_tolerance_deg SMALLINT NOT NULL DEFAULT 45 CHECK (direction_tolerance_deg BETWEEN 5 AND 180),
    valid_from              TIMESTAMPTZ,
    valid_to                TIMESTAMPTZ,
    source_updated_at       TIMESTAMPTZ NOT NULL,
    ingested_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    verified_at             TIMESTAMPTZ,
    verification_status     verification_status_enum NOT NULL DEFAULT 'PENDING',
    lifecycle_status        lifecycle_status_enum NOT NULL DEFAULT 'ACTIVE',
    confidence_score        NUMERIC(4,3) NOT NULL CHECK (confidence_score >= 0.000 AND confidence_score <= 1.000),
    confidence_breakdown    JSONB NOT NULL,
    version                 INTEGER NOT NULL DEFAULT 1,
    geom_point              geometry(Point, 4326) NOT NULL,
    CONSTRAINT chk_sign_limit_truth CHECK (
        (maxspeed_kmh IS NULL) OR (speed_limit_origin <> 'NONE')
    )
);

CREATE INDEX idx_traffic_signs_geom ON traffic_signs USING GIST (geom_point);
CREATE INDEX idx_traffic_signs_code ON traffic_signs(es_sign_code);
CREATE INDEX idx_traffic_signs_active ON traffic_signs(lifecycle_status, verification_status, confidence_score);
CREATE UNIQUE INDEX uq_traffic_signs_source_ext ON traffic_signs(source_id, external_ref_id) WHERE external_ref_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 12. ENTIDAD 6: RADARES, CÁMARAS Y CONTROLES (enforcement_points)
-- Diferencia estricta entre RADAR, CAMERA y CONTROL garantizada a nivel de tabla
-- -----------------------------------------------------------------------------
CREATE TABLE enforcement_points (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               UUID NOT NULL REFERENCES data_sources(id),
    source_category         source_category_enum NOT NULL,
    external_ref_id         VARCHAR(128), -- ID oficial DGT/SCT/DT-GV o celda comunitaria
    device_category         enforcement_category_enum NOT NULL,
    device_subtype          enforcement_subtype_enum NOT NULL,
    paired_point_id         UUID REFERENCES enforcement_points(id) ON DELETE SET NULL, -- Enlace entrada <-> salida en radares de tramo
    is_invive_zone          BOOLEAN NOT NULL DEFAULT FALSE,
    road_code               VARCHAR(32), -- ej: 'AP-7', 'A-2', 'N-340'
    kilometer_point_km      NUMERIC(7,3),
    speed_limit_kmh         SMALLINT CHECK (speed_limit_kmh IS NULL OR speed_limit_kmh BETWEEN 10 AND 130),
    bearing_deg             SMALLINT CHECK (bearing_deg IS NULL OR bearing_deg BETWEEN 0 AND 359),
    direction_tolerance_deg SMALLINT NOT NULL DEFAULT 40 CHECK (direction_tolerance_deg BETWEEN 5 AND 180),
    camera_purpose_note     VARCHAR(160), -- Solo aplicable cuando device_category = 'CAMERA' (ej. control cinturón/móvil o vigilancia tráfico)
    control_scope_note      VARCHAR(160), -- Solo aplicable cuando device_category = 'CONTROL' (ej. ZBE acceso o control documental)
    valid_from              TIMESTAMPTZ,
    valid_to                TIMESTAMPTZ,
    source_updated_at       TIMESTAMPTZ NOT NULL,
    ingested_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    verified_at             TIMESTAMPTZ,
    verification_status     verification_status_enum NOT NULL DEFAULT 'PENDING',
    lifecycle_status        lifecycle_status_enum NOT NULL DEFAULT 'ACTIVE',
    confidence_score        NUMERIC(4,3) NOT NULL CHECK (confidence_score >= 0.000 AND confidence_score <= 1.000),
    confidence_breakdown    JSONB NOT NULL,
    version                 INTEGER NOT NULL DEFAULT 1,
    geom_point              geometry(Point, 4326) NOT NULL,
    section_geom            geometry(LineString, 4326), -- Tramo para RADAR_SECTION_* o INVIVE

    -- Restricción dura: impide mezclar semánticas de Radar, Cámara y Control
    CONSTRAINT chk_strict_enforcement_taxonomy CHECK (
        (
            device_category = 'RADAR'
            AND device_subtype IN ('RADAR_FIXED', 'RADAR_SECTION_START', 'RADAR_SECTION_END', 'RADAR_RED_LIGHT', 'RADAR_MOBILE_REPORTED')
            AND camera_purpose_note IS NULL
            AND control_scope_note IS NULL
        )
        OR (
            device_category = 'CAMERA'
            AND device_subtype IN ('CAMERA_TRAFFIC_DGT', 'CAMERA_SEATBELT_PHONE', 'CAMERA_OCR_ZBE')
            AND speed_limit_kmh IS NULL
            AND section_geom IS NULL
            AND control_scope_note IS NULL
        )
        OR (
            device_category = 'CONTROL'
            AND device_subtype IN ('CONTROL_POLICE', 'CONTROL_ALCOHOL_DRUGS', 'CONTROL_WEIGHT_ADR', 'CONTROL_ZBE_BOUNDARY')
            AND speed_limit_kmh IS NULL
            AND camera_purpose_note IS NULL
        )
    )
);

CREATE INDEX idx_enforcement_geom_point ON enforcement_points USING GIST (geom_point);
CREATE INDEX idx_enforcement_section_geom ON enforcement_points USING GIST (section_geom);
CREATE INDEX idx_enforcement_category_status ON enforcement_points(device_category, lifecycle_status, verification_status);
CREATE UNIQUE INDEX uq_enforcement_source_ext ON enforcement_points(source_id, external_ref_id) WHERE external_ref_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 13. ENTIDAD 7: INCIDENCIAS (incidents)
-- -----------------------------------------------------------------------------
CREATE TABLE incidents (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               UUID NOT NULL REFERENCES data_sources(id),
    source_category         source_category_enum NOT NULL,
    external_ref_id         VARCHAR(160), -- situationRecord id en DATEX II v3.7 o identifier en AEMET CAP
    incident_type           VARCHAR(48) NOT NULL CHECK (incident_type IN (
        'ACCIDENT', 'ROADWORK', 'CONGESTION', 'OBSTACLE', 'WRONG_WAY_DRIVER',
        'ROAD_CLOSURE', 'WEATHER_AEMET', 'PMV_WARNING', 'ZBE_RESTRICTION', 'OTHER_SRTI'
    )),
    severity                VARCHAR(24) NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    title_es                VARCHAR(180) NOT NULL,
    description_es          TEXT,
    road_code               VARCHAR(32),
    affected_direction      VARCHAR(24) CHECK (affected_direction IN ('BOTH', 'POSITIVE_PK', 'NEGATIVE_PK', 'UNKNOWN')),
    aemet_level             VARCHAR(16) CHECK (aemet_level IS NULL OR aemet_level IN ('GREEN', 'YELLOW', 'ORANGE', 'RED')),
    zbe_min_dgt_label       dgt_env_label_enum,
    valid_from              TIMESTAMPTZ NOT NULL,
    valid_to                TIMESTAMPTZ,
    source_updated_at       TIMESTAMPTZ NOT NULL,
    ingested_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    verified_at             TIMESTAMPTZ,
    verification_status     verification_status_enum NOT NULL DEFAULT 'PENDING',
    lifecycle_status        lifecycle_status_enum NOT NULL DEFAULT 'ACTIVE',
    confidence_score        NUMERIC(4,3) NOT NULL CHECK (confidence_score >= 0.000 AND confidence_score <= 1.000),
    confidence_breakdown    JSONB NOT NULL,
    version                 INTEGER NOT NULL DEFAULT 1,
    geom_point              geometry(Point, 4326) NOT NULL,
    area_geom               geometry(MultiPolygon, 4326) -- ZBE o área de aviso CAP AEMET
);

CREATE INDEX idx_incidents_geom_point ON incidents USING GIST (geom_point);
CREATE INDEX idx_incidents_area_geom ON incidents USING GIST (area_geom);
CREATE INDEX idx_incidents_active_valid ON incidents(lifecycle_status, verification_status, valid_to);
CREATE UNIQUE INDEX uq_incidents_source_ext ON incidents(source_id, external_ref_id) WHERE external_ref_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 14. ENTIDAD 8: REPORTES COMUNITARIOS (community_reports)
-- -----------------------------------------------------------------------------
CREATE TABLE community_reports (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID REFERENCES users(id) ON DELETE SET NULL,
    idempotency_key         VARCHAR(128) NOT NULL UNIQUE,
    report_category         VARCHAR(48) NOT NULL CHECK (report_category IN (
        'MOBILE_RADAR', 'POLICE_CONTROL', 'ACCIDENT', 'ROADWORK', 'CONGESTION',
        'OBSTACLE', 'SIGN_DISCREPANCY', 'CAMERA_REPORT'
    )),
    target_device_category  enforcement_category_enum, -- Si aplica a RADAR/CAMERA/CONTROL
    proposed_maxspeed_kmh   SMALLINT CHECK (proposed_maxspeed_kmh IS NULL OR proposed_maxspeed_kmh BETWEEN 10 AND 130),
    bearing_deg             SMALLINT CHECK (bearing_deg IS NULL OR bearing_deg BETWEEN 0 AND 359),
    reporter_speed_kmh      NUMERIC(5,2) CHECK (reporter_speed_kmh IS NULL OR reporter_speed_kmh >= 0),
    note_es                 VARCHAR(240),
    moderation_status       VARCHAR(32) NOT NULL DEFAULT 'OPEN'
                            CHECK (moderation_status IN ('OPEN', 'PROMOTED', 'MERGED', 'REJECTED_ABUSE', 'EXPIRED')),
    promoted_incident_id    UUID REFERENCES incidents(id) ON DELETE SET NULL,
    promoted_enforcement_id UUID REFERENCES enforcement_points(id) ON DELETE SET NULL,
    geom_point              geometry(Point, 4326) NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at              TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_community_reports_geom ON community_reports USING GIST (geom_point);
CREATE INDEX idx_community_reports_user ON community_reports(user_id, created_at DESC);

-- -----------------------------------------------------------------------------
-- 15. ENTIDAD 9: CONFIRMACIONES (report_confirmations)
-- -----------------------------------------------------------------------------
CREATE TABLE report_confirmations (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID REFERENCES users(id) ON DELETE SET NULL,
    idempotency_key         VARCHAR(128) NOT NULL UNIQUE,
    target_type             VARCHAR(32) NOT NULL CHECK (target_type IN ('COMMUNITY_REPORT', 'INCIDENT', 'TRAFFIC_SIGN', 'ENFORCEMENT_POINT')),
    target_id               UUID NOT NULL,
    vote                    VARCHAR(32) NOT NULL CHECK (vote IN ('STILL_PRESENT', 'RESOLVED', 'INCORRECT_LOCATION', 'WRONG_TYPE')),
    distance_to_target_m    INTEGER NOT NULL CHECK (distance_to_target_m >= 0),
    user_weight             NUMERIC(4,3) NOT NULL CHECK (user_weight >= 0.000 AND user_weight <= 1.000),
    voter_geom              geometry(Point, 4326) NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_confirmations_target ON report_confirmations(target_type, target_id, created_at DESC);
CREATE INDEX idx_confirmations_geom ON report_confirmations USING GIST (voter_geom);
CREATE UNIQUE INDEX uq_confirmation_user_target ON report_confirmations(user_id, target_type, target_id) WHERE user_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 16. ENTIDAD 13: MAPAS OFFLINE (offline_map_regions)
-- -----------------------------------------------------------------------------
CREATE TABLE offline_map_regions (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               UUID NOT NULL REFERENCES data_sources(id),
    region_code             VARCHAR(32) NOT NULL, -- ISO 3166-2:ES ej: 'ES-MD', 'ES-CT', 'ES-PV', 'ES-ALL'
    name_es                 VARCHAR(120) NOT NULL,
    package_version         VARCHAR(32) NOT NULL,
    includes_routing_tiles  BOOLEAN NOT NULL DEFAULT TRUE,
    includes_vector_tiles   BOOLEAN NOT NULL DEFAULT TRUE,
    includes_signs_sqlite   BOOLEAN NOT NULL DEFAULT TRUE,
    size_bytes              BIGINT NOT NULL CHECK (size_bytes > 0),
    sha256_checksum         CHAR(64) NOT NULL,
    download_url            TEXT NOT NULL,
    published_at            TIMESTAMPTZ NOT NULL,
    recommended_refresh_at  TIMESTAMPTZ NOT NULL,
    is_active               BOOLEAN NOT NULL DEFAULT TRUE,
    boundary_geom           geometry(MultiPolygon, 4326) NOT NULL
);

CREATE INDEX idx_offline_regions_geom ON offline_map_regions USING GIST (boundary_geom);
CREATE UNIQUE INDEX uq_offline_region_version ON offline_map_regions(region_code, package_version);

-- -----------------------------------------------------------------------------
-- 17. ENTIDAD 14: ALERTAS (alert_events)
-- -----------------------------------------------------------------------------
CREATE TABLE alert_events (
    id                          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    trip_id                     UUID REFERENCES trips(id) ON DELETE CASCADE,
    target_type                 VARCHAR(32) NOT NULL CHECK (target_type IN ('ENFORCEMENT_POINT', 'TRAFFIC_SIGN', 'INCIDENT', 'PREDICTIVE_RISK')),
    target_id                   UUID NOT NULL,
    priority_level              SMALLINT NOT NULL CHECK (priority_level BETWEEN 1 AND 4),
    source_category_snapshot    source_category_enum NOT NULL,
    confidence_snapshot         NUMERIC(4,3) NOT NULL CHECK (confidence_snapshot >= 0.000 AND confidence_snapshot <= 1.000),
    was_overspeed               BOOLEAN NOT NULL DEFAULT FALSE,
    delivery_channel            VARCHAR(24) NOT NULL CHECK (delivery_channel IN ('HUD_VOICE', 'HUD_VISUAL', 'ANDROID_AUTO', 'CARPLAY')),
    triggered_at                TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    trigger_geom                geometry(Point, 4326) NOT NULL
);

CREATE INDEX idx_alert_events_geom ON alert_events USING GIST (trigger_geom);
CREATE INDEX idx_alert_events_trip ON alert_events(trip_id, triggered_at DESC);

-- -----------------------------------------------------------------------------
-- 18. TABLA TRANSVERSAL DE AUDITORÍA E HISTORIAL (entity_change_history)
-- -----------------------------------------------------------------------------
CREATE TABLE entity_change_history (
    id                  BIGSERIAL PRIMARY KEY,
    entity_type         VARCHAR(32) NOT NULL CHECK (entity_type IN ('TRAFFIC_SIGN', 'ENFORCEMENT_POINT', 'INCIDENT')),
    entity_id           UUID NOT NULL,
    version             INTEGER NOT NULL,
    change_reason       VARCHAR(64) NOT NULL, -- 'INGEST_UPDATE', 'COMMUNITY_VOTE', 'TRUST_RECALC', 'MODERATOR_EDIT', 'TTL_EXPIRED'
    previous_status     verification_status_enum,
    new_status          verification_status_enum NOT NULL,
    previous_confidence NUMERIC(4,3),
    new_confidence      NUMERIC(4,3) NOT NULL,
    actor_type          VARCHAR(32) NOT NULL CHECK (actor_type IN ('INGESTION_JOB', 'TRUST_ENGINE', 'MODERATOR', 'SYSTEM_TTL')),
    diff_payload        JSONB NOT NULL,
    changed_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_entity_history_lookup ON entity_change_history(entity_type, entity_id, version DESC);
```

---

## 5. Ejemplo controlado de validación de taxonomía (Dataset de prueba sintético)

> **Aviso de veracidad:** Los registros mostrados a continuación constituyen exclusivamente un **dataset de prueba sintético/controlado** con coordenadas de laboratorio para demostrar la diferenciación estricta `RADAR` / `CAMERA` / `CONTROL` en PostgreSQL. **No representan ubicaciones reales de radares o cámaras en España.**

```sql
-- =============================================================================
-- DATASET DE PRUEBA SINTÉTICO / CONTROLADO (SOLO LABORATORIO / QA)
-- =============================================================================
INSERT INTO data_sources (id, code, display_name, source_category, protocol_format, license_name, attribution_text, base_reliability)
VALUES (
    '11111111-1111-4111-8111-111111111111',
    'SYNTHETIC_QA_DGT',
    'Fuente de Prueba Sintética DGT',
    'OFFICIAL',
    'DATEX_II_V3_7',
    'QA-SYNTHETIC',
    'Dataset sintético de pruebas (no real)',
    0.950
);

-- Registro A válido: RADAR fijo con límite de velocidad explícito
INSERT INTO enforcement_points (
    source_id, source_category, external_ref_id, device_category, device_subtype,
    road_code, speed_limit_kmh, bearing_deg, source_updated_at, verification_status,
    lifecycle_status, confidence_score, confidence_breakdown, geom_point
) VALUES (
    '11111111-1111-4111-8111-111111111111', 'OFFICIAL', 'QA-RAD-001', 'RADAR', 'RADAR_FIXED',
    'QA-1', 100, 90, NOW(), 'VERIFIED', 'ACTIVE', 0.960,
    '{"source":0.95,"age":1.0,"confirmations":0.8,"map":1.0,"direction":1.0,"validity":1.0,"history":1.0}'::jsonb,
    ST_SetSRID(ST_MakePoint(-3.700000, 40.400000), 4326)
);

-- Registro B válido: CAMERA de control de cinturón/móvil (sin speed_limit_kmh)
INSERT INTO enforcement_points (
    source_id, source_category, external_ref_id, device_category, device_subtype,
    road_code, bearing_deg, camera_purpose_note, source_updated_at, verification_status,
    lifecycle_status, confidence_score, confidence_breakdown, geom_point
) VALUES (
    '11111111-1111-4111-8111-111111111111', 'OFFICIAL', 'QA-CAM-001', 'CAMERA', 'CAMERA_SEATBELT_PHONE',
    'QA-1', 90, 'Control automatizado de cinturón y teléfono móvil', NOW(), 'VERIFIED', 'ACTIVE', 0.940,
    '{"source":0.95,"age":0.98,"confirmations":0.75,"map":1.0,"direction":1.0,"validity":1.0,"history":1.0}'::jsonb,
    ST_SetSRID(ST_MakePoint(-3.705000, 40.401000), 4326)
);

-- Registro C inválido (DEBE FALLAR por chk_strict_enforcement_taxonomy):
-- Intento de registrar una cámara de cinturón bajo device_category = 'RADAR'
-- Resultado esperado en PostgreSQL: ERROR: new row violates check constraint "chk_strict_enforcement_taxonomy"
```
