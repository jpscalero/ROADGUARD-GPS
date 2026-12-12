# 10. Plan de Desarrollo — ROADGUARD GPS

**Fase de Diseño (Parte 28 — Referencia a Fases 1–6 de Parte 27)**  
**Ámbito inicial:** España (Red estatal DGT, Cataluña SCT, País Vasco DT-GV y redes municipales/ZBE; expansión iOS y UE en Fase 6)  
**Principio rector:** *Phase-Gate estricto en Fase 1.* La **Fase 1 (MVP Funcional Android)** debe implementarse, validarse en corredores sintéticos (`SYNTH-*` de [11_plan_pruebas.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/11_plan_pruebas.md)) y en carretera real cumpliendo el 100 % de su *Definition of Done* antes de avanzar a las Fases 2 a 6.

---

## 1. Visión General y Mapa de Fases (Fases 1–6)

ROADGUARD GPS se construye de forma incremental sobre la arquitectura definida en [02_arquitectura_tecnica.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/02_arquitectura_tecnica.md) y los requisitos de [01_documento_requisitos.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/01_documento_requisitos.md), priorizando la seguridad vial, el cumplimiento normativo español y la regla inviolable de **nunca inventar límites ni disponibilidad**.

| Fase | Nombre | Enfoque Principal (Parte 27) | Duración Estimada | Equipo Base Recomendado | Hito de Salida (Gate) |
| :--- | :--- | :--- | :---: | :--- | :--- |
| **Fase 1** | **MVP Funcional Android** | Mapa MapLibre `13.8.0`, GPS + ForegroundService (`location`), navegación A→B (Valhalla), velocidad + límites conocidos/desconocidos, radares fijos DGT NAP, STOP, Ceda el paso, Pasos de peatones, Semáforos, Voz TTS + Bluetooth, configuración básica | **12 semanas** (6 sprints de 2 sem.) | 2 Senior Android, 1 Backend/GIS, 0,5 QA/Campo | Suite `SYNTH-01`..`SYNTH-10` verde + piloto real ≥ 300 km + 100 % DoD Fase 1 |
| **Fase 2** | **Offline, Vehículos Pesados, ZBE y Android Auto** | Mapas/rutas offline por provincia/CCAA (`libvalhalla` JNI / contingencia GraphHopper, SHA-256), comparador hasta 3 rutas, guía de carriles, perfiles `CAR`/`MOTORCYCLE`/`VAN`/`TRUCK`/`CAMPER`, ZBE + recarga DGT NAP, **Android Auto** (`NavigationTemplate`) | **10 semanas** | 2 Android/Car, 1 Backend/GIS, 1 QA DHU/Vehículo | Descarga offline verificada + aprobación Android Auto categoría *Navigation* |
| **Fase 3** | **Comunidad, Trust Engine, Conectores Autonómicos y OBD-II** | Feeds DATEX II v3.7 SCT Cataluña y DT-GV Euskadi, delta sync (`ETag`) + SSE/WS, **Road Community** (peligros objetivos sin controles policiales), **Trust Engine** (Parte 22.2) e integración opcional **OBD-II Bluetooth** para túneles/diagnóstico | **8 semanas** | 2 Android, 1–2 Backend, 1 QA Hardware/Campo | Frescura feeds `< 60 s`, Trust Engine operativo y validación OBD-II en ≥ 5 dongles |
| **Fase 4** | **AEMET, Monetización Ética, Stats y ROADGUARD PREDICT** | Avisos AEMET OpenData CAP v1.2 + PMV, precios combustible MITECO/parkings con dato real, **Road Stats** (export GPX/CSV/JSON), **ROADGUARD PREDICT** (`INFERRED`), planes `FREE`/`PREMIUM`/`PREMIUM_PLUS` (0 anuncios) y export/borrado RGPD | **8 semanas** | 2 Android, 1 Backend/Data, 1 QA | Flujos Play Billing E2E 100 %, capa `INFERRED` separada y exportación RGPD operativa |
| **Fase 5** | **ROAD AI (Visión Artificial en Dispositivo Android)** | `CameraX` + **Google LiteRT (TFLite)** `CompiledModel` NPU/GPU para señales `ES:R-301`, `ES:R-100`, `ES:P-18` y semáforos, 100 % on-device sin subida de vídeo, con gobernador térmico automático | **10 semanas** | 1 ML/LiteRT, 2 Android, 1 QA Campo | Precisión diurna `≥ 90 %` señales ES sin throttling crítico tras 45 min conducción |
| **Fase 6** | **iOS Nativo, CarPlay, Geo-Compliance y Escala UE** | Cliente Swift + SwiftUI + MapLibre iOS, **Apple CarPlay** (`CPMapTemplate` + `CPNavigationAlert`), **Geo-Compliance Engine** (`ES`, `FR`, `DE`, `CH`), StoreKit 2 y expansión DATEX II Europa | **14 semanas** | 2 Senior iOS, 1 Backend/GIS, 1 QA | CarPlay entitlement aprobado + lanzamiento App Store + tests fronterizos `FR`/`DE`/`CH` |

---

## 2. Regla de Oro de Secuenciación: Cierre Total de Fase 1 Antes de Fases 2–6

Queda prohibido iniciar épicas funcionales de las Fases 2 a 6 mientras la **Fase 1** no haya superado íntegramente su **Exit Gate**:

1. **Estabilidad en segundo plano:** `NavigationForegroundService` (`foregroundServiceType="location"`) mantiene captura GNSS a 1 Hz y locuciones TTS durante ≥ 2 horas continuas con pantalla bloqueada o en segundo plano, sin `ForegroundServiceStartNotAllowedException` ni ANR.
2. **Precisión espacial en España:** Tasa de falsos positivos `< 1,5 %` en vías de servicio paralelas (M-30 lateral vs tronco, A-2, A-6) y sentido contrario, validada en corredores sintéticos (`SYNTH-04`, `SYNTH-05`) y trazas reales.
3. **Veracidad absoluta de límites (`RV-01`):** Cero límites inventados. Ante ausencia de `maxspeed` o tipología inequívoca, el velocímetro muestra `DESCONOCIDO` (`--`) y suprime la alerta acústica de exceso.
4. **Audio vehicular confiable:** Locuciones TTS en español con `AudioFocus` (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) y conmutación verificada Bluetooth A2DP y HFP/SCO (con retardo calibrado para radios FM) sin cortar las primeras sílabas.

---

## 3. Desglose Detallado por Fases

### Fase 1: MVP Funcional Android (Prioridad Absoluta)

#### 3.1 Entregables Técnicos
1. **Mapa Vectorial (`MapLibre Native Android SDK 13.8.0`):**
   - Integración de `org.maplibre.gl:android-sdk:13.8.0` (backend Vulkan por defecto; evaluación de `org.maplibre.gl:android-sdk-opengl:13.8.0` para GPUs antiguas sin soporte Vulkan estable) dentro de Jetpack Compose (`AndroidView` + `LifecycleEventObserver`).
   - Estilos vectoriales propios diurno y nocturno de alto contraste para salpicadero, consumo de vector tiles OSM España, *puck* suavizado y cámara orientada por rumbo (2D/3D) con botón de recentrado.
2. **Motor GNSS y Servicio en Primer Plano (`ForegroundService`):**
   - `NavigationForegroundService` con `android:foregroundServiceType="location"`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION` (con divulgación prominente previa) y `FOREGROUND_SERVICE_LOCATION` (Android 14/15+).
   - Arranque exclusivamente por acción explícita del usuario (iniciar ruta o modo conducción libre *Free Drive*) y cierre limpio al finalizar trayecto.
   - `FusedLocationProviderClient` (1 Hz) con filtrado de muestras de baja calidad (`accuracy > 50 m`, velocidades implícitas `> 220 km/h`) y congelación de rumbo en parado (`< 8 km/h`).
3. **Navegación Básica A→B:**
   - Geocodificación básica de destinos en España (OSM) y selección sobre mapa.
   - Cálculo de ruta vía backend propio **Valhalla** (FastAPI + Docker UE, perfil coche), visualización de polilínea, panel de siguiente maniobra, distancia y ETA.
   - Recálculo automático *off-route* ante desvío `> 35 m` sostenido `≥ 3 s` (con cooldown mínimo `5 s` entre recálculos).
4. **Velocímetro y Motor de Límites de Velocidad (5 Estados):**
   - Velocímetro GNSS suavizado (filtro EMA/Kalman 1D) y evaluación estricta del límite vigente en cinco categorías diferenciadas:
     - `GENERAL`: norma reglamentaria RGC España por tipología inequívoca de vía (marcada como norma genérica).
     - `ESPECIFICO`: `maxspeed` explícito OSM respetando sentido (`forward`/`backward`).
     - `TEMPORAL`: condiciones temporales (`maxspeed:conditional` / obra señalizada).
     - `VARIABLE`: tramos con pórticos o señalización variable (`maxspeed:variable=yes`).
     - `DESCONOCIDO`: sin dato fiable (`--`), **prohibido inventar** y sin disparo de alerta de exceso.
   - **Márgenes de alerta configurables:** `0, 3, 5, 10, 15 km/h` con histéresis de salida (`-2 a -3 km/h`) para impedir bucles sonoros al oscilar en el umbral.
5. **Radares Fijos (DGT NAP) y Alertas Viales Críticas OSM:**
   - **Radares fijos** ingeridos desde la fuente oficial autorizada **Punto de Acceso Nacional de la DGT (`nap.dgt.es`)**, almacenados en `SQLite/Room` con índice espacial R-Tree en el teléfono para respuesta offline `< 15 ms`. *(En Fase 1 se indica explícitamente al usuario el ámbito estatal DGT hasta activar conectores completos SCT Cataluña y DT-GV Euskadi).*
   - **Señales de seguridad OSM España:** extracción curada e indexada de **STOP** (`highway=stop`), **Ceda el paso** (`highway=give_way`), **Pasos de peatones** (`highway=crossing`) y **Semáforos** (`highway=traffic_signals`).
6. **Motor Espacial Anti-Falsos-Positivos y Disparo:**
   - Proyección sobre polilínea de ruta activa (o corredor proyectado en *Free Drive*) con corredor lateral estricto (`≤ 15 m` junto a vía de servicio; `≤ 22 m` en vía única).
   - Comparación angular de rumbo (`|Δθ| ≤ 35°` en recta; validación topológica en enlaces) para descartar vías paralelas y sentido contrario.
   - **Distancias de preaviso configurables:** `100, 150, 250, 300, 500, 750, 1000, 1500, 2000 m` + **Modo Automático** (`15–25 s` de antelación escalados por velocidad y tipo de vía).
   - **Cooldown mínimo** (`≥ 45–90 s` por elemento/dirección + histéresis de rebase) y **filtro anti-duplicados** (agrupación en clúster `≤ 75–120 m`).
7. **Voz TTS y Enrutamiento Bluetooth:**
   - Síntesis en español (`es-ES`) mediante `TextToSpeech` con cola priorizada y bloqueo de teclado/interacción compleja por encima de `10 km/h` (art. 18 RGC).
   - Gestión de `AudioFocus` (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) + modos Bluetooth: **A2DP multimedia**, **HFP/SCO** (con retardo calibrable `800–1200 ms` para radios FM de coche) y **Altavoz del teléfono**.
8. **Configuración Básica:**
   - Ajuste de distancia de preaviso (`100`..`2000 m` o `AUTO`), margen de exceso (`0, 3, 5, 10, 15 km/h`), activación independiente por categoría (Radares, STOP, Ceda, Pasos, Semáforos), modo de audio Bluetooth, prueba de voz en Ajustes y tema día/noche.

#### 3.2 Dependencias Técnicas de Fase 1
- Extracto `spain-latest.osm.pbf` procesado en PMTiles (Planetiler) + servidor Valhalla operativo en Docker UE.
- Ingestor automatizado de radares fijos de `nap.dgt.es` + parser topológico de señales OSM España (`maxspeed*`, `stop`, `give_way`, `crossing`, `traffic_signals`).
- Terminales físicos Android 10–15 (incluyendo Pixel, Samsung OneUI y Xiaomi HyperOS) y al menos 2 equipos de audio de coche reales para pruebas Bluetooth.

#### 3.3 Criterios de Aceptación ("Definition of Done") — Fase 1
- [ ] Cobertura de tests unitarios `≥ 85 %` en lógica geodésica, rumbo, proyección en polilínea, clasificación de los 5 estados de límite, márgenes `{0, 3, 5, 10, 15}`, deduplicación y cooldown.
- [ ] Superación al `100 %` de los escenarios aplicables en corredores sintéticos `SYNTH-01` a `SYNTH-10` ([11_plan_pruebas.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/11_plan_pruebas.md)).
- [ ] Validación en ruta real con **conductor + copiloto operador** (`≥ 300 km` cubriendo M-30/A-2 lateral vs tronco, casco urbano, túnel corto y carretera convencional).
- [ ] Evidencia grabada de cumplimiento Play Store para `ACCESS_BACKGROUND_LOCATION` (divulgación prominente) y `FOREGROUND_SERVICE_LOCATION` en Android 14/15.
- [ ] Pruebas Bluetooth A2DP + HFP/SCO superadas sin cortes de primera sílaba.

#### 3.4 Métricas de Salida (Exit Gate) — Fase 1
- **Falsos positivos en vías paralelas / sentido contrario:** `< 1,5 %` en trazas reales (y `0 %` en `SYNTH-04` / `SYNTH-05`).
- **Recall sobre radares fijos DGT NAP en ruta de prueba:** `100 %`.
- **Precisión de distancia de disparo:** dentro de `[d_config - 35 m, d_config + 20 m]` a 120 km/h (`RNF-01`: latencia disparo `< 250 ms`).
- **Estabilidad y energía:** Crash-free sessions `≥ 99,5 %`, `0` ANRs en pruebas de `≥ 2 h` en segundo plano, consumo `≤ 9 %`/h con pantalla activa y `≤ 4 %`/h en segundo plano con pantalla bloqueada.

---

### Fase 2: Offline, Vehículos Pesados, ZBE y Android Auto

- **Entregables:**
  1. **Offline Manager (`RF-049`..`RF-052`):** Descarga resumible con verificación **SHA-256** de paquetes por provincia/CCAA o España completa (PMTiles + grafo offline + SQLite de señales/radares). Opción preferente `libvalhalla` vía NDK/JNI, con plan de contingencia documentado en GraphHopper embebido si la compilación cruzada compromete el plazo.
  2. **Rutas Avanzadas y Perfiles de Vehículo:** Comparador de hasta 3 rutas, guía visual de carriles (`turn:lanes`) y carteles de salida, restricciones físicas (`CAR`, `MOTORCYCLE`, `VAN`, `TRUCK`, `CAMPER` con altura, anchura, longitud, MMA, eje y ADR).
  3. **ZBE y Puntos de Recarga NAP:** Polígonos ZBE en España evaluados frente al distintivo ambiental DGT (`0`, `ECO`, `C`, `B`, `Sin distintivo`) y capa estática de recarga NAP (sin inventar ocupación en tiempo real).
  4. **Android Auto:** Implementación oficial con `androidx.car.app` (`NavigationTemplate`, `RoutePreviewNavigationTemplate`, `NavigationAlert`) y superficie de mapa MapLibre en `SurfaceCallback`.
- **Dependencias:** Estabilidad de `libvalhalla` NDK o GraphHopper offline; pruebas en **Desktop Head Unit (DHU)** y unidades Android Auto reales; actualización de ordenanzas ZBE en NAP/OSM.
- **DoD y Métricas de Salida:** Conmutación a modo offline en modo avión con `≥ 99 %` recall en radares fijos cacheados y `0` crashes; aprobación de calidad *Android for Cars* y categoría `Navigation` en Google Play; renderizado en unidad de coche `≥ 30 FPS`.

### Fase 3: Comunidad, Trust Engine, Conectores Autonómicos y OBD-II

- **Entregables:**
  1. **Cobertura Oficial Autonómica Completa:** Conectores DATEX II v3.7 independientes para **SCT Cataluña** y **DT-GV Euskadi**, integrando radares fijos/tramo/foto-rojo, tramos INVIVE e incidencias SRTI en `< 60 s`.
  2. **Sincronización Delta y Streaming:** API REST con `ETag`/cursores + canal en tiempo real **SSE/WebSocket** con cola local resiliente (*outbox*).
  3. **Road Community + Trust Engine (Parte 22.2):** Reportes en `≤ 2` toques o voz limitados estrictamente a peligros viales objetivos (accidente, vehículo detenido, obstáculo, obras, firme deslizante — **prohibido** reportar controles policiales/alcoholemia según [14_riesgos_legales.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/14_riesgos_legales.md)). Motor de reputación, anti-spam y expiración TTL en PostGIS + Redis.
  4. **OBD-II Bluetooth (Opcional / Asistencia en Túneles):** Lectura de velocidad CAN (PID `0x0D`), RPM y refrigerante con lista blanca de dongles BLE/ELM327 certificados para mejorar el *Dead Reckoning* en túneles largos (M-30 Calle 30).
- **Dependencias:** Disponibilidad de endpoints SCT/DT-GV; despliegue de clúster Redis Pub/Sub y workers ARQ/Taskiq; hardware OBD-II real en vehículos combustión, híbridos y EV.
- **DoD y Métricas de Salida:** Lag `< 15 s` desde parseo XML hasta evento SSE; `0` reportes duplicados al reconectar tras corte de red (`QA-OFF-01`); error de distancia en túnel de `≥ 2 km` con OBD-II `< 4 %` y `0` interferencias en bus CAN.

### Fase 4: AEMET, Monetización Ética, Road Stats y ROADGUARD PREDICT

- **Entregables:**
  1. **Meteorología Oficial y PMV:** Ingesta **AEMET OpenData CAP v1.2** (nieve, hielo, niebla, viento, lluvia intensa mapeados al corredor de ruta) e integración informativa de Paneles de Mensaje Variable (PMV) DGT.
  2. **Precios de Combustible y Contexto Vial:** Gasolineras en ruta con precios del feed público oficial **MITECO (Geoportal Hidrocarburos)** y parkings sin disponibilidad inventada (`RV-02`).
  3. **Road Stats (`RF-060`..`RF-062`) y RGPD:** Estadísticas privadas exportables (JSON/CSV/GPX) + flujos automatizados Art. 17 (borrado/anonimización) y Art. 20 (exportación) RGPD.
  4. **ROADGUARD PREDICT (`RF-053`..`RF-055`):** Capa predictiva de riesgo histórico y zonas frecuentes de vigilancia etiquetada obligatoriamente como `INFERRED` y separada visualmente de hechos oficiales.
  5. **Suscripciones Éticas (`FREE`, `PREMIUM`, `PREMIUM_PLUS`):** Google Play Billing con periodos de gracia, **0 anuncios invasivos** y **0 muros de pago en seguridad vial**.
- **Dependencias:** Cuenta Merchant Play Store, API AEMET OpenData y MITECO, validación jurídica de textos de privacidad y suscripciones.
- **DoD y Métricas de Salida:** `100 %` pruebas E2E de compra, renovación, gracia y restauración en Play Billing; trazas históricas anonimizadas recortando los primeros y últimos 300 m (`RNF-08`); separación `INFERRED` auditada en UI.

### Fase 5: ROAD AI — Visión Artificial Embarcada (Android)

- **Entregables:**
  1. **Pipeline `CameraX` + `Google LiteRT` (`com.google.ai.edge.litert:litert`):** Detección on-device acelerada por NPU/GPU de señales españolas (`ES:R-301-*` límites, `ES:R-100`, `ES:P-18` obras, semáforos y paneles temporales).
  2. **Privacidad Local Absoluta (`RF-057`):** Fotogramas procesados en memoria volátil y descartados al instante; prohibido almacenar o subir vídeo/imágenes de matrículas o rostros.
  3. **Fusión Temporal y Gobernador Térmico:** Exigencia de confirmación en `≥ 3` fotogramas coherentes (`confianza ≥ 0,80`) para avisar de posible discrepancia temporal frente al mapa (`RV-05`), junto con degradación de FPS (`8–10 FPS` → `3–4 FPS`) y apagado automático de seguridad por temperatura (`≥ 43 °C` batería o `THERMAL_STATUS_SEVERE`) sin afectar nunca al GPS.
- **Dependencias:** Dataset anotado de señales españolas (día, noche, lluvia, pórticos); dispositivos Android de referencia con NPU/GPU para cuantización INT8/FP16.
- **DoD y Métricas de Salida:** Precisión top-1 diurna `≥ 90 %`; latencia inferencia `< 45 ms`/frame; `0` cierres térmicos del terminal en pruebas de 45 min bajo sol veraniego simulado.

### Fase 6: iOS Nativo, CarPlay, Geo-Compliance y Expansión Europea

- **Entregables:**
  1. **App iOS Nativa (Swift + SwiftUI + MapLibre Native iOS):** Paridad completa de las Partes 1–25 (`CoreLocation` background, `AVAudioSession` A2DP/HFP, `StoreKit 2`, `LiteRT iOS / CoreML`).
  2. **Apple CarPlay:** Integración certificada con `CarPlay.framework` (`CPMapTemplate`, `CPNavigationSession`, `CPNavigationAlert`).
  3. **Geo-Compliance Engine Fronterizo (`14_riesgos_legales.md`):** Conmutación automática offline por polígonos ISO 3166-1: **España** (avisador legal), **Francia** (*Zones de danger* sin pin puntual), **Alemania** (desactivación automática de alertas de radar por StVO § 23 Abs. 1c) y **Suiza** (bloqueo estricto y purga local de capa de radares por Art. 57b SVG).
  4. **Expansión UE:** Tiles, Valhalla y conectores DATEX II para Portugal, Francia, Italia y Alemania.
- **Dependencias:** Aprobación manual de Apple del *entitlement* `com.apple.developer.carplay-navigation`; pruebas en CarPlay real; asesoría legal transfronteriza.
- **DoD y Métricas de Salida:** Aprobación App Store + CarPlay Review; crash-free `≥ 99,6 %`; `100 %` éxito en tests de transición fronteriza `ES→FR`, `FR→DE` y `FR/DE→CH`.

---

## 4. Reglas de Viabilidad y Alternativas Realistas frente a Dependencias Externas

| Función / Capacidad | Dependencia Externa o Limitación Física | Nivel de Viabilidad | Alternativa Realista y Regla de Producto |
| :--- | :--- | :---: | :--- |
| **Precios reales de combustible** | En España existe la API REST pública del **MITECO** (actualización frecuente y gratuita). En el resto de Europa no hay feed único abierto (requiere proveedores privados tipo OPIS/TomTom). | **Alta en España (Fase 4)** / Media en UE | Usar feed oficial gratuito del MITECO en España. En Fase 6 UE integrar solo feeds nacionales abiertos (p. ej. Francia) o reporte comunitario verificado antes de contratar agregadores comerciales. |
| **Plazas libres de parking en tiempo real** | No existe un catálogo nacional abierto de ocupación en tiempo real. Solo unos pocos ayuntamientos exponen plazas parciales; operadores privados (Saba, Indigo, Parkopedia) requieren acuerdos B2B de pago. | **Baja como cobertura universal sin acuerdos** | Cumplir estrictamente **`RV-02`**: mostrar ubicación, accesos y tarifas estáticas desde OSM/datos abiertos, e integrar disponibilidad en vivo únicamente en ciudades con feed municipal fiable, etiquetando el resto como `Sin telemetría en tiempo real`. |
| **Feeds DGT NAP / SCT / DT-GV en tiempo real** | Disponibilidad de `nap.dgt.es`, portales de Cataluña y Euskadi, cambios de esquema DATEX II v3.7 y ausencia de coordenadas exactas oficiales para radares móviles. | **Alta en fijos e incidencias** / Limitada en móviles | Desacoplar parsers con caché *last-known-good* (ventana de gracia 72 h ante caída de feed). Diferenciar estrictamente radares fijos oficiales de tramos **INVIVE** (zonas de intensificación), sin inventar nunca un punto exacto de radar móvil. |
| **LiteRT / TFLite ROAD AI bajo lluvia o noche** | Reflejos en parabrisas, gotas de lluvia, desenfoque de movimiento nocturno, deslumbramiento por faros y sobrecalentamiento solar en verano. | **Condicionada por física óptica/térmica** | Mantener ROAD AI en **Fase 5** como **asistente secundario de confirmación** con umbral estricto (`confianza ≥ 0,80` en `≥ 3` frames), pausa automática ante baja visibilidad o estrés térmico (`≥ 43 °C`) y primacía del mapa/DGT ante ambigüedad. |
| **OBD-II Bluetooth (ELM327 / BLE)** | Proliferación de clones chinos defectuosos (`ELM327 v2.1` con timeouts o errores CAN) y vehículos eléctricos sin PID estándar `0x0D`. | **Alta con hardware validado** / Riesgo alto en clones | Publicar lista blanca de adaptadores certificados, usar timeouts cortos no bloqueantes y fallback transparente a GNSS + Dead Reckoning cinemático si falla la lectura CAN. |
| **Android Auto / CarPlay Templates** | Aprobación manual obligatoria de Google Play (categoría *Navigation*) y Apple (*CarPlay Navigation Entitlement*); prohibición de UI personalizada o vídeo en pantalla del coche. | **Alta siguiendo plantillas oficiales** | Separar núcleo de navegación de la vista desde Fase 1; usar únicamente `NavigationTemplate` / `CPMapTemplate` y prohibir proyectar la cámara de `ROAD AI` en la pantalla del vehículo. |
