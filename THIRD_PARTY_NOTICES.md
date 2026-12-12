# Avisos de Terceros, Atribuciones y Licencias — ROADGUARD GPS

El código fuente original de **ROADGUARD GPS** se distribuye bajo la licencia **Apache License 2.0** (véase [LICENSE](LICENSE)).  
El presente documento recoge las atribuciones obligatorias, licencias aplicables y condiciones de reutilización de las **fuentes de datos geoespaciales, de tráfico y meteorológicas** y de las **bibliotecas y SDKs de terceros** integrados o referenciados en el repositorio.

---

## 1. Fuentes de Datos Abiertos, Cartografía y Sector Público

| Fuente / Proveedor | Ámbito en ROADGUARD GPS | Licencia / Marco jurídico | Atribución obligatoria y condiciones clave |
| :--- | :--- | :--- | :--- |
| **OpenStreetMap (OSM)** | Cartografía base, geometría viaria, catálogo de señales `traffic_sign=ES:*`, geocodificación y enrutamiento (`Nominatim`, `OSRM`, `Overpass` cuando se habilita modo `--real-data`). | **Open Database License (ODbL 1.0)** (OpenStreetMap Foundation) | **`© OpenStreetMap contributors`** (`https://www.openstreetmap.org/copyright`). Los datos cartográficos se mantienen separados lógicamente (*Collective Database*) de las capas oficiales/propias; cualquier redistribución de una base derivada de OSM debe mantener la licencia ODbL 1.0. |
| **Dirección General de Tráfico — Punto de Acceso Nacional (`nap.dgt.es`)** | Puntos de control de velocidad fijos y tramos INVIVE, paneles de mensaje variable (PMV), ZBE e incidencias SRTI (DATEX II v3.7). | Reutilización de Información del Sector Público (**Directiva 2010/40/UE**, **Reglamento Delegado (UE) 2022/670** y **Ley 37/2007 RISP**). | **«Fuente de datos de tráfico e incidencias: Dirección General de Tráfico (Punto de Acceso Nacional — NAP)»**, indicando marca temporal de actualización. **Prohibido sugerir aval oficial, patrocinio o certificación de la DGT** ni utilizar su logotipo oficial como propio de la aplicación. |
| **Servei Català de Trànsit (SCT)** | Puntos de vigilancia de velocidad e incidencias de tráfico en la red viaria de Cataluña. | Condiciones oficiales de datos abiertos y reutilización de la Generalitat de Catalunya / SCT (RISP). | Mención expresa de origen (**Servei Català de Trànsit — SCT**) y fecha de refresco del dato, sin desnaturalización ni atribución de carácter oficial a la app. |
| **Gobierno Vasco — Dirección de Tráfico (`DT-GV` / Trafikoa)** | Incidencias de tráfico y puntos de control oficiales en la Comunidad Autónoma del País Vasco. | **Creative Commons Attribution (`CC BY`)** / Open Data Euskadi. | Atribución explícita obligatoria: **«Fuente: Dirección de Tráfico del Gobierno Vasco (Trafikoa / Open Data Euskadi) — CC BY»**, conservando la referencia temporal y de origen. |
| **AEMET OpenData (Agencia Estatal de Meteorología)** | Avisos meteorológicos adversos Meteoalerta (formato CAP v1.2: niebla, hielo, nieve, lluvia, viento). | Condiciones oficiales de reutilización de AEMET OpenData (Ley 18/2015 / RD 1495/2011). | Atribución obligatoria: **«Información elaborada por la Agencia Estatal de Meteorología (© AEMET)»**, conservando la integridad del aviso y su vigencia temporal sin atribuir respaldo institucional. |
| **Catálogo abierto de radares anunciados (modo `--real-data`)** | Agregación opcional en línea de radares públicos anunciados en España (`radares-anunciados-ha`, GeoJSON abierto) en `backend/roadguard_api/online_sources.py`. | Datos abiertos comunitarios basados en publicaciones oficiales públicas. | Mantiene la atribución de las administraciones públicas de origen (DGT, SCT, DT-GV y ayuntamientos) y su clasificación estricta como avisador GPS legal (art. 13.6 LTSV). |

> [!IMPORTANT]
> **Datasets sintéticos incluidos en el repositorio:** Los archivos almacenados en `backend/data/` (`spain_reference_catalog.json`, `sample_dgt_datex2_synthetic.xml`, `sample_aemet_cap_synthetic.xml`) son **datos sintéticos controlados de referencia para pruebas** (`is_demo_reference: true`, `synthetic: true`) y **no** constituyen un feed en vivo de la DGT ni de AEMET.

---

## 2. Bibliotecas y SDKs de Software de Terceros

### 2.1. Plataforma Android (`android/gradle/libs.versions.toml`, `android/app/`, `android/road-ai/`)

| Componente | Coordenada / Versión en repositorio | Licencia | Notas |
| :--- | :--- | :--- | :--- |
| **MapLibre Native Android** | `org.maplibre.gl:android-sdk:13.8.0` | **BSD-2-Clause** | Renderizado vectorial de mapas sin dependencias de SDKs propietarios de terceros. |
| **AndroidX Core, Lifecycle, Activity & DataStore** | `core-ktx:1.15.0`, `activity-compose:1.10.0`, `lifecycle-*:2.8.7`, `datastore-preferences:1.1.2` | **Apache-2.0** | Componentes Jetpack de arquitectura, ciclo de vida y preferencias locales. |
| **Jetpack Compose & Material 3** | `androidx.compose:compose-bom:2025.02.00` | **Apache-2.0** | Interfaz declarativa Material 3 e iconografía Material Icons Extended. |
| **AndroidX Car App Library (Android Auto)** | `androidx.car.app:app:1.7.0`, `app-projected:1.7.0` | **Apache-2.0** | Plantillas de proyección vehicular `NavigationTemplate` conformes con guías de no distracción. |
| **AndroidX CameraX** | `androidx.camera:camera-core:1.4.1`, `camera-camera2`, `camera-lifecycle` | **Apache-2.0** | Análisis de fotogramas en memoria volátil para `ROAD AI` (sin grabación continua). |
| **Google LiteRT (TensorFlow Lite)** | `com.google.ai.edge.litert:litert:1.0.1` | **Apache-2.0** | Runtime de inferencia local en dispositivo (`android/road-ai/`). El repositorio no distribuye pesos `.tflite` propietarios ni preentrenados. |
| **OkHttp** | `com.squareup.okhttp3:okhttp:4.12.0` | **Apache-2.0** | Cliente HTTP/TLS para comunicación con la API del backend. |
| **Kotlin & `kotlinx.coroutines`** | Kotlin `2.2.10`, `kotlinx-coroutines-*:1.9.0` | **Apache-2.0** | Lenguaje y concurrencia asíncrona estructurada. |
| **JUnit Jupiter** | `org.junit.jupiter:junit-jupiter:5.11.4` | **EPL-2.0** | Framework de pruebas unitarias JVM en `:core-navigation` y `:road-ai`. |

### 2.2. Plataforma iOS (`ios/`)

- **Swift Standard Library & Apple Frameworks (`Foundation`, `SwiftUI`, `CoreLocation`, `AVFoundation`, `CarPlay`, `XCTest`):** SDKs nativos de la plataforma Apple sujetos a los términos de licencia del SDK de Apple / Swift Apache-2.0 (el paquete puro `RoadGuardCore` en `ios/Package.swift` utiliza exclusivamente `Foundation` sin dependencias externas).
- **MapLibre Native iOS:** Integración referenciada en `ios/RoadGuardApp/MapLibreMapView.swift` bajo licencia **BSD-2-Clause** al vincular el proyecto Xcode completo.

### 2.3. Backend Python (`backend/`)

- **Núcleo ejecutable en repositorio (`backend/roadguard_api/`):** Implementado íntegramente con la **biblioteca estándar de Python 3.12** (**Python Software Foundation License — PSF-2.0**), sin dependencias externas obligatorias en ejecución ni en pruebas.
- **Dependencias opcionales para despliegue avanzado (`backend/requirements.txt`):**
  - `fastapi` (**MIT**), `uvicorn` (**BSD-3-Clause**), `pydantic` (**MIT**), `PyYAML` (**MIT**), `redis` (**MIT**), `asyncpg` (**Apache-2.0**), `psycopg` (**LGPL-3.0**), `lxml` (**BSD-3-Clause**).
- **PostgreSQL + PostGIS (`backend/sql/schema_postgis.sql`):** PostgreSQL (**PostgreSQL License**) y extensión espacial PostGIS (**GPL-2.0-or-later** como extensión de base de datos desplegada en servidor).

---

## 3. Política Estricta de Propiedad Intelectual y Limpieza (*Clean-Room*)

ROADGUARD GPS prohíbe de forma absoluta la copia, descompilación, *scraping* automatizado o reutilización no autorizada de bases de datos privadas, código fuente, pesos de modelos o elementos distintivos de diseño (*trade dress*) pertenecientes a terceros (incluyendo Radarbot, Waze, TomTom, Coyote, Sygic o Google Maps), en cumplimiento de la Ley de Propiedad Intelectual (RDL 1/1996), la Directiva 96/9/CE sobre protección jurídica de bases de datos, la Ley 3/1991 de Competencia Desleal y la Ley 1/2019 de Secretos Empresariales. Véase [docs/14_riesgos_legales.md](docs/14_riesgos_legales.md).
