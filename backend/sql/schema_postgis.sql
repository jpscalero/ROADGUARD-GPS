-- =============================================================================
-- ROADGUARD GPS (España) — Esquema Maestro PostgreSQL 16+ / PostGIS 3.4+
-- Fase 1 (coherente con docs/04_modelo_datos.md y cumplimiento legal Art. 36.23 LO 4/2015)
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- -----------------------------------------------------------------------------
-- 1. TIPOS ENUMERADOS DE DOMINIO Y VERACIDAD
-- -----------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'source_category_enum') THEN
        CREATE TYPE source_category_enum AS ENUM (
            'OFFICIAL',      -- DGT NAP DATEX II v3.7, SCT, DT-GV, AEMET, BOE/Ordenanzas
            'OPEN_MAP',      -- OpenStreetMap España (ODbL)
            'COMMUNITY',     -- Reportes colaborativos de conductores
            'INFERRED',      -- ROADGUARD PREDICT / Regla genérica RGC (siempre etiquetado)
            'VISUAL_AI'      -- ROAD AI en dispositivo (LiteRT, Fase 5)
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'verification_status_enum') THEN
        CREATE TYPE verification_status_enum AS ENUM (
            'VERIFIED',
            'PENDING',
            'DISPUTED',
            'EXPIRED',
            'REJECTED'
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'lifecycle_status_enum') THEN
        CREATE TYPE lifecycle_status_enum AS ENUM (
            'ACTIVE',
            'TEMPORARY',
            'INACTIVE',
            'ARCHIVED'
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'enforcement_category_enum') THEN
        CREATE TYPE enforcement_category_enum AS ENUM (
            'RADAR',
            'CAMERA',
            'CONTROL'
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'enforcement_subtype_enum') THEN
        CREATE TYPE enforcement_subtype_enum AS ENUM (
            'RADAR_FIXED',
            'RADAR_SECTION_START',
            'RADAR_SECTION_END',
            'RADAR_RED_LIGHT',
            'RADAR_MOBILE_REPORTED',
            'CAMERA_TRAFFIC_DGT',
            'CAMERA_SEATBELT_PHONE',
            'CAMERA_OCR_ZBE',
            'CONTROL_ZBE_BOUNDARY',
            'CONTROL_WEIGHT_ADR'
        );
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'dgt_env_label_enum') THEN
        CREATE TYPE dgt_env_label_enum AS ENUM ('0', 'ECO', 'C', 'B', 'NONE');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'vehicle_type_enum') THEN
        CREATE TYPE vehicle_type_enum AS ENUM ('CAR', 'MOTORCYCLE', 'VAN', 'TRUCK', 'CAMPER');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'subscription_tier_enum') THEN
        CREATE TYPE subscription_tier_enum AS ENUM ('FREE', 'PREMIUM', 'PREMIUM_PLUS');
    END IF;
END$$;

-- -----------------------------------------------------------------------------
-- 2. ENTIDAD 10: FUENTES (data_sources)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS data_sources (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code                VARCHAR(64) NOT NULL UNIQUE,
    display_name        VARCHAR(160) NOT NULL,
    source_category     source_category_enum NOT NULL,
    authority_country   CHAR(2) NOT NULL DEFAULT 'ES',
    endpoint_url        TEXT,
    protocol_format     VARCHAR(64) NOT NULL,
    license_name        VARCHAR(120) NOT NULL,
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
CREATE TABLE IF NOT EXISTS users (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    external_auth_sub       VARCHAR(255) UNIQUE NOT NULL,
    email_hash              BYTEA UNIQUE,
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
CREATE TABLE IF NOT EXISTS user_settings (
    user_id                 UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    language_code           VARCHAR(10) NOT NULL DEFAULT 'es-ES',
    distance_unit           VARCHAR(10) NOT NULL DEFAULT 'METRIC' CHECK (distance_unit IN ('METRIC')),
    alert_audio_mode        VARCHAR(24) NOT NULL DEFAULT 'FULL_VOICE'
                            CHECK (alert_audio_mode IN ('FULL_VOICE', 'CHIMES_ONLY', 'OVERSPEED_ONLY', 'VISUAL_ONLY')),
    bluetooth_channel       VARCHAR(24) NOT NULL DEFAULT 'A2DP_DUCKING'
                            CHECK (bluetooth_channel IN ('A2DP_DUCKING', 'HFP_SCO', 'PHONE_SPEAKER')),
    speed_margin_kmh        SMALLINT NOT NULL DEFAULT 0 CHECK (speed_margin_kmh IN (0, 3, 5, 10, 15)),
    radar_alert_distance_m  INTEGER NOT NULL DEFAULT 600 CHECK (radar_alert_distance_m BETWEEN 150 AND 2000),
    show_inferred_layers    BOOLEAN NOT NULL DEFAULT TRUE,
    show_generic_rgc_hint   BOOLEAN NOT NULL DEFAULT FALSE,
    road_ai_enabled         BOOLEAN NOT NULL DEFAULT FALSE,
    collect_trip_stats      BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- -----------------------------------------------------------------------------
-- 5. ENTIDAD 16: SUSCRIPCIONES (subscriptions)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS subscriptions (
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

CREATE INDEX IF NOT EXISTS idx_subscriptions_user_status ON subscriptions(user_id, status);

-- -----------------------------------------------------------------------------
-- 6. ENTIDAD 2: VEHÍCULOS (vehicles)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS vehicles (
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

CREATE INDEX IF NOT EXISTS idx_vehicles_user ON vehicles(user_id);

-- -----------------------------------------------------------------------------
-- 7. ENTIDAD 12: FAVORITOS (favorites)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS favorites (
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

CREATE INDEX IF NOT EXISTS idx_favorites_geom ON favorites USING GIST (geom_point);
CREATE INDEX IF NOT EXISTS idx_favorites_user ON favorites(user_id);

-- -----------------------------------------------------------------------------
-- 8. ENTIDAD 3: RUTAS (routes)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS routes (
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

CREATE INDEX IF NOT EXISTS idx_routes_geom_line ON routes USING GIST (geom_line);
CREATE INDEX IF NOT EXISTS idx_routes_user_created ON routes(user_id, created_at DESC);

-- -----------------------------------------------------------------------------
-- 9. ENTIDAD 4: TRAYECTOS (trips)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS trips (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID REFERENCES users(id) ON DELETE SET NULL,
    vehicle_id              UUID REFERENCES vehicles(id) ON DELETE SET NULL,
    route_id                UUID REFERENCES routes(id) ON DELETE SET NULL,
    started_at              TIMESTAMPTZ NOT NULL,
    ended_at                TIMESTAMPTZ,
    is_anonymized           BOOLEAN NOT NULL DEFAULT FALSE,
    trimmed_path_geom       geometry(LineString, 4326),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (ended_at IS NULL OR ended_at >= started_at)
);

CREATE INDEX IF NOT EXISTS idx_trips_path_geom ON trips USING GIST (trimmed_path_geom);
CREATE INDEX IF NOT EXISTS idx_trips_user_started ON trips(user_id, started_at DESC);

-- -----------------------------------------------------------------------------
-- 10. ENTIDAD 11: ESTADÍSTICAS (trip_statistics)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS trip_statistics (
    id                              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    trip_id                         UUID NOT NULL UNIQUE REFERENCES trips(id) ON DELETE CASCADE,
    user_id                         UUID REFERENCES users(id) ON DELETE SET NULL,
    distance_m                      INTEGER NOT NULL CHECK (distance_m >= 0),
    duration_s                      INTEGER NOT NULL CHECK (duration_s >= 0),
    avg_speed_kmh                   NUMERIC(5,2) NOT NULL CHECK (avg_speed_kmh >= 0),
    verified_limit_compliance_pct   NUMERIC(5,2) CHECK (verified_limit_compliance_pct BETWEEN 0 AND 100),
    verified_limit_coverage_pct     NUMERIC(5,2) CHECK (verified_limit_coverage_pct BETWEEN 0 AND 100),
    alerts_encountered              INTEGER NOT NULL DEFAULT 0 CHECK (alerts_encountered >= 0),
    created_at                      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_trip_stats_user ON trip_statistics(user_id, created_at DESC);

-- -----------------------------------------------------------------------------
-- 11. ENTIDAD 5: SEÑALES (traffic_signs)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS traffic_signs (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               UUID NOT NULL REFERENCES data_sources(id),
    source_category         source_category_enum NOT NULL,
    external_ref_id         VARCHAR(128),
    es_sign_code            VARCHAR(40) NOT NULL,
    sign_family             VARCHAR(32) NOT NULL CHECK (sign_family IN (
        'SPEED_LIMIT', 'PROHIBITION', 'WARNING', 'PRIORITY', 'INDICATION',
        'OBLIGATION', 'PEDESTRIAN', 'TRAFFIC_LIGHT', 'OTHER'
    )),
    osm_highway_tag         VARCHAR(40),
    maxspeed_kmh            SMALLINT CHECK (maxspeed_kmh IS NULL OR maxspeed_kmh BETWEEN 5 AND 130),
    speed_limit_kind        VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN'
                            CHECK (speed_limit_kind IN ('GENERAL', 'SPECIFIC', 'TEMPORARY', 'VARIABLE', 'UNKNOWN')),
    conditional_rule        TEXT,
    road_way_ref            VARCHAR(64),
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
        (maxspeed_kmh IS NULL AND speed_limit_kind = 'UNKNOWN')
        OR (maxspeed_kmh IS NOT NULL AND speed_limit_kind <> 'UNKNOWN')
        OR (sign_family <> 'SPEED_LIMIT' AND maxspeed_kmh IS NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_traffic_signs_geom ON traffic_signs USING GIST (geom_point);
CREATE INDEX IF NOT EXISTS idx_traffic_signs_code ON traffic_signs(es_sign_code);
CREATE INDEX IF NOT EXISTS idx_traffic_signs_active ON traffic_signs(lifecycle_status, verification_status, confidence_score);
CREATE UNIQUE INDEX IF NOT EXISTS uq_traffic_signs_source_ext ON traffic_signs(source_id, external_ref_id) WHERE external_ref_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 12. ENTIDAD 6: RADARES, CÁMARAS Y CONTROLES (enforcement_points)
-- Diferencia estricta entre RADAR, CAMERA y CONTROL
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS enforcement_points (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               UUID NOT NULL REFERENCES data_sources(id),
    source_category         source_category_enum NOT NULL,
    external_ref_id         VARCHAR(128),
    device_category         enforcement_category_enum NOT NULL,
    device_subtype          enforcement_subtype_enum NOT NULL,
    paired_point_id         UUID REFERENCES enforcement_points(id) ON DELETE SET NULL,
    is_invive_zone          BOOLEAN NOT NULL DEFAULT FALSE,
    road_code               VARCHAR(32),
    kilometer_point_km      NUMERIC(7,3),
    speed_limit_kmh         SMALLINT CHECK (speed_limit_kmh IS NULL OR speed_limit_kmh BETWEEN 10 AND 130),
    bearing_deg             SMALLINT CHECK (bearing_deg IS NULL OR bearing_deg BETWEEN 0 AND 359),
    direction_tolerance_deg SMALLINT NOT NULL DEFAULT 40 CHECK (direction_tolerance_deg BETWEEN 5 AND 180),
    camera_purpose_note     VARCHAR(160),
    control_scope_note      VARCHAR(160),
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
    section_geom            geometry(LineString, 4326),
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
            AND device_subtype IN ('CONTROL_ZBE_BOUNDARY', 'CONTROL_WEIGHT_ADR')
            AND speed_limit_kmh IS NULL
            AND camera_purpose_note IS NULL
        )
    )
);

CREATE INDEX IF NOT EXISTS idx_enforcement_geom_point ON enforcement_points USING GIST (geom_point);
CREATE INDEX IF NOT EXISTS idx_enforcement_section_geom ON enforcement_points USING GIST (section_geom);
CREATE INDEX IF NOT EXISTS idx_enforcement_category_status ON enforcement_points(device_category, lifecycle_status, verification_status);
CREATE UNIQUE INDEX IF NOT EXISTS uq_enforcement_source_ext ON enforcement_points(source_id, external_ref_id) WHERE external_ref_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 13. ENTIDAD 7: INCIDENCIAS (incidents)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS incidents (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               UUID NOT NULL REFERENCES data_sources(id),
    source_category         source_category_enum NOT NULL,
    external_ref_id         VARCHAR(160),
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
    area_geom               geometry(MultiPolygon, 4326)
);

CREATE INDEX IF NOT EXISTS idx_incidents_geom_point ON incidents USING GIST (geom_point);
CREATE INDEX IF NOT EXISTS idx_incidents_area_geom ON incidents USING GIST (area_geom);
CREATE INDEX IF NOT EXISTS idx_incidents_active_valid ON incidents(lifecycle_status, verification_status, valid_to);
CREATE UNIQUE INDEX IF NOT EXISTS uq_incidents_source_ext ON incidents(source_id, external_ref_id) WHERE external_ref_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 14. ENTIDAD 8: REPORTES COMUNITARIOS (community_reports)
-- Bloqueo legal estricto de controles policiales, alcohol o drogas (LO 4/2015)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS community_reports (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID REFERENCES users(id) ON DELETE SET NULL,
    idempotency_key         VARCHAR(128) NOT NULL UNIQUE,
    report_category         VARCHAR(48) NOT NULL CHECK (report_category IN (
        'MOBILE_RADAR', 'ACCIDENT', 'ROADWORK', 'CONGESTION',
        'OBSTACLE', 'SIGN_DISCREPANCY', 'WEATHER_HAZARD'
    )),
    target_device_category  enforcement_category_enum,
    proposed_maxspeed_kmh   SMALLINT CHECK (proposed_maxspeed_kmh IS NULL OR proposed_maxspeed_kmh BETWEEN 10 AND 130),
    bearing_deg             SMALLINT CHECK (bearing_deg IS NULL OR bearing_deg BETWEEN 0 AND 359),
    reporter_speed_kmh      NUMERIC(5,2) CHECK (reporter_speed_kmh IS NULL OR reporter_speed_kmh >= 0),
    note_es                 VARCHAR(240),
    moderation_status       VARCHAR(32) NOT NULL DEFAULT 'OPEN'
                            CHECK (moderation_status IN ('OPEN', 'PROMOTED', 'MERGED', 'REJECTED_ABUSE', 'REJECTED_LEGAL', 'EXPIRED')),
    promoted_incident_id    UUID REFERENCES incidents(id) ON DELETE SET NULL,
    promoted_enforcement_id UUID REFERENCES enforcement_points(id) ON DELETE SET NULL,
    confidence_score        NUMERIC(4,3) NOT NULL DEFAULT 0.650 CHECK (confidence_score >= 0.000 AND confidence_score <= 1.000),
    geom_point              geometry(Point, 4326) NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at              TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_community_reports_geom ON community_reports USING GIST (geom_point);
CREATE INDEX IF NOT EXISTS idx_community_reports_user ON community_reports(user_id, created_at DESC);

-- -----------------------------------------------------------------------------
-- 15. ENTIDAD 9: CONFIRMACIONES (report_confirmations)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS report_confirmations (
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

CREATE INDEX IF NOT EXISTS idx_confirmations_target ON report_confirmations(target_type, target_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_confirmations_geom ON report_confirmations USING GIST (voter_geom);
CREATE UNIQUE INDEX IF NOT EXISTS uq_confirmation_user_target ON report_confirmations(user_id, target_type, target_id) WHERE user_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 16. ENTIDAD 13: MAPAS OFFLINE (offline_map_regions)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS offline_map_regions (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               UUID NOT NULL REFERENCES data_sources(id),
    region_code             VARCHAR(32) NOT NULL,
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

CREATE INDEX IF NOT EXISTS idx_offline_regions_geom ON offline_map_regions USING GIST (boundary_geom);
CREATE UNIQUE INDEX IF NOT EXISTS uq_offline_region_version ON offline_map_regions(region_code, package_version);

-- -----------------------------------------------------------------------------
-- 17. ENTIDAD 14: ALERTAS (alert_events)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS alert_events (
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

CREATE INDEX IF NOT EXISTS idx_alert_events_geom ON alert_events USING GIST (trigger_geom);
CREATE INDEX IF NOT EXISTS idx_alert_events_trip ON alert_events(trip_id, triggered_at DESC);

-- -----------------------------------------------------------------------------
-- 18. AUDITORÍA INMUTABLE E HISTORIAL (entity_change_history)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS entity_change_history (
    id                  BIGSERIAL PRIMARY KEY,
    entity_type         VARCHAR(32) NOT NULL CHECK (entity_type IN ('TRAFFIC_SIGN', 'ENFORCEMENT_POINT', 'INCIDENT', 'COMMUNITY_REPORT')),
    entity_id           UUID NOT NULL,
    version             INTEGER NOT NULL,
    change_reason       VARCHAR(64) NOT NULL,
    previous_status     verification_status_enum,
    new_status          verification_status_enum NOT NULL,
    previous_confidence NUMERIC(4,3),
    new_confidence      NUMERIC(4,3) NOT NULL,
    actor_type          VARCHAR(32) NOT NULL CHECK (actor_type IN ('INGESTION_JOB', 'TRUST_ENGINE', 'MODERATOR', 'SYSTEM_TTL', 'GDPR_ERASE')),
    diff_payload        JSONB NOT NULL,
    changed_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_entity_history_lookup ON entity_change_history(entity_type, entity_id, version DESC);
