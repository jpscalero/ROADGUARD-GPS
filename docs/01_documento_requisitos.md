# ROADGUARD GPS (España) — Documento de Requisitos Funcionales y No Funcionales

**Versión:** 1.0 (Fase de Diseño — Parte 28)  
**Ámbito geográfico inicial:** España (Red estatal DGT, Cataluña SCT, País Vasco DT-GV y redes municipales / ZBE)  
**Idioma de producto y documentación:** Español de España  
**Principio rector de seguridad vial:** *Ninguna alerta digital, dato predictivo ni detección visual sustituye jamás a la señalización física vertical, horizontal o circunstancial vigente en la vía ni a la atención plena del conductor.*

---

## 1. Propósito, alcance y marco regulatorio en España

ROADGUARD GPS es una plataforma de asistencia a la conducción y navegación diseñada específicamente para el ecosistema vial, normativo y cartográfico de España. Su objetivo es unificar en una interfaz segura y verificable:

1. **Navegación vectorial turn-by-turn** adaptable a múltiples tipos de vehículos y con soporte offline progresivo.
2. **Señalización y límites de velocidad contextuales** basados en OpenStreetMap España (`traffic_sign=ES:*`, `maxspeed=*`) y normativa oficial del Reglamento General de Circulación (RGC).
3. **Avisos de control y seguridad** diferenciando estrictamente entre **radares** (cinemómetros fijos, de tramo, foto-rojo y avisos móviles comunitarios), **cámaras** (cámaras de tráfico y vigilancia de cinturón/teléfono móvil) y **controles** (controles policiales, Zonas de Bajas Emisiones y puntos de inspección).
4. **Incidencias de tráfico y meteorología** procedentes de fuentes oficiales (DGT Punto de Acceso Nacional en DATEX II v3.7, Servei Català de Trànsit, Dirección de Tráfico del Gobierno Vasco y AEMET OpenData) combinadas con validación comunitaria y un motor de confianza auditable.

### 1.1 Conformidad legal básica en España
- **Avisador legal vs. detector/inhibidor prohibido:** ROADGUARD GPS actúa exclusivamente como **avisador** geolocalizado de puntos de control publicados oficialmente y alertas declaradas por usuarios (lícito conforme a la Ley sobre Tráfico, Circulación de Vehículos a Motor y Seguridad Vial). Queda **prohibida** en arquitectura y producto cualquier funcionalidad de detección radioeléctrica/electromagnética de cinemómetros o inhibición de señal.
- **Privacidad y protección de datos:** Tratamiento conforme al Reglamento (UE) 2016/679 (RGPD) y la Ley Orgánica 3/2018 (LOPDGDD), con minimización de localización y procesado local estricto en el módulo visual `ROAD AI`.
- **No distracción en conducción:** Cumplimiento de las guías de distracción de Android for Cars App Library (`NavigationTemplate`) y Apple CarPlay (`CPMapTemplate`).

---

## 2. Reglas de veracidad y trazabilidad de la información

Todas las capas de producto, APIs y almacenamiento deben respetar de forma irrenunciable las siguientes reglas de veracidad:

| Regla | Descripción operativa obligatoria | Comportamiento en interfaz de usuario (UI) |
| :--- | :--- | :--- |
| **RV-01 — Prohibición de invención de límites** | Si no existe etiqueta `maxspeed=*` ni señal `ES:R-301*` verificada para el segmento actual, el sistema **no inventará** un límite numérico como dato cartográfico. | Mostrar estado `Límite no disponible` o, si el usuario activa la ayuda reglamentaria, mostrar la regla genérica del RGC marcada explícitamente como `Norma genérica inferida — verifica la señal física`. |
| **RV-02 — Prohibición de invención de disponibilidad** | No se mostrará ocupación en tiempo real de aparcamientos, estado operativo de cargadores eléctricos o habilitación en vivo de cámaras/radares móviles sin dato oficial o confirmación vigente. | Etiquetar explícitamente como `Disponibilidad no verificada` o `Sin telemetría en tiempo real`. |
| **RV-03 — Trazabilidad obligatoria de fuente** | Todo elemento vial expuesto al usuario debe conservar su origen (`OFFICIAL`, `OPEN_MAP`, `COMMUNITY`, `INFERRED`, `VISUAL_AI`), fecha de actualización, estado de verificación y puntuación de confianza. | Tarjeta o microindicador accesible (fuera de maniobra crítica) con fuente (p. ej., `DGT NAP`, `SCT`, `DT-GV`, `OSM ES`, `Comunidad`, `Inferido`, `ROAD AI`) y antigüedad. |
| **RV-04 — Separación de datos inferidos y pendientes** | Las salidas de `ROADGUARD PREDICT` y elementos en verificación (`PENDING`) nunca pueden renderizarse con la misma iconografía ni jerarquía que un hecho oficial verificado. | Distintivo visual claro (`Predictivo / Riesgo histórico` o `Pendiente de verificación`) y texto no asertivo (`Posible...`, `Zona de vigilancia frecuente`). |
| **RV-05 — Prevalencia de la señal física y temporal** | En caso de discrepancia entre cartografía base y señalización temporal de obra/emergencia (SRTI oficial o `ROAD AI` con alta confianza), se muestra alerta de conflicto sin borrar la señal física percibida. | Aviso neutral: `Posible límite temporal distinto al mapa. Prioriza la señalización de la vía`. |
| **RV-06 — Diferenciación estricta cámara / radar / control** | Ninguna cámara de vigilancia de tráfico o cinturón/móvil se etiquetará como radar de velocidad, ni ningún control ZBE/policial como cinemómetro. | Iconografía, voz TTS y filtro independientes para `RADAR`, `CAMERA` y `CONTROL`. |

---

## 3. Requisitos Funcionales (Partes 1 a 25)

A continuación se especifican los requisitos funcionales trazados de forma continua sobre las **25 Partes** del alcance funcional del sistema:

### Bloque A — Fundamentos, Navegación Core y Enrutamiento (Partes 1–6)
- **Parte 1 — Marco legal, idioma y seguridad vial (`RF-001` a `RF-003`):**
  - `RF-001`: Descargo de responsabilidad inicial y recordatorio permanente de primacía de la señal física.
  - `RF-002`: Interfaz, locuciones TTS y nomenclatura de carreteras en español de España (autovías `A-*`, autopistas `AP-*`, nacionales `N-*`, autonómicas y locales).
  - `RF-003`: Bloqueo estricto de entrada de texto complejo durante movimiento por encima de umbral de seguridad (prioridad voz y botones grandes de un toque).
- **Parte 2 — Core de Navegación y Mapas (`RF-004` a `RF-008`):**
  - `RF-004`: Renderizado vectorial fluido con MapLibre Native (modo día/noche automático por hora solar/túnel y perspectiva 2D/3D inclinada).
  - `RF-005`: Posicionamiento GNSS en primer y segundo plano con *map-matching* sobre el grafo vial y suavizado ante pérdida breve en túneles.
  - `RF-006`: Velocímetro GNSS con comparación visual frente al límite vigente (solo cuando el límite tenga origen verificado o reglamentario claramente indicado).
  - `RF-007`: Modo conducción libre (*Free Drive*) sin destino fijado, manteniendo alertas de seguridad, radares y señales.
  - `RF-008`: Reproducción de instrucciones por voz TTS compatible con Bluetooth HFP/SCO (canal llamada simulada para radios antiguas) y A2DP/Media con atenuación (*audio ducking*).
- **Parte 3 — Búsqueda, Geocodificación y Favoritos (`RF-009` a `RF-011`):**
  - `RF-009`: Búsqueda de direcciones, municipios, códigos postales, puntos kilométricos (`PK`) de carreteras españolas y POIs esenciales.
  - `RF-010`: Gestión de lugares favoritos (`Casa`, `Trabajo`, personalizados) e historial reciente sincronizable.
  - `RF-011`: Soporte de paradas intermedias (*waypoints*) y reordenación manual en ruta.
- **Parte 4 — Cálculo y Comparador de Rutas (`RF-012` a `RF-015`):**
  - `RF-012`: Cálculo multi-alternativa devolviendo hasta 3 rutas comparables (más rápida, más corta/eficiente, sin peajes) con ETA, distancia, peajes estimados e incidencias en corredor.
  - `RF-013`: Recálculo automático ante desvío del conductor o aparición de corte oficial SRTI en el tramo delantero.
  - `RF-014`: Visualización previa en ruta de tramos INVIVE, radares fijos/tramo, incidencias SRTI y afección ZBE.
  - `RF-015`: Opciones explícitas de ruta: evitar peajes, evitar ferris, evitar vías sin pavimentar y evitar zonas ZBE restringidas para el vehículo activo.
- **Parte 5 — Perfiles y Restricciones de Vehículo (`RF-016` a `RF-018`):**
  - `RF-016`: Gestión de múltiples vehículos por usuario (`CAR`, `MOTORCYCLE`, `VAN`, `TRUCK`, `CAMPER`).
  - `RF-017`: Parámetros físicos y legales: altura (cm), anchura (cm), longitud (cm), masa máxima autorizada (kg), carga por eje (kg), mercancías peligrosas ADR y distintivo ambiental DGT (`0`, `ECO`, `C`, `B`, `NONE`).
  - `RF-018`: Aplicación de restricciones físicas y medioambientales en el motor de rutas, señalando cuando un tramo carezca de dato `maxheight`/`maxweight` en cartografía abierta (`Sin dato de gálibo verificado en OSM`).
- **Parte 6 — Guía de Carriles y Maniobras Complejas (`RF-019` a `RF-021`):**
  - `RF-019`: Asistencia visual de carriles (*lane guidance*) indicando carriles recomendados y prohibidos ante bifurcaciones y enlaces.
  - `RF-020`: Carteles direccionales/pórticos con código de carretera y destino principal antes de salidas de autopista/autovía.
  - `RF-021`: Instrucciones claras de salida en rotondas (número de salida + dirección) y enlaces sucesivos.

### Bloque B — Señalización, Radares, Alertas e Integración Vehicular (Partes 7–12)
- **Parte 7 — Traffic Sign Intelligence (`RF-022` a `RF-025`):**
  - `RF-022`: Ingesta e interpretación del catálogo español OSM `traffic_sign=ES:*` (`ES:R-100`, `ES:R-301:*`, `ES:P-18`, `ES:S-17`, etc.) y elementos viales clave (`highway=stop`, `highway=give_way`, `highway=crossing`, `highway=traffic_signals`).
  - `RF-023`: Evaluación direccional y contextual de señales (solo alertar sobre señales aplicables al sentido de marcha y carril/calzada principal frente a vías de servicio).
  - `RF-024`: Soporte de límites condicionales (horario escolar, lluvia/niebla si existe etiqueta explícita `maxspeed:wet`, vehículos pesados).
  - `RF-025`: Cumplimiento estricto de `RV-01` (nunca inventar límites ausentes).
- **Parte 8 — Radar Intelligence y Controles (`RF-026` a `RF-030`):**
  - `RF-026`: Ingesta oficial de radares fijos y tramos **INVIVE** desde DGT NAP (DATEX II v3.7) y feeds equivalentes de SCT (Cataluña) y DT-GV (Euskadi).
  - `RF-027`: Cálculo de velocidad media en tiempo real dentro de **radares de tramo** desde el punto de entrada hasta el punto de salida, indicando longitud restante y límite aplicable.
  - `RF-028`: Diferenciación estricta entre `RADAR` (fijo, tramo, foto-rojo, móvil comunitario), `CAMERA` (cámara de tráfico DGT, cámara de control cinturón/móvil) y `CONTROL` (control policial, control de acceso ZBE, pesaje/ADR).
  - `RF-029`: Filtrado direccional estricto para evitar falsos avisos de radares ubicados en calzada contraria o vías paralelas dentro de un radio próximo.
  - `RF-030`: Etiquetado visible de fuente (`DGT`, `SCT`, `DT-GV`, `Comunidad`), fecha de actualización y confianza.
- **Parte 9 — Sistema de Alertas Multimodales (`RF-031` a `RF-034`):**
  - `RF-031`: Cola de prioridades determinista para avisos (Prioridad 1: peligro inmediato/vehículo sentido contrario/obstáculo; Prioridad 2: velocidad excesiva ante radar/curva/obra; Prioridad 3: señalización relevante; Prioridad 4: informativa/ZBE/predictiva).
  - `RF-032`: Umbrales de anticipación dinámicos según velocidad actual y tipo de vía (autopista vs urbana).
  - `RF-033`: Modos de sonido configurables (voz completa, solo pitidos/chimes, solo en exceso de velocidad o silencio con alerta visual).
  - `RF-034`: Supresión anti-fatiga de alertas repetitivas sobre el mismo elemento en retenciones paradas.
- **Parte 10 — Integración Vehicular Android Auto y CarPlay (`RF-035` a `RF-037`):**
  - `RF-035`: Compatibilidad Android Auto mediante `NavigationTemplate` (paneles de maniobra, ETA, `NavigationAlert` temporal para radares/incidencias y botones de confirmación seguros).
  - `RF-036`: Compatibilidad Apple CarPlay (Fase 6) mediante `CPMapTemplate` y `CPNavigationAlert`.
  - `RF-037`: Paridad de estado de ruta y audio entre la pantalla del vehículo y el servicio en segundo plano del teléfono.
- **Parte 11 — Road Hazard Intelligence (`RF-038` a `RF-041`):**
  - `RF-038`: Consumo en tiempo real de incidencias **SRTI** (Safety-Related Traffic Information) de DGT NAP, SCT y DT-GV (accidentes, obstáculos, obras, retenciones, cortes de calzada, circulación en sentido contrario).
  - `RF-039`: Integración de mensajes relevantes de Paneles de Mensaje Variable (PMV) y estado de cámaras públicas como referencia de contexto (indicando marca temporal de captura).
  - `RF-040`: Ingesta de avisos meteorológicos adversos oficiales de **AEMET OpenData** (formato CAP v1.2: nieve, hielo, lluvia intensa, viento fuerte, niebla) mapeados a zonas/corredores de ruta.
  - `RF-041`: Expiración automática de incidencias transitorias cuando la fuente oficial las cierre o caduque su TTL sin confirmaciones.
- **Parte 12 — ZBE y Puntos de Recarga Eléctrica (`RF-042` a `RF-044`):**
  - `RF-042`: Representación de polígonos **ZBE** publicados en el NAP de la DGT y ordenanzas municipales verificadas, contrastando la etiqueta ambiental del vehículo activo.
  - `RF-043`: Alerta anticipada antes de entrar en una ZBE restringida, mostrando si el acceso está `PROHIBIDO`, `PERMITIDO`, `CONDICIONAL_HORARIO` o `PENDIENTE_VERIFICACION` según ordenanza registrada y fecha de vigencia.
  - `RF-044`: Capa de puntos de recarga eléctrica publicados en el NAP DGT sin inventar disponibilidad en tiempo real cuando el operador no exponga estado dinámico verificado (`RV-02`).

### Bloque C — Comunidad, Offline, Inteligencia Predictiva, Visión IA y Telemetría (Partes 13–18)
- **Parte 13 — Road Community (`RF-045` a `RF-048`):**
  - `RF-045`: Envío rápido de reportes en máximo 2 interacciones táctiles o comando por voz (radar móvil, retención, accidente, obra, peligro en calzada, control policial, error en señal/límite).
  - `RF-046`: Confirmación o refutación rápida (`Sigue ahí` / `Ya no está` / `Ubicación incorrecta`) de reportes activos o señales en verificación.
  - `RF-047`: Moderación y protección anti-abuso (límite de frecuencia, detección de reportes imposibles por velocidad/teletransporte, bloqueo de spam coordinado).
  - `RF-048`: Reputación interna del colaborador basada en historial de confirmaciones acertadas (no gamificada de forma que incentive conducción temeraria).
- **Parte 14 — Offline Manager (`RF-049` a `RF-052`):**
  - `RF-049`: Catálogo descargable de paquetes regionales (España completa o por Comunidad Autónoma / Provincia) incluyendo: teselas vectoriales, grafo de enrutamiento, catálogo de señales y radares/controles fijos.
  - `RF-050`: Descarga resumible, verificación obligatoria mediante hash criptográfico `SHA-256`, gestión de espacio y actualización diferencial o por versión.
  - `RF-051`: Operación transparente sin cobertura (navegación, recalculo, radares fijos y señales cacheadas) notificando al conductor que las incidencias en tiempo real no están actualizadas.
  - `RF-052`: Caducidad informativa de paquetes antiguos (aviso al superar umbral de días sin refresco).
- **Parte 15 — ROADGUARD PREDICT (`RF-053` a `RF-055`):**
  - `RF-053`: Cálculo de nivel de riesgo contextual por tramo integrando tramos INVIVE oficiales, historial agregado anonimizado de incidencias, geometría vial y avisos AEMET.
  - `RF-054`: Predicción de zonas con alta probabilidad histórica de retención o vigilancia móvil sin afirmar la presencia efectiva de un radar o incidencia inexistente.
  - `RF-055`: Etiquetado obligatorio `INFERRED` y separación visual inequívoca respecto a alertas confirmadas.
- **Parte 16 — ROAD AI (Visión en Dispositivo, Fase 5) (`RF-056` a `RF-059`):**
  - `RF-056`: Detección en tiempo real en dispositivo mediante LiteRT (TensorFlow Lite) de señales españolas (`R-301`, `R-100`, `P-18` obras, señales amarillas temporales) utilizando la cámara trasera cuando el usuario active voluntariamente el asistente visual y el soporte sea seguro.
  - `RF-057`: Procesado **100% local en el dispositivo**: prohibida la subida automática de vídeo o fotogramas identificables (matrículas/rostros) al servidor.
  - `RF-058`: Fusión de la detección visual con `Traffic Sign Intelligence` y `Trust Engine` como señal de apoyo temporal (caducidad corta si contradice al mapa base, o propuesta anónima de corrección cartográfica si se repite).
  - `RF-059`: Control térmico y de batería automático (reducción de FPS o pausa segura de inferencia ante sobrecalentamiento del terminal).
- **Parte 17 — Road Stats (`RF-060` a `RF-062`):**
  - `RF-060`: Registro privado de estadísticas de trayecto (distancia, tiempo, velocidad media, porcentaje de tiempo dentro del límite verificado, alertas encontradas) configurable por usuario.
  - `RF-061`: Resúmenes mensuales y comparativas personales sin exposición pública ni rankings competitivos de velocidad.
  - `RF-062`: Exportación local o desde API en formatos abiertos (JSON / CSV / GPX) bajo control del usuario.
- **Parte 18 — Backend Sync (`RF-063` a `RF-065`):**
  - `RF-063`: Sincronización incremental *delta* mediante cursores temporales y `ETag` para actualizar únicamente cambios en señales, radares, ZBE e incidencias.
  - `RF-064`: Cola local resiliente (*outbox*) para confirmaciones, favoritos y reportes creados en zonas de baja cobertura, con resolución determinista de conflictos.
  - `RF-065`: Canal de eventos en tiempo real (SSE / WebSocket) para incidencias críticas SRTI en el corredor activo del usuario.

### Bloque D — Plataforma, Confianza, Datos, Privacidad y Operación (Partes 19–25)
- **Parte 19 — Usuarios, Autenticación y Configuración (`RF-066` a `RF-068`):**
  - `RF-066`: Uso básico de seguridad en modo invitado sin obligación de registro previo para alertas esenciales, y cuenta autenticada (JWT + refresh rotation / OAuth2) para sincronización, comunidad y suscripciones.
  - `RF-067`: Gestión granular de preferencias de alertas, unidades, voz, idioma y privacidad.
  - `RF-068`: Gestión de sesiones activas y revocación remota de dispositivos.
- **Parte 20 — Suscripciones y Monetización Ética (`RF-069` a `RF-071`):**
  - `RF-069`: Soporte de niveles `FREE`, `PREMIUM` y `PREMIUM_PLUS` mediante pasarelas nativas (Google Play Billing / Apple App StoreKit) con validación en backend.
  - `RF-070`: Garantía de no bloqueo de funciones de seguridad vial básica ni inserción de publicidad invasiva en ningún nivel.
  - `RF-071`: Periodos de gracia ante fallo de renovación para no interrumpir abruptamente una navegación en curso.
- **Parte 21 — Ingesta y Gobernanza de Fuentes (`RF-072` a `RF-074`):**
  - `RF-072`: Conectores automatizados independientes para DGT NAP (DATEX II v3.7), SCT, DT-GV, AEMET OpenData y extractos OSM España.
  - `RF-073`: Preservación de licencias y atribuciones exigidas (`© OpenStreetMap contributors`, `CC BY` DT-GV, `AEMET`, aviso DGT).
  - `RF-074`: Registro histórico inmutable de cambios por elemento para auditoría técnica y trazabilidad de regresiones.
- **Parte 22 — Trust Engine / Sistema de Confianza (`RF-075` a `RF-077`):**
  - `RF-075`: Cálculo explícito del índice `confidence_score ∈ [0, 1]` combinando fiabilidad de fuente, antigüedad, confirmaciones netas, coherencia cartográfica, dirección, vigencia temporal e historial de errores (Parte 22.2).
  - `RF-076`: Política de umbrales que determina si un elemento se publica como activo, se marca como advertencia/baja confianza o pasa a cuarentena.
  - `RF-077`: Recálculo dirigido ante cada confirmación, refutación o nueva actualización oficial.
- **Parte 23 — Privacidad y Cumplimiento RGPD (`RF-078` a `RF-081`):**
  - `RF-078`: Exportación completa de datos personales en formato legible por máquina (Art. 20 RGPD).
  - `RF-079`: Derecho de supresión / borrado de cuenta y desvinculación/anonimización de trazas históricas (Art. 17 RGPD).
  - `RF-080`: Consentimientos granulares desacoplados (telemetría agregada anónima, estadísticas personales, historial de viajes) revocables en cualquier momento.
  - `RF-081`: Anonimización temporal y recorte de inicio/fin (*fuzzing* de origen y destino) antes de usar cualquier traza para agregados predictivos.
- **Parte 24 — Modelo de Datos Independiente (`RF-082`):**
  - `RF-082`: Persistencia normalizada e independiente de las 16 entidades núcleo (`Usuarios`, `Vehículos`, `Rutas`, `Trayectos`, `Señales`, `Radares`, `Incidencias`, `Reportes`, `Confirmaciones`, `Fuentes`, `Estadísticas`, `Favoritos`, `Mapas`, `Alertas`, `Configuraciones`, `Suscripciones`), manteniendo independencia respecto a formatos de entrada externos.
- **Parte 25 — Interoperabilidad, Observabilidad y Calidad (`RF-083` a `RF-085`):**
  - `RF-083`: API REST versionada (`/v1/...`) bajo contrato OpenAPI 3.1 y canales streaming SSE/WebSocket.
  - `RF-084`: Monitorización de frescura de feeds oficiales (alertas de caída o estancamiento si el feed DGT/SCT/DT-GV deja de actualizar dentro de su ventana esperada).
  - `RF-085`: Telemetría operativa interna (latencias p50/p95/p99, tasa de error, salud de workers) sin exposición de PII.

---

## 4. Requisitos No Funcionales (RNF)

| Código | Categoría | Requisito objetivo (especificación de diseño) | Criterio de verificación en pruebas |
| :--- | :--- | :--- | :--- |
| **RNF-01** | Latencia de alerta local | El cliente móvil evaluará la proximidad de alertas ya cargadas en caché local con frecuencia de actualización GNSS ≥ 1 Hz y disparo de audio/visual < 250 ms tras cruzar el umbral de distancia. | Pruebas de simulación GPX/NMEA instrumentadas en dispositivo físico. |
| **RNF-02** | Fluidez de mapa | Renderizado de mapa vectorial MapLibre en conducción a ≥ 60 FPS en dispositivos de gama media compatibles (sin caídas prolongadas por debajo de 30 FPS durante recalculo o alertas). | Perfilado GPU/FrameMetrics en Android e Instruments en iOS. |
| **RNF-03** | Latencia API Backend | Consultas geoespaciales (`GET /v1/signs`, `GET /v1/enforcement-points`) con objetivo p95 ≤ 150 ms; cálculo de rutas online estándar con objetivo p95 ≤ 600 ms dentro de España. | Pruebas de carga sintéticas con Locust/k6 contra PostGIS + Valhalla. |
| **RNF-04** | Frescura de datos críticos | Ingesta de feeds SRTI (DGT/SCT/DT-GV) con ciclo de sondeo ≤ 60 s y propagación hacia clientes suscritos en ≤ 15 s tras el parseo válido. | Monitoreo de lag entre `publicationTime` del XML DATEX II y evento SSE. |
| **RNF-05** | Disponibilidad | Objetivo de disponibilidad del plano de lectura API y alertas de ≥ 99,9 % mensual con degradación elegante hacia modo offline en cliente ante fallo de red. | Pruebas de caos de red y verificación de *healthchecks*. |
| **RNF-06** | Eficiencia energética y térmica | Uso optimizado de GNSS en segundo plano (batching fuera de ruta activa) y apagado automático de ROAD AI si la temperatura de batería/SoC supera el umbral seguro del fabricante. | Pruebas de recorrido continuo de 2 horas midiendo mAh/h y temperatura. |
| **RNF-07** | Seguridad y criptografía | TLS 1.3 obligatorio en tránsito, JWT firmados (`EdDSA`/`RS256`), contraseñas/secretos con hashing robusto si aplica, almacenamiento local cifrado de tokens (`EncryptedSharedPreferences`/Keystore y Keychain iOS) y checksum `SHA-256` en paquetes offline. | Auditoría OWASP MASVS / MSTG y análisis estático. |
| **RNF-08** | Privacidad por diseño | Cero almacenamiento de coordenadas exactas de usuario sin consentimiento en telemetría comunitaria; *trimming* de los primeros y últimos 300 m en trazas agregadas. | Revisión de esquemas, logs y flujos ETL de anonimización. |
| **RNF-09** | Resiliencia offline | Continuidad completa de navegación, mapa, límites cacheados y radares fijos previamente descargados tras pérdida total de conectividad celular. | Pruebas en modo avión sobre paquetes regionales reales. |
| **RNF-10** | Accesibilidad y ergonomía | Contraste alto diurno/nocturno (WCAG AA mínimo en tarjetas de conducción), tipografía legible a distancia de salpicadero (≥ 18 sp en datos críticos) y soporte completo de lectura por voz. | Revisión heurística en soporte vehicular y pruebas Android Auto/CarPlay. |

---

## 5. Modelo ético de niveles de servicio (Gratis / Premium / Premium Plus)

### Principio ético irrenunciable
> **Cero muros de pago en seguridad vial y cero publicidad invasiva.**  
> Ninguna funcionalidad destinada a prevenir accidentes, respetar límites de velocidad o advertir de radares fijos/tramo oficiales o peligros inmediatos será bloqueada tras un pago, ni se mostrarán anuncios emergentes, vídeos ni banners distractores durante la conducción.

| Capacidad / Módulo | Gratis (`FREE`) | Premium (`PREMIUM`) | Premium Plus (`PREMIUM_PLUS`) |
| :--- | :---: | :---: | :---: |
| **Alertas básicas de seguridad vial** (radares fijos DGT/SCT/DT-GV, tramos INVIVE, incidencias SRTI peligrosas, STOP/ceda/pasos de peatones, alertas comunitarias esenciales) | Incluido (ilimitado) | Incluido (ilimitado) | Incluido (ilimitado) |
| **Publicidad invasiva durante conducción o arranque** | **Nunca (0 anuncios)** | **Nunca (0 anuncios)** | **Nunca (0 anuncios)** |
| **Navegación turn-by-turn online + Free Drive + audio Bluetooth** | Incluido | Incluido | Incluido |
| **Límites de velocidad con indicador de fuente y confianza** | Incluido | Incluido | Incluido |
| **Reportar y confirmar incidencias (Road Community)** | Incluido | Incluido | Incluido |
| **Caché automática de la ruta activa ante cortes puntuales** | Incluido | Incluido | Incluido |
| **Mapas y enrutamiento 100 % offline por provincia / CCAA** | — | Incluido | Incluido |
| **Comparador multi-ruta avanzado y optimización peajes / eco** | Ruta estándar + alternativa básica | Completo (hasta 3 rutas + costes) | Completo + perfil predictivo |
| **Restricciones de vehículo avanzado** (camión, autocaravana, dimensiones, peso, ADR) y aviso ZBE personalizado | Perfil estándar (turismo/moto + etiqueta DGT en aviso básico) | Completo multi-vehículo (hasta 3 vehículos) | Vehículos ilimitados / uso profesional ligero |
| **Integración avanzada Android Auto / CarPlay** | Modo navegación esencial y alertas de seguridad | Completo (carriles avanzados, comparador, estadísticas) | Completo + capas predictivas |
| **Avisos meteorológicos AEMET integrados sobre la ruta** | Alertas críticas extremas (nivel rojo) en corredor | Completo (amarillo/naranja/rojo + detalle) | Completo + riesgo predictivo combinado |
| **Road Stats** (estadísticas e historial de trayectos) | Resumen básico últimos 7 días | Historial ampliado + exportación GPX/CSV/JSON | Analítica avanzada multi-vehículo |
| **ROADGUARD PREDICT** (mapas de riesgo histórico y predicción contextual) | — | Vista resumen en ruta | Completo en tiempo real y planificación |
| **ROAD AI** (detección visual en dispositivo en Fase 5) | — | — | Incluido (100 % local, sin subida de vídeo) |

---

## 6. Matriz de Trazabilidad por Fases (Fases 1 a 6)

| Fase | Objetivo estratégico | Partes cubiertas | Requisitos clave | Módulos implicados | Criterio de salida (hito verificable) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Fase 1** | **MVP Navegación Android Segura** | Partes 1, 2, 3, 4 (base), 7, 8, 9 (base), 11 (SRTI), 19, 21, 24, 25 | `RF-001`..`RF-014` (base), `RF-022`..`RF-034`, `RF-038`, `RF-066`, `RF-072`, `RF-082` | `Core Navegación`, `Traffic Sign Intelligence`, `Radar Intelligence`, `Road Hazard Intelligence` (SRTI), `Backend Sync` (base) | App Kotlin + Compose + MapLibre `13.8.0` navegando en España con límites OSM `ES:*`, radares DGT/SCT/DT-GV, incidencias SRTI y audio Bluetooth estable. |
| **Fase 2** | **Offline, Vehículos Pesados, ZBE y Android Auto** | Partes 4 (completo), 5, 6, 10 (Android Auto), 12, 14 | `RF-012`..`RF-021`, `RF-035`, `RF-037`, `RF-042`..`RF-044`, `RF-049`..`RF-052` | `Offline Manager`, `Core Navegación` (carriles/vehículo), `Backend Sync` | Descarga regional verificada SHA-256, cálculo offline funcional, comparador de rutas, restricciones altura/masa/ZBE y certificación de plantilla Android Auto. |
| **Fase 3** | **Comunidad, Trust Engine y Tiempo Real** | Partes 13, 18 (SSE/WS), 22 | `RF-045`..`RF-048`, `RF-063`..`RF-065`, `RF-075`..`RF-077` | `Road Community`, `Trust Engine`, `Backend Sync` | Flujo de reportes ≤ 2 toques, confirmaciones, protección anti-abuso verificada, fórmula Parte 22.2 operando en producción y push SSE/WS. |
| **Fase 4** | **Estadísticas, Meteorología AEMET, Monetización y Predictivo** | Partes 11 (AEMET/PMV), 15, 17, 20, 23 | `RF-039`..`RF-041`, `RF-053`..`RF-055`, `RF-060`..`RF-062`, `RF-069`..`RF-071`, `RF-078`..`RF-081` | `Road Stats`, `ROADGUARD PREDICT`, `Road Hazard Intelligence`, `Backend Sync` | Planes Gratis/Premium/Plus activos sin muros en seguridad, AEMET CAP v1.2 mapeado a rutas, export/borrado RGPD automatizados y capa `INFERRED` separada. |
| **Fase 5** | **ROAD AI en Dispositivo (Android)** | Parte 16 | `RF-056`..`RF-059` | `ROAD AI`, `Traffic Sign Intelligence`, `Trust Engine` | Inferencia LiteRT local estable de señales `ES:R-301`, `ES:R-100`, `ES:P-18` sin subida de vídeo ni *thermal throttling* crítico. |
| **Fase 6** | **Ecosistema Apple (iOS + CarPlay)** | Paridad de Partes 1–25 en iOS / CarPlay (`RF-036`) | `RF-036` + paridad completa | Todos los módulos en Swift / SwiftUI + MapLibre Native iOS + LiteRT/CoreML | Paridad funcional con Android, Apple CarPlay (`CPMapTemplate` + `CPNavigationAlert`) validado y sincronización multiplataforma unificada. |
