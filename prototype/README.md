# ROADGUARD GPS — Prototipo Web Interactivo (100 % Offline)

> **AVISO EXPLÍCITO DE SIMULACIÓN:**  
> Todos los mapas, coordenadas, velocidades, señales, radares, reportes comunitarios y lecturas OBD-II mostrados en este prototipo son **datos ficticios de demostración (`SIMULACIÓN DE PROTOTIPO · Datos ficticios`)**.  
> **Las señales físicas de la vía y las indicaciones de los agentes de la autoridad prevalecen siempre sobre el navegador (art. 18 del Reglamento General de Circulación).**

---

## 1. Ejecución 100 % Offline (sin dependencias externas)

El prototipo está construido exclusivamente con **HTML5, CSS3, SVG vectorial inline, `<canvas>` y JavaScript vanilla** (`index.html`, `styles.css`, `app.js`), con **0 referencias a CDNs ni librerías externas**.

### Opción A — Apertura directa en navegador
Abre directamente el archivo [index.html](index.html) en cualquier navegador moderno (Chrome, Edge, Firefox o Safari).

### Opción B — Servidor HTTP local
```powershell
python -m http.server 8090 --directory prototype
```
Y abre `http://127.0.0.1:8090` en tu navegador.

---

## 2. Cobertura de las 18 Vistas y Flujos (Parte 17.2)

La especificación completa de diseño UX/UI e interacción reside en [../docs/08_diseno_ux_ui.md](../docs/08_diseno_ux_ui.md) y [../docs/09_prototipo_pantallas.md](../docs/09_prototipo_pantallas.md).

### 12 vistas principales en la barra de navegación
1. **Inicio (`home`):** Resumen de vehículo activo y etiqueta ZBE, perfil de conducción, cobertura offline, accesos rápidos 1-toque y arranque directo de la simulación HUD.
2. **Navegación HUD (`hud`):** Mapa vectorial interactivo en `<canvas>` (con zoom `+/-`, arrastre, recentrado `>= 56px` e inspector de hitos al hacer clic), tarjeta de maniobra y carriles, velocímetro digital `tabular-nums`, señal `R-301` o `--` (`Límite desconocido`), pila jerárquica de hasta 2 alertas simultáneas, barra de radar de tramo, widget *ROADGUARD PREDICT*, telemetría **OBD-II · Solo lectura (Modo Demo)**, subtítulo de voz accesible y botones gigantes de conducción (`>= 64px`: `Reportar peligro`, `Silenciar voz`, `Sigue ahí`, `Ya no está`).
3. **Comparador Rutas (`routes`):** Comparativa de 3 alternativas (*Ruta Más Rápida*, *Ruta Más Segura / Estable*, *Ruta Ecológica / Sin Peajes*) con tiempo, distancia, peajes, radares, confianza cartográfica, riesgo *PREDICT* y evaluación ZBE en vivo frente al vehículo seleccionado.
4. **Radares y Cámaras (`radars`):** Filtros y diferenciación visual estricta entre `Radar fijo`, `Radar de tramo`, `Foto-rojo (semáforo)`, `Radar móvil (Pendiente)` y **`Cámara de tráfico DGT (hexágono cian CCTV · NO mide velocidad)`**.
5. **Señalización + PREDICT (`signals`):** Catálogo de señales mapeadas (`STOP R-2`, `Ceda el paso R-1`, `Paso de peatones S-13/P-20`, `Semáforo P-3`, `Límite desconocido --`, `Obras P-18`) y capa separada *ROADGUARD PREDICT* etiquetada explícitamente como `Inferido`.
6. **ROAD AI (`roadai`):** Simulador conceptual de visión local en dispositivo (Fase 5 LiteRT, `0 bytes` de vídeo subido, detección simulada de `ES:P-18` + `ES:R-301 (60)` con regla de conflicto `RV-05` y pausa térmica SoC) más consultas manos libres diferenciando hechos confirmados de inferencias.
7. **Comunidad / Reportes (`community`):** Reportes de seguridad vial con votación de consenso `Sigue ahí` / `Ya no está` (`Pendiente` → `Confirmado` al alcanzar 3/3 confirmaciones), botón rápido de 1 toque y bloqueo de formulario manual en movimiento (`> 5 km/h`).
8. **Estadísticas (`stats`):** Resumen descriptivo simulado con gráfico vectorial SVG de distribución por tipo de vía (excluyendo tramos con límite desconocido de la penalización de cumplimiento).
9. **Vehículos y ZBE (`vehicles`):** Selector de vehículos (`Turismo Híbrido ECO`, `Motocicleta Urbana C`, `Furgoneta Reparto B`, `Turismo Clásico 1998 Sin distintivo`), alta local de nuevos vehículos y cálculo automático de acceso ZBE.
10. **Mapas Offline (`offline`):** Gestión de paquetes por Comunidades Autónomas con tamaño en MB, barra de almacenamiento, descarga animada simulada y nota de verificación `SHA-256`.
11. **Personalización (`settings`):** Centro granular con perfiles, márgenes de velocidad, distancias por categoría (`100..2000 m` y `Auto`) y opciones de accesibilidad.
12. **Privacidad (`privacy`):** Control local-first (`Modo local sin cuenta`, `Historial efímero`, `Telemetría anónima opt-in`, `Recorte de privacidad ±300 m`), vista previa de exportación JSON y restablecimiento del prototipo.

### Módulos complementarios integrados en modal (desde `Inicio` y `HUD`)
- **Ayuda y Leyenda DGT (`P-18`):** Diferenciación Radar vs. Cámara, estados de confianza y art. 18 RGC.
- **Historial simulado (`P-10`):** Trayectos de ejemplo locales.
- **Suscripciones transparentes (`P-17`):** Niveles `Gratis (FREE)`, `Premium (PREMIUM)` y `Premium Plus (PREMIUM_PLUS)` sin muros sobre seguridad vial ni publicidad.
- **Cuenta local (`P-16`):** Operación completa en modo anónimo local sin registro obligatorio.
- **Vista previa Android Auto / CarPlay:** Comparativa interactiva de limitaciones de plantilla (`NavigationTemplate` con `ActionStrip` máx. 4 acciones y `Parking-only` frente a `CPMapTemplate` / `CPNavigationAlert`).

---

## 3. Simulador de Ruta Paso a Paso (10 Hitos)

En la vista **Navegación HUD**, la barra inferior del simulador permite **Reproducir / Pausar**, saltar al hito **Anterior / Siguiente**, **Reiniciar**, cambiar la velocidad de reproducción (`1x / 2x / 4x`), ajustar manualmente la velocidad (`0–145 km/h`) o pulsar cualquier hito de la línea temporal (corredor simulado *Madrid Urbano → Glorieta → Enlace M-30 → Autovía A-6 / Túnel*):

1. **1. Inicio Urbano:** Vía urbana `30 km/h` (`Confirmado`) y aviso ZBE Distrito Centro.
2. **2. Peatones:** Señal `S-13 / P-20` en tramo escolar.
3. **3. Semáforo + Foto-rojo:** `P-3` + radar de semáforo (`Nivel 1`).
4. **4. STOP R-2:** Detención obligatoria en intersección (`Nivel 1`, octógono rojo).
5. **5. Glorieta Ceda:** Señal `R-1` en entrada a glorieta (2.ª salida).
6. **6. Cámara DGT:** Hexágono cian CCTV etiquetado **`Cámara de tráfico DGT · NO mide velocidad`** (`Nivel 4`).
7. **7. Límite `--`:** Ramal sin dato verificado; disco gris discontinuo `Límite desconocido` sin inventar velocidad.
8. **8. PREDICT:** Incorporación A-6 (`120 km/h`) + tarjeta `Inferido` de *ROADGUARD PREDICT*.
9. **9. Radar Fijo:** Radar fijo `120 km/h` con velocidad simulada a `126 km/h` para comprobar en directo la reacción del margen configurado (`0 / 3 / 5 / 10 / 15 km/h`).
10. **10. Tramo + Peligro:** Túnel A-6 con radar de tramo (`100 km/h`, barra de velocidad media `97 / 100 km/h`) y reporte comunitario `Pendiente` (*Posible vehículo detenido en arcén*) validable con `Sigue ahí` / `Ya no está`.

---

## 4. Controles de Personalización, Seguridad y Verificación

- **Modo Oscuro / Modo Claro de Alto Contraste** y **Paleta daltónica** accesibles en vivo.
- **6 perfiles de vía:** `Urbano`, `Convencional`, `Autovía`, `Autopista`, `Nocturno` (atenuación nocturna) y `Personalizado`.
- **Distancias por categoría:** `Auto` (calculada dinámicamente según velocidad: `clamp(150, 2000, v_m_s * 18)`), o fija en `100`, `250`, `500`, `750`, `1000`, `1500`, `2000 m`, más modo de audio (`Voz + Tono`, `Tono solo si supera límite`, `Solo visual`).
- **Márgenes de tolerancia:** `0`, `3`, `5`, `10`, `15 km/h` (el disco `R-301` muestra siempre el límite legal exacto).
- **Bloqueo preventivo Art. 18 RGC:** Al superar `5 km/h`, la barra superior indica `En marcha · Bloqueo Art. 18 activo` y bloquea formularios y ajustes granulares (incluyendo un botón rápido `Detener vehículo (0 km/h)` para pruebas).
- **Idioma demostrativo y locución:** Selector rápido (`es-ES`, `en`, `ca`, `eu`, `gl`) con etiqueta demostrativa y conmutador opcional para locución real mediante Web Speech API (`es-ES`).

### Comprobación técnica del prototipo
```powershell
node --check prototype/app.js
node --test tests/test_prototype_and_contracts.mjs
```
