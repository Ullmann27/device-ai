/*
 * Holo-Karte · die Live-Karte der Continuum-Navigation auf dem Großbild (Eigenentwicklung, kein Fremdmaterial; sie
 * zeichnet mit MapLibre GL JS aus vendor/, BSD-3-Clause, siehe CREDITS.md). holo-deck.js lädt diese Datei erst, wenn
 * Android eine Fahrt mit Karte zeigt.
 *
 * Woher die Karte kommt: Die Seite selbst hat kein Netz (WebView mit blockNetworkLoads). Sie fragt nur ihren eigenen
 * Ort /map/v1/…; dort antwortet Android (navigation/bild/MapTileChannel.kt) – mit Vektor-Kacheln von OpenFreeMap
 * (Daten OpenStreetMap), aber nur, solange eine Fahrt mit Karte steht und der Besitzer das Internet erlaubt. Sonst sagt
 * /map/v1/status.json, warum nicht, und das Großbild bleibt bei der gezeichneten Straße. Ebenso, wenn der Kanal offen
 * ist, der Kartendienst aber nicht antwortet (kein Netz): Vor dem Zeichnen holt die Karte den Kachelsatz und die Kachel
 * unter der Position; während der Fahrt meldet sie, wenn Kacheln verweigert werden oder ausbleiben. Nie eine schwarze
 * Karte ohne Daten.
 *
 * Wärme: Die Karte zeichnet nur, wenn sich etwas ändert. Die Kamera gleitet nur mit Freigabe der Bühne
 * (data-native-effects full/balanced) und höchstens mit der Bildrate, die die Bühne gerade erlaubt (data-frame-limit);
 * sonst springt sie ohne Zwischenbilder. Ein laufendes Kamerabild nur auf der vollen Stufe (full). Kein eigener
 * Zeitgeber; die Auflösung der Karte ist begrenzt.
 */
(() => {
  'use strict';
  if (window.ContinuumHoloMap) return;
  const PROTOCOL = 'cnmap', CHANNEL = '/map/v1/';
  const ATTRIBUTION = '© OpenFreeMap · © OpenMapTiles · Kartendaten © OpenStreetMap-Mitwirkende';
  const ADDRESS = /^(planet\.json|tiles\/[0-9]{8}_[0-9]{6}_pt\/[0-9]{1,2}\/[0-9]{1,6}\/[0-9]{1,6}\.pbf|fonts\/Noto Sans (?:Regular|Bold|Italic)\/[0-9]{1,5}-[0-9]{1,5}\.pbf)$/;
  const FONT = ['Noto Sans Regular'], FONT_BOLD = ['Noto Sans Bold'];
  const GLIDE_MS = 900;
  /** This many tiles in a row lost on the way (no answer from the tile server) and the map says it has no data. */
  const TILE_FAILURES = 6;

  /* ---------- Bibliothek und Kanal ---------- */
  let library = null;
  function loadLibrary() {
    if (window.maplibregl?.Map) return Promise.resolve(window.maplibregl);
    if (library) return library;
    library = new Promise((resolve, reject) => {
      const sheet = document.createElement('link'); sheet.rel = 'stylesheet'; sheet.href = 'vendor/maplibre-gl.css';
      const code = document.createElement('script'); code.src = 'vendor/maplibre-gl.js'; code.async = true;
      code.addEventListener('load', () => window.maplibregl?.Map ? resolve(window.maplibregl) : reject(new Error('maplibre')));
      code.addEventListener('error', () => reject(new Error('maplibre')));
      document.head.append(sheet, code);
    }).then(lib => {
      // Every map request runs on this page's main thread through the local channel – also those of the worker.
      lib.addProtocol(PROTOCOL, async (params, abort) => {
        const url = channelUrl(params.url);
        if (!url) throw new Error('Kartenadresse nicht erlaubt');
        const response = await fetch(url, {signal: abort.signal, cache: 'no-store', credentials: 'omit'});
        if (response.status === 204 || (response.status === 404 && params.type !== 'json'))
          return {data: new ArrayBuffer(0)};
        if (!response.ok) throw new Error('Karte ' + response.status);
        return {data: params.type === 'json' ? await response.json() : await response.arrayBuffer()};
      });
      return lib;
    });
    library.catch(() => {library = null;});
    return library;
  }
  /** cnmap://… -> the local channel; anything not exactly one of its routes is refused here already. */
  function channelUrl(url) {
    if (typeof url !== 'string' || !url.startsWith(PROTOCOL + '://')) return null;
    let rest;
    try {rest = decodeURIComponent(url.slice(PROTOCOL.length + 3));} catch (_) {return null;}
    return ADDRESS.test(rest) ? CHANNEL + rest.split('/').map(encodeURIComponent).join('/') : null;
  }
  /** How the channel stands: 'on', 'idle', 'off' (internet off), 'ask', or 'none' (no channel answered). */
  async function channelState() {
    try {
      const response = await fetch(CHANNEL + 'status.json', {cache: 'no-store', credentials: 'omit'});
      if (!response.ok) return 'none';
      const status = await response.json();
      return ['on', 'idle', 'off', 'ask'].includes(status?.state) ? status.state : 'none';
    } catch (_) {return 'none';}
  }
  /** The channel refused a question (403): why – or 'offline' if it still says it is open. */
  async function refusedState() {
    const state = await channelState();
    return state === 'on' ? 'offline' : state;
  }
  /**
   * Can a map get data here? Asked once before it is drawn: the tile set and the one tile under [place] at the map's
   * zoom, both through the channel (Android answers from its cache or asks the tile server – the same tile the map
   * needs first). 'on', or why not: 'offline' (the tile server does not answer, e.g. no signal) or the channel's state.
   */
  async function reachable(place, zoom) {
    try {
      const ask = path => fetch(CHANNEL + path, {cache: 'no-store', credentials: 'omit'});
      const set = await ask('planet.json');
      if (set.status === 403) return refusedState();
      if (!set.ok) return 'offline';
      const tileSet = await set.json();
      const version = /^cnmap:\/\/tiles\/([0-9]{8}_[0-9]{6}_pt)\//.exec(String(tileSet?.tiles?.[0]))?.[1];
      if (!version) return 'offline';
      if (!place) return 'on';
      const top = Number.isInteger(tileSet.maxzoom) ? Math.min(14, tileSet.maxzoom) : 14;
      const z = Math.max(0, Math.min(top, Math.floor(zoom))), n = 2 ** z, lat = place[0] * Math.PI / 180;
      const x = Math.min(n - 1, Math.max(0, Math.floor((place[1] + 180) / 360 * n)));
      const y = Math.min(n - 1, Math.max(0, Math.floor((1 - Math.log(Math.tan(lat) + 1 / Math.cos(lat)) / Math.PI) / 2 * n)));
      const tile = await ask(`tiles/${version}/${z}/${x}/${y}.pbf`);
      if (tile.status === 403) return refusedState();
      return tile.ok ? 'on' : 'offline';
    } catch (_) {return 'offline';}
  }

  /* ---------- Holo-Stil (OpenMapTiles-Schema) ---------- */
  const C = {night: '#020a12', water: '#04212f', waterLine: '#0b4660', green: '#04191b', park: '#05211f',
    town: '#06131d', road: '#0f4a62', roadMajor: '#16708f', motorway: '#25a8cf', glow: '#45f3ff', rail: '#123a4d',
    building: '#0a2b40', buildingTop: '#0f3d58', label: '#9fe3f7', halo: '#01080f', border: '#1d6683'};
  const road = classes => ['match', ['get', 'class'], classes, true, false];
  const width = (z10, z14, z18) => ['interpolate', ['exponential', 1.6], ['zoom'], 10, z10, 14, z14, 18, z18];
  function style() {
    const omt = 'omt';
    const layers = [
      {id: 'night', type: 'background', paint: {'background-color': C.night}},
      {id: 'landuse', type: 'fill', source: omt, 'source-layer': 'landuse',
        paint: {'fill-color': C.town, 'fill-opacity': .85}},
      {id: 'landcover', type: 'fill', source: omt, 'source-layer': 'landcover',
        filter: ['match', ['get', 'class'], ['wood', 'grass', 'farmland', 'wetland'], true, false],
        paint: {'fill-color': C.green, 'fill-opacity': .9}},
      {id: 'park', type: 'fill', source: omt, 'source-layer': 'park', paint: {'fill-color': C.park, 'fill-opacity': .8}},
      {id: 'water', type: 'fill', source: omt, 'source-layer': 'water', paint: {'fill-color': C.water}},
      {id: 'water-edge', type: 'line', source: omt, 'source-layer': 'water', minzoom: 12,
        paint: {'line-color': C.waterLine, 'line-width': 1, 'line-opacity': .7}},
      {id: 'waterway', type: 'line', source: omt, 'source-layer': 'waterway',
        paint: {'line-color': C.waterLine, 'line-width': width(.6, 1.6, 4)}},
      {id: 'border', type: 'line', source: omt, 'source-layer': 'boundary', filter: ['<=', ['get', 'admin_level'], 4],
        paint: {'line-color': C.border, 'line-width': 1.2, 'line-dasharray': [3, 2], 'line-opacity': .7}},
      {id: 'rail', type: 'line', source: omt, 'source-layer': 'transportation', filter: road(['rail', 'transit']),
        paint: {'line-color': C.rail, 'line-width': width(.6, 1.4, 3), 'line-dasharray': [4, 3]}},
      {id: 'road-minor', type: 'line', source: omt, 'source-layer': 'transportation',
        filter: road(['minor', 'service', 'track', 'path', 'tertiary']), minzoom: 12,
        layout: {'line-join': 'round', 'line-cap': 'round'},
        paint: {'line-color': C.road, 'line-width': width(.4, 2, 10), 'line-opacity': .85}},
      {id: 'road-major', type: 'line', source: omt, 'source-layer': 'transportation',
        filter: road(['primary', 'secondary', 'trunk']), layout: {'line-join': 'round', 'line-cap': 'round'},
        paint: {'line-color': C.roadMajor, 'line-width': width(1, 4, 18)}},
      {id: 'motorway-glow', type: 'line', source: omt, 'source-layer': 'transportation', filter: road(['motorway']),
        layout: {'line-join': 'round'},
        paint: {'line-color': C.glow, 'line-width': width(4, 12, 40), 'line-opacity': .12, 'line-blur': 6}},
      {id: 'motorway', type: 'line', source: omt, 'source-layer': 'transportation', filter: road(['motorway']),
        layout: {'line-join': 'round', 'line-cap': 'round'},
        paint: {'line-color': C.motorway, 'line-width': width(1.4, 5, 22)}},
      {id: 'building', type: 'fill-extrusion', source: omt, 'source-layer': 'building', minzoom: 13,
        paint: {'fill-extrusion-color': ['interpolate', ['linear'], ['coalesce', ['get', 'render_height'], 6], 0, C.building,
          40, C.buildingTop], 'fill-extrusion-height': ['coalesce', ['get', 'render_height'], 6],
        'fill-extrusion-base': ['coalesce', ['get', 'render_min_height'], 0], 'fill-extrusion-opacity': .82,
        'fill-extrusion-vertical-gradient': true}},
      {id: 'alternatives', type: 'line', source: 'alternatives', layout: {'line-join': 'round', 'line-cap': 'round'},
        paint: {'line-color': '#9a86ff', 'line-width': width(3, 8, 18), 'line-opacity': .72}},
      {id: 'route-glow', type: 'line', source: 'route', layout: {'line-join': 'round', 'line-cap': 'round'},
        paint: {'line-color': C.glow, 'line-width': width(10, 22, 52), 'line-opacity': .22, 'line-blur': 10}},
      {id: 'route', type: 'line', source: 'route', layout: {'line-join': 'round', 'line-cap': 'round'},
        paint: {'line-color': '#4fefff', 'line-width': width(4, 9, 22)}},
      {id: 'route-core', type: 'line', source: 'route', layout: {'line-join': 'round', 'line-cap': 'round'},
        paint: {'line-color': '#e9fdff', 'line-width': width(1, 2.4, 6), 'line-opacity': .9}},
      {id: 'accuracy', type: 'fill', source: 'accuracy', paint: {'fill-color': C.glow, 'fill-opacity': .09}},
      {id: 'accuracy-edge', type: 'line', source: 'accuracy', paint: {'line-color': C.glow, 'line-width': 1, 'line-opacity': .45}},
      {id: 'road-names', type: 'symbol', source: omt, 'source-layer': 'transportation_name', minzoom: 13,
        filter: ['match', ['get', 'class'], ['motorway', 'trunk', 'primary', 'secondary', 'tertiary', 'minor'], true, false],
        layout: {'symbol-placement': 'line', 'symbol-spacing': 520, 'text-field': ['coalesce', ['get', 'name:de'], ['get', 'name']],
          'text-font': FONT, 'text-size': 12, 'text-max-angle': 30},
        paint: {'text-color': C.label, 'text-halo-color': C.halo, 'text-halo-width': 1.6}},
      {id: 'road-refs', type: 'symbol', source: omt, 'source-layer': 'transportation_name', minzoom: 8,
        filter: ['all', ['has', 'ref'], ['match', ['get', 'class'], ['motorway', 'trunk'], true, false]],
        layout: {'symbol-placement': 'line', 'symbol-spacing': 900, 'text-field': ['get', 'ref'], 'text-font': FONT_BOLD,
          'text-size': 12, 'text-rotation-alignment': 'viewport'},
        paint: {'text-color': '#04121c', 'text-halo-color': '#6ff0ff', 'text-halo-width': 3}},
      {id: 'places', type: 'symbol', source: omt, 'source-layer': 'place',
        filter: ['match', ['get', 'class'], ['city', 'town', 'village', 'suburb'], true, false],
        layout: {'text-field': ['coalesce', ['get', 'name:de'], ['get', 'name']], 'text-font': FONT_BOLD,
          'text-size': ['match', ['get', 'class'], 'city', 16, 'town', 14, 12], 'text-transform': 'uppercase',
          'text-letter-spacing': .12},
        paint: {'text-color': '#c9f5ff', 'text-halo-color': C.halo, 'text-halo-width': 1.8}}];
    return {version: 8, glyphs: PROTOCOL + '://fonts/{fontstack}/{range}.pbf',
      sources: {omt: {type: 'vector', url: PROTOCOL + '://planet.json'},
        route: {type: 'geojson', data: empty()}, alternatives: {type: 'geojson', data: empty()},
        accuracy: {type: 'geojson', data: empty()}},
      sky: {'sky-color': '#03101d', 'horizon-color': '#0d4766', 'fog-color': '#020a12', 'sky-horizon-blend': .7,
        'horizon-fog-blend': .6, 'fog-ground-blend': .35, 'atmosphere-blend': 0},
      layers};
  }
  const empty = () => ({type: 'FeatureCollection', features: []});
  const line = points => ({type: 'Feature', properties: {}, geometry: {type: 'LineString', coordinates: points.map(([lat, lon]) => [lon, lat])}});
  /** A circle of [meters] around [lat, lon], as a polygon (enough corners for a smooth edge). */
  function circle([lat, lon], meters) {
    const ring = [], dLat = meters / 111320, dLon = meters / (111320 * Math.max(.2, Math.cos(lat * Math.PI / 180)));
    for (let i = 0; i <= 48; i++) {const a = i / 48 * 2 * Math.PI; ring.push([lon + dLon * Math.cos(a), lat + dLat * Math.sin(a)]);}
    return {type: 'Feature', properties: {}, geometry: {type: 'Polygon', coordinates: [ring]}};
  }
  function puck() {
    const node = document.createElement('div');
    node.className = 'holo-map-puck';
    const ns = 'http://www.w3.org/2000/svg', shape = document.createElementNS(ns, 'svg');
    shape.setAttribute('viewBox', '0 0 60 60'); shape.setAttribute('aria-hidden', 'true');
    const halo = document.createElementNS(ns, 'circle');
    halo.setAttribute('cx', '30'); halo.setAttribute('cy', '30'); halo.setAttribute('r', '27');
    halo.setAttribute('fill', 'rgba(69,243,255,.16)'); halo.setAttribute('stroke', 'rgba(111,240,255,.75)'); halo.setAttribute('stroke-width', '1.5');
    const arrow = document.createElementNS(ns, 'path');
    arrow.setAttribute('d', 'M30 8 L46 46 L30 37 L14 46 Z');
    arrow.setAttribute('fill', '#e9fdff'); arrow.setAttribute('stroke', '#45f3ff'); arrow.setAttribute('stroke-width', '2.5');
    arrow.setAttribute('stroke-linejoin', 'round');
    shape.append(halo, arrow); node.appendChild(shape);
    return node;
  }
  function tag(textValue, kind) {
    const node = document.createElement('div');
    node.className = 'holo-map-tag'; node.dataset.kind = kind; node.textContent = textValue;
    return node;
  }

  /* ---------- Eine Karte ---------- */
  const motionAllowed = () => ['full', 'balanced'].includes(document.body.dataset.nativeEffects) &&
    document.body.dataset.nativeLightMotion !== 'off';
  const frameLimit = () => {const value = Number(document.body.dataset.frameLimit); return value >= 1 && value <= 60 ? value : 30;};
  const pixelRatio = () => Math.min(window.devicePixelRatio || 1, document.body.dataset.nativeEffects === 'full' ? 1.6 :
    document.body.dataset.nativeEffects === 'balanced' ? 1.35 : 1);
  const turn = (from, to) => ((to - from + 540) % 360) - 180;
  const meters = (a, b) => Math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * Math.cos(a[0] * Math.PI / 180));
  /** Where an alternative leaves the route (first point more than 40 m off it); its middle if it never does. */
  function branchOf(alt, route) {
    for (const point of alt) {
      let near = Infinity;
      for (const other of route) {near = Math.min(near, meters(point, other)); if (near <= 40) break;}
      if (near > 40) return point;
    }
    return alt[alt.length >> 1];
  }

  /**
   * A live map in [host]. [report] hears 'loading', 'on' (the map shows), or why not: 'idle', 'off', 'ask', 'none',
   * 'offline' (the tile server does not answer), 'nogl' (no WebGL), 'failed'. Every answer but 'loading' and 'on' means:
   * this map shows nothing and will not – the caller takes it down and may try again later with a new one.
   * update(view) takes the map of the drive; with view.overview the whole route before the drive (north up, flat).
   * Returns {update(view), resize(), destroy()}; nothing is drawn after destroy().
   */
  function create(host, report, avoid = () => []) {
    let map = null, ready = false, dead = false, wanted = null, lib = null;
    let routeKey = '', altKey = '', accuracyKey = '', destination = null, me = null, tags = [];
    let glide = null, frame = 0, lastStep = 0, overview = null, overviewKey = '';
    let failures = 0, checking = false;
    // Told outside of the map's own event handling: the caller may take the map down right away.
    const tell = state => Promise.resolve().then(() => {if (!dead) report(state);});
    report('loading');
    channelState().then(state => state !== 'on' || dead ? state :
      reachable(wanted?.position || wanted?.route?.[0] || null, wanted?.zoom ?? 16)).then(state => {
      if (dead) return;
      if (state !== 'on') {report(state); return;}
      return loadLibrary().then(loaded => {
        if (dead) return;
        lib = loaded;
        const first = wanted;
        try {
          map = new lib.Map({container: host, style: style(), interactive: false, attributionControl: false,
            fadeDuration: 0, renderWorldCopies: false, maxPitch: 75, pixelRatio: pixelRatio(), maxTileCacheSize: 120,
            canvasContextAttributes: {antialias: false, powerPreference: 'default'},
            center: first?.position ? [first.position[1], first.position[0]] : [15.44, 47.07],
            zoom: first?.zoom ?? 16, pitch: first?.pitch ?? 60, bearing: first?.bearing ?? 0});
        } catch (_) {report('nogl'); return;}
        map.on('load', () => {
          if (dead) return;
          ready = true; pad();
          report('on');
          if (wanted) apply(wanted, false);
        });
        // A tile that arrived: the tile server answers.
        map.on('data', event => {if (event?.dataType === 'source' && event.sourceId === 'omt' && event.tile) failures = 0;});
        map.on('error', event => {
          if (dead) return;
          const message = String(event?.error?.message ?? '');
          if (!ready && /webgl/i.test(message)) {tell('nogl'); return;}
          if (event?.sourceId !== 'omt') return;
          // Refused (403): the internet was switched off or the drive ended – the channel says which.
          if (/\b403\b/.test(message)) {recheck(); return;}
          // Busy (429): the channel keeps its budget; the tile comes again with the next move.
          if (/\b429\b/.test(message)) return;
          // The tile set itself, or tile after tile without an answer: no data for this map.
          if (!event.tile || ++failures >= TILE_FAILURES) {failures = 0; tell('offline');}
        });
      });
    }).catch(() => {if (!dead) report('failed');});

    function recheck() {
      if (checking || dead) return;
      checking = true;
      refusedState().then(state => {
        checking = false;
        // Still open: only this tile was refused (for instance at the end of a drive that is just being renewed).
        if (!dead && state !== 'offline') report(state);
      });
    }
    function pad() {
      if (!map) return;
      const height = host.clientHeight || 0;
      // The own position sits low in the picture, so that most of the screen shows what lies ahead (not in the overview).
      map.setPadding(overview ? {top: 0, bottom: 0, left: 0, right: 0} :
        {top: Math.round(height * .42), bottom: Math.round(height * .06), left: 0, right: 0});
    }
    /** The whole route before the drive: north up, flat, all of it inside the part of the map nothing lies over. */
    function showAll(view, route) {
      const points = route.concat(...view.alternatives.map(alt => alt.route), view.position ? [view.position] : []);
      if (!points.length) return;
      let west = 180, east = -180, south = 90, north = -90;
      for (const [lat, lon] of points) {
        west = Math.min(west, lon); east = Math.max(east, lon); south = Math.min(south, lat); north = Math.max(north, lat);
      }
      const width = host.clientWidth, height = host.clientHeight, area = host.getBoundingClientRect();
      let top = 0, bottom = 0;
      for (const r of avoid()) {
        if (!(r.right > r.left && r.bottom > r.top)) continue;
        if (r.top - area.top < area.height / 2) top = Math.max(top, r.bottom - area.top);
        else bottom = Math.max(bottom, area.bottom - r.top);
      }
      const edge = Math.round(Math.min(width, height) * .06) + 14;
      let padding = {top: Math.round(top) + edge, bottom: Math.round(bottom) + edge, left: edge, right: edge};
      if (padding.top + padding.bottom > height - 60 || padding.left + padding.right > width - 60)
        padding = {top: 8, bottom: 8, left: 8, right: 8};
      const key = [west, south, east, north, width, height, padding.top, padding.bottom].join(',');
      if (key === overviewKey) return;
      overviewKey = key;
      map.fitBounds([[west, south], [east, north]], {padding, bearing: 0, pitch: 0, maxZoom: 15, animate: false});
    }
    function source(name, data) {map.getSource(name)?.setData(data);}
    function apply(view, animate) {
      if (!ready || dead) return;
      const route = view.route.length >= 2 ? view.route : [];
      const key = route.length + ':' + (route[0] || '') + ':' + (route.at(-1) || '') + ':' + (route[route.length >> 1] || '');
      if (key !== routeKey) {
        routeKey = key; source('route', route.length ? line(route) : empty());
        destination?.remove(); destination = null;
        if (route.length) destination = new lib.Marker({element: tag('ZIEL', 'goal'), anchor: 'bottom'})
          .setLngLat([route.at(-1)[1], route.at(-1)[0]]).addTo(map);
      }
      const alternatives = view.alternatives;
      const nextAlt = alternatives.map(alt => alt.route.length + ':' + alt.route[0] + ':' + alt.label + ':' + alt.deltaMinutes).join('|');
      if (nextAlt !== altKey) {
        altKey = nextAlt;
        source('alternatives', {type: 'FeatureCollection', features: alternatives.map(alt => line(alt.route))});
        for (const old of tags) old.remove();
        tags = alternatives.map(alt => {
          const middle = branchOf(alt.route, route);
          const delta = alt.deltaMinutes === null ? '' : (alt.deltaMinutes > 0 ? '+' : alt.deltaMinutes < 0 ? '−' : '±') +
            Math.abs(alt.deltaMinutes) + ' min';
          return new lib.Marker({element: tag([delta, alt.label].filter(Boolean).join(' · ') || 'Alternative', 'alt')})
            .setLngLat([middle[1], middle[0]]).addTo(map);
        });
      }
      const nextAccuracy = view.position && view.accuracy !== null ? view.position.join(',') + ':' + Math.round(view.accuracy) : '';
      if (nextAccuracy !== accuracyKey) {
        accuracyKey = nextAccuracy;
        source('accuracy', nextAccuracy ? circle(view.position, Math.max(3, view.accuracy)) : empty());
      }
      if (view.position) {
        if (!me) me = new lib.Marker({element: puck(), rotationAlignment: 'map', pitchAlignment: 'map'})
          .setLngLat([view.position[1], view.position[0]]).addTo(map);
        me.setLngLat([view.position[1], view.position[0]]).setRotation(view.bearing ?? 0);
      }
      const nextOverview = view.overview === true;
      if (nextOverview !== overview) {overview = nextOverview; overviewKey = ''; stop(); pad();}
      if (overview) {showAll(view, route); fitTags(); return;}
      const centre = view.position || route[0] || null;
      if (!centre) {fitTags(); return;}
      const target = {center: [centre[1], centre[0]], bearing: view.bearing ?? map.getBearing(), zoom: view.zoom, pitch: view.pitch};
      if (map.getPixelRatio && Math.abs(map.getPixelRatio() - pixelRatio()) > .01) map.setPixelRatio(pixelRatio());
      if (!animate || !motionAllowed()) {stop(); map.jumpTo(target); fitTags(); return;}
      const from = map.getCenter();
      glide = {from: {lng: from.lng, lat: from.lat, bearing: map.getBearing(), zoom: map.getZoom(), pitch: map.getPitch()},
        to: target, start: performance.now()};
      if (!frame) frame = requestAnimationFrame(step);
    }
    /** The camera glides to the new place, drawing at most as often as the stage allows; it ends with the glide. */
    function step(time) {
      frame = 0;
      if (!glide || dead || !map) return;
      if (!motionAllowed()) {const to = glide.to; glide = null; map.jumpTo(to); return;}
      if (time - lastStep < 1000 / frameLimit() - 2) {frame = requestAnimationFrame(step); return;}
      lastStep = time;
      const k = Math.min(1, (time - glide.start) / GLIDE_MS), e = k * (2 - k), {from, to} = glide;
      map.jumpTo({center: [from.lng + (to.center[0] - from.lng) * e, from.lat + (to.center[1] - from.lat) * e],
        bearing: from.bearing + turn(from.bearing, to.bearing) * e, zoom: from.zoom + (to.zoom - from.zoom) * e,
        pitch: from.pitch + (to.pitch - from.pitch) * e});
      if (k < 1) frame = requestAnimationFrame(step); else {glide = null; fitTags();}
    }
    /** A tag that would be cut by the edge of the map (or lies behind the horizon) is not shown until it fits. */
    function fitTags() {
      if (!map || dead) return;
      const width = host.clientWidth, height = host.clientHeight, area = host.getBoundingClientRect();
      // What the page lays over the map (instruction, foot, destination, mark, sources): a tag under it would only
      // shine through.
      const covers = avoid().map(r => ({left: r.left - area.left, right: r.right - area.left, top: r.top - area.top,
        bottom: r.bottom - area.top})).filter(r => r.right > r.left && r.bottom > r.top);
      for (const marker of tags) {
        const node = marker.getElement(), half = (node.offsetWidth || 0) / 2, tall = node.offsetHeight || 0;
        const at = map.project(marker.getLngLat()), box = {left: at.x - half, right: at.x + half, top: at.y - tall / 2, bottom: at.y + tall / 2};
        const inside = box.left >= 6 && box.right <= width - 6 && at.y >= 24 && at.y <= height - 6 &&
          !covers.some(r => box.left < r.right && r.left < box.right && box.top < r.bottom && r.top < box.bottom);
        node.style.visibility = inside ? '' : 'hidden';
      }
    }
    function stop() {if (frame) cancelAnimationFrame(frame); frame = 0; glide = null;}
    return {
      update(view) {wanted = view; apply(view, true);},
      resize() {
        if (!ready || dead) return;
        map.resize(); pad();
        if (overview && wanted) {overviewKey = ''; apply(wanted, false);} else fitTags();
      },
      destroy() {
        dead = true; stop();
        try {map?.remove();} catch (_) { /* already gone */ }
        map = null; me = null; destination = null; tags = [];
      }
    };
  }

  /* ---------- Kamera-Ansicht: das Bild der Rückkamera des Geräts mit den Pfeilen der Route ---------- */
  const SVG = 'http://www.w3.org/2000/svg';
  function shape(tag, attributes) {
    const node = document.createElementNS(SVG, tag);
    for (const key in attributes) node.setAttribute(key, attributes[key]);
    return node;
  }
  /**
   * The guide over the camera picture: chevrons on the road ahead, bending towards the next turn when it is near.
   * They follow the route, not a recognised lane – the page says so. The horizon is assumed at 48 % of the height
   * (device held upright behind the windscreen).
   */
  function guide(overlay, display) {
    overlay.replaceChildren();
    const turnSide = /links/.test(display.maneuver) ? -1 : /rechts/.test(display.maneuver) ? 1 : 0;
    const near = display.distance !== null && display.distance < 300 ? 1 - display.distance / 300 : 0;
    const bend = turnSide * (/scharf/.test(display.maneuver) ? 1.3 : /leicht/.test(display.maneuver) ? .55 : 1) * (.25 + near * .75);
    const glow = shape('g', {fill: 'none', stroke: 'rgba(69,243,255,.28)', 'stroke-width': 5, 'stroke-linecap': 'round', 'stroke-linejoin': 'round'});
    const core = shape('g', {fill: 'none', stroke: '#6ff0ff', 'stroke-width': 2, 'stroke-linecap': 'round', 'stroke-linejoin': 'round'});
    if (display.maneuver === 'ziel') {
      core.append(shape('circle', {cx: 80, cy: 60, r: 7}), shape('circle', {cx: 80, cy: 60, r: 2.2, fill: '#6ff0ff'}));
      glow.appendChild(shape('circle', {cx: 80, cy: 60, r: 7}));
    } else if (display.maneuver === 'wenden') {
      const d = 'M88 94 L88 70 A8 8 0 0 0 72 70 L72 84 M66 79 L72 86 L78 79';
      glow.appendChild(shape('path', {d})); core.appendChild(shape('path', {d}));
    } else {
      for (let i = 0; i < 6; i++) {
        const s = 1 - i / 6.5, y = 48 + 46 * s, x = 80 + bend * 44 * (1 - s) * (1 - s);
        const w = 11 * s + 1.2, h = 5 * s + .6;
        const d = `M${(x - w).toFixed(1)} ${(y + h).toFixed(1)} L${x.toFixed(1)} ${y.toFixed(1)} L${(x + w).toFixed(1)} ${(y + h).toFixed(1)}`;
        glow.appendChild(shape('path', {d})); core.appendChild(shape('path', {d, opacity: (.55 + .45 * s).toFixed(2)}));
      }
    }
    overlay.append(glow, core);
  }
  /** A running camera picture is a loop without end: only on the full stage (heat contract), never in balanced. */
  const cameraAllowed = () => document.body.dataset.nativeEffects === 'full' && document.body.dataset.nativeLightMotion !== 'off';
  /**
   * The camera behind the drive. Only while the stage runs at its full level (it is a running picture), at most 24
   * pictures a second, nothing recorded or sent: the stream stays in this page and is stopped when the view ends.
   * Android allows it only during a drive that asked for the camera and only with the owner's camera permission.
   * [report] hears 'loading', 'on', 'tap' (the picture waits for a touch), 'rest', 'denied', 'none', 'lost' (the system
   * ended the picture, e.g. with the app in the background). Refused, missing or lost stays so for this view.
   */
  function camera(host, report) {
    const video = document.createElement('video');
    video.className = 'holo-drive-video'; video.muted = true; video.autoplay = true; video.playsInline = true;
    video.setAttribute('playsinline', ''); video.setAttribute('aria-hidden', 'true');
    // An empty poster: Android's WebView would otherwise lay its grey play picture over the drive until the camera runs.
    video.poster = 'data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7';
    const overlay = shape('svg', {viewBox: '0 0 160 100', preserveAspectRatio: 'xMidYMid slice', class: 'holo-drive-guide', 'aria-hidden': 'true'});
    host.append(video, overlay);
    let stream = null, dead = false, pending = false, state = null, guideKey = '';
    const set = next => {if (!dead && state !== next) {state = next; report(next);}};
    function close() {
      for (const track of stream?.getTracks() ?? []) track.stop();
      stream = null; video.srcObject = null;
    }
    function play() {video.play().then(() => set('on')).catch(() => set('tap'));}
    const final = () => state === 'denied' || state === 'none' || state === 'lost';
    function open() {
      // Refused, missing or lost stays so for this view: no new question on every position.
      if (stream || pending || dead || final()) return;
      const media = navigator.mediaDevices;
      if (!media || typeof media.getUserMedia !== 'function') {set('none'); return;}
      pending = true; set('loading');
      media.getUserMedia({audio: false, video: {facingMode: {ideal: 'environment'}, width: {ideal: 1280}, height: {ideal: 720},
        frameRate: {ideal: Math.min(24, frameLimit()), max: 24}}}).then(opened => {
        pending = false;
        if (dead || !cameraAllowed()) {for (const track of opened.getTracks()) track.stop(); set('rest'); return;}
        stream = opened; video.srcObject = opened;
        // The system may end the picture (app in the background, another app takes the camera): no frozen picture.
        for (const track of opened.getVideoTracks())
          track.addEventListener('ended', () => {if (stream === opened && !dead) {close(); set('lost');}}, {once: true});
        play();
      }).catch(error => {
        pending = false;
        set(error && (error.name === 'NotAllowedError' || error.name === 'SecurityError') ? 'denied' : 'none');
      });
    }
    return {
      update(display) {
        if (dead) return;
        if (cameraAllowed()) open(); else if (!final()) {close(); set('rest');}
        const key = display.maneuver + ':' + (display.distance === null ? '' : Math.round(display.distance / 10));
        if (key !== guideKey) {guideKey = key; guide(overlay, display);}
      },
      play() {if (stream && !dead) play();},
      destroy() {dead = true; close(); host.replaceChildren();}
    };
  }

  window.ContinuumHoloMap = Object.freeze({create, camera, attribution: ATTRIBUTION, channelUrl});
})();
