# Módulo `road-ai` — ROAD AI en Dispositivo (Fase 5)

Módulo de librería Android (`com.roadguard.roadai`) encargado de la asistencia visual local en dispositivo mediante **CameraX** y **Google LiteRT** (`org.tensorflow.lite.Interpreter`), diseñado bajo principios estrictos de privacidad por defecto, protección térmica del GPS y trazabilidad epistémica.

> **Aviso de transparencia del modelo:** Este repositorio **NO incluye pesos binarios entrenados (`.tflite`)**. El módulo implementa el pipeline completo de captura volátil, preprocesamiento `Float32`, mapeo de etiquetas españolas DGT, gobernador térmico, deduplicación multi-frame, fusión contextual y un arnés de pruebas unitarias con puntuaciones sintéticas (`SyntheticScoreInferenceBackend`), quedando preparado para cargar un archivo `.tflite` real en tiempo de ejecución cuando se provea externamente.

---

## 1. Arquitectura y Garantías de Privacidad

```text
CameraX (ImageProxy)
   │
   ▼  (RAM volátil · cierre inmediato en bloque finally)
RoadAiCameraAnalyzer
   ├──► ThermalGovernor ──► (>= 43 °C o batería < 15 % sin carga) ──► Suspende cámara; GPS intacto
   │
   ▼  (>= 38 °C: reduce a 3 FPS | < 38 °C: 8 FPS nominal)
TrafficSignClassifier (ROI + Resize bilineal 224×224 + RGB Float32 + umbral >= 0.72)
   │
   ▼  (estado inicial UNVERIFIED)
FrameDeduplicator (>= 3 fotogramas coherentes + supresión de duplicados)
   │
   ▼  (promovido a VISUAL_RECOGNIZED)
RoadAiFusionEngine (5 clasificaciones Parte 5.2 + mapa/GPS + comunidad + tráfico + AEMET)
```

### Principios invariantes implementados
1. **Cero grabación continua de vídeo:** `RoadAiCameraAnalyzer` implementa únicamente `androidx.camera.core.ImageAnalysis.Analyzer`; no instancia `VideoCapture`, `MediaRecorder` ni persiste archivos en disco (`isContinuousVideoRecordingEnabled = false`).
2. **Liberación inmediata de fotogramas:** cada `ImageProxy` se procesa en memoria RAM volátil (`RgbFrameBuffer`) y se libera de forma incondicional en `try { ... } finally { imageProxy.close() }`.
3. **Cero subida automática de imágenes:** `isAutomaticImageUploadAllowed = false`. Ningún fotograma abandona el dispositivo.
4. **Sin permisos forzados por defecto:** [`src/main/AndroidManifest.xml`](src/main/AndroidManifest.xml) no declara `android.permission.CAMERA` ni lo exige al instalar; la aplicación anfitriona solicita el permiso únicamente cuando el conductor activa `ROAD AI` voluntariamente (`isUserOptedIn`).
5. **Prevalencia de la señal física y control humano:** todo evento generado es estrictamente informativo (`isAdvisoryOnly = true`, `replacesPhysicalSign = false`, `takesVehicleControl = false`) conforme al art. 18 del Reglamento General de Circulación.

---

## 2. Componentes del Módulo

| Archivo | Responsabilidad principal |
| :--- | :--- |
| [`build.gradle.kts`](build.gradle.kts) | Librería Android Kotlin (`compileSdk = 35`, `minSdk = 24`, Java 17), dependencia `project(":core-navigation")`, CameraX `1.4.1`, `com.google.ai.edge.litert:litert:1.0.1` y JUnit 5. |
| [`AndroidManifest.xml`](src/main/AndroidManifest.xml) | Manifiesto mínimo de librería sin permisos intrusivos por defecto. |
| [`RoadAiModels.kt`](src/main/kotlin/com/roadguard/roadai/RoadAiModels.kt) | Enum `AiSourceClassification` (5 categorías Parte 5.2), `RoadObjectClass`, `NormalizedBoundingBox`, `DetectedRoadObject`, `ThermalState` y `RoadAiTelemetry`. |
| [`ThermalGovernor.kt`](src/main/kotlin/com/roadguard/roadai/ThermalGovernor.kt) | Monitor térmico (`PowerManager.currentThermalStatus` + `BatteryManager.ACTION_BATTERY_CHANGED`) y control de cadencia de inferencia. |
| [`FrameDeduplicator.kt`](src/main/kotlin/com/roadguard/roadai/FrameDeduplicator.kt) | Confirmación temporal/espacial multi-frame (`>= 3` fotogramas coherentes) y supresión de alertas duplicadas. |
| [`TrafficSignClassifier.kt`](src/main/kotlin/com/roadguard/roadai/TrafficSignClassifier.kt) | Recorte ROI, interpolación bilineal RGB `Float32`, mapa DGT `ES:*`, carga externa de `.tflite` y rechazo por debajo de `0.72`. |
| [`RoadAiCameraAnalyzer.kt`](src/main/kotlin/com/roadguard/roadai/RoadAiCameraAnalyzer.kt) | Integrador `ImageAnalysis.Analyzer` de CameraX, conversión YUV_420_888 / RGBA_8888 en RAM y publicación de `StateFlow<RoadAiTelemetry>`. |
| [`RoadAiFusionEngine.kt`](src/main/kotlin/com/roadguard/roadai/RoadAiFusionEngine.kt) | Fusión contextual de señal visual, mapa/oficial, comunidad, predicciones y meteorología adversa AEMET. |

---

## 3. Especificación de Subsistemas Clave

### 3.1 Gobernador Térmico y de Batería (`ThermalGovernor`)
| Condición de entrada | Estado (`ThermalLevel`) | FPS objetivo | Cámara (`isCameraAllowed`) | GPS y navegador (`isGpsProtected`) |
| :--- | :--- | :---: | :---: | :---: |
| `< 38,0 °C` y batería válida | `NOMINAL` | `8.0 FPS` | Permitida | Protegidos (`true`) |
| `>= 38,0 °C` (o `THERMAL_STATUS_MODERATE`) | `THROTTLED` | `3.0 FPS` | Permitida (degradada) | Protegidos (`true`) |
| `>= 43,0 °C` (o `THERMAL_STATUS_SEVERE`+) | `SUSPENDED` | `0.0 FPS` | **Suspendida** | Protegidos (`true`) |
| Batería `< 15 %` sin carga externa | `SUSPENDED` | `0.0 FPS` | **Bloqueada** | Protegidos (`true`) |

### 3.2 Deduplicación y Confirmación Multi-Frame (`FrameDeduplicator`)
- Exige un mínimo de **`3` fotogramas coherentes** (`DEFAULT_REQUIRED_COHERENT_FRAMES = 3`) separados por un máximo de `1500 ms` (`DEFAULT_MAX_FRAME_GAP_MS`) y consistentes espacialmente (`<= 35,0 m` o `IoU >= 0.20` / desplazamiento de centro `<= 0.35`).
- Mientras no alcance los `3` fotogramas, toda detección permanece marcada como `AiSourceClassification.UNVERIFIED`.
- Al confirmarse en el tercer fotograma coherente, eleva suavemente la confianza, promueve el origen a `AiSourceClassification.VISUAL_RECOGNIZED` y suprime detecciones repetidas del mismo objeto dentro de la ventana de supresión (`20 000 ms` y radio `52,5 m`).

### 3.3 Clasificador y Catálogo Español DGT (`TrafficSignClassifier`)
- **Preprocesamiento real:** recorta la región de interés frontal (`DEFAULT_ROAD_ROI = [0.10, 0.05, 0.90, 0.78]`), re-muestrea mediante interpolación bilineal a `224 × 224` píxeles y normaliza canales RGB a `Float32` (`[0, 1]` o `[-1, 1]`) en disposición NHWC listo para `ByteBuffer` directo.
- **Umbral de confianza:** rechaza de forma estricta cualquier salida con confianza `< 0.72f` (`MIN_CONFIDENCE_THRESHOLD`).
- **Etiquetas soportadas (`DGT_LABEL_MAP`):**
  - Prioridad y reglamentación: `ES:R-2` (STOP), `ES:R-1` (Ceda el paso).
  - Velocidad máxima: `ES:R-301-30`, `40`, `50`, `60`, `70`, `80`, `90`, `100`, `110`, `120`.
  - Peligro e intersecciones: `ES:P-18` (Obras), `ES:P-20` (Paso de peatones), `ES:P-3` (Semáforo).
  - Usuarios vulnerables y obstáculos: `OBS:PEDESTRIAN`, `OBS:CYCLIST`, `OBS:STOPPED_VEHICLE`.
- **Carga externa de pesos `.tflite`:** si el integrador provee un modelo cuantizado propio, puede cargarse mediante `loadModelFromFile(File)` o `loadModelFromAssets(AssetManager, String)` usando `LiteRtInterpreterBackend`. Sin modelo cargado, `UnloadedModelBackend` devuelve `InferenceStatus.NO_WEIGHTS_LOADED` sin simular inferencias reales.

### 3.4 Las 5 Categorías de Origen (`AiSourceClassification` — Parte 5.2)
`RoadAiFusionEngine` mantiene estrictamente separadas las 5 categorías exigidas:
1. `VISUAL_RECOGNIZED`: detección local confirmada en `>= 3` fotogramas y confianza `>= 0.72`.
2. `MAP_REGISTERED`: elemento procedente de cartografía abierta o feed oficial (`OFFICIAL` / `OPEN_MAP`).
3. `COMMUNITY_REPORTED`: aviso de colaborador comunitario (`COMMUNITY`).
4. `INFERRED`: estimación contextual o predictiva (`INFERRED` / ROADGUARD PREDICT).
5. `UNVERIFIED`: candidato preliminar pendiente de confirmación multi-frame o con verificación incompleta.

Cuando una señal visual confirmada (`VISUAL_RECOGNIZED`) contradice el límite del mapa actual (p. ej. obra temporal a `60 km/h` frente a mapa `90 km/h`), el motor activa `visualMapDiscrepancyDetected = true` sin ocultar el mapa base y recordando la prevalencia absoluta de la señal física.

---

## 4. Pruebas Unitarias (JUnit 5)

La suite [`RoadAiEngineTest.kt`](src/test/java/com/roadguard/roadai/RoadAiEngineTest.kt) valida 4 bloques mediante JUnit 5:
- `ThermalGovernorTests` (4 pruebas): régimen nominal, reducción a `3 FPS` a `>= 38 °C`, corte a `>= 43 °C` protegiendo GPS y bloqueo por batería `< 15 %` sin carga.
- `FrameDeduplicatorTests` (3 pruebas): exigencia de `>= 3` fotogramas coherentes, supresión de duplicados en ventana temporal/espacial y reinicio de racha ante pausa prolongada.
- `TrafficSignClassifierTests` (3 pruebas): verificación de ausencia de pesos `.tflite`, tensor RGB `Float32` `224×224×3`, cobertura completa del catálogo `ES:*` y rechazo estricto por debajo de `0.72` con `SyntheticScoreInferenceBackend`.
- `FusionAndOriginTests` (2 pruebas): diferenciación estricta de las 5 categorías de origen, detección de discrepancias con meteorología AEMET y flujo completo en RAM volátil con `RoadAiCameraAnalyzer`.

Ejecución en entornos con JDK 17 y Gradle / CI (`android/`):

```bash
cd android
./gradlew :road-ai:test --stacktrace
```
