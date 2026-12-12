# Guía de Contribución — ROADGUARD GPS (España)

Gracias por contribuir a **ROADGUARD GPS**. Este proyecto prioriza la **seguridad vial, la veracidad de los datos, la privacidad desde el diseño y el cumplimiento normativo** en España y la Unión Europea. Toda contribución debe respetar sin excepciones las reglas técnicas y jurídicas descritas en este documento.

---

## 1. Flujo de trabajo (*Fork / Branch* → Pull Request → CI)

1. **Bifurcación y rama:** Haz un *fork* (si eres colaborador externo) o crea una rama descriptiva desde `main` o `develop`:
   - `feat/<alcance>-<resumen>` (nueva funcionalidad)
   - `fix/<alcance>-<resumen>` (corrección de error)
   - `docs/<alcance>-<resumen>` (documentación o OpenAPI)
   - `test/<alcance>-<resumen>` (pruebas adicionales)
   - `refactor/<alcance>-<resumen>` (mejora interna sin cambio de contrato)
2. **Cambios acotados:** Mantén cada *Pull Request* (PR) centrada en un objetivo verificable. Si modificas un contrato API, actualiza simultáneamente [docs/api/openapi.yaml](docs/api/openapi.yaml), la implementación en `backend/` y las pruebas en `tests/`.
3. **Revisión e Integración Continua (CI):** Antes de solicitar revisión, verifica que pasan todos los flujos definidos en [.github/workflows/roadguard-ci.yml](.github/workflows/roadguard-ci.yml) y describe explícitamente en la PR qué se ha probado y qué depende de hardware/entorno externo.

---

## 2. Convención de commits (*Conventional Commits*)

Utiliza el formato estándar `<tipo>(<ámbito>): <descripción breve en minúsculas>`:

| Tipo | Uso esperado |
| :--- | :--- |
| `feat` | Nueva capacidad de producto o endpoint |
| `fix` | Corrección de bug funcional o de seguridad |
| `docs` | Cambios en `docs/`, `README.md` o `CONTRIBUTING.md` |
| `test` | Incorporación o mejora de pruebas automatizadas |
| `refactor` | Reestructuración sin alterar comportamiento externo |
| `ci` | Ajustes en `.github/workflows/` o Docker |
| `chore` | Mantenimiento menor de configuración |

**Ámbitos recomendados:** `backend`, `spatial`, `trust`, `routing`, `android`, `road-ai`, `ios`, `prototype`, `docs`, `openapi`, `infra`.

**Ejemplos válidos:**
- `feat(backend): añadir filtrado lateral para vías paralelas en spatial.py`
- `fix(trust): aplicar veto V_gate ante sentido contrario en evaluate_trust`
- `docs(openapi): alinear esquema de confirmaciones con Idempotency-Key`

---

## 3. Invariantes estrictos de ROADGUARD (obligatorios en revisión)

Cualquier PR que incumpla cualquiera de los puntos siguientes será rechazada automáticamente en revisión o por las suites de CI:

1. **Prohibición de invención de límites y disponibilidad (`RV-01` / `RV-02`):**
   - Si una vía o señal no tiene límite verificado, debe exponerse como `SpeedLimitKind.UNKNOWN` y `maxspeed_kmh = null` (nunca inventar `50`/`90`/`120`).
   - En gasolineras, carga eléctrica y aparcamientos sin telemetría en vivo fiable, `fuel_price_eur_l` y `available_spots` deben ser `null` (`"Disponibilidad no confirmada"`).
   - Los datos sintéticos de laboratorio deben etiquetarse explícitamente con `is_demo_reference: true` y `synthetic: true`.
2. **Primacía absoluta de la señal física:**
   - Ninguna alerta digital, salida predictiva (`INFERRED` / `ROADGUARD PREDICT`) ni detección por cámara (`VISUAL_AI` / `ROAD AI`) sustituye a la señalización física de la carretera ni a los agentes.
3. **Diferenciación estricta `RADAR` / `CAMERA` / `CONTROL`:**
   - Prohibido clasificar cámaras CCTV de tráfico o de control de cinturón/móvil como `RADAR` o asignarles `speed_limit_kmh`.
   - Prohibido mezclar controles ZBE/pesaje (`CONTROL`) con cinemómetros.
4. **Bloqueo legal de controles policiales y geo-cumplimiento (`ES` / `FR` / `DE` / `CH`):**
   - Conforme a la **LO 4/2015 (art. 36.23)** y la **LTSV (art. 13.6)**, quedan estrictamente prohibidas en backend, APIs y clientes las categorías o textos comunitarios de controles policiales, de alcoholemia o de drogas (`ALCOHOL_CHECKPOINT`, `DRUG_CHECKPOINT`, `POLICE_CONTROL`), así como cualquier función de detector radioeléctrico o inhibidor de radar.
   - Debe preservarse el comportamiento transfronterizo (`FR` *Zones de danger*, `DE` desactivación StVO § 23 Abs. 1c, `CH` bloqueo y purga SVG Art. 57b).
5. **OBD-II estrictamente solo-lectura:**
   - Prohibido añadir comandos o APIs de escritura, borrado de códigos de fallo (DTC / Modo `04`), control de actuadores (`08`) o flasheo UDS/ECU.
6. **Cero credenciales o secretos en código y configuración:**
   - Prohibido subir contraseñas reales, API keys, claves privadas PEM, tokens JWT reales o archivos `.env` con secretos. Usa siempre variables de entorno y marcadores seguros (`changeme_local_dev`, `${VAR}`).
7. **Privacidad RGPD / LOPDGDD por defecto:**
   - `ROAD AI` procesa fotogramas exclusivamente en memoria local del dispositivo (prohibido grabar o subir vídeo/imágenes al servidor).
   - Toda entidad de usuario debe integrarse en los flujos de exportación (`Art. 15/20 RGPD`) y supresión/anonimización (`Art. 17 RGPD`).
8. **Modelo ético sin muros de pago en seguridad:**
   - Las alertas esenciales de seguridad vial, radares oficiales e incidencias críticas SRTI deben permanecer siempre accesibles en el nivel `FREE` y sin publicidad invasiva.

---

## 4. Comandos locales de verificación antes de abrir PR

Ejecuta desde la raíz del repositorio los siguientes comandos según el alcance modificado:

### Backend Python 3.12, OpenAPI y contratos estructurales
```bash
# 1. Suite completa unitaria y de integración HTTP (29 tests)
python -m unittest discover -s tests -p "test_*.py" -v

# 2. Verificación de contratos de prototipo y entregables
node --test tests/test_prototype_and_contracts.mjs

# 3. Auditoría de secretos, OBD-II solo-lectura, legalidad España e i18n
node --test tests/test_full_roadmap_structure.mjs

# 4. Sintaxis JavaScript del prototipo
node --check prototype/app.js

# 5. Validación YAML del contrato OpenAPI 3.1
python -c "import yaml; yaml.safe_load(open('docs/api/openapi.yaml', encoding='utf-8'))"

# 6. Comprobación CLI del servidor backend
PYTHONPATH=backend python -m roadguard_api.server --help
```

### Android (requiere JDK 17, Android SDK 35 y Gradle 8.11+)
```bash
cd android
gradle :core-navigation:test :road-ai:test :app:assembleDebug
```

### iOS / Swift Package (requiere macOS con Xcode / Swift 5.9+)
```bash
cd ios
swift test
```
