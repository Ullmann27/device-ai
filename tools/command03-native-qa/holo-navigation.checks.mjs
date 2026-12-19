// Holo-Deck · Navigation in a real browser: the drive on the large screen with the live map (holo-map.js, MapLibre)
// or, without map data, the drawn road; the camera view; and the native map channel as the page sees it.
//
//   node tools/command03-native-qa/holo-navigation.checks.mjs
//     COMMAND03_MAP_MODE=online   lets this harness answer /map/v1/ like Android's MapTileChannel does (same fixed
//                                 routes, OpenFreeMap as upstream, cached in COMMAND03_MAP_CACHE); default "off":
//                                 the channel says the internet is off and the page must keep the drawn road.
//     COMMAND03_NAV_OUTPUT=<dir>  writes the pictures (wide and tall Fold, cover screen, fallback, camera) there.
//
// Checked: the page itself never leaves its own origin; the drive fills its screen (nothing cut off, no zoom); a new
// position moves the same map (no new map per update); without map data the drawn road and an honest line stay – also
// when the internet is allowed but the tile server does not answer, and when the internet is switched off during the
// drive; switched on during the drive, the map comes; the route before the drive (entry phase with a map) shows on the
// map and the drive keeps that map; the route service is named; the camera view needs the full stage and gives way to
// the map when refused or taken away; holo-deck.js keeps its rules.
// A browser on a build machine (software WebGL), not the Fold: it proves the page, not the device's frame rate.
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {createServer} from 'node:http';
import {readFile, mkdir, writeFile} from 'node:fs/promises';
import {resolve, extname, sep} from 'node:path';
import {fileURLToPath} from 'node:url';

const require = createRequire(import.meta.url);
const {chromium} = require(process.env.COMMAND03_PLAYWRIGHT_MODULE || 'playwright');
const root = resolve(fileURLToPath(new URL('../../app/src/main/assets/continuum-command03/', import.meta.url)));
const sample = JSON.parse(await readFile(new URL('fixtures/navigation-a2-graz.json', import.meta.url), 'utf8'));
const online = process.env.COMMAND03_MAP_MODE === 'online';
const cacheDir = process.env.COMMAND03_MAP_CACHE ? resolve(process.env.COMMAND03_MAP_CACHE) : null;
const output = process.env.COMMAND03_NAV_OUTPUT ? resolve(process.env.COMMAND03_NAV_OUTPUT) : null;
const mime = {'.html': 'text/html', '.css': 'text/css', '.js': 'application/javascript', '.png': 'image/png',
  '.jpg': 'image/jpeg', '.ttf': 'font/ttf', '.glb': 'model/gltf-binary', '.json': 'application/json'};
const scope = {sessionId: '12345678-1234-1234-1234-123456789abc', pageId: '11111111-1111-4111-8111-111111111111',
  viewId: '22222222-2222-4222-8222-222222222222', viewRevision: 1};
const base = {...scope, draftRevision: 1, ackEditRevision: 0, viewKind: 'CENTRAL', viewLabel: 'JARVIS', cpu: 12, ram: 61,
  telemetryAtElapsedMs: 100, chats: [], workRows: [], status: 'Bereit', busy: false, speaking: false, cloudBrain: true,
  presence: 'IDLE', tactical: {brain: 'LOCAL', internet: 'ALWAYS_ON', thermal: 0, battery: 78, charging: false},
  quality: 'FULL'};

/* ---------- The native map channel, as Android answers it (navigation/bild/MapTileRoutes.kt) ---------- */
const ROUTES = [/^status\.json$/, /^planet\.json$/, /^tiles\/[0-9]{8}_[0-9]{6}_pt\/(0|[1-9][0-9]?)\/(0|[1-9][0-9]{0,5})\/(0|[1-9][0-9]{0,5})\.pbf$/,
  /^fonts\/Noto Sans (Regular|Bold|Italic)\/(0|[1-9][0-9]{0,5})-[0-9]{1,6}\.pbf$/];
const channel = {asked: [], upstream: 0, refused: 0, failed: 0};
// How the channel answers right now (the checks switch it during a drive): 'on' – open (online: OpenFreeMap; without
// internet on this machine: a tile set with empty tiles, enough for the page's own logic), 'off' – the owner switched
// the internet off, 'unreachable' – the channel is open, but the tile server does not answer (no signal).
let channelMode = online ? 'on' : 'off';
const STUB_VERSION = '20261214_190122_pt';
// OpenFreeMap's terms for tools that fetch tiles: at most 4 requests at a time and an own User-Agent (as the app's
// channel: MapTileChannel parallel = 4). Answers are kept in COMMAND03_MAP_CACHE, so a second run asks nothing.
let upstreamBusy = 0;
const upstreamQueue = [];
async function upstream(address) {
  const key = cacheDir ? resolve(cacheDir, address.replace(/[^A-Za-z0-9._-]+/g, '_')) : null;
  if (key) {try {return {status: 200, body: await readFile(key)};} catch { /* not cached */ }}
  // A free slot is taken; otherwise the request waits until a finished one hands its slot over.
  if (upstreamBusy < 4) upstreamBusy++; else await new Promise(next => upstreamQueue.push(next));
  try {
    channel.upstream++;
    const response = await fetch(address, {headers: {'User-Agent': 'ContinuumNavigationQA/1.0'}, redirect: 'error'});
    const body = Buffer.from(await response.arrayBuffer());
    if (response.ok && key) {await mkdir(cacheDir, {recursive: true}); await writeFile(key, body);}
    return {status: response.status, body};
  } finally {
    const next = upstreamQueue.shift();
    if (next) next(); else upstreamBusy--;
  }
}
async function answerMap(path, response) {
  const rest = path.slice('/map/v1/'.length);
  channel.asked.push(rest);
  if (!ROUTES.some(route => route.test(rest))) {channel.refused++; response.writeHead(404).end(); return;}
  if (rest === 'status.json') {
    response.writeHead(200, {'Content-Type': 'application/json'}).end(JSON.stringify({state: channelMode === 'off' ? 'off' : 'on'}));
    return;
  }
  if (channelMode === 'off') {channel.refused++; response.writeHead(403).end(); return;}
  if (channelMode === 'unreachable') {channel.failed++; response.writeHead(502).end(); return;}
  if (!online) {
    if (rest === 'planet.json') response.writeHead(200, {'Content-Type': 'application/json'}).end(JSON.stringify({tilejson: '3.0.0',
      tiles: [`cnmap://tiles/${STUB_VERSION}/{z}/{x}/{y}.pbf`], minzoom: 0, maxzoom: 14, attribution: 'OpenFreeMap'}));
    else response.writeHead(204).end();
    return;
  }
  try {
    if (rest === 'planet.json') {
      const set = JSON.parse((await upstream('https://tiles.openfreemap.org/planet')).body.toString('utf8'));
      const version = /\/planet\/([0-9]{8}_[0-9]{6}_pt)\/\{z\}/.exec(set.tiles[0])[1];
      response.writeHead(200, {'Content-Type': 'application/json'}).end(JSON.stringify({tilejson: '3.0.0',
        tiles: [`cnmap://tiles/${version}/{z}/{x}/{y}.pbf`], minzoom: 0, maxzoom: 14, attribution: 'OpenFreeMap'}));
      return;
    }
    const address = rest.startsWith('tiles/') ? 'https://tiles.openfreemap.org/planet/' + rest.slice(6)
      : 'https://tiles.openfreemap.org/fonts/' + rest.slice(6).replace(/ /g, '%20');
    const answer = await upstream(address);
    if (answer.status === 404) {response.writeHead(204).end(); return;}
    if (answer.status !== 200) {response.writeHead(502).end(); return;}
    response.writeHead(200, {'Content-Type': 'application/x-protobuf'}).end(answer.body);
  } catch {response.writeHead(502).end();}
}

const server = createServer(async (request, response) => {
  const pathname = decodeURIComponent(new URL(request.url, 'http://x').pathname);
  if (pathname.startsWith('/map/v1/')) {await answerMap(pathname, response); return;}
  const path = resolve(root, '.' + pathname);
  if (path !== root && !path.startsWith(root + sep)) {response.writeHead(403).end(); return;}
  try {
    const body = await readFile(path);
    response.writeHead(200, {'Content-Type': mime[extname(path)] || 'application/octet-stream'}).end(body);
  } catch {response.writeHead(404).end();}
});
await new Promise(done => server.listen(0, '127.0.0.1', done));
const origin = 'http://127.0.0.1:' + server.address().port;
const browser = await chromium.launch({executablePath: process.env.COMMAND03_CHROMIUM_PATH || undefined, headless: true,
  args: ['--no-sandbox', '--enable-unsafe-swiftshader', '--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream']});

function drive(frame, extra = {}) {
  return {slot: 'GROSS', kind: 'navigation', live: true, tone: 'cyan', standing: true, title: 'Continuum Navigation',
    phase: 'fahrt', mode: 'auto', ...frame, ...extra};
}
// What navigation-logik (NavPanel, ValhallaRoutes.CREDIT) sends along with every map: the route service is named.
const ROUTE_CREDIT = 'Route: FOSSGIS Valhalla · Daten © OpenStreetMap-Mitwirkende (ODbL)';
const credited = frame => ({...frame, map: {...frame.map, attribution: ROUTE_CREDIT}});
const mapIs = (page, value, timeout = 90000) => page.waitForFunction(wanted =>
  document.querySelector('#holo-deck .holo-drive')?.dataset.map === wanted, value, {timeout}).then(() => true, () => false);
const noteSays = (page, pattern, timeout = 90000) => page.waitForFunction(source =>
  new RegExp(source).test(document.querySelector('#holo-deck .holo-drive-note')?.textContent ?? ''), pattern.source, {timeout})
  .then(() => true, () => false);
function snapshot(revision, big, effects = 'FULL') {
  return {...base, quality: effects, holo: {revision, open: true, mode: 'big', title: '', focus: null, caption: '',
    displays: [], board: null, big, screen: null, shown: 0, queue: []}};
}
async function open(viewport, permissions = []) {
  const context = await browser.newContext({viewport, isMobile: true, hasTouch: true, deviceScaleFactor: 2, permissions});
  const page = await context.newPage();
  const errors = [], outside = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {if (message.type() === 'error' && !/Failed to load resource/.test(message.text())) errors.push('console: ' + message.text());});
  page.on('request', request => {const url = request.url(); if (!url.startsWith(origin) && !url.startsWith('data:') && !url.startsWith('blob:')) outside.push(url);});
  await page.goto(origin + '/index.android.html', {waitUntil: 'load'});
  // Software WebGL on a shared build machine can hold the page for a long while: generous waits, not a frame test.
  await page.waitForFunction(() => !!window.ContinuumHolo && !!window.ContinuumNative, null, {timeout: 180000});
  return {context, page, errors, outside};
}
const readDrive = () => {
  const stage = document.querySelector('.center-stage .presence'), drive = document.querySelector('#holo-deck .holo-drive');
  const box = node => {if (!node) return null; const r = node.getBoundingClientRect(); return {x: r.x, y: r.y, w: r.width, h: r.height, bottom: r.bottom, right: r.right};};
  const visible = node => !!node && getComputedStyle(node).display !== 'none' && node.getBoundingClientRect().height > 0;
  const body = document.querySelector('#holo-deck .holo-big .holo-body');
  return {mode: stage.dataset.holoMode, big: stage.dataset.holoBig ?? null, map: drive?.dataset.map ?? null,
    phase: drive?.dataset.phase ?? null, note: drive?.querySelector('.holo-drive-note')?.textContent ?? '',
    attribution: drive?.querySelector('.holo-drive-attribution')?.textContent ?? '',
    zoom: drive?.style.zoom ?? '', body: box(body), drive: box(drive),
    parts: Object.fromEntries(['card', 'lanes', 'foot', 'mark', 'note', 'head', 'attribution'].map(name => {
      const node = drive?.querySelector('.holo-drive-' + name);
      return [name, visible(node) && node.textContent.trim() ? box(node) : null];})),
    canvas: !!drive?.querySelector('canvas.maplibregl-canvas'), road: visible(drive?.querySelector('.holo-drive-road svg')),
    scroll: [document.documentElement.scrollWidth, window.innerWidth]};
};
function inside(room, label) {
  assert.ok(room.drive && room.body, label + ': the drive is on the large screen');
  assert.equal(room.zoom, '', label + ': the drive is not zoomed');
  assert.ok(room.drive.bottom <= room.body.bottom + 1 && room.drive.right <= room.body.right + 1,
    `${label}: the drive fits its screen (drive ${JSON.stringify(room.drive)}, screen ${JSON.stringify(room.body)})`);
  for (const [name, part] of Object.entries(room.parts)) if (part) {
    assert.ok(part.y >= room.drive.y - 1 && part.bottom <= room.drive.bottom + 1 && part.x >= room.drive.x - 1 &&
      part.right <= room.drive.right + 1, `${label}: ${name} lies fully inside the drive (nothing cut off)`);
  }
  const apart = (a, b) => !a || !b || a.right <= b.x + 1 || b.right <= a.x + 1 || a.bottom <= b.y + 1 || b.bottom <= a.y + 1;
  for (const [one, other] of [['head', 'foot'], ['head', 'mark'], ['mark', 'foot'], ['mark', 'attribution'], ['foot', 'attribution']])
    assert.ok(apart(room.parts[one], room.parts[other]), `${label}: ${one} and ${other} do not overlap`);
  assert.ok(room.scroll[0] <= room.scroll[1], label + ': the room never scrolls sideways');
}
/** Waits until the map channel has been quiet for a while (tiles and fonts asked and answered). */
async function settle(page) {
  let last = -1;
  for (let round = 0; round < 40; round++) {
    await page.waitForTimeout(700);
    if (channel.asked.length === last) break;
    last = channel.asked.length;
  }
  await page.waitForTimeout(online ? 1500 : 300);
  // The large screen's entrance must have ended before anything is measured (a slow machine draws it slowly).
  await page.waitForFunction(() => document.getAnimations().every(animation => animation.playState !== 'running' ||
    animation.effect?.getComputedTiming?.().endTime === Infinity), null, {timeout: 20000, polling: 200}).catch(() => {});
}
const shot = async (page, name) => {if (output) await page.screenshot({path: resolve(output, name + '.png')});};

const evidence = {mode: online ? 'online' : 'off', sizes: {}, camera: {}, channel: null};
const [first, second] = sample.frames;
try {
  if (output) await mkdir(output, {recursive: true});
  for (const [name, viewport] of [['fold-breit', {width: 1112, height: 834}], ['fold-hoch', {width: 834, height: 1112}],
    ['aussen-hoch', {width: 412, height: 915}]]) {
    const {context, page, errors, outside} = await open(viewport);
    await page.evaluate(state => window.ContinuumNative.receive(state), snapshot(1, drive(credited(first), {traffic: sample.traffic})));
    await page.waitForFunction(() => document.querySelector('#holo-deck .holo-drive')?.dataset.map !== undefined, null, {timeout: 60000});
    if (online) await page.waitForFunction(() => document.querySelector('#holo-deck .holo-drive')?.dataset.map === 'on', null, {timeout: 90000});
    await settle(page);
    const room = await page.evaluate(readDrive);
    assert.equal(room.mode, 'big', name + ': the drive takes the large screen');
    assert.equal(room.big, 'navigation');
    inside(room, name);
    if (online) {
      assert.equal(room.map, 'on', name + ': the live map shows');
      assert.ok(room.canvas, name + ': MapLibre draws on its canvas');
      assert.match(room.attribution, /OpenStreetMap/, name + ': the attribution is visible');
    } else {
      assert.equal(room.map, 'none', name + ': without map data no map');
      assert.ok(room.road, name + ': the drawn road stays');
      assert.match(room.note, /Internet ist ausgeschaltet/, name + ': and the page says why');
      assert.ok(!room.canvas, name + ': no map is started without data');
    }
    assert.match(room.attribution, /FOSSGIS Valhalla/, name + ': the route service is named, with or without the map');
    await shot(page, 'navigation-' + name);
    // A new position: the same map moves, nothing is drawn anew.
    const marked = await page.evaluate(() => {const canvas = document.querySelector('#holo-deck .holo-drive canvas'); if (canvas) canvas.dataset.qaMark = 'same'; return !!canvas;});
    await page.evaluate(state => window.ContinuumNative.receive(state), {...snapshot(2, drive(credited(second), {traffic: sample.traffic})), viewRevision: 1});
    await page.waitForTimeout(online ? 1300 : 200);
    const moved = await page.evaluate(() => ({mark: document.querySelector('#holo-deck .holo-drive canvas')?.dataset.qaMark ?? null,
      distance: document.querySelector('#holo-deck .holo-drive-distance')?.textContent}));
    if (marked) assert.equal(moved.mark, 'same', name + ': a new position keeps the same map');
    assert.equal(moved.distance, '1,1 km', name + ': the instruction follows the new position');
    assert.deepEqual(outside, [], name + ': the page asked nothing outside its own origin');
    assert.deepEqual(errors, [], name + ': no errors');
    evidence.sizes[name] = {viewport, map: room.map, parts: room.parts, drive: room.drive};
    await context.close();
  }

  // No signal: the internet is allowed, but the tile server does not answer. The drawn road stays with an honest
  // line – never a black map without data.
  {
    channelMode = 'unreachable';
    const {context, page, errors, outside} = await open({width: 1112, height: 834});
    await page.evaluate(state => window.ContinuumNative.receive(state), snapshot(1, drive(credited(first), {traffic: sample.traffic})));
    await noteSays(page, /nicht erreichbar/);
    await settle(page);
    const room = await page.evaluate(readDrive);
    evidence.unreachable = {map: room.map, note: room.note, canvas: room.canvas, road: room.road};
    assert.equal(room.map, 'none', 'tile server unreachable: no map without data – ' + JSON.stringify(evidence.unreachable));
    assert.ok(room.road && !room.canvas, 'tile server unreachable: the drawn road stays');
    assert.match(room.note, /nicht erreichbar/, 'tile server unreachable: the page says why');
    inside(room, 'unreachable');
    await shot(page, 'navigation-ohne-verbindung');
    assert.deepEqual(outside, []);
    assert.deepEqual(errors, []);
    await context.close();
  }

  // The owner switches the internet on during the drive: the map comes without a new drive. Switched off again, the
  // map gives way to the drawn road and says why.
  {
    channelMode = 'off';
    const {context, page, errors, outside} = await open({width: 1112, height: 834});
    await page.evaluate(state => window.ContinuumNative.receive(state), snapshot(1, drive(credited(first))));
    assert.ok(await noteSays(page, /ausgeschaltet/), 'internet off at the start: the page says so');
    channelMode = 'on';
    const cameOn = await mapIs(page, 'on');
    const on = await page.evaluate(readDrive);
    evidence.switched = {on: {map: on.map, note: on.note, canvas: on.canvas}};
    assert.ok(cameOn && on.canvas, 'internet switched on during the drive: the live map comes – ' + JSON.stringify(evidence.switched.on));
    channelMode = 'off';
    // Far ahead, where the map has no tiles yet: the channel refuses them now.
    const shift = ([lat, lon]) => [lat + .25, lon + .25];
    const far = {...first, map: {...first.map, position: shift(first.map.position), route: first.map.route.map(shift), alternatives: []}};
    await page.evaluate(state => window.ContinuumNative.receive(state), {...snapshot(2, drive(credited(far))), viewRevision: 1});
    const gaveWay = await mapIs(page, 'none');
    const off = await page.evaluate(readDrive);
    evidence.switched.off = {map: off.map, note: off.note, canvas: off.canvas, road: off.road};
    assert.ok(gaveWay, 'internet switched off during the drive: the map gives way – ' + JSON.stringify(evidence.switched.off));
    assert.ok(off.road && !off.canvas, 'internet switched off during the drive: the drawn road returns');
    assert.match(off.note, /ausgeschaltet/, 'internet switched off during the drive: the page says why');
    assert.deepEqual(outside, []);
    assert.deepEqual(errors, []);
    await context.close();
  }

  // "Wie komme ich nach …?" – the route before the drive (navigation-logik NavPanel.preview: entry phase with the whole
  // route, zoom 11, pitch 0). The map shows all of it; the drive that follows keeps the same map.
  // In the internet mode "Fragen" the owner's yes to the route also names the live map: the lane then marks preview and
  // drive with mapGrant and the mapGrantRevision of that yes (for AgentActivity's map channel). The page takes only the
  // fields it knows – the extra fields must change nothing here, so these fixtures carry them.
  channelMode = 'on';
  for (const [name, viewport] of [['fold-breit', {width: 1112, height: 834}], ['aussen-hoch', {width: 412, height: 915}]]) {
    const preview = {position: first.map.route[0], bearing: 0, accuracyMeters: 8, route: first.map.route,
      alternatives: first.map.alternatives, zoom: 11, pitch: 0, attribution: ROUTE_CREDIT};
    const {context, page, errors, outside} = await open(viewport);
    await page.evaluate(state => window.ContinuumNative.receive(state),
      snapshot(1, drive({}, {phase: 'eingabe', destination: 'Flughafen Graz', map: preview, mapGrant: true, mapGrantRevision: 1})));
    const shown = await mapIs(page, 'on');
    await settle(page);
    const room = await page.evaluate(readDrive);
    const ask = await page.evaluate(() => {const node = document.querySelector('#holo-deck .holo-drive-ask');
      const r = node.getBoundingClientRect(); return {x: r.x, y: r.y, right: r.right, bottom: r.bottom, text: node.textContent};});
    evidence.preview = {...evidence.preview, [name]: {map: room.map, phase: room.phase, ask, attribution: room.attribution}};
    assert.ok(shown && room.canvas, name + ': the route before the drive shows on the map');
    assert.equal(room.phase, 'eingabe');
    assert.match(ask.text, /Flughafen Graz/, name + ': the destination stays named');
    assert.match(room.attribution, /FOSSGIS Valhalla/, name + ': the route service is named');
    assert.ok(ask.bottom <= room.drive.y + room.drive.h * .4, name + ': the destination leaves the map free (' + JSON.stringify(ask) + ')');
    for (const other of ['mark', 'attribution']) {
      const part = room.parts[other];
      assert.ok(!part || ask.right <= part.x + 1 || part.right <= ask.x + 1 || ask.bottom <= part.y + 1 || part.bottom <= ask.y + 1,
        `${name}: the destination and ${other} do not overlap`);
    }
    inside(room, 'preview ' + name);
    await shot(page, 'navigation-vorschau-' + name);
    // "Ja": the drive starts on the same map.
    await page.evaluate(() => {const canvas = document.querySelector('#holo-deck .holo-drive canvas'); if (canvas) canvas.dataset.qaMark = 'same';});
    await page.evaluate(state => window.ContinuumNative.receive(state), {...snapshot(2, drive(credited(first), {mapGrant: true, mapGrantRevision: 1})), viewRevision: 1});
    await page.waitForTimeout(1500);
    const driving = await page.evaluate(() => ({mark: document.querySelector('#holo-deck .holo-drive canvas')?.dataset.qaMark ?? null,
      phase: document.querySelector('#holo-deck .holo-drive')?.dataset.phase}));
    assert.equal(driving.phase, 'fahrt');
    assert.equal(driving.mark, 'same', name + ': the drive keeps the map of the preview');
    assert.deepEqual(outside, []);
    assert.deepEqual(errors, []);
    await context.close();
  }
  channelMode = online ? 'on' : 'off';

  // Entry: "Wohin?" fills the screen, no map is loaded for it.
  {
    const {context, page, errors} = await open({width: 1112, height: 834});
    await page.evaluate(state => window.ContinuumNative.receive(state),
      snapshot(1, drive({}, {phase: 'eingabe', destination: 'Flughafen Graz', map: undefined})));
    await page.waitForTimeout(400);
    const room = await page.evaluate(readDrive);
    assert.equal(room.phase, 'eingabe');
    assert.ok(!room.canvas, 'no map for the entry');
    await shot(page, 'navigation-eingabe');
    assert.deepEqual(errors, []);
    await context.close();
  }

  // Camera view: with the stage's release and a camera, the picture with the route's arrows; refused: the map returns.
  for (const [label, permissions] of [['erlaubt', ['camera']], ['verweigert', []]]) {
    const {context, page, errors} = await open({width: 1112, height: 834}, permissions);
    if (!permissions.length) await page.evaluate(() => {
      navigator.mediaDevices.getUserMedia = () => Promise.reject(Object.assign(new Error('denied'), {name: 'NotAllowedError'}));
    });
    await page.evaluate(state => window.ContinuumNative.receive(state), snapshot(1, drive(first, {camera: true})));
    // Opening the (fake) camera can take long on a loaded build machine: wait for the page's answer, not for a clock.
    if (permissions.length) await mapIs(page, 'camera'); else await noteSays(page, /Kamera nicht freigegeben/);
    const room = await page.evaluate(readDrive);
    const video = await page.evaluate(() => {const node = document.querySelector('#holo-deck .holo-drive-video');
      return node ? {playing: !node.paused && node.readyState >= 2, tracks: node.srcObject?.getTracks().length ?? 0} : null;});
    evidence.camera[label] = {map: room.map, note: room.note, video};
    if (permissions.length) {
      assert.equal(room.map, 'camera', 'camera allowed: the camera picture shows – ' + room.note + ' ' + JSON.stringify(video));
      assert.ok(video?.playing, 'the camera picture plays');
      await shot(page, 'navigation-kamera');
      // The stage withdraws its release (warm or computing): the camera stops, nothing keeps running.
      await page.evaluate(state => window.ContinuumNative.receive(state), {...snapshot(2, drive(first, {camera: true}), 'REDUCED'), busy: true, cloudBrain: false});
      await page.waitForTimeout(500);
      const resting = await page.evaluate(() => ({effects: document.body.dataset.nativeEffects,
        tracks: document.querySelector('#holo-deck .holo-drive-video')?.srcObject?.getTracks().length ?? 0,
        note: document.querySelector('#holo-deck .holo-drive-note')?.textContent}));
      evidence.camera.resting = resting;
      assert.equal(resting.tracks, 0, 'without the release the camera is closed');
      assert.match(resting.note, /Kamera ruht/);
    } else {
      assert.match(room.note, /Kamera nicht freigegeben/, 'camera refused: the page says so');
      assert.notEqual(room.map, 'camera');
      if (online) {
        await page.waitForFunction(() => document.querySelector('#holo-deck .holo-drive')?.dataset.map === 'on', null, {timeout: 90000});
        await shot(page, 'navigation-kamera-verweigert');
      }
    }
    assert.deepEqual(errors, []);
    await context.close();
  }

  // The system takes the camera away (app in the background, another app wants it): the map returns, the page says so.
  {
    const {context, page, errors} = await open({width: 1112, height: 834}, ['camera']);
    await page.evaluate(state => window.ContinuumNative.receive(state), snapshot(1, drive(first, {camera: true})));
    assert.ok(await mapIs(page, 'camera'), 'the camera picture shows');
    await page.evaluate(() => {
      for (const track of document.querySelector('#holo-deck .holo-drive-video').srcObject.getVideoTracks()) track.dispatchEvent(new Event('ended'));
    });
    const said = await noteSays(page, /abgebrochen/, 30000);
    const room = await page.evaluate(readDrive);
    evidence.camera.lost = {map: room.map, note: room.note};
    assert.ok(said && room.map !== 'camera', 'camera taken away: the page says so and the map returns – ' + JSON.stringify(evidence.camera.lost));
    assert.deepEqual(errors, []);
    await context.close();
  }

  // A balanced stage (warm, or chosen so): no running camera picture – a picture without end belongs to the full stage.
  {
    const {context, page, errors} = await open({width: 1112, height: 834}, ['camera']);
    await page.evaluate(state => window.ContinuumNative.receive(state), snapshot(1, drive(first, {camera: true}), 'BALANCED'));
    await page.waitForTimeout(1500);
    const balanced = await page.evaluate(() => ({effects: document.body.dataset.nativeEffects,
      tracks: document.querySelector('#holo-deck .holo-drive-video')?.srcObject?.getTracks().length ?? 0,
      note: document.querySelector('#holo-deck .holo-drive-note')?.textContent}));
    evidence.camera.balanced = balanced;
    assert.equal(balanced.effects, 'balanced');
    assert.equal(balanced.tracks, 0, 'balanced stage: no camera stream');
    assert.match(balanced.note, /Kamera ruht/);
    assert.deepEqual(errors, []);
    await context.close();
  }

  // holo-deck.js keeps the rules of the deck (holo-map.js holds the map's own network channel and the camera).
  const script = await readFile(resolve(root, 'holo-deck.js'), 'utf8');
  for (const [name, pattern] of [['setInterval', /\bsetInterval\s*\(/], ['innerHTML', /\.innerHTML\b/], ['fetch', /\bfetch\s*\(/],
    ['XMLHttpRequest', /XMLHttpRequest/], ['new canvas', /createElement\(\s*['"]canvas/], ['eval', /\beval\s*\(/],
    ['a traffic source it was not told', /\|\|\s*['"]Ö3['"]/]])
    assert.equal(pattern.test(script), false, `holo-deck.js must not use ${name}`);
  const mapScript = await readFile(resolve(root, 'holo-map.js'), 'utf8');
  for (const [name, pattern] of [['setInterval', /\bsetInterval\s*\(/], ['innerHTML', /\.innerHTML\b/], ['eval', /\beval\s*\(/],
    ['a foreign address', /https?:\/\/(?!www\.w3\.org)/]])
    assert.equal(pattern.test(mapScript), false, `holo-map.js must not use ${name}`);
  evidence.channel = {asked: channel.asked.length, refused: channel.refused, upstream: channel.upstream};
  if (online) assert.ok(channel.asked.some(path => path.startsWith('tiles/')), 'tiles were asked through the channel');
} finally {
  await browser.close();
  server.close();
}
if (output) await writeFile(resolve(output, 'holo-navigation-evidence.json'), JSON.stringify(evidence, null, 1));
console.log('HOLO_NAVIGATION_CHECKS_PASS mode=' + evidence.mode + ' sizes=' + Object.keys(evidence.sizes).length +
  ' channel=' + JSON.stringify(evidence.channel) + ' (browser on a build machine, not the Fold)');
