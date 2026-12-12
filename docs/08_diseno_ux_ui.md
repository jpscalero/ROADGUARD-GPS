# 08 — Sistema de Diseño UX/UI de ROADGUARD GPS (Mercado España)

> **Fase de Diseño · Entregable 8 (Parte 28)**  
> **Ámbito:** Aplicación móvil Android (Jetpack Compose) e iOS (SwiftUI), superficies integradas Android Auto / Apple CarPlay y prototipo web de validación.  
> **Marco normativo de referencia:** Reglamento General de Circulación (RGC, art. 18), Catálogo Oficial de Señales de Circulación de la DGT, WCAG 2.2 (AA/AAA).

---

## 1. Identidad Visual Propia y Principios Rectores

**ROADGUARD GPS** adopta una identidad propia denominada **«Copiloto Técnico de Precisión»**: estética de instrumentación aeronáutica y automotriz sobria, de alto contraste y cero ruido visual. A diferencia de navegadores sociales centrados en la gamificación o en mapas saturados de marcas comerciales, ROADGUARD GPS prioriza la **legibilidad instantánea**, la **seguridad jurídica del conductor** y la **transparencia epistémica del dato**.

### Principios de diseño obligatorios

1. **Regla del vistazo de 1,5 segundos:** En conducción activa, el conductor debe extraer la maniobra siguiente, su velocidad frente al límite legal y cualquier alerta crítica en menos de 1,5 s sin reenfocar la vista.
2. **Transparencia del origen y confianza del dato:** Todo límite, radar, señal o predicción exhibe su estado explícito:
   - **Confirmado:** Dato contrastado con fuente oficial DGT, cartografía validada o consenso multi-fuente.
   - **Pendiente:** Reporte comunitario reciente en ventana de validación.
   - **Inferido:** Estimación probabilística de *ROADGUARD PREDICT* o telemetría histórica; nunca se presenta como certeza reglamentaria.
   - **Límite desconocido:** Si el tramo carece de etiqueta de velocidad fiable, la interfaz muestra `--` y la etiqueta `Límite desconocido`. Queda prohibido inventar o interpolar límites arbitrarios (p. ej., asumir 50 o 90 km/h sin respaldo).
3. **Prevalencia física absoluta:** Todas las pantallas de conducción y pre-viaje mantienen visible que las señales físicas de la vía y las indicaciones de los agentes de la autoridad prevalecen siempre sobre el navegador.
4. **Cero patrones oscuros y cero saturación:** Sin anuncios emergentes, sin chats, sin avatares distractores sobre la calzada y sin muros de pago sobre alertas de seguridad vial.

---

## 2. Sistema de Color y Temas (Design Tokens)

ROADGUARD GPS utiliza **Modo Oscuro Predominante** por defecto para evitar el deslumbramiento en conducción nocturna, túneles y amaneceres/atardeceres, acompañado de un **Modo Claro de Alto Contraste** específico para parabrisas expuestos a luz solar directa.

### 2.1 Modo Oscuro Predominante — «Noche Asfalto»

El fondo base `#0B0F14` evita el negro absoluto `#000000` en superficies desplazables para prevenir el efecto de estela (*OLED smearing*), manteniendo una emisión lumínica mínima que preserva la adaptación escotópica del ojo.

| Token CSS / Compose | Hexadecimal | Uso principal | Ratio WCAG verificado |
| :--- | :--- | :--- | :--- |
| `--bg-canvas` | `#0B0F14` | Fondo general de mapa y lienzo base | — |
| `--bg-surface-1` | `#131922` | Tarjetas HUD, panel de maniobra y barras | — |
| `--bg-surface-2` | `#1B2330` | Botones táctiles en marcha y chips interactivos | — |
| `--bg-surface-elevated` | `#232D3D` | Modales en parado y tarjetas seleccionadas | — |
| `--text-primary` | `#F4F7FB` | Velocímetro, instrucción principal y títulos | **17,89:1** s/ canvas · **16,43:1** s/ surface-1 (AAA) |
| `--text-secondary` | `#B4C2D6` | Metadatos de ruta, calles secundarias | **10,64:1** s/ canvas · **9,77:1** s/ surface-1 (AAA) |
| `--text-muted` | `#94A3B8` | Etiquetas auxiliares y estado desconocido | **7,50:1** s/ canvas · **6,88:1** s/ surface-1 (AA/AAA) |
| `--brand-accent` | `#22D3EE` | Ruta activa, foco y telemetría de precisión | **10,63:1** s/ canvas · **9,77:1** s/ surface-1 (AAA) |
| `--text-on-accent` | `#0F172A` | Texto sobre botones primarios cian | **9,88:1** s/ `--brand-accent` (AAA) |
| `--status-confirmed` | `#34D399` | Estado **Confirmado** y ruta ecológica/óptima | **10,00:1** s/ canvas (AAA) |
| `--status-pending` | `#FBBF24` | Estado **Pendiente** y avisos de precaución | **11,51:1** s/ canvas · **10,69:1** c/ `#0F172A` (AAA) |
| `--status-inferred` | `#C4B5FD` | Estado **Inferido** (*ROADGUARD PREDICT* / IA) | **10,41:1** s/ canvas (AAA) |
| `--status-danger-text` | `#FF6B6B` / `#FF8585` | Texto de alerta Nivel 1 y exceso grave | **6,93:1** s/ canvas · **7,52:1** s/ surface-1 (AA/AAA) |
| `--status-danger-fill` | `#B91C1C` | Fondo de banner crítico Nivel 1 (con `#FFFFFF`) | **6,47:1** (`#FFFFFF` s/ `#B91C1C`, AA+/AAA grande) |

### 2.2 Modo Claro de Alto Contraste — «Día Solar»

Activación automática por sensor de luz ambiental / hora solar o manual, concebido para visibilidad legible bajo sol intenso sin reflejos lavados.

| Token CSS / Compose | Hexadecimal | Uso principal | Ratio WCAG verificado |
| :--- | :--- | :--- | :--- |
| `--bg-canvas` | `#F4F6F9` | Lienzo base y fondo de mapa diurno | — |
| `--bg-surface-1` | `#FFFFFF` | Tarjetas HUD con borde nítido `2dp` `#CBD5E1` | — |
| `--bg-surface-2` | `#E2E8F0` | Controles táctiles y cabeceras secundarias | — |
| `--text-primary` | `#0B111A` | Velocímetro y encabezados de maniobra | **17,49:1** s/ canvas · **18,93:1** s/ surface-1 (AAA) |
| `--text-secondary` | `#334155` | Textos descriptivos y distancias secundarias | **10,35:1** s/ surface-1 (AAA) |
| `--text-muted` | `#475569` | Etiquetas auxiliares y límite desconocido | **7,00:1** s/ canvas · **7,58:1** s/ surface-1 (AAA) |
| `--brand-accent` | `#0369A1` | Trazado de ruta y elementos activos | **5,93:1** s/ surface-1 (AA+) |
| `--status-confirmed` | `#047857` | Insignia **Confirmado** | **5,48:1** s/ surface-1 (AA+) |
| `--status-pending` | `#B45309` | Insignia **Pendiente** | **5,02:1** s/ surface-1 (AA) |
| `--status-inferred` | `#6D28D9` | Insignia **Inferido** | **7,10:1** s/ surface-1 (AAA) |
| `--status-danger-text` | `#B91C1C` | Alertas críticas Nivel 1 y excesos | **6,47:1** s/ surface-1 (AA+) |

### 2.3 Redundancia cromática y modo daltónico

Ningún dato crítico se comunica únicamente mediante el color. Cada estado combina **4 canales redundantes**:
1. **Color semántico** (ajustable en un modo daltónico de alto contraste azul-naranja-magenta basado en criterios Okabe-Ito).
2. **Geometría exclusiva** (octógono STOP, triángulo vértice superior peligro, triángulo invertido ceda el paso, círculo R-301, hexágono cámara de vigilancia).
3. **Pictograma interior SVG de alto grosor**.
4. **Etiqueta textual explícita** (`CONFIRMADO`, `PENDIENTE`, `INFERIDO`, `LÍMITE DESCONOCIDO`, `CÁMARA · NO RADAR`).

---

## 3. Tipografía y Legibilidad en Movimiento

### Familia tipográfica
- **Principal UI y conducción:** `Inter` / `Roboto` (Android nativo) / `SF Pro` (iOS nativo), elegidas por su elevada altura de x (*x-height*) y apertura de contraformas (`3`, `5`, `6`, `8`, `9` claramente diferenciables a distancia de 60–80 cm en salpicadero).
- **Opción de accesibilidad tipográfica:** Conmutador en Configuración para activar trazo reforzado y mayor espaciado entre caracteres (`letter-spacing: 0.02em`).
- **Cifras tabulares obligatorias (`font-variant-numeric: tabular-nums` / `fontFeatureSettings = "tnum"`):** Todas las lecturas dinámicas (velocímetro, velocidad media de tramo, distancia a maniobra, ETA y temporizadores) usan ancho fijo por dígito para evitar vibración horizontal durante la actualización por GPS.

### Escala tipográfica específica de ROADGUARD GPS

| Rol | Tamaño | Peso | Interlineado | Restricción de uso |
| :--- | :--- | :--- | :--- | :--- |
| **Velocímetro actual** | `52sp` | ExtraBold (800) | `1.0` | `tnum` obligatorio; visible siempre en HUD |
| **Cifra señal R-301** | `30sp` | ExtraBold (800) | `1.0` | Centrada en disco reglamentario blanco |
| **Distancia a maniobra / alerta** | `34sp` | Bold (700) | `1.05` | `tnum` obligatorio (`350 m`, `1,2 km`) |
| **Instrucción de maniobra** | `24sp` | SemiBold (600) | `1.15` | Máximo 2 líneas truncadas con elipsis inteligente |
| **Título de alerta Nivel 1–3** | `20sp` | Bold (700) | `1.15` | Texto breve sin subordinadas |
| **Cuerpo / Config / Comparador** | `16sp` | Regular/Medium | `1.4` | Pantallas de gestión en parado |
| **Etiqueta de confianza / HUD secundario** | `14sp` | SemiBold (600) | `1.2` | **Mínimo absoluto en modo conducción** |
| **Metadato legal / pie secundario** | `12sp` | Medium (500) | `1.3` | Permitido únicamente en pantallas en parado |

---

## 4. Ergonomía Táctil y Geometría de Interacción

El movimiento del vehículo y las vibraciones de la calzada reducen drásticamente la precisión motora del usuario. ROADGUARD GPS impone límites geométricos estrictos superiores al estándar móvil general:

- **Pantallas en parado (gestión, configuración, mapas offline):** área táctil mínima `48dp × 48dp` con separación mínima `8dp`.
- **Controles secundarios de mapa en conducción** (zoom, centrar brújula, cambiar vista 2D/3D): mínimo **`56dp × 56dp`** con separación mínima **`12dp`**.
- **Controles primarios de conducción activa** (Reportar peligro, Silenciar voz, Confirmar/Descartar alerta comunitaria, Recalcular, Finalizar ruta): mínimo **`64dp × 64dp`** (recomendado **`72dp × 64dp`**) con separación **`16dp`**, anclados en el tercio inferior cercano al conductor para minimizar el desplazamiento del brazo.
- **Diámetro mínimo de discos de señalización en HUD:** `68dp` para límite de velocidad activo `R-301` y `56dp` para iconos de alerta apilados.

---

## 5. Accesibilidad Integral (TalkBack / VoiceOver, WCAG y Feedback Multisensorial)

### 5.1 Lectores de pantalla (TalkBack y VoiceOver)
1. **Agrupación atómica en HUD:** El velocímetro y el límite de velocidad no emiten eventos por cada variación de `1 km/h`. Se agrupan en nodos semánticos accesibles que anuncian cambios únicamente bajo demanda del foco o en saltos relevantes (`accessibilityLiveRegion = polite` solo ante nueva alerta o nuevo tramo de velocidad).
2. **Etiquetado en lenguaje vial español natural:**
   - Ejemplo válido: *"Velocidad actual 84 kilómetros por hora. Límite máximo 90 kilómetros por hora, estado confirmado."*
   - Ejemplo límite desconocido: *"Límite de velocidad desconocido en este tramo. Prevalece la señalización física de la vía."*
   - Ejemplo cámara vs radar: *"Cámara de vigilancia de tráfico DGT a 300 metros. No es un radar de velocidad."*
3. **Orden de foco predecible:** Alerta activa -> Maniobra siguiente -> Velocidad y límite -> Barra rápida de acciones -> Mapa.

### 5.2 Feedback multisensorial coordinado

| Prioridad | Canal Visual | Canal Acústico (Castellano es-ES) | Canal Háptico (si el dispositivo está desbloqueado en soporte/wearable) |
| :--- | :--- | :--- | :--- |
| **Nivel 1 (Crítico)** | Banner rojo `#B91C1C`, borde blanco `2dp`, halo suave (sin destellos > 2 Hz para evitar fotosensibilidad) | Interrupción inmediata (*audio ducking* multimedia al 15%), doble tono agudo + locución breve (`"Atención, STOP a 120 metros"`) | Tres pulsos cortos contundentes (`120 ms - 60 ms - 120 ms`) |
| **Nivel 2 (Señalización)** | Tarjeta ámbar/azul de alto contraste con icono DGT SVG | Cola ordenada tras Nivel 1; tono único limpio + locución (`"En 300 metros, paso de peatones"`) | Pulso doble suave (`80 ms - 80 ms`) |
| **Nivel 3 (Radares y límites)** | Chip dedicado + disco R-301 + barra de aproximación / radar de tramo | Configurable: voz completa, solo pitido si `velocidad > límite + margen`, o silencioso | Pulso único breve (`70 ms`) si supera margen configurado |
| **Nivel 4 (Info / PREDICT)** | Indicador periférico discreto con etiqueta `Inferido` y desaparición automática | **Silenciado por defecto en marcha** (solo bajo consulta manual/voz) | Sin vibración |

---

## 6. Catálogo Visual e Iconografía Vial Española (DGT)

Todos los iconos se implementan como gráficos vectoriales puros (`SVG` en web, `ImageVector` en Compose, `PDF/SF Symbols` vectoriales en iOS) fieles a la geometría oficial del Reglamento General de Circulación.

### 6.1 Señales de prioridad, reglamentación y peligro

| Código DGT | Significado | Geometría y color oficial | Regla de uso en ROADGUARD GPS |
| :--- | :--- | :--- | :--- |
| **`R-2`** | **STOP (Detención obligatoria)** | Octógono rojo `#DC2626`, filete blanco exterior, letras `STOP` en blanco | Alerta Nivel 1 si la velocidad de aproximación no decrece acorde a la distancia; Nivel 2 estándar |
| **`R-1`** | **Ceda el paso** | Triángulo equilátero con vértice hacia abajo, fondo blanco, borde rojo grueso | Destacado en incorporaciones a glorietas, enlaces de autovía y cruces sin visibilidad |
| **`R-301`** | **Velocidad máxima permitida** | Disco circular blanco, aro rojo `#DC2626`, cifra negra centrada | Siempre acompañada de chip de confianza (`Confirmado`/`Pendiente`/`Inferido`) |
| **`R-301 (Desc.)`** | **Límite desconocido** | Disco circular con **borde discontinuo gris `#94A3B8`** y texto `--` | **Obligatorio** cuando no exista límite fiable; prohíbe alertas de exceso ficticio |
| **`P-3`** | **Semáforo** | Triángulo vértice superior, borde rojo, luces roja/ámbar/verde sobre fondo negro | Aviso anticipado en travesías y vías interurbanas rápidas |
| **`S-13` / `P-20`** | **Paso de peatones** | `S-13`: cuadrado azul DGT con triángulo blanco y peatón; `P-20`: triángulo peligro | Prioridad elevada en perfil `Urbano` y entornos escolares |
| **`P-13a/b`** | **Curva peligrosa** | Triángulo peligro con flecha curva a derecha o izquierda | Reforzada en perfil `Convencional` y `Nocturno` |
| **`P-18`** | **Obras** | Triángulo peligro con **fondo amarillo `#FACC15`** y operario | Indica carril estrechado o desvío provisional |
| **`P-24` / `P-33`** | **Animales / Visibilidad reducida** | Triángulos peligro oficiales (ciervo / vehículo en niebla) | Activación contextual por tramo rural o meteorología |
| **`R-120` (ZBE)** | **Zona de Bajas Emisiones** | Disco blanco borde rojo, turismo con emisiones + distintivo `0 / ECO / C / B` | Evaluación automática frente al vehículo activo antes de entrar en perímetro |

### 6.2 Diferenciación visual estricta: Radares vs. Cámaras de Tráfico

Uno de los principales problemas de usabilidad en aplicaciones de terceros es agrupar radares cinemómetros y cámaras de control bajo iconos ambiguos, provocando frenazos injustificados y peligrosos por alcance. **ROADGUARD GPS prohíbe esta ambigüedad**:

| Tipo de dispositivo | Geometría y color | Pictograma y elementos distintivos | Etiqueta obligatoria | Comportamiento de alerta |
| :--- | :--- | :--- | :--- | :--- |
| **Radar fijo de velocidad** | Cápsula / escudo rojo-ámbar con aro `R-301` adjunto | Objetivo de cinemómetro + ondas de medición + cifra límite (`120`) | `RADAR FIJO` | Aviso anticipado a distancia configurada + alerta sonora si supera margen |
| **Radar de tramo** | Doble pórtico unido por barra de progreso horizontal | Dos arcos inicio/fin + **velocidad media calculada en vivo** (`97 / 100 km/h`) + distancia restante | `RADAR DE TRAMO` | Barra persistente durante todo el tramo controlado; recalcula media continua |
| **Radar de semáforo (Foto-rojo)** | Escudo rojo intenso con semáforo lateral | Semáforo 3 luces (rojo resaltado) + cámara de cruce | `FOTO-ROJO` | Nivel 1/2 en aproximación a cruce urbano regulado |
| **Radar móvil (Comunidad)** | Marco discontinuo ámbar `#FBBF24` | Cinemómetro portátil + icono usuario/comunidad + edad del aviso (`hace 8 min`) | `POSIBLE RADAR · PENDIENTE` | Siempre etiquetado `Pendiente` (o `Confirmado` tras ≥3 votos); botón `Sigue ahí / Ya no está` |
| **Cámara de tráfico / Vigilancia DGT** | **Hexágono o cuadrado cian/gris `#0EA5E9` / `#64748B`** | **Domo CCTV sin ondas ni disco de velocidad** | **`CÁMARA DE TRÁFICO · NO MIDE VELOCIDAD`** | **Nivel 4 informativo discreto; nunca suena como radar cinemómetro** |

---

## 7. Jerarquía de Alertas en 4 Niveles de Prioridad

Cuando concurren múltiples eventos en un mismo punto (p. ej., maniobra de salida + radar fijo + cámara de tráfico + predicción), el motor de arbitraje de ROADGUARD GPS aplica esta jerarquía estricta y limita el HUD a un **máximo de 2 tarjetas simultáneas**:

| Nivel | Categoría | Ejemplos concretos | Comportamiento visual | Comportamiento de voz |
| :--- | :--- | :--- | :--- | :--- |
| **Nivel 1 — Crítico** | Navegación crítica y peligros inmediatos | Vehículo inmovilizado en calzada, obstáculo/accidente, STOP `R-2` sin reducción de velocidad, foto-rojo en aproximación, giro inminente `< 150 m`, exceso grave sostenido | Ocupa el banner prioritario superior, suspende tarjetas Nivel 3/4, máximo contraste | Interrumpe cualquier locución Nivel 2–4; tono de atención + orden directa y concisa |
| **Nivel 2 — Señalización relevante** | Señales de prioridad, vulnerables y maniobras | Paso de peatones `S-13`/`P-20`, semáforo `P-3`, glorieta y nº de salida, Ceda el paso `R-1`, reducción brusca de límite (`120 -> 80`), acceso ZBE restringido | Tarjeta principal o secundaria apilada con icono DGT y distancia dinámica | Cola estándar ordenada tras Nivel 1 (`"A 250 metros, glorieta, segunda salida"`) |
| **Nivel 3 — Radares y límites** | Control de velocidad y límites de vía | Radar fijo, inicio/progreso/fin de radar de tramo, cambio de límite `R-301`, entrada en tramo con `Límite desconocido` | Módulo velocímetro + chip dedicado con distancia y estado de confianza | Configurable: voz completa, solo tono de aviso si supera `límite + margen`, o solo visual |
| **Nivel 4 — Info secundaria** | Contexto pasivo y analítica | Cámara de tráfico DGT, *ROADGUARD PREDICT* (`"Retención habitual en enlace · Inferido"`), *ROAD AI* pasivo, área de servicio próxima | Micro-indicador periférico con autocierre a los `5 s` | **Mudo en conducción**; accesible solo bajo pregunta de voz o consulta en parado |

---

## 8. Reglas de Mínima Distracción (Art. 18 RGC) y Plataforma Coche

### 8.1 Cumplimiento técnico del art. 18 del Reglamento General de Circulación
El art. 18 RGC exige al conductor mantener su libertad de movimientos, el campo visual necesario y la atención permanente, prohibiendo manipular dispositivos manualmente o visualizar pantallas distractoras. ROADGUARD GPS traslada la norma al código:

1. **Detección automática de movimiento (`v > 5 km/h` sostenida 3 s):**
   - Bloqueo inmediato de teclados en pantalla, formularios extensos, ajustes granulares, gestión de mapas offline, historial y comparadores de ruta complejos.
   - Sustitución automática de pantallas de gestión por la vista HUD o pantalla de aviso de seguridad.
2. **Interacción permitida en marcha:**
   - Comandos de voz manos libres (`"Oye RoadGuard, reportar vehículo detenido"`).
   - Máximo **4 botones físicos/táctiles gigantes (`>= 64dp`)** de un solo toque sin confirmación anidada.
3. **Advertencia de pasajero responsable:** Si un usuario desbloquea edición alegando ser pasajero, se registra el aviso legal explícito de que el uso por el conductor en marcha constituye infracción grave.
4. **Cero contenido multimedia distractor:** Sin vídeos, sin noticias, sin animaciones continuas ajenas a la guía ni mensajes tipo red social.

### 8.2 Diseño para Android Auto y Apple CarPlay (limitaciones de plataforma)

Las plataformas vehiculares imponen plantillas cerradas que **impiden dibujar interfaces libres** fuera del lienzo del mapa:

#### Android Auto (`androidx.car.app` — Car App Library)
- **Plantillas admitidas:**
  - `NavigationTemplate`: mapa vectorial en `Surface` + `RoutingInfo` (máx. 1 maniobra actual + 1 siguiente) + `TravelEstimate` + `ActionStrip` (máximo **4 acciones**: Voz/Búsqueda, Reportar peligro 1-toque, Silenciar audio, Finalizar) + `MapActionStrip` (centrar, zoom +/-, vista).
  - `RoutePreviewNavigationTemplate`: hasta **3 rutas comparables** seleccionables por mando rotatorio o toque único.
  - `PlaceListNavigationTemplate`: búsqueda rápida por categorías esenciales (Gasolinera, Cargador EV, Área de servicio, Aparcamiento), limitada por *Task/Step Limit* (máx. 5 pasos en movimiento).
  - `Alert`: tarjeta temporal sobre el mapa para Nivel 1/2 (máx. 1 alerta activa con hasta 2 botones: `Confirmar` / `Descartar`).
- **Restricciones respetadas:** Configuración granular de distancias/márgenes, gestión de vehículos, privacidad, historial y descargas offline marcadas estrictamente como **`Parking-only`** o delegadas a la pantalla del móvil estacionado.

#### Apple CarPlay (`CarPlay.framework`)
- **Plantillas admitidas:**
  - `CPMapTemplate`: mapa + `CPNavigationSession` (`CPManeuver` con `symbolImage` vectorial y `junctionImage`, `CPTravelEstimates`).
  - `leadingNavigationBarButtons` / `trailingNavigationBarButtons`: máximo **2 botones por lado** (Silenciar, Reporte rápido, Búsqueda por voz Siri, Alternativas).
  - `CPNavigationAlert`: modal no bloqueante para confirmación comunitaria o peligro Nivel 1 con cierre automático por temporizador (`duration`).
  - `CPTrip` + `CPTripPreviewTextConfiguration`: selector de hasta 3 rutas con metadatos breves (tiempo, distancia, peaje/ZBE).
- **Restricciones respetadas:** Sin gestos libres complejos sobre mapa salvo modo `showPanningInterface` explícito; textos inferiores a 2 líneas; ninguna tabla larga ni ajuste detallado en marcha.

---

## 9. Personalización Completa y Perfiles de Conducción

### 9.1 Perfiles predefinidos y modo Personalizado

| Perfil | Escenario óptimo | Distancia base de avisos | Prioridad elevada | Ajustes visuales / acústicos |
| :--- | :--- | :--- | :--- | :--- |
| **Urbano** | Calles 20/30/50, travesías, ZBE | Corta (`150–300 m` / `Auto`) | Pasos peatones `S-13`, Foto-rojo, STOP, ZBE | Zoom cercano, foco en carriles y giros consecutivos |
| **Convencional** | Carreteras nacionales y secundarias (90) | Media (`500 m` / `Auto`) | Curvas `P-13`, STOP/Ceda, obras, travesías | Alertas tempranas de cambios `90 -> 50` |
| **Autovía** | Vías rápidas 100/120 | Media-Larga (`750–1000 m`) | Radares fijos/tramo, incorporaciones, retenciones | Zoom dinámico según velocidad |
| **Autopista** | Autopistas de peaje / gran recorrido | Larga (`1000–1500 m`) | Radares de tramo largos, áreas descanso, meteorología | Panel de peajes/VIA-T y autonomía |
| **Nocturno** | Conducción nocturna / poca visibilidad | Larga (`1000 m`) | Animales `P-24`, niebla `P-33`, curvas, vehículo detenido | Modo oscuro forzado, acentos atenuados `-20%`, voz prioritaria |
| **Personalizado** | Ajuste libre por el conductor | Granular por categoría | Definida por el usuario | Se activa automáticamente al modificar cualquier parámetro |

### 9.2 Parámetros configurables granulares

1. **Categorías independientes (Activar/Desactivar + Nivel de sonido + Distancia):**
   - Radar fijo, Radar de tramo, Radar de semáforo (Foto-rojo), Cámaras de tráfico DGT, STOP/Ceda el paso, Pasos de peatones, Semáforos, Peligros DGT/Obras, Reportes comunitarios y Predicciones *ROADGUARD PREDICT*.
2. **Distancias de aviso seleccionables por categoría:**
   - Valores fijos: `100 m`, `250 m`, `500 m`, `750 m`, `1000 m`, `1500 m`, `2000 m`.
   - Modo **`Auto` (dinámico por velocidad):** calcula la distancia en metros según velocidad actual en m/s con un tiempo de anticipación de `18 s`, acotado entre `150 m` y `2000 m`:  
     `d_aviso = clamp(150, 2000, velocidad_m_s * 18)`  
     *(Ej.: a 50 km/h ≈ 250 m; a 90 km/h ≈ 450 m; a 120 km/h ≈ 600 m).*
3. **Márgenes de aviso por exceso de velocidad:**
   - Opciones configurables: **`0 km/h`**, **`3 km/h`**, **`5 km/h`**, **`10 km/h`**, **`15 km/h`**.
   - **Regla de honestidad legal:** El margen retrasa o modula únicamente el aviso acústico/visual de tolerancia del conductor, pero el disco `R-301` muestra siempre el **límite legal exacto sin alterarlo** y advierte de que el margen de tolerancia de los cinemómetros oficiales corresponde exclusivamente a la normativa vigente (regla 3/5/7).
4. **Widgets HUD y unidades:**
   - Unidades: `km/h` y `m/km` (opción `mph/yd` para conducción en Reino Unido).
   - Widgets activables (máx. 2 secundarios simultáneos): Altitud/Pendiente, Velocidad media tramo, Reloj 24h, Indicador ZBE vehículo, Tarjeta *ROADGUARD PREDICT*.

---

## 10. Referencia Técnica de Implementación en Jetpack Compose

```kotlin
// Referencia de tokens y ergonomía táctil (Android / Jetpack Compose)
@Immutable
data class RoadGuardPalette(
    val canvas: Color,
    val surface1: Color,
    val surface2: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val brandAccent: Color,
    val confirmed: Color,
    val pending: Color,
    val inferred: Color,
    val dangerFill: Color,
    val dangerText: Color
)

val DarkAsphaltPalette = RoadGuardPalette(
    canvas = Color(0xFF0B0F14),
    surface1 = Color(0xFF131922),
    surface2 = Color(0xFF1B2330),
    textPrimary = Color(0xFFF4F7FB),
    textSecondary = Color(0xFFB4C2D6),
    brandAccent = Color(0xFF22D3EE),
    confirmed = Color(0xFF34D399),
    pending = Color(0xFFFBBF24),
    inferred = Color(0xFFC4B5FD),
    dangerFill = Color(0xFFB91C1C),
    dangerText = Color(0xFFFF6B6B)
)

// Botón primario de conducción: mínimo obligatorio >= 64.dp
@Composable
fun DrivingQuickActionButton(
    label: String,
    contentDescriptionEs: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .sizeIn(minWidth = 64.dp, minHeight = 64.dp)
            .semantics { contentDescription = contentDescriptionEs },
        shape = RoundedCornerShape(16.dp),
        color = RoadGuardTheme.palette.surface2,
        border = BorderStroke(1.5.dp, RoadGuardTheme.palette.brandAccent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            icon()
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = RoadGuardTheme.typography.hudLabel, // >= 14.sp
                color = RoadGuardTheme.palette.textPrimary,
                maxLines = 1
            )
        }
    }
}
```
