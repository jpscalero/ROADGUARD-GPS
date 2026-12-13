import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";
import { fileURLToPath } from "node:url";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, "..");
const DOCS_DIR = path.join(ROOT_DIR, "docs");
const PROTO_DIR = path.join(ROOT_DIR, "prototype");

const EXPECTED_DOCS = [
  "01_documento_requisitos.md",
  "02_arquitectura_tecnica.md",
  "03_diagrama_modulos.md",
  "04_modelo_datos.md",
  "05_diseno_apis.md",
  "06_comparativa_proveedores.md",
  "07_evaluacion_fuentes_senalizacion.md",
  "08_diseno_ux_ui.md",
  "09_prototipo_pantallas.md",
  "10_plan_desarrollo.md",
  "11_plan_pruebas.md",
  "12_estimacion_costes.md",
  "13_riesgos_tecnicos.md",
  "14_riesgos_legales.md",
  "15_estrategia_privacidad.md",
  "16_estrategia_despliegue.md",
];

function readUtf8(filePath) {
  return fs.readFileSync(filePath, "utf8");
}

test("Documentación obligatoria: existen los 16 documentos docs/01..16 y docs/api/openapi.yaml con contenido no vacío", () => {
  assert.ok(fs.existsSync(DOCS_DIR), `No existe el directorio ${DOCS_DIR}`);

  for (const docName of EXPECTED_DOCS) {
    const fullPath = path.join(DOCS_DIR, docName);
    assert.ok(fs.existsSync(fullPath), `Falta el documento obligatorio: docs/${docName}`);
    const stat = fs.statSync(fullPath);
    assert.ok(stat.size > 0, `El documento docs/${docName} está vacío`);
    const content = readUtf8(fullPath).trim();
    assert.ok(content.length > 200, `El documento docs/${docName} es demasiado corto (${content.length} chars)`);
    assert.match(content, /^#\s+/m, `El documento docs/${docName} debe contener al menos un encabezado Markdown H1`);
  }

  const openApiPath = path.join(DOCS_DIR, "api", "openapi.yaml");
  assert.ok(fs.existsSync(openApiPath), "Falta docs/api/openapi.yaml");
  const openApiContent = readUtf8(openApiPath);
  assert.ok(openApiContent.trim().length > 500, "docs/api/openapi.yaml está vacío o incompleto");
  assert.match(openApiContent, /^openapi:\s*3\.1\.\d+/m, "openapi.yaml debe declarar OpenAPI 3.1.x");
  assert.match(openApiContent, /^paths:\s*$/m, "openapi.yaml debe definir paths");
  assert.match(openApiContent, /^components:\s*$/m, "openapi.yaml debe definir components");
  for (const kind of ["RADAR", "CAMERA", "CONTROL"]) {
    assert.ok(openApiContent.includes(kind), `openapi.yaml debe contemplar explícitamente el tipo ${kind}`);
  }
});

test("Prototipo: existen index.html, styles.css y app.js con tamaño no vacío y JS sintácticamente válido", () => {
  for (const name of ["index.html", "styles.css", "app.js"]) {
    const p = path.join(PROTO_DIR, name);
    assert.ok(fs.existsSync(p), `Falta prototype/${name}`);
    const stat = fs.statSync(p);
    assert.ok(stat.size > 0, `prototype/${name} está vacío`);
  }

  const indexHtml = readUtf8(path.join(PROTO_DIR, "index.html"));
  const appJs = readUtf8(path.join(PROTO_DIR, "app.js"));

  assert.match(indexHtml, /<link\s+rel="stylesheet"\s+href="styles\.css"\s*\/?>/i, "index.html debe enlazar styles.css localmente");
  assert.match(indexHtml, /<script\s+src="app\.js"\s*><\/script>/i, "index.html debe enlazar app.js localmente");

  // Valida que app.js compila sintácticamente sin errores
  assert.doesNotThrow(() => {
    new vm.Script(appJs, { filename: "prototype/app.js" });
  }, "prototype/app.js debe tener sintaxis JavaScript válida");
});

test("Prototipo: cero URLs externas http:// o https:// en index.html, styles.css y app.js", () => {
  const externalUrlRegex = /https?:\/\//gi;

  for (const name of ["index.html", "styles.css", "app.js"]) {
    const content = readUtf8(path.join(PROTO_DIR, name));
    const matches = content.match(externalUrlRegex);
    assert.equal(
      matches,
      null,
      `prototype/${name} no debe contener URLs externas http:// o https://; encontradas: ${JSON.stringify(matches)}`
    );
  }
});

test("Prototipo: existen los 6 perfiles obligatorios en index.html y app.js", () => {
  const indexHtml = readUtf8(path.join(PROTO_DIR, "index.html"));
  const appJs = readUtf8(path.join(PROTO_DIR, "app.js"));
  const requiredProfiles = ["urbano", "convencional", "autovia", "autopista", "nocturno", "personalizado"];

  const selectMatch = indexHtml.match(/<select[^>]*id="globalProfileSelect"[^>]*>([\s\S]*?)<\/select>/i);
  assert.ok(selectMatch, "No se encontró <select id=\"globalProfileSelect\"> en prototype/index.html");

  for (const profile of requiredProfiles) {
    assert.match(
      selectMatch[1],
      new RegExp(`<option\\s+value="${profile}"`, "i"),
      `Falta el perfil "${profile}" en #globalProfileSelect de index.html`
    );
  }

  // En app.js: 5 presets base + "personalizado" en la lista de perfiles de renderSettings
  for (const preset of ["urbano", "convencional", "autovia", "autopista", "nocturno"]) {
    assert.match(
      appJs,
      new RegExp(`\\b${preset}:\\s*\\{`),
      `Falta el preset "${preset}" en PROFILE_PRESETS de app.js`
    );
  }
  assert.match(
    appJs,
    /const\s+profiles\s*=\s*\[\s*"urbano"\s*,\s*"convencional"\s*,\s*"autovia"\s*,\s*"autopista"\s*,\s*"nocturno"\s*,\s*"personalizado"\s*\]/,
    "app.js debe renderizar exactamente los 6 perfiles en renderSettings()"
  );
});

test("Prototipo: soporta los márgenes exactos 0/3/5/10/15 km/h y distancias 100..2000 m + auto", () => {
  const indexHtml = readUtf8(path.join(PROTO_DIR, "index.html"));
  const appJs = readUtf8(path.join(PROTO_DIR, "app.js"));

  assert.match(
    appJs,
    /const\s+margins\s*=\s*\[\s*0\s*,\s*3\s*,\s*5\s*,\s*10\s*,\s*15\s*\]/,
    "app.js debe definir los márgenes exactos [0, 3, 5, 10, 15]"
  );

  const distMatch = appJs.match(/const\s+distances\s*=\s*\[([^\]]+)\]/);
  assert.ok(distMatch, "app.js debe definir const distances = [...]");

  const distTokens = distMatch[1]
    .split(",")
    .map((s) => s.trim().replace(/^"|"$/g, ""));

  assert.ok(distTokens.includes("auto"), 'distances debe incluir el modo "auto"');
  const numericDists = distTokens.filter((d) => d !== "auto").map(Number);
  assert.equal(Math.min(...numericDists), 100, "La distancia mínima configurable debe ser 100 m");
  assert.equal(Math.max(...numericDists), 2000, "La distancia máxima configurable debe ser 2000 m");
  for (const d of numericDists) {
    assert.ok(d >= 100 && d <= 2000, `Distancia fuera de rango [100, 2000]: ${d}`);
  }

  assert.match(
    indexHtml,
    /100[–-]2000\s*m\s+o\s+Auto/i,
    "index.html debe indicar el rango 100–2000 m o Auto en la vista de personalización"
  );
});

test("Prototipo: distinción estricta Cámara de tráfico vs Radar y etiqueta obligatoria de simulación", () => {
  const indexHtml = readUtf8(path.join(PROTO_DIR, "index.html"));
  const appJs = readUtf8(path.join(PROTO_DIR, "app.js"));

  // Etiqueta obligatoria de simulación y prevalencia de señal física
  assert.match(
    indexHtml,
    /SIMULACIÓN DE PROTOTIPO\s*·\s*Datos ficticios/,
    "index.html debe mostrar la etiqueta permanente 'SIMULACIÓN DE PROTOTIPO · Datos ficticios'"
  );
  assert.match(
    indexHtml,
    /art\.\s*18\s*RGC/i,
    "index.html debe incluir referencia explícita al art. 18 RGC"
  );

  // Distinción Cámara vs Radar en UI y lógica
  assert.match(indexHtml, /data-radar-filter="camera"[^>]*>Cámara de tráfico \(No radar\)/);
  for (const radarFilter of ["fixed", "tramo", "fotorojo", "mobile"]) {
    assert.match(indexHtml, new RegExp(`data-radar-filter="${radarFilter}"`), `Falta filtro ${radarFilter} en index.html`);
  }

  assert.match(appJs, /case\s+"camera_traffic":/);
  assert.match(appJs, /Cámara de tráfico DGT \(No mide velocidad\)/);
  assert.match(appJs, /no mide velocidad/i);
  assert.match(appJs, /camera_traffic[\s\S]*CCTV/);
});

test("Prototipo: todos los getElementById y referencias de vistas usados en app.js existen en index.html", () => {
  const indexHtml = readUtf8(path.join(PROTO_DIR, "index.html"));
  const appJs = readUtf8(path.join(PROTO_DIR, "app.js"));

  const htmlIds = new Set(
    [...indexHtml.matchAll(/\bid="([^"]+)"/g)].map((m) => m[1])
  );
  assert.ok(htmlIds.size > 40, `Se esperaban > 40 IDs en index.html, encontrados ${htmlIds.size}`);

  // 1. Literales directos document.getElementById("...")
  const literalGetById = [
    ...appJs.matchAll(/document\.getElementById\(\s*["']([^"']+)["']\s*\)/g),
  ].map((m) => m[1]);

  // 2. IDs pasados por helpers que invocan getElementById(containerId)
  const helperIds = [
    ...appJs.matchAll(/(?:renderArt18Banner|setContainerDisabled)\(\s*["']([^"']+)["']/g),
  ].map((m) => m[1]);

  // 3. Verificar que no haya otras llamadas getElementById con expresiones desconocidas distintas de `containerId`
  const allGetByIdArgs = [
    ...appJs.matchAll(/document\.getElementById\(\s*([^)]+?)\s*\)/g),
  ].map((m) => m[1].trim());
  for (const arg of allGetByIdArgs) {
    const isQuotedLiteral = /^["'][^"']+["']$/.test(arg);
    assert.ok(
      isQuotedLiteral || arg === "containerId",
      `Llamada dinámica inesperada a getElementById(${arg}) en app.js`
    );
  }

  const referencedIds = [...new Set([...literalGetById, ...helperIds])].sort();
  assert.ok(referencedIds.length > 0, "No se detectaron llamadas getElementById en app.js");

  const missingIds = referencedIds.filter((id) => !htmlIds.has(id));
  assert.deepEqual(
    missingIds,
    [],
    `IDs referenciados en app.js que NO existen en index.html: ${missingIds.join(", ")}`
  );

  // 4. Comprobar también integridad de rutas de vistas (data-view / data-goto -> id="view-<name>")
  const viewTargets = new Set([
    ...[...indexHtml.matchAll(/data-view="([^"]+)"/g)].map((m) => m[1]),
    ...[...indexHtml.matchAll(/data-goto="([^"]+)"/g)].map((m) => m[1]),
  ]);
  const missingViews = [...viewTargets].filter((v) => !htmlIds.has(`view-${v}`));
  assert.deepEqual(
    missingViews,
    [],
    `Vistas referenciadas por data-view/data-goto sin sección id="view-..." en index.html: ${missingViews.join(", ")}`
  );
});

test("Prototipo: refleja los 3 planes éticos con precios reales en EUR y cero anuncios o muros en seguridad", () => {
  const appJs = readUtf8(path.join(PROTO_DIR, "app.js"));

  assert.match(appJs, /const\s+SUBSCRIPTION_PLANS\s*=\s*\[/);
  for (const tier of ["FREE", "PREMIUM", "PREMIUM_PLUS"]) {
    assert.match(appJs, new RegExp(`tier:\\s*"${tier}"`), `Falta el plan ${tier} en SUBSCRIPTION_PLANS`);
  }

  for (const priceToken of ["0,00 €", "2,99 €/mes", "24,99 €/año", "5,99 €/mes", "49,99 €/año"]) {
    assert.ok(appJs.includes(priceToken), `Falta el precio real '${priceToken}' en prototype/app.js`);
  }

  for (const vehicleLimitToken of ["1 vehículo", "Hasta 3", "Ilimitados"]) {
    assert.ok(appJs.includes(vehicleLimitToken), `Falta el límite de vehículos '${vehicleLimitToken}' en prototype/app.js`);
  }

  assert.match(appJs, /function\s+renderPlansModalBody\s*\(/);
  assert.match(appJs, /100\s*%\s*Seguridad Vial Gratuita/i);
  assert.match(appJs, /Cero muros de pago en seguridad vial/i);
  assert.match(appJs, /cero publicidad invasiva|0 anuncios invasivos/i);
});
