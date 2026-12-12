# ROADGUARD GPS — Arquitectura Modular y Diagramas de Flujo y Secuencia

**Versión:** 1.0 (Fase de Diseño — Parte 28)  
**Módulos cubiertos:** `Core Navegación`, `Radar Intelligence`, `Traffic Sign Intelligence`, `ROADGUARD PREDICT`, `ROAD AI`, `Road Hazard Intelligence`, `Road Community`, `Road Stats`, `Offline Manager`, `Trust Engine` y `Backend Sync`.

---

## 1. Arquitectura modular completa (`flowchart TD`)

El siguiente diagrama ilustra la separación estricta entre el plano en dispositivo (diseñado para operar incluso sin cobertura) y el plano de servidor (ingesta oficial, cálculo avanzado de confianza, enrutamiento online y sincronización incremental).

```mermaid
flowchart TD
    subgraph EXT["Fuentes Externas Verificables"]
        DGT["DGT NAP DATEX II v3.7 (Radares, INVIVE, SRTI, PMV, ZBE, Recarga)"]
        SCT["Servei Català de Trànsit (DATEX II)"]
        DTGV["Gobierno Vasco Trafikoa (DATEX II CC BY)"]
        AEMET["AEMET OpenData (Avisos CAP v1.2)"]
        OSMES["OpenStreetMap España (traffic_sign ES:*, maxspeed)"]
    end

    subgraph BE["Backend ROADGUARD (Docker UE)"]
        ING["Ingesta Oficial y ETL"]
        TE_BE["Trust Engine (Evaluación Parte 22.2)"]
        VAL["Valhalla Routing + Meili Map-Matching"]
        PG["PostgreSQL 16 + PostGIS 3.4 (GIST)"]
        RD["Redis 7 (Caché, Rate Limit, PubSub)"]
        API["Backend Sync API REST / SSE / WebSocket"]
        PKGB["Offline Builder (Paquetes Regionales SHA-256)"]
    end

    subgraph MOB["Cliente Móvil Nativo (Kotlin Fase 1-5 / Swift Fase 6)"]
        SYNC["Backend Sync (Delta, Outbox, SSE)"]
        OFF["Offline Manager (MapLibre + Tiles + SQLite)"]
        CORE["Core Navegación (GNSS, MapLibre, Carriles, TTS, CarApp)"]
        SIGN["Traffic Sign Intelligence (ES:*, RGC, Regla RV-01)"]
        RADAR["Radar Intelligence (Radar vs Cámara vs Control, INVIVE)"]
        HAZ["Road Hazard Intelligence (SRTI, Obras, PMV, AEMET)"]
        PRED["ROADGUARD PREDICT (Riesgo Inferido / Histórico)"]
        AI["ROAD AI (LiteRT en Dispositivo - Fase 5)"]
        COMM["Road Community (Reportes y Confirmaciones <= 2 toques)"]
        STATS["Road Stats (Telemetría Privada y Exportación)"]
        TE_CL["Trust Engine Local (Fusión Rápida y Priorización)"]
    end

    DGT --> ING
    SCT --> ING
    DTGV --> ING
    AEMET --> ING
    OSMES --> ING

    ING --> TE_BE
    TE_BE --> PG
    ING --> PKGB
    PG --> PKGB
    PG --> API
    VAL --> API
    RD --> API
    PG --> RD

    API <-->|"REST + SSE + Delta Sync"| SYNC
    PKGB -->|"Descarga Verificada SHA-256"| OFF

    SYNC --> OFF
    SYNC --> HAZ
    SYNC --> PRED
    SYNC --> COMM
    STATS --> SYNC

    OFF --> CORE
    OFF --> SIGN
    OFF --> RADAR

    AI -->|"Señal Visual Local (Sin Vídeo)"| TE_CL
    SIGN --> TE_CL
    RADAR --> TE_CL
    HAZ --> TE_CL
    PRED -->|"Etiquetado INFERRED"| TE_CL
    COMM -->|"Reportes Locales"| SYNC

    TE_CL -->|"Alertas Priorizadas y Trazadas"| CORE
    CORE -->|"Eventos de Trayecto Consentidos"| STATS
    CORE -->|"Contexto de Vía y Rumbo"| COMM
```

---

## 2. Flujo de fusión de señales y prioridad de alertas (`flowchart TD`)

Este diagrama detalla cómo los distintos módulos alimentan al `Trust Engine` y al selector de alertas para garantizar dos reglas irrenunciables: (1) nunca sustituir una señal física por una alerta digital y (2) no ocultar jamás alertas de seguridad detrás de muros de pago o elementos predictivos de baja certeza.

```mermaid
flowchart TD
    IN_GNSS["Posición GNSS + Rumbo + Velocidad"] --> MM["Map-Matching en Corredor Activo"]
    MM --> Q_SIGN["Traffic Sign Intelligence (OSM ES:* + RGC)"]
    MM --> Q_RADAR["Radar Intelligence (RADAR / CAMERA / CONTROL / INVIVE)"]
    MM --> Q_HAZ["Road Hazard Intelligence (SRTI + AEMET + PMV)"]
    MM --> Q_AI["ROAD AI (Detección Cámara Local Fase 5)"]
    MM --> Q_PRED["ROADGUARD PREDICT (Capa INFERRED)"]

    Q_SIGN --> TE["Trust Engine (Filtro Direccional + Score Parte 22.2)"]
    Q_RADAR --> TE
    Q_HAZ --> TE
    Q_AI --> TE
    Q_PRED --> TE

    TE --> CHK_TYPE{"Clasificación y Confianza"}
    CHK_TYPE -->|"Peligro Inmediato SRTI / Sentido Contrario"| P1["Prioridad 1: Alerta Crítica Inmediata"]
    CHK_TYPE -->|"RADAR o Exceso de Velocidad o STOP"| P2["Prioridad 2: Alerta de Control o Regulación"]
    CHK_TYPE -->|"CAMERA o CONTROL ZBE o Meteorología AEMET"| P3["Prioridad 3: Aviso Informativo Contextual"]
    CHK_TYPE -->|"ROADGUARD PREDICT o Score Medio"| P4["Prioridad 4: Nota Visual Discreta INFERRED"]
    CHK_TYPE -->|"Score Bajo Cuarentena o Sin Dato"| SUP["Suprimido o Estado Límite No Disponible"]

    P1 --> OUT["Core Navegación: HUD + Voz TTS + Android Auto / CarPlay"]
    P2 --> OUT
    P3 --> OUT
    P4 --> OUT
    SUP -->|"Regla RV-01"| FALLBACK["Mostrar: Límite no disponible / Verifica señal física"]
```

---

## 3. Secuencia de navegación en tiempo real y confirmación comunitaria (`sequenceDiagram`)

Muestra la interacción entre GNSS, caché offline local, alertas de `Radar Intelligence`, consulta al conductor en `Road Community`, envío mediante `Backend Sync` y recálculo inmediato en el `Trust Engine` del servidor.

```mermaid
sequenceDiagram
    autonumber
    actor Driver as Conductor
    participant Core as Core Navegación
    participant Off as Offline Manager
    participant Radar as Radar Intelligence
    participant Comm as Road Community
    participant Sync as Backend Sync
    participant API as FastAPI + PostGIS
    participant Trust as Trust Engine (Backend)

    Driver->>Core: Inicia conducción (Ruta o Free Drive)
    Core->>Sync: Abre canal SSE para corredor activo
    loop Cada 1 segundo (GNSS >= 1 Hz)
        Core->>Off: Solicita tramo actual y elementos próximos (radio 1500 m)
        Off-->>Core: Límites ES:* y puntos cacheados
        Core->>Radar: Evalúa puntos por categoría (RADAR/CAMERA/CONTROL) y rumbo
        alt Radar fijo DGT o reporte válido en rumbo coincidente
            Radar-->>Core: Alerta Prioridad 2 (Fuente, Fecha, Confianza)
            Core-->>Driver: Aviso visual + locución TTS por Bluetooth
        end
    end

    Note over Driver,Comm: El conductor pasa junto a una incidencia comunitaria activa
    Driver->>Comm: Toca botón rápido "Ya no está" (1 toque)
    Comm->>Comm: Adjunta coordenadas, rumbo y marca temporal
    Comm->>Sync: Encola confirmación con Idempotency-Key
    alt Hay conectividad celular
        Sync->>API: POST /v1/incidents/{id}/confirmations (Bearer JWT)
        API->>Trust: Evalúa plausibilidad cinemática + reputación + peso
        Trust->>API: Actualiza confidence_score y estado (DISPUTED / RESOLVED)
        API-->>Sync: 200 OK (nuevo estado y confianza)
        API-->>Sync: Evento SSE a otros conductores del corredor
    else Sin conectividad celular
        Sync->>Off: Persiste en Outbox local cifrada para reintento posterior
    end
```

---

## 4. Secuencia de visión local `ROAD AI` (Fase 5) y fusión con `Traffic Sign Intelligence` (`sequenceDiagram`)

En Fase 5, `ROAD AI` opera íntegramente en el dispositivo mediante **LiteRT** para evitar envío de vídeo o exposición de datos personales, respetando siempre la prevalencia de la señal física real.

```mermaid
sequenceDiagram
    autonumber
    actor Driver as Conductor (ROAD AI Activo)
    participant Cam as CameraX / AVFoundation
    participant AI as ROAD AI (LiteRT GPU/NPU)
    participant Sign as Traffic Sign Intelligence
    participant Trust as Trust Engine Local
    participant Core as Core Navegación
    participant Sync as Backend Sync

    Note over Cam,AI: Procesamiento 100% en memoria local del teléfono
    Cam->>AI: Frame YUV / HardwareBuffer (640x640)
    AI->>AI: Inferencia modelo INT8 (ES:R-301, ES:R-100, ES:P-18)
    AI->>Cam: Libera y descarta frame inmediatamente (cero grabación)
    alt Detección estable en >= 3 frames seguidos y temperatura OK
        AI->>Sign: Candidato visual (código ES:R-301:60, score_modelo=0.91)
        Sign->>Trust: Compara contra mapa base OSM / SRTI (p.ej. mapa=100)
        alt Discrepancia temporal o señal de obra detectada
            Trust-->>Core: Aviso neutral VISUAL_AI ("Señal temporal detectada: 60")
            Core-->>Driver: Muestra dualidad Mapa vs Señal física detectada
            opt Usuario autoriza telemetría anónima de señales
                Trust->>Sync: Envía metadato estructurado anónimo (sin imagen)
            end
        end
    else Sobrecalentamiento térmico detectado
        AI-->>Core: Pausa automática ROAD AI (Core Navegación sigue intacto)
    end
```

---

## 5. Secuencia de descarga de regiones (`Offline Manager`) y sincronización delta (`Backend Sync`) (`sequenceDiagram`)

```mermaid
sequenceDiagram
    autonumber
    actor User as Usuario
    participant Off as Offline Manager
    participant Sync as Backend Sync
    participant API as FastAPI + S3/CDN
    participant DB as SQLite/Room + MapLibre

    User->>Off: Selecciona región (p. ej. Comunidad de Madrid)
    Off->>API: GET /v1/offline/regions
    API-->>Off: Catálogo (versión, tamaño MB, sha256, caducidad)
    User->>Off: Pulsa "Descargar región" (Solo Wi-Fi por defecto)
    Off->>API: Descarga fragmentada resumible (Range requests)
    API-->>Off: Paquete regional (.mbtiles/.pmtiles + tiles Valhalla + sqlite)
    Off->>Off: Verifica hash SHA-256 del paquete completo
    alt Hash válido
        Off->>DB: Monta paquete atómicamente y registra versión
        Off-->>User: Región lista para navegación 100% offline
    else Hash corrupto o fallo de red
        Off->>Off: Descarta archivo temporal y reintenta o notifica
    end

    Note over Sync,DB: Al recuperar cobertura móvil
    Sync->>API: GET /v1/sync/delta?cursor=2026-12-11T10:00:00Z&region=ES-MD
    API-->>Sync: Cambios incrementales (radares, señales, incidencias SRTI, ZBE)
    Sync->>DB: Aplica parches delta sobre SQLite local sin re-descargar el mapa
```

---

## 6. Inventario y fronteras de responsabilidad de los 11 módulos

| # | Módulo | Responsabilidad nuclear | Entradas principales | Salidas principales | Regla de aislamiento / seguridad |
| :-: | :--- | :--- | :--- | :--- | :--- |
| **1** | `Core Navegación` | Posicionamiento GNSS, renderizado MapLibre (`13.8.0` Android / iOS), guía de carriles, voz TTS, Bluetooth HFP/A2DP y Android Auto/CarPlay. | GNSS, grafo rutas, órdenes priorizadas del `Trust Engine`. | UI HUD, instrucciones audio, telemetría de trayecto. | Nunca debe bloquearse esperando red ni inferencia IA. |
| **2** | `Radar Intelligence` | Gestión estricta de `RADAR`, `CAMERA` y `CONTROL`, tramos INVIVE y cálculo de velocidad media en radares de tramo. | Catálogo local/delta, posición y rumbo GNSS. | Eventos tipificados con fuente, fecha y confianza. | Prohibida cualquier función de detección radioeléctrica ilegal. |
| **3** | `Traffic Sign Intelligence` | Interpretación del catálogo español `ES:*` (`R-100`, `R-301`, `P-18`, `S-17`), intersecciones (`stop`, `give_way`, `crossing`) y reglas del RGC. | Etiquetas OSM, `maxspeed`, rumbo, perfil de vehículo. | Límite vigente verificado o estado explícito `UNKNOWN`. | Regla `RV-01`: jamás inventar un límite ausente. |
| **4** | `ROADGUARD PREDICT` | Estimación contextual de tramos de riesgo histórico, congestión recurrente e impacto meteorológico. | Tramos INVIVE, estadísticas agregadas, avisos AEMET. | Capa de riesgo etiquetada estrictamente como `INFERRED`. | Nunca se presenta como radar real o incidencia confirmada. |
| **5** | `ROAD AI` | Detección visual local en dispositivo (LiteRT, Fase 5) de señales físicas y temporales. | Frames `CameraX` / cámara en memoria volátil. | Candidatos estructurados de señalización `VISUAL_AI`. | Procesado 100 % local; prohibido guardar o subir vídeo. |
| **6** | `Road Hazard Intelligence` | Ingesta, normalización y expiración de incidencias SRTI (DGT/SCT/DT-GV), PMV y alertas AEMET CAP v1.2. | Feeds XML DATEX II v3.7, CAP AEMET, eventos SSE. | Incidencias georreferenciadas y polígonos de corte/aviso. | Respeta ciclo de vida oficial y TTL automático. |
| **7** | `Road Community` | Creación rápida de reportes (≤ 2 toques / voz), confirmaciones (`Sigue ahí` / `Ya no está`), y anti-abuso local. | Acción del conductor, posición GNSS, velocidad y rumbo. | Peticiones firmadas con `Idempotency-Key` hacia `Backend Sync`. | Bloqueo de formularios complejos en movimiento. |
| **8** | `Road Stats` | Cálculo local y en servidor de métricas privadas de conducción, cumplimiento de límites verificados y exportación. | Eventos anónimos de trayecto (si hay consentimiento). | Resúmenes diarios/mensuales, exportación JSON/CSV/GPX. | Cero exposición pública o rankings competitivos de velocidad. |
| **9** | `Offline Manager` | Descarga resumible, verificación `SHA-256`, montaje atómico y gestión de caducidad de paquetes regionales. | Catálogo `/v1/offline/regions`, almacenamiento libre. | Base espacial SQLite, teselas MapLibre y grafo local. | Fallback transparente cuando cae la red celular. |
| **10** | `Trust Engine` | Implementación matemática de la Parte 22.2 (7 factores), validación direccional, detección de abuso y arbitraje de conflictos. | Reportes, confirmaciones, feeds oficiales, historial de errores. | `confidence_score`, `verification_status` y prioridad de alerta. | Trazabilidad completa del desglose (`confidence_breakdown`). |
| **11** | `Backend Sync` | Sincronización bidireccional delta, cola *outbox* offline, streaming SSE/WebSocket y gestión de sesiones/RGPD. | Deltas API, mensajes `Outbox`, tokens JWT. | Caché local actualizada y eventos críticos en tiempo real. | Reintentos exponenciales con idempotencia estricta. |
