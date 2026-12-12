# Política de Seguridad y Privacidad — ROADGUARD GPS

## 1. Notificación Responsable de Vulnerabilidades

La seguridad de los conductores, la integridad de los vehículos conectados y la privacidad de los datos personales (RGPD / LOPDGDD España) son prioridades críticas en **ROADGUARD GPS**.

> [!CAUTION]
> **No abras un *issue* público en GitHub para reportar vulnerabilidades de seguridad, fugas de datos personales o fallos que permitan eludir controles de seguridad vial.**

### Canal privado de reporte
1. Utiliza la pestaña **Security → Advisories → Report a vulnerability** de este repositorio en GitHub (*GitHub Private Vulnerability Reporting*).
2. Si el canal de *advisories* no estuviera disponible en un fork o despliegue privado, contacta directamente con el equipo de mantenimiento y el Delegado de Protección de Datos (DPD/DPO) por el canal privado indicado en la instancia del proyecto antes de cualquier divulgación pública.

### Información recomendada en el informe
- Componente afectado (`backend/roadguard_api/`, `android/`, `ios/`, `prototype/` o flujo de despliegue).
- Pasos reproducibles, petición HTTP/payload o traza mínima (usando únicamente datos sintéticos de prueba).
- Impacto estimado sobre confidencialidad, integridad, disponibilidad, seguridad vial o privacidad.

### Compromiso de respuesta y *Safe Harbor*
- **Acuse de recibo:** en un plazo máximo de **48–72 horas laborables**.
- **Triaje y evaluación inicial:** en un plazo máximo de **7 días naturales**.
- **Resolución coordinada:** priorización según severidad (crítica/alta/media/baja) y publicación coordinada tras liberar la corrección.
- **Investigación de buena fe:** no emprenderemos acciones legales frente a investigadores que actúen de buena fe sobre el código fuente o entornos de prueba autorizados sin exfiltrar datos reales de usuarios, sin degradar servicios productivos y sin manipular vehículos de terceros.

---

## 2. Alcance (*Scope*)

Este programa de seguridad cubre:
- **Backend API REST + SSE** (`backend/roadguard_api/`, `backend/sql/schema_postgis.sql`, `docs/api/openapi.yaml`).
- **Cliente Android** (`android/core-navigation/`, `android/road-ai/`, `android/app/`, integración Android Auto).
- **Cliente iOS** (`ios/Sources/RoadGuardCore/`, `ios/RoadGuardApp/`, integración CarPlay).
- **Prototipo estático y scripts de verificación** (`prototype/`, `tests/`).
- **Invariantes de privacidad y cumplimiento normativo vial:** fuga involuntaria de ubicación exacta, grabación/envío no autorizado de cámara, evasión de restricciones OBD-II solo lectura o desactivación de reglas geo-legales (`ES/FR/DE/CH`) y bloqueo art. 18 RGC.

Quedan **fuera de alcance** pruebas destructivas (DoS/DDoS) contra infraestructuras externas públicas (Nominatim, OSRM, Overpass, DGT NAP, AEMET) o ataques de ingeniería social.

---

## 3. Garantías Arquitectónicas de Seguridad y Privacidad

| Dominio | Garantía implementada y diseñada | Referencia técnica en el repositorio |
| :--- | :--- | :--- |
| **Transporte y Red** | **TLS 1.3 obligatorio** en producción (despliegue detrás de proxy inverso HTTPS), rechazo de texto plano en Android (`usesCleartextTraffic="false"` en release) y recomendación de **Certificate Pinning SPKI** en móvil. | [docs/15_estrategia_privacidad.md](docs/15_estrategia_privacidad.md), [docs/16_estrategia_despliegue.md](docs/16_estrategia_despliegue.md) |
| **Autenticación y Sesiones** | Hashing de contraseñas con **PBKDF2-HMAC-SHA256 (`120.000` iteraciones + *salt* aleatorio de 16 bytes)** y comparación en tiempo constante (`hmac.compare_digest`). **JWT HS256 de corta duración (`15 min`)** y **refresh tokens opacos rotatorios** con detección de reutilización y revocación inmediata de toda la familia de sesión. | [backend/roadguard_api/auth.py](backend/roadguard_api/auth.py) |
| **Visión Artificial Local (`ROAD AI`)** | Procesamiento **100 % en el dispositivo** mediante `CameraX` (`STRATEGY_KEEP_ONLY_LATEST`) y `LiteRT` sobre buffers volátiles en RAM. **Cero grabación continua de vídeo por defecto** y prohibición de subir imágenes/matrículas/rostros a la nube. | [android/road-ai/](android/road-ai/build.gradle.kts), [backend/roadguard_api/road_ai_fusion.py](backend/roadguard_api/road_ai_fusion.py) |
| **OBD-II Estrictamente Solo Lectura** | Lista blanca estricta de PIDs pasivos Modo 01 (`010D`, `010C`, `0105`, `012F`, `0142`) y comandos AT seguros de inicialización. Bloqueo tajante (HTTP `422 OBD_READ_ONLY_VIOLATION` y bloqueo local en Kotlin/Swift) frente a Modo `04` (borrado DTC), `ATSH`, `ATPP`, `ATBI` y servicios UDS de escritura/actuación/flasheo. | [backend/roadguard_api/obd2_parser.py](backend/roadguard_api/obd2_parser.py), [android/core-navigation/.../Obd2ReadOnlyParser.kt](android/core-navigation/src/main/kotlin/com/roadguard/core/Obd2ReadOnlyParser.kt), [ios/Sources/RoadGuardCore/Obd2ReadOnlyParser.swift](ios/Sources/RoadGuardCore/Obd2ReadOnlyParser.swift) |
| **Privacidad y Derechos RGPD / LOPDGDD** | Modo invitado sin cuenta obligatoria, cero almacenamiento permanente de trayectos por defecto, anonimización/desvinculación de reportes comunitarios y endpoints de portabilidad y supresión (`/v1/privacy/export`, `/v1/privacy/erase`, Arts. 15, 17 y 20 RGPD). | [backend/roadguard_api/storage.py](backend/roadguard_api/storage.py), [docs/15_estrategia_privacidad.md](docs/15_estrategia_privacidad.md) |
| **Integridad de Paquetes Offline** | Descarga verificada mediante checksum criptográfico **`SHA-256`** y comprobación antes de montar mapas regionales. | [backend/roadguard_api/offline_manager.py](backend/roadguard_api/offline_manager.py) |
| **Cumplimiento Normativo Vial** | Bloqueo legal de reportes comunitarios de controles policiales, alcohol o drogas (LO 4/2015 art. 36.23) y motor geo-legal transfronterizo (`ES`, `FR`, `DE`, `CH`). | [backend/roadguard_api/models.py](backend/roadguard_api/models.py), [docs/14_riesgos_legales.md](docs/14_riesgos_legales.md) |

---

## 4. Ausencia de Credenciales y Secretos en el Repositorio

Este repositorio **no contiene credenciales de producción, claves privadas PEM, certificados secretos, tokens de API ni contraseñas reales hardcodeadas**:
- En `backend/roadguard_api/auth.py`, el secreto de firma JWT se obtiene de la variable de entorno `ROADGUARD_JWT_SECRET` (en despliegues reales) o se genera de forma efímera en memoria con `secrets.token_urlsafe(48)` para ejecución local/pruebas.
- La ausencia de secretos hardcodeados, comandos de escritura OBD-II y categorías prohibidas se verifica de forma automatizada en CI mediante [tests/test_full_roadmap_structure.mjs](tests/test_full_roadmap_structure.mjs).

---

## 5. Versiones Soportadas

| Versión | Estado de soporte de seguridad |
| :--- | :--- |
| `1.0.0-alpha` (`main`) | Activo (correcciones de seguridad y privacidad prioritarias). |
