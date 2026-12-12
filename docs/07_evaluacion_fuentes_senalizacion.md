# ROADGUARD GPS — Evaluación de Fuentes de Señalización, Sistema de Confianza (Parte 22.2) y Política Anti-Invención

**Versión:** 1.0 (Fase de Diseño — Parte 28 / Parte 22.2)  
**Ámbito:** España (Administración General del Estado, Comunidades Autónomas con competencias de tráfico transferidas, Redes Municipales, Cartografía Abierta, Meteorología Oficial, Comunidad y Visión en Dispositivo).

---

## 1. Evaluación rigurosa de fuentes en España

ROADGUARD GPS clasifica estrictamente toda la información vial en cinco categorías de origen (`OFFICIAL`, `OPEN_MAP`, `COMMUNITY`, `INFERRED`, `VISUAL_AI`) y nunca mezcla sus metadatos sin preservar trazabilidad y licencia.

| Fuente | Categoría | Formato / Acceso verificado | Cobertura en España | Licencia y atribución | Fortalezas | Riesgos y limitaciones reales |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **DGT Punto de Acceso Nacional (`nap.dgt.es`)** | `OFFICIAL` | XML **DATEX II v3.7** vía HTTP *pull* (Radares fijos, Tramos INVIVE, Incidencias SRTI Reglamento UE 886/2013, PMV, Cámaras, ZBE y puntos de recarga eléctrica). | Red estatal (excluye competencias transferidas de Cataluña y País Vasco). | *Licence and Free of charge* bajo aviso legal DGT. | Máxima autoridad legal; distingue radares fijos, cámaras de tráfico, paneles y tramos INVIVE. | No incluye radares móviles dinámicos no publicados; latencia variable en cierre de incidencias secundarias; algunos datasets de recarga/ZBE carecen de ocupación en tiempo real. |
| **Servei Català de Trànsit (SCT)** | `OFFICIAL` | XML **DATEX II** publicado en el nodo NAP (`nap.dgt.es/datex2/sct/...`). | Red viaria de **Cataluña**. | En metadatos NAP consta sin licencia contractual específica (*No licence – No contract*), dentro del marco de acceso público europeo ITS. | Fuente oficial autonómica imprescindible para evitar vacío informativo en Cataluña. | Necesita monitorización específica de disponibilidad y validación de coordenadas/dirección frente a grafo OSM. |
| **Dirección de Tráfico del Gobierno Vasco (DT-GV / Trafikoa)** | `OFFICIAL` | XML **DATEX II** publicado en el nodo NAP (`nap.dgt.es/datex2/dt-gv/...`). | Red viaria del **País Vasco (Euskadi)**. | **Creative Commons Attribution (`CC BY`)** — atribución obligatoria al Gobierno Vasco / Trafikoa. | Fuente oficial autonómica con licencia abierta explícita (`CC BY`). | Cobertura circunscrita a Euskadi; requiere mapeo consistente hacia el modelo independiente de ROADGUARD. |
| **BOE y Normativa Vial Estatal** | `OFFICIAL` | Ley sobre Tráfico, Circulación de Vehículos a Motor y Seguridad Vial; **Reglamento General de Circulación (RGC)**. | Todo el territorio nacional. | Dominio normativo público oficial (BOE). | Define catálogo oficial (`R-*`, `P-*`, `S-*`), límites genéricos por tipo de vía/vehículo y marco legal de avisadores (legales) vs detectores/inhibidores (prohibidos). | No provee geometría GIS ni excepciones locales concretas señalizadas en tramo; solo sirve como marco normativo o ayuda inferida explícita. |
| **Ordenanzas Municipales ZBE** | `OFFICIAL` | Ordenanzas municipales + publicación creciente en NAP DGT (geometría y reglas de distintivo `0`, `ECO`, `C`, `B`). | Municipios españoles obligados (> 50.000 hab. y otros adheridos). | Normativa pública municipal / NAP DGT. | Única fuente legalmente vinculante sobre moratorias, exenciones para residentes/PMR y horarios ZBE. | Alta fragmentación municipal y cambios frecuentes por sentencias o moratorias; exige fecha de vigencia (`valid_from` / `valid_to`) y estado `PENDING_VERIFICATION` si falta actualización. |
| **OpenStreetMap España (`OSM`)** | `OPEN_MAP` | Extractos `.osm.pbf` con etiquetas `traffic_sign=ES:*` (`ES:R-100`, `ES:R-301:*`, `ES:P-18`, `ES:S-17`), `maxspeed=*`, `highway=crossing`, `traffic_signals`, `stop`, `give_way`. | Todo el territorio español. | **ODbL 1.0** — atribución obligatoria `© OpenStreetMap contributors`. | Riqueza excepcional en geometría viaria, intersecciones y señales urbanas en áreas activas. | Cobertura desigual en vías rurales secundarias (`maxspeed`, `maxheight`, `maxweight`, `turn:lanes`); posibles errores de sentido (`forward`/`backward`) o desactualización tras obras. |
| **AEMET OpenData (`opendata.aemet.es`)** | `OFFICIAL` | API REST con API Key en 2 pasos; avisos adversos (Meteoalerta) en `.tar.gz` con XML **CAP v1.2**. | Todo el territorio español por zonas Meteoalerta. | Reutilización sector público (Ley 18/2015); **atribución obligatoria a AEMET**. | Referencia oficial meteorológica (nieve, hielo, niebla, lluvia, viento) con niveles verde/amarillo/naranja/rojo. | Granularidad zonal (comarcas/zonas de aviso), no por punto kilométrico exacto de calzada; requiere cruce geométrico con corredores. |
| **Comunidad ROADGUARD** | `COMMUNITY` | Reportes y confirmaciones enviadas vía API con JWT e `Idempotency-Key`. | Cobertura dinámica allá donde circulen usuarios. | Propiedad / términos de uso internos ROADGUARD (anonimizado). | Frescura superior en eventos efímeros (accidentes recién ocurridos, obstáculos, obras sin publicar, radares móviles). | Vulnerable a falsos positivos, error de sentido en autopista, duplicados y ataques coordinados (*brigading*) sin un `Trust Engine` estricto. |
| **ROAD AI (Visión en Dispositivo, Fase 5)** | `VISUAL_AI` | Inferencia local en dispositivo con **LiteRT** (`CompiledModel`) sobre `CameraX` / `AVFoundation`. | Donde el conductor active el asistente visual. | Telemetría metadatos anónima opcional (sin vídeo). | Capta señalización física temporal de obra (`ES:P-18`, `ES:R-301-*`) no reflejada aún en mapas ni feeds. | Sensible a lluvia, noche, contraluz, suciedad de parabrisas y lectura errónea de señales en vías paralelas o salidas. |

---

## 2. Fórmula explícita del Sistema de Confianza (Parte 22.2)

Todo elemento vial dinámico o cartográfico evaluado por ROADGUARD GPS recibe una puntuación normalizada $\text{confidence\_score} \in [0.000, 1.000]$ desglosada y auditada en `confidence_breakdown` (`JSONB`).

### 2.1 Los 7 factores normalizados $F_i \in [0, 1]$

1. **Fiabilidad de la fuente ($F_{\text{source}}$):**
   - Fuentes oficiales verificadas (`DGT_NAP_DATEX2`, `SCT_DATEX2`, `DTGV_DATEX2`, `AEMET_CAP`): $F_{\text{source}} = 0.95$.
   - Cartografía abierta consolidada (`OSM_ES` con etiqueta explícita `traffic_sign=ES:*` o `maxspeed`): $F_{\text{source}} = 0.82$.
   - Detección visual local multi-frame (`ROAD_AI` $\ge 3$ fotogramas coherentes): $F_{\text{source}} = 0.65$.
   - Reporte comunitario inicial (`COMMUNITY`), modulado por reputación del autor $r_u \in [0, 1]$:
     $$F_{\text{source}} = 0.35 + 0.35 \cdot r_u$$

2. **Antigüedad / Decaimiento temporal ($F_{\text{age}}$):**
   Decaimiento exponencial adaptado a la vida media ($T_{1/2}$) propia de cada tipo de elemento, siendo $\Delta t$ el tiempo transcurrido desde `source_updated_at` o la última confirmación positiva:
   $$F_{\text{age}} = \exp\left(-\ln(2) \cdot \frac{\Delta t}{T_{1/2}}\right)$$
   - Valores de diseño de referencia de $T_{1/2}$:
     - Incidencia efímera comunitaria (obstáculo/retención/radar móvil): $T_{1/2} = 45\text{ min}$.
     - Incidencia oficial SRTI abierta mientras siga en el feed activo: $F_{\text{age}} \ge 0.90$ si el feed está sano; cae con $T_{1/2} = 30\text{ min}$ si el feed deja de refrescar.
     - Señal estática OSM (`ES:*`) o radar fijo oficial publicado: $T_{1/2} = 365\text{ días}$ (refrescado por cada actualización sin bajas del feed o edición verificada).

3. **Confirmaciones / Refutaciones netas ($F_{\text{conf}}$):**
   Sea $P = \sum_{j \in \text{positivas}} w_j$ la suma ponderada de votos `STILL_PRESENT` (donde $w_j$ depende de la reputación del votante y su proximidad espacial) y $N = \sum_{k \in \text{negativas}} w_k$ la suma ponderada de votos `RESOLVED` / `INCORRECT_LOCATION` / `WRONG_TYPE`:
   $$F_{\text{conf}} = \frac{P + \alpha}{P + N + \alpha + \beta}$$
   Con constantes suavizadas $\alpha = 1.0,\ \beta = 0.6$ para evitar saltos extremos con un único voto inicial (un reporte sin refutaciones parte de $F_{\text{conf}} \approx 0.625$ y converge hacia $1.0$ con confirmaciones independientes o hacia $0.0$ ante refutaciones).

4. **Coherencia cartográfica ($F_{\text{map}}$):**
   Evalúa la congruencia topológica y geométrica frente al grafo OSM/Valhalla:
   - Distancia perpendicular del elemento al eje de calzada esperado ($d_{\perp}$): $1.0$ si $d_{\perp} \le 12\text{ m}$; decae linealmente hasta $0.2$ en $d_{\perp} = 40\text{ m}$.
   - Coherencia funcional de clase de vía (p. ej. límite `120` coherente en `motorway`/`trunk`, incoherente en vía residencial urbana `living_street` donde penaliza a $\le 0.30$).

5. **Coherencia de dirección / sentido ($F_{\text{dir}}$):**
   Sea $\Delta\theta = \min(|\theta_{\text{elemento}} - \theta_{\text{calzada}}|, 360^\circ - |\theta_{\text{elemento}} - \theta_{\text{calzada}}|)$:
   $$F_{\text{dir}} = \begin{cases} 1.00, & \text{si elemento es bidireccional o } \Delta\theta \le 25^\circ \\ \max\left(0,\ 1 - \frac{\Delta\theta - 25^\circ}{35^\circ}\right), & \text{si } 25^\circ < \Delta\theta \le 60^\circ \\ 0.00, & \text{si } \Delta\theta > 60^\circ \text{ (sentido opuesto)} \end{cases}$$

6. **Vigencia temporal y estado administrativo ($F_{\text{valid}}$):**
   - $1.00$ si `lifecycle_status IN ('ACTIVE', 'TEMPORARY')` y el instante actual $t \in [\text{valid\_from}, \text{valid\_to}]$ cumpliendo reglas horarias condicionales (p. ej. horario escolar o ventana ZBE).
   - $0.50$ si `valid_to` o regla horaria no consta verificada en una ZBE o señal condicional (*pendiente de verificación*).
   - $0.00$ si fuera de ventana horaria o `valid_to < t` (`EXPIRED`).

7. **Historial de errores ($F_{\text{hist}}$):**
   Penaliza orígenes, celdas de vía o colaboradores con tasa histórica de falsos positivos:
   $$F_{\text{hist}} = 1.00 - \min\left(0.80,\ 0.80 \cdot \frac{E_{\text{err}} + 0.5}{E_{\text{total}} + 5.0}\right)$$
   donde $E_{\text{err}}$ son elementos revertidos/rechazados por error en esa entidad o fuente/celda y $E_{\text{total}}$ el historial evaluado (suavizado bayesiano).

---

### 2.2 Ecuación agregada y compuerta de veto de seguridad

Primero se evalúa la **compuerta dura de seguridad ($V_{\text{gate}}$)** para impedir que un elemento caducado o de la calzada contraria genere falsas alarmas:
$$V_{\text{gate}} = \mathbb{I}(F_{\text{valid}} > 0) \cdot \mathbb{I}(F_{\text{dir}} > 0) \cdot \mathbb{I}(\text{status} \neq \text{REJECTED})$$

Cuando $V_{\text{gate}} = 1$, el índice de confianza se calcula como combinación convexa explícita de los 7 factores:

$$C = V_{\text{gate}} \cdot \Big( 0.28\,F_{\text{source}} + 0.16\,F_{\text{age}} + 0.16\,F_{\text{conf}} + 0.12\,F_{\text{map}} + 0.12\,F_{\text{dir}} + 0.08\,F_{\text{valid}} + 0.08\,F_{\text{hist}} \Big)$$

*Comprobación de suma de pesos:* $0.28 + 0.16 + 0.16 + 0.12 + 0.12 + 0.08 + 0.08 = 1.00$, garantizando $C \in [0.000, 1.000]$.

---

### 2.3 Umbrales operativos de decisión

| Rango de $C$ | Estado asignado (`verification_status`) | Comportamiento en mapa, voz y enrutamiento |
| :--- | :--- | :--- |
| **$C \ge 0.800$** | `VERIFIED` | Publicación plena en mapa, alerta vocal/visual estándar y elegibilidad para cálculo de rutas/desvíos (si es corte oficial). |
| **$0.550 \le C < 0.800$** | `PENDING` (si es nuevo) o `VERIFIED` con advertencia | Se muestra como aviso con matiz explícito (`Pendiente de confirmación` / `Posible...`), priorizado por debajo de hechos oficiales. |
| **$0.300 \le C < 0.550$** | `DISPUTED` / Referencia silenciosa | Oculto en conducción activa para evitar fatiga y falsos avisos; solo visible en capas de moderación o al solicitar confirmación si pasa un vehículo colaborador. |
| **$C < 0.300$ o $V_{\text{gate}} = 0$** | `EXPIRED` / `REJECTED` | Retirado de alertas y rutas activas; queda archivado en historial de auditoría. |

---

### 2.4 Ejemplo de cálculo paso a paso (Dataset de prueba sintético/controlado)

> **Aviso de veracidad:** Los tres casos siguientes corresponden a un **dataset de prueba sintético/controlado** diseñado únicamente para verificar matemáticamente la fórmula de confianza. No representan ubicaciones ni incidentes reales.

| Caso sintético | $F_{\text{source}}$ | $F_{\text{age}}$ | $F_{\text{conf}}$ | $F_{\text{map}}$ | $F_{\text{dir}}$ | $F_{\text{valid}}$ | $F_{\text{hist}}$ | $V_{\text{gate}}$ | Cálculo $C$ | Decisión resultante |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **A. Radar fijo oficial DGT (`QA-RAD-001`)** actualizado hoy en sentido coincidente | `0.95` | `1.00` | `0.85` | `1.00` | `1.00` | `1.00` | `0.98` | `1` | $0.28(0.95)+0.16(1.00)+0.16(0.85)+0.12(1.00)+0.12(1.00)+0.08(1.00)+0.08(0.98) = \mathbf{0.960}$ | `VERIFIED` — Aviso completo `RADAR_FIXED` con origen `OFFICIAL`. |
| **B. Reporte comunitario recién creado (`QA-REP-002`)** por usuario fiable ($r_u=0.80$) sin confirmaciones aún, mismo sentido | `0.63` | `1.00` | `0.625` | `0.95` | `1.00` | `1.00` | `0.90` | `1` | $0.28(0.63)+0.16(1.00)+0.16(0.625)+0.12(0.95)+0.12(1.00)+0.08(1.00)+0.08(0.90) = \mathbf{0.822}$ *(o si $r_u=0.40 \rightarrow F_{\text{source}}=0.49 \Rightarrow C=\mathbf{0.783}$)* | Si $r_u=0.40$: `PENDING` (`0.783`), se muestra con etiqueta *"Pendiente de confirmación"* y solicita validación al siguiente conductor. |
| **C. Detección visual `ROAD AI` (`QA-AI-003`)** en sentido contrario a la vía ($\Delta\theta = 175^\circ$) | `0.65` | `1.00` | `0.625` | `0.70` | `0.00` | `1.00` | `0.90` | `0` | $0 \times (\dots) = \mathbf{0.000}$ | Rechazado por compuerta direccional ($V_{\text{gate}}=0$), evitando falsas alarmas de la calzada opuesta. |

---

## 3. Política Anti-Invención y Resolución de Conflictos

Las reglas siguientes son vinculantes tanto en backend como en cliente:

1. **Ausencia de límite de velocidad (`maxspeed` y `ES:R-301*` ausentes):**
   - El sistema **nunca rellena** un límite numérico como si fuera un dato cartográfico verificado.
   - Respuesta obligatoria: `maxspeed_kmh = null`, `speed_limit_origin = "NONE"`.
   - En UI: indicador `"-- / Verifica señal física"`. Solo si el usuario activa explícitamente la ayuda educativa del RGC (`show_generic_rgc_hint = true`), se muestra un aviso secundario diferenciado (`"Norma general estimada (inferida) — no sustituye señal"`).
2. **Ausencia de datos en tiempo real de infraestructura (recarga eléctrica, aparcamiento, radares móviles):**
   - Prohibido mostrar `"Libre"`, `"Disponible"` o `"Activo"` si el feed oficial no entrega estado telemétrico en vivo. Se muestra `"Estado en tiempo real no disponible"`.
3. **Conflicto entre límite estático OSM y señal temporal de obra (`SRTI` oficial o `ROAD AI`):**
   - Prevalece la **alerta dual de precaución**: el sistema no borra ni oculta el conflicto; advierte de la posible limitación temporal (`OBRA / SRTI` o `VISUAL_AI`) recordando que **la señal física presente en la vía manda siempre**.
4. **Ordenanzas ZBE sin confirmación vigente:**
   - Si no existe fecha de vigencia validada (`valid_from`/`valid_to`) o el municipio modificó criterios recientemente sin verificación, se marca como `PENDING_VERIFICATION` y se recomienda al conductor verificar la señalización de acceso municipal.
5. **Separación visual de `ROADGUARD PREDICT`:**
   - Toda predicción (`INFERRED`) utiliza simbología tenue diferenciada y redacción probabilística (*"Zona de retención frecuente"* / *"Tramo INVIVE de vigilancia intensiva"*), jamás como hecho confirmado en tiempo real.
