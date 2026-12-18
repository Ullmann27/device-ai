/*
 * Holo-Deck · Android-Zusatz zur Kommando-03-Bühne (keine Originaldatei, wird von native-bridge.js nachgeladen).
 *
 * Zeigt nur, was Android liefert: vier Displays (D1–D4), ein Großbild oder ein Hologramm (holo-scene.js), eine Tafel,
 * einen Untertitel. Jeder Wert wird
 * hier noch einmal geprüft und begrenzt; Text wird ausschließlich als Text gesetzt, nie als Markup. Ohne Daten von
 * Android bleiben die Displays in Bereitschaft bzw. zeigen die echten Gerätewerte, die die Bühne ohnehin erhält.
 *
 * Gleichlauf mit der Stimme: Das Abbild einer Antwort bringt alles mit – was schon zu sehen ist und, in „queue“, was
 * noch auf die Stimme wartet. Erreicht die Stimme eine Stelle, gibt der leichte Hinweis (live) nur noch die Anzahl frei;
 * das Display steht dann im selben Bild, ohne auf ein weiteres Abbild zu warten.
 */
(() => {
  'use strict';
  if (window.ContinuumHolo) return;
  const SVG = 'http://www.w3.org/2000/svg';
  const SLOTS = Object.freeze(['D1', 'D2', 'D3', 'D4']);
  const BIG = 'GROSS', BOARD = 'TAFEL', SCENE = 'SZENE', ACT = 'AKT';
  const MAX_QUEUE = 32, MAX_ACTS = 16;
  const KINDS = new Set(['bars', 'line', 'ring', 'gauges', 'stat', 'compare', 'sources', 'steps', 'text', 'table',
    'timeline', 'video', 'image', 'computer', 'navigation']);
  const TONES = new Set(['cyan', 'violet', 'amber', 'green', 'red', 'blue']);
  const STEP_STATES = new Set(['DONE', 'ACTIVE', 'WAITING', 'FAILED']);
  const LINE_KINDS = new Set(['point', 'head', 'formula']);
  const VIDEO_STATES = new Set(['READY', 'LOADING', 'PLAYING', 'PAUSED', 'ERROR']);
  const MAX_ROWS = 6, MAX_POINTS = 48, MAX_BOARD = 8, MAX_IMAGE = 400000, MAX_ROUTE = 1500;
  const number = new Intl.NumberFormat('de-AT', {maximumFractionDigits: 2});

  const own = (object, key) => Object.prototype.hasOwnProperty.call(object, key);
  function text(value, max) {
    if (typeof value !== 'string') return '';
    const cut = value.replace(/[\u0000-\u001f\u007f]/g, ' ').trim().slice(0, max);
    return /[\uD800-\uDBFF]$/.test(cut) ? cut.slice(0, -1) : cut;
  }
  const finite = value => typeof value === 'number' && Number.isFinite(value) ? value : null;
  const tone = value => TONES.has(value) ? value : null;
  const clamp01 = value => Math.max(0, Math.min(1, value));
  const format = value => number.format(value);
  function shown(value) {
    // A value may arrive as a number (formatted here) or as an already written figure such as „5 h“.
    const numeric = finite(value);
    return numeric !== null ? format(numeric) : text(value, 16);
  }
  function el(tag, className, content) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (content !== undefined && content !== null) node.textContent = content;
    return node;
  }
  function svg(tag, attributes = {}) {
    const node = document.createElementNS(SVG, tag);
    for (const key in attributes) node.setAttribute(key, attributes[key]);
    return node;
  }
  function icon(path) {
    const root = svg('svg', {viewBox: '0 0 24 24', 'aria-hidden': 'true'});
    root.appendChild(svg('path', {d: path}));
    return root;
  }

  /* ---------- Prüfung der Daten ---------- */
  function rowsOf(value, max = MAX_ROWS) {
    const rows = [];
    for (const row of Array.isArray(value) ? value.slice(0, max) : []) {
      const label = text(row?.label, 40), amount = finite(row?.value);
      if (!label || amount === null) continue;
      rows.push({label, value: amount, tone: tone(row.tone), shown: text(row.shown, 14)});
    }
    return rows;
  }
  function seriesOf(value) {
    const series = [];
    for (const entry of Array.isArray(value) ? value.slice(0, 2) : []) {
      const points = (Array.isArray(entry?.points) ? entry.points : []).map(finite).filter(point => point !== null)
        .slice(0, MAX_POINTS);
      if (points.length >= 2) series.push({label: text(entry.label, 28), points});
    }
    return series;
  }
  function itemsOf(value, max, map) {
    const items = [];
    for (const entry of Array.isArray(value) ? value.slice(0, max) : []) {
      const item = entry && typeof entry === 'object' ? map(entry) : null;
      if (item) items.push(item);
    }
    return items;
  }
  function displayOf(value, big = false) {
    if (!value || typeof value !== 'object' || !KINDS.has(value.kind)) return null;
    if (big ? value.slot !== BIG : !SLOTS.includes(value.slot)) return null;
    const display = {slot: value.slot, kind: value.kind, title: text(value.title, 48), note: text(value.note, 70),
      unit: text(value.unit, 10), tone: tone(value.tone), live: value.live !== false};
    switch (value.kind) {
      case 'bars': {
        display.rows = rowsOf(value.rows);
        const max = finite(value.max);
        display.max = max !== null && max > 0 ? max : Math.max(0, ...display.rows.map(row => row.value));
        return display.rows.length ? display : null;
      }
      case 'line':
        display.series = seriesOf(value.series);
        display.from = text(value.from, 14); display.to = text(value.to, 14);
        return display.series.length ? display : null;
      case 'ring': {
        const amount = finite(value.value), max = finite(value.max);
        if (amount === null) return null;
        display.value = amount; display.max = max !== null && max > 0 ? max : 100; display.label = text(value.label, 50);
        return display;
      }
      case 'gauges':
        display.items = itemsOf(value.items, 3, entry => {
          const amount = finite(entry.value), label = text(entry.label, 12);
          const max = finite(entry.max);
          return amount === null || !label ? null :
            {label, value: amount, max: max !== null && max > 0 ? max : 100, unit: text(entry.unit, 4), tone: tone(entry.tone)};
        });
        return display.items.length ? display : null;
      case 'stat':
        display.value = shown(value.value); display.label = text(value.label, 90); display.delta = text(value.delta, 18);
        display.trend = ['up', 'down', 'flat'].includes(value.trend) ? value.trend : 'up';
        display.spark = (Array.isArray(value.spark) ? value.spark : []).map(finite).filter(point => point !== null)
          .slice(0, MAX_POINTS);
        return display.value ? display : null;
      case 'compare': {
        const side = entry => {
          const label = text(entry?.label, 28), amount = finite(entry?.value);
          return label && amount !== null ? {label, value: amount, shown: text(entry.shown, 14)} : null;
        };
        display.left = side(value.left); display.right = side(value.right);
        return display.left && display.right ? display : null;
      }
      case 'sources':
        display.items = itemsOf(value.items, 5, entry => {
          const label = text(entry.label, 90);
          return label ? {label, sub: text(entry.host, 60), id: text(entry.id, 64)} : null;
        });
        return display.items.length ? display : null;
      case 'steps':
        display.items = itemsOf(value.items, MAX_ROWS, entry => {
          const label = text(entry.label, 90);
          return label ? {label, state: STEP_STATES.has(entry.state) ? entry.state : 'WAITING'} : null;
        });
        return display.items.length ? display : null;
      case 'text':
        display.lead = text(value.lead, 90);
        display.lines = (Array.isArray(value.lines) ? value.lines.slice(0, 5) : []).map(line => text(line, 120)).filter(Boolean);
        return display.lead || display.lines.length ? display : null;
      case 'table':
        display.columns = (Array.isArray(value.columns) ? value.columns.slice(0, 4) : []).map(cell => text(cell, 18));
        display.rows = (Array.isArray(value.rows) ? value.rows.slice(0, 5) : []).filter(Array.isArray)
          .map(row => row.slice(0, 4).map(cell => finite(cell) !== null ? format(cell) : text(cell, 26)));
        return display.columns.length >= 2 && display.rows.length ? display : null;
      case 'timeline':
        display.items = itemsOf(value.items, 5, entry => {
          const label = text(entry.label, 80);
          return label ? {label, when: text(entry.when, 16)} : null;
        });
        return display.items.length ? display : null;
      case 'video':
        display.headline = text(value.headline, 120); display.channel = text(value.channel, 60);
        display.duration = text(value.duration, 12);
        display.state = VIDEO_STATES.has(value.state) ? value.state : 'READY';
        display.thumb = imageOf(value.thumbDataUri);
        return display.headline ? display : null;
      case 'image':
        display.image = imageOf(value.dataUri);
        return display.image ? display : null;
      case 'computer': {
        // The desktop agent as a window on the stage: a framed screen, its state, and the spot it is about to touch.
        const sc = value.screen && typeof value.screen === 'object' ? value.screen : {};
        display.app = text(sc.app, 40) || display.title || 'Computer';
        display.status = ['LIVE', 'PAUSIERT', 'FREIGABE', 'HALT'].includes(sc.status) ? sc.status : 'LIVE';
        display.thumb = imageOf(sc.thumbDataUri);
        display.halt = sc.halt === true;
        // Width to height of the picture; with it the window keeps the picture's proportions and the marker its spot.
        const aspect = finite(sc.aspect);
        display.aspect = aspect !== null && aspect >= .2 && aspect <= 5 ? aspect : null;
        const m = value.marker && typeof value.marker === 'object' ? value.marker : null;
        const mx = m ? finite(m.x) : null, my = m ? finite(m.y) : null;
        display.marker = mx !== null && my !== null ? {
          x: Math.min(1, Math.max(0, mx)), y: Math.min(1, Math.max(0, my)),
          label: text(m.label, 60), mode: m.mode === 'machen' ? 'machen' : 'zeigen'} : null;
        return display;
      }
      case 'navigation': {
        // Continuum Navigation on the stage: the entry ("Wohin?", or the route before the drive) or the drive (road into
        // the distance, the lane to be in, the next turn, and a traffic line that reroutes, with the source Android
        // names – none is made up here). The hard routing logic lives elsewhere.
        const MAN = ['geradeaus', 'links', 'rechts', 'leicht-links', 'leicht-rechts', 'scharf-links', 'scharf-rechts', 'wenden', 'ziel'];
        display.maneuver = MAN.includes(value.maneuver) ? value.maneuver : 'geradeaus';
        display.street = text(value.street, 60);
        display.distance = finite(value.distanceMeters);
        display.eta = text(value.eta, 20);
        display.speed = finite(value.speedKmh);
        display.destination = text(value.destination, 60);
        display.lanes = (Array.isArray(value.lanes) ? value.lanes.slice(0, 6) : [])
          .map(e => e && typeof e === 'object' ? {active: e.active === true, dir: text(e.dir, 40)} : null).filter(Boolean);
        display.ground = value.mode === 'fuss' ? 'fuss' : 'auto';
        display.phase = value.phase === 'eingabe' ? 'eingabe' : (display.street || display.distance !== null ? 'fahrt' : 'eingabe');
        const t = value.traffic && typeof value.traffic === 'object' ? value.traffic : null;
        display.traffic = t && (text(t.text, 90) || t.reroute) ? {
          source: text(t.source, 16) || 'Verkehr', text: text(t.text, 90),
          reroute: text(t.reroute, 60), saved: text(t.saved, 24)} : null;
        // The live map (holo-map.js): own position, heading, the route and its alternatives. Without it, or while the
        // map has no data, the drawn road stays.
        display.map = mapOf(value.map);
        display.camera = value.camera === true;
        return display;
      }
      default:
        return null;
    }
  }
  /** A place as [latitude, longitude]; anything else (strings, out of range) is not a place. */
  function placeOf(value) {
    if (!Array.isArray(value) || value.length !== 2) return null;
    const lat = finite(value[0]), lon = finite(value[1]);
    return lat !== null && lon !== null && Math.abs(lat) <= 85.05 && Math.abs(lon) <= 180 ? [lat, lon] : null;
  }
  function placesOf(value) {
    return (Array.isArray(value) ? value.slice(0, MAX_ROUTE) : []).map(placeOf).filter(Boolean);
  }
  /**
   * Android's map of the drive: {position, bearing, accuracyMeters, route, alternatives, zoom, pitch, attribution},
   * bounded. The attribution names the route service (it is shown with the drive, with or without the live map).
   */
  function mapOf(value) {
    if (!value || typeof value !== 'object' || Array.isArray(value)) return null;
    const position = placeOf(value.position), route = placesOf(value.route);
    if (!position && route.length < 2) return null;
    const bearing = finite(value.bearing), accuracy = finite(value.accuracyMeters);
    const zoom = finite(value.zoom), pitch = finite(value.pitch);
    return {position, route: route.length >= 2 ? route : [],
      bearing: bearing === null ? null : Math.round((((bearing % 360) + 360) % 360) * 10) / 10,
      accuracy: accuracy !== null && accuracy >= 0 && accuracy <= 5000 ? accuracy : null,
      alternatives: itemsOf(value.alternatives, 3, entry => {
        const path = placesOf(entry.route), delta = finite(entry.deltaMinutes);
        return path.length < 2 ? null : {route: path, label: text(entry.label, 40),
          deltaMinutes: delta === null ? null : Math.max(-600, Math.min(600, Math.round(delta)))};
      }),
      zoom: zoom === null ? 16.5 : Math.max(3, Math.min(19, zoom)),
      pitch: pitch === null ? 60 : Math.max(0, Math.min(70, pitch)),
      credit: text(value.attribution, 90)};
  }
  function imageOf(value) {
    return typeof value === 'string' && value.length <= MAX_IMAGE &&
      /^data:image\/(?:jpeg|png|webp);base64,[A-Za-z0-9+/=]+$/.test(value) ? value : null;
  }
  /**
   * A hologram: what holo-scene.js can draw of Android's scene, with the steps reached so far. Without the drawer, or
   * when nothing of the scene can be read, there is no hologram.
   */
  function sceneOf(value) {
    const drawer = window.ContinuumHoloScene;
    if (!drawer || !value || typeof value !== 'object' || value.kind !== 'scene' || value.slot !== SCENE) return null;
    const scene = drawer.sceneOf(value);
    if (!scene) return null;
    // The drawer reads scene and steps itself (show() takes them as they arrived; what it read once cannot be read
    // again: angles are already turned into radians). Read here only to decide whether there is a hologram at all.
    const acts = (Array.isArray(value.acts) ? value.acts.slice(0, MAX_ACTS) : []).filter(act => drawer.actOf(act));
    return {slot: SCENE, kind: 'scene', title: text(scene.title, 80), tone: 'cyan', live: true,
      scene: {kind: 'scene', title: value.title, parts: value.parts}, acts};
  }
  function boardOf(value) {
    if (!value || typeof value !== 'object') return null;
    const lines = itemsOf(value.lines, MAX_BOARD, entry => {
      const line = text(entry.text, 160);
      return line ? {text: line, state: STEP_STATES.has(entry.state) ? entry.state : 'DONE',
        kind: LINE_KINDS.has(entry.kind) ? entry.kind : 'point'} : null;
    });
    return lines.length ? {title: text(value.title, 80), lines} : null;
  }
  /** Android's holo packet. Anything malformed is simply absent; a missing revision means no packet at all. */
  function holoOf(value) {
    if (!value || typeof value !== 'object' || !Number.isSafeInteger(value.revision) || value.revision < 0) return null;
    const displays = new Map();
    for (const entry of Array.isArray(value.displays) ? value.displays.slice(0, 8) : []) {
      const display = displayOf(entry);
      if (display && !displays.has(display.slot)) displays.set(display.slot, display);
    }
    // What still waits for the voice, in the order it will appear. An entry that cannot be read keeps its place
    // (null), so that the count Android releases always means the same entries.
    const queue = [];
    for (const entry of Array.isArray(value.queue) ? value.queue.slice(0, MAX_QUEUE) : []) {
      if (entry?.slot === BOARD) {const board = boardOf(entry.board); queue.push(board ? {slot: BOARD, board} : null);}
      else if (entry?.slot === ACT) {const act = window.ContinuumHoloScene?.actOf(entry.act) ? entry.act : null; queue.push(act ? {slot: ACT, act} : null);}
      else if (entry?.slot === SCENE) {const display = sceneOf(entry); queue.push(display ? {slot: SCENE, display} : null);}
      else {const display = displayOf(entry, entry?.slot === BIG); queue.push(display ? {slot: display.slot, display} : null);}
    }
    return {revision: value.revision, open: value.open === true, cinema: value.mode === 'cinema',
      title: text(value.title, 140), focus: focusOf(value.focus),
      caption: text(value.caption, 260), displays, board: boardOf(value.board),
      big: value.big?.slot === SCENE ? sceneOf(value.big) : displayOf(value.big, true),
      screen: screenOf(value.screen), shown: Number.isSafeInteger(value.shown) && value.shown >= 0 ? value.shown : 0, queue};
  }
  const focusOf = value => SLOTS.includes(value) || value === BIG || value === SCENE ? value : null;
  /**
   * Welt-Blick (snapshot field worldPins; the bridge passes it only for this conversation): the places it looked up
   * as pins on the Earth, turned towards the first. Only finite coordinates and plain text are taken from the record.
   */
  const MAX_PINS = 8;
  function globeOf(value) {
    if (!window.ContinuumHoloScene || !value || typeof value !== 'object' || value.kind !== 'worldPins' || !Array.isArray(value.pins)) return null;
    const pins = [];
    for (const pin of value.pins.slice(0, MAX_PINS)) {
      const lat = finite(pin?.lat), lon = finite(pin?.lon);
      if (lat === null || lon === null || Math.abs(lat) > 90 || Math.abs(lon) > 180) continue;
      pins.push({id: 'ort' + (pins.length + 1), shape: 'pin', on: 'erde', lat, lon, tone: pins.length ? 'cyan' : 'amber',
        label: text(pin.label, 40)});
    }
    if (!pins.length) return null;
    const title = text(value.title, 80) || 'Welt-Blick';
    // The Earth itself carries no label, so that the places get the few labels the drawer sets.
    return {slot: SCENE, kind: 'scene', title, tone: 'cyan', live: true, globe: text(value.credit, 80),
      scene: {kind: 'scene', title, parts: [{id: 'erde', shape: 'sphere', size: [0.5], skin: 'earth'}, ...pins]},
      acts: [{op: 'view', to: 'near', part: 'ort1'}]};
  }
  /**
   * The globe stands on the large screen like a standing instrument: only while the answer brings no film, large
   * display or hologram of its own and nothing on D1/D2 (the large screen stands in their place).
   */
  const withGlobe = (state, globe) => state && globe && !state.cinema && !state.big && !state.displays.has('D1') &&
    !state.displays.has('D2') ? {...state, big: globe} : state;
  /**
   * One waiting entry becomes visible. Same rule as on Android: the large screen stands in place of D1 and D2; a
   * hologram stands where the large screen stands and collects the steps that follow it.
   */
  function reveal(state, entry) {
    if (entry.slot === BOARD) state.board = entry.board;
    else if (entry.slot === BIG || entry.slot === SCENE) state.big = entry.display;
    else if (entry.slot === ACT) {
      if (state.big?.kind === 'scene' && state.big.acts.length < MAX_ACTS) state.big = {...state.big, acts: [...state.big.acts, entry.act]};
    }
    else {state.displays.set(entry.slot, entry.display); if (entry.slot === 'D1' || entry.slot === 'D2') state.big = null;}
  }
  function screenOf(value) {
    if (!value || typeof value !== 'object') return null;
    return {note: text(value.note, 140), state: VIDEO_STATES.has(value.state) ? value.state : 'READY',
      thumb: imageOf(value.thumbDataUri)};
  }

  /* ---------- Zeichnen der Display-Inhalte ---------- */
  function drawBars(display) {
    const root = el('div', 'holo-bars');
    for (const row of display.rows) {
      const line = el('div', 'holo-bar');
      if (row.tone) line.dataset.tone = row.tone;
      const value = el('span', 'holo-bar-value', row.shown || format(row.value));
      if (display.unit && !row.shown) value.appendChild(el('small', '', display.unit));
      const track = el('span', 'holo-bar-track'), fill = el('i', 'holo-bar-fill');
      fill.style.setProperty('--v', String(display.max > 0 ? clamp01(row.value / display.max) : 0));
      track.appendChild(fill);
      line.append(el('span', 'holo-bar-label', row.label), value, track);
      root.appendChild(line);
    }
    return root;
  }
  function pathOf(points, low, high, width, height) {
    const span = high - low || 1, step = width / (points.length - 1);
    return points.map((point, index) =>
      (index ? 'L' : 'M') + (index * step).toFixed(1) + ' ' + (height - (point - low) / span * height).toFixed(1)).join(' ');
  }
  function drawLine(display) {
    const root = el('div', 'holo-line'), plot = el('div', 'holo-line-plot');
    const all = display.series.flatMap(series => series.points);
    const low = Math.min(...all), high = Math.max(...all), W = 300, H = 100;
    const chart = svg('svg', {viewBox: `0 -4 ${W} ${H + 8}`, preserveAspectRatio: 'none', 'aria-hidden': 'true'});
    const defs = svg('defs'), gradient = svg('linearGradient', {id: 'holo-area', x1: 0, y1: 0, x2: 0, y2: 1});
    gradient.append(svg('stop', {offset: 0, 'stop-color': '#45f3ff', 'stop-opacity': .34}),
      svg('stop', {offset: 1, 'stop-color': '#45f3ff', 'stop-opacity': 0}));
    defs.appendChild(gradient); chart.appendChild(defs);
    for (const y of [0, H / 2, H]) chart.appendChild(svg('line', {class: 'grid', x1: 0, x2: W, y1: y, y2: y}));
    display.series.forEach((series, index) => {
      const path = pathOf(series.points, low, high, W, H);
      if (!index) chart.appendChild(svg('path', {class: 'area', d: `${path} L${W} ${H} L0 ${H} Z`}));
      chart.appendChild(svg('path', {class: index ? 'curve second' : 'curve', d: path, pathLength: 1}));
    });
    plot.appendChild(chart);
    const last = display.series[0].points.at(-1);
    plot.appendChild(el('span', 'holo-line-peak', format(last) + (display.unit ? ' ' + display.unit : '')));
    root.appendChild(plot);
    if (display.series.some(series => series.label)) {
      const legend = el('div', 'holo-legend');
      for (const series of display.series) legend.appendChild(el('span', '', series.label || 'Reihe'));
      root.appendChild(legend);
    } else if (display.from || display.to) {
      const axis = el('div', 'holo-line-axis');
      axis.append(el('span', '', display.from), el('span', '', display.to));
      root.appendChild(axis);
    }
    return root;
  }
  function ring(value, max, unit, label, color) {
    const root = el('div', 'holo-ring'), plot = el('div', 'holo-ring-plot');
    const chart = svg('svg', {viewBox: '0 0 44 44', 'aria-hidden': 'true'});
    chart.append(svg('circle', {class: 'ticks', cx: 22, cy: 22, r: 20.4, pathLength: 100}),
      svg('circle', {class: 'track', cx: 22, cy: 22, r: 15.9155, pathLength: 100}));
    const arc = svg('circle', {class: 'value', cx: 22, cy: 22, r: 15.9155, pathLength: 100});
    arc.style.setProperty('--v', String(clamp01(value / max)));
    if (color) arc.style.stroke = `var(--h-${color})`;
    chart.appendChild(arc); plot.appendChild(chart);
    const figure = el('span', 'holo-ring-number', format(value));
    if (unit) figure.appendChild(el('small', '', unit));
    plot.appendChild(figure); root.appendChild(plot);
    if (label) root.appendChild(el('span', 'holo-ring-label', label));
    return root;
  }
  function drawStat(display) {
    const root = el('div', 'holo-stat'), value = el('div', 'holo-stat-value', display.value);
    if (display.unit) value.appendChild(el('small', '', display.unit));
    root.appendChild(value);
    if (display.label) root.appendChild(el('div', 'holo-stat-label', display.label));
    if (display.delta) {const delta = el('span', 'holo-delta', display.delta); delta.dataset.trend = display.trend; root.appendChild(delta);}
    if (display.spark.length >= 2) {
      const chart = svg('svg', {class: 'holo-spark', viewBox: '0 0 300 30', preserveAspectRatio: 'none', 'aria-hidden': 'true'});
      chart.appendChild(svg('path', {d: pathOf(display.spark, Math.min(...display.spark), Math.max(...display.spark), 300, 30)}));
      root.appendChild(chart);
    }
    return root;
  }
  function drawCompare(display) {
    const root = el('div', 'holo-compare'), row = el('div', 'holo-compare-row');
    const side = entry => {
      const node = el('div', 'holo-compare-side'), figure = el('b', '', entry.shown || format(entry.value));
      node.append(figure, el('span', '', entry.label));
      return node;
    };
    row.append(side(display.left), el('span', 'holo-compare-vs', 'VS'), side(display.right));
    const split = el('div', 'holo-compare-split');
    for (const entry of [display.left, display.right]) {
      const part = el('i'); part.style.setProperty('--share', String(Math.max(.02, Math.abs(entry.value)))); split.appendChild(part);
    }
    root.append(row, split);
    return root;
  }
  function drawList(display, marks) {
    const root = el('ol', 'holo-list');
    display.items.forEach((item, index) => {
      const line = el('li');
      if (item.state) line.dataset.state = item.state;
      if (item.id) line.dataset.holoSource = item.id;
      const mark = marks ? (item.state === 'DONE' ? '✓' : item.state === 'ACTIVE' ? '▸' : item.state === 'FAILED' ? '×' : '·')
        : String(index + 1).padStart(2, '0');
      line.append(el('span', 'n', mark), el('span', 't', item.label));
      if (item.sub) line.appendChild(el('span', 's', item.sub));
      root.appendChild(line);
    });
    return root;
  }
  function drawText(display) {
    const root = el('div', 'holo-text');
    if (display.lead) root.appendChild(el('div', 'lead', display.lead));
    for (const line of display.lines) root.appendChild(el('div', 'line', line));
    return root;
  }
  function drawTable(display) {
    const root = el('table', 'holo-table'), head = el('tr');
    for (const column of display.columns) head.appendChild(el('th', '', column));
    root.appendChild(head);
    for (const row of display.rows) {
      const line = el('tr');
      for (let index = 0; index < display.columns.length; index++) line.appendChild(el('td', '', row[index] ?? ''));
      root.appendChild(line);
    }
    return root;
  }
  function drawTimeline(display) {
    const root = el('ol', 'holo-timeline');
    for (const item of display.items) {
      const line = el('li');
      if (item.when) line.appendChild(el('b', '', item.when));
      line.appendChild(el('span', '', item.label));
      root.appendChild(line);
    }
    return root;
  }
  function drawVideo(display) {
    const root = el('div', 'holo-video'), meta = el('div', 'holo-video-meta');
    root.dataset.state = display.state;
    if (display.thumb) root.style.backgroundImage = `url("${display.thumb}")`;
    root.appendChild(el('span', 'holo-video-play'));
    meta.appendChild(el('b', '', display.headline));
    const sub = [display.channel, display.duration].filter(Boolean).join(' · ');
    if (sub) meta.appendChild(el('span', '', sub));
    root.appendChild(meta);
    return root;
  }
  function navDistance(d) {
    if (d === null || d === undefined) return '';
    return d < 950 ? `${Math.round(d / 10) * 10} m` : `${(d / 1000).toFixed(1).replace('.', ',')} km`;
  }
  const NAV_LABEL = {geradeaus: 'geradeaus', links: 'links abbiegen', rechts: 'rechts abbiegen',
    'leicht-links': 'leicht links halten', 'leicht-rechts': 'leicht rechts halten',
    'scharf-links': 'scharf links', 'scharf-rechts': 'scharf rechts', wenden: 'bitte wenden', ziel: 'Ziel erreicht'};
  function navWordmark() {
    const mark = el('div');
    mark.style.cssText = 'display:flex;align-items:center;gap:8px;padding:8px 12px 6px;font-size:11px;letter-spacing:3px;' +
      'color:#8fe6ff;text-shadow:0 0 10px rgba(90,210,255,0.6);';
    const dot = el('span'); dot.style.cssText = 'width:7px;height:7px;border-radius:50%;background:#6ff0ff;box-shadow:0 0 8px #6ff0ff;';
    const a = el('b', '', 'CONTINUUM'); a.style.cssText = 'font-weight:700;';
    const b = el('span', '', 'NAVIGATION'); b.style.cssText = 'color:#cdeffb;opacity:0.85;';
    mark.append(dot, a, b);
    return mark;
  }
  /** The drawn road into the distance: the lanes, the one to be in, and the arrow of the next turn. */
  function roadOf(display, fit) {
    const W = 300, Htop = 46, Hbot = 206;
    const lx = t => 46 + 86 * t, rx = t => 254 - 86 * t, laneX = (f, t) => lx(t) + (rx(t) - lx(t)) * f;
    const svgEl = svg('svg', {viewBox: `0 0 ${W} 210`, preserveAspectRatio: fit,
      style: 'position:absolute;inset:0;width:100%;height:100%;', 'aria-hidden': 'true'});
    svgEl.appendChild(svg('polygon', {points: `${lx(0)},${Hbot} ${rx(0)},${Hbot} ${rx(1)},${Htop} ${lx(1)},${Htop}`,
      fill: 'rgba(14,30,44,0.92)', stroke: 'rgba(120,205,235,0.5)', 'stroke-width': 1.5}));
    const lanes = display.lanes.length ? display.lanes : [{active: true}];
    const N = lanes.length;
    lanes.forEach((lane, i) => {
      if (!lane.active) return;
      const f0 = i / N, f1 = (i + 1) / N;
      svgEl.appendChild(svg('polygon', {
        points: `${laneX(f0, 0)},${Hbot} ${laneX(f1, 0)},${Hbot} ${laneX(f1, 1)},${Htop} ${laneX(f0, 1)},${Htop}`,
        fill: 'rgba(90,210,250,0.2)'}));
    });
    for (let i = 1; i < N; i++) {
      svgEl.appendChild(svg('line', {x1: laneX(i / N, 0), y1: Hbot, x2: laneX(i / N, 1), y2: Htop,
        stroke: 'rgba(150,215,240,0.55)', 'stroke-width': 1.4, 'stroke-dasharray': '7 8'}));
    }
    // Slight and sharp turns keep their angle (a slight right at an exit is not drawn as a right-angle turn).
    const dir = {'leicht-rechts': 'slightRight', 'leicht-links': 'slightLeft', 'scharf-rechts': 'sharpRight',
      'scharf-links': 'sharpLeft'}[display.maneuver] ?? (/links/.test(display.maneuver) ? 'left'
      : /rechts/.test(display.maneuver) ? 'right' : display.maneuver === 'wenden' ? 'uturn'
      : display.maneuver === 'ziel' ? 'ziel' : 'straight');
    const arrows = {
      straight: {d: 'M150,168 L150,96', head: '150,78 139,98 161,98'},
      right: {d: 'M150,168 L150,120 Q150,106 164,106 L198,106', head: '214,106 194,96 194,116'},
      left: {d: 'M150,168 L150,120 Q150,106 136,106 L102,106', head: '86,106 106,96 106,116'},
      slightRight: {d: 'M150,168 L150,128 Q150,116 158,108 L182,84', head: '193.3,72.7 174.9,76.9 189.1,91.1'},
      slightLeft: {d: 'M150,168 L150,128 Q150,116 142,108 L118,84', head: '106.7,72.7 125.1,76.9 110.9,91.1'},
      sharpRight: {d: 'M150,168 L150,118 Q150,98 160,108 L184,132', head: '195.3,143.3 191.1,124.9 176.9,139.1'},
      sharpLeft: {d: 'M150,168 L150,118 Q150,98 140,108 L116,132', head: '104.7,143.3 108.9,124.9 123.1,139.1'},
      uturn: {d: 'M166,170 L166,116 A20,20 0 0 0 126,116 L126,150', head: '126,166 116,148 136,148'}};
    if (dir === 'ziel') {
      svgEl.appendChild(svg('circle', {cx: 150, cy: 110, r: 16, fill: 'none', stroke: '#6ff0ff', 'stroke-width': 3}));
      svgEl.appendChild(svg('circle', {cx: 150, cy: 110, r: 5, fill: '#6ff0ff'}));
    } else {
      const a = arrows[dir];
      svgEl.appendChild(svg('path', {d: a.d, fill: 'none', stroke: 'rgba(60,150,185,0.55)', 'stroke-width': 13, 'stroke-linecap': 'round', 'stroke-linejoin': 'round'}));
      svgEl.appendChild(svg('path', {d: a.d, fill: 'none', stroke: '#6ff0ff', 'stroke-width': 6, 'stroke-linecap': 'round', 'stroke-linejoin': 'round'}));
      svgEl.appendChild(svg('polygon', {points: a.head, fill: '#6ff0ff'}));
    }
    return svgEl;
  }
  function drawNavigation(display) {
    const root = el('div', 'holo-nav');
    root.style.cssText = 'position:relative;display:flex;flex-direction:column;width:100%;border-radius:10px;overflow:hidden;' +
      'background:radial-gradient(120% 80% at 50% 0%,rgba(14,32,48,0.96),rgba(5,12,20,0.98));' +
      'border:1px solid rgba(110,200,235,0.3);box-shadow:0 0 20px rgba(80,180,220,0.16),inset 0 0 0 1px rgba(160,220,240,0.05);';
    root.appendChild(navWordmark());
    if (display.phase === 'eingabe') {
      const body = el('div'); body.style.cssText = 'flex:1 1 auto;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:14px;padding:10px 18px 22px;';
      const q = el('div', '', 'Wohin?'); q.style.cssText = 'font-size:34px;font-weight:700;color:#eaf7fd;text-shadow:0 0 16px rgba(90,210,255,0.5);';
      const chip = el('div', '', display.destination || 'Ziel sagen oder eintippen');
      chip.style.cssText = 'max-width:86%;padding:10px 16px;border-radius:999px;font-size:13px;' +
        (display.destination ? 'color:#071320;background:#6ff0ff;box-shadow:0 0 16px rgba(90,210,255,0.5);font-weight:600;'
          : 'color:#9fd4e8;background:rgba(18,36,52,0.9);border:1px solid rgba(110,200,235,0.35);');
      body.append(q, chip);
      root.appendChild(body);
      return root;
    }
    // drive phase: the road into the distance with the lane to be in and the next turn
    const head = el('div'); head.style.cssText = 'display:flex;align-items:baseline;gap:10px;padding:0 14px 6px;';
    const dist = el('b', '', navDistance(display.distance)); dist.style.cssText = 'font-size:26px;font-weight:700;color:#6ff0ff;text-shadow:0 0 12px rgba(90,210,255,0.5);';
    const man = el('span', '', NAV_LABEL[display.maneuver] || 'geradeaus'); man.style.cssText = 'font-size:15px;color:#eaf7fd;';
    head.append(dist, man); root.appendChild(head);
    if (display.street) {const st = el('div', '', display.street); st.style.cssText = 'padding:0 14px 4px;font-size:12px;color:#9fd4e8;'; root.appendChild(st);}
    const plot = el('div'); plot.style.cssText = 'position:relative;width:100%;height:200px;flex:0 0 auto;';
    plot.appendChild(roadOf(display, 'none'));
    if (display.speed !== null || display.eta) {
      const foot = el('div'); foot.style.cssText = 'position:absolute;left:10px;bottom:8px;display:flex;gap:8px;align-items:center;font-size:11px;color:#bfe6f5;';
      if (display.speed !== null) {const sp = el('span', '', `${Math.round(display.speed)} km/h`); sp.style.cssText = 'padding:2px 7px;border-radius:5px;background:rgba(10,24,36,0.85);border:1px solid rgba(110,200,235,0.3);'; foot.appendChild(sp);}
      if (display.eta) {const et = el('span', '', display.eta); et.style.cssText = 'padding:2px 7px;border-radius:5px;background:rgba(10,24,36,0.85);border:1px solid rgba(110,200,235,0.3);'; foot.appendChild(et);}
      plot.appendChild(foot);
    }
    root.appendChild(plot);
    if (display.traffic) {
      const t = display.traffic, band = el('div');
      band.style.cssText = 'display:flex;flex-direction:column;gap:2px;padding:7px 12px;background:rgba(40,28,8,0.92);border-top:1px solid rgba(255,190,70,0.5);';
      const line1 = el('div'); line1.style.cssText = 'display:flex;align-items:center;gap:7px;font-size:11px;color:#ffd890;';
      const tag = el('b', '', t.source); tag.style.cssText = 'color:#071320;background:#febc2e;border-radius:4px;padding:1px 6px;font-size:10px;letter-spacing:.5px;';
      line1.append(tag, el('span', '', t.text || 'Verkehrsmeldung')); band.appendChild(line1);
      if (t.reroute) {
        const line2 = el('div', '', '\u21BB Neue Route: ' + t.reroute + (t.saved ? ' · ' + t.saved : ''));
        line2.style.cssText = 'font-size:11px;color:#8fe6ff;';
        band.appendChild(line2);
      }
      root.appendChild(band);
    }
    return root;
  }
  /* ---------- Navigation auf dem Großbild: Live-Karte (holo-map.js) oder gezeichnete Straße, Manöver, Spuren ---------- */
  const NAV_ICON = {
    geradeaus: ['M12 21V4', 'M6 10l6-6 6 6'],
    links: ['M16 21v-9a3 3 0 0 0-3-3H5', 'M9 5L5 9l4 4'],
    rechts: ['M8 21v-9a3 3 0 0 1 3-3h8', 'M15 5l4 4-4 4'],
    'leicht-links': ['M15 21v-6.5a3 3 0 0 0-.9-2.1L7 5.5', 'M7 11.5v-6h6'],
    'leicht-rechts': ['M9 21v-6.5a3 3 0 0 1 .9-2.1L17 5.5', 'M17 11.5v-6h-6'],
    'scharf-links': ['M16 21V7a3 3 0 0 0-5.1-2.1L5 11', 'M5 5.5V11h5.5'],
    'scharf-rechts': ['M8 21V7a3 3 0 0 1 5.1-2.1L19 11', 'M19 5.5V11h-5.5'],
    wenden: ['M15 21V9a5 5 0 0 0-10 0v6', 'M2 12l3 3 3-3'],
    ziel: ['M6 21V4', 'M6 4h11l-2.5 3.5L17 11H6']};
  /** The arrows of one lane from its direction text ("links", "geradeaus;rechts", …); unknown words go straight. */
  function laneDirections(value) {
    const found = [];
    for (const word of String(value || '').toLowerCase().split(/[;|,+/ ]+/)) {
      const key = own(NAV_ICON, word) && word !== 'ziel' ? word : word === 'left' ? 'links' : word === 'right' ? 'rechts' :
        word === 'through' || word === 'gerade' ? 'geradeaus' : null;
      if (key && !found.includes(key)) found.push(key);
    }
    return found.length ? found.slice(0, 3) : ['geradeaus'];
  }
  function navIcon(kinds, className) {
    const root = svg('svg', {viewBox: '0 0 24 24', class: className, 'aria-hidden': 'true'});
    for (const kind of kinds) for (const d of NAV_ICON[kind] || NAV_ICON.geradeaus) root.appendChild(svg('path', {d}));
    return root;
  }
  const NAV_MAP_NOTE = {
    loading: 'Live-Karte wird geladen …',
    idle: 'Live-Karte nicht verfügbar: Android meldet gerade keine Fahrt mit Karte.',
    off: 'Live-Karte aus: Das Internet ist ausgeschaltet – die gezeichnete Straße bleibt.',
    ask: 'Live-Karte aus: Internet steht auf „Fragen“, und für diese Fahrt gilt keine Kartenfreigabe. Sag „Route neu berechnen“ und erlaube die Freigabe – dann kommt die Karte zurück.',
    none: 'Live-Karte nicht verfügbar: Es antwortet kein Kartenkanal – die gezeichnete Straße bleibt.',
    offline: 'Live-Karte nicht verfügbar: Der Kartendienst ist gerade nicht erreichbar (kein Netz?) – die gezeichnete Straße bleibt.',
    nogl: 'Live-Karte nicht verfügbar: Hier steht kein WebGL zum Zeichnen bereit.',
    failed: 'Live-Karte konnte nicht geladen werden – die gezeichnete Straße bleibt.'};
  /**
   * Without a live map the drawn road stays; the map is asked again after this long (once, by a single timer – no loop):
   * the channel's own answers (internet off, no drive) cost nothing, the tile server is asked more rarely. No WebGL stays.
   */
  const NAV_MAP_RETRY_MS = {idle: 5000, off: 5000, ask: 5000, none: 15000, offline: 60000, failed: 60000, nogl: Infinity};
  const NAV_CAMERA_NOTE = {
    loading: 'Kamera wird geöffnet …',
    on: 'Kamera-Ansicht · Pfeile nach der Route, keine erkannte Fahrspur',
    tap: 'Kamera bereit – zum Starten antippen.',
    rest: 'Kamera ruht: Ein laufendes Kamerabild gibt es nur auf der vollen Stufe der Bühne (nicht bei Wärme oder Rechnen).',
    denied: 'Kamera nicht freigegeben – die Karte bleibt.',
    none: 'Keine Kamera verfügbar – die Karte bleibt.',
    lost: 'Kamera-Bild abgebrochen (vom System beendet) – die Karte bleibt.'};
  /** The camera cannot show a picture: the map takes its place again. */
  const NAV_CAMERA_GIVES_WAY = ['denied', 'none', 'rest', 'lost'];
  let mapCode = null;
  /** holo-map.js (and through it MapLibre) is loaded only when a drive asks for the live map or the camera. */
  function loadMapCode() {
    if (window.ContinuumHoloMap) return Promise.resolve(window.ContinuumHoloMap);
    if (mapCode) return mapCode;
    mapCode = new Promise((resolve, reject) => {
      const code = el('script'); code.src = 'holo-map.js'; code.async = true;
      code.addEventListener('load', () => window.ContinuumHoloMap ? resolve(window.ContinuumHoloMap) : reject(new Error('holo-map')));
      code.addEventListener('error', () => reject(new Error('holo-map')));
      document.head.appendChild(code);
    });
    mapCode.catch(() => {mapCode = null;});
    return mapCode;
  }
  /**
   * The drive on the large screen. It stays for the whole drive: a new position only moves the map (no new drawing),
   * a changed instruction only changes its text. It fits itself to its screen (no zoom), so nothing is cut off. Before
   * the drive (entry phase with a route) the same map shows the whole route; the drive then keeps that map.
   */
  function navigationView() {
    const root = el('div', 'holo-drive'); root.dataset.fit = 'self'; root.dataset.map = 'none';
    const ground = el('div', 'holo-drive-ground'), road = el('div', 'holo-drive-road'), mapHost = el('div', 'holo-drive-map');
    const cameraHost = el('div', 'holo-drive-camera');
    ground.append(road, mapHost, cameraHost);
    const mark = el('div', 'holo-drive-mark'); mark.append(el('i'), el('b', '', 'CONTINUUM'), el('span', '', 'NAVIGATION'));
    const card = el('div', 'holo-drive-card'), turnIcon = el('div', 'holo-drive-turn'), what = el('div', 'holo-drive-what');
    const distance = el('b', 'holo-drive-distance'), action = el('span', 'holo-drive-action'), street = el('span', 'holo-drive-street');
    what.append(distance, action, street); card.append(turnIcon, what);
    const lanes = el('div', 'holo-drive-lanes');
    const ask = el('div', 'holo-drive-ask'), question = el('b', '', 'Wohin?'), target = el('span');
    ask.append(question, target);
    const note = el('div', 'holo-drive-note');
    const foot = el('div', 'holo-drive-foot'), chips = el('div', 'holo-drive-chips'), traffic = el('div', 'holo-drive-traffic');
    foot.append(chips, traffic);
    const attribution = el('div', 'holo-drive-attribution');
    const start = el('button', 'holo-drive-start', 'Kamera starten'); start.type = 'button';
    // Instruction, lanes and the honest line stand in one column: each below the other, none over the other.
    const head = el('div', 'holo-drive-head'); head.append(card, lanes, note);
    root.append(ground, el('i', 'holo-drive-shade'), ask, head, mark, foot, attribution, start);
    let live = null, camera = null, dead = false, last = null, mapState = null, cameraState = null;
    // What the honest line says about the map: kept while the map is asked again, so the line does not flicker.
    let mapNote = null, retryAt = 0, retryTimer = 0;
    let textKey = '', roadKey = '';
    const tileCredit = el('span'), routeCredit = el('span');
    attribution.append(tileCredit, routeCredit);

    function setNote() {
      const drive = last?.phase === 'fahrt';
      const value = drive && last.camera ? NAV_CAMERA_NOTE[cameraState] ?? '' :
        drive && mapNote && mapNote !== 'on' ? NAV_MAP_NOTE[mapNote] ?? '' : '';
      if (note.textContent !== value) note.textContent = value;
      note.dataset.empty = String(!value);
      root.dataset.map = drive && last.camera && cameraState === 'on' ? 'camera' : mapState === 'on' ? 'on' : 'none';
      // The map's sources while it shows; the route service whenever Android names it (also over the drawn road).
      const tiles = root.dataset.map === 'on' ? window.ContinuumHoloMap?.attribution ?? '' : '';
      const route = last?.map?.credit ?? '';
      if (tileCredit.textContent !== tiles) tileCredit.textContent = tiles;
      if (routeCredit.textContent !== route) routeCredit.textContent = route;
      attribution.dataset.empty = String(!tiles && !route);
      start.dataset.on = String(last?.camera === true && cameraState === 'tap');
    }
    function stopRetry() {
      if (retryTimer) clearTimeout(retryTimer);
      retryTimer = 0; retryAt = 0;
    }
    function reportMap(state) {
      if (dead) return;
      mapState = state;
      // Asked again while the line names why not: that line stays until the new answer.
      if (state !== 'loading' || !NAV_MAP_RETRY_MS[mapNote]) mapNote = state;
      const wait = NAV_MAP_RETRY_MS[state];
      if (wait) {
        // This map shows nothing: down with it, the drawn road takes over; one timer asks again later.
        live?.destroy(); live = null; mapHost.replaceChildren();
        stopRetry();
        retryAt = performance.now() + wait;
        if (Number.isFinite(wait)) retryTimer = setTimeout(() => {retryTimer = 0; retryAt = 0; if (!dead && last) update(last);}, wait);
      }
      setNote();
    }
    // When the camera cannot show a picture (refused, missing, resting, lost) the map takes its place again.
    function reportCamera(state) {if (!dead) {cameraState = state; setNote(); if (last) update(last);}}
    start.addEventListener('click', event => {event.preventDefault(); camera?.play();});

    function texts(display) {
      const key = JSON.stringify([display.phase, display.maneuver, display.distance, display.street, display.destination,
        display.eta, display.speed, display.lanes, display.traffic, display.ground, previewWanted(display)]);
      if (key === textKey) return;
      textKey = key;
      root.dataset.phase = display.phase;
      question.textContent = previewWanted(display) && display.destination ? 'Route' : 'Wohin?';
      target.textContent = display.destination || 'Ziel sagen oder eintippen';
      target.dataset.set = String(!!display.destination);
      turnIcon.replaceChildren(navIcon([display.maneuver], 'holo-drive-arrow'));
      distance.textContent = navDistance(display.distance);
      action.textContent = NAV_LABEL[display.maneuver] || 'geradeaus';
      street.textContent = display.street;
      lanes.replaceChildren();
      for (const lane of display.lanes) {
        const box = el('span', 'holo-drive-lane'); box.dataset.active = String(lane.active);
        box.appendChild(navIcon(laneDirections(lane.dir), 'holo-drive-lane-arrow'));
        lanes.appendChild(box);
      }
      lanes.dataset.empty = String(!display.lanes.length);
      chips.replaceChildren();
      const chip = (value, kind) => {if (value) {const node = el('span', 'holo-drive-chip', value); node.dataset.kind = kind; chips.appendChild(node);}};
      chip(display.speed !== null ? `${Math.round(display.speed)} km/h` : '', 'speed');
      chip(display.eta, 'eta');
      chip(display.destination, 'goal');
      chip(display.ground === 'fuss' ? 'zu Fuß' : '', 'mode');
      traffic.replaceChildren();
      traffic.dataset.empty = String(!display.traffic);
      if (display.traffic) {
        const t = display.traffic, first = el('div', 'holo-drive-traffic-line');
        first.append(el('b', '', t.source), el('span', '', t.text || 'Verkehrsmeldung'));
        traffic.appendChild(first);
        if (t.reroute) traffic.appendChild(el('div', 'holo-drive-reroute', '\u21BB Neue Route: ' + t.reroute + (t.saved ? ' · ' + t.saved : '')));
      }
      const nextRoad = JSON.stringify([display.maneuver, display.lanes]);
      if (nextRoad !== roadKey) {roadKey = nextRoad; road.replaceChildren(roadOf(display, 'xMidYMax meet'));}
    }
    // The camera view stands in for the map: never both at once (heat). Refused, missing, resting or lost, the map
    // returns. Before the drive (entry phase) a route from Android is shown whole on the same map ("Wie komme ich nach …?").
    const cameraWanted = display => display.phase === 'fahrt' && display.camera;
    const previewWanted = display => display.phase === 'eingabe' && (display.map?.route.length ?? 0) >= 2;
    const mapWanted = display => display.phase === 'fahrt' ? !!display.map &&
      (!cameraWanted(display) || NAV_CAMERA_GIVES_WAY.includes(cameraState)) : previewWanted(display);
    const mapView = display => display.phase === 'fahrt' ? display.map : {...display.map, overview: true};
    function update(display) {
      if (dead) return;
      last = display;
      texts(display);
      const wantCamera = cameraWanted(display), wantMap = mapWanted(display);
      if (wantMap) {
        if (live) live.update(mapView(display));
        else if (mapState !== 'starting' && performance.now() >= retryAt) {
          mapState = 'starting'; setNote();
          loadMapCode().then(code => {
            if (dead || live || !last || !mapWanted(last)) {if (mapState === 'starting') mapState = null; return;}
            live = code.create(mapHost, reportMap,
              () => [head, foot, ask, mark, attribution].map(node => node.getBoundingClientRect()));
            live.update(mapView(last));
          }).catch(() => reportMap('failed'));
        }
      } else if (live || mapState) {
        live?.destroy(); live = null; mapState = null; mapNote = null; stopRetry(); mapHost.replaceChildren();
      }
      if (wantCamera) {
        if (camera) camera.update(display);
        else if (cameraState !== 'starting') {
          cameraState = 'starting';
          loadMapCode().then(code => {
            if (dead || camera || !last?.camera) {if (cameraState === 'starting') cameraState = null; return;}
            camera = code.camera(cameraHost, reportCamera); camera.update(last);
          }).catch(() => reportCamera('none'));
        }
      } else if (camera || cameraState) {camera?.destroy(); camera = null; cameraState = null; cameraHost.replaceChildren();}
      setNote();
    }
    return {root, update,
      resize() {live?.resize(); camera?.resize?.();},
      destroy() {dead = true; stopRetry(); live?.destroy(); camera?.destroy(); live = null; camera = null;}};
  }
  function drawComputer(display) {
    const root = el('div', 'holo-computer');
    root.style.cssText = 'position:relative;display:flex;flex-direction:column;width:100%;height:100%;border-radius:10px;overflow:hidden;' +
      'background:linear-gradient(180deg,rgba(10,22,34,0.92),rgba(6,14,22,0.96));border:1px solid rgba(120,200,230,0.28);' +
      'box-shadow:0 0 18px rgba(80,170,210,0.18),inset 0 0 0 1px rgba(160,220,240,0.06);';
    const bar = el('div');
    bar.style.cssText = 'display:flex;align-items:center;gap:8px;padding:7px 10px;background:rgba(16,30,44,0.9);' +
      'border-bottom:1px solid rgba(120,200,230,0.18);font-size:11px;color:#a6dae8;';
    const dots = el('span'); dots.style.cssText = 'display:inline-flex;gap:4px;';
    for (const c of ['#ff5f57', '#febc2e', '#28c840']) {
      const d = el('span'); d.style.cssText = `width:8px;height:8px;border-radius:50%;background:${c};opacity:0.85;`; dots.appendChild(d);
    }
    bar.appendChild(dots);
    const name = el('b', 'holo-computer-app'); name.style.cssText = 'font-weight:600;letter-spacing:.3px;'; bar.appendChild(name);
    const stat = el('span', 'holo-computer-state');
    stat.style.cssText = 'margin-left:auto;display:inline-flex;align-items:center;gap:5px;font-size:10px;letter-spacing:.6px;';
    const sdot = el('span'); sdot.style.cssText = 'width:7px;height:7px;border-radius:50%;';
    stat.append(sdot, el('span')); bar.appendChild(stat); root.appendChild(bar);
    // The screen keeps the picture's proportions; the device picture itself (native-bridge.js) lies in the frame.
    const screen = el('div', 'holo-computer-screen');
    screen.style.cssText = 'position:relative;flex:1 1 auto;min-height:0;display:flex;align-items:center;justify-content:center;container-type:size;';
    const frame = el('div', 'holo-computer-frame'); frame.style.cssText = 'position:relative;flex:none;';
    const live = el('div', 'holo-computer-live'); live.style.cssText = 'position:absolute;inset:0;overflow:hidden;';
    frame.appendChild(live); screen.appendChild(frame); root.appendChild(screen);
    updateComputer(root, display);
    return root;
  }
  const pictures = new WeakMap();
  /** Changes a shown computer window in place: no new entrance, and a device picture lying in it stays where it is. */
  function updateComputer(root, display) {
    const name = root.querySelector('.holo-computer-app'), stat = root.querySelector('.holo-computer-state');
    const screen = root.querySelector('.holo-computer-screen'), frame = root.querySelector('.holo-computer-frame');
    name.textContent = display.app || 'Computer';
    const col = {LIVE: '#28c840', PAUSIERT: '#febc2e', FREIGABE: '#36a9ff', HALT: '#ff5f57'}[display.status] || '#28c840';
    stat.style.color = col; stat.lastChild.textContent = display.status;
    stat.firstChild.style.background = col; stat.firstChild.style.boxShadow = `0 0 6px ${col}`;
    const fit = display.thumb && display.aspect ? display.aspect : null;
    screen.style.background = display.thumb ? '#05101a' :
      'repeating-linear-gradient(0deg,rgba(90,160,200,0.06) 0 1px,transparent 1px 26px),' +
      'repeating-linear-gradient(90deg,rgba(90,160,200,0.06) 0 1px,transparent 1px 26px),#071320';
    frame.style.width = fit ? `min(100cqw,calc(100cqh * ${fit}))` : '100%';
    frame.style.height = fit ? `min(100cqh,calc(100cqw / ${fit}))` : '100%';
    const picture = display.thumb ? `url("${display.thumb}") center/${fit ? '100% 100%' : 'cover'} no-repeat` : 'none';
    if (pictures.get(frame) !== picture) {pictures.set(frame, picture); frame.style.background = picture;}
    let wrap = frame.querySelector('.holo-computer-marker');
    if (!display.marker) wrap?.remove();
    else {
      const mcol = display.marker.mode === 'machen' ? '#febc2e' : '#5fd0ff';
      if (!wrap) {
        wrap = el('div', 'holo-computer-marker');
        wrap.style.cssText = 'position:absolute;transform:translate(-50%,-50%);pointer-events:none;';
        const ring = el('div'); ring.style.cssText = 'width:34px;height:34px;border-radius:50%;border:2px solid;';
        const core = el('div');
        core.style.cssText = 'position:absolute;left:50%;top:50%;width:7px;height:7px;border-radius:50%;transform:translate(-50%,-50%);';
        const tag = el('div');
        tag.style.cssText = 'position:absolute;left:24px;top:-6px;white-space:nowrap;font-size:10px;color:#eaf6fb;background:rgba(10,24,36,0.92);border:1px solid;border-radius:5px;padding:2px 6px;';
        tag.append(el('span'), el('span'));
        wrap.append(ring, core, tag); frame.appendChild(wrap);
      }
      const [ring, core, tag] = wrap.children;
      wrap.style.left = (display.marker.x * 100).toFixed(2) + '%'; wrap.style.top = (display.marker.y * 100).toFixed(2) + '%';
      ring.style.borderColor = mcol; ring.style.boxShadow = `0 0 12px ${mcol},inset 0 0 8px ${mcol}`;
      core.style.background = mcol; core.style.boxShadow = `0 0 8px ${mcol}`;
      tag.hidden = !display.marker.label; tag.style.borderColor = mcol;
      tag.firstChild.textContent = display.marker.label;
      tag.lastChild.textContent = display.marker.mode === 'machen' ? ' · macht' : ' · zeigt'; tag.lastChild.style.color = mcol;
    }
    let halt = root.querySelector('.holo-computer-halt');
    if (!display.halt) halt?.remove();
    else if (!halt) {
      halt = el('div', 'holo-computer-halt', '\u25A0 HALT');
      halt.style.cssText = 'position:absolute;right:8px;bottom:8px;font-size:10px;color:#ff8a84;background:rgba(40,8,8,0.85);' +
        'border:1px solid rgba(255,95,87,0.6);border-radius:5px;padding:3px 7px;letter-spacing:.5px;pointer-events:none;';
      root.appendChild(halt);
    }
  }
  function drawBody(display) {
    switch (display.kind) {
      case 'computer': return drawComputer(display);
      case 'navigation': return drawNavigation(display);
      case 'bars': return drawBars(display);
      case 'line': return drawLine(display);
      case 'ring': return ring(display.value, display.max, display.unit, display.label, null);
      case 'gauges': {
        const root = el('div', 'holo-gauges');
        for (const item of display.items) root.appendChild(ring(item.value, item.max, item.unit, item.label, item.tone));
        return root;
      }
      case 'stat': return drawStat(display);
      case 'compare': return drawCompare(display);
      case 'sources': return drawList(display, false);
      case 'steps': return drawList(display, true);
      case 'text': return drawText(display);
      case 'table': return drawTable(display);
      case 'timeline': return drawTimeline(display);
      case 'video': return drawVideo(display);
      default: {
        const image = el('div', 'holo-image'); image.style.backgroundImage = `url("${display.image}")`; return image;
      }
    }
  }
  function drawIdle() {
    const root = el('div', 'holo-idle'), mark = svg('svg', {viewBox: '0 0 54 54', 'aria-hidden': 'true'});
    mark.append(svg('circle', {cx: 27, cy: 27, r: 20}), svg('circle', {cx: 27, cy: 27, r: 11}),
      svg('path', {d: 'M27 3v10M27 41v10M3 27h10M41 27h10'}));
    root.append(mark, el('span', '', 'BEREIT'));
    return root;
  }

  /* ---------- Aufbau ---------- */
  let host = null, root = null, stage = null, parts = null, mounted = false;
  let current = null, ambient = null, override = null, androidOpen = false, zoom = null, liveFocus = undefined, liveCaption = undefined;
  let typing = false;
  const signatures = new Map(), boardSignatures = [];
  let bigSignature = '', sceneHost = null, picked = null, navView = null;
  let beamFrame = 0, layoutFrame = 0;

  function build() {
    stage = document.querySelector('.center-stage .presence');
    if (!stage || root) return !!root;
    root = el('div'); root.id = 'holo-deck'; root.setAttribute('aria-label', 'Holo-Deck');
    const back = el('div', 'holo-back');
    const floor = el('div', 'holo-floor'); floor.appendChild(el('i'));
    back.append(el('i', 'holo-stars'), el('i', 'holo-horizon'), floor, el('i', 'holo-pillar l'), el('i', 'holo-pillar r'),
      el('i', 'holo-emitter'));
    const beams = svg('svg', {class: 'holo-beams', 'aria-hidden': 'true'});
    const defs = svg('defs'), fill = svg('linearGradient', {id: 'holo-beam-fill', gradientUnits: 'userSpaceOnUse'});
    fill.append(svg('stop', {offset: 0, 'stop-color': '#7ff7ff', 'stop-opacity': .6}),
      svg('stop', {offset: .5, 'stop-color': '#5aa2ff', 'stop-opacity': .3}),
      svg('stop', {offset: 1, 'stop-color': '#a678ff', 'stop-opacity': .16}));
    const stroke = svg('linearGradient', {id: 'holo-beam-stroke', gradientUnits: 'userSpaceOnUse'});
    stroke.append(svg('stop', {offset: 0, 'stop-color': '#bffcff', 'stop-opacity': .9}),
      svg('stop', {offset: 1, 'stop-color': '#a678ff', 'stop-opacity': .55}));
    defs.append(fill, stroke);
    const beam = svg('g', {class: 'holo-beam'}), cone = svg('polygon', {fill: 'url(#holo-beam-fill)'});
    const lineA = svg('line', {class: 'holo-beam-edge'}), lineB = svg('line', {class: 'holo-beam-edge'});
    const lineC = svg('line', {class: 'holo-beam-line'});
    beam.append(cone, lineA, lineB, lineC); beams.append(defs, beam);

    const hud = el('header', 'holo-hud'), brand = el('span', 'holo-brand');
    brand.append(el('b', '', 'CONTINUUM'), el('strong', '', 'HOLO-DECK'));
    const topic = el('span', 'holo-topic'), chip = el('span', 'holo-chip', 'BEREIT'), clock = el('span', 'holo-clock');
    const exit = el('button', 'holo-icon'); exit.type = 'button'; exit.dataset.holo = 'exit';
    exit.setAttribute('aria-label', 'Holo-Deck verlassen'); exit.title = 'Holo-Deck verlassen';
    exit.appendChild(icon('M9 4H4v5M15 4h5v5M4 15v5h5M20 15v5h-5M9 9l-5-5M15 9l5-5M9 15l-5 5M15 15l5 5'));
    hud.append(brand, topic, clock, chip, exit);

    const slots = new Map();
    for (const name of SLOTS) {
      const slot = el('div', 'holo-slot'); slot.dataset.slot = name; slot.dataset.live = 'false';
      const pane = el('article', 'holo-pane'); pane.setAttribute('role', 'button'); pane.tabIndex = 0;
      pane.dataset.holo = 'zoom'; pane.dataset.slot = name;
      const head = el('div', 'holo-head');
      const title = el('span', 'holo-title', 'Bereit');
      head.append(el('span', 'holo-tag', name), title, el('i', 'holo-led'));
      const body = el('div', 'holo-body'), foot = el('div', 'holo-foot'), note = el('span');
      foot.append(note, el('i'));
      pane.append(head, body, foot, el('i', 'holo-scan'));
      slot.appendChild(pane);
      slots.set(name, {slot, pane, title, body, note});
    }
    const screen = el('div', 'holo-screen'), screenBox = el('div'), screenNote = el('span', 'holo-screen-note');
    screenBox.appendChild(screenNote);
    // The large screen for one display; it shares the place of the video screen.
    const big = el('article', 'holo-pane holo-big'), bigHead = el('div', 'holo-head'), bigTitle = el('span', 'holo-title');
    const bigTag = el('span', 'holo-tag', 'GROSSBILD');
    bigHead.append(bigTag, bigTitle, el('i', 'holo-led'));
    const bigBody = el('div', 'holo-body'), bigFoot = el('div', 'holo-foot'), bigNote = el('span');
    bigFoot.append(bigNote, el('i'));
    big.append(bigHead, bigBody, bigFoot, el('i', 'holo-scan'));
    screen.append(screenBox, big);

    const caption = el('div', 'holo-caption'), eq = el('span', 'holo-eq'), captionText = el('div', 'holo-caption-text');
    for (let index = 0; index < 5; index++) eq.appendChild(el('i'));
    caption.append(eq, captionText);

    const board = el('section', 'holo-board'); board.dataset.empty = 'true';
    const boardHead = el('div', 'holo-board-head'), boardTitle = el('span'), boardCount = el('em');
    boardHead.append(el('b', '', 'TAFEL'), boardTitle, boardCount);
    const boardLines = el('ol', 'holo-board-lines');
    board.append(boardHead, boardLines);

    const dock = el('footer', 'holo-dock');
    const key = (name, label, path) => {
      const button = el('button', 'holo-key'); button.type = 'button'; button.dataset.holo = name;
      button.append(icon(path), el('span', '', label));
      return button;
    };
    const keyboard = key('keyboard', 'Tippen', 'M3 6h18v12H3zM7 10h.01M11 10h.01M15 10h.01M7 14h10');
    const mic = el('button', 'holo-mic'); mic.type = 'button'; mic.dataset.holo = 'mic';
    mic.setAttribute('aria-label', 'Sprechen'); mic.title = 'Sprechen';
    mic.appendChild(icon('M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3ZM5 11v1a7 7 0 0 0 14 0v-1M12 19v3M8 22h8'));
    const stop = key('stop', 'Stopp', 'M7 7h10v10H7z'); stop.style.visibility = 'hidden';
    dock.append(keyboard, mic, stop);

    root.append(back, beams, hud, ...[...slots.values()].map(entry => entry.slot), screen, caption, board, dock);
    stage.insertBefore(root, stage.firstChild);
    parts = {slots, topic, chip, clock, caption, captionText, board, boardTitle, boardCount, boardLines, beam, cone, lineA, lineB, lineC,
      fill, stroke, stop, screen, screenBox, screenNote, big, bigTag, bigTitle, bigBody, bigNote};
    tick();

    // The way in, shown in the normal stage next to the room's headline.
    const topline = stage.querySelector('.presence-topline');
    if (topline && !topline.querySelector('.holo-enter')) {
      const enter = el('button', 'holo-enter'); enter.type = 'button'; enter.dataset.holo = 'enter';
      enter.append(icon('M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5M9 12h6M12 9v6'), el('span', '', 'HOLO-DECK'));
      topline.appendChild(enter);
    }
    document.addEventListener('click', onClick, true);
    document.addEventListener('keydown', event => {
      if ((event.key === 'Enter' || event.key === ' ') && event.target?.dataset?.holo === 'zoom') {
        event.preventDefault(); toggleZoom(event.target.dataset.slot);
      } else if (event.key === 'Escape' && isOpen()) {event.preventDefault(); setOpen(false, true);}
    });
    if (typeof ResizeObserver === 'function') new ResizeObserver(() => scheduleLayout()).observe(stage);
    window.addEventListener('resize', scheduleLayout);
    return true;
  }
  function onClick(event) {
    const target = event.target.closest?.('[data-holo]');
    if (!target) return;
    const action = target.dataset.holo;
    if (action === 'zoom') {
      const source = event.target.closest('[data-holo-source]');
      if (source && host?.send) {event.preventDefault(); event.stopImmediatePropagation(); host.send('open-source', source.dataset.holoSource); return;}
      toggleZoom(target.dataset.slot); return;
    }
    event.preventDefault(); event.stopImmediatePropagation();
    if (action === 'enter') setOpen(true, true);
    else if (action === 'exit') setOpen(false, true);
    else if (action === 'mic') host?.send?.('route', 'voice-input');
    else if (action === 'stop') host?.send?.('route', 'stop');
    else if (action === 'keyboard') {
      // Typing happens in the normal stage. The room is only set aside: it returns by itself once the request runs.
      typing = true; override = false; setOpen(false, false);
      const field = document.querySelector('#command-input');
      if (field && document.visibilityState === 'visible') field.focus({preventScroll: false});
    }
  }
  function tick() {
    // The device's own clock, hours and minutes; redrawn only when the minute changes.
    const now = new Date(), value = String(now.getHours()).padStart(2, '0') + ':' + String(now.getMinutes()).padStart(2, '0');
    if (!parts || parts.clock.textContent === value) return;
    parts.clock.textContent = value;
    if (isOpen()) renderDisplays();
  }
  function toggleZoom(slot) {
    zoom = zoom === slot ? null : slot;
    if (zoom) root.dataset.zoom = zoom; else delete root.dataset.zoom;
    scheduleLayout();
  }
  const isOpen = () => document.body.classList.contains('holo-on');
  function setOpen(open, byOwner) {
    if (byOwner) {override = open; typing = false; host?.send?.('route', open ? 'holo-on' : 'holo-off');}
    if (isOpen() === open) return;
    document.body.classList.toggle('holo-on', open);
    root?.setAttribute('aria-hidden', String(!open));
    if (!open) {zoom = null; if (root) delete root.dataset.zoom; clearCoreSize();}
    // The live map draws only while the room is open; it comes back with the room.
    if (parts && current) renderScreen();
    scheduleLayout();
    host?.placeComputer?.();
  }

  /* ---------- Lage von Kopf, Kugel und Lichtstrahl ---------- */
  function clearCoreSize() {
    for (const name of ['--holo-orb-w', '--holo-orb-h', '--holo-orb-top', '--holo-av-w', '--holo-av-h', '--holo-av-top'])
      stage?.style.removeProperty(name);
  }
  function scheduleLayout() {
    if (layoutFrame || !root) return;
    layoutFrame = requestAnimationFrame(() => {layoutFrame = 0; layout();});
  }
  function layout() {
    // Every way out still reports the screen: a closed or set-aside room must take Android's player away with it.
    if (!isOpen() || !stage) {reportScreen(); return;}
    const system = stage.querySelector('.presence-system');
    if (!system) {reportScreen(); return;}
    const cell = system.getBoundingClientRect();
    if (cell.width < 40 || cell.height < 40) {reportScreen(); return;}
    // The head keeps its proportions; the sphere is a little larger and may reach behind the displays.
    const narrow = window.innerWidth < 700;
    const avatarHeight = Math.min(cell.height * (narrow ? 1.02 : .7), cell.width * (narrow ? .95 : 1.66));
    const avatarWidth = avatarHeight * (narrow ? 1.12 : .82);
    const orbHeight = avatarHeight * 1.08, orbWidth = Math.max(avatarWidth * 1.1, orbHeight * .82);
    const top = Math.max(0, (cell.height - orbHeight) / (narrow ? 2 : 2.6));
    const set = (name, value) => stage.style.setProperty(name, Math.round(value) + 'px');
    set('--holo-orb-w', orbWidth); set('--holo-orb-h', orbHeight); set('--holo-orb-top', top);
    set('--holo-av-w', avatarWidth); set('--holo-av-h', avatarHeight); set('--holo-av-top', top + (orbHeight - avatarHeight) * .62);
    fitBig();
    placeBeam();
    reportScreen();
  }
  /**
   * The large screen shows the same drawing as a display, enlarged as a whole so that it fills the screen: first by
   * the width, then – if it would be too tall – by the height. Measured once per change of content or size.
   */
  function fitBig() {
    const content = parts.bigBody.firstElementChild;
    if (!content || stage.dataset.holoMode !== 'big') return;   // a hologram fits itself to its screen
    // The drive fits itself to the screen (a map must not be zoomed: its picture and its touch points would part).
    if (content.dataset.fit === 'self') {content.style.zoom = ''; navView?.resize(); return;}
    const width = parts.bigBody.clientWidth, height = parts.bigBody.clientHeight;
    if (width < 40 || height < 40) return;
    const fills = parts.bigBody.dataset.fill === 'true';
    let scale = Math.max(1, Math.min(3, width / 420));
    content.style.zoom = String(Math.round(scale * 100) / 100);
    if (!fills) {
      const tall = content.getBoundingClientRect().height;
      if (tall > height && tall > 0) {
        // Too tall even unenlarged: it is made smaller rather than cut off at the bottom.
        scale = Math.max(.5, scale * height / tall * .97);
        content.style.zoom = String(Math.round(scale * 100) / 100);
      }
    }
  }
  function placeBeam() {
    const focus = effectiveFocus();
    const onBig = (focus === BIG && stage.dataset.holoMode === 'big') || (focus === SCENE && stage.dataset.holoMode === 'scene');
    const target = onBig ? {pane: parts.big} : focus ? parts.slots.get(focus) : null;
    const system = stage.querySelector('.presence-system');
    if (!target || !system || (!onBig && (target.slot.dataset.live !== 'true' || (zoom && zoom !== focus)))) {
      parts.beam.dataset.on = 'false'; return;
    }
    const base = stage.getBoundingClientRect(), cell = system.getBoundingClientRect(), pane = target.pane.getBoundingClientRect();
    const orb = (stage.querySelector('.orb-zone') || system).getBoundingClientRect();
    if (!pane.width || !cell.width || !orb.width) {parts.beam.dataset.on = 'false'; return;}
    const narrow = window.innerWidth < 700;
    const centerX = orb.left + orb.width / 2 - base.left, centerY = orb.top + orb.height * .44 - base.top;
    let ax, ay, bx, by;
    if (onBig) {             // the large screen above the head: the beam lands on its lower edge
      ax = pane.left + pane.width * .36 - base.left; bx = pane.right - pane.width * .36 - base.left; ay = by = pane.bottom - base.top - 3;
    } else if (narrow) {     // displays below the head: the beam lands on the top edge
      ax = pane.left + pane.width * .2 - base.left; bx = pane.right - pane.width * .2 - base.left; ay = by = pane.top - base.top + 3;
    } else {                 // displays beside the head: the beam lands on the inner edge
      const left = pane.left + pane.width / 2 < cell.left + cell.width / 2;
      ax = bx = (left ? pane.right - 3 : pane.left + 3) - base.left;
      ay = pane.top + pane.height * .2 - base.top; by = pane.bottom - pane.height * .2 - base.top;
    }
    // The beam leaves the sphere at its rim, towards the display, so it never crosses the face.
    const midX = (ax + bx) / 2, midY = (ay + by) / 2, dx = midX - centerX, dy = midY - centerY, length = Math.hypot(dx, dy) || 1;
    const rim = Math.min(orb.width * (narrow ? .2 : .13), length * .5);
    const originX = centerX + dx / length * rim, originY = centerY + dy / length * rim;
    const round = value => Math.round(value * 10) / 10;
    parts.cone.setAttribute('points', `${round(originX)},${round(originY)} ${round(ax)},${round(ay)} ${round(bx)},${round(by)}`);
    for (const [line, x, y] of [[parts.lineA, ax, ay], [parts.lineB, bx, by], [parts.lineC, midX, midY]]) {
      line.setAttribute('x1', round(originX)); line.setAttribute('y1', round(originY));
      line.setAttribute('x2', round(x)); line.setAttribute('y2', round(y));
    }
    for (const gradient of [parts.fill, parts.stroke]) {
      gradient.setAttribute('x1', round(originX)); gradient.setAttribute('y1', round(originY));
      gradient.setAttribute('x2', round(midX)); gradient.setAttribute('y2', round(midY));
    }
    parts.beam.dataset.on = 'true';
  }
  let reportedScreen = '';
  /** Tells Android where the cinema screen is (CSS pixels of this page), so that its player can sit exactly on it. */
  function reportScreen() {
    if (!host?.screen) return;
    const cinema = isOpen() && stage?.dataset.holoMode === 'cinema';
    const box = cinema && parts?.screenBox ? parts.screenBox.getBoundingClientRect() : null;
    const value = box && box.width > 40 ? [box.left, box.top, box.width, box.height].map(Math.round).join(',') : '';
    if (value === reportedScreen) return;
    reportedScreen = value; host.screen(value);
  }

  /* ---------- Inhalte ---------- */
  function ambientDisplays() {
    const state = ambient || {}, displays = new Map();
    const gauges = [];
    if (finite(state.cpu) !== null) gauges.push({label: 'CPU', value: Math.round(state.cpu), unit: '%', tone: 'cyan'});
    if (finite(state.ram) !== null) gauges.push({label: 'RAM', value: Math.round(state.ram), unit: '%', tone: 'violet'});
    if (finite(state.battery) !== null) gauges.push({label: 'AKKU', value: Math.round(state.battery), unit: '%', tone: 'green'});
    if (gauges.length) displays.set('D1', {slot: 'D1', kind: 'gauges', title: 'System', note: 'Messwerte dieses Geräts', items: gauges});
    const rows = (state.core || []).filter(row => Array.isArray(row) && row.length === 2);
    if (rows.length) displays.set('D2', {slot: 'D2', kind: 'table', title: 'Kern', note: '', tone: 'violet',
      columns: ['Bereich', 'Zustand'], rows});
    if (state.steps?.length) displays.set('D3', {slot: 'D3', kind: 'steps', title: 'Auftrag', note: state.orderTitle || '', tone: 'amber',
      items: state.steps});
    if (state.sources?.length) displays.set('D4', {slot: 'D4', kind: 'sources', title: 'Quellen', note: 'Antippen öffnet die Quelle',
      tone: 'blue', items: state.sources});
    if (!displays.has('D3')) {
      const now = new Date();
      displays.set('D3', {slot: 'D3', kind: 'stat', title: 'Heute', tone: 'green',
        value: String(now.getHours()).padStart(2, '0') + ':' + String(now.getMinutes()).padStart(2, '0'), unit: 'Uhr',
        label: now.toLocaleDateString('de-AT', {weekday: 'long', day: 'numeric', month: 'long', year: 'numeric'})});
    }
    if (!displays.has('D4')) displays.set('D4', {slot: 'D4', kind: 'text', title: 'Sag zum Beispiel', tone: 'violet',
      lines: ['„Was steht heute an?“', '„Zeig mir das neueste Video von …“', '„Lies mir meine letzten Nachrichten vor.“',
        '„Erklär mir das mit Zahlen und Bildern.“']});
    for (const [slot, raw] of displays) {const display = displayOf(raw); if (display) displays.set(slot, display); else displays.delete(slot);}
    return displays;
  }
  function restart(node, flag) {
    // One entrance per change: alternating the mark restarts the short animation without touching the layout.
    node.dataset[flag] = node.dataset[flag] === 'a' ? 'b' : 'a';
  }
  function renderDisplays() {
    const given = current?.displays ?? new Map(), fallback = given.size < SLOTS.length ? ambientDisplays() : new Map();
    for (const name of SLOTS) {
      const display = given.get(name) ?? fallback.get(name) ?? null, part = parts.slots.get(name);
      const signature = display ? JSON.stringify(display) : 'idle';
      if (signatures.get(name) === signature) continue;
      const wasLive = part.slot.dataset.live === 'true';
      signatures.set(name, signature);
      part.body.replaceChildren(display && display.live ? drawBody(display) : drawIdle());
      part.body.dataset.fill = String(!!display && display.live && ['line', 'video', 'image', 'computer'].includes(display.kind));
      part.title.textContent = display?.title || 'Bereit';
      part.note.textContent = display?.note ||
        (display?.unit && (display.kind === 'bars' || display.kind === 'line') ? 'Einheit: ' + display.unit : '');
      if (display?.tone) part.pane.dataset.tone = display.tone; else delete part.pane.dataset.tone;
      part.pane.setAttribute('aria-label', name + (display?.title ? ' · ' + display.title : ' · bereit'));
      const live = !!display && display.live;
      part.slot.dataset.live = String(live);
      if (live && (!wasLive || given.has(name))) restart(part.slot, 'enter');
      if (live) grow(part.body);
    }
  }
  /** Bars and rings grow from zero: the value is applied one frame after the element exists. */
  function grow(body) {
    for (const node of body.querySelectorAll('.holo-bar-fill,.holo-ring .value')) {
      const value = node.style.getPropertyValue('--v');
      node.style.setProperty('--v', '0');
      requestAnimationFrame(() => requestAnimationFrame(() => node.style.setProperty('--v', value)));
    }
  }
  function renderBoard() {
    const board = current?.board ?? ambientBoard();
    parts.board.dataset.empty = String(!board);
    if (!board) {parts.boardLines.replaceChildren(); boardSignatures.length = 0; return;}
    parts.boardTitle.textContent = board.title;
    const done = board.lines.filter(line => line.state === 'DONE').length;
    parts.boardCount.textContent = done + ' / ' + board.lines.length;
    parts.boardLines.dataset.columns = board.lines.length > 4 ? '2' : '1';
    board.lines.forEach((line, index) => {
      let row = parts.boardLines.children[index];
      const signature = line.kind + '|' + line.text;
      if (!row) {
        row = el('li'); row.append(el('span', 'n'), el('span', 't'));
        parts.boardLines.appendChild(row);
      }
      if (boardSignatures[index] !== signature) {
        boardSignatures[index] = signature;
        row.children[1].textContent = line.text; row.dataset.kind = line.kind; restart(row, 'enter');
      }
      row.children[0].textContent = line.state === 'DONE' ? '✓' : String(index + 1).padStart(2, '0');
      if (row.dataset.state !== line.state) row.dataset.state = line.state;
    });
    while (parts.boardLines.children.length > board.lines.length) parts.boardLines.lastElementChild.remove();
    boardSignatures.length = board.lines.length;
  }
  function ambientBoard() {
    const steps = ambient?.steps;
    if (!steps?.length) return null;
    return {title: ambient.orderTitle || 'Laufender Auftrag',
      lines: steps.map(step => ({text: step.label, state: step.state, kind: 'point'}))};
  }
  const effectiveFocus = () => liveFocus !== undefined ? liveFocus : current?.focus ?? null;
  const modeOf = state => state?.cinema ? 'cinema' : state?.big?.kind === 'scene' ? 'scene' : state?.big ? 'big' : 'talk';
  function renderFocus() {
    const focus = effectiveFocus();
    if (focus) root.dataset.focus = focus; else delete root.dataset.focus;
    const caption = liveCaption !== undefined ? liveCaption : current?.caption ?? '';
    if (parts.captionText.textContent !== caption) parts.captionText.textContent = caption;
    parts.caption.dataset.empty = String(!caption);
    placeBeam();
  }
  const chips = Object.freeze({speaking: 'SPRICHT', listening: 'HÖRT ZU', working: 'ARBEITET', idle: 'BEREIT'});
  function renderState() {
    const scene = own(chips, ambient?.scene) ? ambient.scene : 'idle';
    root.dataset.state = scene;
    parts.chip.dataset.tone = scene;
    const label = text(ambient?.statusLabel, 24) || chips[scene];
    if (parts.chip.textContent !== label) parts.chip.textContent = label;
    parts.stop.style.visibility = ambient?.busy === true ? 'visible' : 'hidden';
    const topic = current?.title || text(ambient?.orderTitle, 140);
    if (parts.topic.textContent !== topic) parts.topic.textContent = topic;
  }
  function renderScreen() {
    const mode = modeOf(current);
    if (stage.dataset.holoMode !== mode) {stage.dataset.holoMode = mode; scheduleLayout();}
    const screen = current?.screen;
    parts.screenNote.textContent = screen?.note ?? '';
    parts.screenBox.style.backgroundImage = screen?.thumb ? `url("${screen.thumb}")` : '';
    parts.screen.dataset.state = screen?.state ?? 'READY';
    if (mode === 'scene') {closeDrive(); renderScene(current.big); return;}
    if (sceneHost) closeScene();
    if (mode === 'big' && current.big.kind === 'navigation') {renderDrive(current.big); return;}
    closeDrive();
    const big = mode === 'big' ? current.big : null, signature = big ? JSON.stringify(big) : '';
    if (signature === bigSignature) return;
    bigSignature = signature;
    if (!big) {parts.bigBody.replaceChildren(); host?.placeComputer?.(); return;}
    const shownWindow = parts.bigBody.firstElementChild;
    // A computer window that stays one changes in place: no new entrance, its device picture is not taken away.
    if (big.kind === 'computer' && shownWindow?.classList.contains('holo-computer')) {
      updateComputer(shownWindow, big);
      parts.bigTitle.textContent = big.title || 'Großbild';
      parts.bigNote.textContent = big.note || '';
      return;
    }
    parts.bigTag.textContent = 'GROSSBILD';
    parts.bigBody.replaceChildren(drawBody(big));
    parts.bigBody.dataset.fill = String(['line', 'video', 'image', 'computer'].includes(big.kind));
    parts.bigTitle.textContent = big.title || 'Großbild';
    parts.bigNote.textContent = big.note || (big.unit && (big.kind === 'bars' || big.kind === 'line') ? 'Einheit: ' + big.unit : '');
    if (big.tone) parts.big.dataset.tone = big.tone; else delete parts.big.dataset.tone;
    parts.big.setAttribute('aria-label', 'Großbild' + (big.title ? ' · ' + big.title : ''));
    restart(parts.big, 'enter');
    grow(parts.bigBody);
    scheduleLayout();
    host?.placeComputer?.();
  }
  /**
   * Where the device picture of a running computer task belongs while the room covers the page: the frame of the
   * computer window on the large screen. null when the room is closed or shows something else.
   */
  function computerHost() {
    if (!mounted || !isOpen() || stage?.dataset.holoMode !== 'big') return null;
    return parts.bigBody.querySelector('.holo-computer-live');
  }
  /** While the large screen's own entrance still runs: a promise for its end (it ends by itself); otherwise null. */
  function settling() {
    if (!parts?.big || typeof parts.big.getAnimations !== 'function') return null;
    const running = parts.big.getAnimations({subtree: true}).filter(animation => {
      const timing = animation.effect?.getComputedTiming?.();
      return animation.playState !== 'finished' && animation.playState !== 'idle' && timing &&
        Number.isFinite(timing.endTime);
    });
    return running.length ? Promise.all(running.map(animation => animation.finished.catch(() => null))) : null;
  }

  /** The drive on the large screen: one view for the whole drive, updated in place; nothing while the room is closed. */
  function renderDrive(big) {
    if (!isOpen()) {closeDrive(); return;}
    if (!navView) {
      navView = navigationView();
      parts.bigBody.replaceChildren(navView.root);
      parts.bigBody.dataset.fill = 'true';
      parts.bigTag.textContent = 'NAVIGATION';
      restart(parts.big, 'enter');
      bigSignature = 'drive';
    }
    stage.dataset.holoBig = 'navigation';
    navView.update(big);
    const title = big.title || 'Continuum Navigation';
    if (parts.bigTitle.textContent !== title) parts.bigTitle.textContent = title;
    const note = big.note || (big.ground === 'fuss' ? 'Fußweg' : '');
    if (parts.bigNote.textContent !== note) parts.bigNote.textContent = note;
    if (big.tone) parts.big.dataset.tone = big.tone; else delete parts.big.dataset.tone;
    parts.big.setAttribute('aria-label', 'Großbild · ' + title);
    scheduleLayout();
  }
  function closeDrive() {
    if (stage?.dataset.holoBig) delete stage.dataset.holoBig;
    if (!navView) return;
    navView.destroy(); navView = null;
    if (bigSignature === 'drive') {bigSignature = ''; parts.bigBody.replaceChildren(); parts.bigTag.textContent = 'GROSSBILD';}
  }
  /**
   * The hologram on the large screen. The drawer keeps one canvas for the whole stay; the scene and the steps reached
   * are handed over as they are, and it plays only what is new.
   */
  function renderScene(big) {
    const drawer = window.ContinuumHoloScene;
    if (!drawer) return;
    if (!sceneHost) {
      sceneHost = el('div', 'holo-scene-host');
      parts.bigBody.replaceChildren(sceneHost);
      host?.placeComputer?.();
      parts.bigBody.dataset.fill = 'true';
      drawer.mount(sceneHost, {pick: pickPart});
      delete parts.big.dataset.tone;
      parts.bigTag.textContent = 'HOLOGRAMM';
      restart(parts.big, 'enter');
      bigSignature = ''; picked = null;
    }
    const signature = 'scene:' + JSON.stringify(big.scene);
    if (signature !== bigSignature) {
      bigSignature = signature; picked = null;
      parts.bigTitle.textContent = big.title || 'Hologramm';
      // The globe names its source (the map data's licence asks for it where they are shown).
      parts.bigNote.textContent = big.globe ? big.globe + ' · Ziehen dreht' : 'Ziehen dreht · Teil antippen';
      parts.big.setAttribute('aria-label', 'Hologramm' + (big.title ? ' · ' + big.title : ''));
    }
    // Handed over only when the scene or its steps changed: every hand-over wakes the drawer's motion for a while,
    // and Android sends a snapshot every few seconds – a standing hologram must come to rest (heat). A new host
    // (closeScene, reset) starts without a mark.
    const shown = signature + '|' + JSON.stringify(big.acts ?? []);
    if (sceneHost.shownScene !== shown) {sceneHost.shownScene = shown; drawer.show(big.scene, big.acts);}
    scheduleLayout();
  }
  function closeScene() {
    window.ContinuumHoloScene?.clear();
    sceneHost = null; picked = null; bigSignature = '';
    parts.bigBody.replaceChildren();
    parts.bigTag.textContent = 'GROSSBILD';
  }
  /**
   * A part of the hologram was tapped: the first tap names it, a second tap on the same part asks Android to have it
   * explained. Android looks the part up in its own scene; only the part's name travels.
   */
  function pickPart(id, label) {
    // A place on the globe is only named: Android has no hologram of its own to explain it from.
    if (current?.big?.globe) {parts.bigNote.textContent = '„' + text(label, 40) + '“'; return;}
    const now = typeof performance === 'object' ? performance.now() : Date.now();
    if (picked && picked.id === id && now - picked.at < 8000) {
      picked = null;
      parts.bigNote.textContent = 'Frage zu „' + text(label, 40) + '“ gestellt';
      host?.send?.('holo-part', id);
      return;
    }
    picked = {id, at: now};
    parts.bigNote.textContent = '„' + text(label, 40) + '“ – noch einmal antippen: genauer erklären';
  }

  /* ---------- Neigung des Geräts: leichte räumliche Verschiebung ---------- */
  let tiltBase = null, tiltAt = 0, tiltShown = [0, 0];
  function onTilt(event) {
    if (!isOpen() || !stage || typeof event.beta !== 'number' || typeof event.gamma !== 'number') return;
    const effects = document.body.dataset.nativeEffects;
    // Only while the stage's own effects are released; while the device computes the picture stays still.
    if (effects !== 'full' || document.body.dataset.nativeLightMotion === 'off') {
      if (tiltShown[0] || tiltShown[1]) {tiltShown = [0, 0]; stage.style.removeProperty('--holo-tilt-x'); stage.style.removeProperty('--holo-tilt-y');}
      return;
    }
    const now = typeof performance === 'object' ? performance.now() : Date.now();
    if (now - tiltAt < 66) return;
    tiltAt = now;
    // The resting pose follows slowly, so that holding the device differently becomes the new centre.
    if (!tiltBase) tiltBase = [event.gamma, event.beta];
    tiltBase[0] += (event.gamma - tiltBase[0]) * .02; tiltBase[1] += (event.beta - tiltBase[1]) * .02;
    const x = Math.max(-1, Math.min(1, (event.gamma - tiltBase[0]) / 14)), y = Math.max(-1, Math.min(1, (event.beta - tiltBase[1]) / 14));
    if (Math.abs(x - tiltShown[0]) < .03 && Math.abs(y - tiltShown[1]) < .03) return;
    tiltShown = [x, y];
    stage.style.setProperty('--holo-tilt-x', x.toFixed(2)); stage.style.setProperty('--holo-tilt-y', y.toFixed(2));
  }
  let tiltBound = false;
  /**
   * The motion sensor is only listened to while the room is open, the stage released its full effects and Android
   * reports the stage awake (heat W3: a registered listener keeps the device's motion sensors running).
   */
  function syncTilt() {
    const rest = document.body.dataset.nativeRest;
    const wanted = isOpen() && document.body.dataset.nativeEffects === 'full' && document.body.dataset.nativeLightMotion !== 'off' &&
      (rest === undefined || rest === 'awake');
    if (wanted === tiltBound) return;
    tiltBound = wanted;
    if (wanted) window.addEventListener('deviceorientation', onTilt);
    else {
      window.removeEventListener('deviceorientation', onTilt);
      tiltBase = null; tiltShown = [0, 0];
      stage?.style.removeProperty('--holo-tilt-x'); stage?.style.removeProperty('--holo-tilt-y');
    }
  }

  /* ---------- Schnittstelle für native-bridge.js ---------- */
  function mount(bridge) {
    host = bridge || null;
    mounted = build();
    return mounted;
  }
  /** One snapshot: Android's holo packet (or null) and the stage values the bridge already validated. */
  function apply(holo, surroundings) {
    if (!mounted && !build()) return;
    mounted = true;
    const next = holoOf(holo);
    ambient = surroundings && typeof surroundings === 'object' ? surroundings : null;
    // A new revision replaces what a speech cue set meanwhile; the same revision keeps it.
    if (next?.revision !== current?.revision) {liveFocus = undefined; liveCaption = undefined;}
    current = withGlobe(next, globeOf(ambient?.worldPins));
    const wanted = next?.open === true;
    if (wanted !== androidOpen) {androidOpen = wanted; override = null; typing = false;}
    // Set aside for typing: back as soon as the request is running.
    if (typing && ambient?.busy === true) {typing = false; override = null;}
    setOpen(override ?? androidOpen, false);
    tick();
    renderScreen(); renderDisplays(); renderBoard(); renderState(); renderFocus();
    syncTilt();
    scheduleLayout();
  }
  /**
   * A light cue while the answer is spoken: which display is meant right now, the sentence being said, and how many
   * of the answer's displays the voice has reached. Waiting displays up to that count appear in this very call.
   */
  function live(packet) {
    if (!mounted || !packet || typeof packet !== 'object' || !current || packet.revision !== current.revision) return;
    if ('focus' in packet) liveFocus = focusOf(packet.focus);
    if ('caption' in packet) liveCaption = text(packet.caption, 260);
    if (Number.isSafeInteger(packet.shown) && packet.shown > current.shown && current.queue.length) {
      let changed = false;
      while (current.shown < packet.shown && current.queue.length) {
        const entry = current.queue.shift();
        current.shown++;
        if (entry) {reveal(current, entry); changed = true;}
      }
      if (changed) {renderScreen(); renderDisplays(); renderBoard();}
    }
    renderFocus();
  }
  /** The measured mouth opening of the voice (0…1), null when nothing is spoken. */
  function voice(level) {
    if (!stage) return;
    const value = finite(level) === null ? 0 : clamp01(level);
    stage.style.setProperty('--holo-voice', value.toFixed(2));
    // A hologram keeps moving while it is being explained.
    if (sceneHost) window.ContinuumHoloScene?.voice(finite(level) !== null);
  }
  function reset() {
    current = null; liveFocus = undefined; liveCaption = undefined; signatures.clear(); boardSignatures.length = 0; bigSignature = '';
    if (parts) {
      closeDrive();
      if (sceneHost) closeScene();
      parts.boardLines.replaceChildren(); parts.bigBody.replaceChildren();
      for (const part of parts.slots.values()) part.body.replaceChildren();
    }
  }
  window.ContinuumHolo = Object.freeze({mount, apply, live, voice, reset, isOpen, holoOf, computerHost, settling});
})();
