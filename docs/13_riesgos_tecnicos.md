# 13. Matriz de Riesgos Técnicos y Plan de Mitigación — ROADGUARD GPS

**Fase de Diseño (Parte 28)**  
**Alcance:** Riesgos críticos de navegación GPS, precisión espacial en España, ejecución en segundo plano, audio vehicular, datos viales y visión embarcada (Fases 1–6), alineados con [02_arquitectura_tecnica.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/02_arquitectura_tecnica.md) y [11_plan_pruebas.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/11_plan_pruebas.md).

---

## 1. Escala de Valoración y Matriz Resumen

- **Probabilidad (P):** `1` Muy Baja · `2` Baja · `3` Media · `4` Alta · `5` Muy Alta
- **Impacto (I):** `1` Mínimo · `2` Menor · `3` Moderado · `4` Grave · `5` Crítico (seguridad vial / inutilidad de app / rechazo tienda)
- **Severidad (`P × I`):** `15–25` **Crítico** · `9–14` **Alto** · `4–8` **Medio** · `1–3` **Bajo**

| ID | Riesgo Técnico | Fase Afectada | P | I | Severidad | Detección Temprana Clave |
| :--- | :--- | :---: | :---: | :---: | :---: | :--- |
| **RT-01** | Falsos positivos en carreteras paralelas (vías de servicio M-30, A-2, A-6) y sentido contrario | Fase 1+ | 5 | 5 | **25 (Crítico)** | Suite CI con `SYNTH-04`/`SYNTH-05` + trazas GPX reales M-30/A-2 (`FPR < 1,5 %`) |
| **RT-02** | Pérdida o salto de GPS en túneles urbanos (M-30 Calle 30) y cañones urbanos | Fase 1+ | 5 | 4 | **20 (Crítico)** | `SYNTH-02`/`SYNTH-03` + telemetría anónima de tiempo en `GPS_DEGRADED` + ruta Calle 30 |
| **RT-03** | Restricciones segundo plano y batería (Doze, Android 14/15 `FOREGROUND_SERVICE_LOCATION`, OEMs, iOS) | Fase 1 / 6 | 4 | 5 | **20 (Crítico)** | `ApplicationExitInfo` + watchdog heartbeat + granja Xiaomi/Samsung |
| **RT-04** | Enrutamiento TTS sobre Bluetooth (A2DP vs HFP/SCO en radio del coche, audio focus/ducking) | Fase 1+ | 4 | 4 | **16 (Crítico)** | Caso `QA-AUD-01` en radios OEM reales + botón de test en Ajustes |
| **RT-05** | Cobertura desigual de señales OSM (`traffic_sign=ES:*`) fuera de grandes ciudades | Fase 1+ | 4 | 4 | **16 (Crítico)** | Auditoría semanal automática por provincia (% `maxspeed` y señales) |
| **RT-06** | Sobrecalentamiento (thermal throttling) y consumo batería en ROAD AI en verano español | Fase 5 | 5 | 4 | **20 (Crítico)** | Pruebas cámara térmica / 45 min al sol + monitor `ThermalStatus` |
| **RT-07** | Desactualización y fragmentación de radares en Cataluña (SCT) y País Vasco (DT-GV) frente a DGT | Fase 1–3 | 4 | 4 | **16 (Crítico)** | *Diff-checker* diario por organismo (`DGT` / `SCT` / `EJ_GV`) |
| **RT-08** | Rechazo en Google Play / App Store por ubicación en segundo plano, Android Auto / CarPlay o claims | Fase 1 / 2 / 6 | 3 | 5 | **15 (Crítico)** | Checklist pre-release + DHU + revisión vídeo `ACCESS_BACKGROUND_LOCATION` |
| **RT-09** | Dongles OBD-II clones defectuosos que bloquean bus CAN o provocan desconexiones | Fase 3 | 4 | 3 | **12 (Alto)** | Banco de pruebas multi-dongle + lista blanca certificada |
| **RT-10** | Desincronización de caché offline o corrupción de paquete PMTiles/Valhalla tras corte de red | Fase 2+ | 2 | 4 | **8 (Medio)** | Verificación criptográfica SHA-256 + swap atómico (`QA-OFF-01`) |
| **RT-11** | Incompatibilidad de drivers Vulkan de MapLibre `13.8.0` en dispositivos Android antiguos | Fase 1+ | 3 | 3 | **9 (Alto)** | Pruebas en gama entrada Android + variante `android-sdk-opengl:13.8.0` |

---

## 2. Análisis Detallado y Mitigación por Riesgo Crítico

### `RT-01` — Falsos positivos por carreteras paralelas (vías de servicio M-30 / A-2) y sentido contrario

- **Descripción y causa raíz:**  
  En autovías urbanas españolas con calzadas laterales muy próximas (p. ej. **M-30 lateral vs tronco central**, **A-2 vías de servicio** en Torrejón/Alcalá, **A-6 Bus-VAO y vías laterales**), una comprobación radial simple por distancia euclidiana (`d < R`) dispara alertas pertenecientes a la calzada adyacente o al sentido opuesto a menos de 15–25 metros, generando fatiga de alertas.
- **Probabilidad / Impacto:** `P=5` · `I=5` · **Severidad 25 (Crítico)**
- **Mitigación técnica obligatoria (Fase 1):**
  1. **Proyección sobre polilínea de ruta activa y bloqueo topológico:** Si existe ruta calculada, las alertas candidatas se proyectan sobre la polilínea activa dentro de la ventana de avance hacia delante (`0 < s_objetivo - s_vehiculo ≤ d_preaviso`), validando coincidencia con el segmento/clase vial (`way_id` o `highway=motorway` vs `motorway_link` / `service`).
  2. **Corredor lateral estricto:** Distancia perpendicular máxima desde el objeto hasta el eje proyectado de la calzada `d_perp ≤ 15 m` junto a vía de servicio (o `≤ 22 m` en vía única).
  3. **Comparación angular de rumbo (*bearing*):**
     $$\Delta\theta = \left| \operatorname{wrap}_{[-180, 180]}(\theta_{\text{vehículo}} - \theta_{\text{objetivo}}) \right|$$
     Solo se dispara si `Δθ ≤ 35°` en recta (hasta `45°` en enlaces/curvas con validación de tangente de entrada). A velocidades `< 8 km/h`, el rumbo se congela al último vector estable para evitar giros erráticos por ruido GNSS.
  4. **Reglas de distancia, cooldown y anti-duplicados:**
     - Distancias de preaviso configurables: `100, 150, 250, 300, 500, 750, 1000, 1500, 2000 m` + **Modo Automático** (`15–25 s` de antelación acotados por velocidad y tipo de vía).
     - **Cooldown mínimo** de `45–90 s` por clúster/dirección o hasta superar punto de histéresis (`+40 m` tras rebasar la coordenada).
     - **Filtro anti-duplicados:** Agrupación de señales equivalentes dentro de un radio `≤ 75–120 m` y ángulo `≤ 30°` en un único `alert_cluster_id`.
- **Detección temprana:**
  - Ejecución en CI de `SYNTH-04` (vía de servicio a 12 m), `SYNTH-05` (calzadas opuestas + puente elevado) y `SYNTH-08`/`SYNTH-09`, junto con trazas GPX reales de M-30, A-2 y A-6 (`FPR < 1,5 %` en campo y `0 %` en sintéticos).

---

### `RT-02` — Pérdida o degradación de GPS en túneles urbanos (M-30 Calle 30) y cañones urbanos

- **Descripción y causa raíz:**  
  Los túneles largos urbanos (**M-30 / Calle 30** en Madrid con bifurcaciones subterráneas y radares interiores) anulan la recepción GNSS. Además, calles estrechas con edificios altos provocan *multipath* (saltos laterales de ±18–50 m y falsos recálculos).
- **Probabilidad / Impacto:** `P=5` · `I=4` · **Severidad 20 (Crítico)**
- **Mitigación técnica:**
  1. **Pre-aviso anticipado en boca de túnel:** Antes de perder señal (`tunnel=yes` en la ruta), anunciar los radares interiores próximos a la entrada y las salidas subterráneas inmediatas.
  2. **Dead Reckoning (DR) cinemático en Fase 1–2:** Si transcurren `> 2 s` sin fix válido dentro de `tunnel=yes`, proyectar el avance virtual `Δs = v_estimada · Δt` sobre la polilínea activa usando la última velocidad GNSS estable (con decaimiento acotado) sin lanzar re-disparos falsos al recuperar señal en la salida (`QA-GPS-02`).
  3. **Fusión OBD-II en Fase 3:** Usar la velocidad real del bus CAN (PID `0x0D`) para mantener DR con error `< 4 %` en túneles de varios kilómetros.
  4. **Filtro anti-*multipath* urbano:** Descartar muestras GNSS con `accuracy > 50 m`, velocidades implícitas `> 220 km/h` o derivas a velocidad `0 km/h` (`QA-GPS-01`), exigiendo `≥ 3 s` fuera de corredor (`> 35 m`) antes de recalcular ruta.
- **Detección temprana:**
  - Métricas técnicas agregadas sin PII del tiempo en estado `GPS_DEGRADED` y pruebas periódicas reales en el anillo subterráneo de Calle 30 y corredor `SYNTH-02` / `SYNTH-03`.

---

### `RT-03` — Restricciones de ejecución en segundo plano y batería (Doze, Android 14/15 `FOREGROUND_SERVICE_LOCATION`, OEMs, iOS)

- **Descripción y causa raíz:**  
  Android 14/15 exige `FOREGROUND_SERVICE_LOCATION` y lanza `ForegroundServiceStartNotAllowedException` si se intenta arrancar desde segundo plano. Capas OEM agresivas (Xiaomi MIUI/HyperOS, Samsung OneUI, OPPO ColorOS) detienen procesos o restringen GNSS con la pantalla apagada; en iOS (Fase 6), la app es suspendida si no declara correctamente `CoreLocation` background.
- **Probabilidad / Impacto:** `P=4` · `I=5` · **Severidad 20 (Crítico)**
- **Mitigación técnica:**
  1. **Arranque exclusivamente foreground bajo acción explícita del usuario:** Iniciar `NavigationForegroundService` solo tras pulsar "Iniciar ruta" / "Modo conducción" (o desde `CarAppService`), ejecutando `startForeground(..., FOREGROUND_SERVICE_TYPE_LOCATION)` en `< 5 s`.
  2. **Notificación persistente limpia:** `IMPORTANCE_LOW` con acción **"Detener"** visible y liberación inmediata de `WakeLock`/GNSS al acabar el viaje.
  3. **Exención OEM y muestreo adaptativo:** Guía contextual no intrusiva para desactivar ahorro agresivo en Xiaomi/Samsung (`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`) y reducción de frecuencia GNSS (de 1 Hz en marcha a 0,2–0,3 Hz tras `> 45 s` detenido).
  4. **iOS (Fase 6):** `allowsBackgroundLocationUpdates = true`, `pausesLocationUpdatesAutomatically = false`, `showsBackgroundLocationIndicator = true`.
- **Detección temprana:**
  - Registro anónimo de `ActivityManager.getHistoricalProcessExitReasons()` (`ApplicationExitInfo`) + pruebas de 2 h en segundo plano (`QA-BG-01`) sobre dispositivos reales Xiaomi, Samsung y Pixel.

---

### `RT-04` — Enrutamiento de audio TTS sobre Bluetooth (A2DP vs HFP/SCO en radio del coche, AudioFocus y ducking)

- **Descripción y causa raíz:**  
  Cuando el conductor escucha la **radio FM** del coche y el teléfono solo está emparejado para llamadas manos libres (HFP), el audio multimedia **A2DP** no suena en los altavoces del vehículo. Si se abre un canal simulado de llamada **HFP/SCO** sin margen, el equipo de audio tarda `500–1.500 ms` en conmutar y amputa las primeras sílabas de la frase TTS.
- **Probabilidad / Impacto:** `P=4` · `I=4` · **Severidad 16 (Crítico)**
- **Mitigación técnica:**
  1. **Tres modos explícitos de salida en Configuración:**
     - **A2DP Multimedia + Ducking (Por defecto):** `AudioAttributes` (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`, `CONTENT_TYPE_SPEECH`) con `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` para atenuar música/podcasts y restaurarlos en `onDone()`.
     - **HFP / Llamada Simulada (Radio FM coche):** Apertura de SCO (`setCommunicationDevice()` en API 31+ / `startBluetoothSco()` legacy) con **pre-roll de silencio o tono corto configurable (`300–1200 ms`)** antes de `TextToSpeech.speak()` y liberación limpia al terminar la locución.
     - **Altavoz del teléfono forzado:** Fallback directo si la radio bloquea Bluetooth.
  2. **Gestión de llamada telefónica activa:** Si hay una llamada real en curso, no interrumpir con TTS invasivo; emitir tono discreto y alerta visual (`QA-AUD-01`).
- **Detección temprana:**
  - Botón **"Probar audio Bluetooth ahora"** en Ajustes para que el conductor calibre su vehículo antes de conducir; pruebas periódicas sobre al menos 3 sistemas OEM distintos.

---

### `RT-05` — Cobertura desigual de señales OSM (`traffic_sign=ES:*`, STOP, Ceda, Pasos, Semáforos) fuera de grandes ciudades

- **Descripción y causa raíz:**  
  Las áreas metropolitanas españolas tienen mapeo OSM denso, pero en carreteras comarcales y municipios pequeños faltan etiquetas `maxspeed`, `highway=stop`, `highway=give_way` o el sentido de aplicación en el cruce.
- **Probabilidad / Impacto:** `P=4` · `I=4` · **Severidad 16 (Crítico)**
- **Mitigación técnica:**
  1. **Cumplimiento estricto de `RV-01` (nunca inventar límites):** Clasificación explícita `TEMPORAL`, `VARIABLE`, `ESPECIFICO`, `GENERAL` (solo cuando el tipo de vía RGC es inequívoco y etiquetado como norma genérica) y **`DESCONOCIDO`** (`--`, sin alarma de exceso).
  2. **Curación topológica conservadora en backend:** Asociar cada `STOP`/`give_way` al arco de aproximación al nodo de cruce para determinar dirección válida y evitar disparar en vías prioritarias perpendiculares.
  3. **Reporte comunitario de error de señal (Fase 3):** Flujo validado por **Trust Engine** (Parte 22.2) antes de promover correcciones.
- **Detección temprana:**
  - Auditoría automatizada semanal por provincia sobre `spain-latest.osm.pbf` midiendo % de km con `maxspeed` explícito y densidad de señales críticas.

---

### `RT-06` — Sobrecalentamiento (Thermal Throttling) y consumo de batería en ROAD AI (cámara + NPU/GPU en verano español)

- **Descripción y causa raíz:**  
  En verano español (35–42 °C ambiente y radiación solar directa tras el parabrisas > 50–55 °C), ejecutar simultáneamente MapLibre, GNSS, brillo alto, carga USB y visión artificial por cámara en Fase 5 provoca *thermal throttling* severo, caída de FPS o cierre forzoso de la cámara por el sistema operativo.
- **Probabilidad / Impacto:** `P=5` · `I=4` · **Severidad 20 (Crítico en Fase 5)**
- **Mitigación técnica:**
  1. **Aislamiento de Fase 1–4:** `ROAD AI` se introduce únicamente en Fase 5 y solo se activa bajo demanda voluntaria del usuario.
  2. **Inferencia `Google LiteRT` eficiente (`HardwareBuffer` zero-copy):** Modelos cuantizados (`INT8`/`FP16`) vía delegado NPU/GPU a **5–10 FPS** (nunca 30 FPS) sobre `CameraX` (`STRATEGY_KEEP_ONLY_LATEST`).
  3. **Gobernador Térmico Dinámico (`PowerManager.getCurrentThermalStatus()` + `BatteryManager.EXTRA_TEMPERATURE`):**
     - `< 39 °C`: régimen nominal (`8–10 FPS`).
     - `39–42,5 °C` (`THERMAL_STATUS_MODERATE`): degradación a `3–4 FPS` y supresión de overlay de vídeo.
     - `≥ 43 °C` (`THERMAL_STATUS_SEVERE`+): **apagado automático de `ROAD AI`** conservando el **100 % operativo el `Core Navegación` (GPS, MapLibre y alertas de mapa/DGT)** con breve notificación de voz.
- **Detección temprana:**
  - Pruebas de resistencia en conducción continua de 45–60 min registrando `BatteryTemp`, `ThermalStatus`, FrameMetrics y mAh/h.

---

### `RT-07` — Desactualización y fragmentación de radares en Cataluña (SCT) y País Vasco (DT-GV) frente a red DGT

- **Descripción y causa raíz:**  
  Las competencias de tráfico están transferidas a **Cataluña (*Servei Català de Trànsit - SCT*)** y **País Vasco (*Dirección de Tráfico del Gobierno Vasco - DT-GV*)**, quedando excluidas del listado directo de radares de la DGT estatal, además de ordenanzas propias en grandes ayuntamientos (Madrid, Barcelona, Bilbao, etc.).
- **Probabilidad / Impacto:** `P=4` · `I=4` · **Severidad 16 (Crítico)**
- **Mitigación técnica:**
  1. **Arquitectura multi-conector normalizada (`RV-03`):**
     - **Fase 1:** Ingesta verificada del **DGT NAP (`nap.dgt.es`)** como fuente base estatal, transparentando en UI el alcance de cobertura autonómica hasta completar Fase 3.
     - **Fase 2–3:** Conectores DATEX II v3.7 / Open Data independientes para **SCT** y **DT-GV** más catálogos municipales oficiales publicados, conservando en base de datos `source_authority` (`DGT`, `SCT`, `EJ_GV`, `MUNICIPAL`), `source_updated_at`, `radar_type` y `bearing`.
  2. **Ventana de gracia de 72 h (*last-known-good*):** Ante caída temporal o XML vacío de un feed autonómico, retener la última versión íntegra y lanzar alerta operativa en lugar de borrar radares activos.
  3. **Separación fijo vs móvil/INVIVE:** Nunca mostrar tramos INVIVE o avisos predictivos como radares fijos confirmados.
- **Detección temprana:**
  - *Ingestion Diff Checker* diario comparando conteo de puntos, hashes y timestamp por organismo; alerta inmediata si un feed supera `> 24 h` sin refresco o varía `> ±10 %`.

---

## 3. Riesgos Complementarios (`RT-08` a `RT-11`)

- **`RT-08` (Rechazo en tiendas):** Mitigado mediante divulgación prominente y vídeo demostrativo de `ACCESS_BACKGROUND_LOCATION` y `FOREGROUND_SERVICE_LOCATION`, plantillas oficiales `NavigationTemplate` (Android Auto) / `CPMapTemplate` (CarPlay) y lenguaje neutro de seguridad vial.
- **`RT-09` (Dongles OBD-II clones en Fase 3):** Mitigado mediante lista blanca de adaptadores certificados (BLE/BT), timeouts no bloqueantes y fallback instantáneo a GNSS/DR.
- **`RT-10` (Corrupción de descarga offline en Fase 2+):** Mitigado mediante validación **SHA-256** obligatoria previa al *atomic swap* del paquete regional en almacenamiento.
- **`RT-11` (Drivers Vulkan defectuosos en MapLibre `13.8.0`):** `org.maplibre.gl:android-sdk:13.8.0` emplea Vulkan por defecto; si la matriz de pruebas detecta fallos de renderizado en GPUs antiguas (Adreno 5xx/Mali antiguos), se habilitará un *product flavor* o compilación alternativa con **`org.maplibre.gl:android-sdk-opengl:13.8.0`**.
