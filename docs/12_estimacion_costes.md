# 12. Estimación de Costes (CAPEX / OPEX) y Viabilidad Económica — ROADGUARD GPS

**Fase de Diseño (Parte 28)**  
**Moneda base:** Euro (**EUR / €**) — *Tipo de cambio referencial usado para tasas en USD: 1 USD ≈ 0,92 €*  
**Alineación:** Stack técnico de [02_arquitectura_tecnica.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/02_arquitectura_tecnica.md) y modelo ético sin anuncios de [01_documento_requisitos.md](file:///c:/Users/jpsca/Desktop/antigravity/aplicaciones/roadmap%20GPS/docs/01_documento_requisitos.md).

---

## 1. Costes de Desarrollo (CAPEX): Fase 1 (MVP) vs Producto Completo (Fases 1–6)

Los costes laborales se estiman sobre tarifas brutas reales de mercado en España (coste empresa o contratación sénior especializada equivalente: ~55.000–70.000 €/año o ~45–65 €/hora).

### 1.1 CAPEX Fase 1 — MVP Funcional Android (12 semanas / 3 meses)

| Partida de Coste | Dedicación / Recursos | Coste Estimado (EUR) | Notas |
| :--- | :--- | ---: | :--- |
| **Ingeniería Android Senior (x2)** | Kotlin, Compose, MapLibre `13.8.0`, ForegroundService, TTS/Bluetooth, motor espacial (6 pers.-mes) | 34.000 € | Base limpia preparada para Offline/Android Auto en Fase 2 |
| **Ingeniería Backend & GIS (x1)** | Python FastAPI, pipeline OSM España, Valhalla Docker, vector tiles, extractor DGT NAP (2,5 pers.-mes) | 13.500 € | Entorno reproducible con Docker en servidor UE |
| **QA Funcional y Pruebas de Campo** | Corredores sintéticos `SYNTH-*` + conducción real ≥ 300 km con copiloto/combustible (1,5 pers.-mes) | 6.500 € | Validación de paralelas (M-30/A-2) y radios Bluetooth reales |
| **Diseño UI/UX & Señalética** | Modo día/noche salpicadero, iconografía `ES:*`, accesibilidad conducción (0,75 pers.-mes) | 3.500 € | Cumplimiento art. 18 RGC y Play Console |
| **Hardware Pruebas y Cuentas** | 4 teléfonos Android reales (Pixel, Samsung, Xiaomi, gama entrada), soportes + **Google Play Console (25 USD ≈ 23 € pago único)** | 2.100 € | Imprescindible para validar Vulkan/OpenGL y killers OEM |
| **Infraestructura Staging/Dev (3 meses)** | Servidores iniciales UE + CDN de pruebas | 600 € | Uso interno y piloto cerrado |
| **Asesoría Legal Inicial (RGPD / Tráfico)** | Revisión política privacidad Play Store y clasificación avisador Art. 13.6 LTSV | 1.200 € | Requisito previo a publicación pública |
| **TOTAL CAPEX FASE 1 (MVP)** | **12 semanas** | **61.400 €** | *Nota: en modelo socio-fundador técnico sin salarios externos iniciales, el desembolso directo en efectivo puede limitarse a ~4.000–6.000 €.* |

### 1.2 CAPEX Acumulado Fases 2–6 — Producto Completo (12–13 meses adicionales)

| Fase | Alcance Principal (alineado con Parte 27) | Duración | Coste Estimado (EUR) |
| :--- | :--- | :---: | ---: |
| **Fase 2** | Offline Manager (`libvalhalla` NDK / contingencia GraphHopper), perfiles camión/camper, ZBE, **Android Auto** (pruebas DHU/coche) | 10 sem. | 54.000 € |
| **Fase 3** | Conectores SCT Cataluña / DT-GV Euskadi, SSE/WS, **Road Community**, **Trust Engine** y soporte **OBD-II Bluetooth** (hardware/vehículos) | 8 sem. | 44.000 € |
| **Fase 4** | AEMET CAP v1.2, MITECO combustible, **Road Stats**, **ROADGUARD PREDICT**, Play Billing (`FREE`/`PREMIUM`/`PREMIUM_PLUS`) y RGPD Art. 17/20 | 8 sem. | 42.000 € |
| **Fase 5** | **ROAD AI** (dataset español señales `ES:*`, entrenamiento, cuantización `Google LiteRT` y validación térmica en verano) | 10 sem. | 56.000 € |
| **Fase 6** | **iOS nativo** (Swift + SwiftUI + MapLibre iOS) + **CarPlay** + **Apple Developer Program (99 USD/año ≈ 92 €/año)** + Geo-Compliance `FR`/`DE`/`CH` + UE | 14 sem. | 84.000 € |
| **TOTAL CAPEX FASES 2–6** | **~50 semanas (~12 meses)** | | **280.000 €** |
| **TOTAL CAPEX COMPLETO (FASES 1–6)** | **~15 meses acumulados** | | **~341.400 €** |

*(Se aconseja reservar un 12–15 % de contingencia en contratación externa, o bien autofinanciar las Fases 4–6 progresivamente con el flujo de caja generado tras activar suscripciones).*

---

## 2. OPEX Mensual de Infraestructura por Tramos de Usuarios (10k, 100k, 500k MAU)

### 2.1 Supuestos de Carga por Usuario Activo Mensual (MAU)
- **Actividad media:** 22 sesiones/mes, 28 cálculos/recálculos de ruta en servidor/mes (los usuarios `PREMIUM` con packs offline reducen en ~65 % el consumo de routing/tiles online).
- **Vector Tiles OSM España (~1,4 GB PMTiles):** Cache local agresiva (`30 días`); ~400 peticiones de tiles/MAU/mes (~15 MB transferidos/MAU/mes).
- **Tráfico DATEX II / Community / SSE:** Polling/stream en navegación activa (~150 peticiones ligeras o mensajes SSE por MAU/mes).
- **Proveedor cloud UE:** Infraestructura optimizada en la UE (p. ej. **Hetzner Cloud / Bare Metal Alemania/Finlandia** u **OVHcloud UE**) + **Cloudflare R2 / BunnyCDN** para vector tiles y packs offline sin sobrecoste de *egress*. *(En un hyperscaler como AWS Madrid `eu-south-2` con RDS Multi-AZ y CloudFront sin descuentos negociados, el OPEX sería ~2,2x–3,0x superior).*

### 2.2 Desglose OPEX Mensual por Tramos (EUR)

| Componente de Infraestructura | 10.000 MAU | 100.000 MAU | 500.000 MAU |
| :--- | :---: | :---: | :---: |
| **PostgreSQL 16 + PostGIS 3.4** *(incidencias, radares, comunidad, Trust Engine, suscripciones)* | 45 € <br>*(1 nodo 4 vCPU, 16 GB RAM, NVMe)* | 190 € <br>*(Primario + Réplica lectura 8 vCPU, 32 GB RAM)* | 620 € <br>*(Clúster HA + 2 réplicas lectura + PgBouncer)* |
| **Redis 7** *(caché H3/geohash, rate-limit, locks ingesta, Pub/Sub SSE)* | 15 € <br>*(Instancia dedicada 2–4 GB)* | 75 € <br>*(Sentinel HA 8–16 GB)* | 260 € <br>*(Redis Cluster 3 nodos HA)* |
| **Servidores Routing Valhalla** *(cálculo rutas, ZBE/camión, map-matching)* | 70 € <br>*(2 nodos 4 vCPU / 16 GB RAM)* | 280 € <br>*(4 nodos dedicados tras LB)* | 1.150 € <br>*(10–12 nodos autoescalables con España/UE en RAM/NVMe)* |
| **Generación y CDN Vector Tiles OSM / Packs Offline** *(Planetiler + Martin/PMTiles + BunnyCDN/R2)* | 35 € <br>*(~180 GB tráfico CDN + build semanal)* | 240 € <br>*(~1,8 TB tráfico CDN + descarga packs CCAA)* | 980 € <br>*(~9 TB tráfico CDN + multi-región UE)* |
| **Ingestión DATEX II / AEMET + API FastAPI** *(DGT NAP, SCT, DT-GV, workers ARQ/Taskiq)* | 35 € <br>*(2 instancias API + worker)* | 140 € <br>*(4 instancias API + workers)* | 480 € <br>*(Clúster 8+ nodos API + workers)* |
| **Almacenamiento Objetos y Backups** *(WAL backups PostgreSQL, histórico cambios, paquetes)* | 15 € <br>*(~300 GB S3/R2 UE inmutable)* | 65 € <br>*(~1,5 TB S3/R2 UE)* | 220 € <br>*(~5 TB S3/R2 UE multi-zona)* |
| **Observabilidad sin PII** *(Prometheus, Grafana, Loki, Sentry self-hosted)* | 20 € <br>*(Stack base self-hosted)* | 90 € <br>*(Stack dedicado retención 30 d)* | 320 € <br>*(Cluster observabilidad dedicado)* |
| **Cuentas Tiendas Móviles** *(Google Play Console 25 USD único ≈ 23 €; Apple Developer 99 USD/año ≈ 92 €/año)* | 2 € *(solo Google)* | 10 € *(Google + Apple)* | 10 € *(Google + Apple)* |
| **TOTAL OPEX INFRAESTRUCTURA / MES** | **~237 € / mes** | **~1.090 € / mes** | **~4.040 € / mes** |
| **Coste Unitario Infraestructura por MAU / Mes** | **0,024 € / MAU** | **0,011 € / MAU** | **0,008 € / MAU** |

---

## 3. Comparativa Económica: Stack Propio OSM/MapLibre vs APIs Comerciales

Tomando como base **28 rutas/destinos por MAU al mes** más consumo de mapas y tráfico según tarifas públicas de referencia (sin descuentos enterprise privados):

| Proveedor / Stack | Estructura Pública de Precios | Coste Estimado 10k MAU | Coste Estimado 100k MAU | Coste Estimado 500k MAU | Impacto en Modelo de Negocio ROADGUARD |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **Stack Propio ROADGUARD** *(OSM + MapLibre 13.8.0 + Valhalla + PMTiles/CDN UE)* | Infraestructura propia UE + CDN | **~237 € / mes** | **~1.090 € / mes** | **~4.040 € / mes** | **Viable el plan `FREE` ilimitado.** Control total sobre señales `ES:*`, radares y rutas offline. |
| **Google Maps Platform** *(Routes API + Navigation SDK)* | Routes Basic ~5 $/1k req, Advanced ~10–15 $/1k; Navigation SDK facturado por destino tras 1k gratis/mes | **~1.300 – 3.500 € / mes** | **~13.000 – 35.000+ € / mes** | **~65.000 – 175.000+ € / mes** | **Inviable.** Un usuario gratuito quema 0,13–0,35 €/mes; prohíbe además cachear geometrías para motores propios. |
| **Mapbox Navigation SDK v3.x** | Tarifa pública: **~0,30 $/MAU** (viajes ilimitados) o **0,08 $/viaje** medido (baja a 0,048 $/viaje en volumen) | **~2.760 € / mes** | **~27.600 € / mes** | **~138.000 € / mes** | **Inviable para `FREE`.** 100k usuarios gratuitos cuestan ~27.600 €/mes sin generar un euro. |
| **TomTom APIs** *(Maps + Routing + Traffic)* | Cuota gratis diaria (2.500 req no-tile/día); exceso Routing desde ~0,75 $/1k + tiles ~0,08 $/1k + licencia SDK | **~350 – 900 € / mes** | **~3.500 – 10.000+ € / mes** | **~18.000 – 50.000+ € / mes** | Menor control sobre etiquetas OSM `ES:*`, `STOP`/`give_way`/`crossing` y restricciones de combinación con capas comunitarias. |

### Conclusión Económica
El stack propio **OSM + MapLibre `13.8.0` + Valhalla + CDN UE** reduce el coste de navegación y mapas en **más de un 95 %** respecto a Google Maps o Mapbox a partir de 100k MAU (**0,011 €/MAU/mes** frente a **0,13–0,35 €/MAU/mes**). Este diferencial es la condición indispensable para sostener un plan **Gratis sin anuncios ni muros de pago en seguridad vial**.

---

## 4. Viabilidad Económica de los Planes `FREE`, `PREMIUM` y `PREMIUM_PLUS`

### 4.1 Niveles Comerciales (0 Anuncios en Todos los Niveles)

| Nivel | PVP Referencia (España, IVA 21 % incl.) | Ingreso Neto Tras IVA (21 %) y Comisión Tienda (15 % SBP*) | Valor Principal para el Conductor |
| :--- | :--- | :---: | :--- |
| **`FREE`** | **0,00 €** *(0 anuncios)* | **0,00 €** | Seguridad vial completa ilimitada: radares oficiales, SRTI críticos, `STOP`/Ceda/Pasos, límites con fuente, navegación online, *Free Drive*, comunidad y audio Bluetooth |
| **`PREMIUM`** | **2,99 € / mes** ó **24,99 € / año** | **~2,10 € / mes** *(~1,76 €/mes en anual)* | Mapas y rutas **100 % offline** por provincia/CCAA, comparador hasta 3 rutas, restricciones camión/camper/ZBE, Android Auto / CarPlay avanzado, AEMET completo, Road Stats exportable |
| **`PREMIUM_PLUS`** | **5,99 € / mes** ó **49,99 € / año** | **~4,20 € / mes** *(~3,51 €/mes en anual)* | Todo `PREMIUM` + **ROADGUARD PREDICT** completo en tiempo real + **ROAD AI** (visión embarcada 100 % local en Fase 5) + perfiles multi-vehículo ilimitados |

*\*SBP: Google Play y App Store Small Business Program aplican comisión del 15 % por debajo de 1 M USD anuales (subiendo al 30 % en compras estándar por encima de ese umbral, salvo renovaciones > 12 meses en Google Play que mantienen el 15 %).*

### 4.2 Cuenta de Explotación Proyectada (Escenario 100.000 MAU — 5 % Conversión)

- **95.000 usuarios `FREE`** (coste de servidor absorbido: ~1.035 €/mes en total).
- **3.500 suscriptores `PREMIUM`** (neto medio mix mensual/anual **1,90 €/mes**) → **+6.650 €/mes**.
- **1.500 suscriptores `PREMIUM_PLUS`** (neto medio mix **3,80 €/mes**) → **+5.700 €/mes**.

| Partida Mensual (100k MAU) | Importe (EUR) |
| :--- | ---: |
| **Ingresos Netos Totales por Suscripciones** | **+12.350 €** |
| **OPEX Infraestructura Stack Propio UE** | **-1.090 €** |
| **Margen Bruto de Infraestructura** | **+11.260 € (91,2 %)** |
| **Mantenimiento Evolutivo / Soporte / Operaciones** *(estimado)* | *-4.500 € a -7.000 €* |
| **Resultado Operativo Mensual (EBITDA estimado)** | **+4.260 € a +6.760 € / mes** |

### 4.3 Punto de Equilibrio (*Break-Even*)
- **Cobertura pura de infraestructura (100k MAU = 1.090 €/mes):** bastan **~480 suscriptores de pago** (conversión del **0,48 %**).
- **Amortización del CAPEX de Fase 1 (61.400 €):** con una base estable de 100k MAU al 5 % de conversión (~5.500 €/mes de flujo operativo neto), el MVP se amortiza en **~11 meses**.
