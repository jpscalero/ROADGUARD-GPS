# Guía Rápida de la API (Quickstart) — ROADGUARD GPS

Guía práctica con comandos ejecutables en **`curl`** (Bash/Linux/macOS) y **PowerShell (`Invoke-RestMethod`)** para probar localmente el servidor backend de **ROADGUARD GPS** (`backend/roadguard_api/server.py`).

> **Nota sobre contrato y modos de datos:**
> - Los ejemplos siguientes apuntan al servidor ejecutable local (`backend/roadguard_api/server.py`, biblioteca estándar Python 3.12). El contrato completo de despliegue FastAPI/PostGIS de producción se encuentra en [docs/api/openapi.yaml](api/openapi.yaml).
> - Por defecto, el servidor arranca con el **catálogo sintético controlado de referencia** (`is_demo_reference: true`, `synthetic: true`) sobre un corredor en Madrid (M-30 / A-6 / Chamartín) para ofrecer pruebas 100 % reproducibles sin conexión ni exposición de ubicaciones reales.
> - Con `--real-data` (o `ROADGUARD_REAL_DATA=1`), el módulo [online_sources.py](../backend/roadguard_api/online_sources.py) habilita conectores en línea hacia fuentes abiertas (Nominatim, OSRM público, Overpass/OSM y el feed abierto *Radares Anunciados* con datos de DGT, SCT, DT-GV y ayuntamientos).

---

## 1. Arranque del servidor (Modo Referencia vs. Modo Real)

### 1.1 Modo referencia determinista (sin red, recomendado para desarrollo y QA)

**Linux / macOS (Bash):**
```bash
PYTHONPATH=backend python -m roadguard_api.server \
  --host 127.0.0.1 \
  --port 8000 \
  --db backend/roadguard_dev.sqlite3
```

**Windows (PowerShell):**
```powershell
$env:PYTHONPATH = "backend"
python -m roadguard_api.server --host 127.0.0.1 --port 8000 --db backend/roadguard_dev.sqlite3
```

*(Para iniciar con base de datos vacía sin catálogo sintético, añade `--no-catalog`; para uso efímero en memoria, usa `--db :memory:`.)*

### 1.2 Modo real (`--real-data` con `online_sources.py`)

Activa búsquedas reales en Nominatim (OSM), enrutamiento OSRM público, señales/servicios desde OpenStreetMap/Overpass y sincronización inicial del feed abierto de radares anunciados (degradando de forma segura si alguna fuente externa no responde):

**Linux / macOS (Bash):**
```bash
PYTHONPATH=backend python -m roadguard_api.server \
  --host 127.0.0.1 \
  --port 8000 \
  --db backend/roadguard_real.sqlite3 \
  --real-data
```

**Windows (PowerShell):**
```powershell
$env:PYTHONPATH = "backend"
$env:ROADGUARD_REAL_DATA = "1"
python -m roadguard_api.server --host 127.0.0.1 --port 8000 --db backend/roadguard_real.sqlite3 --real-data
```

---

## 2. Salud, búsqueda sin tildes y señales cercanas (`UNKNOWN` sin invención)

### 2.1 Comprobar estado (`/health`)

```bash
curl -s http://127.0.0.1:8000/health
```

```powershell
Invoke-RestMethod "http://127.0.0.1:8000/health"
```

Respuesta verificada:
```json
{
  "status": "ok",
  "service": "roadguard-api",
  "version": "1.0.0-phase1",
  "timestamp": "2026-12-12T23:06:33Z"
}
```

### 2.2 Búsqueda sin tildes (`GET /v1/search?q=Chamartin`)

El backend normaliza caracteres Unicode (`_fold_text`) de modo que buscar `Chamartin` encuentra registros guardados con tilde (`Chamartín`), incluyendo vías, POIs, regiones y favoritos:

```bash
curl -s "http://127.0.0.1:8000/v1/search?q=Chamartin"
```

```powershell
Invoke-RestMethod "http://127.0.0.1:8000/v1/search?q=Chamartin" | ConvertTo-Json -Depth 5
```

### 2.3 Señales cercanas (`/v1/signs/nearby`) y regla `UNKNOWN`

Devuelve señales del corredor filtrando por rumbo (`bearing`) y desplazamiento lateral (`max_lateral_m`). Cuando una vía o señal carece de límite de velocidad verificado, devuelve `speed_limit_kind: "UNKNOWN"` y `maxspeed_kmh: null` (nunca inventa un límite):

```bash
curl -s "http://127.0.0.1:8000/v1/signs/nearby?lat=40.47300&lon=-3.68210&radius_m=1200&bearing=90&max_lateral_m=150"
```

```powershell
Invoke-RestMethod "http://127.0.0.1:8000/v1/signs/nearby?lat=40.47300&lon=-3.68210&radius_m=1200&bearing=90&max_lateral_m=150" | ConvertTo-Json -Depth 5
```

Extracto de respuesta verificada (`sign-chamartin-unknown-limit`):
```json
{
  "id": "sign-chamartin-unknown-limit",
  "es_sign_code": "ES:S-17",
  "sign_category": "INDICATION",
  "maxspeed_kmh": null,
  "speed_limit_kind": "UNKNOWN",
  "road_way_ref": "Vía interior sin maxspeed (RV-01)",
  "is_demo_reference": true,
  "synthetic": true
}
```

---

## 3. Diferencia estricta `RADAR` vs. `CAMERA` y cumplimiento geo-legal (`ES`, `FR`, `DE`, `CH`)

### 3.1 Separación entre cinemómetros (`RADAR`) y cámaras (`CAMERA`)

**Solo `RADAR`** (filtra automáticamente el radar de sentido contrario 270° y la vía paralela a >35 m):
```bash
curl -s "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=ES&device_category=RADAR"
```

```powershell
Invoke-RestMethod "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=ES&device_category=RADAR" | ConvertTo-Json -Depth 5
```

**Solo `CAMERA`** (devuelve siempre `speed_limit_kmh: null` y finalidad explícita en `camera_purpose_note`):
```bash
curl -s "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=ES&device_category=CAMERA"
```

```powershell
Invoke-RestMethod "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=ES&device_category=CAMERA" | ConvertTo-Json -Depth 5
```

### 3.2 Cumplimiento geo-legal transfronterizo (`country=ES|FR|DE|CH`)

```bash
# España (ES_AVISADOR_LEGAL): avisos legales con coordenadas de catálogo público
curl -s "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=ES"

# Francia (FR_ZONES_DE_DANGER): oculta pin exacto (exact_pin_suppressed: true) y lo reemplaza por zona amplia
curl -s "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=FR"

# Alemania (DE_DISABLED_STVO_23_1C): desactiva alertas de radar (alerts_disabled: true, count: 0)
curl -s "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=DE"

# Suiza (CH_PURGED_SVG_57B): bloqueo estricto + purga de capa de radares (purged: true, count: 0)
curl -s "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=CH"
```

```powershell
foreach ($country in @("ES", "FR", "DE", "CH")) {
    $res = Invoke-RestMethod "http://127.0.0.1:8000/v1/enforcement/nearby?lat=40.46480&lon=-3.69950&radius_m=1500&bearing=90&country=$country"
    [PSCustomObject]@{
        country         = $res.country
        compliance_mode = $res.compliance_mode
        count           = $res.count
        alerts_disabled = $res.alerts_disabled
        purged          = $res.purged
    }
}
```

---

## 4. Rutas comparativas con restricciones, `ROADGUARD PREDICT` y Road Intelligence

### 4.1 Comparativa de rutas (`/v1/routes/compare`) con vehículo de 4,1 m y distintivo ZBE `C`

En el grafo de referencia, un camión de `4.1 m` y `18 t` evita automáticamente el paso urbano con gálibo `3.8 m` y emite avisos en `missing_restriction_warnings` cuando algún tramo carece de atributo de gálibo o límite verificado:

```bash
curl -s -X POST http://127.0.0.1:8000/v1/routes/compare \
  -H "Content-Type: application/json" \
  -d '{
    "origin": { "lat": 40.45100, "lon": -3.73600 },
    "destination": { "lat": 40.47300, "lon": -3.68120 },
    "vehicle": {
      "vehicle_type": "TRUCK",
      "height_m": 4.1,
      "weight_t": 18.0,
      "zbe_badge": "C"
    }
  }'
```

```powershell
$routeBody = @{
    origin      = @{ lat = 40.45100; lon = -3.73600 }
    destination = @{ lat = 40.47300; lon = -3.68120 }
    vehicle     = @{
        vehicle_type = "TRUCK"
        height_m     = 4.1
        weight_t     = 18.0
        zbe_badge    = "C"
    }
} | ConvertTo-Json -Depth 4

Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/routes/compare" -ContentType "application/json" -Body $routeBody | ConvertTo-Json -Depth 6
```

*(Para incluir también la alternativa ecológica `EFFICIENT`, añade `"preferences": { "include_efficient": true }`.)*

### 4.2 `ROADGUARD PREDICT` (`/v1/predict/corridor`)

Analiza curvatura de Menger, pendiente real y contexto de lluvia/vehículo pesado, devolviendo predicciones etiquetadas explícitamente como `source_category: "INFERRED"` e `is_inferred: true`:

```bash
curl -s -X POST http://127.0.0.1:8000/v1/predict/corridor \
  -H "Content-Type: application/json" \
  -d '{
    "origin": { "lat": 40.45100, "lon": -3.73600 },
    "destination": { "lat": 40.47300, "lon": -3.68120 },
    "weather": "RAIN",
    "vehicle": { "vehicle_type": "TRUCK", "weight_t": 18.0 }
  }'
```

```powershell
$predBody = @{
    origin      = @{ lat = 40.45100; lon = -3.73600 }
    destination = @{ lat = 40.47300; lon = -3.68120 }
    weather     = "RAIN"
    vehicle     = @{ vehicle_type = "TRUCK"; weight_t = 18.0 }
} | ConvertTo-Json -Depth 4

Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/predict/corridor" -ContentType "application/json" -Body $predBody | ConvertTo-Json -Depth 5
```

### 4.3 Inspección previa de carretera (`/v1/roads/intelligence`)

```bash
curl -s "http://127.0.0.1:8000/v1/roads/intelligence?lat=40.46600&lon=-3.69400&radius_m=2000"
```

```powershell
Invoke-RestMethod "http://127.0.0.1:8000/v1/roads/intelligence?lat=40.46600&lon=-3.69400&radius_m=2000" | ConvertTo-Json -Depth 5
```

---

## 5. Autenticación JWT, Reportes Idempotentes, SSE, Offline, OBD-II y RGPD

### 5.1 Registro, login y rotación de `refresh_token` (`/v1/auth/*`)

```bash
# Registro (devuelve access_token JWT de 15 min + refresh_token rotatorio)
curl -s -X POST http://127.0.0.1:8000/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"conductor@roadguard.es","password":"PasswordDemo2026!","display_alias":"ConductorES"}'

# Login
curl -s -X POST http://127.0.0.1:8000/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"conductor@roadguard.es","password":"PasswordDemo2026!"}'

# Rotación de refresh_token (reutilizar el token anterior revoca toda la familia con 401)
curl -s -X POST http://127.0.0.1:8000/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d '{"refresh_token":"<REFRESH_TOKEN>"}'
```

```powershell
$reg = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/auth/register" -ContentType "application/json" -Body (@{
    email         = "conductor@roadguard.es"
    password      = "PasswordDemo2026!"
    display_alias = "ConductorES"
} | ConvertTo-Json)

$login = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/auth/login" -ContentType "application/json" -Body (@{
    email    = "conductor@roadguard.es"
    password = "PasswordDemo2026!"
} | ConvertTo-Json)

$refreshed = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/auth/refresh" -ContentType "application/json" -Body (@{
    refresh_token = $login.refresh_token
} | ConvertTo-Json)

$uid = $reg.user_id
```

### 5.2 Reporte comunitario idempotente y bloqueo legal `422`

```bash
# Reporte válido con Idempotency-Key (devuelve HTTP 201 y cálculo Trust Engine)
curl -i -s -X POST http://127.0.0.1:8000/v1/reports \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: quickstart-rep-001" \
  -d '{"user_id":"conductor-qa-1","report_category":"OBSTACLE","lat":40.46500,"lon":-3.69800,"bearing_deg":90,"note_es":"Objeto metálico en arcén"}'

# Bloqueo legal obligatorio (LO 4/2015 art. 36.23) -> HTTP 422 LEGAL_CATEGORY_FORBIDDEN
curl -i -s -X POST http://127.0.0.1:8000/v1/reports \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: quickstart-blk-001" \
  -d '{"user_id":"conductor-qa-1","report_category":"ALCOHOL_CHECKPOINT","lat":40.46500,"lon":-3.69800}'
```

```powershell
$rep = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/reports" `
    -Headers @{ "Idempotency-Key" = "quickstart-rep-001" } `
    -ContentType "application/json" `
    -Body (@{
        user_id         = $uid
        report_category = "OBSTACLE"
        lat             = 40.46500
        lon             = -3.69800
        bearing_deg     = 90
        note_es         = "Objeto metálico en arcén"
    } | ConvertTo-Json)

# Prueba de bloqueo legal (esperado HTTP 422 LEGAL_CATEGORY_FORBIDDEN)
try {
    Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/reports" `
        -Headers @{ "Idempotency-Key" = "quickstart-blk-001" } `
        -ContentType "application/json" `
        -Body (@{ user_id = $uid; report_category = "ALCOHOL_CHECKPOINT"; lat = 40.46500; lon = -3.69800 } | ConvertTo-Json)
} catch {
    $_.ErrorDetails.Message
}
```

### 5.3 Streaming SSE filtrado por `bbox` (`/v1/stream/events`)

El parámetro `once=1` emite los eventos activos del recuadro y cierra limpiamente la respuesta (en cliente real, omite `once=1` para mantener el flujo abierto):

```bash
curl -N "http://127.0.0.1:8000/v1/stream/events?bbox=-3.76,40.44,-3.67,40.49&once=1"
```

```powershell
(Invoke-WebRequest "http://127.0.0.1:8000/v1/stream/events?bbox=-3.76,40.44,-3.67,40.49&once=1").Content
```

Salida SSE verificada:
```text
id: 1
event: report.created
data: {"report_id": "...", "report_category": "OBSTACLE", "lat": 40.465, "lon": -3.698, "confidence_score": 0.801, "published_at": "..."}
```

### 5.4 Descarga offline `gzip` + verificación `SHA-256`

```bash
# Listar regiones y su sha256_checksum esperado
curl -s http://127.0.0.1:8000/v1/offline/regions

# Descargar paquete Madrid y verificar huella SHA-256
curl -s -D - -o es-md.rgpkg.json.gz http://127.0.0.1:8000/v1/offline/regions/ES-MD/download
sha256sum es-md.rgpkg.json.gz
gzip -dc es-md.rgpkg.json.gz | head -c 300
```

```powershell
$regions = Invoke-RestMethod "http://127.0.0.1:8000/v1/offline/regions"
$md = $regions.regions | Where-Object { $_.region_code -eq "ES-MD" }
Invoke-WebRequest "http://127.0.0.1:8000/v1/offline/regions/ES-MD/download" -OutFile "es-md.rgpkg.json.gz"
$actualSha = (Get-FileHash "es-md.rgpkg.json.gz" -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Output "Esperado: $($md.sha256_checksum) | Real: $actualSha | Coincide: $($actualSha -eq $md.sha256_checksum)"
```

### 5.5 OBD-II solo lectura (`/v1/obd/parse`)

```bash
# Lectura válida PID 010D (velocidad = 0x5A -> 90 km/h)
curl -s -X POST http://127.0.0.1:8000/v1/obd/parse \
  -H "Content-Type: application/json" \
  -d '{"command":"010D","raw_frame":"41 0D 5A"}'

# Rechazo obligatorio ante comando de borrado/escritura (Modo 04) -> HTTP 422 OBD_READ_ONLY_VIOLATION
curl -i -s -X POST http://127.0.0.1:8000/v1/obd/parse \
  -H "Content-Type: application/json" \
  -d '{"command":"04","raw_frame":"44"}'
```

```powershell
Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/obd/parse" -ContentType "application/json" -Body '{"command":"010D","raw_frame":"41 0D 5A"}'

try {
    Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/obd/parse" -ContentType "application/json" -Body '{"command":"04","raw_frame":"44"}'
} catch {
    $_.ErrorDetails.Message
}
```

### 5.6 Derechos RGPD: exportación y borrado/anonimización (`/v1/privacy/*`)

```bash
# Exportación portable (Art. 15 y 20 RGPD)
curl -s "http://127.0.0.1:8000/v1/privacy/export?user_id=<USER_ID>"

# Supresión de cuenta y anonimización de aportes (Art. 17 RGPD)
curl -s -X POST http://127.0.0.1:8000/v1/privacy/erase \
  -H "Content-Type: application/json" \
  -d '{"user_id":"<USER_ID>"}'
```

```powershell
Invoke-RestMethod "http://127.0.0.1:8000/v1/privacy/export?user_id=$uid" | ConvertTo-Json -Depth 5
Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8000/v1/privacy/erase" -ContentType "application/json" -Body (@{ user_id = $uid } | ConvertTo-Json)
```
