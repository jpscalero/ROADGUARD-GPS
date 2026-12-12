# ROADGUARD GPS — Índice Maestro de Entregables de Diseño (Parte 28)

**Versión del proyecto:** Ultimate Edition 2.0  
**Mercado inicial:** España (`es-ES`)  
**Estado:** Entregables 1–16 completados y verificados antes de la implementación de Fase 1.

---

## Entregables Obligatorios (1–16) y Contratos

| Nº | Entregable | Archivo | Alcance principal |
|---:|---|---|---|
| 1 | Documento de requisitos | [01_documento_requisitos.md](01_documento_requisitos.md) | Requisitos `RF-001`..`RF-085`, `RNF-01`..`RNF-10`, reglas de veracidad `RV-01`..`RV-06`, matriz Fases 1–6 y niveles Gratis/Premium/Premium Plus. |
| 2 | Arquitectura técnica | [02_arquitectura_tecnica.md](02_arquitectura_tecnica.md) | Justificación de Kotlin + Jetpack Compose + MapLibre `13.8.0`, Swift/SwiftUI (Fase 6), Backend Python + PostgreSQL/PostGIS + Redis, Valhalla/OSRM y LiteRT. |
| 3 | Diagrama de módulos | [03_diagrama_modulos.md](03_diagrama_modulos.md) | Diagramas Mermaid (`flowchart TD` y `sequenceDiagram`) de los 11 módulos principales. |
| 4 | Modelo de datos | [04_modelo_datos.md](04_modelo_datos.md) | 16 entidades independientes + auditoría, diagrama `erDiagram` y DDL PostgreSQL/PostGIS con separación estricta `RADAR`/`CAMERA`/`CONTROL`. |
| 5 | Diseño de APIs y OpenAPI | [05_diseno_apis.md](05_diseno_apis.md) · [openapi.yaml](api/openapi.yaml) | Diseño REST + SSE/WS y especificación OpenAPI 3.1.0 validada (25 paths, 47 esquemas). |
| 6 | Comparativa de proveedores | [06_comparativa_proveedores.md](06_comparativa_proveedores.md) | Comparativa OSM+MapLibre+Valhalla/OSRM vs Google Maps, Mapbox, TomTom y HERE (costes, ODbL 1.0, offline, carriles). |
| 7 | Evaluación de fuentes | [07_evaluacion_fuentes_senalizacion.md](07_evaluacion_fuentes_senalizacion.md) | DGT NAP DATEX II v3.7, SCT Cataluña, Gobierno Vasco, OSM `ES:*`, AEMET CAP v1.2, BOE/ZBE, fórmula de confianza de 7 factores + veto. |
| 8 | Diseño UX/UI | [08_diseno_ux_ui.md](08_diseno_ux_ui.md) | Sistema visual «Copiloto Técnico de Precisión» (Noche Asfalto / Día Solar), iconografía DGT, accesibilidad y 4 niveles de prioridad. |
| 9 | Prototipo de pantallas | [09_prototipo_pantallas.md](09_prototipo_pantallas.md) · [prototype/index.html](../prototype/index.html) | Especificación de las 18 pantallas (Parte 17.2) y prototipo web interactivo 100 % offline con simulador de ruta paso a paso. |
| 10 | Plan de desarrollo | [10_plan_desarrollo.md](10_plan_desarrollo.md) | Roadmap estricto Fases 1–6 con *Phase-Gates*, criterios DoD y viabilidad de fuentes externas. |
| 11 | Plan de pruebas | [11_plan_pruebas.md](11_plan_pruebas.md) | Estrategia piramidal, casos `QA-*`, corredores sintéticos `SYNTH-*`, métricas objetivo (Recall, Miss Rate, FPR, latencia, batería) y pruebas de campo seguras. |
| 12 | Estimación de costes | [12_estimacion_costes.md](12_estimacion_costes.md) | CAPEX/OPEX en EUR (Fase 1 y producto completo), escala 10k/100k/500k MAU y sostenibilidad sin publicidad invasiva. |
| 13 | Riesgos técnicos | [13_riesgos_tecnicos.md](13_riesgos_tecnicos.md) | Matriz de riesgos (`RT-01`..`RT-11`): vías paralelas, túneles, Doze/background, Bluetooth A2DP/SCO, térmica ROAD AI y cobertura OSM/DGT/SCT/Euskadi. |
| 14 | Riesgos legales | [14_riesgos_legales.md](14_riesgos_legales.md) | Art. 13.6 LTSV (avisadores vs detectores/inhibidores), LO 4/2015, Art. 18 RGC, Geo-Compliance (`ES`/`FR`/`DE`/`CH`), ODbL/DGT. |
| 15 | Estrategia de privacidad | [15_estrategia_privacidad.md](15_estrategia_privacidad.md) | Privacidad desde el diseño RGPD/LOPDGDD, cero grabación continua, cifrado, k-anonimato, ARSULIPO/portabilidad, EIPD y OWASP MASVS. |
| 16 | Estrategia de despliegue | [16_estrategia_despliegue.md](16_estrategia_despliegue.md) | CI/CD, entornos UE, Google Play Console (permisos ubicación/Android Auto, staged rollout), App Store Fase 6, backups y rollback. |
