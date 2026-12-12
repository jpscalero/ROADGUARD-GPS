# 15. Estrategia de Privacidad desde el Diseño y Ciberseguridad (RGPD + LOPDGDD) — ROADGUARD GPS

**Versión:** 1.0  
**Estado:** Fase de Diseño (Entregable 15)  
**Marco normativo:** Reglamento (UE) 2016/679 (RGPD), Ley Orgánica 3/2018 (LOPDGDD España), Directrices 01/2020 del CEPD sobre vehículos conectados y aplicaciones de movilidad, criterios EIPD de la AEPD, OWASP MASVS v2.1 y OWASP ASVS v4.0.3.

---

## 1. Principios de Privacidad desde el Diseño y por Defecto (Art. 25 RGPD)

La arquitectura de **ROADGUARD GPS** adopta el enfoque *Edge-First / Zero-Tracking* conforme al artículo 25 del RGPD y las Directrices 01/2020 del Comité Europeo de Protección de Datos (CEPD):

1. **Minimización extrema de datos (Art. 5.1.c RGPD y `RF-066`):**
   - El modo invitado/básico de avisador GPS y cálculo de límites **funciona localmente sin obligación de registro ni creación de cuenta** (`RF-066`) y sin identificadores publicitarios (cero uso de GAID/IDFA, cero SDKs de analítica comercial invasiva).
   - El servidor (Python 3.12 + FastAPI + PostGIS) no recibe un flujo continuo de coordenadas exactas (`lat, lon`) ni velocidades instantáneas para calcular alertas.
2. **Procesamiento local en el dispositivo (*On-Device* — `RF-056` / `RF-057`):**
   - El *map-matching*, la evaluación de distancia configurable, los márgenes de tolerancia, la inferencia local de ROADGUARD PREDICT y **ROAD AI** (Google **LiteRT** / `CoreML`) se ejecutan **íntegramente en el hardware del usuario** (CPU/NPU/GPU), bajo gobernanza térmica (`PowerManager.getCurrentThermalStatus()` / `ProcessInfo.thermalState`, `RNF-06`).
   - Para actualizar radares e incidencias desde backend, la app descarga **paquetes regionales offline verificados por `SHA-256` o celdas discretas (H3 / Geohash)** de grano grueso (p. ej. resolución ~5–10 km), evitando revelar la ubicación exacta o la calle por la que circula el vehículo.
3. **No grabación continua de vídeo por defecto (`RF-057`):**
   - Cuando el usuario activa voluntariamente **ROAD AI**, `CameraX` (`ImageAnalysis`, `STRATEGY_KEEP_ONLY_LATEST`) captura fotogramas en un **buffer volátil exclusivamente en memoria RAM**, ejecutando la inferencia y **descartando el fotograma en milisegundos** sin escribir vídeo ni fotografías en almacenamiento persistente ni transmitir imágenes a red.
4. **No transmisión de imágenes ni rutas precisas sin consentimiento explícito e informado (Art. 7 RGPD):**
   - Prohibido por defecto enviar capturas de cámara, audio, trazas GPX o telemetría de viaje al backend.
   - Cualquier contribución opcional (p. ej. envío de un reporte comunitario de peligro vial o participación voluntaria en mejora de mapas) exige **consentimiento granular *opt-in*** (casilla siempre desmarcada por defecto, revocable en cualquier momento desde Ajustes).
5. **No almacenamiento permanente de trayectos por defecto:**
   - Durante la navegación activa, la traza reciente necesaria para rumbo/dead-reckoning se mantiene en buffer circular de memoria volátil y **se destruye al finalizar el viaje**.
   - El historial local de rutas o estadísticas de viaje solo se guarda en dispositivo si el usuario habilita explícitamente «Historial local», bajo cifrado fuerte y con retención automática configurable (7 / 30 días o borrado manual inmediato).

---

## 2. Arquitectura de Datos, Anonimización y Seguridad Técnica

```mermaid
flowchart LR
    subgraph DEV["Dispositivo Usuario (On-Device / Edge)"]
        CAM["Camara (RAM Volatil, 0 disco)"] --> AI["ROAD AI Local (NPU/GPU)"]
        GNSS["GNSS 1Hz (RAM Volatil)"] --> ENG["Motor Alertas + PREDICT"]
        DB["SQLCipher AES-256 (Favoritos / Cache)"] --- KS["Android Keystore / iOS Secure Enclave"]
        ENG --> DB
    end

    subgraph NET["Transporte Seguro"]
        TLS["TLS 1.3 + SPKI Certificate Pinning"]
    end

    subgraph BE["Backend ROADGUARD (UE)"]
        TILE["API Celdas H3 / Paquetes Regionales (Sin lat/lon exacta)"]
        AUTH["OAuth 2.1 + JWT 10m + Refresh Rotatorio"]
        REP["Ingesta Reportes Desvinculados (k-anonimato + Jitter)"]
    end

    ENG <-->|"Descarga por celda H3 / region"| TLS <--> TILE
    DEV <-->|"Login opcional"| TLS <--> AUTH
    ENG -->|"Reporte puntual opt-in (sin user_id)"| TLS --> REP
```

### 2.1. Seguridad en Tránsito y en Reposo (Cifrado y Gestión de Claves)

| Capa | Control obligatorio | Especificación técnica |
| :--- | :--- | :--- |
| **Transporte móvil ↔ API** | **TLS 1.3 obligatorio + Certificate Pinning** | Rechazo estricto de TLS < 1.2 y tráfico sin cifrar (`android:usesCleartextTraffic="false"`, App Transport Security estricto en iOS). Suites AEAD (`TLS_AES_256_GCM_SHA384`, `TLS_CHACHA20_POLY1305_SHA256`). **Certificate Pinning** sobre hash **SPKI SHA-256** con mínimo **dos pins** (hoja/intermedio activo + clave de respaldo rotatoria) y ventana de expiración segura para evitar bloqueo de app al rotar certificados. |
| **Almacenamiento local en dispositivo** | **SQLCipher (AES-256) + Almacén Hardware** | Favoritos (Casa/Trabajo), historial local opcional y caché sensible se guardan cifrados con **SQLCipher** (AES-256-CBC + HMAC-SHA512). La clave simétrica DEK se protege en **Android Keystore (StrongBox / TEE)** y **iOS Keychain / Secure Enclave** (`EncryptedSharedPreferences` para flags sensibles). **Prohibido backup en nube del SO** (`android:allowBackup="false"`, `NSURLIsExcludedFromBackupKey=true`) para secretos y ubicaciones personales. |
| **Almacenamiento en Backend (UE)** | **Residencia UE + KMS AES-256-GCM** | Datos alojados exclusivamente en regiones de la Unión Europea (EEE). Cifrado en reposo en BD y copias de seguridad mediante KMS gestionado con rotación periódica de claves y separación de entornos (`prod` vs `qa`/`synth`). |
| **Logs y telemetría de errores** | **Zero-PII Logging** | Prohibido registrar coordenadas exactas, tokens JWT, direcciones IP sin truncar/anonimizar o payloads de ubicación en *crashlytics* o logs de aplicación (`Logcat` en release deshabilitado). |

### 2.2. Anonimización y Desvinculación de Reportes Comunitarios

Si el usuario decide voluntariamente enviar un reporte comunitario de peligro vial (accidente, obstáculo, vehículo detenido), el diseño impide reconstruir su identidad o sus rutinas domésticas:

1. **Desvinculación criptográfica de cuenta:**
   - El reporte público almacenado y redistribuido **no contiene `user_id`, correo electrónico, matrícula ni identificador fijo del terminal**.
   - Para control anti-spam y cálculo opcional de reputación comunitaria sin exponer trazabilidad espacial al historial del usuario, se separa el plano de identidad del plano geoespacial mediante **identificadores pseudónimos efímeros rotatorios** (rotación periódica o hash con *salt* rotatorio en un enclave aislado de reputación) de modo que no pueda vincularse una secuencia histórica de ubicaciones a una cuenta civil identificable.
2. **k-anonimato espacial y temporal:**
   - Las coordenadas de un reporte se **ajustan al segmento vial público (*road-snapping*)** descartando desviaciones laterales hacia propiedades privadas, garajes o accesos domiciliarios.
   - Los metadatos de fecha/hora pública se expresan en ventanas temporales discretas (p. ej. redondeo a intervalos de 1–5 min según densidad) y **solo se consolidan en capas estadísticas agregadas cuando se alcanza umbral mínimo de $k \ge 5$ vehículos/usuarios distintos** en celda y ventana temporal.
3. **Protección de origen y destino (zonas sensibles de domicilio/trabajo — `RF-081` / `RNF-08`):**
   - Aunque **por defecto no se transmiten trayectos**, en cualquier función futura opt-in de telemetría agregada o contribución estadística para ROADGUARD PREDICT se aplicará obligatoriamente **recorte espacial (*trip endpoints obfuscation / trimming*)** de los primeros y últimos **300–500 metros** (`RNF-08` ≥ 300 m) respecto a origen y destino, junto con anonimización temporal, impidiendo inferir el domicilio o lugar de trabajo del conductor.
   - Eliminación automática de metadatos EXIF en caso de habilitarse en el futuro cualquier envío autorizado fuera de conducción.

### 2.3. Gestión de Identidad y Sesiones (Cuentas Opcionales)

- **Protocolo:** **OAuth 2.1 / OpenID Connect con PKCE** (`S256`).
- **Access Tokens (JWT de corta duración):** TTL máximo de **10 a 15 minutos**, firmados asimétricamente (**EdDSA / ES256**), con payload mínimo (`sub` pseudónimo, `scope`, `iat`, `exp`, `jti`), **sin PII** (ni email ni nombre real en el JWT).
- **Refresh Tokens rotatorios:** Tokens opacos de alta entropía almacenados exclusivamente en Keystore/Keychain, vinculados a la sesión del dispositivo, con **rotación en cada uso** y **detección de reutilización (*Reuse Detection*)**: si un refresh token ya consumido vuelve a presentarse, se revoca automáticamente toda la familia de tokens de esa sesión y se notifica al usuario.
- **Revocación instantánea:** Cierre de sesión remoto (*«Cerrar sesión en todos los dispositivos»*) y lista de revocación en backend.

---

## 3. Gestión Transparente de Permisos en Android e iOS

Ningún permiso sensible puede solicitarse «en frío» al abrir la aplicación por primera vez. Todo permiso requiere **pantalla previa educativa (*Pre-Permission Rationale*)** en lenguaje claro antes de invocar el diálogo nativo del sistema operativo.

| Permiso (Android / iOS) | Carácter | Cuándo se solicita | Explicación transparente al usuario (UX Rationale) | Regla de minimización |
| :--- | :--- | :--- | :--- | :--- |
| **Ubicación precisa (`ACCESS_FINE_LOCATION` / `When In Use`)** | Esencial para avisador GPS | Al pulsar «Iniciar ruta / Modo conducción» por primera vez. | *«Necesitamos tu ubicación mientras usas ROADGUARD para avisarte a tiempo de radares y límites de tu vía. El cálculo se realiza en tu móvil y no guardamos tus rutas por defecto.»* | Suficiente **«Solo mientras se usa la app»** apoyado en Foreground Service visible durante el trayecto activo. |
| **Ubicación en segundo plano (`ACCESS_BACKGROUND_LOCATION` / `Always`)** | **Opcional** (nunca exigida) | Solo si el usuario activa explícitamente *«Inicio automático al conectar con el coche por Bluetooth»*. | *«Si activas el inicio automático sin abrir la app, el sistema necesita permiso "Siempre". Si prefieres mayor privacidad, déjalo en "Solo mientras se usa" y abre ROADGUARD al subir al coche.»* | La app funciona al 100 % en conducción con pantalla apagada usando únicamente *When In Use* + Foreground Service iniciado por el usuario. |
| **Cámara (`CAMERA` / `NSCameraUsageDescription`)** | **Opcional** | Exclusivamente al activar **ROAD AI** por primera vez. | *«ROAD AI usa la cámara solo para reconocer señales y peligros en tiempo real dentro de tu teléfono. No grabamos vídeo ni subimos imágenes.»* | Indicador visual permanente en pantalla mientras ROAD AI analiza; liberación inmediata del hardware al pausar o salir. |
| **Micrófono (`RECORD_AUDIO` / `NSMicrophoneUsageDescription`)** | **Opcional** | Solo al pulsar el botón de comando por voz / reporte manos libres. | *«Usamos el micrófono únicamente cuando pulsas hablar para evitar distracciones táctiles al volante.»* | **Prohibida la escucha continua en segundo plano**; cierre inmediato del stream de audio tras finalizar el comando. |
| **Bluetooth / Cercanos (`BLUETOOTH_CONNECT` Android 12+ / BT iOS)** | **Opcional** | Al configurar audio en coche o emparejar perfil vehicular. | *«Permite enviar avisos claros por los altavoces del coche (HFP/A2DP) sin interrumpir llamadas.»* | Prohibido escanear *beacons BLE* de terceros con fines de localización comercial o perfilado. |
| **Notificaciones (`POST_NOTIFICATIONS` Android 13+)** | Necesaria en conducción Android | Antes de iniciar navegación en Android 13+. | *«Necesaria para mantener la alerta activa aunque apagues la pantalla y avisarte en carretera.»* | Solo notificaciones operativas de conducción o seguridad de cuenta; marketing estrictamente opt-in separado. |

---

## 4. Transparencia y Ejercicio de Derechos RGPD / LOPDGDD (ARSULIPO + Portabilidad)

En cumplimiento de los **artículos 13 y 15–22 del RGPD** y los **artículos 11–18 de la LOPDGDD (LO 3/2018)**, ROADGUARD GPS ofrece información por capas y ejercicio autoservicio directamente desde `Ajustes > Privacidad y Mis Datos`, además de canal directo con el Delegado de Protección de Datos (DPD/DPO).

| Derecho | Base legal | Implementación funcional en ROADGUARD GPS | SLA máximo legal |
| :--- | :--- | :--- | :--- |
| **Información por capas** | Art. 13 RGPD / Art. 11 LOPDGDD | 1.ª capa resumida en onboarding y centro de privacidad (responsable, finalidades, base jurídica, no venta de datos, conservación); 2.ª capa completa accesible offline y online en español. | Inmediato (previo a recogida). |
| **Acceso** | Art. 15 RGPD | Vista in-app de categorías de datos vinculadas a la cuenta (si existe), consentimientos vigentes y descarga del paquete completo de datos asociados. | ≤ 1 mes (automatizado in-app en < 24 h). |
| **Rectificación** | Art. 16 RGPD | Edición directa de perfil/correo y favoritos locales desde la app o solicitud al DPD. | Inmediato in-app / ≤ 1 mes. |
| **Supresión («Borrado total»)** | Art. 17 RGPD | Botón **«Borrar todos mis datos locales»** (destruye SQLCipher, claves Keystore y caché en el acto) + **«Eliminar cuenta y datos en servidor»** (revoca tokens, borra perfil, favoritos sincronizados e historial de consentimientos, conservando únicamente lo bloqueado por obligación legal mínima si aplicara, p. ej. facturación). | Borrado local inmediato; backend ≤ 72 h activas y purga de backups en ≤ 30 días. |
| **Limitación del tratamiento** | Art. 18 RGPD | Interruptores granulares para congelar cualquier tratamiento opcional (telemetría anónima, reputación comunitaria, comunicaciones) manteniendo la funcionalidad local. | Inmediato. |
| **Portabilidad** | Art. 20 RGPD / `RF-062` / `RF-078` | Exportación autónoma descargable en formatos abiertos estándar legibles por máquina: **`JSON`** (preferencias, favoritos, registro de consentimientos), **`CSV`** (estadísticas opcionales) + **`GPX 1.1`** (favoritos geográficos y rutas locales si el usuario activó historial). | Inmediato (generación local/descarga cifrada). |
| **Oposición y Retirada de Consentimiento** | Arts. 7.3 y 21 RGPD | Revocación en un toque de cualquier consentimiento opt-in (ROAD AI telemetría si existiera, reportes, inicio automático BT, analítica agregada) con igual facilidad que al otorgarlo. | Inmediato. |

---

## 5. Evaluación de Impacto en Protección de Datos (EIPD / DPIA — Art. 35 RGPD)

### 5.1. Obligatoriedad Preceptiva antes del Lanzamiento

Conforme al **artículo 35.1 y 35.3 del RGPD** y la **lista de tipos de tratamientos que requieren EIPD publicada por la AEPD** (art. 35.4 RGPD), la realización formal de una EIPD **antes de la puesta en producción de ROADGUARD GPS es jurídicamente obligatoria**, dado que concurren múltiples criterios de alto riesgo:

1. **Observación y geolocalización continua/sistemática de personas** en movilidad (criterio expreso de la AEPD y CEPD 01/2020), aun cuando se mitigue procesando localmente.
2. **Uso de nuevas tecnologías e Inteligencia Artificial** en tiempo real (**ROAD AI** y modelos predictivos **ROADGUARD PREDICT**) operando en entornos físicos públicos.
3. **Posible evaluación/puntuación de usuarios** si existiese sistema de confianza/reputación en reportes comunitarios o correlación potencial de eventos espacio-temporales.

### 5.2. Estructura de Control y Matriz de Riesgos de la EIPD

| Riesgo sobre derechos y libertades | Probabilidad / Impacto inicial | Salvaguardas de diseño aplicadas | Riesgo residual |
| :--- | :--- | :--- | :--- |
| **Perfilado de rutinas, domicilio o lugar de trabajo mediante trazas GPS** | Alta / Crítico | Procesamiento 100 % local, sin subida de trayectos por defecto, consultas al servidor por celdas gruesas H3/Geohash, recorte 300–500 m en cualquier métrica agregada opcional. | **Bajo** |
| **Grabación incidental o identificación de terceros (matrículas/rostros en vía pública) vía ROAD AI** | Media / Crítico | Procesamiento exclusivamente en buffer volátil RAM fotograma a fotograma; prohibición de grabación en disco o subida a nube por defecto. | **Muy bajo** |
| **Reidentificación de conductores a través de reportes comunitarios sucesivos** | Media / Alto | Desvinculación de `user_id` en reportes públicos, tokens pseudónimos rotatorios, k-anonimato ($k \ge 5$) y *road-snapping*. | **Bajo** |
| **Exposición física de favoritos personales (Casa/Trabajo) tras robo del dispositivo** | Media / Alto | Cifrado SQLCipher AES-256 con clave en StrongBox/Secure Enclave, exclusión de backups en nube, borrado rápido in-app. | **Bajo** |

> [!IMPORTANT]
> Si en futuras evoluciones del producto (p. ej. una funcionalidad opcional de *dashcam* en la nube o telemetría de aseguradoras) persistiera un **riesgo residual alto** no mitigable adecuadamente, sería obligatoria la **consulta previa a la AEPD** conforme al **artículo 36 del RGPD** antes de activar dicha función.

---

## 6. Auditoría Continua de Seguridad y Privacidad (OWASP MASVS v2.1 / ASVS)

Antes de cada lanzamiento mayor (*Release Candidate*) y mediante auditoría externa anual (*pentesting* caja negra y gris), el sistema debe verificarse frente a **OWASP MASVS v2.1** (clientes Android/iOS) y **OWASP ASVS v4.0.3 Nivel 2** (API y servicios backend).

| Dominio OWASP MASVS v2.1 | Controles verificables en ROADGUARD GPS | Evidencia en CI/CD y Auditoría |
| :--- | :--- | :--- |
| **MASVS-STORAGE** | Favoritos, caché y tokens cifrados con SQLCipher/Keystore/Keychain; cero PII en logs, caché de WebViews, portapapeles o backups del SO (`allowBackup=false`). | Análisis estático (MobSF / Android Lint / SwiftLint), inspección de sistema de archivos en dispositivo rooteado/jailbroken de laboratorio. |
| **MASVS-CRYPTO** | Claves generadas en TEE/StrongBox/Secure Enclave; prohibidos algoritmos obsoletos (MD5, SHA1 para seguridad, ECB, claves hardcodeadas). | Revisión SAST (Semgrep / SonarQube) y auditoría criptográfica. |
| **MASVS-AUTH** | OAuth 2.1 PKCE, JWT TTL ≤ 15 min (EdDSA/ES256), refresh tokens rotatorios con detección de reutilización, re-autenticación al borrar cuenta o exportar datos. | Pruebas de integración y *fuzzing* de tokens/sesiones en API (ASVS V2/V3). |
| **MASVS-NETWORK** | TLS 1.3 obligatorio, *Certificate Pinning* SPKI con respaldo, bloqueo de HTTP en texto plano, protección contra MitM. | Pruebas dinámicas DAST (MITM proxy con Frida/Objection en entorno de laboratorio QA). |
| **MASVS-PLATFORM** | Validación estricta de *Deep Links*, `CarAppService` / CarPlay entitlements, exportación mínima de componentes (`exported=false`), protección contra *tapjacking*. | Pruebas de superficie IPC Android/iOS y revisión de manifiestos (`AndroidManifest.xml`, `Info.plist`). |
| **MASVS-CODE** | Dependencias firmadas y verificadas (SBOM + SCA), ofuscación R8/ProGuard en release, eliminación de símbolos de depuración y flags de test. | Escaneo SCA (Dependabot / Trivy / Grype) con bloqueo de CVEs críticos/altos. |
| **MASVS-RESILIENCE** | Detección de integridad/manipulación básica para proteger integridad de reglas de geo-compliance y pinning (sin bloquear innecesariamente usabilidad legítima fuera de perfiles críticos). | Verificación binaria de compilado release y pruebas de tampering controlado. |
| **MASVS-PRIVACY** | **Privacy Gate:** verificación de cero llamadas de red con `lat/lon` exacta en navegación pasiva, cero escritura de frames ROAD AI en disco, respeto de consentimientos granulares y funcionamiento íntegro de borrado/exportación ARSULIPO. | Pruebas automatizadas de tráfico saliente (*Network Privacy Assert*) en cada *Release Candidate* dentro del pipeline QA (`docs/11_plan_pruebas.md`). |

### Backend — Controles OWASP ASVS v4.0.3 (Nivel 2)
- **Rate limiting y anti-abuso** por IP/token en endpoints de autenticación, ingesta de reportes comunitarios y descarga de mosaicos H3.
- **Validación estricta de esquemas OpenAPI** (rechazo de campos inesperados, límites de tamaño de payload, prevención de SQLi/NoSQLi mediante consultas parametrizadas).
- **Segregación de privilegios y secretos** (vault/KMS en infraestructura, cero credenciales en código ni en contenedores).
- **Plan de respuesta ante brechas de seguridad (Arts. 33–34 RGPD):** detección SIEM, contención, evaluación y notificación a la **AEPD en ≤ 72 horas** desde la constancia de la brecha (y comunicación sin dilación indebida a los afectados si entraña alto riesgo).
