# 16. Estrategia de Despliegue, CI/CD, Publicación y Operaciones — ROADGUARD GPS

**Fase de Diseño (Parte 28)**  
**Entorno normativo:** RGPD (Unión Europea) y LOPDGDD — Procesamiento e infraestructura alojados exclusivamente en la UE (Madrid / Frankfurt / Alemania-Finlandia UE).

---

## 1. Flujo CI/CD con GitHub Actions

La integración y entrega continua se automatizan mediante **4 workflows especializados en GitHub Actions**, manteniendo trazabilidad con los requisitos de calidad de [11_plan_pruebas.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/11_plan_pruebas.md):

```text
PR / Tag ─┬─► [1. android-ci.yml]      ─► ktlint/detekt + JUnit/SYNTH GPX + Debug APK / Signed Release AAB + mapping.txt
          ├─► [2. backend-ci.yml]      ─► ruff/mypy + pytest + PostGIS/Redis Services + Docker multi-arch push (GHCR)
          ├─► [3. map-data-pipeline]   ─► Spain OSM PBF ─► Planetiler PMTiles + Valhalla Graph ─► Smoke Tests ─► Swap Blue/Green
          └─► [4. ios-ci.yml (Fase 6)] ─► SwiftLint + XCTest + Fastlane Match ─► TestFlight
```

### 1.1 `android-ci.yml` (Cliente Kotlin + Jetpack Compose + MapLibre `13.8.0`)
- **Disparador:** `pull_request` hacia `main`/`release/*` y tags SemVer `v*.*.*`.
- **Runner:** `ubuntu-latest` con JDK 17/21 (`temurin`) y caché Gradle.
- **Etapas:**
  1. **Calidad estática:** `./gradlew ktlintCheck detekt lintRelease`.
  2. **Tests unitarios y regresión espacial (`./gradlew testReleaseUnitTest`):** Ejecución de tests de geodesia, rumbo, proyección en polilínea, clasificación de límites (incluyendo `DESCONOCIDO`), márgenes `{0, 3, 5, 10, 15}` y corredores sintéticos `SYNTH-01`..`SYNTH-10`.
  3. **Compilación y firma segura:** `./gradlew bundleRelease assembleRelease` generando **AAB firmado** (Play Store) y **APK firmado** (QA de campo), conservando `mapping.txt` de R8 para desofuscación de trazas.
  4. **Protección de claves en CI:** La *Upload Key* se reconstruye únicamente en memoria temporal desde GitHub Actions Secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_ALIAS`, `ANDROID_STORE_PASS`, `ANDROID_KEY_PASS`) y se elimina en un paso `if: always()`.
  5. **Publicación automática a `Internal Testing`:** En tags de release, subida al track interno de Google Play vía Service Account con permisos restringidos (*Release Manager*).

### 1.2 `backend-ci.yml` (FastAPI, Workers DATEX II y Trust Engine)
- **Disparador:** Cambios en `backend/**` o contratos `docs/api/openapi.yaml`.
- **Etapas:**
  1. `ruff check`, `ruff format --check`, `mypy`, validación de contrato OpenAPI 3.1 (Schemathesis / OpenAPI-core).
  2. Tests de integración `pytest` levantando contenedores auxiliares **PostgreSQL 16 + PostGIS 3.4** y **Redis 7** dentro del workflow para verificar consultas espaciales (`GIST`), parsers DATEX II v3.7 (DGT, SCT, DT-GV), AEMET CAP v1.2 y Trust Engine.
  3. Build de imágenes Docker multi-arch (`linux/amd64`, `linux/arm64`) con usuario no-root, escaneo CVE (`trivy`), firma (`cosign`) y publicación en GHCR.

### 1.3 `map-data-pipeline.yml` (Vector Tiles OSM y Grafos Valhalla)
- **Disparador:** Cron semanal (`0 3 * * 2`) o `workflow_dispatch`.
- **Etapas:**
  1. Descarga verificada de `spain-latest.osm.pbf` (Geofabrik) y catálogos oficiales de radares/ZBE.
  2. Generación reproducible en contenedores Docker de **PMTiles** (`Planetiler`) + **teselas jerárquicas Valhalla** (`valhalla_build_tiles`) + paquetes SQLite regionales con firma **SHA-256**.
  3. **Smoke Tests obligatorios previos al swap:** Cálculo de rutas testigo (Madrid Centro–Barcelona Sants, túnel M-30 Calle 30, A-2 lateral vs tronco, rutas de camión con `maxheight`) y validación de variación de conteo de radares (`±10 %` aborta el despliegue).
  4. **Despliegue Blue/Green atómico** en nodos `valhalla-routing` y CDN (`tile-server` / BunnyCDN / R2).

---

## 2. Entornos de Despliegue y Soberanía de Datos UE (RGPD)

Todos los entornos con tráfico real o datos de usuarios se alojan **exclusivamente dentro del Espacio Económico Europeo (UE — Madrid `eu-south-2`, Frankfurt `eu-central-1` o centros UE certificados)**:

| Entorno | Uso | Configuración | Canal Móvil |
| :--- | :--- | :--- | :--- |
| **`dev`** | Desarrollo diario | Docker Compose local + fixtures `SYNTH-*` | Builds `debug` locales |
| **`staging`** | Pre-producción, pruebas de carga (k6/Locust) y campo | Cluster UE aislado con feeds DGT NAP reales | **Internal Testing** |
| **`production`** | Operación comercial España / UE | Cluster UE redundante, TLS 1.3 obligatorio, cifrado AES-256 en reposo | **Closed / Open / Production** |

---

## 3. Estrategia de Releases Móviles (Google Play Console & App Store)

### 3.1 Versionado Determinista
- SemVer (`MAJOR.MINOR.PATCH`) + `versionCode` entero automático (`MAJOR * 1_000_000 + MINOR * 10_000 + PATCH * 100 + BUILD_OFFSET`).

### 3.2 Embudo de Lanzamiento Android (Google Play Console)
1. **`Internal Testing`:** Equipo interno y QA de campo (hasta 100 testers, publicación inmediata).
2. **`Closed Testing`:** Piloto controlado de **30–100 conductores reales** en múltiples comunidades (incluyendo Madrid M-30/A-2, Cataluña y País Vasco) durante un mínimo de **14 días**, verificando falsos positivos, Bluetooth A2DP/HFP y consumo en segundo plano.
3. **`Open Testing`:** Beta pública opt-in para validar fragmentación OEM (Xiaomi HyperOS, Samsung OneUI, OPPO ColorOS) y carga real en `valhalla-routing` / `tile-server`.
4. **`Production Staged Rollout`:**
   - **5 %** (`≥ 24–48 h`) → **20 %** (`≥ 48 h`) → **50 %** (`≥ 48 h`) → **100 %**.
   - **Criterio automático de pausa (*Halt Rollout*):** `Crash-free sessions < 99,5 %`, `ANR rate > 0,30 %` o regresión en `ApplicationExitInfo`.

### 3.3 Lanzamiento iOS (Fase 6)
- `Xcode Cloud` / `Fastlane` → **TestFlight Internal** → **TestFlight External** → **App Store Phased Release** (7 días automáticos: `1 % → 2 % → 5 % → 10 % → 20 % → 50 % → 100 %`), previa aprobación del *entitlement* `com.apple.developer.carplay-navigation`.

---

## 4. Políticas de Datos, Permisos Sensibles y Proceso de Publicación en Google Play

### 4.1 `ACCESS_BACKGROUND_LOCATION`
- **Declaración en Manifest:** `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` y `ACCESS_BACKGROUND_LOCATION`.
- **Divulgación Prominente In-App (*Prominent Disclosure*):** Modal dedicada antes del diálogo nativo del sistema explicando que la ubicación se usa incluso con la app cerrada o pantalla apagada únicamente para mantener la navegación giro a giro y avisos por voz de seguridad vial. Si el usuario elige "Solo mientras se usa", la app opera en primer plano sin bloqueo punitivo.
- **Vídeo Justificativo (`App content > Sensitive app permissions > Location permissions`):** Vídeo continuo (`≤ 45 s`) en terminal real mostrando: (1) apertura de app, (2) pantalla de divulgación prominente, (3) diálogo `"Permitir todo el tiempo"`, y (4) navegación iniciada por el usuario continuando activa tras apagar la pantalla o volver al lanzador.

### 4.2 `FOREGROUND_SERVICE_LOCATION` (Android 14 / 15+)
- **Manifest:**
  ```xml
  <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
  <uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />
  ```
  Con `<service android:name=".navigation.NavigationForegroundService" android:foregroundServiceType="location" android:exported="false" />`.
- **Trigger explícito del usuario:** El servicio jamás arranca al encender el dispositivo ni automáticamente en segundo plano; se inicia solo tras acción expresa del usuario y se detiene al finalizar la ruta.
- **Declaración Play Console (`App content > Foreground service`):** Tipo `Location`, justificando navegación activa y explicando el impacto de seguridad vial si el servicio fuera diferido o interrumpido, acompañado de vídeo corto del arranque iniciado por usuario.

### 4.3 Categoría `Navigation` y Android Auto (Fase 2)
- Uso estricto de `androidx.car.app` (`CarAppService` con categoría `androidx.car.app.category.NAVIGATION`, `NavigationTemplate`, `RoutePreviewNavigationTemplate`), validado en **Desktop Head Unit (DHU)** y vehículos reales conforme a *Android for Cars App Quality* (sin vídeo/cámara en pantalla del coche).

### 4.4 Checklist Paso a Paso de Publicación en Play Console
1. [ ] Activar **Google Play App Signing** y verificar conservación offline cifrada de la *Upload Key*.
2. [ ] Subir **AAB firmado** con `targetSdk` vigente exigido por Google Play y adjuntar `mapping.txt` de R8/ProGuard.
3. [ ] Publicar **Política de Privacidad** HTTPS en dominio UE (detallando minimización de ubicación y procesado 100 % local de `ROAD AI`).
4. [ ] Completar **Data Safety Form** (ubicación efímera para rutas en servidor, TLS 1.3 en tránsito, cero venta de datos a terceros, enlace a solicitud de eliminación de cuenta/datos RGPD Art. 17).
5. [ ] Enviar declaraciones y vídeos de **`ACCESS_BACKGROUND_LOCATION`** y **`FOREGROUND_SERVICE_LOCATION`** (y categoría `Navigation` / Android Auto en Fase 2).
6. [ ] Completar cuestionario IARC y ficha en `es-ES` con lenguaje de seguridad vial (sin promesas de "evitar multas").
7. [ ] Promover progresivamente: `Internal Testing` → `Closed Testing (≥ 14 días)` → `Open Testing` → `Staged Rollout 5 % → 100 %`.

---

## 5. Operaciones: Backups, Rotación de Secretos, Monitorización sin PII y Rollback

### 5.1 Copias de Seguridad y Continuidad
- **PostgreSQL 16 + PostGIS 3.4:** `pg_basebackup` / `pgBackRest` diario + archivado continuo de **WAL** cifrado AES-256 hacia bucket S3/R2 UE en otra zona de disponibilidad con bloqueo inmutable (*Object Lock*).
  - **Retención:** 7 diarios, 4 semanales, 3 mensuales.
  - **Objetivos:** `RPO ≤ 15–60 min` · `RTO ≤ 30 min`.
  - **Validación:** Restauración automática mensual en `staging` comprobando índices espaciales `GIST`.
- **Artefactos GIS (PMTiles / Valhalla):** Inmutables y reproducibles; se retienen las últimas **3 versiones semanales** listas para cambio instantáneo.

### 5.2 Rotación de Secretos y Claves
- **Secretos de servidor** (DB, Redis, API tokens, webhooks): gestionados con Vault / SOPS+Age / Secret Manager UE y rotación programada cada **90 días** (inmediata ante incidente).
- **Claves móviles:** *App Signing Key* custodiada por Google Play App Signing; *Upload Key* en entorno protegido de GitHub Actions con aprobación manual de maintainer. Certificados iOS gestionados con `Fastlane Match`.

### 5.3 Monitorización de Salud sin PII
- **Métricas técnicas operativas (`RNF-03`, `RNF-04`, `RF-085`):**
  - Latencias `p50 / p95 / p99` de `/v1/signs`, `/v1/enforcement-points` (objetivo `p95 ≤ 150 ms`) y Valhalla `/route` (`p95 ≤ 600 ms`).
  - Tasa de acierto CDN de teselas (`> 92 %`) y salud de conectores DGT NAP, SCT, DT-GV y AEMET (alerta crítica si un feed SRTI supera `5 min` sin respuesta o catálogo de radares `> 24 h`).
  - Estabilidad móvil sin PII (`Sentry` self-hosted UE / Crashlytics con scrubbing de coordenadas e IP).
- **Prohibición estricta (`RNF-08`):** Jamás almacenar trazas identificables de origen/destino ni IPs en claro ligadas a coordenadas de usuario en logs de servidor.

### 5.4 Plan de Rollback (< 5 Minutos en Backend / Contención Inmediata en Móvil)
1. **Rollback de Vector Tiles / Grafos Valhalla (< 2 minutos):** Versionado inmutable (`/tiles/vYYYYMMDD/`, `/valhalla/vYYYYMMDD/`) detrás de despliegue **Blue/Green**; revertir tráfico al puntero anterior `v-1` es instantáneo sin reconstruir grafos.
2. **Rollback de API FastAPI / Workers (< 3 minutos):** Rollback al digest Docker anterior en orquestador; toda migración de PostgreSQL sigue el patrón *expand-and-contract* compatible hacia atrás.
3. **Contención y Rollback en App Móvil:**
   - **Paso 1 (`< 1 min`):** Pulsar **Halt Rollout** en Play Console si el despliegue escalonado está en `5 %`, `20 %` o `50 %`.
   - **Paso 2 (`< 15 min`):** **Kill Switch / Remote Config** firmado (sin PII) para deshabilitar de forma remota un módulo o conector defectuoso (p. ej. suspender un parser autonómico corrupto, forzar fallback OpenGL/audio o pausar `ROAD AI`) manteniendo operativa la navegación base.
   - **Paso 3:** Rama `hotfix/*` desde el tag estable anterior con `versionCode` incrementado y despliegue prioritario al `100 %`.
