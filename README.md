![ROADGUARD GPS Banner](docs/assets/roadguard-banner.svg)

# ROADGUARD GPS — Ultimate Edition 2.0 (España)

[![ROADGUARD GPS CI](https://github.com/jpscalero/ROADGUARD-GPS/actions/workflows/roadguard-ci.yml/badge.svg)](https://github.com/jpscalero/ROADGUARD-GPS/actions/workflows/roadguard-ci.yml)
![Licencia Apache-2.0](https://img.shields.io/badge/Licencia-Apache--2.0-blue.svg)
![Mercado España](https://img.shields.io/badge/Mercado-Espa%C3%B1a%20(es--ES)-red.svg)
![Android Kotlin](https://img.shields.io/badge/Android-Kotlin%202.2.10%20%2B%20Compose-3DDC84.svg)
![Python 3.12](https://img.shields.io/badge/Backend-Python%203.12%20%2B%20PostGIS-3776AB.svg)
![iOS Swift](https://img.shields.io/badge/iOS-Swift%205.9%20%2B%20CarPlay-000000.svg)

**Navegación rápida:** [Arquitectura](docs/assets/roadguard-architecture.svg) · [16 Entregables](docs/INDEX.md) · [Guía rápida API](docs/API_QUICKSTART.md) · [Guía ROAD AI + iOS](docs/ROAD_AI_AND_IOS_GUIDE.md) · [Android](android/README.md) · [Backend](backend/README.md) · [Prototipo](prototype/README.md) · [Seguridad](SECURITY.md)

Plataforma modular de navegación GPS, inteligencia vial, anticipación preventiva (`ROADGUARD PREDICT`) y visión local asistida (`ROAD AI`) diseñada específicamente para la red viaria y normativa de **España** (`es-ES`, con localización base `ca`, `eu`, `gl` y `en`).

> **Principio rector:** la señalización física y las indicaciones de los agentes prevalecen siempre. ROADGUARD prioriza **fiabilidad verificable, privacidad desde el diseño (RGPD/LOPDGDD), cero saturación al conductor y seguridad vial esencial 100 % gratuita**.

---

## Arquitectura General

![Diagrama de Arquitectura ROADGUARD GPS](docs/assets/roadguard-architecture.svg)

```mermaid
flowchart LR
    subgraph Clientes["Clientes Nativos y Prototipo"]
        AND["Android (Kotlin 2.2.10 + Compose + MapLibre 13.8.0)<br/>:core-navigation | :road-ai (CameraX + LiteRT) | Android Auto | OBD-II"]
        IOS["iOS + CarPlay (Swift 5.9 + SwiftUI + MapLibre)<br/>RoadGuardCore | CarPlaySceneDelegate"]
        PRO["Prototipo Web Offline (HTML/CSS/JS)<br/>18 pantallas/flujos + simulador 10 hitos"]
    end

    subgraph Backend["Backend Modular Python 3.12 + PostgreSQL/PostGIS"]
        API["API REST + SSE (server.py)<br/>Auth PBKDF2/JWT | RGPD Export/Erase"]
        ENG["Motores Geoespaciales<br/>A* Gálibo/ZBE | PREDICT (Menger) | Trust Engine (7 factores)"]
        ING["Ingesta Multi-Fuente<br/>DGT NAP DATEX II v3.7 | AEMET CAP v1.2 | OSM ES:*"]
    end

    AND <-->|"HTTPS (Release) / adb reverse (Debug)"| API
    IOS <-->|"HTTPS TLS 1.3"| API
    API --> ENG
    ING --> ENG
```

---

## Estado Real del Proyecto y Verificación

| Componente | Estado | Qué está verificado | Qué requiere entorno/recursos externos |
|---|---|---|---|
| **Diseño y Especificaciones (1–16)** | Completado | 16 entregables en [docs/](docs/INDEX.md) + contrato [OpenAPI 3.1.0](docs/api/openapi.yaml) (`25` paths, `47` esquemas) | — |
| **Prototipo Web Offline** | Completado y probado | `node --check prototype/app.js` + `13/13` tests Node (`8/8` en [test_prototype_and_contracts.mjs](tests/test_prototype_and_contracts.mjs) + `5/5` en [test_full_roadmap_structure.mjs](tests/test_full_roadmap_structure.mjs)) | — |
| **Backend REST + SSE (Fases 1–6)** | Completado y probado | `29/29` tests `unittest` en `tests/test_*.py` sobre Python 3.12 + SQLite (incl. catálogo `FREE`/`PREMIUM`/`PREMIUM_PLUS` y endpoints `/v1/subscriptions/catalog`, `/restore`); conectores opcionales `--real-data` (`online_sources.py`: Nominatim, OSRM, Overpass, radares anunciados) | Despliegue en producción con PostgreSQL/PostGIS, instancia Valhalla/OSRM propia y descarga periódica en vivo desde `nap.dgt.es` / AEMET |
| **Android (`:core-navigation`, `:road-ai`, `:watchdog`, `:app`)** | Compilado y probado en unidad | `:core-navigation:test` (`21/21`), `:road-ai:testDebugUnitTest` (`12/12`), `:watchdog:testDebugUnitTest` (`35/35`, total `68/68` JUnit 5), Google Play Billing `7.1.1` (`RoadGuardBillingManager`) y `:app:assembleDebug` (`BUILD SUCCESSFUL`) | SKUs activos en Play Console para cobro en `release`, desbloqueo «Instalar vía USB» en terminal físico + pruebas con copiloto + pesos `.tflite` para `ROAD AI` |
| **iOS + Apple CarPlay (`ios/`)** | Código fuente y CI | `RoadGuardCore` (incl. `SubscriptionModels.swift`), SwiftUI + `StoreKitSubscriptionManager` (StoreKit 2), `SubscriptionsView`, `CarPlaySceneDelegate`, `6` tests `XCTest` y `77` claves en 5 idiomas (`Localizable.xcstrings`) | Compilación `swift test` y Xcode en macOS + SKUs en App Store Connect + *entitlement* CarPlay de Apple |

---

## Estructura del Repositorio

| Carpeta / Archivo | Contenido | Documentación |
|---|---|---|
| `docs/` | Entregables `01`–`16`, `api/openapi.yaml`, guía API y guía ROAD AI + iOS | [docs/INDEX.md](docs/INDEX.md) · [API Quickstart](docs/API_QUICKSTART.md) · [ROAD AI & iOS](docs/ROAD_AI_AND_IOS_GUIDE.md) |
| `backend/` | API REST + SSE en Python 3.12 (19 módulos), SQL PostGIS y datasets sintéticos de referencia | [backend/README.md](backend/README.md) |
| `android/` | App Android nativa (`:app`), núcleo espacial puro (`:core-navigation`), visión local (`:road-ai`) y monitor de seguridad (`:watchdog`) | [android/README.md](android/README.md) · [android/road-ai/README.md](android/road-ai/README.md) |
| `ios/` | Swift Package `RoadGuardCore`, app SwiftUI, `CarPlaySceneDelegate` y `XCTest` | [ios/README.md](ios/README.md) |
| `prototype/` | Prototipo web interactivo 100 % autónomo (18 vistas/flujos + simulador paso a paso) | [prototype/README.md](prototype/README.md) |
| `tests/` | Suites Python (`unittest`) y Node (`node --test`) de contratos, seguridad, legalidad y corredores | [tests/](tests/) |
| `scripts/` | Script portable Windows (`roadguard-env.ps1`) para JDK 17 y Android SDK | [scripts/roadguard-env.ps1](scripts/roadguard-env.ps1) |
| `.github/` | CI/CD (`roadguard-ci.yml`), `dependabot.yml`, `CODEOWNERS`, plantillas de Issues y PR | [roadguard-ci.yml](.github/workflows/roadguard-ci.yml) · [dependabot.yml](.github/dependabot.yml) · [CODEOWNERS](.github/CODEOWNERS) |
| Raíz legal y gobierno | Licencia, atribuciones, política de seguridad, código de conducta, cambios y citación | [LICENSE](LICENSE) · [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) · [SECURITY.md](SECURITY.md) · [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) · [CONTRIBUTING.md](CONTRIBUTING.md) · [CHANGELOG.md](CHANGELOG.md) · [CITATION.cff](CITATION.cff) |

---

## Arranque Rápido

### 1. Backend REST + SSE (Python 3.12+)

El núcleo `roadguard_api` funciona sin dependencias externas (solo biblioteca estándar de Python 3.12):

```powershell
$env:PYTHONPATH = "backend"
python -m roadguard_api.server --host 127.0.0.1 --port 8000 --db backend/roadguard_dev.sqlite3
```

Opciones CLI (`python -m roadguard_api.server --help`): `--host`, `--port`, `--db`, `--no-catalog`, `--real-data`.  
Comprobación: `Invoke-RestMethod http://127.0.0.1:8000/health`

Para levantar el stack completo con **PostgreSQL 16 + PostGIS 3.4 + Redis 7**:

```bash
docker compose up --build
```

### 2. Prototipo Web Interactivo (100 % Offline)

Abre [prototype/index.html](prototype/index.html) en tu navegador o sírvelo localmente:

```powershell
python -m http.server 8090 --directory prototype
```

### 3. Compilar y Probar Android (`JDK 17` + `Android SDK 35`)

```powershell
. .\scripts\roadguard-env.ps1
cd android
.\gradlew.bat :core-navigation:test :road-ai:testDebugUnitTest :watchdog:testDebugUnitTest :app:assembleDebug
```

Para depuración USB con el backend local (`buildTypes.debug` usa `http://127.0.0.1:8000/v1` mediante `network_security_config.xml` restringido a loopback):

```powershell
. .\scripts\roadguard-env.ps1
adb reverse tcp:8000 tcp:8000
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.roadguard.gps/.MainActivity
```

### 4. Ejecutar Todas las Pruebas Locales (Python + Node)

```powershell
python -m unittest discover -s tests -p "test_*.py" -v
node --test tests/test_prototype_and_contracts.mjs
node --test tests/test_full_roadmap_structure.mjs
```

### 5. Paquete Swift iOS (`macOS` + `Xcode 15+` / `Swift 5.9+`)

```bash
cd ios
swift test
```

---

## Cumplimiento Normativo, Privacidad y Licencias

- **Avisador GPS legal (`art. 13.6 LTSV`):** consulta coordenadas de bases públicas/autorizadas; no incluye detección RF/láser ni inhibición.
- **Controles policiales (`art. 36.23 LO 4/2015`) y geovallado UE:** bloqueo explícito de reportes de controles de alcoholemia/drogas en España y adaptación automática en Francia (*Zones de danger*), Alemania (`StVO § 23 Abs. 1c`) y Suiza (`SVG Art. 57b`).
- **Seguridad durante la conducción (`art. 18.2 RGC`):** bloqueo de formularios y ajustes al superar `10 km/h`; alertas por voz con 4 prioridades.
- **Privacidad desde el diseño (`RGPD / LOPDGDD`):** procesamiento local por defecto, sin grabación continua de vídeo, sin almacenamiento permanente de trayectos por defecto, OBD-II estrictamente de solo lectura y exportación/borrado bajo demanda.
- **Licencia y atribuciones:** código propio bajo [Apache-2.0](LICENSE); fuentes de datos (`© OpenStreetMap contributors` ODbL 1.0, DGT NAP, SCT, DT-GV `CC BY`, AEMET) y SDKs detallados en [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

> **Aviso sobre datos de ejemplo:** los ficheros en `backend/data/` y los modos demo incluyen la etiqueta explícita `is_demo_reference` / `synthetic` y representan únicamente escenarios sintéticos reproducibles de prueba, nunca tráfico ni radares en directo de la DGT.
