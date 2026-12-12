# 14. Análisis Jurídico, Cumplimiento Normativo Vial y Propiedad Intelectual (España y UE) — ROADGUARD GPS

**Versión:** 1.0  
**Estado:** Fase de Diseño (Entregable 14)  
**Ámbito geográfico:** España (marco principal) y Unión Europea / EEE / Suiza (cumplimiento transfronterizo).  
**Aviso institucional:** Este documento constituye un análisis de ingeniería legal y cumplimiento de producto para diseño técnico; antes de la publicación comercial en tiendas de aplicaciones deberá ser refrendado formalmente por asesoría jurídica colegiada especializada en derecho de tráfico, consumo y propiedad intelectual.

---

## 1. Clasificación Jurídica del Sistema bajo la Ley de Tráfico (Art. 13.6 LTSV)

En España, la licitud de las herramientas de aviso de cinemómetros se rige por el **artículo 13.6 del Texto Refundido de la Ley sobre Tráfico, Circulación de Vehículos a Motor y Seguridad Vial** (Real Decreto Legislativo 6/2015, y su régimen sancionador en los arts. 77 y 80).

### 1.1. Cuadro Comparativo Estricto: Avisadores vs. Detectores vs. Inhibidores

| Categoría | Naturaleza técnica | Situación legal en España | Base normativa y sanción | Encaje de ROADGUARD GPS |
| :--- | :--- | :--- | :--- | :--- |
| **Avisador GPS** | Software o dispositivo que consulta una **base de datos pública/autorizada** de coordenadas geográficas (p. ej. DGT NAP, OpenStreetMap) comparándola con la posición GNSS del usuario. **No** interactúa ni capta señales del cinemómetro. | **100 % LEGAL** | Art. 13.6 LTSV (*in fine*): *«Quedan excluidos de esta prohibición los mecanismos de aviso que informan de la posición de los sistemas de vigilancia del tráfico»*. Sin sanción. | **ÚNICA categoría permitida y diseñada para ROADGUARD GPS.** |
| **Detector de radar** | Hardware o mecanismo pasivo/activo que **capta emisiones de radiofrecuencia (bandas K, Ka, Multaradar) o láser** emitidas por los radares de la autoridad para detectar su presencia en tiempo real. | **PROHIBIDO** (basta con llevarlo en el vehículo, incluso apagado). | Art. 13.6 y art. 76 LTSV (infracción grave): **200 € de multa y pérdida de 3 puntos** del permiso de conducción. | **Estrictamente prohibido.** ROADGUARD no incorpora, empareja ni decodifica hardware receptor RF/láser ni analiza espectros inalámbricos para detectar radares. |
| **Inhibidor de radar** | Dispositivo que **emite señales o interfiere activa o pasivamente** para anular, cegar o falsear la medición del cinemómetro o los sistemas de vigilancia del tráfico. | **TERMINANTEMENTE PROHIBIDO** | Art. 13.6 y art. 77.h) / art. 80 LTSV (infracción muy grave): **6.000 € de multa y pérdida de 6 puntos** para el conductor/titular (sin reducción aplicable en su modalidad específica); hasta **30.000 € de multa** (y posible suspensión de actividad) para el **taller o profesional instalador**. | **Incompatible por arquitectura y política de producto.** Prohibido cualquier mecanismo de interferencia, ocultación o evasión activa. |

### 1.2. Requisitos Técnicos de Blindaje Normativo

Para que ROADGUARD GPS mantenga de forma inequívoca su calificación jurídica como **mero avisador GPS legal** en España, se imponen los siguientes invariantes de arquitectura:

1. **Cero capacidades de detección electromagnética/óptica de radares:** ROAD AI (visión artificial local) está restringida exclusivamente al reconocimiento de **señalización vertical estándar de tráfico, límites de velocidad y peligros objetivos en calzada** (vehículos detenidos, obstáculos, condiciones meteorológicas). Queda prohibido entrenar o habilitar ROAD AI para identificar coches camuflados, trípodes policiales o pistolas láser.
2. **Fuentes verificables y trazables:** Los radares fijos, de tramo y puntos de control oficial proceden de fuentes públicas/autorizadas (DGT NAP, catálogos oficiales de administraciones con competencias de tráfico transferidas como SCT en Cataluña y Trafikoa en País Vasco, y atributos públicos OSM debidamente auditados).
3. **Neutralidad de finalidad:** El lenguaje de UX, marketing y notificaciones se orienta a la **seguridad vial, prevención de excesos involuntarios y cumplimiento de límites** (*«Zona de vigilancia de velocidad: límite 120 km/h»*), nunca a «evitar multas» o «eludir controles».

---

## 2. Riesgos Regulatorios de Avisos Comunitarios y Cumplimiento Transfronterizo (UE / Suiza)

### 2.1. Controles Policiales de Alcohol, Drogas y Seguridad Ciudadana en España

Alertar mediante plataformas comunitarias sobre la ubicación exacta de controles preventivos de alcoholemia, drogas o dispositivos policiales dinámicos entraña **riesgos jurídicos, reputacionales y de seguridad vial graves** en España:

1. **Posición de la DGT y Fuerzas de Seguridad:** La DGT y la Agrupación de Tráfico de la Guardia Civil consideran que la difusión masiva de controles de alcohol/drogas facilita que conductores bajo los efectos del alcohol o sustancias eludan la acción preventiva, incrementando la siniestralidad grave. Para neutralizarlo, la autoridad despliega *controles exprés* de corta duración.
2. **Sanciones bajo la Ley Orgánica 4/2015 (Protección de la Seguridad Ciudadana):** Ante la falta de un tipo específico universal en la LTSV para avisos digitales entre particulares, las autoridades aplican el **artículo 36.23 de la LO 4/2015**, que sanciona como infracción grave (**601 € a 30.000 €**) el uso o difusión no autorizada de imágenes o datos personales o profesionales de autoridades o miembros de las Fuerzas y Cuerpos de Seguridad que pueda poner en peligro la seguridad personal o familiar de los agentes, de las instalaciones protegidas o **el éxito de una operación** (incluyendo fotografías de vehículos oficiales, matrículas o ubicación de dispositivos policiales).
3. **Tendencia legislativa en España:** Existen iniciativas y borradores impulsados por el Ministerio del Interior y la DGT para tipificar expresamente en la normativa de tráfico o seguridad vial el suministro sistemático de información orientada a obstaculizar o eludir controles policiales de alcohol, drogas y vigilancia, con especial foco sancionador en redes organizadas o plataformas con ánimo de lucro.
4. **Riesgo de distracción al reportar (art. 18.2 RGC):** Si un conductor manipula el móvil para enviar una alerta comunitaria en marcha, incurre además en infracción grave (**200 € y 6 puntos** si sujeta el terminal).

**Decisión obligatoria de diseño y revisión normativa sobre `RF-045` / `RF-028` en ROADGUARD GPS (España):**
- **Restricción legal sobre `RF-045` (`control policial`) y controles de alcohol/drogas:** Aunque el requisito funcional `RF-045` / `RF-028` contempla genéricamente reportes rápidos de `control policial` o `radar móvil`, desde Cumplimiento Normativo se determina **prohibir explícitamente cualquier categoría o etiqueta comunitaria destinada a reportar controles preventivos de alcoholemia, controles de drogas o dispositivos policiales dinámicos**, dada la exposición sancionadora bajo la LO 4/2015 (art. 36.23) y las reformas legales españolas en curso. Los reportes de `radar móvil` comunitario deben mantenerse exclusivamente como avisos genéricos de vigilancia de velocidad en jurisdicciones donde sea lícito (`ES`) y desactivarse/transformarse automáticamente en el resto (`FR`, `DE`, `CH`).
- **Taxonomía comunitaria priorizada hacia peligros objetivos de seguridad vial:** *Accidente*, *Vehículo detenido en arcén/calzada*, *Obstáculo en vía*, *Obras / estrechamiento*, *Meteorología adversa / baja visibilidad* y *Firme deslizante / bache grave*.
- **Moderación y bloqueo de contenido sensible:** Si se habilitan descripciones o reportes con texto libre en algún flujo futuro, se aplicarán filtros léxicos y moderación que rechacen menciones a controles de alcoholemia/drogas, matrículas o agentes, y **no se permitirá adjuntar fotografías ni vídeos** desde la interfaz en conducción.

### 2.2. Precedentes Europeos y Motor de Cumplimiento Jurisdiccional (*Geo-Compliance Engine*)

La normativa europea dista de ser homogénea; un usuario español que cruce la frontera con ROADGUARD activo puede enfrentarse a multas cuantiosas o incluso a la incautación del teléfono si la aplicación no adapta su comportamiento automáticamente.

| Jurisdicción | Marco legal exacto | Régimen sobre avisadores GPS de radares | Sanciones documentadas | Comportamiento obligatorio de ROADGUARD GPS |
| :--- | :--- | :--- | :--- | :--- |
| **España** | Art. 13.6 LTSV (RDL 6/2015) y LO 4/2015 art. 36.23. | **Legal** el aviso GPS de posición de radares basado en BD públicas; alto riesgo en controles de alcohol/drogas. | N/A para avisadores legales. (601–30.000 € bajo LO 4/2015 por difusión peligrosa de operativos policiales). | **Modo Avisador Completo + Seguridad Vial:** radares fijos/tramo oficiales + alertas comunitarias exclusivamente de peligros viales (sin controles policiales). |
| **Francia** | *Décret n° 2012-3* (3/01/2012) y *Code de la route* (art. R413-15). | **Prohibido señalar la ubicación exacta de radares.** Solo se permiten alertas genéricas de **«Zones de danger»** (tramos amplios donde puede existir un peligro o control). | Hasta **1.500 €**, **6 puntos** e incautación del dispositivo. | **Modo *Zones de danger*:** al cruzar polígono fronterizo `FR`, el motor reemplaza pines exactos de radar por tramos amplios de zona de peligro (p. ej. 300 m urbano, 2 km secundaria, 4 km autopista) sin icono puntual de cámara. |
| **Alemania** | *Straßenverkehrs-Ordnung* (**StVO § 23 Abs. 1c**). | **Prohibido operar o llevar listo para usar** durante la conducción cualquier dispositivo o app que indique o interfiera con medidas de vigilancia del tráfico (también prohibido que el pasajero lo use en beneficio del conductor). | **75 € y 1 punto** en registro de Flensburg; orden policial de desactivación. | **Modo Desactivación Automática `DE`:** al entrar en Alemania, desactiva y oculta inmediatamente las alertas de radares/controles en tiempo real, manteniendo únicamente navegación, límites legales de velocidad y peligros físicos (accidentes/obras). Notifica por voz/banner seguro antes de cruzar la frontera. |
| **Suiza** | Ley Federal de Circulación (*SVG* / LCR Art. 57b y Art. 98a, paquete *Via Sicura*). | **Tolerancia cero:** prohibido importar, llevar en el vehículo, anunciar o usar apps/dispositivos de aviso de radares en tiempo real, incluso en segundo plano o roaming. | Multas elevadas (días-multa / miles de CHF) y **confiscación y destrucción obligatoria del smartphone/dispositivo**. | **Bloqueo Estricto `CH` + Purga Local:** al aproximarse (< 5 km) a frontera suiza emite aviso preventivo para que el usuario cierre o confirme desactivación; al entrar en `CH`, el módulo de radares queda **purgado/deshabilitado** de la base activa en dispositivo (no solo oculto en UI), conservando exclusivamente mapa base y límites generales sin capa de cinemómetros. |

```mermaid
flowchart LR
    GPS["Posicion GNSS + Poligonos Fronterizos Offline (ISO 3166-1)"] --> EVAL{"Pais detectado?"}
    EVAL -->|"ES (Espana)"| ES["Avisador legal DGT/OSM + Peligros viales (SIN controles policiales)"]
    EVAL -->|"FR (Francia)"| FR["Modo Zones de Danger (sin pin exacto de radar)"]
    EVAL -->|"DE (Alemania)"| DE["Desactivar alertas de radar en tiempo real; solo limites + peligros"]
    EVAL -->|"CH (Suiza)"| CH["Bloqueo estricto y purga de capa radares + aviso previo en frontera"]
```

---

## 3. Seguridad en la Interacción y Ergonomía Legal (Art. 18 RGC)

El **artículo 18 del Reglamento General de Circulación (RD 1428/2003)** impone deberes estrictos al conductor:

- **Art. 18.1 RGC:** Obligación de mantener la libertad de movimientos, el campo necesario de visión y la **atención permanente a la conducción**. Excluye de la prohibición general de pantallas a los **dispositivos GPS (navegadores)**, pero prohíbe su manipulación manual en marcha.
- **Art. 18.2 RGC:** Prohibición tajante de utilizar cascos o auriculares conectados a receptores/reproductores de sonido (salvo dispositivos inalámbricos certificados integrados en el casco de motoristas para comunicación o navegación) y prohibición de utilizar telefonía móvil o sistemas de comunicación sujetándolos con la mano.
- **Sanciones vigentes en España:**
  - Sujetar el móvil con la mano mientras se conduce (incluso detenido en un semáforo o con la pantalla apagada): **200 € y 6 puntos**.
  - Manipular la pantalla del navegador/móvil fijado en soporte durante la marcha o usar auriculares: **200 € y 3 puntos**.

### Controles Obligatorios de Producto en ROADGUARD GPS

1. **Bloqueo en movimiento (*Zero-Typing & Lockout* `> 10 km/h`):** Cuando la velocidad GNSS supera `10 km/h` (con histéresis de parada segura ≥ 5 s a `0 km/h`), se deshabilitan teclados virtuales, ajustes avanzados, búsqueda textual libre, edición de favoritos y visualización de documentos o logs.
2. **Interacción mínima y voz prioritaria:** Confirmación de alertas comunitarias limitada a voz manos libres o **un único botón de gran tamaño** (≥ 56 dp en móvil / plantilla nativa Android Auto o CarPlay), o bien modo «Pasajero/Copiloto» expresamente declarado solo cuando no conduce el usuario.
3. **Compatibilidad vehicular certificada:** Proyección nativa mediante **Android Auto (`CarAppService` / `NavigationTemplate`)** y **Apple CarPlay (`CPMapTemplate`)**, respetando sus límites estrictos de profundidad de menús y elementos interactivos en pantalla.
4. **Guía de colocación segura y audio vehículo:** En el *onboarding* inicial se advierte expresamente que el terminal debe ir fijado en **soporte homologado** fuera del cono de visión principal y de zonas de despliegue de airbags, priorizando salida de audio por los **altavoces del vehículo (Bluetooth/cable)** y nunca con auriculares.

---

## 4. Responsabilidad Civil, Naturaleza Informativa y Exenciones (*Disclaimers*)

### 4.1. Prevalencia de la Señalización Física

Conforme al orden de prioridad entre señales establecido en el **artículo 133 del RGC** (agentes de circulación > señalización circunstancial y balizamiento > semáforos > señales verticales > marcas viales), **la señalización física existente en la vía y las indicaciones de los agentes prevalecen en todo momento** sobre cualquier información, límite de velocidad o predicción mostrada por ROADGUARD GPS.

### 4.2. Alcance de ROADGUARD PREDICT y ROAD AI

- **Sistemas informativos, no ADAS ni conducción autónoma:** Ni **ROADGUARD PREDICT** (estimación contextual/predictiva de riesgo vial o eficiencia) ni **ROAD AI** (asistente visual experimental por cámara en dispositivo) están homologados como sistemas avanzados de asistencia a la conducción bajo el Reglamento (UE) 2019/2144 (GSR) ni los reglamentos UNECE de intervención vehicular. **Nunca intervienen sobre dirección, frenado ni acelerador.**
- **Limitaciones físicas inherentes a la visión artificial:** ROAD AI puede fallar, retrasarse o no detectar señales por lluvia intensa, niebla, nocturnidad, contraluz solar, suciedad en el parabrisas, ángulo de montaje u oclusión por vehículos pesados. Por tanto, su salida es meramente complementaria y nunca exime al conductor de observar la vía.
- **Transparencia en estimaciones de consumo/eficiencia y límites desconocidos:**
  - Toda métrica predictiva de consumo energético, emisiones o ahorro en ROADGUARD PREDICT se presenta como **estimación estadística orientativa** dependiente de variables no observables por el móvil (estado mecánico, presión de neumáticos, carga, viento, estilo real de conducción).
  - Cuando no exista dato fiable de límite máximo en la vía ni regla general inequívoca aplicable, la interfaz debe mostrar explícitamente **`Límite desconocido / --`** y jamás inventar un valor numérico que induzca al usuario a creer que circula dentro del límite legal.

### 4.3. Marco de Responsabilidad Civil y Cláusulas Contractuales

Bajo el **artículo 1902 del Código Civil** y el **Texto Refundido de la Ley General para la Defensa de los Consumidores y Usuarios (TRLGDCU, RDL 1/2007)**, las exenciones de responsabilidad deben redactarse con equilibrio legal para evitar cláusulas abusivas nulas de pleno derecho:

- **Qué SÍ excluye el contrato (Términos de Uso):** Responsabilidad por multas de tráfico, pérdida de puntos o siniestros derivados del incumplimiento por el usuario de las normas de circulación, del exceso de velocidad, de la falta de atención a la señalización física o de la manipulación indebida del dispositivo al volante; asimismo, inexactitudes transitorias en datos abiertos de terceros (DGT NAP, OSM) o fallos puntuales de cobertura GNSS/red.
- **Qué NO puede excluirse abusivamente:** No se excluye la responsabilidad legal irrenunciable por dolo, culpa grave o daños personales cuando legalmente proceda conforme al TRLGDCU, garantizando que el producto no induce a conductas ilícitas ni genera alertas falsas deliberadas.

---

## 5. Propiedad Intelectual, Licencias de Datos Abiertos y Prohibición de Copia

### 5.1. Cumplimiento OpenStreetMap (**ODbL 1.0**)

El uso de cartografía y atributos viales de OpenStreetMap se rige por la **Open Database License (ODbL 1.0)** de la OpenStreetMap Foundation (OSMF):

1. **Separación entre *Produced Work* y *Derivative Database* (Secciones 4.3 y 4.4 ODbL):**
   - El renderizado visual de mapas en pantalla, los mosaicos vectoriales generados para visualización y los resultados de cálculo de rutas constituyen generalmente un **Produced Work**, lo cual **no** obliga a liberar como código abierto el software propietario de ROADGUARD GPS.
   - Sin embargo, si se modifica la base de datos OSM o se fusionan inextricablemente atributos propietarios con geometrías OSM formando una **Derivative Database** que se distribuya públicamente, esa base derivada queda sujeta a cláusula *Share-Alike* (ODbL).
   - **Regla de arquitectura ROADGUARD:** Mantener las capas propias/oficiales (DGT NAP, capas comunitarias desvinculadas, grafos internos de ROADGUARD PREDICT) en **almacenes lógicos separados (*Collective Database*)** vinculados únicamente por referencia espacial/identificador de consulta en tiempo de ejecución, evitando contaminar las capas propietarias con *Share-Alike* mientras se mantienen intactas y disponibles las derivaciones puramente cartográficas de OSM si existieran.
2. **Atribución obligatoria visible:** En toda pantalla con mapa (móvil, Android Auto/CarPlay en créditos si la plantilla restringe el overlay) y en la sección *Acerca de / Licencias legales* debe figurar de forma clara:
   > **`© OpenStreetMap contributors`** — Datos cartográficos disponibles bajo licencia **ODbL 1.0** (`https://www.openstreetmap.org/copyright`).

### 5.2. Reutilización del Punto de Acceso Nacional (**DGT NAP**), **SCT**, **DT-GV** y **AEMET** (`RF-072` / `RF-073`)

La ingesta de radares fijos, tramos **INVIVE**, paneles variables, obras e incidencias **SRTI** desde `nap.dgt.es` (DATEX II v3.7) y los feeds autonómicos y meteorológicos asociados se ampara en la **Directiva 2010/40/UE (STI)**, el **Reglamento Delegado (UE) 2022/670** sobre servicios de información de tráfico en tiempo real y la **Ley 37/2007 sobre reutilización de la información del sector público (RISP)**:

1. **Mención obligatoria del origen y licencias (`RF-073`):** Indicar en créditos legales y etiquetas de capa (`RF-030`) cada organismo de procedencia según sus condiciones de reutilización:
   - **DGT (NAP):** *«Fuente de datos de incidencias y puntos de vigilancia oficial: Dirección General de Tráfico (Punto de Acceso Nacional - NAP)»*, con marca temporal de última actualización.
   - **SCT (Servei Català de Trànsit)** y **DT-GV (Dirección de Tráfico del Gobierno Vasco / Trafikoa — CC BY):** atribución expresa conforme a sus respectivas licencias abiertas autonómicas.
   - **AEMET OpenData (avisos CAP v1.2):** mención obligatoria a la Agencia Estatal de Meteorología como autora de la información meteorológica.
2. **Prohibición de endosar oficialidad:** Queda estrictamente prohibido utilizar logotipos oficiales de la DGT, SCT, Gobierno Vasco o AEMET o redacciones que sugieran que ROADGUARD GPS es una «aplicación oficial», está certificada o patrocinada por dichas administraciones públicas.
3. **No desnaturalización:** Los datos oficiales reutilizados deben conservar su sentido original sin alterar las velocidades límite oficiales ni presentar reportes comunitarios o salidas `INFERRED` de ROADGUARD PREDICT / ROAD AI bajo etiqueta oficial DGT/SCT/DT-GV (`RV-03` y `RV-04`).

### 5.3. Prohibición Absoluta de Copia o Ingeniería Inversa de Terceros

Para proteger la compañía frente a demandas por infracción de propiedad intelectual y competencia desleal (**Ley de Propiedad Intelectual RDL 1/1996**, **Directiva 96/9/CE sobre protección jurídica de bases de datos —derecho *sui generis*—**, **Ley 3/1991 de Competencia Desleal** y **Ley 1/2019 de Secretos Empresariales**):

1. **Prohibición total de extracción de bases de datos privadas:** Prohibido realizar *scraping*, consultas automatizadas no autorizadas, captura de tráfico API o extracción de puntos de interés/radares de **Radarbot, Waze, TomTom, Coyote, Sygic, Google Maps** o cualquier competidor comercial.
2. **Prohibición de copia de código, modelos o *Trade Dress*:** Prohibido descompilar SDKs o APKs/IPAs de terceros, reutilizar pesos de modelos no licenciados comercialmente, ni imitar iconografía, paletas distintivas o disposición visual protegida de competidores.
3. **Control en ingeniería (*Data Provenance Ledger*):** Toda nueva fuente de datos geoespaciales incorporada al repositorio o pipeline ETL requiere registro previo de origen, URL de licencia compatible (ODbL, CC-BY 4.0, RISP, licencia comercial firmada) y aprobación de Cumplimiento antes de pasar a producción.

---

## 6. Matriz Resumen de Riesgos Legales y Mitigación Técnica

| ID Riesgo | Descripción del riesgo | Impacto | Probabilidad sin control | Control técnico / normativo obligatorio en ROADGUARD GPS | Riesgo residual |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **LEG-01** | Uso de alertas exactas de radar en Suiza o Alemania o pin exacto en Francia. | Crítico (incautación teléfono / multas hasta 1.500 € o miles de CHF). | Alta (viajes transfronterizos). | Motor Geo-Compliance offline por polígonos ISO-3166-1 (`FR` Zones de danger, `DE` apagado radar, `CH` bloqueo + purga local). | Bajo |
| **LEG-02** | Reportes comunitarios de controles policiales de alcohol/drogas o fotos de agentes (LO 4/2015). | Alto (sanciones 601–30.000 € y riesgo reputacional/regulatorio). | Media-Alta si se dejara categoría libre. | Eliminación de categoría «control policial/alcohol/drogas»; solo peligros viales objetivos; sin subida de fotos en conducción. | Muy bajo |
| **LEG-03** | Distracción o manipulación táctil del usuario al conducir (art. 18 RGC). | Alto (siniestro vial; multas 200 € y 3–6 puntos). | Alta sin bloqueo de UI. | Bloqueo estricto de escritura/menús a `> 10 km/h`, control por voz, soporte Android Auto/CarPlay, aviso de soporte homologado. | Bajo |
| **LEG-04** | Confianza ciega en ROAD AI / PREDICT o en límite erróneo/inventado. | Crítico (responsabilidad civil y siniestralidad). | Media sin transparencia. | Mostrar `Límite desconocido / --` ante incertidumbre; disclaimers claros en UI/Términos; prevalencia expresa de señales físicas. | Bajo |
| **LEG-05** | Incumplimiento de ODbL 1.0, condiciones DGT NAP o contaminación por datos de terceros. | Alto (litigio IP, retirada de App Store/Play Store). | Media sin gobierno de datos. | Separación *Collective Database*, atribución OSM y DGT NAP sin logotipo oficial, *Data Provenance Ledger* en CI/CD. | Muy bajo |
