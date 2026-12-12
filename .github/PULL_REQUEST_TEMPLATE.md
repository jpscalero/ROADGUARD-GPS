## Descripción del cambio

<!-- Resume qué problema resuelve este PR, qué fase (1–6) abarca y qué módulos modifica. -->

### Módulos afectados

- [ ] `docs/` (Especificación, arquitectura, OpenAPI `docs/api/openapi.yaml`)
- [ ] `backend/` (API Python, Trust Engine, DATEX II, enrutamiento, PREDICT)
- [ ] `android/` (`:core-navigation`, `:road-ai`, `:app`, Android Auto)
- [ ] `ios/` (`RoadGuardCore`, `RoadGuardApp`, CarPlay)
- [ ] `prototype/` (Prototipo web interactivo 100 % offline)
- [ ] `tests/` o `.github/`

---

## Checklist de pruebas y validación técnica

> Marca únicamente las comprobaciones ejecutadas realmente en tu entorno o en CI (`.github/workflows/roadguard-ci.yml`).

- [ ] **Tests Python Backend y Corredores Espaciales:** `python -m unittest discover -s tests -p "test_*.py" -v`
- [ ] **Sintaxis JS y Contratos Node:** `node --check prototype/app.js` y `node --test tests/*.mjs`
- [ ] **Contrato OpenAPI 3.1:** `python -c "import yaml; yaml.safe_load(open('docs/api/openapi.yaml', encoding='utf-8'))"`
- [ ] **Android Gradle (JDK 17 + Android SDK):** `cd android && ./gradlew :core-navigation:test :road-ai:test :app:assembleDebug`
- [ ] **iOS Swift Package (macOS / Xcode):** `cd ios && swift test`

---

## Checklist obligatorio de Privacidad, Veracidad y Marco Legal (España)

### 1. Privacidad desde el diseño (RGPD / LOPDGDD)
- [ ] Sin grabación continua ni historial permanente por defecto (almacenamiento de trayectos sujeto a consentimiento explícito).
- [ ] `ROAD AI` ejecuta inferencia **100 % local en dispositivo**, sin subida de vídeo ni fotogramas identificables (matrículas/rostros).
- [ ] Sin exposición de PII, tokens, coordenadas domiciliarias ni secretos en logs, tests o datasets de ejemplo.
- [ ] Mantenimiento de recorte de origen/destino (`±300 m`) en cualquier agregado o telemetría opcional.

### 2. Veracidad y política anti-invención (`RV-01`..`RV-06`)
- [ ] **Prohibido inventar límites (`RV-01`):** si falta `maxspeed` o señal verificada, la UI muestra `--` / `Límite desconocido`.
- [ ] **Sin datos comerciales ficticios (`RV-02`):** gasolineras, carga EV o parkings no inventan precios ni plazas libres sin telemetría real.
- [ ] **Diferenciación estricta `RADAR` vs `CAMERA`:** las cámaras de tráfico/cinturón/OCR ZBE nunca se anuncian ni dibujan como cinemómetros.
- [ ] **Separación epistémica:** elementos `INFERRED` (`ROADGUARD PREDICT`, `ROAD AI`) y `PENDING` mantienen su badge diferenciado frente a `CONFIRMED`.
- [ ] Datos sintéticos o de demostración (`prototype/`, `backend/data/`) claramente etiquetados como tales.

### 3. Cumplimiento normativo vial (España)
- [ ] **Art. 18 RGC (mínima distracción):** bloqueo de teclados, edición compleja y ajustes en movimiento (`> 5 km/h` / `> 10 km/h` según superficie), dianas táctiles `>= 56dp/64dp`, respeto de límites de plantilla Android Auto / CarPlay y aviso visible de que la señalización física prevalece siempre.
- [ ] **Art. 13.6 LTSV:** únicamente avisadores legales de seguridad vial y radares permitidos; prohibida cualquier función de detección activa de frecuencias o inhibición.
- [ ] **Art. 36.23 LO 4/2015:** los reportes comunitarios están limitados a peligros viales; prohibidos reportes de controles policiales de alcohol o drogas.
- [ ] **OBD-II estrictamente solo lectura:** solo PIDs pasivos (`010D`, `010C`, `0105`, `012F`, `0142`), sin comandos de escritura ni borrado de DTC.
