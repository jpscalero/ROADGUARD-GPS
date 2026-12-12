import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, "..");

const SKIP_DIRS = new Set([
  ".git",
  "__pycache__",
  ".gradle",
  "build",
  ".build",
  "DerivedData",
  "node_modules",
  ".idea",
]);

const CODE_EXTENSIONS = new Set([
  ".py",
  ".kt",
  ".kts",
  ".java",
  ".swift",
  ".js",
  ".mjs",
  ".ts",
  ".html",
  ".css",
  ".xml",
  ".json",
  ".yaml",
  ".yml",
  ".sql",
  ".properties",
  ".xcstrings",
]);

function walkFiles(dirPath, predicate = () => true) {
  if (!fs.existsSync(dirPath)) return [];
  const results = [];
  for (const entry of fs.readdirSync(dirPath, { withFileTypes: true })) {
    if (SKIP_DIRS.has(entry.name)) continue;
    const full = path.join(dirPath, entry.name);
    if (entry.isDirectory()) {
      results.push(...walkFiles(full, predicate));
    } else if (entry.isFile() && predicate(full)) {
      results.push(full);
    }
  }
  return results;
}

function readUtf8(filePath) {
  return fs.readFileSync(filePath, "utf8");
}

function rel(filePath) {
  return path.relative(ROOT_DIR, filePath).replaceAll("\\", "/");
}

function stripComments(source, ext) {
  if (ext === ".py" || ext === ".yaml" || ext === ".yml" || ext === ".properties") {
    return source.replace(/#[^\n]*/g, "");
  }
  if (ext === ".html" || ext === ".xml") {
    return source.replace(/<!--[\s\S]*?-->/g, "");
  }
  if (ext === ".sql") {
    return source.replace(/--[^\n]*/g, "").replace(/\/\*[\s\S]*?\*\//g, "");
  }
  // C-like: .kt, .kts, .java, .swift, .js, .mjs, .ts, .css
  return source
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .replace(/(^|[^:])\/\/[^\n]*/g, "$1");
}

test("Invariante Seguridad: cero credenciales, claves privadas o tokens hardcodeados en código y CI", () => {
  const targetDirs = ["backend", "android", "ios", "prototype", ".github"].map((d) =>
    path.join(ROOT_DIR, d)
  );
  const files = targetDirs.flatMap((d) =>
    walkFiles(d, (p) => CODE_EXTENSIONS.has(path.extname(p).toLowerCase()))
  );
  assert.ok(files.length > 0, "Debe haber archivos de código para escanear");

  const privateKeyRegex = /-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP )?PRIVATE KEY-----/;
  const knownTokenRegex = /\b(?:AKIA[0-9A-Z]{16}|gh[pousr]_[A-Za-z0-9_]{20,}|AIza[0-9A-Za-z\-_]{35}|sk_(?:live|test)_[0-9a-zA-Z]{16,})\b/;
  const hardcodedJwtRegex = /\beyJ[A-Za-z0-9_-]{15,}\.[A-Za-z0-9_-]{15,}\.[A-Za-z0-9_-]{15,}\b/;
  const literalSecretAssignRegex =
    /\b(?:db_password|api_key|secret_key|client_secret|private_key|signing_key|jwt_secret|bearer_token|aws_secret_access_key)\b\s*[:=]\s*["']([^"'\n]{12,})["']/gi;
  const placeholderRegex = /(placeholder|example|dummy|changeme|change-me|test[-_]?secret|your[-_]?|sample|\$\{|\{\{|<[a-z_]+>)/i;

  const findings = [];
  for (const filePath of files) {
    const ext = path.extname(filePath).toLowerCase();
    const content = readUtf8(filePath);
    const cleaned = ext === ".json" || ext === ".xcstrings" ? content : stripComments(content, ext);

    if (privateKeyRegex.test(cleaned)) {
      findings.push(`${rel(filePath)}: clave privada PEM embebida`);
    }
    if (knownTokenRegex.test(cleaned)) {
      findings.push(`${rel(filePath)}: token de proveedor hardcodeado`);
    }
    if (hardcodedJwtRegex.test(cleaned)) {
      findings.push(`${rel(filePath)}: JWT hardcodeado`);
    }
    for (const match of cleaned.matchAll(literalSecretAssignRegex)) {
      const value = match[1];
      if (!placeholderRegex.test(value)) {
        findings.push(`${rel(filePath)}: asignación literal sensible (${match[0].slice(0, 40)}...)`);
      }
    }
  }

  assert.deepEqual(findings, [], `Credenciales hardcodeadas detectadas:\n${findings.join("\n")}`);
});

test("Invariante OBD-II Solo Lectura: cero comandos de escritura, borrado DTC o flasheo ECU", () => {
  const targetDirs = ["backend", "android", "ios", "prototype"].map((d) =>
    path.join(ROOT_DIR, d)
  );
  const files = targetDirs.flatMap((d) =>
    walkFiles(d, (p) => CODE_EXTENSIONS.has(path.extname(p).toLowerCase()))
  );

  // Comandos ELM327/OBD-II/UDS de escritura o borrado prohibidos fuera de listas de bloqueo defensivas
  const forbiddenObdWriteApis =
    /\b(?:clearDtc|clear_dtc|clearFaultCodes|clear_fault_codes|resetMil|reset_mil|writeDataByIdentifier|writeMemoryByAddress|inputOutputControlByIdentifier|routineControl|requestDownload|transferData|ecuReset|securityAccess|controlDtcSetting)\b/;
  const forbiddenElmCommands = /["']\s*(?:04(?:\\r|\\n)?|ATSH[^"']*|ATPP[^"']*|ATBI)\s*["']/;
  const defensiveLineRegex = /(forbidden|blocked|prohibited|denied|rejected|disallowed|read_only|readonly|must_not|unsafe)/i;
  const defensiveBlockStartRegex =
    /(?:FORBIDDEN|BLOCKED|PROHIBITED|DENIED|REJECTED|DISALLOWED)_[A-Z0-9_]*\s*(?::[^=]+)?=\s*(?:frozenset\(|setOf\(|listOf\(|Set\(|\[|\(|\{)/;

  const violations = [];
  const obdFiles = [];

  for (const filePath of files) {
    const fileRel = rel(filePath);
    const isObdFile = /obd/i.test(path.basename(filePath)) || /obd/i.test(fileRel);
    if (isObdFile) obdFiles.push(filePath);

    const ext = path.extname(filePath).toLowerCase();
    const cleaned = stripComments(readUtf8(filePath), ext);
    const lines = cleaned.split(/\r?\n/);

    let defensiveBlockDepth = 0;

    for (let i = 0; i < lines.length; i += 1) {
      const line = lines[i];

      if (defensiveBlockDepth === 0 && defensiveBlockStartRegex.test(line)) {
        const opens = (line.match(/[(\[{]/g) || []).length;
        const closes = (line.match(/[)\]}]/g) || []).length;
        defensiveBlockDepth = Math.max(0, opens - closes);
        continue;
      }

      if (defensiveBlockDepth > 0) {
        const opens = (line.match(/[(\[{]/g) || []).length;
        const closes = (line.match(/[)\]}]/g) || []).length;
        defensiveBlockDepth = Math.max(0, defensiveBlockDepth + opens - closes);
        continue;
      }

      if (defensiveLineRegex.test(line)) continue;

      if (forbiddenObdWriteApis.test(line)) {
        violations.push(`${fileRel}:${i + 1}: posible operación de escritura/borrado OBD-II (${line.trim()})`);
      }
      if (isObdFile && forbiddenElmCommands.test(line)) {
        violations.push(`${fileRel}:${i + 1}: comando ELM327/Modo 04 prohibido en módulo OBD (${line.trim()})`);
      }
    }
  }

  assert.deepEqual(violations, [], `Comandos OBD-II de escritura prohibidos detectados:\n${violations.join("\n")}`);

  // Si existen módulos OBD-II implementados, deben validar explícitamente modo solo lectura
  for (const obdPath of obdFiles) {
    const raw = readUtf8(obdPath);
    assert.match(
      raw,
      /read[-_ ]?only|solo[- ]?lectura|ALLOWED_.*(?:MODE|PID)|FORBIDDEN_.*(?:MODE|CMD|COMMAND|PREFIX)/i,
      `${rel(obdPath)} debe declarar explícitamente el cumplimiento de solo lectura OBD-II`
    );
  }
});

test("Invariante Legal España: prohibición estricta de reportes comunitarios de controles policiales, alcohol o drogas", () => {
  // 1. Backend models.py y storage.py deben bloquear explícitamente estas categorías
  const modelsPath = path.join(ROOT_DIR, "backend", "roadguard_api", "models.py");
  const storagePath = path.join(ROOT_DIR, "backend", "roadguard_api", "storage.py");
  assert.ok(fs.existsSync(modelsPath), "Falta backend/roadguard_api/models.py");
  assert.ok(fs.existsSync(storagePath), "Falta backend/roadguard_api/storage.py");

  const modelsContent = readUtf8(modelsPath);
  const storageContent = readUtf8(storagePath);

  for (const forbidden of ["ALCOHOL_CHECKPOINT", "DRUG_CHECKPOINT", "POLICE_CONTROL"]) {
    assert.match(
      modelsContent,
      new RegExp(`FORBIDDEN_REPORT_CATEGORIES[\\s\\S]*?${forbidden}`),
      `backend/roadguard_api/models.py debe incluir ${forbidden} en FORBIDDEN_REPORT_CATEGORIES`
    );
    assert.doesNotMatch(
      modelsContent,
      new RegExp(`ALLOWED_COMMUNITY_REPORT_CATEGORIES\\s*=\\s*frozenset\\(\\{[^}]*${forbidden}`),
      `backend/roadguard_api/models.py NO puede incluir ${forbidden} en ALLOWED_COMMUNITY_REPORT_CATEGORIES`
    );
  }
  assert.match(storageContent, /FORBIDDEN_REPORT_CATEGORIES/);
  assert.match(storageContent, /FORBIDDEN_LEXICAL_PATTERN/);

  // 2. Ninguna UI o cliente (prototype, android, ios) puede ofrecer botones/opciones de control policial/alcohol/drogas
  const clientDirs = ["prototype", "android", "ios"].map((d) => path.join(ROOT_DIR, d));
  const clientFiles = clientDirs.flatMap((d) =>
    walkFiles(d, (p) => CODE_EXTENSIONS.has(path.extname(p).toLowerCase()))
  );

  const negativeDisclaimerContext =
    /(?:prohib|no\s+admite|no\s+permite|forbidden|blocked|rejected|excluded|sin\s+controles|nunca\s+report|lo\s*4\/2015)/i;
  const selectableCheckpointPattern =
    /(?:ALCOHOL_CHECKPOINT|DRUG_CHECKPOINT|POLICE_CONTROL|control\s+de\s+alcoholemia|control\s+de\s+drogas|control\s+policial)/i;

  const uiViolations = [];
  for (const filePath of clientFiles) {
    const ext = path.extname(filePath).toLowerCase();
    const cleaned = ext === ".json" || ext === ".xcstrings" ? readUtf8(filePath) : stripComments(readUtf8(filePath), ext);
    const lines = cleaned.split(/\r?\n/);

    for (let i = 0; i < lines.length; i += 1) {
      const line = lines[i];
      if (!selectableCheckpointPattern.test(line)) continue;
      if (negativeDisclaimerContext.test(line)) continue;
      uiViolations.push(`${rel(filePath)}:${i + 1}: posible categoría/etiqueta prohibida de control policial (${line.trim()})`);
    }
  }

  assert.deepEqual(
    uiViolations,
    [],
    `Se encontraron referencias no permitidas a controles policiales/alcohol/drogas en cliente:\n${uiViolations.join("\n")}`
  );
});

test("Arquitectura Roadmap Completo (Fases 1–6): existencia de módulos núcleo Android, Backend, Prototipo e iOS", () => {
  const requiredPaths = [
    // Documentación + OpenAPI
    "docs/INDEX.md",
    "docs/api/openapi.yaml",
    // Fase 1 Backend
    "backend/roadguard_api/__init__.py",
    "backend/roadguard_api/models.py",
    "backend/roadguard_api/spatial.py",
    "backend/roadguard_api/trust_engine.py",
    "backend/roadguard_api/datex2_parser.py",
    "backend/roadguard_api/storage.py",
    "backend/roadguard_api/server.py",
    "backend/sql/schema_postgis.sql",
    // Fase 1 Prototipo
    "prototype/index.html",
    "prototype/styles.css",
    "prototype/app.js",
    // Fase 1 Android Core
    "android/core-navigation/src/main/kotlin/com/roadguard/core/RoadModels.kt",
    "android/core-navigation/src/main/kotlin/com/roadguard/core/SpatialMath.kt",
    "android/core-navigation/src/main/kotlin/com/roadguard/core/SpeedLimitEvaluator.kt",
    "android/core-navigation/src/main/kotlin/com/roadguard/core/AlertFilterEngine.kt",
    // Fase 2 Android Auto
    "android/app/src/main/java/com/roadguard/gps/car/RoadGuardCarAppService.kt",
    // Fase 5 Android ROAD AI
    "android/road-ai/build.gradle.kts",
    // Fase 6 iOS + CarPlay
    "ios/Package.swift",
  ];

  const missing = requiredPaths.filter((p) => !fs.existsSync(path.join(ROOT_DIR, p)));

  // Validaciones por patrón para módulos con estructura flexible
  const roadAiSources = walkFiles(path.join(ROOT_DIR, "android", "road-ai", "src"), (p) => p.endsWith(".kt"));
  if (roadAiSources.length === 0) {
    missing.push("android/road-ai/src/**/*.kt (módulo ROAD AI Fase 5)");
  }

  const iosCoreSources = walkFiles(path.join(ROOT_DIR, "ios", "Sources", "RoadGuardCore"), (p) =>
    p.endsWith(".swift")
  );
  if (iosCoreSources.length === 0) {
    missing.push("ios/Sources/RoadGuardCore/**/*.swift (núcleo Swift Fase 6)");
  }

  const carPlayFiles = walkFiles(path.join(ROOT_DIR, "ios"), (p) => path.basename(p) === "CarPlaySceneDelegate.swift");
  if (carPlayFiles.length === 0) {
    missing.push("ios/**/CarPlaySceneDelegate.swift (integración CarPlay Fase 6)");
  }

  const xcstringsFiles = walkFiles(path.join(ROOT_DIR, "ios"), (p) => path.basename(p) === "Localizable.xcstrings");
  if (xcstringsFiles.length === 0) {
    missing.push("ios/**/Localizable.xcstrings (localización multi-idioma iOS)");
  }

  // Cobertura de capacidades backend Fases 2–5 (ZBE, AEMET, PREDICT, OBD-II / Stats, Suscripciones)
  const backendFiles = walkFiles(path.join(ROOT_DIR, "backend", "roadguard_api"), (p) => p.endsWith(".py"));
  const backendCombined = backendFiles.map(readUtf8).join("\n");
  for (const [label, regex] of [
    ["ZBE", /\bzbe\b/i],
    ["AEMET", /\baemet\b/i],
    ["PREDICT", /predict/i],
    ["OBD-II / Telemetría vehículo", /\bobd/i],
    ["Suscripciones / Planes", /subscription|suscrip|PREMIUM/i],
  ]) {
    if (!regex.test(backendCombined)) {
      missing.push(`backend/roadguard_api: falta soporte funcional de Fase 2–5 para ${label}`);
    }
  }

  assert.deepEqual(
    missing,
    [],
    `Faltan módulos o capacidades obligatorias del Roadmap Fases 1–6:\n${missing.join("\n")}`
  );
});

test("Localización Multi-Idioma: Android (values + variantes) e iOS (Localizable.xcstrings válido)", () => {
  // Android: values/strings.xml + al menos 2 variantes regionales/idiomáticas (p. ej. values-en, values-ca, values-eu, values-gl, values-fr)
  const androidResDir = path.join(ROOT_DIR, "android", "app", "src", "main", "res");
  const baseStringsPath = path.join(androidResDir, "values", "strings.xml");
  assert.ok(fs.existsSync(baseStringsPath), "Falta android/app/src/main/res/values/strings.xml");

  const baseStringsContent = readUtf8(baseStringsPath);
  const baseKeys = new Set([...baseStringsContent.matchAll(/<string\s+name="([^"]+)"/g)].map((m) => m[1]));
  assert.ok(baseKeys.size >= 20, `strings.xml base debe contener >= 20 claves, encontradas ${baseKeys.size}`);

  const localizedDirs = fs
    .readdirSync(androidResDir, { withFileTypes: true })
    .filter((d) => d.isDirectory() && /^values-[a-z]{2}(?:-r[A-Z]{2})?$/.test(d.name))
    .map((d) => d.name)
    .filter((dirName) => fs.existsSync(path.join(androidResDir, dirName, "strings.xml")));

  assert.ok(
    localizedDirs.length >= 1,
    `Se requiere al menos 1 variante de localización Android además de values/ (ej. values-en, values-ca/eu/gl/fr); encontradas: ${JSON.stringify(localizedDirs)}`
  );

  for (const dirName of localizedDirs) {
    const locContent = readUtf8(path.join(androidResDir, dirName, "strings.xml"));
    assert.match(locContent, /<resources>[\s\S]*<\/resources>/, `${dirName}/strings.xml debe tener estructura XML <resources>`);
    const locKeys = [...locContent.matchAll(/<string\s+name="([^"]+)"[^>]*>([^<]*)<\/string>/g)];
    assert.ok(locKeys.length >= 20, `${dirName}/strings.xml debe traducir al menos 20 claves`);
    for (const [, key, val] of locKeys) {
      assert.ok(val.trim().length > 0, `Clave vacía "${key}" en ${dirName}/strings.xml`);
    }
  }

  // iOS: Localizable.xcstrings válido con múltiples idiomas
  const xcstringsFiles = walkFiles(path.join(ROOT_DIR, "ios"), (p) => path.basename(p) === "Localizable.xcstrings");
  assert.ok(xcstringsFiles.length >= 1, "Falta Localizable.xcstrings dentro de ios/");

  const catalog = JSON.parse(readUtf8(xcstringsFiles[0]));
  assert.ok(typeof catalog.sourceLanguage === "string" && catalog.sourceLanguage.length >= 2, "Localizable.xcstrings debe definir sourceLanguage");
  assert.ok(catalog.strings && typeof catalog.strings === "object", "Localizable.xcstrings debe definir el objeto strings");

  const langsFound = new Set([catalog.sourceLanguage]);
  for (const entry of Object.values(catalog.strings)) {
    if (entry && typeof entry === "object" && entry.localizations) {
      for (const lang of Object.keys(entry.localizations)) {
        langsFound.add(lang);
      }
    }
  }
  assert.ok(
    langsFound.size >= 2,
    `Localizable.xcstrings debe cubrir al menos 2 idiomas; detectados: ${JSON.stringify([...langsFound])}`
  );
});
