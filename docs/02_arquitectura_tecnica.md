# ROADGUARD GPS — Arquitectura Técnica y Decisiones de Ingeniería

**Versión:** 1.0 (Fase de Diseño — Parte 28)  
**Ámbito:** Cliente móvil multi-fase (Android Fase 1–5, iOS Fase 6), Backend geoespacial, Motores de enrutamiento, IA en dispositivo e Infraestructura Docker.

---

## 1. Visión general de la arquitectura

ROADGUARD GPS adopta una arquitectura **híbrida *offline-first* en cliente y orientada a eventos geoespaciales en servidor**:

- **Plano de Conducción (Cliente Nativo):** Opera de forma autónoma sobre cachés y paquetes regionales locales (`SQLite/Room` o `GRDB`, teselas vectoriales MapLibre y grafos locales en Fase 2+) para garantizar que la navegación, los límites verificados y los avisos de radares fijos no dependan de la latencia o pérdida de cobertura celular.
- **Plano de Inteligencia y Sincronización (Backend Modular):** Centraliza la ingesta oficial (`nap.dgt.es` DATEX II v3.7, SCT, DT-GV, AEMET OpenData, OSM España), evalúa el **Sistema de Confianza (Trust Engine)**, ejecuta el enrutamiento avanzado multi-restricción y difunde deltas e incidencias críticas en tiempo real mediante **REST + SSE/WebSockets**.

---

## 2. Evaluación y justificación del Cliente Móvil: Nativo (Kotlin/Swift) vs. Multiplataforma (Flutter/React Native)

Se ha evaluado adoptar desarrollo nativo por plataforma (**Kotlin + Jetpack Compose** en Fase 1–5 para Android y **Swift + SwiftUI** en Fase 6 para iOS) frente a frameworks multiplataforma (**Flutter** y **React Native**).

### 2.1 Comparativa técnica sobre los 4 subsistemas críticos de conducción

| Criterio técnico crítico | Nativo (`Kotlin + Compose` / `Swift + SwiftUI`) | Flutter (Dart + Skia/Impeller) | React Native (JS/Hermes + JSI) | Impacto decisivo en ROADGUARD |
| :--- | :--- | :--- | :--- | :--- |
| **1. GPS en segundo plano y servicio persistente** | Acceso directo a `ForegroundService` (`location` type en Android 14+), `FusedLocationProviderClient` / `LocationManager` y `CLLocationManager` (`allowsBackgroundLocationUpdates`), con latencia cero en procesos headless cuando la UI está destruida. | Requiere *background isolates* de Dart o escribir el motor completo de navegación en Kotlin/Swift detrás de `MethodChannel`, duplicando de facto la lógica crítica. | El puente JS/Hermes no garantiza ejecución determinista en segundo plano cuando el SO suspende la actividad; exige reescribir todo el servicio de localización en nativo. | La navegación segura requiere procesar GNSS ≥ 1 Hz, *map-matching* y alertas aunque la pantalla esté apagada o proyectada en el coche. |
| **2. Cámara + IA en dispositivo (`LiteRT` / TFLite)** | Integración *zero-copy* entre `CameraX` (`ImageAnalysis` / `HardwareBuffer`) y `LiteRT` (`CompiledModel` GPU/NPU) en Android; `AVCaptureVideoDataOutput` (`CVPixelBuffer`) + Metal/ANE en iOS. | Los plugins de cámara requieren copiar buffers entre GPU/nativo y Dart o implementar todo el pipeline Camera + TFLite en Kotlin/Swift vía *Platform Views*. | Serialización costosa o desarrollo íntegro de módulos nativos TurboModules en C++/Kotlin/Swift para evitar copias de frames a 15–30 FPS. | En Fase 5 (`ROAD AI`), copiar fotogramas HD entre VM y nativo dispara temperatura y consumo de batería. |
| **3. Bluetooth vehicular, Android Auto y CarPlay** | Soporte oficial de primera clase: `androidx.car.app:app` (`CarAppService`, `NavigationTemplate`, `NavigationAlert`), `AudioManager` HFP/SCO y `CarPlay.framework` (`CPMapTemplate`, `CPNavigationAlert`). | **No existe plantilla oficial pura en Dart**: Android Auto y CarPlay exigen clases de entrada nativas (`CarAppService` / `CPTemplateApplicationSceneDelegate`) que renderizan mediante las APIs del sistema, no con widgets Flutter. | Exactamente la misma limitación: Android Auto y CarPlay no permiten renderizar vistas React Native en la pantalla del vehículo; requieren puentes nativos completos y sincronización de estado duplicada. | Android Auto (Fase 2) y CarPlay (Fase 6) son requisitos troncales de seguridad vial (`RF-035`, `RF-036`). |
| **4. Renderizado MapLibre Native** | Uso directo de `org.maplibre.gl:android-sdk:13.8.0` (backend **Vulkan** por defecto desde v13.0.0, o `android-sdk-opengl:13.8.0` para compatibilidad heredada) e iOS `MapLibre` nativo sin pérdida de FPS ni desfase de versiones. | Los wrappers comunitarios (`maplibre_gl`) suelen ir por detrás del SDK upstream (`13.8.0`), añaden sobrecarga de `PlatformView` y complican el control de cámara en tiempo real en Android Auto (`SurfaceCallback`). | Wrappers dependientes de terceros con lag frente a lanzamientos `13.x`, problemas de ciclo de vida en `SurfaceView`/`TextureView` y depuración compleja de JNI/Metal. | La proyección simultánea de mapa en móvil y superficie externa de Android Auto/CarPlay exige acceso directo al motor nativo de MapLibre. |

### 2.2 Decisión de Cliente Móvil
- **Decisión:** **Nativo estricto escalonado por fases**:
  - **Fase 1 a Fase 5 (Android):** **Kotlin + Jetpack Compose** (Clean Architecture + MVVM/MVI con Coroutines y `StateFlow`, `Hilt` para inyección de dependencias, `Room` + SQLite espacial/R-Tree para caché local de señales/radares, `CameraX` + `LiteRT` en Fase 5, y **`org.maplibre.gl:android-sdk:13.8.0`**).
    - *Detalle técnico verificado de MapLibre 13.8.0:* A partir de la serie `13.0.0`, el artefacto estándar `org.maplibre.gl:android-sdk:13.8.0` emplea **Vulkan** como backend de renderizado por defecto. Para dispositivos Android antiguos sin soporte Vulkan estable o problemas específicos de driver GPU en terminales de gama de entrada, se evaluará en matriz de QA la variante oficial **`org.maplibre.gl:android-sdk-opengl:13.8.0`** (OpenGL ES) mediante *product flavors* o detección controlada en compilación.
  - **Fase 6 (iOS):** **Swift + SwiftUI** con `MapLibre Native iOS`, `CoreLocation`, `AVAudioSession` (HFP/A2DP), `CarPlay.framework` (`CPMapTemplate` + `CPNavigationAlert`) y `LiteRT` / `CoreML`, reutilizando contratos OpenAPI 3.1 y, si se opta por `libvalhalla` en C++, compartiendo el motor offline de rutas mediante paquete XCFramework / JNI.
- **Justificación económica y de riesgo:** Aunque Flutter o React Native reducen esfuerzo inicial en pantallas CRUD, en una app de navegación GPS en tiempo real **todo el núcleo crítico (GNSS background, MapLibre surface, Android Auto, CarPlay, Bluetooth SCO, cámara + TFLite/LiteRT)** tendría que escribirse igualmente en Kotlin y Swift. Mantener tres capas (Dart/JS + Kotlin + Swift) añade fragilidad sin ahorro real en el núcleo de conducción.

---

## 3. Evaluación y justificación del Backend y Base de Datos

Se evalúan **Python 3.12+ (FastAPI modular)** frente a **Kotlin (Ktor / Spring Boot)** sobre el núcleo común **PostgreSQL + PostGIS + Redis**.

### 3.1 Python FastAPI modular vs. Kotlin (Ktor / Spring Boot)

| Dimensión | Python 3.12 + FastAPI (Modular) | Kotlin + Ktor / Spring Boot | Valoración para ROADGUARD |
| :--- | :--- | :--- | :--- |
| **Ingesta DATEX II v3.7 / CAP XML / OSM** | Ecosistema superior y directo (`lxml`, `xsdata` para esquemas XSD DATEX II, `pyosmium`/`osmium`, `shapely`, `pyproj`). | Librerías XML/GIS más verbosas; para ingesta OSM o ciencia de datos predictiva suele requerir herramientas externas en Python/C++. | En España debemos parsear múltiples feeds XML complejos (DGT, SCT, DT-GV, AEMET `.tar.gz` CAP) y validar geometrías. Python acelera drásticamente el desarrollo y mantenimiento. |
| **Motor predictivo (`ROADGUARD PREDICT`) y Trust Engine** | Integración nativa con cálculo numérico, vectorización y análisis espacial sin cambiar de stack ni duplicar modelos de dominio. | Exigiría un microservicio Python separado igualmente para analítica o modelos de riesgo. | Evita fragmentación tecnológica entre la ingesta, el Trust Engine y el módulo predictivo en Fases 1–4. |
| **Rendimiento en API REST / SSE** | Alto rendimiento I/O asíncrono con ASGI (`uvicorn` + `uvloop` + `asyncpg`) para consultas PostGIS y Redis; tareas CPU-intensivas aisladas en workers dedicados. | Menor sobrecarga por petición en cargas puramente CPU-bound en JVM y tipado estático en tiempo de compilación. | Para un servicio I/O-bound (consultas PostGIS con índice `GIST`, caché Redis y proxy a Valhalla C++), FastAPI + Pydantic v2 cumple con holgura si se evita bloquear el *event loop*. |
| **Modularidad y mantenibilidad** | Arquitectura modular limpia (*monolito modular* con límites por dominio y workers desacoplados antes de extraer microservicios innecesarios). | Muy sólido en monolitos grandes corporativos, aunque con mayor consumo base de RAM por instancia JVM en contenedores pequeños. | El monolito modular en FastAPI permite iterar rápido en Fase 1–3 y extraer posteriormente servicios (p. ej. *Ingestion Service* o *Realtime Push*) sin reescribir contratos. |

### 3.2 Decisión de Backend y Almacenamiento
- **Framework API:** **Python 3.12+ con FastAPI** en arquitectura modular por dominios (`navigation`, `signs`, `enforcement`, `hazards`, `community`, `trust_engine`, `offline_catalog`, `sync`, `privacy`), tipado estricto (`mypy`/`pyright`) y esquemas **Pydantic v2** alineados 1:1 con `docs/api/openapi.yaml`.
- **Procesamiento asíncrono:** Workers Python desacoplados (**ARQ / Taskiq / Celery** sobre Redis) para:
  - Polling periódico de feeds DATEX II v3.7 (DGT, SCT, DT-GV) y AEMET OpenData CAP.
  - Recálculo del **Trust Engine** (Parte 22.2) ante confirmaciones o caducidad TTL.
  - Empaquetado nocturno/semanal de regiones offline y exportaciones/borrados RGPD asíncronos.
- **Base de datos principal:** **PostgreSQL 16+ con PostGIS 3.4+** (almacenamiento maestro de las 16 entidades independientes, consultas espaciales indexadas con **GIST**, historial de cambios inmutable y control de versiones delta).
- **Caché y estado efímero:** **Redis 7+** con tres responsabilidades claras:
  1. Caché de celdas geográficas (*geohash / H3*) y respuestas frecuentes con TTL corto.
  2. *Rate limiting* distribuido (ventana deslizante por usuario/IP/dispositivo) y deduplicación de `Idempotency-Key`.
  3. Bus **Pub/Sub** para propagación de alertas críticas SRTI/comunitarias hacia instancias SSE/WebSocket.

---

## 4. Comparativa y selección de Motores de Rutas (Valhalla vs. OSRM vs. GraphHopper)

El enrutamiento en ROADGUARD GPS exige: (a) cálculo comparativo de rutas en servidor con restricciones dinámicas de vehículo (altura, anchura, masa, carga por eje, ADR, distintivo ZBE y evitación de peajes), (b) instrucciones detalladas con **guía de carriles**, y (c) viabilidad de **enrutamiento offline** en dispositivo a partir de la Fase 2.

| Criterio | Valhalla | OSRM | GraphHopper |
| :--- | :--- | :--- | :--- |
| **Lenguaje y arquitectura** | C++ — Grafo en **teselas jerárquicas** (*tiled routing graph*). | C++ — *Contraction Hierarchies (CH)* / *MLD* en archivo monolítico en RAM. | Java / JVM — CH / LM / A* flexible + *Custom Models* JSON. |
| **Restricciones de camión / autocaravana en runtime** | **Nativo en petición JSON** (`truck`: `height`, `width`, `length`, `weight`, `axle_load`, `hazmat`, polígonos `exclude_polygons` para ZBE/cortes SRTI). | **Muy limitado sin recompilar:** depende de perfiles Lua (`profile.lua`) precompilados; no evalúa dimensiones arbitrarias distintas por usuario en tiempo real. | **Muy bueno** mediante *Custom Models* JSON dinámicos sobre atributos codificados en el grafo. |
| **Guía de carriles y navegación turn-by-turn** | **Excelente:** diseñado específicamente para navegación (soporta conectividad de carriles, carteles de salida, maniobras complejas y *map-matching* Meili). | **Básico:** instrucciones concisas pensadas para latencia mínima, menor riqueza en pórticos y carriles. | **Bueno:** instrucciones completas y personalizables, aunque históricamente menos enfocado a maniobras complejas que Valhalla. |
| **Actualización dinámica de costes (tráfico/ZBE/cortes)** | **Alta flexibilidad:** permite `exclude_polygons` / `exclude_locations` por petición y actualización parcial de velocidad por arista en teselas. | MLD permite actualizar pesos de aristas con `osrm-customize`, pero CH requiere reconstrucción completa y no admite bloqueos arbitrarios dinámicos por vehículo fácilmente. | Permite penalizar/bloquear áreas y modificar pesos en runtime mediante *Custom Models* (con sobrecoste respecto a CH puro). |
| **Enrutamiento Offline Móvil (Android + iOS)** | **Favorable en formato de datos:** sus teselas jerárquicas se pueden cortar por provincia/CCAA y compartir entre servidor y clientes Android (JNI) e iOS (C++/Obj-C++), aunque requiere empaquetado NDK/XCFramework propio. | **No apto para móvil:** pensado para servidores con decenas de GB de RAM; inviable empaquetar MLD/CH nacional de forma granular y eficiente en teléfonos. | **Más sencillo en Android** (Java nativo embebible con extractos locales), pero **problemático en iOS** (requeriría mantener otro motor distinto en Swift/C++ o compilación cruzada compleja). |

### 4.1 Decisión de Motor de Rutas
1. **Motor de servidor principal (Fase 1+):** **Valhalla** desplegado en contenedor Docker dedicado con extracto OSM de España (+ Andorra/Portugal fronterizo si procede para enlaces peninsulares), aprovechando:
   - Costes `auto`, `motorcycle`, `truck` con restricciones físicas completas.
   - `exclude_polygons` dinámico para esquivar tramos cortados SRTI y zonas ZBE no autorizadas para el distintivo ambiental del vehículo.
   - Guía de carriles y *map-matching* (`/trace_route` / `/trace_attributes`) para alinear trazas y verificar coherencia cartográfica en el Trust Engine.
2. **Estrategia Offline Móvil (Fase 2 Android y Fase 6 iOS):**
   - **Opción preferente unificada:** **Tiles jerárquicas de Valhalla + librería nativa `libvalhalla` compilada para Android (NDK `arm64-v8a` / `armeabi-v7a` vía JNI) e iOS (XCFramework en Fase 6)**, ya que permite generar **un único artefacto de teselas regionales por provincia/CCAA** desde el mismo pipeline de servidor y garantizar resultados idénticos entre cálculo online y offline.
   - **Plan de contingencia documentado (Fase 2 Android):** Si la complejidad de empaquetado NDK/JNI de `libvalhalla` compromete el hito de Fase 2 en Android, se evaluará **GraphHopper embebido** exclusivamente como motor offline interino en Android manteniendo Valhalla en servidor, asumiendo la conversión de formatos en el pipeline offline hasta unificar con `libvalhalla` en Fase 6.

---

## 5. IA en Dispositivo (`ROAD AI` — Fase 5)

El módulo visual `ROAD AI` se diseña bajo un principio estricto de **privacidad local y eficiencia térmica**:

- **Runtime Android (Fase 5):** **Google LiteRT** (evolución oficial de TensorFlow Lite, `com.google.ai.edge.litert:litert`) mediante la API moderna **`CompiledModel`** en Kotlin, utilizando distribución modular vía Google Play Services (`play-services-litert`) cuando esté disponible para reducir el tamaño del APK y delegados de aceleración **GPU / NPU** con respaldo en CPU.
- **Runtime iOS (Fase 6):** **LiteRT iOS / CoreML** con ejecución en Apple Neural Engine (ANE).
- **Pipeline de inferencia local:**
  1. `CameraX` (`ImageAnalysis`, estrategia `STRATEGY_KEEP_ONLY_LATEST`) captura fotogramas a resolución moderada (p. ej. 640×640 / 720p) únicamente cuando el usuario activa `ROAD AI` manualmente.
  2. Modelo cuantizado (**INT8 / FP16**) en dos etapas o detector ligero de una etapa especializado en señales españolas (`ES:R-301-*` límite velocidad, `ES:R-100` prohibido, `ES:P-18` obras, paneles amarillos temporales).
  3. **Filtro de estabilidad temporal:** una detección solo se promueve a evento candidato local si aparece de forma coherente en ≥ *N* fotogramas consecutivos en la trayectoria frontal (evitando señales de vías de servicio o pegatinas en camiones).
  4. **Privacidad estricta:** los fotogramas residen exclusivamente en memoria volátil y se descartan inmediatamente tras la inferencia; **nunca se almacena ni sube vídeo o imagen cruda** al backend. Solo puede enviarse opcionalmente (si el usuario lo autoriza) un evento estructurado anónimo (`tipo_señal`, `coordenada_snapped`, `rumbo`, `confianza_modelo`, `timestamp`) para evaluación en el Trust Engine.
  5. **Gobernanza térmica:** monitoreo de `PowerManager.getCurrentThermalStatus()` (Android) / `ProcessInfo.thermalState` (iOS) para reducir la tasa de muestreo o pausar `ROAD AI` automáticamente ante aviso térmico sin afectar jamás al `Core Navegación`.

---

## 6. Infraestructura y Despliegue con Docker

Toda la plataforma de servidor se empaqueta en contenedores **Docker** reproducibles (desarrollo con `docker compose`, producción con orquestador compatible OCI/Kubernetes o Docker Swarm con despliegues *rolling/blue-green* en centros de datos ubicados en la **Unión Europea** para soberanía de datos).

### 6.1 Topología lógica de contenedores

| Servicio / Contenedor | Imagen base / Tecnología | Responsabilidad principal | Escalado |
| :--- | :--- | :--- | :--- |
| `reverse-proxy` | Nginx / Caddy / Traefik (TLS 1.3) | Terminación TLS, cabeceras de seguridad, compresión y enrutamiento hacia API/SSE/tiles. | Horizontal |
| `api-core` | Python 3.12 + FastAPI + Uvicorn | Endpoints REST `/v1/*`, validación JWT, rate limit y streaming SSE/WebSocket. | Horizontal (stateless) |
| `ingestion-worker` | Python 3.12 + lxml + aiohttp | Polling programado a `nap.dgt.es` (DATEX II v3.7), SCT, DT-GV y AEMET OpenData CAP. | Activo/Pasivo con lock Redis |
| `trust-worker` | Python 3.12 + ARQ/Taskiq | Evaluación Parte 22.2 (`Trust Engine`), expiración TTL y consolidación de reportes comunitarios. | Horizontal por cola |
| `offline-builder` | Python + Valhalla tools + Tippecanoe/Planetiler | Generación programada de paquetes regionales (PMTiles/MBTiles + tiles Valhalla + SQLite señales/radares + SHA-256). | Batch programado |
| `valhalla-routing` | Valhalla C++ (build oficial/reproducible) | Cálculo de rutas comparativas, restricciones de camión/ZBE, guía de carriles y *map-matching*. | Horizontal (read-only sobre volumen de tiles) |
| `tile-server` | Martin / TileServer-GL (sobre PMTiles/PostGIS) | Servicio rápido de teselas vectoriales MVT para clientes online cuando no usen paquete offline. | Horizontal + CDN/caché |
| `postgres-postgis` | PostgreSQL 16 + PostGIS 3.4 | Persistencia transaccional y espacial con índices `GIST` y réplica de lectura si crece la demanda. | Primario + Réplica lectura |
| `redis` | Redis 7 | Caché geoespacial, limitación de tasa, *idempotency keys*, locks de ingesta y Pub/Sub SSE/WS. | Primario + Sentinel/Cluster |
| `observability` | Prometheus + Grafana + OpenTelemetry + Loki | Métricas de frescura de feeds oficiales, latencia p95, errores y salud de contenedores (sin PII). | Dedicado |

### 6.2 Requisitos de almacenamiento y red en despliegue
- **Volúmenes persistentes cifrados:** bases de datos `postgres-postgis`, artefactos firmados de paquetes offline (`offline-builder` -> almacenamiento de objetos S3-compatible europeo + firma SHA-256) y copias de seguridad diarias cifradas.
- **Redes aisladas:** red privada interna entre `api-core`, `postgres-postgis`, `redis` y `valhalla-routing`; únicamente `reverse-proxy` expuesto al exterior por HTTPS (puerto 443).
- **Soberanía de datos:** sin dependencias obligatorias de APIs cartográficas de terceros fuera de la UE en el camino crítico de conducción.
