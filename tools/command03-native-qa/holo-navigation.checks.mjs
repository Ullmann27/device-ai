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
// position moves the same map (no new map per update); without map data the drawn road and an honest line stay; the
// camera view needs the stage's motion release and gives way to the map when refused; holo-deck.js keeps its rules.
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
const channel = {asked: [], upstream: 0, refused: 0};
async function upstream(address) {
  const key = cacheDir ? resolve(cacheDir, address.replace(/[^A-Za-z0-9._-]+/g, '_')) : null;
  if (key) {try {return {status: 200, body: await readFile(key)};} catch { /* not cached */ }}
  channel.upstream++;
  const response = await fetch(address, {headers: {'User-Agent': 'ContinuumNavigationQA/1.0'}, redirect: 'error'});
  const body = Buffer.from(await response.arrayBuffer());
  if (response.ok && key) {await mkdir(cacheDir, {recursive: true}); await writeFile(key, body);}
  return {status: response.status, body};
}
async function answerMap(path, response) {
  const rest = path.slice('/map/v1/'.length);
  channel.asked.push(rest);
  if (!ROUTES.some(route => route.test(rest))) {channel.refused++; response.writeHead(404).end(); return;}
  if (rest === 'status.json') {
    response.writeHead(200, {'Content-Type': 'application/json'}).end(JSON.stringify({state: online ? 'on' : 'off'}));
    return;
  }
  if (!online) {channel.refused++; response.writeHead(403).end(); return;}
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
  await page.waitForFunction(() => !!window.ContinuumHolo && !!window.ContinuumNative, null, {timeout: 30000});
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
}
const shot = async (page, name) => {if (output) await page.screenshot({path: resolve(output, name + '.png')});};

const evidence = {mode: online ? 'online' : 'off', sizes: {}, camera: {}, channel: null};
const [first, second] = sample.frames;
try {
  if (output) await mkdir(output, {recursive: true});
  for (const [name, viewport] of [['fold-breit', {width: 1112, height: 834}], ['fold-hoch', {width: 834, height: 1112}],
    ['aussen-hoch', {width: 412, height: 915}]]) {
    const {context, page, errors, outside} = await open(viewport);
    await page.evaluate(state => window.ContinuumNative.receive(state), snapshot(1, drive(first, {traffic: sample.traffic})));
    await page.waitForFunction(() => document.querySelector('#holo-deck .holo-drive')?.dataset.map !== undefined, null, {timeout: 5000});
    if (online) await page.waitForFunction(() => document.querySelector('#holo-deck .holo-drive')?.dataset.map === 'on', null, {timeout: 30000});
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
    await shot(page, 'navigation-' + name);
    // A new position: the same map moves, nothing is drawn anew.
    const marked = await page.evaluate(() => {const canvas = document.querySelector('#holo-deck .holo-drive canvas'); if (canvas) canvas.dataset.qaMark = 'same'; return !!canvas;});
    await page.evaluate(state => window.ContinuumNative.receive(state), {...snapshot(2, drive(second, {traffic: sample.traffic})), viewRevision: 1});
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
    await page.waitForTimeout(2500);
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
        await page.waitForFunction(() => document.querySelector('#holo-deck .holo-drive')?.dataset.map === 'on', null, {timeout: 30000});
        await shot(page, 'navigation-kamera-verweigert');
      }
    }
    assert.deepEqual(errors, []);
    await context.close();
  }

  // holo-deck.js keeps the rules of the deck (holo-map.js holds the map's own network channel and the camera).
  const script = await readFile(resolve(root, 'holo-deck.js'), 'utf8');
  for (const [name, pattern] of [['setInterval', /\bsetInterval\s*\(/], ['innerHTML', /\.innerHTML\b/], ['fetch', /\bfetch\s*\(/],
    ['XMLHttpRequest', /XMLHttpRequest/], ['new canvas', /createElement\(\s*['"]canvas/], ['eval', /\beval\s*\(/]])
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
