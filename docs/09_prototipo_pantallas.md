# 09 — Especificación de Pantallas, Flujos y Prototipo Funcional (18 Pantallas · Parte 17.2)

> **Fase de Diseño · Entregable 9 (Parte 28)**  
> **Base del sistema visual:** [08_diseno_ux_ui.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/08_diseno_ux_ui.md)  
> **Prototipo ejecutable asociado:** [index.html](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/prototype/index.html)

---

## 1. Arquitectura Global de Navegación (18 Pantallas)

La arquitectura divide todas las superficies en **dos zonas de seguridad** gobernadas por el detector de movimiento (`v > 5 km/h` durante 3 s):

- **Superficie Activa de Conducción:** Pantallas simplificadas con dianas táctiles `>= 64dp`, contraste máximo y entrada prioritaria por voz.
- **Superficie de Gestión en Parado:** Pantallas de planificación, análisis, descargas y ajustes granulares. Al iniciar la marcha, quedan protegidas automáticamente conforme al art. 18 del Reglamento General de Circulación (RGC).

```mermaid
flowchart LR
    P01["P-01 Inicio"] --> P03["P-03 Búsqueda"]
    P01 --> P02["P-02 Navegación HUD"]
    P01 --> P11["P-11 Favoritos"]
    P01 --> P13["P-13 Vehículos"]
    P01 --> P14["P-14 Configuración"]

    P03 --> P04["P-04 Rutas con comparador"]
    P11 --> P04
    P04 --> P02

    P02 --> P05["P-05 Radares"]
    P02 --> P06["P-06 Señalización"]
    P02 --> P07["P-07 Peligros"]
    P02 --> P08["P-08 Comunidad"]

    P14 --> P12["P-12 Mapas offline"]
    P14 --> P15["P-15 Privacidad"]
    P14 --> P16["P-16 Cuenta"]
    P14 --> P17["P-17 Suscripciones"]
    P14 --> P18["P-18 Ayuda"]

    P01 --> P09["P-09 Estadísticas"]
    P09 --> P10["P-10 Historial"]
```

---

## 2. Especificación Detallada de las 18 Pantallas (Parte 17.2)

### P-01 · Inicio
- **Propósito:** Centro de arranque rápido pre-viaje con resumen operativo inmediato del vehículo, estado de red/offline y perfil de vía activo.
- **Acceso en marcha:** Restringido a tarjetas de acceso rápido 1-toque (`>= 64dp`) hacia Casa, Trabajo o reanudar Navegación HUD; sin listados extensos.
- **Componentes UI:**
  - Cabecera de estado: vehículo activo + distintivo ambiental DGT (`0 / ECO / C / B`), estado de cobertura (`En línea` / `Modo Offline`) y selector rápido de perfil (`Urbano`, `Convencional`, `Autovía`, `Autopista`, `Nocturno`, `Personalizado`).
  - Barra de búsqueda unificada con botón de micrófono destacado (`>= 64dp`).
  - Tarjetas 1-toque: `Casa`, `Trabajo`, último destino y botón destacado `Modo Copiloto Libre` (HUD sin destino fijo para avisos de radares y señales en trayectos conocidos).
  - Tarjeta de transparencia legal fija: *"Las señales físicas y las indicaciones de los agentes prevalecen siempre"*.
- **Estados de confianza / especiales:** Si no hay mapas offline descargados para la provincia actual y no hay red, muestra banner preventivo antes de iniciar ruta.

### P-02 · Navegación (HUD Activo)
- **Propósito:** Superficie principal de conducción con mínima carga cognitiva y cumplimiento estricto de la regla del vistazo de 1,5 s.
- **Acceso en marcha:** Pantalla prioritaria permanente cuando `v > 5 km/h`.
- **Componentes UI:**
  - **Mapa vectorial interactivo:** Orientado en sentido de marcha (`heading-up`), carrilera resaltada, geometría clara de glorietas e iconos vectoriales DGT sin solapamientos.
  - **Tarjeta de maniobra próxima:** Flecha direccional de alto contraste, distancia `tabular-nums`, nombre de vía/salida DGT y guía visual de carriles.
  - **Módulo Velocidad y Límite `R-301`:** Velocímetro digital (`52sp`), disco reglamentario `R-301` (o disco gris discontinuo `--` cuando el límite sea desconocido) y pastilla de confianza (`Confirmado` / `Pendiente` / `Inferido` / `Límite desconocido`). Si está dentro de un radar de tramo, muestra barra de velocidad media en vivo.
  - **Pila jerárquica de alertas (máx. 2 simultáneas):** Priorizadas en 4 niveles (Peligros/STOP -> Señalización -> Radares/Límites -> Contexto). Diferenciación visual explícita entre cinemómetro y `Cámara de tráfico · No mide velocidad`.
  - **Barra inferior de conducción (`>= 64dp`):** `Reportar peligro`, `Silenciar voz`, `Confirmar / Ya no está` (contextual) y `Recalcular / Finalizar`.
- **Accesibilidad:** TalkBack agrupado; `liveRegion="polite"` exclusivo para cambios de límite, maniobras y alertas; subtítulos de voz disponibles para personas con discapacidad auditiva.

### P-03 · Búsqueda
- **Propósito:** Localización rápida de direcciones, códigos postales, kilómetros de carretera (`A-6 km 18`), cargadores EV, gasolineras, áreas de servicio o ZBE.
- **Acceso en marcha:** **Teclado virtual bloqueado (`v > 5 km/h`)**. Solo permite entrada por voz manos libres o selección rápida de 4 categorías esenciales (`Gasolinera`, `Cargador EV`, `Área descanso`, `Aparcamiento`).
- **Componentes UI:** Campo de búsqueda con foco automático en parado, botón micrófono gigante, filtros de categoría por vehículo (p. ej. conectores CCS2 para eléctrico o gálibo para autocaravana) y resultados con indicador `En línea` vs `Índice Offline`.
- **Estado vacío:** *"Sin coincidencias en el índice local. Conéctate a la red o descarga el mapa provincial de la zona."*

### P-04 · Rutas con Comparador
- **Propósito:** Permitir elegir ruta informada antes de iniciar la marcha mediante comparación objetiva de hasta 3 trazados.
- **Acceso en marcha:** Solo selección simplificada de 1 toque entre alternativas ya precalculadas (en Android Auto/CarPlay mediante `RoutePreviewNavigationTemplate`); creación o edición de puntos intermedios bloqueada en marcha.
- **Componentes UI:**
  - 3 tarjetas comparativas: **Más rápida**, **Más segura / estable** y **Ecológica / Sin peajes / Compatible ZBE**.
  - Tabla de métricas por ruta: tiempo estimado, distancia, coste estimado de peajes, número de radares confirmados, restricción ZBE según distintivo del vehículo activo, índice de confianza cartográfica (`% Confirmado`) y riesgo *ROADGUARD PREDICT* (`Inferido`).
  - Previsualización simultánea de los 3 trazados sobre el mapa.
- **Estados especiales:** Si la ZBE restringe el vehículo activo, la ruta conflictiva exhibe badge rojo `Restricción ZBE · Etiqueta incompatible` y prioriza la alternativa bordeando la zona.

### P-05 · Radares
- **Propósito:** Consulta y auditoría transparente de dispositivos de control en ruta o entorno cercano, evitando falsos frenazos por confusión con cámaras CCTV.
- **Acceso en marcha:** Vista de solo lectura filtrada únicamente al tramo próximo; interacción completa solo en parado.
- **Componentes UI:**
  - Filtros estrictos: `Todos`, `Radar fijo`, `Radar de tramo`, `Foto-rojo (semáforo)`, `Radar móvil (Pendiente)`, `Cámara de tráfico (No mide velocidad)`.
  - Cada tarjeta incluye icono diferenciado, carretera y punto kilométrico, límite asociado, estado de confianza (`Confirmado` / `Pendiente` / `Inferido`), última verificación y botón de prueba de alerta en parado.

### P-06 · Señalización (*Traffic Sign Intelligence* + *ROADGUARD PREDICT*)
- **Propósito:** Centralizar las señales críticas del corredor actual y las predicciones contextuales del motor *ROADGUARD PREDICT*, separando estrictamente hechos cartográficos de inferencias estadísticas.
- **Acceso en marcha:** En movimiento solo visible como mini-widget opcional o alertas Nivel 1–2 integradas en HUD; vista detallada solo en parado.
- **Componentes UI:**
  - **Bloque 1 — Traffic Sign Intelligence:** Secuencia cronológica/espacial de señales DGT mapeadas (`STOP R-2`, `Ceda el paso R-1`, `Paso de peatones S-13/P-20`, `Semáforo P-3`, `Curva P-13`, `R-301`, `Límite desconocido`), cada una con su fuente y estado de confianza.
  - **Bloque 2 — ROADGUARD PREDICT:** Tarjetas siempre rotuladas como **`Inferido · Modelo predictivo`** (p. ej. *"Incorporación con retención frecuente 08:00–09:30"* o *"Entorno escolar activo en horario lectivo"*), con porcentaje de probabilidad y botón `No es cierto / Descartar`.

### P-07 · Peligros
- **Propósito:** Gestión y visualización de riesgos dinámicos de seguridad vial procedentes de fuentes DGT (incluida baliza conectada V-16 cuando proceda), obras y comunidad.
- **Acceso en marcha:** Botón `Reportar peligro` (`>= 64dp`) con selector de 1 toque o voz (4 categorías máximas en marcha: `Vehículo detenido`, `Obstáculo / Accidente`, `Obras`, `Niebla / Pavimento`).
- **Componentes UI:** Lista georreferenciada con severidad (Nivel 1/2), icono triangular DGT (`P-18`, `P-33`, `P-24`, vehículo inmovilizado), caducidad estimada y sello de verificación (`Confirmado DGT` vs `Pendiente comunidad`).

### P-08 · Comunidad
- **Propósito:** Ecosistema colaborativo de validación de incidencias sin incentivos que promuevan la distracción ni la competición gamificada al volante.
- **Acceso en marcha:** Limitado estrictamente a responder tarjetas emergentes de confirmación (`Sigue ahí` / `Ya no está`, botones `>= 64dp`) o reporte por voz.
- **Componentes UI:**
  - Muro de reportes cercanos con barra de progreso de consenso (`1/3 confirmaciones -> Pendiente`; `≥3/3 o DGT -> Confirmado`).
  - Indicador de antigüedad (`hace 4 min`) y mecanismo anti-falsos positivos (penalización silenciosa de reportes reiteradamente desmentidos, sin tablas públicas de puntos ni rankings que inciten a reportar sin seguridad).

### P-09 · Estadísticas
- **Propósito:** Análisis post-viaje personal del conductor para mejorar eficiencia, seguridad y conocimiento de hábitos de conducción.
- **Acceso en marcha:** **Bloqueada completamente en movimiento (`v > 5 km/h`)** (art. 18 RGC).
- **Componentes UI:**
  - Aviso claro de almacenamiento local-first (y aviso `Datos simulados` en el prototipo).
  - Gráficos vectoriales de kilometraje por tipo de vía (Urbana / Convencional / Autovía-Autopista), porcentaje de cumplimiento de límites conocidos (excluyendo tramos con `Límite desconocido`), alertas preventivas atendidas y ahorro estimado por conducción constante.

### P-10 · Historial
- **Propósito:** Registro cronológico privado de trayectos realizados, incidencias atravesadas y tramos con anomalías de señalización.
- **Acceso en marcha:** **Bloqueada en movimiento (`v > 5 km/h`)**.
- **Componentes UI:** Lista por fecha con origen/destino aproximados, duración, distancia, perfil usado, incidencias encontradas, exportación estándar (`GPX` / `CSV`) y botones de borrado individual o purga total inmediata.
- **Estado vacío:** *"Tu historial está vacío. Si tienes activado el modo Efímero en Privacidad, los trayectos se borran automáticamente al finalizar."*

### P-11 · Favoritos
- **Propósito:** Acceso instantáneo a lugares frecuentes y rutas guardadas para reducir interacciones en marcha.
- **Acceso en marcha:** Solo selección por voz o máximo 3 botones grandes en Inicio; edición, reordenado y creación bloqueados en marcha.
- **Componentes UI:** Ranuras fijas `Casa` y `Trabajo`, lista de lugares guardados con etiqueta ZBE del destino, rutas habituales y sincronización local o cifrada opcional.

### P-12 · Mapas Offline
- **Propósito:** Garantizar navegación, avisos de radares fijos y señalización principal sin cobertura de telefonía móvil (túneles, carreteras de montaña, ahorro de datos).
- **Acceso en marcha:** **Bloqueada en movimiento (`v > 5 km/h`)** (las descargas activas pueden continuar en segundo plano sin UI de gestión).
- **Componentes UI:**
  - Selector por Comunidades Autónomas y Provincias de España (Madrid, Cataluña, Andalucía, Comunidad Valenciana, Castilla y León, Galicia, País Vasco, etc.) con tamaño exacto en MB/GB, fecha de versión cartográfica/DGT, verificación criptográfica `SHA-256` y aviso de caducidad si supera umbral de días sin actualización.
  - Conmutadores `Solo descargar con Wi-Fi` y `Simular Modo Offline` (en prototipo).
  - Barra de almacenamiento libre del dispositivo.

### P-13 · Vehículos
- **Propósito:** Adaptar velocidades máximas legales, restricciones ZBE y gálibo de ruta a las características reales de cada vehículo.
- **Acceso en marcha:** **Bloqueada en movimiento (`v > 5 km/h`)**; el vehículo se selecciona antes de iniciar la marcha o automáticamente por vinculación Bluetooth del coche.
- **Componentes UI:**
  - Tarjetas de vehículos: Tipo (`Turismo`, `Motocicleta`, `Furgoneta`, `Autocaravana`, `Camión > 3,5 t`), Etiqueta ambiental DGT (`0 Emisiones`, `ECO`, `C`, `B`, `Sin distintivo`), matrícula opcional solo local, dimensiones (altura/anchura/peso para evitar pasos restringidos) y vinculación Bluetooth de arranque automático.

### P-14 · Configuración (Centro de Personalización Granular y *ROAD AI*)
- **Propósito:** Configurar al detalle perfiles, alertas, márgenes, accesibilidad, proyección coche y asistente contextual *ROAD AI*.
- **Acceso en marcha:** **Bloqueada en movimiento (`v > 5 km/h`)**, con acceso rápido de solo 1 toque en HUD únicamente para `Silenciar voz` y `Tema Oscuro/Claro` automático.
- **Componentes UI:**
  - **Selector de Perfil Maestro:** `Urbano`, `Convencional`, `Autovía`, `Autopista`, `Nocturno`, `Personalizado`.
  - **Matriz granular por categoría:** Conmutador activo + selector de distancia (`Auto`, `100 m`, `250 m`, `500 m`, `750 m`, `1000 m`, `1500 m`, `2000 m`) para cada categoría (Radar fijo, Radar de tramo, Foto-rojo, Cámara de tráfico, STOP/Ceda, Paso de peatones, Semáforo, Peligros, Comunidad, PREDICT).
  - **Selector de margen de velocidad:** `0`, `3`, `5`, `10`, `15 km/h` con advertencia legal explícita.
  - **Tema, unidades y widgets HUD:** Modo oscuro/claro, paleta daltónica, unidades (`km/h` / `mph`), velocidad TTS y prueba de voz.
  - **Módulo conceptual *ROAD AI* (Visión en Dispositivo, Fase 5):** Configuración de la detección local de señales (`ES:R-301`, `ES:R-100`, `ES:P-18` obras temporales) con procesado **100 % en el dispositivo** (prohibida la subida de vídeo/matrículas), aviso de conflicto cartográfico (*«Posible límite temporal distinto al mapa. Prioriza la señalización de la vía»*) y protección automática por control térmico del SoC.

### P-15 · Privacidad
- **Propósito:** Otorgar soberanía total al conductor sobre su huella de localización y cumplir rigurosamente RGPD / LOPDGDD.
- **Acceso en marcha:** **Bloqueada en movimiento (`v > 5 km/h`)**.
- **Componentes UI:**
  - Interruptor **Modo Local Sin Cuenta** (navegación, favoritos y mapas offline operativos sin registro).
  - Interruptor **Historial Efímero** (borrado automático al cerrar ruta).
  - Interruptor **Telemetría agregada anónima (Opt-in desactivado por defecto)** con recorte aleatorio de los primeros y últimos 300 m del trayecto (*privacy fuzzing*).
  - Panel de permisos explicados (`Ubicación precisa solo en uso / en navegación`, `Micrófono solo bajo activación explícita`, `Bluetooth solo para perfil de vehículo`).
  - Acciones inmediatas: `Exportar mis datos` y `Borrar todo el almacenamiento local`.

### P-16 · Cuenta
- **Propósito:** Gestión opcional de identidad para usuarios que deseen sincronización cifrada de extremo a extremo (E2EE) entre móvil y otros dispositivos.
- **Acceso en marcha:** **Bloqueada en movimiento (`v > 5 km/h`)**.
- **Componentes UI:** Estado de sesión (`Anónimo local` o cuenta verificada), gestión de clave de cifrado para favoritos/vehículos, dispositivos vinculados (Android Auto / CarPlay) y cierre de sesión con retención o limpieza local. **Regla de oro:** nunca es obligatorio iniciar sesión para navegar o recibir alertas de seguridad.

### P-17 · Suscripciones
- **Propósito:** Presentar de forma honesta los niveles de servicio (`FREE`, `PREMIUM`, `PREMIUM_PLUS`) sin publicidad en conducción ni bloqueo de alertas críticas de seguridad.
- **Acceso en marcha:** **Bloqueada en movimiento (`v > 5 km/h`)**.
- **Componentes UI:**
  - Comparativa transparente **Gratis (`FREE`)** vs **Premium (`PREMIUM`)** vs **Premium Plus (`PREMIUM_PLUS`)**:
    - *Gratis (`FREE`):* Navegación turn-by-turn online, 100 % de alertas de seguridad vial, radares confirmados, señales DGT, compatibilidad básica ZBE, reportes comunitarios y **cero anuncios**.
    - *Premium (`PREMIUM`):* Mapas 100 % offline por provincia/CCAA, comparador avanzado de 3 rutas, multivehículo (hasta 3), avisos AEMET completos, *Road Stats* ampliado y resumen *ROADGUARD PREDICT*.
    - *Premium Plus (`PREMIUM_PLUS`):* Vehículos ilimitados/uso profesional con gálibo, *ROADGUARD PREDICT* completo en tiempo real y *ROAD AI* local en dispositivo (Fase 5).
  - Sin ventanas emergentes ni cuentas atrás manipuladoras; periodo de gracia ante fallo de renovación.

### P-18 · Ayuda
- **Propósito:** Educación vial aplicada a la app, leyenda oficial de iconografía y diagnóstico técnico de sensores.
- **Acceso en marcha:** **Bloqueada en movimiento (`v > 5 km/h`)**.
- **Componentes UI:**
  - Guía visual comparativa **Radar de velocidad vs. Cámara de tráfico DGT** y **Significado de Confirmado / Pendiente / Inferido / Límite desconocido**.
  - Resumen práctico del art. 18 RGC y uso correcto en soporte homologado.
  - Autodiagnóstico de GPS (precisión en metros, satélites), volumen TTS y permisos del sistema.

---

## 3. Flujos Clave End-to-End

### 3.1 Flujo Planificación -> Comparador -> Navegación HUD (Pre-viaje)

```mermaid
flowchart TD
    A["P-01 Inicio (Vehículo Etiqueta ECO)"] --> B["P-03 Búsqueda por voz o texto (Parado)"]
    B --> C{"Destino dentro de ZBE?"}
    C -- "Sí" --> D["Evaluar distintivo vehículo en P-13"]
    C -- "No" --> E["P-04 Comparador de 3 rutas"]
    D --> E
    E --> F["Seleccionar ruta: Rápida / Segura / Ecológica"]
    F --> G["P-02 Navegación HUD Activa"]
```

### 3.2 Flujo de Escalado de Alertas y Consenso Comunitario en Ruta

```mermaid
sequenceDiagram
    participant GPS as Motor GPS y Cartografía
    participant ARB as Árbitro 4 Niveles
    participant HUD as P-02 Navegación HUD
    participant TTS as Voz Castellano es-ES
    participant COM as P-08 Comunidad

    GPS->>ARB: Proximidad Radar Fijo (Confirmado, 500 m, límite 120)
    ARB->>HUD: Muestra chip Nivel 3 + R-301 (120)
    GPS->>ARB: Peligro vehículo detenido (Pendiente, 350 m)
    ARB->>HUD: Eleva a Banner Nivel 1 (sustituye cola secundaria)
    ARB->>TTS: Ducking multimedia + "Atención, posible vehículo detenido a 350 metros"
    HUD-->>COM: Usuario pulsa botón >=64dp "Sigue ahí" (1 toque)
    COM-->>ARB: Consenso alcanzado -> actualiza estado a Confirmado
```

### 3.3 Flujo de Bloqueo Automático Art. 18 RGC (`Parado <-> En movimiento`)

```mermaid
stateDiagram-v2
    [*] --> Estacionado : "Velocidad <= 5 km/h"
    Estacionado --> EnMarcha : "Velocidad > 5 km/h sostenida 3 s"
    EnMarcha --> Estacionado : "Velocidad <= 5 km/h sostenida 5 s"

    state Estacionado {
        [*] : "Acceso total a las 18 pantallas"
        [*] : "Teclado y personalización habilitados"
    }
    state EnMarcha {
        [*] : "Pantallas P-09..P-18 bloqueadas"
        [*] : "Teclado deshabilitado en P-03"
        [*] : "Solo HUD, voz y botones >= 64dp"
    }
```

---

## 4. Matriz de Estados Especiales Obligatorios

| Estado especial | Disparador técnico | Representación visual obligatoria | Comportamiento de voz y alertas |
| :--- | :--- | :--- | :--- |
| **Estado vacío** | Sin favoritos, historial limpio, sin reportes en `20 km` o sin vehículos | Ilustración lineal discreta + explicación clara en español + CTA único en parado (`Añadir vehículo`, `Descargar provincia`) | Sin locución |
| **Límite desconocido (`UNKNOWN`)** | Tramo sin etiqueta `maxspeed` fiable en cartografía ni señal verificada reciente | Disco `R-301` con **aro gris discontinuo** y cifra `--` + etiqueta `Límite desconocido` | **Prohibido emitir alertas de exceso ficticio**; aviso breve opcional al entrar en tramo sin dato: *"Límite de velocidad desconocido, atiende la señalización de la vía"* |
| **Modo Offline** | Pérdida de red móvil o activación manual de trabajo sin conexión | Chip discreto `Offline · Mapas locales` con fecha de última actualización DGT | Desactiva reportes comunitarios en vivo y tráfico dinámico; mantiene navegación turn-by-turn, radares fijos y señales locales |
| **Degradación GPS / Túnel** | Precisión GPS `> 35 m` o pérdida total de satélites en túnel | Trayectoria estimada marcada como `Inferido (Inercial)` y aviso de túnel | No dispara alertas de desvío brusco por rebote GPS; mantiene progreso estimado en radar de tramo si existe |

---

## 5. Reglas de Seguridad Durante la Conducción (Resumen Art. 18 RGC)

| Acción del usuario | En parado (`<= 5 km/h`) | En movimiento (`> 5 km/h`) | Implementación UI/UX |
| :--- | :--- | :--- | :--- |
| Escribir dirección con teclado | Permitido | **Bloqueado** | Oculta teclado; ofrece micrófono |
| Comparar 3 rutas detalladas | Permitido | **Restringido a 1 toque** | Solo cambio rápido si ya hay rutas calculadas |
| Reportar incidencia | Formulario completo | **Solo 1 toque (`>= 64dp`) o voz** | Máximo 4 iconos gigantes o dictado |
| Validar alerta (`Sigue ahí` / `Ya no está`) | Permitido | **Permitido (1 toque `>= 64dp`)** | Tarjeta temporal auto-descartable en 8 s |
| Silenciar voz / Alternar tema | Permitido | **Permitido (1 toque `>= 64dp`)** | Botón fijo en barra inferior HUD |
| Editar distancias, márgenes o vehículos | Permitido | **Bloqueado** | Banner legal art. 18 RGC + botón de retorno al HUD |
| Descargar mapas / Ver estadísticas / Privacidad | Permitido | **Bloqueado** | Redirección protegida a estado estacionado |

---

## 6. Trazabilidad con el Prototipo Web Interactivo (`prototype/`)

El prototipo interactivo desarrollado en HTML/CSS/JS puro ([index.html](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/prototype/index.html), [styles.css](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/prototype/styles.css), [app.js](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/prototype/app.js)) funciona 100% sin conexión y materializa directamente:

1. **Navegación interactiva entre las pantallas clave:** `Inicio`, `Navegación HUD` (con mapa vectorial dinámico en Canvas y señalización SVG DGT), `Comparador de Rutas`, `Radares`, `Traffic Sign Intelligence + ROADGUARD PREDICT`, `ROAD AI (conceptual)`, `Comunidad / Reportes`, `Estadísticas`, `Vehículos`, `Mapas Offline`, `Centro de Personalización Granular` y `Privacidad`, con referencias explícitas al resto de vistas de soporte (`Historial`, `Favoritos`, `Cuenta`, `Suscripciones`, `Ayuda`).
2. **Simulador de ruta paso a paso (10 hitos reales):** Permite reproducir, pausar, avanzar/retroceder, cambiar velocidad (`1x / 2x / 4x`) y ajustar velocidad manual para verificar en vivo alertas de `Paso de peatones S-13/P-20`, `Semáforo P-3`, `Foto-rojo`, `STOP R-2`, `Ceda el paso R-1 en glorieta`, `Cámara de tráfico DGT (no radar)`, `Límite desconocido (--)`, `ROADGUARD PREDICT (Inferido)`, `Radar fijo` con cálculo dinámico del margen (`0/3/5/10/15 km/h`), `Radar de tramo` con velocidad media y `Reporte comunitario (Pendiente -> Confirmado)`.
3. **Controles globales en vivo:** Alternancia instantánea entre **Modo Oscuro** y **Modo Claro de Alto Contraste**, cambio de **Perfil de vía**, simulación de **Modo Offline**, activación del **Bloqueo art. 18 RGC (> 5 km/h)** y **aviso permanente de simulación y prevalencia física**.
