# Guía Técnica Conjunta: Fase 5 (`ROAD AI`) y Fase 6 (`iOS + CarPlay`)

Documentación técnica de referencia para GitHub sobre los dos subsistemas avanzados de **ROADGUARD GPS**:

1. **Fase 5 — `ROAD AI` (`android/road-ai/`):** asistencia visual local en dispositivo con **CameraX** y **Google LiteRT**, gobernada por control térmico estricto, deduplicación multi-frame, privacidad volátil y separación epistémica de fuentes.
2. **Fase 6 — `iOS + Apple CarPlay` (`ios/`):** núcleo multiplataforma **Swift 5.9 (`RoadGuardCore`)** con paridad frente a `:core-navigation`, interfaz **SwiftUI**, renderizado **MapLibre Native iOS**, audio vehicular, localización en 5 idiomas (`es-ES`, `ca`, `eu`, `gl`, `en`) y escena certificada **Apple CarPlay (`CarPlaySceneDelegate`)**.

> [!IMPORTANT]
> **Principios de veracidad y transparencia técnica:**
> - **Sin pesos `.tflite` incluidos:** el repositorio **NO** distribuye archivos binarios `.tflite` entrenados. El módulo `:road-ai` implementa el pipeline real de captura en RAM volátil, recorte ROI, preprocesamiento `RGB Float32`, gobernador térmico, deduplicación y fusión, junto con carga externa de `.tflite` y un arnés de pruebas unitarias con puntuaciones sintéticas (`SyntheticScoreInferenceBackend`).
> - **Compilación iOS en Windows:** el desarrollo en entorno Windows no dispone de `Xcode` ni toolchain `swiftc` de Apple; la compilación y pruebas Swift/iOS deben ejecutarse en **macOS** o mediante el job `ios-swift-verification` en GitHub Actions (`macos-latest`).
> - **Prevalencia de la señalización física:** todo evento visual o predictivo tiene carácter estrictamente informativo (`isAdvisoryOnly = true`, `takesVehicleControl = false`) y nunca sustituye a la señalización física de la vía (art. 18 del Reglamento General de Circulación).

---

## Índice

1. [Arquitectura Conjunta Fases 5 y 6](#1-arquitectura-conjunta-fases-5-y-6)
2. [Fase 5: Módulo `ROAD AI` en Dispositivo (`android/road-ai/`)](#2-fase-5-módulo-road-ai-en-dispositivo-androidroad-ai)
   - [2.1 Estructura y Dependencias del Módulo](#21-estructura-y-dependencias-del-módulo)
   - [2.2 Flujo de Procesamiento Local en Memoria Volátil](#22-flujo-de-procesamiento-local-en-memoria-volátil)
   - [2.3 Privacidad por Diseño y `RoadAiCameraAnalyzer`](#23-privacidad-por-diseño-y-roadaicameraanalyzer)
   - [2.4 Gobernador Térmico y de Batería (`ThermalGovernor`)](#24-gobernador-térmico-y-de-batería-thermalgovernor)
   - [2.5 Preprocesamiento, Catálogo DGT y Pesos Externos (`TrafficSignClassifier`)](#25-preprocesamiento-catálogo-dgt-y-pesos-externos-trafficsignclassifier)
   - [2.6 Confirmación Multi-Frame y Supresión de Duplicados (`FrameDeduplicator`)](#26-confirmación-multi-frame-y-supresión-de-duplicados-framededuplicator)
   - [2.7 Fusión Contextual y las 5 Clasificaciones de Origen (`RoadAiFusionEngine`)](#27-fusión-contextual-y-las-5-clasificaciones-de-origen-roadaifusionengine)
3. [Fase 6: Plataforma Apple `iOS + CarPlay` (`ios/`)](#3-fase-6-plataforma-apple-ios--carplay-ios)
   - [3.1 Estructura del Paquete SwiftPM y Capa App](#31-estructura-del-paquete-swiftpm-y-capa-app)
   - [3.2 Paridad de Motores: Android (`:core-navigation`) vs iOS (`RoadGuardCore`)](#32-paridad-de-motores-android-core-navigation-vs-ios-roadguardcore)
   - [3.3 Integración con `MapLibre Native iOS` (`MapLibreMapView`)](#33-integración-con-maplibre-native-ios-maplibremapview)
   - [3.4 GNSS en Segundo Plano, Watchdog de Túneles y Audio TTS](#34-gnss-en-segundo-plano-watchdog-de-túneles-y-audio-tts)
   - [3.5 Flujo `CarPlaySceneDelegate` (`CPMapTemplate` y `CPNavigationSession`)](#35-flujo-carplayscenedelegate-cpmaptemplate-y-cpnavigationsession)
   - [3.6 Ergonomía SwiftUI, ZBE y Privacidad RGPD](#36-ergonomía-swiftui-zbe-y-privacidad-rgpd)
   - [3.7 Localización Multilingüe (`es-ES` / `ca` / `eu` / `gl` / `en`)](#37-localización-multilingüe-es-es--ca--eu--gl--en)
4. [Verificación, Pruebas y Despliegue en CI/CD](#4-verificación-pruebas-y-despliegue-en-cicd)

---

## 1. Arquitectura Conjunta Fases 5 y 6

Ambos entregables extienden el núcleo determinista de navegación de ROADGUARD GPS sin comprometer la fiabilidad del posicionamiento GNSS ni el cumplimiento normativo:

```mermaid
flowchart TB
    subgraph F5["Fase 5 · Android ROAD AI (:road-ai)"]
        CX["CameraX ImageAnalysis.Analyzer"]
        TH["ThermalGovernor (38 C / 43 C / Bateria < 15 %)"]
        CL["TrafficSignClassifier (ROI + 224x224 Float32 + LiteRT)"]
        DD["FrameDeduplicator (>= 3 frames + supresion)"]
        FU["RoadAiFusionEngine (5 clasificaciones Parte 5.2)"]
        CX --> TH --> CL --> DD --> FU
    end

    subgraph CORE["Paridad de Nucleo Determinista"]
        ANDCORE["Android :core-navigation (Kotlin)"]
        IOSCORE["iOS RoadGuardCore (Swift 5.9)"]
        ANDCORE <-->|"Paridad de modelos, geodesia, limites y geo-compliance"| IOSCORE
    end

    subgraph F6["Fase 6 · iOS + CarPlay (RoadGuardApp)"]
        VM["AppViewModel.shared (@MainActor)"]
        ML["MapLibreMapView (MLNMapView + atribucion OSM)"]
        LOC["LocationManagerService (CLLocationManager + Watchdog)"]
        TTS["VoiceAlertService (AVSpeechSynthesizer + ducking)"]
        CP["CarPlaySceneDelegate (CPMapTemplate + CPNavigationSession)"]
        VM --> ML
        VM --> LOC
        VM --> TTS
        VM --> CP
    end

    ANDCORE --> FU
    IOSCORE --> VM
```

---

## 2. Fase 5: Módulo `ROAD AI` en Dispositivo (`android/road-ai/`)

### 2.1 Estructura y Dependencias del Módulo

Configurado en [`android/road-ai/build.gradle.kts`](../android/road-ai/build.gradle.kts) como librería Android Kotlin (`namespace = "com.roadguard.roadai"`, `compileSdk = 35`, `minSdk = 24`, JVM `17`), con reglas R8 en [`consumer-rules.pro`](../android/road-ai/consumer-rules.pro) y manifiesto mínimo sin permisos intrusivos en [`src/main/AndroidManifest.xml`](../android/road-ai/src/main/AndroidManifest.xml).

| Dependencia / Recurso | Versión / Configuración | Función |
| :--- | :--- | :--- |
| `project(":core-navigation")` | Módulo interno | Comparte `GeoPoint`, `RoadElement`, `SignCategory`, `SourceKind`, `VerificationState`, `AlertPriority`, `SpeedLimitKind` y `SpatialMath`. |
| **CameraX** (`camera-core`, `camera-camera2`, `camera-lifecycle`) | `1.4.1` | Captura de fotogramas mediante `ImageAnalysis.Analyzer` en RAM volátil. |
| **Google LiteRT** (`com.google.ai.edge.litert:litert`) | `1.0.1` | Ejecución local en dispositivo vía `org.tensorflow.lite.Interpreter` cuando se aportan pesos `.tflite`. |
| **Coroutines + Core KTX** | Catálogo `libs` | Publicación reactiva mediante `StateFlow<RoadAiTelemetry>` y `StateFlow<RoadAiFusionResult?>`. |
| **JUnit 5** (`junit-jupiter`) | Catálogo `libs` | Suite unitaria en [`RoadAiEngineTest.kt`](../android/road-ai/src/test/java/com/roadguard/roadai/RoadAiEngineTest.kt). |

### 2.2 Flujo de Procesamiento Local en Memoria Volátil

```mermaid
flowchart TD
    A["CameraX ImageProxy (YUV_420_888 o RGBA_8888)"] --> B{"isUserOptedIn == true?"}
    B -- "No" --> DROP["Descarta frame y cierra ImageProxy en finally"]
    B -- "Si" --> C["ThermalGovernor.evaluateFromSystem / shouldProcessFrame"]
    C -- ">= 43 C, SEVERE o bateria < 15 % sin carga" --> SUSP["SUSPENDED (0 FPS) · GPS protegido"]
    C -- ">= 38 C o MODERATE" --> THR["THROTTLED (3.0 FPS · intervalo ~333 ms)"]
    C -- "< 38 C y bateria valida" --> NOM["NOMINAL (8.0 FPS · intervalo 125 ms)"]
    THR --> RAM["extractVolatileRgbFrame -> RgbFrameBuffer en RAM"]
    NOM --> RAM
    RAM --> FIN["finally { imageProxy.close() }"]
    RAM --> PREP["TrafficSignClassifier.preprocessToFloat32Rgb (ROI + 224x224 bilineal + Float32)"]
    PREP --> INF{"isModelLoaded?"}
    INF -- "No (UnloadedModelBackend)" --> NOW["InferenceStatus.NO_WEIGHTS_LOADED"]
    INF -- "Si (LiteRtInterpreterBackend / Test)" --> THRES{"confidence >= 0.72f?"}
    THRES -- "< 0.72f" --> REJ["Descartada (rejectedLowConfidenceCount)"]
    THRES -- ">= 0.72f" --> UNV["DetectedRoadObject inicial: UNVERIFIED"]
    UNV --> DEDUP["FrameDeduplicator.processFrame"]
    DEDUP -- "< 3 frames coherentes" --> PEND["pendingCandidates (UNVERIFIED)"]
    DEDUP -- ">= 3 frames coherentes" --> SUP{"Duplicado < 20 s y <= 52.5 m?"}
    SUP -- "Si" --> COUNT["Suprimido (totalSuppressedDuplicates++)"]
    SUP -- "No" --> PROM["Promovido a VISUAL_RECOGNIZED"]
    PEND --> FUS["RoadAiFusionEngine.fuse"]
    PROM --> FUS
    FUS --> OUT["RoadAiFusionResult + RoadAiTelemetry (StateFlow)"]
```

### 2.3 Privacidad por Diseño y `RoadAiCameraAnalyzer`

Implementado en [`RoadAiCameraAnalyzer.kt`](../android/road-ai/src/main/kotlin/com/roadguard/roadai/RoadAiCameraAnalyzer.kt):

- **Cero grabación continua de vídeo:** la clase implementa exclusivamente `androidx.camera.core.ImageAnalysis.Analyzer`; no utiliza `VideoCapture`, `MediaRecorder` ni escritura en almacenamiento persistente (`isContinuousVideoRecordingEnabled = false`).
- **Cero envío automático de imágenes:** `isAutomaticImageUploadAllowed = false`. Ningún fotograma ni recorte abandona el dispositivo.
- **Liberación determinista de memoria:** `analyze(imageProxy)` envuelve toda la lógica en `try { ... } finally { imageProxy.close() }`, transformando únicamente planos `ImageFormat.YUV_420_888` o `PixelFormat.RGBA_8888` a un buffer temporal `TrafficSignClassifier.RgbFrameBuffer` en memoria volátil.
- **Activación voluntaria (`opt-in`):** [`AndroidManifest.xml`](../android/road-ai/src/main/AndroidManifest.xml) no declara `android.permission.CAMERA` por defecto y `isUserOptedIn` arranca en `false`.
- **Telemetría verificable:** `telemetryFlow` expone `RoadAiTelemetry` con `framesAnalyzed`, `framesDroppedThermalOrInterval`, `lastInferenceLatencyMs`, `activeConfirmedCount`, `suppressedDuplicatesCount`, `zeroContinuousRecordingVerified` y `zeroImageUploadVerified`.

### 2.4 Gobernador Térmico y de Batería (`ThermalGovernor`)

Implementado en [`ThermalGovernor.kt`](../android/road-ai/src/main/kotlin/com/roadguard/roadai/ThermalGovernor.kt) para cumplir la mitigación de riesgo **`RT-06`** (sobrecalentamiento en cabina y protección absoluta del navegador GPS). Combina `Intent.ACTION_BATTERY_CHANGED` (temperatura en décimas de grado, porcentaje de batería y estado de carga) con `PowerManager.currentThermalStatus` en Android 10+ (API 29+).

La evaluación en `evaluate(...)` aplica el siguiente orden de prioridad estricto:

| Prioridad | Condición evaluada | `ThermalLevel` | `targetInferenceFps` | `isCameraAllowed` | `isGpsProtected` |
| :---: | :--- | :--- | :---: | :---: | :---: |
| **1** | `batteryPercent < 15` (`MIN_BATTERY_UNCHARGED_PERCENT`) y `!isCharging` | `SUSPENDED` | `0.0 FPS` | `false` (bloqueada) | `true` |
| **2** | `temperatureCelsius >= 43.0` (`SUSPEND_TEMPERATURE_CELSIUS`) o `osThermalStatus >= 3` (`THERMAL_STATUS_SEVERE`) | `SUSPENDED` | `0.0 FPS` | `false` (suspendida) | `true` |
| **3** | `temperatureCelsius >= 38.0` (`THROTTLE_TEMPERATURE_CELSIUS`) o `osThermalStatus >= 2` (`THERMAL_STATUS_MODERATE`) | `THROTTLED` | `3.0 FPS` (~333 ms/frame) | `true` (degradada) | `true` |
| **4** | `< 38.0 °C` y batería/estado válidos (o `< 15 %` con carga conectada) | `NOMINAL` | `8.0 FPS` (125 ms/frame) | `true` | `true` |

La función sincronizada `shouldProcessFrame(nowEpochMs, state)` compara el tiempo transcurrido desde el último fotograma analizado contra `minFrameIntervalMs(state)` (`1000.0 / targetInferenceFps`), descartando fotogramas intermedios sin bloquear el hilo de captura.

### 2.5 Preprocesamiento, Catálogo DGT y Pesos Externos (`TrafficSignClassifier`)

Implementado en [`TrafficSignClassifier.kt`](../android/road-ai/src/main/kotlin/com/roadguard/roadai/TrafficSignClassifier.kt) y [`RoadAiModels.kt`](../android/road-ai/src/main/kotlin/com/roadguard/roadai/RoadAiModels.kt).

#### Preprocesamiento real de imagen
1. **Recorte ROI frontal (`DEFAULT_ROAD_ROI`):** `CropRegion(leftNorm = 0.10f, topNorm = 0.05f, rightNorm = 0.90f, bottomNorm = 0.78f)` para enfocar el carril y pórticos frontales descartando capó y márgenes extremos (también dispone de `FULL_FRAME_ROI`).
2. **Re-muestreo bilineal:** `preprocessToFloat32Rgb(...)` interpola bilinealmente cada canal `R`, `G`, `B` a `224 × 224` píxeles (`DEFAULT_INPUT_WIDTH × DEFAULT_INPUT_HEIGHT`, `RGB_CHANNELS = 3`).
3. **Tensor `Float32` NHWC:** genera un `FloatArray` de `224 × 224 × 3 = 150 528` valores normalizados según `NormalizationMode.ZERO_TO_ONE` (`[0, 1]`, por defecto) o `MINUS_ONE_TO_ONE` (`[-1, 1]`), empaquetable en `ByteBuffer` directo (`toDirectByteBuffer()`).

#### Umbral de confianza y catálogo español DGT (`DGT_LABEL_MAP`)
- Toda puntuación inferior a **`0.72f`** (`MIN_CONFIDENCE_THRESHOLD`) es rechazada de forma estricta y contabilizada en `rejectedLowConfidenceCount`.
- Soporta logits brutos mediante `softmax(logits)` opcional (`scoresAreLogits = true`).
- Todas las detecciones aceptadas nacen en `AiSourceClassification.UNVERIFIED` (`consecutiveFrames = 1`) hasta superar el filtro multi-frame.
- **18 clases en `DGT_LABEL_MAP` (`RoadObjectClass`):**
  - **Prioridad:** `ES:R-2` (STOP obligatorio), `ES:R-1` (Ceda el paso).
  - **Velocidad máxima (`R-301`):** `ES:R-301-30`, `40`, `50`, `60`, `70`, `80`, `90`, `100`, `110`, `120`.
  - **Peligro e intersecciones:** `ES:P-18` (Obras en la calzada), `ES:P-20` (Paso de peatones), `ES:P-3` (Semáforo).
  - **Usuarios vulnerables y obstáculos:** `OBS:PEDESTRIAN`, `OBS:CYCLIST`, `OBS:STOPPED_VEHICLE`.

#### Nota transparente sobre pesos `.tflite` externos y arnés de pruebas

> [!WARNING]
> **Ausencia intencionada de pesos binarios `.tflite`:**
> El módulo declara explícitamente `NO_TRAINED_WEIGHTS_BUNDLED: El repositorio no incluye pesos .tflite binarios entrenados.`
> - Por defecto utiliza `UnloadedModelBackend` (`isReady = false`), que devuelve `InferenceStatus.NO_WEIGHTS_LOADED` y una lista vacía de detecciones sin simular resultados falsos en producción.
> - Para inferencia real en dispositivo, el integrador aporta un modelo `.tflite` externo compatible con el orden de `DGT_LABEL_MAP` y entrada `[1, 224, 224, 3] Float32`, cargándolo mediante `loadModelFromFile(File, numThreads)` o `loadModelFromAssets(AssetManager, assetPath, numThreads)` sobre `LiteRtInterpreterBackend` (`org.tensorflow.lite.Interpreter`, `1..4` hilos).
> - Para verificación automatizada en CI/JUnit sin modelo binario, `SyntheticScoreInferenceBackend` inyecta vectores de puntuación sintéticos que validan de extremo a extremo el tensor preprocesado, el mapeo `ES:*` y el corte en `0.72f`.

### 2.6 Confirmación Multi-Frame y Supresión de Duplicados (`FrameDeduplicator`)

Implementado en [`FrameDeduplicator.kt`](../android/road-ai/src/main/kotlin/com/roadguard/roadai/FrameDeduplicator.kt) con ejecución sincronizada (`@Synchronized`):

| Parámetro | Valor por defecto | Comportamiento |
| :--- | :---: | :--- |
| `DEFAULT_REQUIRED_COHERENT_FRAMES` | `3` fotogramas | Exige al menos 3 detecciones coherentes antes de promover de `UNVERIFIED` a `VISUAL_RECOGNIZED`. |
| `DEFAULT_MAX_FRAME_GAP_MS` | `1 500 ms` | Un salto temporal mayor entre detecciones reinicia el contador de racha a `1`. |
| `DEFAULT_SPATIAL_CLUSTER_RADIUS_METERS` | `35.0 m` | Distancia Haversine máxima entre posiciones estimadas para asociar un mismo track. |
| `MIN_COHERENT_IOU` / `MAX_CENTER_SHIFT_NORM` | `0.20f` / `0.35f` | Coherencia geométrica de caja delimitadora (`IoU >= 0.20` o desplazamiento normalizado de centro `<= 0.35`). |
| `DEFAULT_DUPLICATE_SUPPRESSION_WINDOW_MS` | `20 000 ms` | Ventana de supresión tras confirmar un objeto, evitando alertas repetidas en radio `<= 52,5 m` (`35.0 * 1.5`). |
| `DEFAULT_TRACK_EXPIRY_MS` | `30 000 ms` | Purga tracks inactivos en memoria volátil. |

Al confirmarse el tercer fotograma coherente, `promoteTrack(...)` eleva la confianza calculando `max(latestConfidence, avgConfidence) + min((coherentFrameCount - 1) * 0.02f, 0.06f)` acotado a `0.99f` y asigna `AiSourceClassification.VISUAL_RECOGNIZED`.

### 2.7 Fusión Contextual y las 5 Clasificaciones de Origen (`RoadAiFusionEngine`)

Implementado en [`RoadAiFusionEngine.kt`](../android/road-ai/src/main/kotlin/com/roadguard/roadai/RoadAiFusionEngine.kt) junto con [`AiSourceClassification`](../android/road-ai/src/main/kotlin/com/roadguard/roadai/RoadAiModels.kt#L14-L74). El motor impide mezclar datos de distinta naturaleza y clasifica todo evento emitido en **5 categorías estrictas (Parte 5.2)**:

| Clasificación (`AiSourceClassification`) | `isConfirmedSource` | `isAdvisoryOnly` | Origen en `:core-navigation` (`SourceKind` / `VerificationState`) | Prioridad de desempate en fusión |
| :--- | :---: | :---: | :--- | :---: |
| `MAP_REGISTERED` | `true` | `false` | `OFFICIAL` / `OPEN_MAP` (`CONFIRMED`) | `0` |
| `VISUAL_RECOGNIZED` | `true` | `true` | `VISUAL_AI` (`CONFIRMED`, `>= 3` frames y `>= 0.72f`) | `1` |
| `COMMUNITY_REPORTED` | `false` | `true` | `COMMUNITY` | `2` |
| `INFERRED` | `false` | `true` | `INFERRED` | `3` |
| `UNVERIFIED` | `false` | `true` | `VISUAL_AI` (`PENDING`) o elemento no comunitario en estado `PENDING` | `4` |

Capacidades adicionales verificadas en `RoadAiFusionEngine.fuse(...)`:
- **Detección de discrepancia mapa vs visión (`visualMapDiscrepancyDetected`):** cuando una señal `VISUAL_RECOGNIZED` con `speedLimitKmh` difiere de `currentMapSpeedLimitKmh` (por ejemplo, obras `P-18` o límite temporal `60 km/h` frente a `90 km/h` en mapa), marca `hasMapConflict = true`, eleva la prioridad a `RELEVANT_SIGN` y documenta el conflicto sin ocultar el dato base.
- **Meteorología adversa AEMET (`WeatherHazardContext`):** para `RAIN`, `HEAVY_RAIN`, `FOG` o `SNOW_OR_ICE` con `reducesOpticalReliability = true`, aplica una penalización de confianza de `-0.08`, genera `weatherVisibilityWarningEs` y eleva la severidad de elementos `DANGER`.
- **Prioridad de usuarios vulnerables y `STOP`:** `PEDESTRIAN`, `CYCLIST`, `STOPPED_VEHICLE`, `ROADWORKS_P18` y `STOP_R2` a velocidad `>= 25 km/h` reciben `AlertPriority.CRITICAL_NAV_HAZARD`.
- **Invariantes legales en cada `FusedRoadEvent`:** `isAdvisoryOnly = true`, `replacesPhysicalSign = false`, `takesVehicleControl = false` y aviso `PHYSICAL_SIGN_PRIMACY_NOTICE`.

---

## 3. Fase 6: Plataforma Apple `iOS + CarPlay` (`ios/`)

### 3.1 Estructura del Paquete SwiftPM y Capa App

Definido en [`ios/Package.swift`](../ios/Package.swift) con `swift-tools-version: 5.9`, `defaultLocalization: "es"` y plataformas `.iOS(.v16)` y `.macOS(.v13)`:

- **`Sources/RoadGuardCore/`** (librería pura `Foundation`, cero dependencias binarias externas): `RoadModels.swift`, `SpatialMath.swift`, `SpeedLimitEvaluator.swift`, `AlertFilterEngine.swift`, `RoadGuardPredictEngine.swift`, `Obd2ReadOnlyParser.swift`.
- **`Tests/RoadGuardCoreTests/RoadGuardCoreTests.swift`**: suite `XCTest` con pruebas de geodesia, curvatura de Menger, filtrado anti-paralelas/sentido contrario, geo-cumplimiento, regla `UNKNOWN`, márgenes con histéresis, Predict y OBD-II solo lectura.
- **`RoadGuardApp/`**: `Info.plist`, `RoadGuardApp.swift`, `AppViewModel.swift`, `LocationManagerService.swift`, `VoiceAlertService.swift`, `MapLibreMapView.swift`, `NavigationView.swift`, `SearchRoutesView.swift`, `SettingsView.swift`, `PrivacyView.swift`, `CarPlaySceneDelegate.swift` y `Resources/Localizable.xcstrings`.

### 3.2 Paridad de Motores: Android (`:core-navigation`) vs iOS (`RoadGuardCore`)

La siguiente matriz recoge tanto la paridad exacta verificada como las diferencias de diseño intencionadas entre [`android/core-navigation/`](../android/core-navigation/) e [`ios/Sources/RoadGuardCore/`](../ios/Sources/RoadGuardCore/):

| Capacidad / Archivo | Android (`com.roadguard.core`) | iOS (`RoadGuardCore`) | Estado de paridad y detalles verificados |
| :--- | :--- | :--- | :--- |
| **Modelos de dominio** | [`RoadModels.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/RoadModels.kt) | [`RoadModels.swift`](../ios/Sources/RoadGuardCore/RoadModels.swift) | **Paridad 1:1** en enums (`EnforcementCategory`, `SpeedLimitKind`, `SignCategory`, `SourceKind`, `VerificationState`, `AlertPriority`, `RoadProfile`, `GeoCountry`, `AudioOutputMode`) y modelos (`GeoPoint`, `RoadElement`, `ActiveAlert`, `SpeedEvaluation`, `AlertPreferences`, `SegmentProjection`, `RouteProjection`). iOS incluye además `HeadingProjection`, `RoadPredictAssessment` y modelos OBD-II en este archivo. |
| **Geodesia y proyección** | [`SpatialMath.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/SpatialMath.kt) | [`SpatialMath.swift`](../ios/Sources/RoadGuardCore/SpatialMath.swift) | **Paridad exacta**: `earthRadiusMeters = 6_371_000.0`, `metersPerDegreeLat = 111_320.0`, Haversine, rumbo inicial, cruce `360°/0°`, proyección punto-segmento, `projectOntoPolyline` y `projectOntoHeadingVector`. En iOS `mengerCurvature` / `mengerRadiusMeters` residen aquí; en Android, dentro de `RoadGuardPredictEngine`. |
| **Evaluador de velocidad y RV-01** | [`SpeedLimitEvaluator.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/SpeedLimitEvaluator.kt) | [`SpeedLimitEvaluator.swift`](../ios/Sources/RoadGuardCore/SpeedLimitEvaluator.swift) | **Paridad exacta**: márgenes `[0, 3, 5, 10, 15]` km/h, histéresis `2` km/h, precedencia `TEMPORARY > VARIABLE > SPECIFIC > GENERAL > UNKNOWN` y prohibición estricta de inventar límites o emitir excesos en `.UNKNOWN`. |
| **Filtro de alertas y geo-cumplimiento** | [`AlertFilterEngine.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/AlertFilterEngine.kt) | [`AlertFilterEngine.swift`](../ios/Sources/RoadGuardCore/AlertFilterEngine.swift) | **Paridad exacta**: corredor lateral `15 m` (autopista/autovía) / `22 m` (resto), distancia máx. vehículo-ruta `45 m`, rumbo `<= 35°` (`<= 45°` en curva con `>= 8 km/h`), distancias `[100..2000]` m + modo `Automático` (`150..1200 m`), clúster dedup `85 m` / `<= 30°`, orden de confianza `OFFICIAL > OPEN_MAP > COMMUNITY > VISUAL_AI > INFERRED`, umbral no oficial `0.40`, cooldown `20 s`, cumplimiento `ES/FR/DE/CH` y locuciones idénticas. |
| **Motor predictivo (`PREDICT`)** | [`RoadGuardPredictEngine.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/RoadGuardPredictEngine.kt) + [`RoadPredictModels.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/RoadPredictModels.kt) | [`RoadGuardPredictEngine.swift`](../ios/Sources/RoadGuardCore/RoadGuardPredictEngine.swift) | **Paridad de principios + enfoque complementario**: ambos calculan curvatura de Menger y etiquetan siempre como `INFERRED` sin inventar radares ni límites legales. Android evalúa tramos secuenciales (`evaluateCorridor` -> `List<PredictEvent>` con curvas `<= 180 m`, pendientes por altitud real, túneles, puentes, obras, entradas urbanas y transiciones). iOS calcula una evaluación agregada de riesgo de corredor (`assessUpcomingCorridor` -> `RoadPredictAssessment` combinando radio `< 350 m` con adherencia seca `0.28` / húmeda `0.16`, densidad histórica, meteorología AEMET y corredor INVIVE) y convierte a `RoadElement` vía `buildInferredRoadElement(...)`. |
| **Parser OBD-II solo lectura** | [`Obd2ReadOnlyParser.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/Obd2ReadOnlyParser.kt) | [`Obd2ReadOnlyParser.swift`](../ios/Sources/RoadGuardCore/Obd2ReadOnlyParser.swift) | **Paridad de seguridad + PIDs específicos**: ambos imponen lista blanca estricta y bloquean escritura/borrado DTC (`04`, `ATSH7E0`, `2E...`, `2F...`, `31...`). Comparten init `ATZ/ATE0/ATL0/ATS0/ATH0/ATSP0` y PIDs `010D` (km/h), `010C` (RPM), `0105` (refrigerante). Android soporta además `012F` (combustible) y `0142` (voltaje ECU); iOS añade `ATRV` (voltaje) y `0100` (máscara PIDs) devolviendo `Obd2ParseOutcome` con `shouldFallbackToGnss = true` ante `NO DATA` / `CAN ERROR`. |
| **Turn-by-turn, Vehículo y Planes** | [`TurnByTurnTracker.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/TurnByTurnTracker.kt), [`VehicleProfileModels.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/VehicleProfileModels.kt), [`SubscriptionModels.kt`](../android/core-navigation/src/main/kotlin/com/roadguard/core/SubscriptionModels.kt) | `AppViewModel.swift`, `SearchRoutesView.swift` | En Android el seguimiento paso a paso (`offRoute > 45 m`, carriles, glorietas), dimensiones de vehículo pesado y política `EntitlementPolicy` (`FREE` con seguridad esencial garantizada) están modularizados en `:core-navigation`. En iOS el cálculo de progreso/ETA y la evaluación de distintivos ZBE (`0`, `ECO`, `C`, `B`, `Sin distintivo`) residen actualmente en la capa de aplicación (`AppViewModel` / `SearchRoutesView`). |

### 3.3 Integración con `MapLibre Native iOS` (`MapLibreMapView`)

Implementado en [`ios/RoadGuardApp/MapLibreMapView.swift`](../ios/RoadGuardApp/MapLibreMapView.swift):

- **Puente SwiftUI resiliente:** `MapLibreRepresentableBridge` utiliza compilación condicional en tres niveles:
  1. `#if canImport(MapLibre) && canImport(UIKit)`: instancia `MLNMapView`, cámara 3D orientada al rumbo (`MLNMapCamera`, `altitude: 650`, `pitch: 35` si hay rumbo o `0` en estático) y superposición vectorial de ruta mediante `MLNShapeSource` + `MLNLineStyleLayer` (`5.5 pt`, color `#22D3EE` en oscuro / `#0369A1` en claro).
  2. `#elseif canImport(MapKit) && canImport(UIKit)`: fallback nativo con `MKMapView` si el target Xcode aún no enlaza `MapLibre`.
  3. `#else`: vista placeholder SwiftUI con coordenadas monoespaciadas.
- **Gestión de estilos día/noche y modo offline:**
  - **Día online (`!darkMode && isOnline`):** carga estilo vectorial abierto `https://tiles.openfreemap.org/styles/liberty`.
  - **Noche online (`darkMode && isOnline`):** genera en directorio temporal un estilo JSON `roadguard-osm-night` sobre `https://tile.openstreetmap.org/{z}/{x}/{y}.png` atenuado (`raster-opacity: 0.44`, `raster-saturation: -0.65`, `raster-brightness-max: 0.65`, `raster-contrast: 0.20`) sobre fondo `#0B0F14`.
  - **Sin red o error de carga (`mapViewDidFailLoadingMap`):** conmuta automáticamente al estilo local `roadguard-offline-base` sin bloquear la navegación ni las alertas.
- **Cumplimiento ODbL y ergonomía:** superpone permanentemente la etiqueta `© OpenStreetMap contributors` y un botón táctil de recentrado de **`56 × 56 pt`**.

### 3.4 GNSS en Segundo Plano, Watchdog de Túneles y Audio TTS

- **Localización automotriz ([`LocationManagerService.swift`](../ios/RoadGuardApp/LocationManagerService.swift)):**
  - Configura `CLLocationManager` con `kCLLocationAccuracyBestForNavigation`, `.automotiveNavigation`, `distanceFilter = kCLDistanceFilterNone` y `pausesLocationUpdatesAutomatically = false`.
  - Activa `allowsBackgroundLocationUpdates = true` y `showsBackgroundLocationIndicator = true` verificando que `Info.plist` incluya `"location"` en `UIBackgroundModes`.
  - **Filtro anti-multipath (`RT-02`):** descarta lecturas con `horizontalAccuracy < 0`, marca pérdida de señal si `horizontalAccuracy > 75.0 m`, rechaza saltos físicos `> 240 km/h` y congela el último rumbo estable cuando la velocidad es `< 8 km/h`.
  - **Watchdog de túneles:** un temporizador cada `2.0 s` marca `isGpsSignalLost = true` tras `8.0 s` sin fix válido (`tunnelLossTimeoutSeconds`) y ejecuta `attemptTunnelRecovery()` (reinicio limpio de `startUpdatingLocation`) tras `16.0 s`.

- **Locución vehicular ([`VoiceAlertService.swift`](../ios/RoadGuardApp/VoiceAlertService.swift)):**
  - Opera sobre `AVSpeechSynthesizer` y `AVAudioSession` (`.playback`, modo `.voicePrompt` o `.voiceChat`) con opciones `[.duckOthers, .interruptSpokenAudioAndMixWithOthers]` más `.allowBluetoothA2DP` (`AUTO_A2DP`), `.allowBluetooth` (`BLUETOOTH_HFP_SCO`) o salida forzada `.speaker` (`PHONE_SPEAKER`).
  - Mantiene cola ordenada por las **4 prioridades (`AlertPriority`)**, suprime repeticiones de la misma clave durante `15.0 s`, e interrumpe la locución en curso (`stopSpeaking(at: .immediate)`) si entra una alerta de prioridad superior (`priority < active.priority`).
  - Mapea automáticamente la voz TTS según `preferredLanguageCode`: `es-ES`, `ca-ES`, `eu-ES`, `gl-ES` o `en-GB` (con respaldo a `es-ES` / `es`).

### 3.5 Flujo `CarPlaySceneDelegate` (`CPMapTemplate` y `CPNavigationSession`)

Declarado en [`ios/RoadGuardApp/Info.plist`](../ios/RoadGuardApp/Info.plist) mediante `CPTemplateApplicationSceneSessionRoleApplication` (`CPTemplateApplicationScene`, configuración `CarPlayConfiguration`, delegado `$(PRODUCT_MODULE_NAME).CarPlaySceneDelegate`) junto a `UIApplicationSupportsMultipleScenes = true`, e implementado en [`ios/RoadGuardApp/CarPlaySceneDelegate.swift`](../ios/RoadGuardApp/CarPlaySceneDelegate.swift) bajo `#if canImport(CarPlay)`:

```mermaid
sequenceDiagram
    participant CP as "Sistema Apple CarPlay"
    participant DEL as "CarPlaySceneDelegate"
    participant VM as "AppViewModel.shared"
    participant CORE as "RoadGuardCore"

    CP->>DEL: templateApplicationScene(_:didConnect:to:)
    DEL->>DEL: buildMapTemplate() [Botones: Silenciar/Voz, DEMO, Centrar]
    DEL->>CP: interfaceController.setRootTemplate(mapTemplate)
    DEL->>VM: Suscripcion Combine ($activeAlerts, $nextManeuverText, distancias)

    loop Actualizacion continua (GNSS 1 Hz o DEMO)
        VM->>CORE: evaluate speed + AlertFilterEngine (ES/FR/DE/CH)
        VM-->>DEL: Publica estado sincronizado
        alt Ruta o DEMO activa y navigationSession == nil
            DEL->>CP: mapTemplate.startNavigationSession(for: CPTrip)
        end
        DEL->>CP: session.upcomingManeuvers = [CPManeuver]
        DEL->>CP: mapTemplate.update(CPTravelEstimates, for: session.trip)
        opt Nueva alerta prioritaria (alert.id != lastDisplayedAlertId)
            DEL->>CP: mapTemplate.present(CPNavigationAlert, duration: 6.0 s)
        end
    end

    CP->>DEL: templateApplicationScene(_:didDisconnectInterfaceController:from:)
    DEL->>CP: navigationSession?.finishTrip() y limpieza de suscripciones
```

**Restricciones oficiales de Apple CarPlay respetadas en `CarPlaySceneDelegate.swift`:**
1. **Solo plantillas certificadas de navegación:** utiliza únicamente `CPMapTemplate`, `CPBarButton`, `CPTrip`, `CPRouteChoice`, `CPNavigationSession`, `CPManeuver`, `CPTravelEstimates` y `CPNavigationAlert`.
2. **Cero entrada de texto o proyección de cámara/vídeo:** no expone teclados ni proyección de cámara/vídeo de `ROAD AI` en la pantalla del vehículo; el ajuste de rutas y preferencias permanece en la pantalla del iPhone bloqueado a `> 10 km/h`.
3. **Etiquetado geo-legal y distinción cámara vs radar:** en Francia (`FR`), las alertas de radar se muestran como `"Zona de peligro"`; las cámaras de tráfico no sancionadoras de velocidad se titulan explícitamente `"Cámara tráfico (NO radar)"` y los accesos restringidos como `"Control / ZBE"`.

### 3.6 Ergonomía SwiftUI, ZBE y Privacidad RGPD

- **Tema propio «Copiloto Técnico de Precisión» ([`AppViewModel.swift`](../ios/RoadGuardApp/AppViewModel.swift)):** modo oscuro predeterminado **«Noche Asfalto»** (`#0B0F14`, acento `#22D3EE`) y modo claro de alto contraste **«Día Solar»** (`#F4F6F9`, acento `#0369A1`).
- **HUD de conducción ([`NavigationView.swift`](../ios/RoadGuardApp/NavigationView.swift)):** velocímetro con cifras tabulares (`.monospacedDigit()`), disco DGT `R-301` (fondo amarillo en límite `TEMPORARY`, o `--` discontinuo cuando es `UNKNOWN`), máximo **2 alertas simultáneas** (`activeAlerts.prefix(2)`), tarjeta `INFERIDO · ROADGUARD PREDICT` cuando el riesgo supera `.LOW` y botones principales `>= 64 pt`.
- **Buscador, ZBE y bloqueo en marcha ([`SearchRoutesView.swift`](../ios/RoadGuardApp/SearchRoutesView.swift), [`SettingsView.swift`](../ios/RoadGuardApp/SettingsView.swift)):** comparador de alternativas con selector de distintivo ambiental DGT (`0`, `ECO`, `C`, `B`, `Sin distintivo`) y bloqueo automático de edición (`isDrivingLocked = currentSpeedKmh > 10`) conforme al art. 18.2 RGC.
- **Privacidad RGPD ([`PrivacyView.swift`](../ios/RoadGuardApp/PrivacyView.swift)):** conmutadores opt-in (`localHistoryOptIn`, `continuousBackgroundOptIn`, `anonymousTelemetryOptIn`) desactivados por defecto, exportación JSON (Art. 20 RGPD, `buildGdprExportJson()`) y supresión inmediata en dispositivo (Art. 17 RGPD, `clearLocalHistory()`).
- **Modo DEMO etiquetado:** simulador sintético sobre corredor M-30 (`6` frames incluyendo paso por túnel y tramo `UNKNOWN`) activable tanto desde iOS como desde el botón `DEMO` de CarPlay, siempre identificado con el distintivo `SIMULACIÓN DEMO ACTIVA · Datos ficticios`.

### 3.7 Localización Multilingüe (`es-ES` / `ca` / `eu` / `gl` / `en`)

Configurada en [`Info.plist`](../ios/RoadGuardApp/Info.plist) (`CFBundleDevelopmentRegion = es-ES`, `CFBundleLocalizations`) y materializada en [`ios/RoadGuardApp/Resources/Localizable.xcstrings`](../ios/RoadGuardApp/Resources/Localizable.xcstrings):

- **`sourceLanguage`:** `es-ES`.
- **Cobertura verificada:** **`61` claves** (`extractionState: "manual"`) traducidas al 100 % en los **5 idiomas** (`es-ES`, `ca`, `eu`, `gl`, `en`), cubriendo navegación, categorías `RADAR` / `CAMERA` ("no mide velocidad") / `CONTROL`, estados de verificación (`CONFIRMED` / `PENDING` / `INFERRED`), bloqueo `> 10 km/h`, permisos GNSS, privacidad RGPD y avisos legales.
- **Paridad de locución:** `VoiceAlertService.speakTestPhrase(...)` adapta igualmente la frase de prueba y selecciona la voz `AVSpeechSynthesisVoice` correspondiente a `es-ES`, `ca-ES`, `eu-ES`, `gl-ES` y `en-GB`. *(Nota: en Android `:app` existen actualmente los directorios `res/values/` y `res/values-en/`).*

---

## 4. Verificación, Pruebas y Despliegue en CI/CD

### Inventario de Pruebas Automatizadas Existentes

| Ámbito | Archivo / Suite | Alcance verificado en código | Cómo se ejecuta |
| :--- | :--- | :--- | :--- |
| **ROAD AI (Android)** | [`RoadAiEngineTest.kt`](../android/road-ai/src/test/java/com/roadguard/roadai/RoadAiEngineTest.kt) | 4 bloques (`ThermalGovernorTests`: 4, `FrameDeduplicatorTests`: 3, `TrafficSignClassifierTests`: 3, `FusionAndOriginTests`: 2 → **12 tests JUnit 5**). | `cd android && ./gradlew :road-ai:testDebugUnitTest --stacktrace` |
| **Núcleo Android** | [`SpatialAndAlertEngineTest.kt`](../android/core-navigation/src/test/java/com/roadguard/core/SpatialAndAlertEngineTest.kt) + [`RoadGuardPhase2To6CoreTest.kt`](../android/core-navigation/src/test/java/com/roadguard/core/RoadGuardPhase2To6CoreTest.kt) | Geodesia, filtros anti-paralelas, límites, Predict (Menger/pendiente), TurnByTurn, vehículos/ZBE, planes `FREE` y OBD-II solo lectura. | `cd android && ./gradlew :core-navigation:test --stacktrace` |
| **Núcleo iOS (`RoadGuardCore`)** | [`RoadGuardCoreTests.swift`](../ios/Tests/RoadGuardCoreTests/RoadGuardCoreTests.swift) | `testSpatialMathHaversineBearingProjectionAndMengerRadius`, `testAlertFilterRejectsParallelOppositeDeduplicatesAndAppliesGeoCompliance`, `testSpeedLimitEvaluatorUnknownAndAllMarginsWithHysteresis`, `testPredictEngineComputesMengerCurveAndAlwaysMarksInferred`, `testObd2ReadOnlyParserReadsMode01AndBlocksWriteCommands`. | `cd ios && swift test` *(en macOS)* |
| **Invariantes transversales** | [`test_full_roadmap_structure.mjs`](../tests/test_full_roadmap_structure.mjs) | Verifica presencia de módulos Fase 5/6, ausencia de credenciales, OBD-II solo lectura, prohibición de controles policiales/alcohol/drogas y validez de `Localizable.xcstrings`. | `node --test tests/test_full_roadmap_structure.mjs` |

### Flujo CI/CD en GitHub Actions (`.github/workflows/roadguard-ci.yml`)

El workflow [`.github/workflows/roadguard-ci.yml`](../.github/workflows/roadguard-ci.yml) define dos jobs dedicados para estas fases:

1. **`android-build-and-test` (`ubuntu-latest`, JDK 17):** ejecuta `:core-navigation:test :road-ai:testDebugUnitTest :watchdog:testDebugUnitTest :app:assembleDebug` y publica los informes de pruebas y el APK debug.
2. **`ios-swift-verification` (`macos-latest`):** ejecuta `swift package dump-package`, `swift build`, `swift test` dentro de `ios/` y valida sintácticamente todos los ficheros de `ios/RoadGuardApp/` mediante `xcrun --sdk iphoneos swiftc -parse -target arm64-apple-ios16.0`.

### Requisitos Pendientes para Producción en Dispositivo Real

- **Para `ROAD AI` (Fase 5):** entrenar/incorporar un modelo `.tflite` externo compatible con `DGT_LABEL_MAP` (18 clases) y entrada `[1, 224, 224, 3] Float32`, y ejecutar pruebas térmicas prolongadas en cabina real (`RT-06`).
- **Para `iOS + CarPlay` (Fase 6):** compilar en macOS con **Xcode 15.4+** enlazando `MapLibre Native iOS` (`maplibre-gl-native-distribution`), habilitar Background Modes (`location`, `audio`), solicitar y obtener el *entitlement* `com.apple.developer.carplay-navigation` en Apple Developer Program y validar en el **CarPlay Simulator** y unidad vehicular real (`QA-CAR-01`).
