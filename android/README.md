# ROADGUARD GPS — Cliente Android (Fases 1–6)

Documentación técnica del ecosistema Android de **ROADGUARD GPS**, construido en **Kotlin + Jetpack Compose** con arquitectura modular orientada a seguridad vial en España (`RV-01` / `RV-02` / `RV-06`, Art. 13.6 LTSV, Art. 18 RGC y RGPD).

---

## 1. Estructura de Módulos (`android/settings.gradle.kts`)

| Módulo | Tipo | Responsabilidad Principal |
| :--- | :--- | :--- |
| **`:core-navigation`** | Librería pura Kotlin/JVM (`com.roadguard.core`) | Modelos de dominio (`RoadModels`), geodesia/proyección en polilínea (`SpatialMath`), evaluador de límites con márgenes `0/3/5/10/15 km/h` e histéresis (`SpeedLimitEvaluator`), motor anti-paralelas/sentido contrario/geo-compliance `ES/FR/DE/CH` (`AlertFilterEngine`), seguimiento paso a paso con recálculo `> 45 m` (`TurnByTurnTracker`), curvatura de Menger y pendientes (`RoadGuardPredictEngine`), perfiles de vehículo/ZBE (`VehicleProfileModels`), política ética de planes (`SubscriptionModels`) y parser ELM327 de solo lectura (`Obd2ReadOnlyParser`). |
| **`:road-ai`** | Librería Android (`com.roadguard.roadai`) | Módulo **ROAD AI** (Fase 5): análisis visual local en memoria volátil sin grabación de vídeo (`RoadAiCameraAnalyzer`, `TrafficSignClassifier`, `FrameDeduplicator`, `RoadAiFusionEngine`, `ThermalGovernor`) mediante **CameraX** y **Google LiteRT** (`org.tensorflow.lite.Interpreter`). |
| **`:app`** | Aplicación Android (`com.roadguard.gps`) | Interfaz Jetpack Compose, mapa vectorial **MapLibre**, servicio GNSS en primer plano (`RoadGuardLocationService`), motor de voz TTS `es-ES` con `AudioFocus` y Bluetooth A2DP/HFP-SCO (`VoiceAlertEngine`), repositorios DataStore/SHA-256 (`RoadGuardSettingsRepository`, `FavoritesRepository`, `OfflineRegionsRepository`), facturación Google Play (`RoadGuardBillingManager`), cliente REST (`RoadGuardApiClient`), proyección **Android Auto** (`car/`), lectura pasiva **OBD-II** (`obd/`) y `NavigationViewModel`. |
| **`:watchdog`** | Módulo auxiliar (`com.roadguard.watchdog`) | Módulo auxiliar incluido en el workspace Gradle (`settings.gradle.kts`). |

---

## 2. Versiones Verificadas del Stack Android

Definidas en [libs.versions.toml](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/gradle/libs.versions.toml), [gradle-wrapper.properties](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/gradle/wrapper/gradle-wrapper.properties), [app/build.gradle.kts](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/app/build.gradle.kts) y [road-ai/build.gradle.kts](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/road-ai/build.gradle.kts):

| Componente | Versión / Configuración |
| :--- | :--- |
| **Kotlin / Compose Compiler** | `2.2.10` (`org.jetbrains.kotlin.plugin.compose`) |
| **Android Gradle Plugin (AGP)** | `8.7.3` |
| **Gradle Wrapper** | `8.11.1` |
| **Java Toolchain / Bytecode** | JDK `17` (`JavaVersion.VERSION_17`) |
| **SDK Android** | `compileSdk = 35` · `targetSdk = 35` · `minSdk = 24` |
| **MapLibre Native Android SDK** | `org.maplibre.gl:android-sdk:13.8.0` |
| **AndroidX Car App (Android Auto)** | `androidx.car.app:app:1.7.0` y `app-projected:1.7.0` |
| **CameraX** | `1.4.1` (`camera-core`, `camera-camera2`, `camera-lifecycle`) |
| **Google LiteRT (TFLite)** | `com.google.ai.edge.litert:litert:1.0.1` |
| **Jetpack Compose BOM** | `2025.02.00` (Material 3 + Icons Extended) |
| **Coroutines / DataStore / Lifecycle** | Coroutines `1.9.0` · DataStore `1.1.2` · Lifecycle `2.8.7` |
| **Google Play Billing** | `com.android.billingclient:billing-ktx:7.1.1` |
| **Cliente HTTP / Tests JVM** | OkHttp `4.12.0` · JUnit Jupiter `5.11.4` |

---

## 3. Configuración del Entorno Local (Windows)

Para preparar `JAVA_HOME`, `ANDROID_HOME`, `ANDROID_SDK_ROOT` y `PATH` de forma portable sin rutas de usuario fijas, carga el script [roadguard-env.ps1](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/scripts/roadguard-env.ps1) mediante *dot-sourcing* desde la raíz del repositorio:

```powershell
. .\scripts\roadguard-env.ps1
```

El script respeta variables ya definidas en el sistema o busca automáticamente:
- **JDK 17:** `$env:LOCALAPPDATA\RoadGuardTools\jdk17\jdk-17*` (y rutas estándar de Adoptium/Java/Microsoft si aplica).
- **Android SDK:** `$env:LOCALAPPDATA\Android\Sdk` (añadiendo `platform-tools` y `cmdline-tools\latest\bin` al `PATH`).

---

## 4. Compilación y Pruebas Unitarias

### En Windows (PowerShell tras cargar `roadguard-env.ps1`)
```powershell
cd android
.\gradlew.bat :core-navigation:test :road-ai:testDebugUnitTest :watchdog:testDebugUnitTest :app:assembleDebug --stacktrace
```

### En Linux / macOS / CI
```bash
cd android
chmod +x ./gradlew
./gradlew :core-navigation:test :road-ai:testDebugUnitTest :watchdog:testDebugUnitTest :app:assembleDebug --stacktrace
```

Artefacto generado en debug:
- `android/app/build/outputs/apk/debug/app-debug.apk`

---

## 5. Depuración USB con Backend Local (`adb reverse`)

La configuración de red separa estrictamente la variante **`debug`** de **`release`**:

| Variante | `BuildConfig.API_BASE_URL` | Política de Tráfico en Texto Plano |
| :--- | :--- | :--- |
| **`debug`** | `http://127.0.0.1:8000/v1` | [network_security_config.xml](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/app/src/debug/res/xml/network_security_config.xml) establece `<base-config cleartextTrafficPermitted="false" />` y habilita `cleartextTrafficPermitted="true"` **exclusivamente** para `127.0.0.1` y `localhost` a través de [src/debug/AndroidManifest.xml](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/app/src/debug/AndroidManifest.xml). |
| **`release`** | `https://api.roadguard.es/v1` | Sin excepción de texto plano; `HTTPS` obligatorio y R8/shrinkResources activados. |

### Pasos para probar en dispositivo físico conectado por USB
1. Arranca el backend local en el puerto `8000` (desde la raíz del proyecto):
   ```powershell
   python -m roadguard_api.server
   ```
   *(con `PYTHONPATH=backend` o definiendo `ROADGUARD_PORT=8000`).*
2. Conecta el teléfono con depuración USB activa y crea el túnel inverso:
   ```powershell
   adb reverse tcp:8000 tcp:8000
   ```
3. Instala y lanza el APK `debug`:
   ```powershell
   adb install -r android\app\build\outputs\apk\debug\app-debug.apk
   ```

---

## 6. Compatibilidad Android Auto y OBD-II Solo Lectura

### Android Auto (`CarAppService`)
- Registrado en [AndroidManifest.xml](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/app/src/main/AndroidManifest.xml) con `RoadGuardCarAppService`, intent-filter `androidx.car.app.CarAppService` + categoría `androidx.car.app.category.NAVIGATION`, permisos `androidx.car.app.NAVIGATION_TEMPLATES` y `androidx.car.app.ACCESS_SURFACE`, y descriptor [automotive_app_desc.xml](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/app/src/main/res/xml/automotive_app_desc.xml).
- [RoadGuardCarNavigationScreen.kt](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/app/src/main/java/com/roadguard/gps/car/RoadGuardCarNavigationScreen.kt) utiliza `NavigationTemplate` (`RoutingInfo`, `Step`, `TravelEstimate`, máx. 3 botones en `ActionStrip`) y `SurfaceCallback` de alto contraste sin proyectar vídeo ni feed de cámara `ROAD AI` en la pantalla del vehículo.
- En builds `debug`, `RoadGuardCarAppService` habilita `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` para pruebas con el **Desktop Head Unit (DHU)**; en `release`, aplica `HostValidator.Builder` con `androidx.car.app.R.array.hosts_allowlist_sample`.

### OBD-II Bluetooth (Estrictamente Solo Lectura)
- [Obd2ReadOnlyParser.kt](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/core-navigation/src/main/kotlin/com/roadguard/core/Obd2ReadOnlyParser.kt) y [Obd2ReadOnlyService.kt](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/android/app/src/main/java/com/roadguard/gps/obd/Obd2ReadOnlyService.kt) permiten **exclusivamente** comandos de inicialización pasiva segura (`ATZ`, `ATE0`, `ATL0`, `ATS0`, `ATH0`, `ATSP0`) y los PIDs de solo lectura del Modo `01`:
  - `010D` — Velocidad del vehículo (apoyo en túneles como M-30 Calle 30).
  - `010C` — Revoluciones por minuto (RPM).
  - `0105` — Temperatura del refrigerante.
  - `012F` — Nivel de combustible.
  - `0142` — Tensión del módulo de control.
- Cualquier comando fuera de la lista blanca (borrado de códigos DTC `04`, escritura en ECU o control activo) es bloqueado antes de transmitirse por el socket Bluetooth SPP (`BLUETOOTH_SCAN` declarado con `usesPermissionFlags="neverForLocation"`).
