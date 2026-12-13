/* ==========================================================================
   ROADGUARD GPS — Lógica del Prototipo Interactivo (Mercado España DGT)
   Vanilla JS sin dependencias externas · Simulación determinista y reactiva
   ========================================================================== */

(function () {
  "use strict";

  // ------------------------------------------------------------------------
  // 1. Generador de Iconografía Vial Española DGT en SVG puro
  // ------------------------------------------------------------------------
  function getSignSvg(kind, value) {
    switch (kind) {
      case "r301": {
        if (value === null || value === undefined) {
          return `
            <svg viewBox="0 0 64 64" width="60" height="60" role="img" aria-label="Límite de velocidad desconocido">
              <circle cx="32" cy="32" r="27" fill="#1E293B" stroke="#94A3B8" stroke-width="5" stroke-dasharray="7 5"/>
              <text x="32" y="39" text-anchor="middle" font-size="22" font-weight="800" fill="#E2E8F0">--</text>
            </svg>`;
        }
        const fontSize = String(value).length >= 3 ? "21" : "25";
        return `
          <svg viewBox="0 0 64 64" width="60" height="60" role="img" aria-label="Velocidad máxima ${value} kilómetros por hora">
            <circle cx="32" cy="32" r="27" fill="#FFFFFF" stroke="#DC2626" stroke-width="7"/>
            <text x="32" y="40" text-anchor="middle" font-size="${fontSize}" font-weight="900" fill="#0F172A">${value}</text>
          </svg>`;
      }

      case "stop":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Señal R-2 STOP">
            <polygon points="21,5 43,5 59,21 59,43 43,59 21,59 5,43 5,21" fill="#DC2626" stroke="#FFFFFF" stroke-width="3"/>
            <text x="32" y="38" text-anchor="middle" font-size="16" font-weight="900" fill="#FFFFFF" letter-spacing="0.5">STOP</text>
          </svg>`;

      case "yield":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Señal R-1 Ceda el paso">
            <polygon points="6,11 58,11 32,56" fill="#FFFFFF" stroke="#DC2626" stroke-width="6.5" stroke-linejoin="round"/>
          </svg>`;

      case "pedestrian":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Paso de peatones S-13">
            <rect x="6" y="6" width="52" height="52" rx="6" fill="#1D4ED8" stroke="#FFFFFF" stroke-width="2.5"/>
            <polygon points="32,12 52,50 12,50" fill="#FFFFFF"/>
            <circle cx="32" cy="26" r="3" fill="#0F172A"/>
            <path d="M32 30 L32 39 M32 33 L26 37 M32 33 L38 37 M32 39 L27 47 M32 39 L37 47" stroke="#0F172A" stroke-width="2.8" stroke-linecap="round"/>
          </svg>`;

      case "trafficlight":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Semáforo P-3">
            <polygon points="32,7 58,54 6,54" fill="#FFFFFF" stroke="#DC2626" stroke-width="5.5" stroke-linejoin="round"/>
            <rect x="27" y="22" width="10" height="24" rx="3" fill="#0F172A"/>
            <circle cx="32" cy="27" r="3" fill="#EF4444"/>
            <circle cx="32" cy="34" r="3" fill="#F59E0B"/>
            <circle cx="32" cy="41" r="3" fill="#10B981"/>
          </svg>`;

      case "radar_fixed":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Radar fijo de velocidad">
            <rect x="8" y="8" width="48" height="48" rx="12" fill="#7F1D1D" stroke="#F87171" stroke-width="3"/>
            <circle cx="29" cy="34" r="10" fill="#FFFFFF" stroke="#DC2626" stroke-width="3"/>
            <circle cx="29" cy="34" r="4" fill="#0F172A"/>
            <path d="M41 21 A13 13 0 0 1 48 34" fill="none" stroke="#FBBF24" stroke-width="3" stroke-linecap="round"/>
            <path d="M45 15 A19 19 0 0 1 53 34" fill="none" stroke="#FBBF24" stroke-width="2.5" stroke-linecap="round"/>
          </svg>`;

      case "radar_tramo":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Radar de tramo">
            <rect x="6" y="10" width="52" height="44" rx="10" fill="#1E3A8A" stroke="#38BDF8" stroke-width="3"/>
            <path d="M14 44 L14 22 L50 22 L50 44" fill="none" stroke="#FFFFFF" stroke-width="3.5"/>
            <path d="M21 35 L43 35 M38 30 L43 35 L38 40 M26 30 L21 35 L26 40" fill="none" stroke="#22D3EE" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>
          </svg>`;

      case "fotorojo":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Radar de semáforo foto-rojo">
            <rect x="8" y="8" width="48" height="48" rx="12" fill="#991B1B" stroke="#FCA5A5" stroke-width="3"/>
            <rect x="17" y="16" width="14" height="32" rx="4" fill="#0F172A"/>
            <circle cx="24" cy="23" r="4" fill="#EF4444"/>
            <circle cx="24" cy="33" r="3" fill="#475569"/>
            <circle cx="24" cy="41" r="3" fill="#475569"/>
            <rect x="35" y="24" width="13" height="10" rx="2" fill="#FFFFFF"/>
            <circle cx="41" cy="29" r="3" fill="#0F172A"/>
          </svg>`;

      case "radar_mobile":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Posible radar móvil pendiente">
            <circle cx="32" cy="32" r="25" fill="#78350F" stroke="#FBBF24" stroke-width="3.5" stroke-dasharray="6 4"/>
            <circle cx="32" cy="34" r="9" fill="#FFFFFF"/>
            <circle cx="32" cy="34" r="4" fill="#0F172A"/>
            <path d="M22 20 Q32 13 42 20" fill="none" stroke="#FBBF24" stroke-width="3" stroke-linecap="round"/>
          </svg>`;

      case "camera_traffic":
        // Hexágono cian/pizarra SIN ondas ni cifra de velocidad -> Diferenciación estricta
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Cámara de vigilancia de tráfico, no mide velocidad">
            <polygon points="32,5 56,18 56,46 32,59 8,46 8,18" fill="#0C4A6E" stroke="#38BDF8" stroke-width="3"/>
            <rect x="17" y="25" width="21" height="13" rx="3" fill="#E0F2FE"/>
            <polygon points="38,28 48,23 48,41 38,36" fill="#7DD3FC"/>
            <text x="32" y="51" text-anchor="middle" font-size="8.5" font-weight="900" fill="#E0F2FE">CCTV</text>
          </svg>`;

      case "hazard":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Peligro en calzada">
            <polygon points="32,7 58,54 6,54" fill="#FEF08A" stroke="#DC2626" stroke-width="5.5" stroke-linejoin="round"/>
            <rect x="30" y="23" width="4" height="17" rx="2" fill="#0F172A"/>
            <circle cx="32" cy="46" r="2.8" fill="#0F172A"/>
          </svg>`;

      case "predict":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Predicción ROADGUARD PREDICT">
            <polygon points="32,6 58,32 32,58 6,32" fill="#3B0764" stroke="#C4B5FD" stroke-width="3.5"/>
            <circle cx="32" cy="32" r="9" fill="none" stroke="#C4B5FD" stroke-width="2.5"/>
            <circle cx="32" cy="32" r="3.5" fill="#EDE9FE"/>
          </svg>`;

      case "zbe":
        return `
          <svg viewBox="0 0 64 64" width="52" height="52" role="img" aria-label="Zona de Bajas Emisiones R-120">
            <circle cx="32" cy="32" r="26" fill="#FFFFFF" stroke="#DC2626" stroke-width="6"/>
            <rect x="16" y="30" width="22" height="11" rx="3" fill="#0F172A"/>
            <circle cx="21" cy="42" r="3" fill="#0F172A"/>
            <circle cx="33" cy="42" r="3" fill="#0F172A"/>
            <circle cx="44" cy="27" r="2.5" fill="#16A34A"/>
            <circle cx="48" cy="33" r="2" fill="#16A34A"/>
          </svg>`;

      default:
        return "";
    }
  }

  function getManeuverArrowSvg(dir) {
    const paths = {
      straight: '<path d="M24 42 L24 10 M14 20 L24 10 L34 20" fill="none" stroke="currentColor" stroke-width="4.5" stroke-linecap="round" stroke-linejoin="round"/>',
      right: '<path d="M14 42 L14 24 Q14 14 24 14 L38 14 M30 7 L38 14 L30 21" fill="none" stroke="currentColor" stroke-width="4.5" stroke-linecap="round" stroke-linejoin="round"/>',
      roundabout: '<circle cx="24" cy="26" r="10" fill="none" stroke="currentColor" stroke-width="4"/><path d="M24 44 L24 36 M33 21 L42 12 M34 12 L42 12 L42 20" fill="none" stroke="currentColor" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"/>',
      merge: '<path d="M16 42 L16 24 L28 10 M20 12 L28 10 L30 18 M34 42 L34 10" fill="none" stroke="currentColor" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"/>'
    };
    return `<svg viewBox="0 0 48 48" width="40" height="40">${paths[dir] || paths.straight}</svg>`;
  }

  function confidenceBadgeHtml(status) {
    const map = {
      confirmed: { cls: "conf-badge--confirmed", label: "Confirmado" },
      pending: { cls: "conf-badge--pending", label: "Pendiente" },
      inferred: { cls: "conf-badge--inferred", label: "Inferido" },
      unknown: { cls: "conf-badge--unknown", label: "Límite desconocido" }
    };
    const item = map[status] || map.unknown;
    return `<span class="conf-badge ${item.cls}">${item.label}</span>`;
  }

  // ------------------------------------------------------------------------
  // 2. Datos Simulados del Prototipo
  // ------------------------------------------------------------------------
  const PROFILE_PRESETS = {
    urbano: {
      name: "Urbano",
      desc: "Prioriza pasos de peatones S-13, semáforos, foto-rojo, STOP y ZBE a distancia corta.",
      defaultDist: 250,
      margin: 5,
      nightDim: false,
      categories: {
        radar_fixed: { active: true, dist: 250, audio: "tone_if_over" },
        radar_tramo: { active: true, dist: 500, audio: "voice" },
        fotorojo: { active: true, dist: 250, audio: "voice" },
        camera_traffic: { active: true, dist: 100, audio: "silent" },
        stop_yield: { active: true, dist: 250, audio: "voice" },
        pedestrian: { active: true, dist: 250, audio: "voice" },
        trafficlight: { active: true, dist: 250, audio: "tone_if_over" },
        hazard: { active: true, dist: 500, audio: "voice" },
        predict: { active: true, dist: 500, audio: "silent" }
      }
    },
    convencional: {
      name: "Convencional",
      desc: "Refuerza curvas peligrosas, intersecciones STOP/Ceda, travesías y cambios de 90 a 50 km/h.",
      defaultDist: 500,
      margin: 5,
      nightDim: false,
      categories: {
        radar_fixed: { active: true, dist: 500, audio: "voice" },
        radar_tramo: { active: true, dist: 750, audio: "voice" },
        fotorojo: { active: true, dist: 500, audio: "voice" },
        camera_traffic: { active: true, dist: 250, audio: "silent" },
        stop_yield: { active: true, dist: 500, audio: "voice" },
        pedestrian: { active: true, dist: 500, audio: "voice" },
        trafficlight: { active: true, dist: 500, audio: "voice" },
        hazard: { active: true, dist: 750, audio: "voice" },
        predict: { active: true, dist: 750, audio: "silent" }
      }
    },
    autovia: {
      name: "Autovía",
      desc: "Anticipación media-larga para radares fijos, de tramo, incorporaciones y retenciones.",
      defaultDist: 1000,
      margin: 5,
      nightDim: false,
      categories: {
        radar_fixed: { active: true, dist: 1000, audio: "voice" },
        radar_tramo: { active: true, dist: 1000, audio: "voice" },
        fotorojo: { active: true, dist: 500, audio: "voice" },
        camera_traffic: { active: true, dist: 500, audio: "silent" },
        stop_yield: { active: true, dist: 500, audio: "voice" },
        pedestrian: { active: true, dist: 250, audio: "voice" },
        trafficlight: { active: true, dist: 500, audio: "silent" },
        hazard: { active: true, dist: 1000, audio: "voice" },
        predict: { active: true, dist: 1000, audio: "silent" }
      }
    },
    autopista: {
      name: "Autopista",
      desc: "Anticipación extendida hasta 1500 m, radares de tramo largos y áreas de servicio.",
      defaultDist: 1500,
      margin: 10,
      nightDim: false,
      categories: {
        radar_fixed: { active: true, dist: 1500, audio: "voice" },
        radar_tramo: { active: true, dist: 1500, audio: "voice" },
        fotorojo: { active: false, dist: 500, audio: "silent" },
        camera_traffic: { active: false, dist: 500, audio: "silent" },
        stop_yield: { active: true, dist: 500, audio: "voice" },
        pedestrian: { active: false, dist: 250, audio: "silent" },
        trafficlight: { active: false, dist: 500, audio: "silent" },
        hazard: { active: true, dist: 1500, audio: "voice" },
        predict: { active: true, dist: 1500, audio: "silent" }
      }
    },
    nocturno: {
      name: "Nocturno",
      desc: "Modo oscuro con luminancia atenuada y prioridad vocal alta en peligros, curvas y cruces.",
      defaultDist: 1000,
      margin: 3,
      nightDim: true,
      categories: {
        radar_fixed: { active: true, dist: 1000, audio: "voice" },
        radar_tramo: { active: true, dist: 1000, audio: "voice" },
        fotorojo: { active: true, dist: 500, audio: "voice" },
        camera_traffic: { active: true, dist: 250, audio: "silent" },
        stop_yield: { active: true, dist: 750, audio: "voice" },
        pedestrian: { active: true, dist: 500, audio: "voice" },
        trafficlight: { active: true, dist: 500, audio: "voice" },
        hazard: { active: true, dist: 1500, audio: "voice" },
        predict: { active: true, dist: 1000, audio: "silent" }
      }
    }
  };

  const CATEGORY_LABELS = {
    radar_fixed: "Radar fijo de velocidad",
    radar_tramo: "Radar de tramo",
    fotorojo: "Radar de semáforo (Foto-rojo)",
    camera_traffic: "Cámara de tráfico DGT (No mide velocidad)",
    stop_yield: "STOP (R-2) y Ceda el paso (R-1)",
    pedestrian: "Pasos de peatones (S-13 / P-20)",
    trafficlight: "Semáforos (P-3)",
    hazard: "Peligros DGT y Comunidad",
    predict: "Predicciones ROADGUARD PREDICT"
  };

  // Coordenadas normalizadas del corredor simulado en el Canvas (840x360)
  const ROUTE_PATH = [
    { x: 60, y: 300 },
    { x: 145, y: 300 },
    { x: 245, y: 265 },
    { x: 335, y: 215 },
    { x: 430, y: 205 }, // Glorieta
    { x: 525, y: 175 },
    { x: 615, y: 130 },
    { x: 700, y: 95 },
    { x: 790, y: 78 }
  ];

  // 10 hitos paso a paso cubriendo TODOS los eventos exigidos
  const ROUTE_STEPS = [
    {
      id: "step-0",
      short: "1. Inicio Urbano",
      road: "Calle Mayor (Zona 30 · ZBE)",
      maneuver: "Avanza recto hacia Paso de peatones S-13",
      arrow: "straight",
      lanes: [false, true],
      distNext: 180,
      t: 0.03,
      speed: 26,
      limit: 30,
      limitConfidence: "confirmed",
      inTramo: false,
      predictText: "Zona urbana con flujo peatonal frecuente.",
      predictProb: "76%",
      voice: "Inicio de ruta en vía urbana limitada a 30. Las señales físicas prevalecen siempre.",
      alerts: [
        {
          level: 2,
          category: "zbe",
          icon: "zbe",
          title: "Acceso a ZBE Distrito Centro",
          sub: "Evaluado con tu vehículo activo",
          dist: "Activo",
          confidence: "confirmed"
        }
      ]
    },
    {
      id: "step-1",
      short: "2. Peatones",
      road: "Calle Mayor · Tramo escolar",
      maneuver: "Atención a paso de peatones S-13 / P-20",
      arrow: "straight",
      lanes: [false, true],
      distNext: 110,
      t: 0.14,
      speed: 28,
      limit: 30,
      limitConfidence: "confirmed",
      inTramo: false,
      predictText: "Entorno escolar próximo: posible cruce repentino de peatones.",
      predictProb: "84%",
      voice: "A 110 metros, paso de peatones S-13.",
      alerts: [
        {
          level: 2,
          category: "pedestrian",
          icon: "pedestrian",
          title: "Paso de peatones (S-13 / P-20)",
          sub: "Prioridad peatonal absoluta · Vía urbana",
          dist: "110 m",
          confidence: "confirmed"
        }
      ]
    },
    {
      id: "step-2",
      short: "3. Semáforo + Foto-rojo",
      road: "Av. Reyes Católicos (50 km/h)",
      maneuver: "Cruce regulado por semáforo P-3",
      arrow: "straight",
      lanes: [true, true],
      distNext: 160,
      t: 0.25,
      speed: 44,
      limit: 50,
      limitConfidence: "confirmed",
      inTramo: false,
      predictText: "Ciclo semafórico de 45 segundos con retención media.",
      predictProb: "71%",
      voice: "Atención: semáforo con control foto-rojo a 160 metros.",
      alerts: [
        {
          level: 1,
          category: "fotorojo",
          icon: "fotorojo",
          title: "Radar de semáforo (Foto-rojo)",
          sub: "Control de paso en fase roja · Prioridad crítica",
          dist: "160 m",
          confidence: "confirmed"
        },
        {
          level: 2,
          category: "trafficlight",
          icon: "trafficlight",
          title: "Semáforo próximo (P-3)",
          sub: "Prepárate para detenerte con suavidad",
          dist: "160 m",
          confidence: "confirmed"
        }
      ]
    },
    {
      id: "step-3",
      short: "4. STOP R-2",
      road: "C/ Princesa → Enlace",
      maneuver: "Detención obligatoria en STOP R-2 y giro a la derecha",
      arrow: "right",
      lanes: [false, true],
      distNext: 95,
      t: 0.36,
      speed: 32,
      limit: 50,
      limitConfidence: "confirmed",
      inTramo: false,
      predictText: "Intersección con visibilidad lateral reducida.",
      predictProb: "89%",
      voice: "Atención: señal de STOP R-2 a 95 metros. Detención obligatoria antes de girar.",
      alerts: [
        {
          level: 1,
          category: "stop_yield",
          icon: "stop",
          title: "STOP obligatorio (R-2)",
          sub: "Detención completa antes de la línea transversal",
          dist: "95 m",
          confidence: "confirmed"
        }
      ]
    },
    {
      id: "step-4",
      short: "5. Glorieta Ceda",
      road: "Glorieta Puerta de Hierro",
      maneuver: "Ceda el paso R-1 · Toma la 2.ª salida hacia M-30",
      arrow: "roundabout",
      lanes: [true, true],
      distNext: 130,
      t: 0.49,
      speed: 38,
      limit: 40,
      limitConfidence: "confirmed",
      inTramo: false,
      predictText: "Tráfico denso en anillo interior de la glorieta.",
      predictProb: "79%",
      voice: "En 130 metros, Ceda el paso y glorieta, toma la segunda salida.",
      alerts: [
        {
          level: 2,
          category: "stop_yield",
          icon: "yield",
          title: "Ceda el paso (R-1) · Glorieta",
          sub: "Prioridad para vehículos dentro de la glorieta",
          dist: "130 m",
          confidence: "confirmed"
        }
      ]
    },
    {
      id: "step-5",
      short: "6. Cámara DGT",
      road: "Enlace M-30 Norte",
      maneuver: "Continúa hacia ramal de incorporación A-6",
      arrow: "straight",
      lanes: [true, false],
      distNext: 220,
      t: 0.60,
      speed: 74,
      limit: 80,
      limitConfidence: "confirmed",
      inTramo: false,
      predictText: "Cámara de gestión de tráfico DGT; no mide velocidad.",
      predictProb: "64%",
      voice: "Información discreta: cámara de vigilancia de tráfico DGT, no es un radar de velocidad.",
      alerts: [
        {
          level: 4,
          category: "camera_traffic",
          icon: "camera_traffic",
          title: "Cámara de tráfico DGT",
          sub: "Vigilancia / cinturón / gestión · NO mide velocidad",
          dist: "220 m",
          confidence: "confirmed"
        }
      ]
    },
    {
      id: "step-6",
      short: "7. Límite --",
      road: "Ramal secundario sin señalizar",
      maneuver: "Incorporación a Autovía A-6 (carril aceleración)",
      arrow: "merge",
      lanes: [false, true],
      distNext: 340,
      t: 0.71,
      speed: 78,
      limit: null, // LÍMITE DESCONOCIDO EXPLÍCITO
      limitConfidence: "unknown",
      inTramo: false,
      predictText: "Límite no verificado en cartografía; atiende discos físicos.",
      predictProb: "N/A",
      voice: "Límite de velocidad desconocido en este enlace. Atiende la señalización física de la vía.",
      alerts: [
        {
          level: 3,
          category: "radar_fixed",
          icon: "r301",
          iconVal: null,
          title: "Tramo con límite desconocido (--)",
          sub: "ROADGUARD no inventa límites · Prevalece la señal física",
          dist: "Activo",
          confidence: "unknown"
        }
      ]
    },
    {
      id: "step-7",
      short: "8. PREDICT",
      road: "Autovía A-6 · km 9,5",
      maneuver: "Mantente en carriles centrales hacia A Coruña",
      arrow: "straight",
      lanes: [true, true],
      distNext: 650,
      t: 0.80,
      speed: 112,
      limit: 120,
      limitConfidence: "confirmed",
      inTramo: false,
      predictText: "Alta probabilidad de retención puntual en incorporación km 10 (hora punta).",
      predictProb: "82%",
      voice: "Aviso predictivo inferido: retención habitual en la incorporación del kilómetro 10.",
      alerts: [
        {
          level: 4,
          category: "predict",
          icon: "predict",
          title: "ROADGUARD PREDICT: Retención frecuente",
          sub: "Estimación estadística · No confirmada en calzada",
          dist: "550 m",
          confidence: "inferred"
        }
      ]
    },
    {
      id: "step-8",
      short: "9. Radar Fijo",
      road: "Autovía A-6 · km 11,8",
      maneuver: "Sigue por A-6 hacia pórtico de entrada al túnel",
      arrow: "straight",
      lanes: [true, true],
      distNext: 480,
      t: 0.89,
      speed: 126, // Intencionado >120 para probar márgenes 0/3/5/10/15!
      limit: 120,
      limitConfidence: "confirmed",
      inTramo: false,
      predictText: "Velocidad simulada a 126 km/h para demostrar el margen configurable.",
      predictProb: "91%",
      voice: "Radar fijo a 480 metros. Límite máximo 120 kilómetros por hora.",
      alerts: [
        {
          level: 3,
          category: "radar_fixed",
          icon: "radar_fixed",
          title: "Radar fijo DGT · Pórtico km 12",
          sub: "Límite legal 120 km/h · Cinemómetro verificado",
          dist: "480 m",
          confidence: "confirmed"
        }
      ]
    },
    {
      id: "step-9",
      short: "10. Tramo + Peligro",
      road: "Túnel A-6 · Tramo controlado",
      maneuver: "Fin de demostración en salida km 15",
      arrow: "straight",
      lanes: [true, false],
      distNext: 1200,
      t: 0.96,
      speed: 97,
      limit: 100,
      limitConfidence: "confirmed",
      inTramo: true,
      tramoAvg: 97,
      tramoRem: "1,2 km",
      tramoPct: 62,
      predictText: "Tramo controlado por velocidad media hasta salida del túnel.",
      predictProb: "95%",
      voice: "Atención: posible vehículo detenido en arcén dentro del radar de tramo. ¿Sigue ahí?",
      alerts: [
        {
          level: 1,
          category: "hazard",
          icon: "hazard",
          title: "Posible vehículo detenido en arcén",
          sub: "Reporte comunitario · Valida con Sigue ahí / Ya no está",
          dist: "320 m",
          confidence: "pending",
          communityId: "rep-1"
        },
        {
          level: 3,
          category: "radar_tramo",
          icon: "radar_tramo",
          title: "Radar de tramo activo (100 km/h)",
          sub: "Velocidad media calculada: 97 km/h",
          dist: "1,2 km",
          confidence: "confirmed"
        }
      ]
    }
  ];

  const ROUTES_DATA = [
    {
      id: "fast",
      name: "Ruta Más Rápida",
      tag: "Por M-30 + A-6",
      timeMin: 22,
      distanceKm: 18.4,
      tolls: "0,00 €",
      radars: 3,
      zbeRequired: "B",
      confidencePct: 96,
      predictRisk: "Medio (incorporación km 10)",
      desc: "Menor duración estimada combinando vía rápida urbana y autovía."
    },
    {
      id: "safe",
      name: "Ruta Más Segura / Estable",
      tag: "Por Av. Ilustración + A-6",
      timeMin: 25,
      distanceKm: 19.2,
      tolls: "0,00 €",
      radars: 2,
      zbeRequired: "ECO",
      confidencePct: 99,
      predictRisk: "Bajo",
      desc: "Evita cruces complejos con STOP sin visibilidad y prioriza carriles amplios."
    },
    {
      id: "eco",
      name: "Ruta Ecológica / Sin Peajes",
      tag: "Circunvalación exterior M-40",
      timeMin: 27,
      distanceKm: 21.8,
      tolls: "0,00 € (sin peaje)",
      radars: 2,
      zbeRequired: "SIN",
      confidencePct: 97,
      predictRisk: "Bajo",
      desc: "Apta para vehículos sin distintivo ambiental evitando perímetro ZBE central."
    }
  ];

  const RADARS_CATALOG = [
    {
      id: "dev-1",
      type: "fixed",
      icon: "radar_fixed",
      title: "Radar fijo pórtico · A-6 km 12,0",
      limit: "120 km/h",
      confidence: "confirmed",
      note: "Cinemómetro oficial DGT · Verificado"
    },
    {
      id: "dev-2",
      type: "tramo",
      icon: "radar_tramo",
      title: "Radar de tramo Túnel A-6 (2,8 km)",
      limit: "100 km/h",
      confidence: "confirmed",
      note: "Lectura de matrícula inicio/fin y cálculo de velocidad media"
    },
    {
      id: "dev-3",
      type: "fotorojo",
      icon: "fotorojo",
      title: "Foto-rojo Av. Reyes Católicos",
      limit: "50 km/h",
      confidence: "confirmed",
      note: "Control de cruce en fase roja del semáforo"
    },
    {
      id: "dev-4",
      type: "mobile",
      icon: "radar_mobile",
      title: "Posible radar móvil · M-30 km 22",
      limit: "90 km/h",
      confidence: "pending",
      note: "Reporte comunitario hace 9 min (2/3 confirmaciones)"
    },
    {
      id: "dev-5",
      type: "camera",
      icon: "camera_traffic",
      title: "Cámara de tráfico DGT · Enlace M-30",
      limit: "No mide velocidad",
      confidence: "confirmed",
      note: "Vigilancia de fluidez / uso de cinturón y móvil. Icono hexagonal exclusivo para evitar frenazos."
    },
    {
      id: "dev-6",
      type: "camera",
      icon: "camera_traffic",
      title: "Cámara control ZBE · C/ Mayor",
      limit: "No mide velocidad",
      confidence: "confirmed",
      note: "Lectura OCR de distintivo ambiental ZBE; no es cinemómetro."
    }
  ];

  const SIGNALS_CATALOG = [
    { icon: "stop", title: "STOP (R-2)", desc: "Detención obligatoria · C/ Princesa", confidence: "confirmed", source: "Cartografía + DGT" },
    { icon: "yield", title: "Ceda el paso (R-1)", desc: "Entrada Glorieta Puerta de Hierro", confidence: "confirmed", source: "Cartografía OSM validada" },
    { icon: "pedestrian", title: "Paso de peatones (S-13 / P-20)", desc: "Tramo escolar C/ Mayor", confidence: "confirmed", source: "Ayuntamiento / DGT" },
    { icon: "trafficlight", title: "Semáforo (P-3)", desc: "Av. Reyes Católicos", confidence: "confirmed", source: "Cartografía urbana" },
    { icon: "r301", val: null, title: "Límite desconocido (--)", desc: "Ramal secundario sin maxspeed fiable", confidence: "unknown", source: "Sin dato verificado" },
    { icon: "hazard", title: "Obras provisionales (P-18)", desc: "Carril derecho A-6 km 13", confidence: "pending", source: "Comunidad hace 14 min" }
  ];

  const PREDICT_CATALOG = [
    { title: "Retención habitual en incorporación A-6 km 10", prob: "82%", window: "L–V 08:00–09:45", factor: "Histórico de flujo + convergencia 2 carriles" },
    { title: "Densidad escolar en pasos de peatones C/ Mayor", prob: "84%", window: "Días lectivos 08:30–09:15", factor: "Proximidad centro educativo mapeado" },
    { title: "Posible niebla matinal en vaguada km 16", prob: "61%", window: "Madrugada / invierno", factor: "Modelo topográfico + humedad relativa" }
  ];

  const SUBSCRIPTION_PLANS = [
    {
      tier: "FREE",
      title: "Gratis (FREE)",
      monthlyPrice: "0,00 €/mes",
      annualPrice: "0,00 €/año",
      shortPrice: "0,00 €",
      periodHint: "Gratis para siempre · 0 anuncios invasivos · Sin tarjeta",
      vehicleLimit: "1 vehículo",
      features: [
        "100 % alertas de seguridad vial: radares fijos y de tramo oficiales, incidencias SRTI críticas, STOP, Ceda el paso, pasos de peatones y semáforos",
        "Cero anuncios invasivos en arranque y conducción",
        "Navegación turn-by-turn online, Free Drive y audio Bluetooth",
        "Límites R-301 con fuente y estado de confianza (Confirmado / Pendiente / Inferido / --)",
        "Reportes comunitarios (Road Community), caché de ruta activa y ZBE básica (1 vehículo)"
      ]
    },
    {
      tier: "PREMIUM",
      title: "Premium (PREMIUM)",
      monthlyPrice: "2,99 €/mes",
      annualPrice: "24,99 €/año",
      shortPrice: "2,99 €/mes",
      periodHint: "IVA 21 % incl. · Equivalente anual ~2,08 €/mes (-30 % aprox.)",
      vehicleLimit: "Hasta 3 (incl. pesados)",
      features: [
        "Todo lo incluido en FREE (seguridad vial gratuita y 0 anuncios)",
        "Mapas y enrutamiento 100 % offline por provincia y CCAA (verificación SHA-256)",
        "Comparador avanzado de hasta 3 rutas (costes, peajes y optimización eco)",
        "Restricciones de vehículos pesados/camper (gálibo, masa) y ZBE avanzada (hasta 3 vehículos)",
        "Android Auto / CarPlay avanzado, meteorología AEMET completa, Road Stats exportable y resumen PREDICT"
      ]
    },
    {
      tier: "PREMIUM_PLUS",
      title: "Premium Plus (PREMIUM_PLUS)",
      monthlyPrice: "5,99 €/mes",
      annualPrice: "49,99 €/año",
      shortPrice: "5,99 €/mes",
      periodHint: "IVA 21 % incl. · Equivalente anual ~4,17 €/mes (-30 % aprox.)",
      vehicleLimit: "Ilimitados",
      features: [
        "Todo lo incluido en PREMIUM",
        "Perfiles multi-vehículo ilimitados (turismos, motos, campers y flota ligera)",
        "ROADGUARD PREDICT completo en tiempo real y planificación",
        "ROAD AI en vivo (detección visual en dispositivo 100 % local, 0 bytes subidos)",
        "Telemetría OBD-II de solo lectura ampliada"
      ]
    }
  ];

  // ------------------------------------------------------------------------
  // 3. Estado Global de la Aplicación
  // ------------------------------------------------------------------------
  const state = {
    activeView: "home",
    theme: "dark",
    offlineMode: false,
    profile: "urbano",
    speedMargin: 5,
    colorblind: false,
    realVoice: false,
    showPredictWidget: true,
    hapticVisual: true,
    voiceMuted: false,

    // Personalización granular por categoría
    categories: JSON.parse(JSON.stringify(PROFILE_PRESETS.urbano.categories)),

    // Simulador de ruta
    stepIndex: 0,
    playing: false,
    playSpeedMult: 1,
    manualSpeedOverride: 0, // Inicia estacionado (0 km/h) hasta pulsar Reproducir o ajustar velocidad
    selectedRouteId: "fast",
    radarFilter: "all",

    // Mapa Canvas (zoom/pan)
    mapZoom: 1.0,
    mapOffsetX: 0,
    mapOffsetY: 0,
    mapFollow: true,
    inspectedPointIdx: null,

    // Vehículos
    activeVehicleId: "v-eco",
    vehicles: [
      { id: "v-eco", name: "Turismo Híbrido", type: "Turismo", sticker: "ECO", dims: "4,4m · < 3,5t", maxHighway: 120 },
      { id: "v-c", name: "Motocicleta Urbana", type: "Motocicleta", sticker: "C", dims: "2,1m · < 3,5t", maxHighway: 120 },
      { id: "v-b", name: "Furgoneta Reparto", type: "Furgoneta", sticker: "B", dims: "5,2m · 2,4m alto", maxHighway: 100 },
      { id: "v-sin", name: "Turismo Clásico 1998", type: "Turismo", sticker: "SIN", dims: "4,2m · Sin etiqueta", maxHighway: 120 }
    ],

    // Reportes comunitarios dinámicos
    reports: [
      { id: "rep-1", title: "Vehículo detenido en arcén", loc: "Túnel A-6 km 14,2", age: "hace 4 min", votes: 2, needed: 3, confidence: "pending", icon: "hazard" },
      { id: "rep-2", title: "Posible radar móvil", loc: "M-30 km 22 sentido Norte", age: "hace 9 min", votes: 2, needed: 3, confidence: "pending", icon: "radar_mobile" },
      { id: "rep-3", title: "Obras y estrechamiento carril derecho", loc: "A-6 km 13,0", age: "hace 21 min", votes: 4, needed: 3, confidence: "confirmed", icon: "hazard" }
    ],

    // Mapas offline
    regions: [
      { id: "reg-mad", name: "Comunidad de Madrid", sizeMb: 680, version: "2026.04", status: "downloaded", progress: 100 },
      { id: "reg-cyl", name: "Castilla y León", sizeMb: 740, version: "2026.04", status: "downloaded", progress: 100 },
      { id: "reg-cat", name: "Cataluña", sizeMb: 790, version: "2026.04", status: "available", progress: 0 },
      { id: "reg-and", name: "Andalucía", sizeMb: 860, version: "2026.04", status: "available", progress: 0 },
      { id: "reg-val", name: "Comunidad Valenciana", sizeMb: 540, version: "2026.04", status: "available", progress: 0 },
      { id: "reg-pv", name: "País Vasco", sizeMb: 310, version: "2026.04", status: "available", progress: 0 }
    ],

    // ROAD AI visión conceptual (Fase 5) y Suscripción ética simulada
    roadAiVisionMode: "idle",
    lang: "es-ES",
    subscriptionTier: "FREE",
    billingPeriod: "MONTHLY",

    // Privacidad
    privacy: {
      localOnly: true,
      ephemeral: false,
      telemetry: false,
      fuzzing: true
    }
  };

  let simTimer = null;
  let lastSpokenKey = "";

  // ------------------------------------------------------------------------
  // 4. Utilidades de Estado, Cálculo de Velocidad y Art. 18 RGC
  // ------------------------------------------------------------------------
  function getCurrentStep() {
    return ROUTE_STEPS[state.stepIndex] || ROUTE_STEPS[0];
  }

  function getCurrentSpeed() {
    if (state.manualSpeedOverride !== null) {
      return state.manualSpeedOverride;
    }
    return getCurrentStep().speed;
  }

  function isMovingArt18Locked() {
    return getCurrentSpeed() > 5;
  }

  function getActiveVehicle() {
    return state.vehicles.find((v) => v.id === state.activeVehicleId) || state.vehicles[0];
  }

  function computeEffectiveDistance(distSetting, speedKmh) {
    if (distSetting !== "auto") return Number(distSetting);
    const vMs = speedKmh / 3.6;
    const raw = Math.round(vMs * 18);
    return Math.max(150, Math.min(2000, raw));
  }

  function stickerRank(sticker) {
    const ranks = { "0": 4, ECO: 3, C: 2, B: 1, SIN: 0 };
    return ranks[sticker] ?? 0;
  }

  function isZbeCompatible(vehicleSticker, requiredSticker) {
    return stickerRank(vehicleSticker) >= stickerRank(requiredSticker);
  }

  function speakText(text) {
    if (state.voiceMuted || !state.realVoice) return;
    if (!("speechSynthesis" in window)) return;
    if (lastSpokenKey === text) return;
    lastSpokenKey = text;
    try {
      window.speechSynthesis.cancel();
      const utter = new SpeechSynthesisUtterance(text);
      utter.lang = "es-ES";
      utter.rate = 1.05;
      window.speechSynthesis.speak(utter);
    } catch (_) {
      // Silencio seguro si el entorno restringe TTS
    }
  }

  // ------------------------------------------------------------------------
  // 5. Renderizado Global y Navegación entre Pantallas
  // ------------------------------------------------------------------------
  function switchView(viewId) {
    state.activeView = viewId;
    document.querySelectorAll(".view-panel").forEach((el) => {
      el.classList.toggle("is-active", el.id === `view-${viewId}`);
    });
    document.querySelectorAll(".nav-item").forEach((btn) => {
      const active = btn.dataset.view === viewId;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-selected", active ? "true" : "false");
    });
    renderActiveView();
  }

  const LANG_PACKS = {
    "es-ES": {
      proto: "SIMULACIÓN DE PROTOTIPO · Datos ficticios",
      legal: "Las señales físicas y las indicaciones de los agentes prevalecen siempre (art. 18 RGC).",
      headline: "Inicio · Copiloto Técnico ROADGUARD",
      subtitle: "Planifica tu ruta con transparencia de confianza, compatibilidad ZBE y cero distracciones.",
      startBtn: "Iniciar Simulación en HUD"
    },
    en: {
      proto: "PROTOTYPE SIMULATION · Demo data (en)",
      legal: "Physical road signs and traffic officers always prevail (Art. 18 RGC).",
      headline: "Home · ROADGUARD Technical Co-Pilot",
      subtitle: "Plan routes with confidence transparency, LEZ compatibility, and zero driver distraction.",
      startBtn: "Start HUD Simulation"
    },
    ca: {
      proto: "SIMULACIÓ DE PROTOTIP · Etiqueta demostrativa (ca)",
      legal: "Els senyals físics i les indicacions dels agents prevalen sempre (art. 18 RGC).",
      headline: "Inici · Copilot Tècnic ROADGUARD",
      subtitle: "Planifica la ruta amb transparència de confiança, compatibilitat ZBE i zero distraccions.",
      startBtn: "Iniciar Simulació al HUD"
    },
    eu: {
      proto: "PROTOTIPOAREN SIMULAZIOA · Erakustaldi-etiketa (eu)",
      legal: "Bideko seinale fisikoek eta agenteen jarraibideek dute beti lehentasuna (18. art. RGC).",
      headline: "Hasiera · ROADGUARD Kopilotu Teknikoa",
      subtitle: "Planifikatu ibilbidea konfiantza-gardentasunarekin, ZBE bateragarritasunarekin eta distrakziorik gabe.",
      startBtn: "Hasi HUD Simulazioa"
    },
    gl: {
      proto: "SIMULACIÓN DE PROTOTIPO · Etiqueta demostrativa (gl)",
      legal: "Os sinais físicos e as indicacións dos axentes prevalecen sempre (art. 18 RGC).",
      headline: "Inicio · Copiloto Técnico ROADGUARD",
      subtitle: "Planifica a túa ruta con transparencia de confianza, compatibilidade ZBE e cero distraccións.",
      startBtn: "Iniciar Simulación no HUD"
    }
  };

  function updateGlobalChrome() {
    const html = document.documentElement;
    html.setAttribute("data-theme", state.theme);
    html.setAttribute("data-night-dim", state.profile === "nocturno" ? "true" : "false");
    html.setAttribute("data-colorblind", state.colorblind ? "true" : "false");
    html.setAttribute("lang", state.lang);

    const lp = LANG_PACKS[state.lang] || LANG_PACKS["es-ES"];
    document.getElementById("protoBannerBadge").textContent = lp.proto;
    document.getElementById("legalBannerNotice").textContent = lp.legal;
    document.getElementById("homeHeadline").textContent = lp.headline;
    document.getElementById("homeSubtitle").textContent = lp.subtitle;
    document.getElementById("homeStartHudBtn").textContent = lp.startBtn;
    document.getElementById("globalLangSelect").value = state.lang;

    const themeBtn = document.getElementById("themeToggleBtn");
    const themeLabel = document.getElementById("themeToggleLabel");
    themeLabel.textContent = state.theme === "dark" ? "Modo Oscuro" : "Modo Claro Alto Contraste";
    themeBtn.setAttribute("aria-pressed", state.theme === "light" ? "true" : "false");

    const offBtn = document.getElementById("offlineToggleBtn");
    const offLabel = document.getElementById("offlineToggleLabel");
    offLabel.textContent = state.offlineMode ? "Modo Offline" : "En línea";
    offBtn.setAttribute("aria-pressed", state.offlineMode ? "true" : "false");

    document.getElementById("globalProfileSelect").value = state.profile;

    const speed = getCurrentSpeed();
    const locked = isMovingArt18Locked();
    const pill = document.getElementById("art18StatusPill");
    if (locked) {
      pill.className = "art18-pill art18-pill--moving";
      pill.textContent = `En marcha (${speed} km/h) · Bloqueo Art. 18 activo`;
    } else {
      pill.className = "art18-pill art18-pill--parked";
      pill.textContent = `Estacionado (${speed} km/h) · Edición libre`;
    }

    const veh = getActiveVehicle();
    document.getElementById("sidebarVehicleSummary").textContent = `${veh.type} · Etiqueta ${veh.sticker}`;
    document.getElementById("sidebarMarginSummary").textContent = `Margen aviso: +${state.speedMargin} km/h`;
    document.getElementById("sidebarSyncSummary").textContent =
      (state.offlineMode ? "Offline · Mapas locales" : "En línea · Datos simulados") +
      ` · Plan ${state.subscriptionTier}`;
  }

  function renderArt18Banner(containerId, message) {
    const el = document.getElementById(containerId);
    if (!el) return;
    if (!isMovingArt18Locked()) {
      el.classList.add("is-hidden");
      el.innerHTML = "";
      return;
    }
    el.classList.remove("is-hidden");
    el.innerHTML = `
      <div>
        <strong>Bloqueo preventivo Art. 18 RGC (velocidad simulada: ${getCurrentSpeed()} km/h):</strong>
        ${message}
      </div>
      <div class="btn-row">
        <button type="button" class="btn-secondary btn-sm" data-stop-vehicle="true">Detener vehículo (0 km/h)</button>
        <button type="button" class="btn-primary btn-sm" data-goto="hud">Ir a Navegación HUD</button>
      </div>
    `;
  }

  function setContainerDisabled(containerId, disabled) {
    const el = document.getElementById(containerId);
    if (!el) return;
    el.querySelectorAll("input, select, button[type='submit'], .profile-pills button, .margin-pills button, .offline-action-btn, .veh-select-btn").forEach((ctrl) => {
      ctrl.disabled = disabled;
    });
  }

  // ------------------------------------------------------------------------
  // 6. Renderizado de cada Pantalla
  // ------------------------------------------------------------------------
  function renderHome() {
    const veh = getActiveVehicle();
    document.getElementById("homeVehicleName").textContent = veh.name;
    document.getElementById("homeVehicleBadges").innerHTML = `
      <span class="conf-badge conf-badge--confirmed">Etiqueta DGT: ${veh.sticker}</span>
      <span class="meta-chip">${veh.dims}</span>
    `;

    const profileObj = PROFILE_PRESETS[state.profile];
    document.getElementById("homeProfileName").textContent = profileObj ? profileObj.name : "Personalizado";
    document.getElementById("homeProfileDesc").textContent = profileObj
      ? profileObj.desc
      : "Configuración personalizada por categoría de alerta, distancia y margen.";
    document.getElementById("homeMarginChip").textContent = `Margen: +${state.speedMargin} km/h`;

    const downloaded = state.regions.filter((r) => r.status === "downloaded");
    document.getElementById("homeOfflineSummary").textContent = `${downloaded.length} regiones descargadas`;
    document.getElementById("homeConnectivityBadge").innerHTML = state.offlineMode
      ? `<span class="conf-badge conf-badge--pending">Modo Offline activo</span><span class="meta-chip">Sin reportes en vivo</span>`
      : `<span class="conf-badge conf-badge--confirmed">En línea</span><span class="meta-chip">Base simulada 2026</span>`;
  }

  function renderHud() {
    const step = getCurrentStep();
    const speed = getCurrentSpeed();

    // Maniobra superior
    document.getElementById("hudManeuverArrow").innerHTML = getManeuverArrowSvg(step.arrow);
    document.getElementById("hudManeuverDist").textContent = step.distNext >= 1000
      ? `${(step.distNext / 1000).toFixed(1).replace(".", ",")} km`
      : `${step.distNext} m`;
    document.getElementById("hudManeuverStreet").textContent = `${step.road} · ${step.maneuver}`;
    document.getElementById("hudLanes").innerHTML = step.lanes
      .map((active) => `<span class="lane-box ${active ? "is-active" : ""}">↑</span>`)
      .join("");

    // Velocímetro y disco R-301
    document.getElementById("hudSpeedValue").textContent = speed;
    document.getElementById("manualSpeedSlider").value = speed;
    document.getElementById("manualSpeedReadout").textContent = speed;

    document.getElementById("hudLimitSignSlot").innerHTML = getSignSvg("r301", step.limit);
    const limitConfEl = document.getElementById("hudLimitConfidence");
    limitConfEl.className = "conf-badge " + (
      step.limitConfidence === "confirmed" ? "conf-badge--confirmed"
        : step.limitConfidence === "pending" ? "conf-badge--pending"
        : step.limitConfidence === "inferred" ? "conf-badge--inferred"
        : "conf-badge--unknown"
    );
    limitConfEl.textContent = step.limit === null ? "Límite desconocido" : "Confirmado";
    document.getElementById("hudMarginNote").textContent = `Margen aviso: +${state.speedMargin} km/h`;

    const cluster = document.getElementById("speedCluster");
    const deltaEl = document.getElementById("hudSpeedDelta");
    if (step.limit === null) {
      cluster.classList.remove("is-overspeed");
      deltaEl.textContent = "Sin límite verificado (no se inventa cifra)";
    } else {
      const threshold = step.limit + state.speedMargin;
      if (speed > threshold) {
        cluster.classList.add("is-overspeed");
        deltaEl.textContent = `Exceso +${speed - step.limit} km/h (umbral +${state.speedMargin})`;
      } else if (speed > step.limit) {
        cluster.classList.remove("is-overspeed");
        deltaEl.textContent = `Dentro del margen (+${speed - step.limit} / +${state.speedMargin} km/h)`;
      } else if (speed === 0) {
        cluster.classList.remove("is-overspeed");
        deltaEl.textContent = "Vehículo detenido";
      } else {
        cluster.classList.remove("is-overspeed");
        deltaEl.textContent = `Velocidad legal (límite ${step.limit} km/h)`;
      }
    }

    // Radar de tramo
    const tramoCard = document.getElementById("hudTramoCard");
    const tramoCfg = state.categories.radar_tramo;
    if (step.inTramo && tramoCfg.active) {
      tramoCard.classList.remove("is-hidden");
      document.getElementById("tramoAvgSpeed").textContent = step.tramoAvg;
      document.getElementById("tramoLimitVal").textContent = step.limit;
      document.getElementById("tramoRemaining").textContent = `Restan ${step.tramoRem}`;
      document.getElementById("tramoProgressFill").style.width = `${step.tramoPct}%`;
    } else {
      tramoCard.classList.add("is-hidden");
    }

    // Pila de alertas filtrada por Personalización y limitada a máximo 2
    const stackEl = document.getElementById("hudAlertsStack");
    const activeAlerts = step.alerts.filter((a) => {
      if (a.category === "zbe") return true;
      const cfg = state.categories[a.category];
      return cfg ? cfg.active : true;
    }).slice(0, 2);

    if (activeAlerts.length === 0) {
      stackEl.innerHTML = `
        <div class="hud-alert-card hud-alert-card--lvl4">
          <div class="hud-alert-card__body">
            <div class="hud-alert-card__title">Sin alertas activas según tus filtros</div>
            <div class="hud-alert-card__sub">Las señales físicas siguen prevaleciendo siempre.</div>
          </div>
        </div>
      `;
    } else {
      stackEl.innerHTML = activeAlerts.map((al) => {
        const cfg = state.categories[al.category];
        const effDist = cfg ? `${computeEffectiveDistance(cfg.dist, speed)} m (aviso)` : "";
        let title = al.title;
        let conf = al.confidence;
        if (al.communityId) {
          const rep = state.reports.find((r) => r.id === al.communityId);
          if (rep) conf = rep.confidence;
        }
        const pulse = al.level === 1 && state.hapticVisual ? "pulse-visual" : "";
        return `
          <article class="hud-alert-card hud-alert-card--lvl${al.level} ${pulse}">
            <div class="hud-alert-card__icon">${getSignSvg(al.icon, al.iconVal)}</div>
            <div class="hud-alert-card__body">
              <div class="hud-alert-card__top">
                <span class="level-pill">Nivel ${al.level}</span>
                ${confidenceBadgeHtml(conf)}
                ${effDist ? `<span class="meta-chip">Alcance: ${effDist}</span>` : ""}
              </div>
              <div class="hud-alert-card__title">${title}</div>
              <div class="hud-alert-card__sub">${al.sub}</div>
            </div>
            <div class="hud-alert-card__dist tabular">${al.dist}</div>
          </article>
        `;
      }).join("");
    }

    // Widget PREDICT
    const predictEl = document.getElementById("hudPredictWidget");
    predictEl.classList.toggle("is-hidden", !state.showPredictWidget);
    document.getElementById("hudPredictProb").textContent = `Prob. ${step.predictProb}`;
    document.getElementById("hudPredictText").textContent = step.predictText;

    // Subtítulo voz y TTS
    const muteBtn = document.getElementById("hudMuteVoiceBtn");
    document.getElementById("hudMuteVoiceLabel").textContent = state.voiceMuted ? "Activar voz" : "Silenciar voz";
    muteBtn.setAttribute("aria-pressed", state.voiceMuted ? "true" : "false");
    document.getElementById("voiceSubtitleText").textContent = state.voiceMuted
      ? `[Voz silenciada] Subtítulo accesible: ${step.voice}`
      : step.voice;
    if (state.playing) speakText(step.voice);

    // Offline overlay en mapa
    document.getElementById("mapOfflineTag").classList.toggle("is-hidden", !state.offlineMode);

    // Timeline interactivo
    document.getElementById("simTimeline").innerHTML = ROUTE_STEPS.map((st, idx) => `
      <button type="button" class="timeline-step ${idx === state.stepIndex ? "is-current" : ""}" data-step-idx="${idx}">
        ${st.short}
      </button>
    `).join("");

    // Botón Play/Pause
    document.getElementById("simPlayPauseBtn").textContent = state.playing ? "⏸ Pausar ruta" : "▶ Reproducir ruta";

    // Telemetría OBD-II de solo lectura (Modo Demo)
    const rpm = speed === 0 ? 810 : Math.min(4200, Math.round(900 + speed * 21));
    const temp = speed === 0 ? 86 : Math.min(92, 87 + Math.round(speed / 35));
    const fuel = speed === 0 ? "0,6 L/h" : `${(4.1 + (speed / 32)).toFixed(1).replace(".", ",")} L/100km`;
    document.getElementById("obdRpmVal").textContent = String(rpm);
    document.getElementById("obdTempVal").textContent = `${temp} °C`;
    document.getElementById("obdVoltVal").textContent = speed === 0 ? "12,6 V" : "14,2 V";
    document.getElementById("obdFuelVal").textContent = fuel;

    drawVectorMap();
  }

  // ------------------------------------------------------------------------
  // 7. Dibujo del Mapa Vectorial Interactivo en HTML5 Canvas
  // ------------------------------------------------------------------------
  function interpolateOnRoute(t) {
    const totalSegs = ROUTE_PATH.length - 1;
    const scaled = Math.max(0, Math.min(1, t)) * totalSegs;
    const idx = Math.min(totalSegs - 1, Math.floor(scaled));
    const localT = scaled - idx;
    const p1 = ROUTE_PATH[idx];
    const p2 = ROUTE_PATH[idx + 1];
    const x = p1.x + (p2.x - p1.x) * localT;
    const y = p1.y + (p2.y - p1.y) * localT;
    const angle = Math.atan2(p2.y - p1.y, p2.x - p1.x);
    return { x, y, angle };
  }

  function drawRoundedRect(ctx, x, y, w, h, r) {
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.lineTo(x + w - r, y);
    ctx.quadraticCurveTo(x + w, y, x + w, y + r);
    ctx.lineTo(x + w, y + h - r);
    ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
    ctx.lineTo(x + r, y + h);
    ctx.quadraticCurveTo(x, y + h, x, y + h - r);
    ctx.lineTo(x, y + r);
    ctx.quadraticCurveTo(x, y, x + r, y);
    ctx.closePath();
  }

  function drawVectorMap() {
    const canvas = document.getElementById("routeMapCanvas");
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    const w = canvas.width;
    const h = canvas.height;
    const isLight = state.theme === "light";

    ctx.clearRect(0, 0, w, h);

    // Fondo
    ctx.fillStyle = isLight ? "#E9EFF6" : "#0E141D";
    ctx.fillRect(0, 0, w, h);

    ctx.save();

    // Auto-centrado sutil o pan manual
    const step = getCurrentStep();
    const vehPos = interpolateOnRoute(step.t);
    if (state.mapFollow) {
      const targetOffsetX = (w / 2 - vehPos.x * state.mapZoom) * 0.28;
      const targetOffsetY = (h / 2 - vehPos.y * state.mapZoom) * 0.28;
      state.mapOffsetX = targetOffsetX;
      state.mapOffsetY = targetOffsetY;
    }

    ctx.translate(state.mapOffsetX, state.mapOffsetY);
    ctx.scale(state.mapZoom, state.mapZoom);

    // Retícula cartográfica discreta
    ctx.strokeStyle = isLight ? "rgba(51,65,85,0.08)" : "rgba(148,163,184,0.07)";
    ctx.lineWidth = 1;
    for (let gx = -200; gx < 1100; gx += 40) {
      ctx.beginPath();
      ctx.moveTo(gx, -200);
      ctx.lineTo(gx, 600);
      ctx.stroke();
    }
    for (let gy = -200; gy < 600; gy += 40) {
      ctx.beginPath();
      ctx.moveTo(-200, gy);
      ctx.lineTo(1100, gy);
      ctx.stroke();
    }

    // Calles secundarias de contexto urbano
    ctx.strokeStyle = isLight ? "#CBD5E1" : "#1E293B";
    ctx.lineWidth = 12;
    ctx.lineCap = "round";
    ctx.beginPath();
    ctx.moveTo(145, 360);
    ctx.lineTo(145, 160);
    ctx.moveTo(245, 350);
    ctx.lineTo(295, 110);
    ctx.moveTo(335, 340);
    ctx.lineTo(335, 90);
    ctx.stroke();

    // Zona Túnel A-6 al final del corredor
    ctx.fillStyle = isLight ? "rgba(15,23,42,0.12)" : "rgba(34,211,238,0.08)";
    ctx.strokeStyle = isLight ? "#475569" : "#38BDF8";
    ctx.lineWidth = 2;
    ctx.setLineDash([6, 4]);
    drawRoundedRect(ctx, 675, 42, 138, 86, 12);
    ctx.fill();
    ctx.stroke();
    ctx.setLineDash([]);
    ctx.fillStyle = isLight ? "#0F172A" : "#BAE6FD";
    ctx.font = "700 11px system-ui, sans-serif";
    ctx.fillText("TÚNEL · RADAR TRAMO", 684, 58);

    // Calzada principal
    ctx.strokeStyle = isLight ? "#94A3B8" : "#283344";
    ctx.lineWidth = 26;
    ctx.lineCap = "round";
    ctx.lineJoin = "round";
    ctx.beginPath();
    ROUTE_PATH.forEach((p, idx) => (idx === 0 ? ctx.moveTo(p.x, p.y) : ctx.lineTo(p.x, p.y)));
    ctx.stroke();

    // Glorieta en punto 4 (430, 205)
    ctx.fillStyle = isLight ? "#94A3B8" : "#283344";
    ctx.beginPath();
    ctx.arc(430, 205, 30, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = isLight ? "#E9EFF6" : "#0E141D";
    ctx.beginPath();
    ctx.arc(430, 205, 13, 0, Math.PI * 2);
    ctx.fill();

    // Trazado de ruta activa (cian ROADGUARD)
    ctx.strokeStyle = isLight ? "#0369A1" : "#22D3EE";
    ctx.lineWidth = 7;
    ctx.beginPath();
    ROUTE_PATH.forEach((p, idx) => (idx === 0 ? ctx.moveTo(p.x, p.y) : ctx.lineTo(p.x, p.y)));
    ctx.stroke();

    // Paso de cebra en hito 1
    const pedPt = interpolateOnRoute(ROUTE_STEPS[1].t);
    ctx.fillStyle = "#FFFFFF";
    for (let s = -9; s <= 9; s += 6) {
      ctx.fillRect(pedPt.x - 4, pedPt.y + s - 2, 10, 3);
    }

    // Hitos interactivos sobre el mapa
    ROUTE_STEPS.forEach((st, idx) => {
      const pt = interpolateOnRoute(st.t);
      const isCurrent = idx === state.stepIndex;
      const r = isCurrent ? 12 : 9;

      // Color y geometría diferenciada por tipo
      let fill = "#34D399";
      if (idx === 3 || idx === 2) fill = "#EF4444"; // STOP / Foto-rojo
      else if (idx === 5) fill = "#0EA5E9"; // Cámara tráfico (cian hex)
      else if (idx === 6) fill = "#94A3B8"; // Límite desconocido
      else if (idx === 7) fill = "#A78BFA"; // PREDICT
      else if (idx === 8) fill = "#F59E0B"; // Radar fijo
      else if (idx === 9) fill = "#FBBF24"; // Tramo + Pendiente

      ctx.save();
      ctx.translate(pt.x, pt.y - 18);

      if (idx === 5) {
        // Hexágono para Cámara DGT
        ctx.fillStyle = "#0284C7";
        ctx.strokeStyle = "#FFFFFF";
        ctx.lineWidth = 2;
        ctx.beginPath();
        for (let a = 0; a < 6; a++) {
          const ang = (Math.PI / 3) * a;
          const hx = Math.cos(ang) * r;
          const hy = Math.sin(ang) * r;
          a === 0 ? ctx.moveTo(hx, hy) : ctx.lineTo(hx, hy);
        }
        ctx.closePath();
        ctx.fill();
        ctx.stroke();
      } else if (idx === 3) {
        // Octógono STOP
        ctx.fillStyle = "#DC2626";
        ctx.strokeStyle = "#FFFFFF";
        ctx.lineWidth = 2;
        ctx.beginPath();
        for (let a = 0; a < 8; a++) {
          const ang = (Math.PI / 4) * a + Math.PI / 8;
          const hx = Math.cos(ang) * (r + 1);
          const hy = Math.sin(ang) * (r + 1);
          a === 0 ? ctx.moveTo(hx, hy) : ctx.lineTo(hx, hy);
        }
        ctx.closePath();
        ctx.fill();
        ctx.stroke();
      } else {
        ctx.fillStyle = fill;
        ctx.strokeStyle = isCurrent ? "#FFFFFF" : "#0F172A";
        ctx.lineWidth = isCurrent ? 3 : 2;
        ctx.beginPath();
        ctx.arc(0, 0, r, 0, Math.PI * 2);
        ctx.fill();
        ctx.stroke();
      }

      ctx.fillStyle = isLight ? "#0B111A" : "#F4F7FB";
      ctx.font = "700 10px system-ui, sans-serif";
      ctx.textAlign = "center";
      ctx.fillText(String(idx + 1), 0, -r - 4);
      ctx.restore();
    });

    // Cono de visión y cursor del vehículo
    ctx.save();
    ctx.translate(vehPos.x, vehPos.y);
    ctx.rotate(vehPos.angle);

    const grad = ctx.createRadialGradient(0, 0, 4, 0, 0, 48);
    grad.addColorStop(0, "rgba(34, 211, 238, 0.42)");
    grad.addColorStop(1, "rgba(34, 211, 238, 0)");
    ctx.fillStyle = grad;
    ctx.beginPath();
    ctx.moveTo(0, 0);
    ctx.arc(0, 0, 48, -0.45, 0.45);
    ctx.closePath();
    ctx.fill();

    // Chevron vehículo
    ctx.fillStyle = "#FFFFFF";
    ctx.strokeStyle = "#0F172A";
    ctx.lineWidth = 2.5;
    ctx.beginPath();
    ctx.moveTo(15, 0);
    ctx.lineTo(-10, -10);
    ctx.lineTo(-5, 0);
    ctx.lineTo(-10, 10);
    ctx.closePath();
    ctx.fill();
    ctx.stroke();

    ctx.restore();
    ctx.restore();
  }

  // ------------------------------------------------------------------------
  // 8. Renderizado del Resto de Vistas
  // ------------------------------------------------------------------------
  function renderRoutes() {
    const veh = getActiveVehicle();
    document.getElementById("routesVehicleChip").textContent = `Vehículo: ${veh.name} (${veh.sticker})`;
    renderArt18Banner(
      "routesArt18Notice",
      "La edición de paradas intermedias está bloqueada en movimiento; solo puedes elegir una ruta precalculada."
    );

    document.getElementById("routesGrid").innerHTML = ROUTES_DATA.map((rt) => {
      const zbeOk = isZbeCompatible(veh.sticker, rt.zbeRequired);
      const selected = state.selectedRouteId === rt.id;
      return `
        <article class="route-card ${selected ? "is-selected" : ""}">
          <div class="section-title-row">
            <h2>${rt.name}</h2>
            ${confidenceBadgeHtml("confirmed")}
          </div>
          <div class="meta-chip">${rt.tag}</div>
          <p class="card__desc">${rt.desc}</p>

          <div class="route-metrics">
            <div class="route-metric-box">Tiempo: <strong class="tabular">${rt.timeMin} min</strong></div>
            <div class="route-metric-box">Distancia: <strong class="tabular">${rt.distanceKm} km</strong></div>
            <div class="route-metric-box">Peajes: <strong>${rt.tolls}</strong></div>
            <div class="route-metric-box">Radares: <strong class="tabular">${rt.radars}</strong></div>
            <div class="route-metric-box">Confianza mapa: <strong class="tabular">${rt.confidencePct}%</strong></div>
            <div class="route-metric-box">Riesgo PREDICT: <strong>${rt.predictRisk}</strong></div>
          </div>

          <div class="badge-row">
            ${
              zbeOk
                ? `<span class="conf-badge conf-badge--confirmed">ZBE Compatible (req. ${rt.zbeRequired})</span>`
                : `<span class="conf-badge conf-badge--pending">Restricción ZBE · Requiere ${rt.zbeRequired}</span>`
            }
          </div>

          <button type="button" class="${selected ? "btn-primary" : "btn-secondary"} btn-drive-lg" data-select-route="${rt.id}">
            ${selected ? "Ruta activa · Abrir HUD" : "Seleccionar y cargar en HUD"}
          </button>
        </article>
      `;
    }).join("");
  }

  function renderRadars() {
    const items = state.radarFilter === "all"
      ? RADARS_CATALOG
      : RADARS_CATALOG.filter((d) => d.type === state.radarFilter);

    document.getElementById("radarsGrid").innerHTML = items.map((d) => `
      <article class="card">
        <div class="section-title-row">
          ${getSignSvg(d.icon)}
          ${confidenceBadgeHtml(d.confidence)}
        </div>
        <h2>${d.title}</h2>
        <div class="badge-row">
          <span class="meta-chip">Límite / Función: <strong>${d.limit}</strong></span>
        </div>
        <p class="card__desc">${d.note}</p>
        <button type="button" class="btn-secondary" data-jump-device="${d.type}">Simular en Navegación HUD</button>
      </article>
    `).join("");
  }

  function renderSignals() {
    document.getElementById("signalsCatalogList").innerHTML = SIGNALS_CATALOG.map((s) => `
      <div class="signal-row">
        <div>${getSignSvg(s.icon, s.val)}</div>
        <div class="signal-row__body">
          <div class="badge-row">
            <strong>${s.title}</strong>
            ${confidenceBadgeHtml(s.confidence)}
          </div>
          <div class="card__desc">${s.desc} · Fuente: ${s.source}</div>
        </div>
      </div>
    `).join("");

    document.getElementById("predictList").innerHTML = PREDICT_CATALOG.map((p) => `
      <div class="signal-row">
        <div>${getSignSvg("predict")}</div>
        <div class="signal-row__body">
          <div class="badge-row">
            <strong>${p.title}</strong>
            ${confidenceBadgeHtml("inferred")}
            <span class="meta-chip">Prob. ${p.prob}</span>
          </div>
          <div class="card__desc">Franja: ${p.window} · Base: ${p.factor}</div>
        </div>
      </div>
    `).join("");
  }

  function buildRoadAiReply(promptKeyOrText) {
    const veh = getActiveVehicle();
    const q = promptKeyOrText.toLowerCase();
    if (q === "zbe" || q.includes("zbe")) {
      const ok = isZbeCompatible(veh.sticker, "B");
      return {
        answer: ok
          ? `Tu vehículo activo (${veh.name}, etiqueta ${veh.sticker}) cumple el requisito general de acceso a la ZBE simulada, salvo episodios extraordinarios o restricciones específicas de residentes.`
          : `Atención: tu vehículo activo (${veh.name}, etiqueta ${veh.sticker}) presenta restricción en la ZBE Centro simulada. Selecciona la Ruta Ecológica exterior M-40.`,
        source: "Confirmado (perfil vehículo + reglas ZBE simuladas)"
      };
    }
    if (q === "camera" || q.includes("cámara") || q.includes("camara")) {
      return {
        answer: "La cámara del enlace M-30 está clasificada como Cámara de tráfico DGT (vigilancia y cinturón/móvil). No es un radar cinemómetro y aparece con hexágono cian CCTV.",
        source: "Confirmado (catálogo de dispositivos DGT simulado)"
      };
    }
    if (q === "unknown" || q.includes("desconocido")) {
      return {
        answer: "Cuando un tramo muestra '--' y 'Límite desconocido', significa que la cartografía carece de velocidad verificada. ROADGUARD jamás inventa un límite y prevalecen las señales físicas de la carretera.",
        source: "Confirmado (regla de transparencia del sistema)"
      };
    }
    if (q === "summary" || q.includes("resum") || q.includes("riesg")) {
      return {
        answer: "Próximos hitos destacados: paso de peatones S-13, semáforo con foto-rojo, STOP R-2 obligatorio, glorieta con Ceda el paso R-1 y posible retención en km 10 (estimación inferida al 82%).",
        source: "Mixto: Señalización Confirmada + Predicción Inferida"
      };
    }
    return {
      answer: `Consulta conceptual recibida sobre "${promptKeyOrText}". En conducción real, ROAD AI responde únicamente por audio breve tras activación por voz, diferenciando datos DGT confirmados de estimaciones inferidas.`,
      source: "Inferido · Respuesta conceptual de prototipo"
    };
  }

  function appendRoadAiMessage(userText, reply) {
    const thread = document.getElementById("roadAiThread");
    const html = `
      <div class="ai-bubble">
        <div><strong>Conductor:</strong> ${userText}</div>
        <div style="margin-top:6px;"><strong>ROAD AI:</strong> ${reply.answer}</div>
        <div style="margin-top:6px;"><span class="conf-badge conf-badge--inferred">${reply.source}</span></div>
      </div>
    `;
    thread.insertAdjacentHTML("afterbegin", html);
    speakText(reply.answer);
  }

  function renderRoadAiVisionBox() {
    const box = document.getElementById("roadAiVisionBox");
    if (!box) return;
    if (state.roadAiVisionMode === "work") {
      box.innerHTML = `
        <div class="signal-row">
          <div>${getSignSvg("hazard")}</div>
          <div class="signal-row__body">
            <div class="badge-row">
              <strong>Detectado por cámara local: ES:P-18 (Obras) + ES:R-301 (60)</strong>
              <span class="conf-badge conf-badge--inferred">ROAD AI · Local LiteRT</span>
            </div>
            <div class="card__desc">Conflicto con mapa base (120 km/h): <strong>Posible límite temporal distinto al mapa. Prioriza la señalización de la vía (RV-05).</strong></div>
          </div>
        </div>
        <div class="badge-row">
          <span class="meta-chip">Temperatura SoC: 36 °C (Normal)</span>
          <span class="meta-chip">Latencia: 42 ms · 0 bytes subidos</span>
        </div>
      `;
    } else if (state.roadAiVisionMode === "thermal") {
      box.innerHTML = `
        <div class="signal-row">
          <div>${getSignSvg("predict")}</div>
          <div class="signal-row__body">
            <div class="badge-row">
              <strong>Protección térmica y batería activada (RNF-06)</strong>
              <span class="conf-badge conf-badge--pending">Pausa segura</span>
            </div>
            <div class="card__desc">La inferencia visual LiteRT se suspende automáticamente por temperatura elevada del SoC sin interrumpir la navegación HUD ni las alertas oficiales.</div>
          </div>
        </div>
      `;
    } else {
      box.innerHTML = `
        <div class="signal-row">
          <div>${getSignSvg("r301", 50)}</div>
          <div class="signal-row__body">
            <div class="badge-row">
              <strong>Sensor óptico simulado en espera</strong>
              <span class="conf-badge conf-badge--confirmed">100% local · Sin vídeo en nube</span>
            </div>
            <div class="card__desc">Pulsa un escenario arriba para simular la detección en dispositivo de señalización temporal.</div>
          </div>
        </div>
      `;
    }
  }

  function renderRoadAi() {
    renderArt18Banner(
      "roadAiArt18Notice",
      "Teclado deshabilitado en marcha (> 5 km/h). Utiliza las consultas rápidas por voz simulada."
    );
    const locked = isMovingArt18Locked();
    document.getElementById("roadAiInput").disabled = locked;
    document.getElementById("roadAiSubmitBtn").disabled = locked;
    renderRoadAiVisionBox();

    const thread = document.getElementById("roadAiThread");
    if (!thread.innerHTML.trim()) {
      appendRoadAiMessage(
        "Estado inicial de ROAD AI",
        buildRoadAiReply("summary")
      );
    }
  }

  function renderCommunity() {
    renderArt18Banner(
      "communityArt18Notice",
      "El formulario manual está bloqueado en movimiento. Usa exclusivamente los botones gigantes de 1 toque o comandos de voz."
    );
    const locked = isMovingArt18Locked();
    document.getElementById("reportTypeSelect").disabled = locked;
    document.getElementById("reportLocInput").disabled = locked;
    document.getElementById("reportSubmitBtn").disabled = locked;

    const list = document.getElementById("communityReportsList");
    if (state.offlineMode) {
      list.innerHTML = `
        <div class="card">
          <strong>Modo Offline activo</strong>
          <p class="card__desc">Los reportes colaborativos en vivo están pausados sin red. Se conservan señales y radares fijos locales.</p>
        </div>
      `;
      return;
    }

    list.innerHTML = state.reports.map((rep) => `
      <div class="signal-row">
        <div>${getSignSvg(rep.icon)}</div>
        <div class="signal-row__body">
          <div class="badge-row">
            <strong>${rep.title}</strong>
            ${confidenceBadgeHtml(rep.confidence)}
          </div>
          <div class="card__desc">${rep.loc} · ${rep.age} · Consenso ${rep.votes}/${rep.needed}</div>
        </div>
        <div class="btn-row">
          <button type="button" class="btn-secondary btn-sm" data-vote-up="${rep.id}">Sigue ahí</button>
          <button type="button" class="btn-secondary btn-sm" data-vote-down="${rep.id}">Ya no está</button>
        </div>
      </div>
    `).join("");
  }

  function renderStats() {
    renderArt18Banner(
      "statsArt18Notice",
      "Las estadísticas post-viaje permanecen ocultas/protegidas durante la conducción activa."
    );
    const locked = isMovingArt18Locked();
    document.getElementById("statsContent").classList.toggle("is-hidden", locked);

    const bars = [
      { label: "Autovía / Autopista", km: 642, pct: 50, color: "var(--brand-accent)" },
      { label: "Carretera Convencional", km: 385, pct: 30, color: "var(--status-confirmed)" },
      { label: "Vía Urbana / ZBE", km: 215, pct: 17, color: "var(--status-pending)" },
      { label: "Límite desconocido (excluido)", km: 42, pct: 3, color: "var(--status-unknown)" }
    ];
    document.getElementById("statsChartMount").innerHTML = `
      <svg viewBox="0 0 680 180" width="100%" style="max-width:680px;display:block;" role="img" aria-label="Gráfico de barras por tipo de vía">
        ${bars.map((b, i) => {
          const y = 18 + i * 38;
          const barW = Math.max(14, b.pct * 7.2);
          return `
            <text x="4" y="${y + 16}" font-size="13" font-weight="600" fill="currentColor">${b.label}</text>
            <rect x="235" y="${y}" width="380" height="22" rx="6" fill="rgba(148,163,184,0.18)"/>
            <rect x="235" y="${y}" width="${barW}" height="22" rx="6" fill="${b.color}"/>
            <text x="625" y="${y + 16}" font-size="13" font-weight="700" fill="currentColor">${b.km} km</text>
          `;
        }).join("")}
      </svg>
    `;
  }

  function renderVehicles() {
    renderArt18Banner(
      "vehiclesArt18Notice",
      "La gestión de vehículos y distintivos ambientales solo puede modificarse con el vehículo estacionado."
    );
    const locked = isMovingArt18Locked();

    document.getElementById("vehiclesGrid").innerHTML = state.vehicles.map((v) => {
      const active = v.id === state.activeVehicleId;
      return `
        <article class="card">
          <div class="section-title-row">
            <strong>${v.type}</strong>
            <span class="conf-badge conf-badge--confirmed">Etiqueta ${v.sticker}</span>
          </div>
          <h2>${v.name}</h2>
          <p class="card__desc">Dimensiones: ${v.dims} · Máx. autovía: ${v.maxHighway} km/h</p>
          <p class="card__desc">ZBE Centro: ${isZbeCompatible(v.sticker, "B") ? "Acceso permitido" : "Acceso restringido"}</p>
          <button type="button" class="${active ? "btn-primary" : "btn-secondary"} veh-select-btn" data-select-veh="${v.id}" ${locked ? "disabled" : ""}>
            ${active ? "Vehículo activo" : "Activar vehículo"}
          </button>
        </article>
      `;
    }).join("");

    setContainerDisabled("vehiclesContent", locked);
  }

  function renderOfflineMaps() {
    renderArt18Banner(
      "offlineArt18Notice",
      "La descarga y borrado de mapas provinciales se bloquea durante la conducción activa."
    );
    const locked = isMovingArt18Locked();
    const totalMb = state.regions
      .filter((r) => r.status === "downloaded")
      .reduce((acc, r) => acc + r.sizeMb, 0);
    document.getElementById("offlineStoragePill").textContent =
      `Almacenamiento offline usado: ${(totalMb / 1024).toFixed(2)} GB / 8,0 GB`;

    document.getElementById("offlineRegionsGrid").innerHTML = state.regions.map((r) => {
      let badge = `<span class="meta-chip">Disponible (${r.sizeMb} MB)</span>`;
      let btnLabel = `Descargar (${r.sizeMb} MB)`;
      let action = "download";
      if (r.status === "downloaded") {
        badge = `<span class="conf-badge conf-badge--confirmed">Descargado · v${r.version}</span>`;
        btnLabel = "Eliminar mapa local";
        action = "remove";
      } else if (r.status === "downloading") {
        badge = `<span class="conf-badge conf-badge--pending">Descargando ${r.progress}%</span>`;
        btnLabel = "Descargando...";
        action = "none";
      }
      return `
        <article class="card">
          <div class="section-title-row">
            <h2>${r.name}</h2>
            ${badge}
          </div>
          <p class="card__desc">Incluye red vial, radares fijos DGT, límites conocidos y perímetros ZBE (${r.sizeMb} MB). Verificación SHA-256 íntegra.</p>
          <div class="progress-track">
            <div class="progress-fill" style="width:${r.progress}%;"></div>
          </div>
          <button type="button" class="${r.status === "downloaded" ? "btn-secondary" : "btn-primary"} offline-action-btn" data-region-id="${r.id}" data-region-action="${action}" ${locked || action === "none" ? "disabled" : ""}>
            ${btnLabel}
          </button>
        </article>
      `;
    }).join("");
  }

  function renderSettings() {
    renderArt18Banner(
      "settingsArt18Notice",
      "La personalización granular de alertas, distancias y márgenes está bloqueada al superar 5 km/h."
    );
    const locked = isMovingArt18Locked();

    const profiles = ["urbano", "convencional", "autovia", "autopista", "nocturno", "personalizado"];
    document.getElementById("settingsProfilePills").innerHTML = profiles.map((p) => {
      const label = PROFILE_PRESETS[p] ? PROFILE_PRESETS[p].name : "Personalizado";
      return `
        <button type="button" class="${state.profile === p ? "btn-primary" : "btn-secondary"}" data-set-profile="${p}" ${locked ? "disabled" : ""}>
          ${label}
        </button>
      `;
    }).join("");

    const margins = [0, 3, 5, 10, 15];
    document.getElementById("marginPills").innerHTML = margins.map((m) => `
      <button type="button" class="${state.speedMargin === m ? "btn-primary" : "btn-secondary"}" data-set-margin="${m}" ${locked ? "disabled" : ""}>
        +${m} km/h
      </button>
    `).join("");

    document.getElementById("optColorblind").checked = state.colorblind;
    document.getElementById("optRealVoice").checked = state.realVoice;
    document.getElementById("optShowPredict").checked = state.showPredictWidget;
    document.getElementById("optHapticVisual").checked = state.hapticVisual;

    const distances = ["auto", 100, 250, 500, 750, 1000, 1500, 2000];
    document.getElementById("categorySettingsBody").innerHTML = Object.keys(CATEGORY_LABELS).map((catKey) => {
      const cfg = state.categories[catKey];
      const effAuto = computeEffectiveDistance("auto", getCurrentSpeed());
      return `
        <tr>
          <td><strong>${CATEGORY_LABELS[catKey]}</strong></td>
          <td>
            <input type="checkbox" data-cat-toggle="${catKey}" ${cfg.active ? "checked" : ""} ${locked ? "disabled" : ""} aria-label="Activar ${CATEGORY_LABELS[catKey]}" />
          </td>
          <td>
            <select data-cat-dist="${catKey}" ${locked ? "disabled" : ""} aria-label="Distancia para ${CATEGORY_LABELS[catKey]}">
              ${distances.map((d) => `
                <option value="${d}" ${String(cfg.dist) === String(d) ? "selected" : ""}>
                  ${d === "auto" ? `Auto (≈ ${effAuto} m ahora)` : `${d} m`}
                </option>
              `).join("")}
            </select>
          </td>
          <td>
            <select data-cat-audio="${catKey}" ${locked ? "disabled" : ""} aria-label="Audio para ${CATEGORY_LABELS[catKey]}">
              <option value="voice" ${cfg.audio === "voice" ? "selected" : ""}>Voz + Tono</option>
              <option value="tone_if_over" ${cfg.audio === "tone_if_over" ? "selected" : ""}>Tono solo si supera límite</option>
              <option value="silent" ${cfg.audio === "silent" ? "selected" : ""}>Solo visual</option>
            </select>
          </td>
        </tr>
      `;
    }).join("");

    setContainerDisabled("settingsContent", locked);
  }

  function renderPrivacy() {
    renderArt18Banner(
      "privacyArt18Notice",
      "Los controles de privacidad requieren el vehículo estacionado."
    );
    const locked = isMovingArt18Locked();
    document.getElementById("privLocalOnly").checked = state.privacy.localOnly;
    document.getElementById("privEphemeral").checked = state.privacy.ephemeral;
    document.getElementById("privTelemetry").checked = state.privacy.telemetry;
    document.getElementById("privFuzzing").checked = state.privacy.fuzzing;
    setContainerDisabled("privacyContent", locked);
  }

  function renderActiveView() {
    updateGlobalChrome();
    switch (state.activeView) {
      case "home": renderHome(); break;
      case "hud": renderHud(); break;
      case "routes": renderRoutes(); break;
      case "radars": renderRadars(); break;
      case "signals": renderSignals(); break;
      case "roadai": renderRoadAi(); break;
      case "community": renderCommunity(); break;
      case "stats": renderStats(); break;
      case "vehicles": renderVehicles(); break;
      case "offline": renderOfflineMaps(); break;
      case "settings": renderSettings(); break;
      case "privacy": renderPrivacy(); break;
    }
  }

  // ------------------------------------------------------------------------
  // 9. Motor de Simulación Paso a Paso
  // ------------------------------------------------------------------------
  function startSimulation() {
    if (simTimer) clearInterval(simTimer);
    state.playing = true;
    state.manualSpeedOverride = null;
    const intervalMs = Math.round(3200 / state.playSpeedMult);
    simTimer = setInterval(() => {
      if (state.stepIndex < ROUTE_STEPS.length - 1) {
        state.stepIndex += 1;
      } else {
        state.stepIndex = 0;
      }
      renderActiveView();
    }, intervalMs);
    renderActiveView();
  }

  function pauseSimulation() {
    state.playing = false;
    if (simTimer) {
      clearInterval(simTimer);
      simTimer = null;
    }
    renderActiveView();
  }

  function applyProfilePreset(profileKey) {
    state.profile = profileKey;
    const preset = PROFILE_PRESETS[profileKey];
    if (preset) {
      state.categories = JSON.parse(JSON.stringify(preset.categories));
      state.speedMargin = preset.margin;
    }
    renderActiveView();
  }

  function renderPlansModalBody() {
    const isAnnual = state.billingPeriod === "ANNUAL";
    const activePlan = SUBSCRIPTION_PLANS.find((p) => p.tier === state.subscriptionTier) || SUBSCRIPTION_PLANS[0];

    const planCardsHtml = SUBSCRIPTION_PLANS.map((plan) => {
      const isSelected = state.subscriptionTier === plan.tier;
      const priceLabel = plan.tier === "FREE"
        ? "0,00 €"
        : (isAnnual ? plan.annualPrice : plan.monthlyPrice);
      const secondaryLabel = plan.tier === "FREE"
        ? plan.periodHint
        : (isAnnual
            ? `${plan.monthlyPrice} si prefieres pago mensual · ${plan.periodHint}`
            : `O ${plan.annualPrice} (-30 % aprox.) · ${plan.periodHint}`);

      return `
        <article class="card" style="border-color:${isSelected ? "var(--status-confirmed)" : "var(--border-subtle)"};border-width:${isSelected ? "2px" : "1.5px"};">
          <div class="section-title-row">
            <div>
              <strong>${plan.title}</strong>
              <div style="font-size:20px;font-weight:800;color:var(--brand-accent);margin-top:2px;">${priceLabel}</div>
            </div>
            <div class="badge-row">
              <span class="meta-chip">Vehículos: ${plan.vehicleLimit}</span>
              ${isSelected ? '<span class="conf-badge conf-badge--confirmed">Plan activo</span>' : ""}
            </div>
          </div>
          <div class="card__desc">${secondaryLabel}</div>
          <ul class="perm-list" style="margin-top:4px;">
            ${plan.features.map((feat) => `<li>${feat}</li>`).join("")}
          </ul>
          <button
            type="button"
            class="${isSelected ? "btn-secondary" : "btn-primary"} btn-sm"
            data-proto-plan="${plan.tier}"
            ${isSelected ? "disabled" : ""}
          >
            ${isSelected ? "Plan activo en prototipo" : `Activar ${plan.tier} en prototipo`}
          </button>
        </article>
      `;
    }).join("");

    const comparisonRows = [
      ["Alertas esenciales seguridad (radares, STOP, Ceda, peatones)", "✓", "✓", "✓"],
      ["Publicidad invasiva en arranque o conducción", "0", "0", "0"],
      ["Navegación HUD online y límites con fuente/confianza", "✓", "✓", "✓"],
      ["Mapas y rutas 100 % offline (CCAA / Provincia)", "—", "✓", "✓"],
      ["Comparador avanzado hasta 3 rutas (costes, peajes, eco)", "—", "✓", "✓"],
      ["Vehículos y restricciones pesados/ZBE", "1 vehículo", "Hasta 3", "Ilimitados"],
      ["Android Auto / CarPlay y AEMET completos", "Básico", "✓", "✓"],
      ["Road Stats historial ampliado y exportación", "7 días", "✓", "✓"],
      ["ROADGUARD PREDICT", "—", "Resumen", "Completo"],
      ["ROAD AI en vivo (local en dispositivo, 0 bytes)", "—", "—", "✓"]
    ];

    return `
      <div style="display:flex;flex-direction:column;gap:12px;">
        <div class="card" style="border-color:var(--status-confirmed);background-color:var(--status-confirmed-bg);">
          <div class="badge-row">
            <span class="conf-badge conf-badge--confirmed">100 % Seguridad Vial Gratuita</span>
            <span class="conf-badge conf-badge--inferred">Simulación interactiva · Selector local</span>
          </div>
          <p class="card__desc" style="color:var(--text-primary);">
            <strong>Cero muros de pago en seguridad vial y cero publicidad invasiva.</strong>
            Plan simulado actual: <strong>${activePlan.title}</strong> (${isAnnual ? activePlan.annualPrice : activePlan.monthlyPrice}).
          </p>
        </div>

        <div class="btn-row" role="group" aria-label="Periodo de facturación simulado">
          <button type="button" class="${!isAnnual ? "btn-primary" : "btn-secondary"} btn-sm" data-proto-billing="MONTHLY">
            Mensual
          </button>
          <button type="button" class="${isAnnual ? "btn-primary" : "btn-secondary"} btn-sm" data-proto-billing="ANNUAL">
            Anual (-30 % aprox.)
          </button>
        </div>

        ${planCardsHtml}

        <div class="card">
          <strong>Comparativa transparente (Modelo Ético)</strong>
          <div class="table-wrap">
            <table class="config-table">
              <thead>
                <tr>
                  <th>Prestación</th>
                  <th>FREE</th>
                  <th>PREMIUM</th>
                  <th>PLUS</th>
                </tr>
              </thead>
              <tbody>
                ${comparisonRows.map(([feat, f, p, pp]) => `
                  <tr>
                    <td>${feat}</td>
                    <td><strong>${f}</strong></td>
                    <td><strong>${p}</strong></td>
                    <td><strong>${pp}</strong></td>
                  </tr>
                `).join("")}
              </tbody>
            </table>
          </div>
        </div>
      </div>
    `;
  }

  function openSupportModal(type) {
    const backdrop = document.getElementById("supportModalBackdrop");
    const title = document.getElementById("supportModalTitle");
    const body = document.getElementById("supportModalBody");

    if (type === "help") {
      title.textContent = "P-18 Ayuda · Diferencia visual Radar vs. Cámara y Art. 18 RGC";
      body.innerHTML = `
        <p><strong>1. Diferenciación estricta:</strong> Un <em>Radar fijo/tramo/foto-rojo</em> usa escudo rojo/azul con ondas o semáforo; una <em>Cámara de tráfico DGT</em> usa hexágono cian CCTV y <strong>nunca mide velocidad</strong>.</p>
        <p><strong>2. Estados de confianza:</strong> ${confidenceBadgeHtml("confirmed")} ${confidenceBadgeHtml("pending")} ${confidenceBadgeHtml("inferred")} ${confidenceBadgeHtml("unknown")}</p>
        <p><strong>3. Art. 18 RGC:</strong> Queda prohibida la manipulación manual en marcha. A partir de 5 km/h este prototipo bloquea formularios y ajustes granulares.</p>
      `;
    } else if (type === "history") {
      title.textContent = "P-10 Historial de Trayectos (Simulado)";
      body.innerHTML = `
        <div class="signal-rows">
          <div class="signal-row"><div class="signal-row__body"><strong>Hoy · 08:15 · Madrid Centro → A-6 km 15</strong><div class="card__desc">18,4 km · 22 min · Perfil Urbano/Autovía · 0 excesos</div></div></div>
          <div class="signal-row"><div class="signal-row__body"><strong>Ayer · 19:10 · M-40 → Alcobendas</strong><div class="card__desc">24,1 km · 26 min · 1 alerta de límite desconocido</div></div></div>
        </div>
      `;
    } else if (type === "carplay") {
      title.textContent = "Limitaciones de Plataforma: Android Auto y Apple CarPlay";
      body.innerHTML = `
        <p>En pantalla integrada del vehículo, Google y Apple prohíben interfaces libres y formularios extensos. ROADGUARD adapta el HUD a plantillas cerradas:</p>
        <div class="car-preview-grid">
          <div class="car-template-box">
            <strong>Android Auto (Car App Library)</strong>
            <div>Plantilla: <code>NavigationTemplate</code> + <code>RoutingInfo</code></div>
            <div class="car-strip-row">
              <span class="car-strip-btn">Voz</span>
              <span class="car-strip-btn">⚠ Peligro</span>
              <span class="car-strip-btn">Silenciar</span>
              <span class="car-strip-btn">Fin</span>
            </div>
            <div>Límites: máx. 4 acciones en <code>ActionStrip</code>, <em>Step Limit</em> <= 5 pasos, ajustes/offline marcados como <strong>Parking-only</strong>.</div>
          </div>
          <div class="car-template-box">
            <strong>Apple CarPlay (CarPlay.framework)</strong>
            <div>Plantilla: <code>CPMapTemplate</code> + <code>CPNavigationAlert</code></div>
            <div class="car-strip-row">
              <span class="car-strip-btn">Siri</span>
              <span class="car-strip-btn">Silenciar</span>
              <span class="car-strip-btn">Alternativas</span>
            </div>
            <div>Límites: máx. 2 botones por lado en barra, texto <= 2 líneas en <code>CPManeuver</code>, configuración delegada al iPhone estacionado.</div>
          </div>
        </div>
      `;
    } else if (type === "plans") {
      title.textContent = "P-17 Modelo de Negocio Ético · Suscripciones Transparentes";
      body.innerHTML = renderPlansModalBody();
    } else {
      title.textContent = "P-16 Cuenta y Sincronización Opcional";
      body.innerHTML = `
        <p>Estado actual: <strong>Anónimo local (sin cuenta obligatoria)</strong>.</p>
        <p>Puedes utilizar toda la navegación, los avisos de radares y la gestión de vehículos sin iniciar sesión ni ceder datos personales.</p>
      `;
    }

    backdrop.classList.remove("is-hidden");
  }

  // ------------------------------------------------------------------------
  // 10. Enlace de Eventos (Delegación y Controles)
  // ------------------------------------------------------------------------
  function bindEvents() {
    // Navegación principal
    document.getElementById("navList").addEventListener("click", (e) => {
      const btn = e.target.closest(".nav-item");
      if (btn && btn.dataset.view) switchView(btn.dataset.view);
    });

    // Delegación global de botones rápidos
    document.body.addEventListener("click", (e) => {
      const gotoBtn = e.target.closest("[data-goto]");
      if (gotoBtn) {
        switchView(gotoBtn.dataset.goto);
        return;
      }

      const stopBtn = e.target.closest("[data-stop-vehicle]");
      if (stopBtn) {
        pauseSimulation();
        state.manualSpeedOverride = 0;
        renderActiveView();
        return;
      }

      const modalBtn = e.target.closest("[data-modal]");
      if (modalBtn) {
        openSupportModal(modalBtn.dataset.modal);
        return;
      }

      const billingBtn = e.target.closest("[data-proto-billing]");
      if (billingBtn) {
        state.billingPeriod = billingBtn.dataset.protoBilling;
        document.getElementById("supportModalBody").innerHTML = renderPlansModalBody();
        return;
      }

      const planBtn = e.target.closest("[data-proto-plan]");
      if (planBtn) {
        state.subscriptionTier = planBtn.dataset.protoPlan;
        document.getElementById("supportModalBody").innerHTML = renderPlansModalBody();
        updateGlobalChrome();
        return;
      }

      const routeBtn = e.target.closest("[data-select-route]");
      if (routeBtn) {
        state.selectedRouteId = routeBtn.dataset.selectRoute;
        const rt = ROUTES_DATA.find((r) => r.id === state.selectedRouteId);
        if (rt) {
          document.getElementById("hudActiveRouteChip").textContent = rt.name;
        }
        switchView("hud");
        return;
      }

      const jumpDev = e.target.closest("[data-jump-device]");
      if (jumpDev) {
        const typeMap = { fixed: 8, tramo: 9, fotorojo: 2, mobile: 9, camera: 5 };
        state.stepIndex = typeMap[jumpDev.dataset.jumpDevice] ?? 0;
        state.manualSpeedOverride = null;
        switchView("hud");
        return;
      }

      const radarFilterBtn = e.target.closest("[data-radar-filter]");
      if (radarFilterBtn) {
        state.radarFilter = radarFilterBtn.dataset.radarFilter;
        document.querySelectorAll("[data-radar-filter]").forEach((b) =>
          b.classList.toggle("is-active", b === radarFilterBtn)
        );
        renderRadars();
        return;
      }

      const aiPromptBtn = e.target.closest("[data-ai-prompt]");
      if (aiPromptBtn) {
        const key = aiPromptBtn.dataset.aiPrompt;
        appendRoadAiMessage(aiPromptBtn.textContent, buildRoadAiReply(key));
        return;
      }

      const quickReportBtn = e.target.closest("[data-quick-report]");
      if (quickReportBtn) {
        if (state.offlineMode) {
          alert("En Modo Offline los reportes en tiempo real se encolan localmente.");
          return;
        }
        state.reports.unshift({
          id: `rep-${Date.now()}`,
          title: quickReportBtn.dataset.quickReport,
          loc: getCurrentStep().road,
          age: "ahora mismo",
          votes: 1,
          needed: 3,
          confidence: "pending",
          icon: quickReportBtn.dataset.quickReport.includes("radar") ? "radar_mobile" : "hazard"
        });
        renderCommunity();
        return;
      }

      const voteUp = e.target.closest("[data-vote-up]");
      if (voteUp) {
        const rep = state.reports.find((r) => r.id === voteUp.dataset.voteUp);
        if (rep) {
          rep.votes += 1;
          if (rep.votes >= rep.needed) rep.confidence = "confirmed";
          renderActiveView();
        }
        return;
      }

      const voteDown = e.target.closest("[data-vote-down]");
      if (voteDown) {
        state.reports = state.reports.filter((r) => r.id !== voteDown.dataset.voteDown);
        renderActiveView();
        return;
      }

      const vehBtn = e.target.closest("[data-select-veh]");
      if (vehBtn && !isMovingArt18Locked()) {
        state.activeVehicleId = vehBtn.dataset.selectVeh;
        renderActiveView();
        return;
      }

      const regBtn = e.target.closest("[data-region-id]");
      if (regBtn && !isMovingArt18Locked()) {
        const reg = state.regions.find((r) => r.id === regBtn.dataset.regionId);
        if (!reg) return;
        if (regBtn.dataset.regionAction === "remove") {
          reg.status = "available";
          reg.progress = 0;
          renderOfflineMaps();
        } else if (regBtn.dataset.regionAction === "download") {
          reg.status = "downloading";
          reg.progress = 15;
          renderOfflineMaps();
          const t = setInterval(() => {
            reg.progress += 25;
            if (reg.progress >= 100) {
              reg.progress = 100;
              reg.status = "downloaded";
              clearInterval(t);
            }
            if (state.activeView === "offline") renderOfflineMaps();
          }, 260);
        }
        return;
      }

      const profBtn = e.target.closest("[data-set-profile]");
      if (profBtn && !isMovingArt18Locked()) {
        applyProfilePreset(profBtn.dataset.setProfile);
        return;
      }

      const marginBtn = e.target.closest("[data-set-margin]");
      if (marginBtn && !isMovingArt18Locked()) {
        state.speedMargin = Number(marginBtn.dataset.setMargin);
        state.profile = "personalizado";
        renderActiveView();
        return;
      }

      const stepBtn = e.target.closest("[data-step-idx]");
      if (stepBtn) {
        state.stepIndex = Number(stepBtn.dataset.stepIdx);
        state.manualSpeedOverride = null;
        document.getElementById("mapInspector").classList.add("is-hidden");
        renderActiveView();
        return;
      }

      const demoLoad = e.target.closest("[data-action='load-demo-hud']");
      if (demoLoad) {
        state.stepIndex = 0;
        state.manualSpeedOverride = null;
        switchView("hud");
      }
    });

    // Controles superiores globales
    document.getElementById("themeToggleBtn").addEventListener("click", () => {
      state.theme = state.theme === "dark" ? "light" : "dark";
      renderActiveView();
    });

    document.getElementById("offlineToggleBtn").addEventListener("click", () => {
      state.offlineMode = !state.offlineMode;
      renderActiveView();
    });

    document.getElementById("globalProfileSelect").addEventListener("change", (e) => {
      applyProfilePreset(e.target.value);
    });

    document.getElementById("globalLangSelect").addEventListener("change", (e) => {
      state.lang = e.target.value;
      renderActiveView();
    });

    document.getElementById("homeStartHudBtn").addEventListener("click", () => {
      switchView("hud");
      startSimulation();
    });

    // Controles simulador HUD
    document.getElementById("simPlayPauseBtn").addEventListener("click", () => {
      state.playing ? pauseSimulation() : startSimulation();
    });
    document.getElementById("simPrevBtn").addEventListener("click", () => {
      pauseSimulation();
      state.manualSpeedOverride = null;
      state.stepIndex = (state.stepIndex - 1 + ROUTE_STEPS.length) % ROUTE_STEPS.length;
      renderActiveView();
    });
    document.getElementById("simNextBtn").addEventListener("click", () => {
      pauseSimulation();
      state.manualSpeedOverride = null;
      state.stepIndex = (state.stepIndex + 1) % ROUTE_STEPS.length;
      renderActiveView();
    });
    document.getElementById("simResetBtn").addEventListener("click", () => {
      pauseSimulation();
      state.stepIndex = 0;
      state.manualSpeedOverride = 0;
      renderActiveView();
    });
    document.getElementById("simSpeedMult").addEventListener("change", (e) => {
      state.playSpeedMult = Number(e.target.value);
      if (state.playing) startSimulation();
    });
    document.getElementById("manualSpeedSlider").addEventListener("input", (e) => {
      state.manualSpeedOverride = Number(e.target.value);
      updateGlobalChrome();
      renderHud();
    });

    // Botones gigantes conducción en HUD
    document.getElementById("hudMuteVoiceBtn").addEventListener("click", () => {
      state.voiceMuted = !state.voiceMuted;
      if (state.voiceMuted && "speechSynthesis" in window) {
        window.speechSynthesis.cancel();
      }
      renderHud();
    });
    document.getElementById("hudQuickReportBtn").addEventListener("click", () => {
      const step = getCurrentStep();
      state.reports.unshift({
        id: `rep-${Date.now()}`,
        title: "Peligro reportado por voz 1-toque",
        loc: step.road,
        age: "ahora mismo",
        votes: 1,
        needed: 3,
        confidence: "pending",
        icon: "hazard"
      });
      document.getElementById("voiceSubtitleText").textContent =
        `Reporte rápido emitido en ${step.road} con estado Pendiente (1/3).`;
      renderHud();
    });
    document.getElementById("hudConfirmAlertBtn").addEventListener("click", () => {
      const rep = state.reports[0];
      if (rep) {
        rep.votes += 1;
        if (rep.votes >= rep.needed) rep.confidence = "confirmed";
      }
      document.getElementById("voiceSubtitleText").textContent =
        "Confirmación registrada: gracias por mejorar la fiabilidad sin distraerte.";
      renderHud();
    });
    document.getElementById("hudDismissAlertBtn").addEventListener("click", () => {
      document.getElementById("voiceSubtitleText").textContent =
        "Marcado como ya no presente; se reducirá su prioridad en el corredor.";
    });

    // Controles de Mapa Canvas (Zoom, Pan, Inspector de hitos)
    document.getElementById("mapZoomInBtn").addEventListener("click", () => {
      state.mapZoom = Math.min(2.0, +(state.mapZoom + 0.2).toFixed(2));
      drawVectorMap();
    });
    document.getElementById("mapZoomOutBtn").addEventListener("click", () => {
      state.mapZoom = Math.max(0.85, +(state.mapZoom - 0.2).toFixed(2));
      drawVectorMap();
    });
    document.getElementById("mapRecenterBtn").addEventListener("click", () => {
      state.mapFollow = true;
      state.mapZoom = 1.0;
      drawVectorMap();
    });

    const canvas = document.getElementById("routeMapCanvas");
    let isDraggingMap = false;
    let dragStartX = 0;
    let dragStartY = 0;
    let dragMoved = 0;

    canvas.addEventListener("pointerdown", (e) => {
      isDraggingMap = true;
      dragStartX = e.clientX;
      dragStartY = e.clientY;
      dragMoved = 0;
    });

    canvas.addEventListener("pointermove", (e) => {
      if (!isDraggingMap) return;
      const dx = e.clientX - dragStartX;
      const dy = e.clientY - dragStartY;
      dragMoved += Math.hypot(dx, dy);
      if (dragMoved > 4) {
        state.mapFollow = false;
        state.mapOffsetX += dx;
        state.mapOffsetY += dy;
        dragStartX = e.clientX;
        dragStartY = e.clientY;
        drawVectorMap();
      }
    });

    window.addEventListener("pointerup", () => {
      isDraggingMap = false;
    });

    canvas.addEventListener("click", (e) => {
      if (dragMoved > 8) return;
      const rect = canvas.getBoundingClientRect();
      const scaleX = canvas.width / rect.width;
      const scaleY = canvas.height / rect.height;
      const cx = ((e.clientX - rect.left) * scaleX - state.mapOffsetX) / state.mapZoom;
      const cy = ((e.clientY - rect.top) * scaleY - state.mapOffsetY) / state.mapZoom;

      let closestIdx = -1;
      let minDist = 28;
      ROUTE_STEPS.forEach((st, idx) => {
        const pt = interpolateOnRoute(st.t);
        const dist = Math.hypot(cx - pt.x, cy - (pt.y - 18));
        if (dist < minDist) {
          minDist = dist;
          closestIdx = idx;
        }
      });

      if (closestIdx >= 0) {
        const st = ROUTE_STEPS[closestIdx];
        const insp = document.getElementById("mapInspector");
        insp.classList.remove("is-hidden");
        document.getElementById("mapInspectorBody").innerHTML = `
          <div><strong>${st.short} · ${st.road}</strong></div>
          <div>${st.maneuver}</div>
          <div>Límite: ${st.limit === null ? "-- (Desconocido)" : st.limit + " km/h"} ${confidenceBadgeHtml(st.limitConfidence)}</div>
          <button type="button" class="btn-primary btn-sm" data-step-idx="${closestIdx}">Saltar a este hito</button>
        `;
      }
    });

    document.getElementById("closeInspectorBtn").addEventListener("click", () => {
      document.getElementById("mapInspector").classList.add("is-hidden");
    });

    // Formularios
    document.getElementById("roadAiForm").addEventListener("submit", (e) => {
      e.preventDefault();
      if (isMovingArt18Locked()) return;
      const inp = document.getElementById("roadAiInput");
      const val = inp.value.trim();
      if (!val) return;
      appendRoadAiMessage(val, buildRoadAiReply(val));
      inp.value = "";
    });

    document.getElementById("communityDetailedForm").addEventListener("submit", (e) => {
      e.preventDefault();
      if (isMovingArt18Locked()) return;
      const title = document.getElementById("reportTypeSelect").value;
      const loc = document.getElementById("reportLocInput").value.trim() || "Tramo actual";
      state.reports.unshift({
        id: `rep-${Date.now()}`,
        title,
        loc,
        age: "ahora mismo",
        votes: 1,
        needed: 3,
        confidence: "pending",
        icon: title.includes("radar") ? "radar_mobile" : "hazard"
      });
      renderCommunity();
    });

    document.getElementById("addVehicleForm").addEventListener("submit", (e) => {
      e.preventDefault();
      if (isMovingArt18Locked()) return;
      const name = document.getElementById("newVehName").value.trim();
      if (!name) return;
      const type = document.getElementById("newVehType").value;
      const sticker = document.getElementById("newVehSticker").value;
      const id = `v-${Date.now()}`;
      state.vehicles.push({
        id,
        name,
        type,
        sticker,
        dims: type === "Camión > 3,5t" ? "8,5m · 3,8m alto · >3,5t" : "Estándar",
        maxHighway: type.includes("Camión") || type === "Furgoneta" ? 90 : 120
      });
      state.activeVehicleId = id;
      document.getElementById("newVehName").value = "";
      renderActiveView();
    });

    // Eventos de tabla de personalización granular
    document.getElementById("settingsContent").addEventListener("change", (e) => {
      if (isMovingArt18Locked()) return;
      const t = e.target;
      if (t.dataset.catToggle) {
        state.categories[t.dataset.catToggle].active = t.checked;
        state.profile = "personalizado";
        renderActiveView();
      } else if (t.dataset.catDist) {
        state.categories[t.dataset.catDist].dist = t.value === "auto" ? "auto" : Number(t.value);
        state.profile = "personalizado";
        renderActiveView();
      } else if (t.dataset.catAudio) {
        state.categories[t.dataset.catAudio].audio = t.value;
        state.profile = "personalizado";
        renderActiveView();
      } else if (t.id === "optColorblind") {
        state.colorblind = t.checked;
        renderActiveView();
      } else if (t.id === "optRealVoice") {
        state.realVoice = t.checked;
      } else if (t.id === "optShowPredict") {
        state.showPredictWidget = t.checked;
        renderActiveView();
      } else if (t.id === "optHapticVisual") {
        state.hapticVisual = t.checked;
      }
    });

    // Privacidad
    document.getElementById("privacyContent").addEventListener("change", (e) => {
      const t = e.target;
      if (t.id === "privLocalOnly") state.privacy.localOnly = t.checked;
      if (t.id === "privEphemeral") state.privacy.ephemeral = t.checked;
      if (t.id === "privTelemetry") state.privacy.telemetry = t.checked;
      if (t.id === "privFuzzing") state.privacy.fuzzing = t.checked;
    });

    document.getElementById("exportPrivacyJsonBtn").addEventListener("click", () => {
      const pre = document.getElementById("privacyJsonPreview");
      pre.classList.toggle("is-hidden");
      pre.textContent = JSON.stringify({
        simulado: true,
        privacidad: state.privacy,
        vehiculoActivo: getActiveVehicle(),
        perfilActivo: state.profile,
        margenVelocidadKmh: state.speedMargin
      }, null, 2);
    });

    document.getElementById("resetProtoStateBtn").addEventListener("click", () => {
      pauseSimulation();
      state.stepIndex = 0;
      state.manualSpeedOverride = 0;
      state.theme = "dark";
      state.offlineMode = false;
      applyProfilePreset("urbano");
    });

    // Cierre de modal
    document.getElementById("closeSupportModalBtn").addEventListener("click", () => {
      document.getElementById("supportModalBackdrop").classList.add("is-hidden");
    });

    // Botones del simulador de visión ROAD AI
    document.getElementById("simVisionWorkBtn").addEventListener("click", () => {
      state.roadAiVisionMode = "work";
      renderRoadAiVisionBox();
    });
    document.getElementById("simVisionThermalBtn").addEventListener("click", () => {
      state.roadAiVisionMode = "thermal";
      renderRoadAiVisionBox();
    });
    document.getElementById("simVisionResetBtn").addEventListener("click", () => {
      state.roadAiVisionMode = "idle";
      renderRoadAiVisionBox();
    });
  }

  // ------------------------------------------------------------------------
  // 11. Arranque Inicial
  // ------------------------------------------------------------------------
  bindEvents();
  renderActiveView();
})();
