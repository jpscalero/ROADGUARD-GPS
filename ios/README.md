# Plataforma Apple iOS + Apple CarPlay (`ios/`, Fase 6)

Implementación nativa para el ecosistema Apple en **Swift 5.9+**, **SwiftUI**, **MapLibre Native iOS**, **CoreLocation**, **AVSpeechSynthesizer** y **Apple CarPlay (`CarPlay.framework`)**, manteniendo paridad arquitectónica completa con el núcleo Android (`:core-navigation`) y soporte multilingüe para España y expansión europea.

> **Estado de compilación en este entorno:** La base de código Swift ha sido desarrollada y verificada estructuralmente; dado que el entorno de autoría es Windows (sin `Xcode` ni toolchain `swiftc` de Apple), **la compilación real con `xcodebuild` / `swift build` debe ejecutarse en macOS o en el job `ios-swift-verification` de GitHub Actions (`macos-latest`)**.

---

## 1. Estructura del Módulo

```text
ios/
├── Package.swift                               # Swift Package (swift-tools-version: 5.9)
├── Sources/RoadGuardCore/                      # Librería pura Foundation (multiplataforma iOS/macOS)
│   ├── RoadModels.swift                        # Modelos de dominio, preferencias, Predict y OBD-II
│   ├── SpatialMath.swift                       # Haversine, proyección en polilínea y curvatura de Menger
│   ├── SpeedLimitEvaluator.swift               # Márgenes 0/3/5/10/15, histéresis y regla RV-01 UNKNOWN
│   ├── AlertFilterEngine.swift                 # Anti-paralelas, sentido contrario, cooldown y geo-compliance
│   ├── RoadGuardPredictEngine.swift            # Motor predictivo contextual etiquetado como INFERRED
│   ├── Obd2ReadOnlyParser.swift                # Parser ELM327 estrictamente de solo lectura
│   └── SubscriptionModels.swift                # Catálogo ético FREE/PREMIUM/PREMIUM_PLUS y EntitlementPolicy
├── Tests/RoadGuardCoreTests/
│   └── RoadGuardCoreTests.swift                # Suite XCTest (6 métodos) de paridad, Predict, OBD-II y planes
└── RoadGuardApp/                               # Capa de aplicación SwiftUI + Servicios + CarPlay
    ├── Info.plist                              # Permisos GNSS/Audio/Cámara opcional y escena CarPlay
    ├── RoadGuardApp.swift                      # Punto de entrada @main SwiftUI y TabView principal
    ├── AppViewModel.swift                      # Estado compartido iOS/CarPlay, paleta Noche Asfalto/Día Solar y RGPD
    ├── LocationManagerService.swift            # CLLocationManager 1 Hz en segundo plano y watchdog de túneles
    ├── VoiceAlertService.swift                 # AVSpeechSynthesizer + AVAudioSession (.duckOthers) + 4 prioridades
    ├── MapLibreMapView.swift                   # UIViewRepresentable sobre MapLibre iOS + atribución OSM
    ├── NavigationView.swift                    # HUD de conducción, velocímetro tabular y disco R-301 / "--"
    ├── SearchRoutesView.swift                  # Comparador de rutas, distintivo ZBE y bloqueo > 10 km/h
    ├── SettingsView.swift                      # Perfiles, márgenes, distancias, idioma, tema, planes y geo-compliance
    ├── StoreKitSubscriptionManager.swift       # Gestor StoreKit 2 (#if canImport(StoreKit)) con SKUs oficiales
    ├── SubscriptionsView.swift                 # Pantalla de suscripciones Mensual/Anual, matriz y restauración
    ├── PrivacyView.swift                       # Controles RGPD opt-in, exportación JSON (Art. 20) y borrado (Art. 17)
    ├── CarPlaySceneDelegate.swift              # CPTemplateApplicationSceneDelegate con plantillas oficiales
    └── Resources/Localizable.xcstrings         # String Catalog (77 claves) en es-ES, ca, eu, gl y en
```

---

## 2. Librería Pura `RoadGuardCore` (`Package.swift`)

Definida en [`Package.swift`](Package.swift) para plataformas `.iOS(.v16)` y `.macOS(.v13)` utilizando únicamente `Foundation`, sin dependencias binarias externas en el paquete para facilitar su compilación y prueba en cualquier pipeline SwiftPM:

- **`RoadModels.swift`:** Paridad exacta con `com.roadguard.core` (`EnforcementCategory` separando estrictamente `RADAR`, `CAMERA` y `CONTROL`; `SpeedLimitKind`, `SourceKind`, `VerificationState`, `AlertPriority`, `RoadProfile`, `GeoCountry`, `AudioOutputMode`, `RoadElement`, `ActiveAlert`, `AlertPreferences`) junto a los modelos `RoadPredictAssessment` y `Obd2ParseOutcome`.
- **`SpatialMath.swift`:** Geodesia Haversine, rumbo inicial, diferencia angular normalizada en cruce `360°/0°`, distancia punto-segmento, proyección en polilínea (`projectOntoPolyline`), proyección sobre vector de avance (`projectOntoHeadingVector`) y cálculo de **curvatura de Menger** ($\kappa = \frac{4\Delta}{abc}$ y radio $R = 1/\kappa$).
- **`SpeedLimitEvaluator.swift`:** Evaluación de márgenes permitidos (`0, 3, 5, 10, 15 km/h`), histéresis de `2 km/h` anti-parpadeo, precedencia `TEMPORARY > VARIABLE > SPECIFIC > GENERAL > UNKNOWN` y cumplimiento de la regla **RV-01** (si `limitKind == .UNKNOWN` o límite nulo/inválido, jamás inventa un límite ni emite falsos excesos).
- **`AlertFilterEngine.swift`:**
  - Corredor lateral estricto (`15 m` en autopista/autovía, `22 m` en urbana/convencional) para descartar vías de servicio paralelas.
  - Filtrado direccional (`<= 35°` en segmento / `<= 45°` en curva) para descartar elementos en sentido contrario.
  - Distancias configurables (`100..2000 m`) y modo `Automático` dependiente de velocidad y perfil (`150..1200 m`).
  - Deduplicación multi-fuente (`OFFICIAL > OPEN_MAP > COMMUNITY > VISUAL_AI > INFERRED`), cooldown mínimo (`20 s`) y cumplimiento geo-legal transfronterizo (`ES`, `FR` *Zone de danger*, `DE` bloqueo de `RADAR`/`CAMERA`, `CH` bloqueo estricto de `enforcementCategory`).
- **`RoadGuardPredictEngine.swift`:** Analiza la polilínea futura mediante curvatura de Menger, tramos INVIVE, densidad histórica de incidentes y meteorología AEMET; toda salida se marca obligatoriamente como `source = .INFERRED`, `verificationState = .INFERRED` y `claimsConfirmedRadar = false`, sin inventar límites reglamentarios.
- **`Obd2ReadOnlyParser.swift`:** Parser ELM327 de **solo lectura** para asistencia de velocidad en túneles:
  - Lista blanca estricta (`ATZ`, `ATE0`, `ATL0`, `ATS0`, `ATSP0`, `ATH0`, `ATRV`, `0100`, `0105`, `010C`, `010D`).
  - Bloquea comandos de escritura, borrado de DTCs (`04`) o tramas UDS/CAN arbitrarias devolviendo `.WRITE_COMMAND_BLOCKED`.
  - Decodifica PID `0x0D` (velocidad), `0x0C` (RPM), `0x05` (temperatura refrigerante) y `ATRV` (voltaje), activando `shouldFallbackToGnss = true` ante `NO DATA`, `CAN ERROR` o respuestas corruptas de dongles clones.

- **`SubscriptionModels.swift`:** Catálogo real `SubscriptionCatalog` (`FREE` `0,00 €`, `PREMIUM` `2,99 €/mes` o `24,99 €/año`, `PREMIUM_PLUS` `5,99 €/mes` o `49,99 €/año`) y `EntitlementPolicy` con límites de vehículos (`1`, `3`, ilimitados) garantizando el `100 %` de la seguridad vial esencial en `FREE`.

La suite [`RoadGuardCoreTests.swift`](Tests/RoadGuardCoreTests/RoadGuardCoreTests.swift) (`6` métodos `XCTest`) cubre `SpatialMath`, `AlertFilterEngine`, `SpeedLimitEvaluator`, `RoadGuardPredictEngine`, `Obd2ReadOnlyParser` y `SubscriptionCatalog`/`EntitlementPolicy`.

---

## 3. Aplicación SwiftUI (`RoadGuardApp`) y Servicios Nativos

- **Tema adaptativo y ergonómico:** Paleta propia *Copiloto Técnico de Precisión* definida en [`AppViewModel.swift`](RoadGuardApp/AppViewModel.swift) con modo oscuro predominante **«Noche Asfalto»** (`#0B0F14`) y modo claro de alto contraste **«Día Solar»** (`#F4F6F9`), cifras tabulares (`.monospacedDigit()`), controles de conducción `>= 56–64 pt` y bloqueo automático de edición en marcha (`currentSpeedKmh > 10`).
- **Localización GNSS (`LocationManagerService.swift`):** `CLLocationManager` configurado para navegación automotriz (`kCLLocationAccuracyBestForNavigation`, `allowsBackgroundLocationUpdates = true`), filtrado de saltos multipath (`> 240 km/h` o precisión `> 75 m`) y watchdog de pérdida/recuperación en túneles.
- **Voz y audio vehicular (`VoiceAlertService.swift`):** `AVSpeechSynthesizer` con prioridad `es-ES` y adaptación al idioma activo (`ca-ES`, `eu-ES`, `gl-ES`, `en-GB`), `AVAudioSession` con `.duckOthers` y soporte `AUTO_A2DP` / `BLUETOOTH_HFP_SCO` / `PHONE_SPEAKER` ordenado por las 4 prioridades (`AlertPriority`).
- **Mapa nativo (`MapLibreMapView.swift`):** `UIViewRepresentable` sobre `MapLibre` iOS (`#if canImport(MapLibre)` con respaldo `#if canImport(MapKit)` cuando se compila sin el binario de MapLibre), estilo nocturno/diurno, caída offline segura, botón de recentrado `56 × 56 pt` y atribución visible `© OpenStreetMap contributors`.
- **Pantallas SwiftUI y StoreKit 2:** [`RoadGuardApp.swift`](RoadGuardApp/RoadGuardApp.swift), [`NavigationView.swift`](RoadGuardApp/NavigationView.swift), [`SearchRoutesView.swift`](RoadGuardApp/SearchRoutesView.swift) (comparador de rutas y distintivo ambiental ZBE), [`SettingsView.swift`](RoadGuardApp/SettingsView.swift), [`SubscriptionsView.swift`](RoadGuardApp/SubscriptionsView.swift) + [`StoreKitSubscriptionManager.swift`](RoadGuardApp/StoreKitSubscriptionManager.swift) (`StoreKit 2` con `#if canImport(StoreKit)`) y [`PrivacyView.swift`](RoadGuardApp/PrivacyView.swift) (principio de cero historial continuo por defecto, toggles opt-in, exportación JSON Art. 20 y borrado inmediato Art. 17 RGPD).

---

## 4. Integración Apple CarPlay (`CarPlaySceneDelegate.swift`)

Implementada en [`CarPlaySceneDelegate.swift`](RoadGuardApp/CarPlaySceneDelegate.swift) y declarada en [`Info.plist`](RoadGuardApp/Info.plist) mediante `CPTemplateApplicationSceneSessionRoleApplication`:

- Conforma `CPTemplateApplicationSceneDelegate` y `CPMapTemplateDelegate`.
- Utiliza exclusivamente plantillas certificadas de navegación (`CPMapTemplate`, `CPNavigationSession`, `CPManeuver`, `CPTravelEstimates`, `CPNavigationAlert`), sin entradas de texto en movimiento ni proyección de vídeo/cámara en la pantalla del vehículo.
- Comparte estado en tiempo real con el teléfono a través de `AppViewModel.shared` (maniobra siguiente, distancia, ETA, silenciado de voz, recentrado, simulación DEMO y alertas respetando `ES/FR/DE/CH` y diferenciando `Cámara tráfico (NO radar)` frente a `Radar`).

---

## 5. Soporte Multilingüe (`Localizable.xcstrings`)

El catálogo [`RoadGuardApp/Resources/Localizable.xcstrings`](RoadGuardApp/Resources/Localizable.xcstrings) contiene **77 claves** traducidas íntegramente en los **5 idiomas** configurados en `Info.plist` (`CFBundleLocalizations`):

| Código | Idioma | Uso principal |
| :--- | :--- | :--- |
| `es-ES` | Castellano (España) | Idioma base (`sourceLanguage`) y locución DGT por defecto. |
| `ca` | Català | Cooficial España / soporte autonómico SCT. |
| `eu` | Euskara | Cooficial España / soporte autonómico DT-GV. |
| `gl` | Galego | Cooficial España. |
| `en` | English | Expansión internacional y usuarios extranjeros. |

---

## 6. Pasos Reales en macOS + Xcode para Compilar y Habilitar CarPlay

1. **Prerrequisitos en macOS:**
   - macOS con **Xcode 15.4 o superior** (iOS SDK 17+ y soporte para String Catalog `.xcstrings`).
   - Cuenta **Apple Developer Program** activa para firma de dispositivos físicos y provisión de CarPlay.

2. **Probar la librería pura `RoadGuardCore` por línea de comandos (SwiftPM):**
   ```bash
   cd ios
   swift package dump-package
   swift build
   swift test
   ```

3. **Crear/configurar el proyecto de app iOS en Xcode:**
   - En Xcode (`File > New > Project > iOS App` o generando proyecto con XcodeGen/Tuist sobre `ios/`), añade los archivos de `ios/RoadGuardApp/` al target de aplicación y enlaza el paquete local `ios/` (`RoadGuardCore`) en **Frameworks, Libraries, and Embedded Content**.
   - Añade la dependencia Swift Package de **MapLibre Native iOS** (`https://github.com/maplibre/maplibre-gl-native-distribution`) al target `RoadGuardApp` para activar el renderizado `MLNMapView` dentro de `MapLibreMapView.swift`.
   - Establece `Info.plist` del target apuntando a `RoadGuardApp/Info.plist` y habilita las **Capabilities**:
     - `Background Modes`: marca **Location updates** y **Audio, AirPlay, and Picture in Picture**.

4. **Solicitar y configurar el *entitlement* de Apple CarPlay:**
   - Las aplicaciones de navegación en CarPlay requieren aprobación manual de Apple: solicita el *entitlement* de navegación CarPlay (`com.apple.developer.carplay-navigation`) desde el portal de **Apple Developer > Account > CarPlay Entitlement Request**, justificando la categoría *Navigation* y el uso exclusivo de `CPMapTemplate` / `CPNavigationSession`.
   - Una vez aprobado por Apple, genera un **Provisioning Profile** específico con el *entitlement* habilitado, añádelo al archivo `.entitlements` del target en Xcode (`<key>com.apple.developer.carplay-navigation</key><true/>`) y verifica la escena en el **CarPlay Simulator** de Xcode (`I/O > External Displays > CarPlay`).
