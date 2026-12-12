# 11. Plan Integral de QA, Validación y Pruebas de Campo — ROADGUARD GPS

**Versión:** 1.0  
**Estado:** Fase de Diseño (Entregable 11 / Parte 26)  
**Ámbito:** Clientes móviles (Android / iOS), proyección vehicular (Android Auto / CarPlay), motor geoespacial offline/online, ROADGUARD PREDICT, ROAD AI, servicios backend / API OpenAPI y cumplimiento de seguridad vial.

---

## 1. Principios de Calidad y Cobertura

El aseguramiento de calidad de **ROADGUARD GPS** responde a cuatro principios rectores:

1. **Seguridad vial ante todo:** Ninguna prueba en vía pública puede comprometer la atención del conductor. Toda prueba en campo real se realiza con **copiloto/operador dedicado**, manteniendo al conductor libre de interacción manual con el dispositivo (cumplimiento estricto del art. 18 del Reglamento General de Circulación).
2. **Determinismo previo mediante corredores sintéticos:** Antes de validar en carretera real, el 100 % de la lógica geodésica, de map-matching, límites, márgenes y cooldown debe pasar sobre **corredores sintéticos controlados y reproducibles** (`SYNTH-*`), claramente etiquetados y aislados de cualquier dato de producción.
3. **Resiliencia en condiciones adversas:** Un avisador/asistente de conducción debe comportarse de manera predecible bajo degradación GNSS, túneles sin cobertura, pérdida súbita de red, cambios de foco de audio Bluetooth y restricciones de segundo plano del sistema operativo.
4. **Trazabilidad y evidencia verificable:** Todo resultado de prueba debe reportarse con métricas objetivas observadas y sin omitir fallos ni condiciones simuladas.

> [!NOTE]
> **Estado actual del repositorio:** Este documento define la estrategia y especificación completa de pruebas durante la fase de diseño. Aún no existe código ejecutable ni suites implementadas en el workspace; al iniciar la fase de implementación, los suites automatizados en Python/Node/Kotlin/Swift deberán integrarse en CI/CD respetando exactamente los contratos, corredores sintéticos y umbrales aquí definidos.

---

## 2. Estrategia Piramidal de Pruebas

```mermaid
flowchart TD
    L6["6. Pruebas de Campo Controladas (Copiloto / Vehiculo Instrumentado)"]
    L5["5. Rendimiento, Bateria, RAM y Estabilidad Termica (2h-4h)"]
    L4["4. UI, Accesibilidad y Android Auto / CarPlay"]
    L3["3. Contrato OpenAPI, Feeds DGT NAP / OSM y Seguridad API"]
    L2["2. Integracion y Corredores Sinteticos (GNSS + Map-Matching + Audio + Offline)"]
    L1["1. Pruebas Unitarias (Geodesia, Limites, Margenes, Cooldown, ROADGUARD PREDICT, ROAD AI)"]

    L1 --> L2 --> L3 --> L4 --> L5 --> L6
```

| Nivel | Alcance técnico | Herramientas / Stack objetivo | Frecuencia de ejecución | Criterio de bloqueo en CI/Release |
| :--- | :--- | :--- | :--- | :--- |
| **1. Unitarias** | Fórmulas geodésicas (Haversine, Vincenty corto, proyección sobre segmento), ángulo de rumbo, máquina de estados de alerta, resolución jerárquica de límites (`traffic_sign=ES:*`), márgenes, deduplicación, cooldown, scoring de **Trust Engine** / **ROADGUARD PREDICT** y postprocesado **LiteRT** de **ROAD AI**. | JUnit 5 / Kotest (Android), XCTest (iOS), `pytest` (Python 3.12 / FastAPI / modelos), Vitest/Jest (si aplica en tooling). | En cada *commit* / Pull Request. | **100 % pass** y cobertura ≥ 85 % en módulos críticos de cálculo de alertas y límites. |
| **2. Integración y Corredores Sintéticos** | Reproducción determinista de trazas NMEA/GPX sintéticas sobre el motor completo: ingestión GNSS → filtro Kalman/EMA → *map-matching* (local + Valhalla `/trace_route`) → motor de alertas → Audio Focus/TTS + persistencia local SQLCipher + cola offline (*outbox*) + verificación `SHA-256` de paquetes regionales. | Test harnesses con inyección de *mock location*, `pytest` + simulador de corredores `SYNTH-*`, Android Instrumentation / iOS Integration tests. | En cada Pull Request a `main` y *nightly build*. | **0 regresiones** en matriz de corredores `SYNTH-01` a `SYNTH-10`. |
| **3. Contrato OpenAPI y Feeds** | Validación estricta de esquemas OpenAPI 3.1 (`docs/api/openapi.yaml`, FastAPI + Pydantic v2, `/v1/*`, códigos 2xx/4xx/5xx, JWT/refresh rotation, `Idempotency-Key`, rate limiting Redis, SSE/WebSocket SRTI, consultas H3/geohash) y parsers **DGT NAP (DATEX II v3.7)**, **SCT**, **DT-GV**, **AEMET CAP v1.2** y extractos OSM. | Schemathesis / OpenAPI-core, Pact (Consumer-Driven Contracts), `pytest` + fixtures DATEX II v3.7 y CAP v1.2 reales anonimizados y corruptos. | En cada PR de API/backend o cambio de contrato. | **0 desviaciones de esquema** y tolerancia probada a campos nulos/desconocidos. |
| **4. UI, Accesibilidad y Vehículo** | Contraste diurno/nocturno, tipografía legible a distancia de salpicadero, áreas táctiles mínimas, bloqueo de interacción compleja en movimiento (`> 10 km/h`), TalkBack/VoiceOver, flujos Android Auto (`CarAppService`) y CarPlay (`CPMapTemplate`). | Espresso / Compose UI Test, XCUITest, Accessibility Scanner, Android Auto Desktop Head Unit (DHU), CarPlay Simulator. | En cada PR de UI y previo a *release candidate*. | **0 fallos críticos de accesibilidad** y cumplimiento de límites de interacción en conducción. |
| **5. Rendimiento, Batería y Memoria** | Consumo de batería (%/h), huella RAM (PSS/RSS/phys_footprint), fugas de memoria en sesiones de 4 h, thermal throttling con ROAD AI NPU/GPU activo vs desactivado, wakelocks en Doze Mode. | Android Profiler / `dumpsys meminfo` / `batterystats`, Xcode Instruments (Leaks, Energy Log), bancos térmicos controlados. | Semanal y obligatorio en cada *Release Candidate*. | Cumplimiento estricto de los KPI de batería, RAM y latencia p95/p99. |
| **6. Campo Controlado** | Validación real en autovía, carretera convencional, entorno urbano denso, túneles, enlaces multi-nivel y pasos fronterizos con dispositivo de referencia GNSS/RTK o secundario sincronizado. | Vehículo instrumentado, **conductor + copiloto operador**, registro sincronizado de logs cifrados locales y grabación de pantalla del dispositivo de prueba (nunca manipulado por el conductor). | Pre-release mayor y ante cambios en map-matching o audio Bluetooth. | Superación de umbrales Recall, Miss Rate, FPR, Antelación y validación manual del copiloto. |

---

## 3. Diseño de Corredores Sintéticos Controlados (`SYNTH-*`)

Todos los corredores sintéticos se almacenan en repositorios de fixtures de QA bajo el prefijo `SYNTH-`, con metadatos explícitos `"synthetic": true` y coordenadas de referencia reproducibles (basadas en geometrías viales representativas con incidencias **ficticias e identificadas como sintéticas** para evitar cualquier confusión con datos reales de producción).

| ID Corredor | Escenario físico simulado | Parámetros de entrada sintéticos | Qué valida |
| :--- | :--- | :--- | :--- |
| **`SYNTH-01`** | Recta de autovía limpia con radar fijo | Velocidad constante 120 km/h, HDOP 0.9, radar en PK ficticio km 10.0, límite 120 km/h, distancia automática y fija (100..2000 m). | Precisión de distancia de disparo, latencia E2E y antelación temporal. |
| **`SYNTH-02`** | Cañón urbano denso con deriva GNSS | HDOP oscilante 3.5–7.5, saltos laterales de ±18 m a 30–50 km/h, paradas en semáforo con deriva de 0–4 km/h. | Estabilidad de map-matching, supresión de falsos rebotes y velocidad cero en parado. |
| **`SYNTH-03`** | Túnel de 1.400 m con curva y radar de tramo | Pérdida total de fix GNSS al entrar (t=120 s), duración 55 s a 90 km/h, recuperación de fix a la salida con error inicial de +25 m. | Dead-reckoning, aviso previo a entrada, cálculo de velocidad media en tramo y ausencia de falso re-disparo a la salida. |
| **`SYNTH-04`** | Vía de servicio paralela a autovía (12 m de separación) | Vehículo circulando por vía de servicio a 45 km/h (límite 50) paralelo a autovía (límite 120) con radar en la autovía. | Filtrado lateral de carretera paralela y ausencia de falso positivo cruzado. |
| **`SYNTH-05`** | Calzadas opuestas separadas por mediana + paso elevado | Radar orientado sentido N→S (`bearing 180° ± 15°`), vehículo circulando S→N (`bearing 0°`), más cruce perpendicular en puente superior (+6 m cota). | Filtrado direccional (Δθ ≈ 180°) y discriminación topológica de cruces a distinto nivel. |
| **`SYNTH-06`** | Jerarquía de límites y límites desconocidos | Segmentos sucesivos: obra temporal (60), específico tramo (80), vía urbana OSM sin `maxspeed` (general 50/30), camino rural sin clasificación ni dato (`UNKNOWN`). | Precedencia normativa y visualización explícita de `Límite desconocido` sin inventar velocidad. |
| **`SYNTH-07`** | Oscilación en frontera de margen (0/3/5/10/15 km/h) | Velocidad oscilando `124..126 km/h` con límite 120 km/h y margen `+5 km/h` (umbral 125 km/h). | Regla de disparo estricta, histéresis de salida y prevención de bucle acústico. |
| **`SYNTH-08`** | Radar duplicado multi-fuente | Misma ubicación reportada por DGT NAP (`id_dgt`), OSM (`node_osm`) a 22 m y reporte comunitario a 40 m en mismo rumbo. | Deduplicación espacio-direccional y prioridad de fuente oficial. |
| **`SYNTH-09`** | Retorno y cooldown en ida y vuelta | Paso por radar en sentido ida, cambio de sentido en rotonda a 400 m y re-paso en sentido contrario o segundo paso antes/después del cooldown. | Ventana de cooldown por clúster/dirección sin bloquear alertas legítimas nuevas. |
| **`SYNTH-10`** | Apagón de red y recuperación con cola offline | Corte total de red 20 min durante ruta precargada; 1 reporte comunitario válido en zona offline; reconexión 4G intermitente. | Operación autónoma offline y sincronización idempotente sin tormenta de red. |

---

## 4. Casos de Prueba Detallados por Dominio Funcional y Técnico

### 4.1. Posicionamiento, Map-Matching y Casos Geoespaciales

| ID | Caso de Prueba | Precondiciones | Pasos / Entrada | Resultado Esperado | Criterio de Aceptación |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **QA-GPS-01** | Precisión GPS en cielo abierto vs degradación urbana | Motor GNSS a 1 Hz; corredor `SYNTH-01` y `SYNTH-02`. | Inyectar traza `SYNTH-01` (HDOP 0.9) y luego `SYNTH-02` (saltos ±18 m, HDOP > 4.0) y parada 30 s en semáforo. | En `SYNTH-01` el snap a vía es inmediato; en `SYNTH-02` el filtro Kalman/EMA amortigua saltos sin cambiar erróneamente de calle ni disparar alertas en parado. | CEP50 ≤ 2,5 m (`SYNTH-01`); CEP95 ≤ 12 m (`SYNTH-02`); 0 alertas por deriva en velocidad = 0 km/h. |
| **QA-GPS-02** | Deriva y pérdida de señal en túneles | Corredor `SYNTH-03`; mapa offline del túnel cargado; radar de tramo o punto dentro/salida del túnel. | Simular pérdida total de GNSS al PK entrada túnel durante 55 s; recuperar fix al salir con salto inicial de +25 m. | Se anuncia el radar **antes** de entrar al túnel según distancia configurada; la app mantiene proyección estimada (*dead-reckoning* acotado en tiempo/distancia), no muestra error intrusivo ni pierde el estado de radar de tramo, y no re-dispara la alerta al recuperar señal. | 100 % de avisos previos emitidos antes de perder señal; 0 re-disparos falsos al recuperar GNSS. |
| **QA-GPS-03** | Filtrado de carreteras paralelas | Corredor `SYNTH-04`; autovía (120) y vía de servicio (50) separadas 12 m con radar en la autovía. | Circular por la vía de servicio a 45 km/h pasando frente al radar situado en el tronco de la autovía; posteriormente repetir circulando por la autovía a 118 km/h. | Al ir por la vía de servicio, el map-matcher bloqueado por topología de red (grafo conectado) no salta a la autovía ni emite alerta de radar de tronco; al ir por la autovía sí alerta. | Falsos positivos en vía paralela = 0 % en `SYNTH-04`; detección en vía principal = 100 %. |
| **QA-GPS-04** | Filtrado de sentido contrario y pasos a distinto nivel | Corredor `SYNTH-05`; radar unidireccional `bearing=180°` (cono ±30°) y paso superior perpendicular. | Aproximarse con `bearing=0°` (sentido contrario, $\Delta\theta=180°$) y luego por puente superior (`bearing=90°`). | Ninguna alerta emitida en sentido contrario ni en el puente superior al no existir conectividad topológica ni alineación angular con la calzada vigilada. | 0 falsos positivos en sentido contrario y cruces a distinto nivel. |
| **QA-GPS-05** | Incorporación en Y con ángulo agudo (< 25°) | Bifurcación autovía/salida con ángulo de 18° y radar en el tronco tras el desvío. | Tomar el ramal de salida manteniéndose fuera del tronco principal. | Una vez confirmada la transición topológica al ramal de salida, se cancela o no se emite la alerta del tronco; si ya estaba en curso, cesa limpiamente. | Cancelación en ≤ 2 s tras divergencia > 8 m del tronco. |

### 4.2. Distancias Configurables, Límites de Velocidad y Márgenes

| ID | Caso de Prueba | Precondiciones | Pasos / Entrada | Resultado Esperado | Criterio de Aceptación |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **QA-DIST-01** | Distancias fijas configurables (100 m .. 2000 m) | Corredor `SYNTH-01`; probar límites extremos 100 m, 500 m, 1000 m, 2000 m e intentos inválidos (50 m, 2500 m). | Configurar cada distancia y circular a 90 km/h (25 m/s) y 120 km/h (33,3 m/s); probar entrada 50 m y 2500 m en settings/API. | La UI/API valida y restringe estrictamente al rango `[100, 2000]` m. La alerta se emite cuando la distancia restante por ruta coincide con `d_config` compensando latencia de audio. | Error de distancia real de disparo dentro de `[d_config - 35 m, d_config + 20 m]` a 120 km/h; rechazo de valores fuera de `[100, 2000]`. |
| **QA-DIST-02** | Distancia en modo Automático dependiente de velocidad/vía | Modo distancia = `AUTO`. | Circular por ciudad a 40 km/h (vía urbana), convencional a 90 km/h y autovía a 120 km/h. | La distancia de aviso escala dinámicamente (ej. ~250–350 m en urbano 40–50 km/h; ~550–700 m a 90 km/h; ~800–1000 m a 120 km/h) manteniendo ventana de antelación segura sin saturar al conductor en ciudad. | Antelación efectiva entre **15 s y 25 s** en los tres escenarios. |
| **QA-LIM-01** | Precedencia entre límites temporales, variables, específicos, generales y desconocidos | Corredor `SYNTH-06` con capas DGT NAP (panel variable/obra), OSM `maxspeed` y ROAD AI. | Transitar por los 5 tramos: (1) límite variable DGT `80`, (2) señal temporal de obra `60` detectada o informada, (3) tramo con `maxspeed=100`, (4) vía urbana sin etiqueta explícita → regla general España (`30`/`50`), (5) pista/vía sin datos fiables (`UNKNOWN`). | Jerarquía aplicada: `Temporal/Variable > Específico de tramo/carril > Regla general inequívoca por categoría de vía > Desconocido`. En el tramo (5) muestra `--` / `Límite desconocido` y **no** asume un número inventado ni activa alerta sonora de exceso. | 100 % exactitud en tabla de precedencia; 0 límites inventados en estado `UNKNOWN`. |
| **QA-MARG-01** | Márgenes de tolerancia (0, 3, 5, 10, 15 km/h) e histéresis | Corredor `SYNTH-07`; radar fijo límite 120 km/h; probar todos los márgenes permitidos `{0, 3, 5, 10, 15}` km/h. | Para margen `+5 km/h` (umbral > 125 km/h): mantener 124, luego 125 exacto, luego 126 km/h; después oscilar entre 124 y 126 km/h cada 2 s. | A 124 y 125 km/h NO dispara aviso de exceso (estricto `v > limite + margen`, o regla explícita documentada); a 126 km/h dispara alerta visual/acústica; la histéresis (p. ej. -3 km/h o ventana 5 s) impide re-disparos repetidos durante la oscilación. | 100 % consistencia en los 5 escalones `{0, 3, 5, 10, 15}`; ≤ 1 aviso sonoro de exceso por evento oscilatorio. |

### 4.3. Deduplicación, Cooldown, Conectividad Offline y Audio/Sistema

| ID | Caso de Prueba | Precondiciones | Pasos / Entrada | Resultado Esperado | Criterio de Aceptación |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **QA-DEDUP-01** | Deduplicación multi-fuente (DGT NAP + OSM + Comunidad) | Corredor `SYNTH-08` con 3 registros del mismo radar en un radio de 40 m y mismo rumbo. | Ingerir las tres fuentes y recorrer el tramo una sola vez. | El motor fusiona los registros en un único `alert_cluster_id`, priorizando metadatos oficiales DGT NAP; se emite **un solo aviso** al conductor. | Tasa de duplicación = 0 % en radio ≤ 75 m y ángulo ≤ 30°. |
| **QA-COOL-01** | Cooldown de alerta y radares de tramo | Corredor `SYNTH-09` + tramo de velocidad media de 3,5 km. | (A) Pasar por radar puntual, dar vuelta antes de expirar cooldown (ej. 90 s) en sentido opuesto y volver a pasar tras expirar cooldown. (B) Entrar en radar de tramo y circular hasta pórtico de salida. | (A) No repite aviso dentro de la misma pasada/dirección durante el cooldown; en dirección opuesta/nueva pasada tras salir de zona de influencia sí evalúa correctamente. (B) Mantiene barra/estado de radar de tramo con velocidad media calculada hasta cruzar salida + margen de seguridad de 50 m. | 0 avisos repetidos en una misma aproximación; cálculo de velocidad media con error ≤ 0,5 km/h respecto a integral de traza. |
| **QA-OFF-01** | Pérdida de conexión y modo offline | Corredor `SYNTH-10`; paquete regional Valhalla/MapLibre descargado previamente con verificación `SHA-256` íntegra; modo avión / corte DNS/TCP a mitad de ruta. | Activar modo avión durante 20 min; pasar por 2 radares fijos en caché; enviar 1 reporte comunitario opcional; restaurar conexión. | Las alertas de radares/límites cacheados siguen funcionando al 100 % sin lag ni diálogos bloqueantes; la app indica sutilmente modo offline (`RF-051`); el reporte en cola (*outbox*) se sincroniza al recuperar red con `Idempotency-Key` sin duplicarse. | Recall offline en fijos/tramo ≥ 99 %; 0 crashes; 0 reportes duplicados al reconectar; fallo controlado si `SHA-256` corrupto. |
| **QA-AUD-01** | Bluetooth HFP/A2DP y Audio Focus | Smartphone emparejado con unidad de coche (y pruebas con manos libres HFP y altavoces A2DP). | Probar 4 estados: (1) música Spotify por A2DP, (2) radio FM del coche con móvil conectado solo por HFP, (3) llamada telefónica en curso, (4) altavoz del teléfono sin BT. | En (1) solicita `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, baja música, pronuncia aviso completo sin recorte inicial y restaura volumen. En (2) usa canal HFP/SCO con pre-roll/silencio de 300–500 ms para no cortar la primera sílaba. En (3) no interrumpe la llamada con TTS intrusivo (usa tono discreto + alerta visual). | 0 sílabas iniciales cortadas en TTS; restauración de foco de audio 100 % tras cada aviso. |
| **QA-BG-01** | Segundo plano, pantalla apagada y ahorro de batería | Android (Doze Mode + App Standby) e iOS (pantalla bloqueada); navegación activa iniciada por el usuario. | Bloquear pantalla durante 45 min pasando por 5 puntos de alerta sintéticos/simulados y cambiar a otra app en primer plano. | El Foreground Service (Android) / `allowsBackgroundLocationUpdates` (iOS) mantiene GPS a 1 Hz sin throttling; los avisos sonoros se emiten puntualmente con la pantalla apagada y notificación persistente visible. | Variación de antelación respecto a primer plano ≤ 10 %; 0 terminaciones del servicio por el SO en sesiones de 2 h. |
| **QA-CAR-01** | Android Auto y CarPlay | DHU / unidad real Android Auto y CarPlay Simulator / vehículo compatible. | Iniciar sesión en móvil, conectar USB/inalámbrico al coche, navegar por mapa, recibir alerta de radar y validar reporte rápido / voz. | Transición fluida móvil → pantalla del vehículo sin duplicar motor ni audio; cumplimiento estricto de plantillas nativas (`NavigationTemplate` / `CPMapTemplate`), bloqueo de menús profundos, tipografía legible y manejo completo desde mandos del coche/voz. | 0 excepciones de `CarAppService` / `CPInterfaceController`; 0 notificaciones duplicadas teléfono+coche; cumplimiento checklist Google/Apple Car guidelines. |

---

## 5. Métricas Cuantitativas Objetivo y Fórmulas de Medición

Todas las métricas se evalúan separadamente sobre **(A) Corredores sintéticos `SYNTH-*`** y **(B) Campañas de campo controlado**, reportando siempre tamaño muestral ($N$), percentiles e intervalos cuando aplique.

### 5.1. Tabla de KPIs Objetivo y Fórmulas

| Métrica | Fórmula Matemática | Definición de Variables | Objetivo Release (Sintético) | Objetivo Release (Campo Real) |
| :--- | :--- | :--- | :--- | :--- |
| **Tasa de detección (Recall)** | $$\text{Recall} = \frac{TP}{TP + FN} \times 100\%$$ | $TP$: radares/alertas reales en la ruta anunciados dentro de la ventana válida. $FN$: radares existentes omitidos o anunciados tarde ($< 3\text{ s}$ / $< 50\text{ m}$). | $\ge 99{,}5\%$ (fijos/tramo)<br>$\ge 97{,}0\%$ (complejos) | $\ge 99{,}0\%$ (fijos/tramo)<br>$\ge 95{,}0\%$ (urbano denso) |
| **Tasa de omisión (Miss Rate / FNR)** | $$\text{Miss Rate} = \frac{FN}{TP + FN} = 1 - \text{Recall}$$ | Fracción de eventos reales no alertados a tiempo. | $\le 0{,}5\%$ ($0\%$ en autopista/túnel) | $\le 1{,}0\%$ ($0\%$ en autopista) |
| **Tasa de falsos positivos por distancia ($\text{FPR}_{100\text{km}}$)** | $$\text{FPR}_{100\text{km}} = \frac{FP}{D_{\text{total}}[\text{km}]} \times 100$$ | $FP$: alertas emitidas donde no existe radar/incidencia aplicable a la vía y sentido circulados. $D_{\text{total}}$: km totales validados. | $\le 0{,}2\text{ FP} / 100\text{ km}$ | $\le 0{,}5\text{ FP} / 100\text{ km}$ |
| **Tasa de falsos descubrimientos / negativos candidatos ($\text{FDR}$ y $\text{FPR}_{\text{neg}}$)** | $$\text{FDR} = \frac{FP}{TP + FP} \quad ; \quad \text{FPR}_{\text{neg}} = \frac{FP}{FP + TN_{\text{cand}}}$$ | $TN_{\text{cand}}$: pasos por vías paralelas, calzadas opuestas o cruces a distinto nivel correctamente ignorados. | $\text{FPR}_{\text{neg}} \le 0{,}5\%$ | $\text{FDR} \le 2{,}0\%$<br>$\text{FPR}_{\text{neg}} \le 1{,}0\%$ |
| **Antelación real en metros ($d_{\text{ant}}$)** | $$d_{\text{ant}} = s_{\text{ruta}}(P_{\text{evento}}) - s_{\text{ruta}}(P_{\text{alerta\_inicio}})$$ | Diferencia de kilometraje sobre la polilínea de ruta entre el punto exacto donde inicia el aviso acústico/visual y el punto del evento. | $\lvert d_{\text{ant}} - d_{\text{cfg}} \rvert \le 20\text{ m}$ (auto: $\pm 5\%$) | $d_{\text{ant}} \in [d_{\text{cfg}} - 35\text{ m},\, d_{\text{cfg}} + 25\text{ m}]$ a 120 km/h |
| **Antelación real en segundos ($t_{\text{ant}}$)** | $$t_{\text{ant}} = \frac{d_{\text{ant}}}{v_{\text{vehículo}}}$$ | Tiempo disponible desde el inicio de la alerta hasta alcanzar el punto del radar/peligro a velocidad actual. | Modo Auto: $15\text{ s} \le t_{\text{ant}} \le 25\text{ s}$ | Modo Auto: $\ge 15\text{ s}$ (mínimo absoluto $\ge 8\text{ s}$ en modo 100 m urbano) |
| **Latencia punta-a-punta ($L_{\text{E2E}}$)** | $$L_{\text{E2E}} = t_{\text{render\_UI/audio}} - t_{\text{fix\_GNSS\_cruce\_umbral}}$$ | Tiempo desde que el fix GNSS que cruza el umbral entra al receptor de la app hasta que inicia el TTS/beep y se actualiza la UI (`RNF-01` < 250 ms local). | p50 $\le 120\text{ ms}$<br>p95 $\le 220\text{ ms}$ | p50 $\le 150\text{ ms}$<br>p95 $\le 250\text{ ms}$ (local/UI)<br>p99 $\le 350\text{ ms}$ (incl. bus BT) |
| **Consumo de batería ($\Delta B$)** | $$\Delta B = \frac{\text{SoC}(t_0) - \text{SoC}(t_1)}{(t_1 - t_0)_{\text{horas}}}$$ | Medido sin cable de carga en dispositivos de referencia (batería 4500–5000 mAh, brillo fijo 50 %, red 4G/5G normal). | N/A (emulador no válido para energía) | $\le 5\%/\text{h}$ pantalla apagada<br>$\le 9\%/\text{h}$ mapa activo sin ROAD AI<br>$\le 14\%/\text{h}$ con ROAD AI activo |
| **Consumo de RAM y fugas ($M_{\text{PSS}}, \text{Leak}$)** | $$\text{Leak} = \frac{\text{PSS}(t_{\text{fin}}) - \text{PSS}(t_{\text{estab}})}{\Delta t_{\text{horas}}}$$ | Memoria residente/proporcional (Android `PSS` / iOS `phys_footprint`) tras estabilización inicial (minuto 10 a hora 4). | $\text{PSS}_{\text{base}} \le 180\text{ MB}$<br>$\text{Leak} \le 1\text{ MB/h}$ | $\text{PSS}_{\text{base}} \le 180\text{ MB}$<br>$\text{PSS}_{\text{AI}} \le 380\text{ MB}$<br>$\text{Leak} \le 2\text{ MB/h}$ |
| **Precisión geográfica ($\text{CEP50} / \text{CEP95}$)** | $$\text{CEP}_p = \text{Percentil}_p\left(\{\|\hat{x}_i - x_i^{\text{ref}}\|_2\}_{i=1}^N\right)$$ | Distancia euclídea/geodésica 2D horizontal entre posición estimada tras map-matching $\hat{x}_i$ y *ground truth* $x_i^{\text{ref}}$ (RTK o traza sintética). | Cielo abierto:<br>$\text{CEP50} \le 2{,}0\text{ m}$<br>$\text{CEP95} \le 4{,}5\text{ m}$ | Cielo abierto: $\le 2{,}5 / 6{,}0\text{ m}$<br>Urbano denso: $\le 5{,}0 / 12{,}0\text{ m}$ |

### 5.2. Nota Metodológica sobre `FPR` en Flujos Continuos

En navegación continua no existe una "tasa de falsos positivos" clásica por evento discreto si no se define el denominador de negativos verdaderos ($TN$). Por ello, ROADGUARD GPS exige reportar **ambas** métricas complementarias:
1. **$\text{FPR}_{100\text{km}}$** (tasa normalizada por distancia conducida), intuitiva para UX y fatiga de alertas.
2. **$\text{FPR}_{\text{neg}}$** calculada exclusivamente sobre segmentos negativos de alto riesgo (*stress negatives*): pasos por vías paralelas, calzadas en sentido contrario y pasos superiores/inferiores donde existe un radar cercano a $\le 100\text{ m}$ en línea recta que **debe** ser descartado.

---

## 6. Protocolo de Pruebas de Campo Controladas (Seguridad Vial Obligatoria)

Las pruebas en carretera abierta solo se autorizan tras superar el 100 % de los corredores sintéticos `SYNTH-01` a `SYNTH-10`.

### 6.1. Reglas de Seguridad Innegociables

1. **Separación estricta de roles:**
   - **Conductor:** su única función es conducir respetando íntegramente el Reglamento General de Circulación y los límites físicos de la vía. **Tiene terminantemente prohibido tocar, mirar de forma sostenida, configurar o anotar nada en el teléfono o pantalla durante la marcha** (art. 18.1 y 18.2 RGC).
   - **Copiloto / Operador de QA:** viaja en el asiento del acompañante con el equipo secundario de anotación/diagnóstico; es el único autorizado para marcar timestamps de eventos, cambiar configuraciones de prueba, verificar logs de telemetría de depuración (activados solo en builds de QA con consentimiento del equipo) y monitorizar temperatura/batería.
2. **Instalación física conforme a normativa:** El terminal principal bajo prueba va fijado en un soporte homologado que no invade el campo de visión directa ni el despliegue de airbags.
3. **Respeto estricto de los límites de velocidad:** Ninguna prueba de margen o exceso de velocidad implica infringir los límites legales en vía pública. Para validar alertas de exceso por encima de la velocidad máxima de una autopista o carretera, se utilizan **exclusivamente**:
   - Corredores sintéticos (`SYNTH-*`), o
   - **Pistas cerradas / circuitos de pruebas**, o
   - Tramos con límite inferior donde probar un margen reducido configurado (p. ej. límite real de 80 km/h o 50 km/h con margen de prueba `0` o `3` km/h simulando aviso previo sin rebasar el margen de seguridad, o bien reduciendo temporalmente el límite en un *build* de QA con capa sintética superpuesta en pista cerrada).
4. **Vehículo de referencia:** Siempre que se mida `CEP50/CEP95` en campo real, el vehículo lleva un receptor GNSS de referencia de alta frecuencia (≥ 5–10 Hz, preferiblemente RTK/multibanda en techo) sincronizado por reloj NTP/GPS para obtener la trayectoria *ground truth*.

### 6.2. Matriz de Campaña Mínima Pre-Release (España)

| Circuito / Entorno | Distancia mínima | Objetivo principal |
| :--- | :--- | :--- |
| **Autovía / Autopista con vías de servicio y enlaces** | 120 km | Radares fijos, radar de tramo, `SYNTH-04` real (vías de servicio paralelas), distancia automática a 120 km/h, Android Auto / CarPlay. |
| **Urbano denso (cañón urbano + túneles urbanos)** | 40 km | Deriva GNSS, túneles con bifurcaciones, límites 20/30/50 km/h, Bluetooth HFP/A2DP con música y llamadas, pantalla apagada. |
| **Carretera convencional y secundaria** | 80 km | Cambios frecuentes 90/70/50, tramos sin `maxspeed` en OSM (`UNKNOWN` vs regla general 90), pérdida de cobertura 4G/5G y modo offline. |

---

## 7. Criterios de Aprobación de Release (*Go / No-Go Gate*)

Una versión candidata a producción es **bloqueada automáticamente (NO-GO)** si ocurre cualquiera de las siguientes condiciones:

1. **Fallo de seguridad vial o legal:** cualquier interacción táctil compleja habilitada en movimiento (`> 10 km/h`), pérdida de visibilidad de señalización crítica, o exposición de avisos prohibidos en jurisdicciones bloqueadas (p. ej. Alemania/Suiza o pin exacto en Francia).
2. **Regresión en corredores sintéticos `SYNTH-*`:** fallo en cualquiera de los casos `QA-GPS-*`, `QA-DIST-*`, `QA-LIM-*`, `QA-MARG-*`, `QA-DEDUP-*`.
3. **Miss Rate crítico:** $\text{Miss Rate} > 1{,}0\%$ global o cualquier omisión no justificada de radar fijo/tramo oficial DGT en pruebas de campo.
4. **Falsos positivos excesivos:** $\text{FPR}_{100\text{km}} > 0{,}5$ o $\text{FPR}_{\text{neg}} > 1{,}0\%$ en vías paralelas/sentido contrario.
5. **Inestabilidad / Fugas:** cualquier *crash* (`FATAL EXCEPTION`), cierre del Foreground Service por el sistema operativo, `Leak > 2 MB/h` o consumo de batería superior a los umbrales máximos definidos.
6. **Contratos o privacidad rotos:** fallo en pruebas de contrato OpenAPI o transmisión no autorizada de ubicación precisa / frames de cámara fuera de los supuestos aprobados en `15_estrategia_privacidad.md`.
