# ROADGUARD GPS — Comparativa Objetiva de Proveedores Cartográficos, Routing y Tráfico

**Versión:** 1.0 (Fase de Diseño — Parte 28)  
**Alternativas evaluadas:**  
1. **Stack Abierto Soberano:** OpenStreetMap España (`ODbL`) + MapLibre Native (`13.8.0` Android / iOS) + Valhalla / OSRM  
2. **Google Maps Platform:** Maps SDK + Routes API + Navigation SDK  
3. **Mapbox:** Maps SDK + Navigation SDK v3  
4. **TomTom:** Maps & Navigation SDK + Routing / Traffic APIs  
5. **HERE Technologies:** HERE SDK (*Explore / Navigate*) + Routing / Truck APIs  

> **Nota metodológica y de veracidad:** Los modelos de facturación y restricciones contractuales se basan en condiciones públicas verificadas de cada proveedor. No se inventan presupuestos empresariales cerrados ni tarifas confidenciales; cualquier ejemplo de dimensionamiento se limita a explicar cómo escala el coste según el modelo de cobro de cada plataforma.

---

## 1. Matriz comparativa global

| Criterio evaluado | OSM + MapLibre + Valhalla / OSRM | Google Maps Platform | Mapbox | TomTom | HERE Technologies |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Modelo de costes** | Coste fijo/elástico de infraestructura propia (servidores Valhalla + teselas + CDN), **coste por usuario marginal muy bajo** al escalar. | Pago por uso (`Pay-as-you-go`) mediante SKUs; Navigation SDK factura por **Navigation Request / destino** (tras umbral gratuito inicial). | Modelo dual: **por MAU + viaje** (*Metered Trips*) o tarifa plana por MAU (*Unlimited Trips*) para uso intensivo; riesgo de picos si no hay límites de gasto. | Modelo escalonado por volumen (*Pay as you grow*) con cuotas gratuitas iniciales y contratos Enterprise para SDK móvil. | Plan base por transacciones o **licenciamiento Enterprise por activo/vehículo al mes** en flotas y navegación. |
| **Licencia y atribución** | **ODbL 1.0** (OSM): atribución obligatoria `© OpenStreetMap contributors`. Obligación *Share-Alike* si se redistribuye una *Derivative Database*. | **Términos propietarios estrictos:** prohíbe almacenar/cachear datos > 30 días, extraer bases propias y exige mostrar datos sobre mapa Google. | Licencia comercial propietaria (además de atribución OSM/fuentes subyacentes según capa). | Licencia comercial propietaria orientada a movilidad/automoción. | Licencia comercial Enterprise orientada a automoción y flotas. |
| **Capacidades Offline** | **Completas y controlables:** teselas PMTiles/MBTiles en MapLibre + tiles jerárquicas Valhalla (o GraphHopper) por CCAA/provincia sin dependencia de red. | **Muy limitadas para navegación:** SDK dependiente de conectividad continua para cálculo y guía; caché efímera de contingencia, no apto offline puro. | **Completas:** permite empaquetar teselas y grafos de enrutamiento offline en el SDK móvil. | **Completas (híbrido/offline):** SDKs móviles diseñados explícitamente para operar sin cobertura celular. | **Completas (grado automotriz):** mapas vectoriales offline, búsqueda y enrutamiento híbrido offline/online. |
| **Guía de carriles (*Lane Guidance*)** | **Buena en autovías/ciudades bien mapeadas:** depende de etiquetas OSM `turn:lanes=*` y conectividad Valhalla; lagunas en vías locales poco mapeadas. | **Muy alta:** datos propietarios masivos con cobertura homogénea en vías principales y urbanas. | **Alta:** combina OSM curado, telemetría de flota propia y datos de carriles mejorados. | **Muy alta:** cartografía comercial curada para automoción con guía de carriles consolidada. | **Muy alta:** referencia histórica en automoción para carriles complejos y señalización de pórticos. |
| **Restricciones altura, masa, anchura y ADR** | **Valhalla soporta parámetros HGV en runtime**; **OSRM no** de forma dinámica sin recompilar Lua. Cobertura OSM `maxheight`/`maxweight` incompleta en carreteras secundarias españolas. | **Limitado en APIs estándar:** foco histórico en turismo/moto/eco; no orienta su SDK masivo a restricciones HGV complejas como núcleo. | Soporte de camión disponible en APIs específicas, menor madurez histórica en ADR europeo que HERE/TomTom. | **Muy fuerte:** soporte nativo HGV (dimensiones, peso, ejes, ADR) sobre red viaria curada. | **Referencia industrial:** cobertura HGV/ADR comercial muy completa para flotas pesadas. |
| **Datos de tráfico e incidencias en España** | Sin tráfico en vivo propio en OSM; se integra directamente con **DGT NAP DATEX II v3.7, SCT, DT-GV y AEMET** (gratuitos y oficiales). | Tráfico en tiempo real líder global (crowdsourcing Android), pero opaco y no descargable ni combinable libremente fuera del mapa Google. | Tráfico propio de telemetría agregada con buena cobertura en vías principales. | Tráfico en tiempo real líder en Europa, integrable vía API comercial. | Tráfico en tiempo real muy sólido y estándar en automoción europea. |
| **Soberanía de datos y privacidad RGPD** | **Soberanía total (100 % UE):** servidores propios, cero envío de trazas GPS de conductores a terceros comerciales. | Dependencia total de nube de Google; sujeta a condiciones EEE y políticas de plataforma externa. | Servidores y telemetría SDK gestionados por Mapbox (EE. UU./global); requiere revisar flujos de telemetría SDK. | Proveedor europeo (Países Bajos) con buen encaje RGPD, aunque con dependencia contractual. | Proveedor con sede europea (Países Bajos) y cumplimiento corporativo fuerte, con lock-in de SDK. |

---

## 2. Análisis detallado por dimensiones críticas para ROADGUARD GPS

### 2.1 Costes y viabilidad del modelo ético (Gratis en seguridad vial)
ROADGUARD GPS ofrece **navegación básica, alertas de seguridad y radares oficiales gratis y sin publicidad invasiva**. Esta decisión de producto condiciona directamente la elección tecnológica:
- Con **Google Maps Platform** o **Mapbox (per-MAU + trip)**, un crecimiento exitoso de usuarios gratuitos en *Free Drive* o navegación diaria genera un coste variable creciente en dólares por usuario activo o viaje, poniendo en peligro financiero la promesa de mantener gratis las alertas y la navegación esencial.
- Con **OSM + MapLibre + Valhalla**, el coste no depende de cuántas rutas o avisos consulte cada usuario gratuito, sino de la capacidad de cómputo e I/O de los clústeres propios y CDN en la Unión Europea. Además, las fuentes oficiales españolas (**DGT NAP, SCT, DT-GV, AEMET**) son de acceso público gratuito.

### 2.2 Licencia ODbL y separación de capas (clave jurídica)
El uso de OpenStreetMap bajo **ODbL 1.0** impone requisitos específicos que la arquitectura de ROADGUARD respeta desde el diseño:
1. **Atribución visible:** Mostrar siempre `© OpenStreetMap contributors` (con enlace a `openstreetmap.org/copyright`) en ajustes/créditos, pie de mapa y documentación de APIs.
2. **Regla de *Derivative Database*:** Si mezcláramos directamente nodos OSM con nuestros reportes comunitarios o detecciones `ROAD AI` dentro de una única base de datos cartográfica redistribuida al público, la ODbL podría exigir liberar esa base derivada bajo licencia ODbL.
3. **Mitigación arquitectónica en ROADGUARD:** Las capas oficiales (**DGT NAP, SCT, DT-GV, AEMET**), comunitarias (`community_reports`), predictivas (`ROADGUARD PREDICT`) y visuales (`ROAD AI`) se almacenan en **tablas independientes** en PostgreSQL/PostGIS y se superponen en tiempo de ejecución sobre las teselas/grafo OSM sin modificar ni fusionar permanentemente el dataset OSM distribuido.

### 2.3 Capacidades Offline y soberanía en España
- **Google Maps Platform Navigation SDK** no está concebido como SDK de navegación offline autónomo para descargas regionales persistentes bajo control del desarrollador.
- **MapLibre + Valhalla (o GraphHopper en Android como contingencia)** permite generar paquetes regionales verificados con `SHA-256` por Comunidad Autónoma o provincia española, integrando en un mismo paquete teselas vectoriales, grafo de rutas, señales `ES:*` y radares fijos oficiales.

### 2.4 Honestidad técnica sobre lagunas de OSM en España (Carriles y Gálibo/Masa)
Frente a **HERE** o **TomTom**, el punto débil objetivo de **OpenStreetMap España** no es la geometría viaria (muy completa en España), sino la **completitud desigual en atributos avanzados**:
- **`turn:lanes=*`:** Excelente en grandes áreas metropolitanas y autovías principales, pero incompleto en enlaces secundarios o rotondas rurales.
- **`maxheight`, `maxweight`, `hazmat`:** Presente en muchos túneles y pasos inferiores principales, pero ausente en vías locales o polígonos industriales antiguos.
- **Mitigación obligatoria (`RV-01` / `RF-018`):** En lugar de ocultar esa limitación o inventar restricciones, Valhalla + PostGIS exponen el campo `missing_restriction_warnings` en `/v1/routes/calculate` advirtiendo al conductor profesional cuando un tramo de su ruta no tiene dato de gálibo verificado en OSM.

---

## 3. Conclusión y recomendación arquitectónica

| Horizonte | Decisión recomendada | Justificación |
| :--- | :--- | :--- |
| **Fases 1 a 6 (Núcleo)** | **OSM España + MapLibre Native (`13.8.0` Android / iOS) + Valhalla** + fuentes oficiales **DGT NAP / SCT / DT-GV / AEMET**. | Única combinación que garantiza **coste predecible para nivel gratuito sin publicidad**, **capacidad offline real por región**, **soberanía de datos en la UE** y ausencia de *vendor lock-in*. |
| **Evaluación opcional futura (Solo B2B Flotas Pesadas)** | Integración opcional o licencia selectiva de capas comerciales (**HERE** o **TomTom**) únicamente si un vertical comercial de transporte pesado exige SLA contractual sobre gálibos/ADR en vías secundarias. | Mantiene intacto el núcleo abierto para todos los conductores sin penalizar la sostenibilidad económica de la app general. |
