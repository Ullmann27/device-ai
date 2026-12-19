#!/usr/bin/env node
// Desk probe for the heat work on the Command03 stage: what does the real page do while NOTHING happens?
//
//   STAGE_PROBE_PLAYWRIGHT=/path/to/node_modules/playwright \
//   STAGE_PROBE_ASSETS=/path/to/app/src/main/assets/continuum-command03 \
//   node tools/stage-heat-probe/stage-idle-probe.mjs
//
// It serves the stage's own files (read only), plays the states Android sends (idle, speaking, thinking with a
// cloud brain, thinking on the device, each tier) and reads for every state:
//   * frames the stage's frame governor really hands on per second, and how often the page is woken for them
//     (the governor's own counter, ContinuumNative.frameProbe),
//   * main-thread time of the page per second (Chromium: Performance.getMetrics, TaskDuration/ScriptDuration),
//   * processor time of the page's processes per second (Chromium: SystemInfo.getProcessInfo),
//   * endless CSS animations that are running, with the element they run on,
//   * whether the page listens to the motion sensors (deviceorientation/devicemotion).
//
// A second pass plays the same idle state against a copy of native-bridge.js that is changed IN MEMORY ONLY (the
// file on disk is never written): the proposed rest levels (state.rest = {level, frameCap, pauseLoops}) and a
// governor that sleeps between frames instead of waking on every display frame. It refuses to run that pass when
// the lines it replaces are not found exactly once, so it can never report a change it did not apply.
//
// STAGE_PROBE_MODE=as-is plays every state (including the ones with a rest record) against the files as they are,
// without any change in memory: run it once on the files before and once after a change for a fair comparison.
//
// This is a browser on a build machine with software rendering. It proves what the page asks the device to do
// (frames, wake-ups, running loops, sensors) and gives relative processor numbers; it does not measure the heat,
// the graphics chip or the battery of the phone.
import {createRequire} from 'node:module';
import {createServer} from 'node:http';
import {readFile, writeFile} from 'node:fs/promises';
import {resolve, extname, sep} from 'node:path';
import {fileURLToPath} from 'node:url';

const require = createRequire(import.meta.url);
const {chromium} = require(process.env.STAGE_PROBE_PLAYWRIGHT || 'playwright');
const root = resolve(process.env.STAGE_PROBE_ASSETS ||
  fileURLToPath(new URL('../../app/src/main/assets/continuum-command03/', import.meta.url)));
const seconds = Math.min(60, Math.max(2, Number(process.env.STAGE_PROBE_SECONDS || 6)));
const output = process.env.STAGE_PROBE_OUTPUT ? resolve(process.env.STAGE_PROBE_OUTPUT) : null;
// A phone-sized page by default. A software-rendering build machine cannot draw that 30 times a second; a smaller
// page (STAGE_PROBE_VIEWPORT=320x568 STAGE_PROBE_SCALE=1) leaves it room, so that the frame limit itself is what holds.
const size = /^(\d{3,4})x(\d{3,4})$/.exec(process.env.STAGE_PROBE_VIEWPORT || '412x915');
if (size === null) {console.error('STAGE_PROBE_BLOCKED: STAGE_PROBE_VIEWPORT must look like 412x915'); process.exit(2);}
const viewport = {width: Number(size[1]), height: Number(size[2])};
const scale = Math.min(3, Math.max(1, Number(process.env.STAGE_PROBE_SCALE || 2)));
const mime = {'.html': 'text/html', '.css': 'text/css', '.js': 'application/javascript', '.png': 'image/png',
  '.jpg': 'image/jpeg', '.ttf': 'font/ttf', '.glb': 'model/gltf-binary', '.json': 'application/json'};
const scope = {sessionId: '12345678-1234-1234-1234-123456789abc', pageId: '11111111-1111-4111-8111-111111111111',
  viewId: '22222222-2222-4222-8222-222222222222', viewRevision: 1};
const base = {...scope, draftRevision: 1, ackEditRevision: 0, viewKind: 'CENTRAL', viewLabel: 'JARVIS', cpu: 12, ram: 84,
  telemetryAtElapsedMs: 100, chats: [], workRows: [], status: 'Bereit', busy: false, speaking: false, cloudBrain: false,
  presence: 'IDLE', tactical: {brain: 'LOCAL', internet: 'ALWAYS_ON', thermal: 0, battery: 84, charging: false},
  quality: 'FULL'};
const room = {revision: 1, open: true, mode: 'room', title: '', focus: null, caption: '', displays: [], board: null,
  big: null, screen: null, shown: 0, queue: []};

// The proposed hook, as text replacements. Each `from` must occur exactly once in native-bridge.js.
const REST_HOOK = [{
  from: '    const frames=local?localComputeFrames[tier]:frameLimits[tier][busy?1:0];',
  to: `    const rest=state.rest!==null&&typeof state.rest==='object'?state.rest:null;
    const cap=rest!==null&&Number.isSafeInteger(rest.frameCap)&&rest.frameCap>=1&&rest.frameCap<=30?rest.frameCap:null;
    const unrested=local?localComputeFrames[tier]:frameLimits[tier][busy?1:0];
    const frames=cap===null?unrested:Math.min(unrested,cap);
    document.body.classList.toggle('native-rest-still',rest!==null&&rest.pauseLoops===true);
    if(rest!==null&&(rest.level==='awake'||rest.level==='calm'||rest.level==='still'))document.body.dataset.nativeRest=rest.level;
    else delete document.body.dataset.nativeRest;`}];
const SLEEPING_GOVERNOR = [{
  from: '      if(waiting.size && !armed) {armed = true;request(pump);}',
  to: `      if(waiting.size && !armed) {
        armed = true;
        const wait = timed && limit!==null ? 1000/limit-2-(time-last) : 0;
        if(wait>34) setTimeout(() => request(pump), wait-17); else request(pump);
      }`}];
const REST_STYLE = 'body[data-design="command03"].native-rest-still *,' +
  'body[data-design="command03"].native-rest-still *::before,' +
  'body[data-design="command03"].native-rest-still *::after{animation-play-state:paused!important;}';

function patched(source, changes) {
  let text = source;
  for (const change of changes) {
    const count = text.split(change.from).length - 1;
    if (count !== 1) throw new Error('STAGE_PROBE_BLOCKED: expected exactly one place for the change, found ' + count +
      ': ' + change.from.trim().slice(0, 70));
    text = text.replace(change.from, () => change.to);
  }
  return text;
}

const server = createServer(async (request, response) => {
  const path = resolve(root, '.' + decodeURIComponent(new URL(request.url, 'http://x').pathname));
  if (path !== root && !path.startsWith(root + sep)) {response.writeHead(403).end(); return;}
  try {
    const body = await readFile(path);
    response.writeHead(200, {'Content-Type': mime[extname(path)] || 'application/octet-stream'}).end(body);
  } catch {response.writeHead(404).end();}
});
await new Promise(done => server.listen(0, '127.0.0.1', done));
const url = 'http://127.0.0.1:' + server.address().port + '/index.android.html';
const browser = await chromium.launch({executablePath: process.env.STAGE_PROBE_CHROMIUM_PATH || undefined, headless: true,
  args: ['--no-sandbox', '--enable-unsafe-swiftshader']});

/** Counts who listens to the motion sensors; installed before any script of the page runs. */
const sensorCounter = () => {
  const sensors = {deviceorientation: 0, devicemotion: 0, deviceorientationabsolute: 0};
  const add = EventTarget.prototype.addEventListener, remove = EventTarget.prototype.removeEventListener;
  const seen = new Map();
  EventTarget.prototype.addEventListener = function (type, listener, ...rest) {
    if (type in sensors && listener) {
      const key = seen.get(listener) || new Set();
      if (!key.has(type)) {key.add(type); seen.set(listener, key); sensors[type]++;}
    }
    return add.call(this, type, listener, ...rest);
  };
  EventTarget.prototype.removeEventListener = function (type, listener, ...rest) {
    if (type in sensors && listener && seen.get(listener)?.has(type)) {seen.get(listener).delete(type); sensors[type]--;}
    return remove.call(this, type, listener, ...rest);
  };
  window.__stageProbeSensors = sensors;
};

/** Endless animations that are running right now, grouped by name, with one element each and whether it shows. */
const endlessAnimations = () => {
  const groups = new Map();
  for (const animation of document.getAnimations()) {
    if (animation.playState !== 'running') continue;
    const timing = animation.effect?.getComputedTiming?.();
    if (!timing || timing.iterations !== Infinity) continue;
    const target = animation.effect.target, name = animation.animationName || 'unnamed';
    const box = target?.getBoundingClientRect?.(), style = target ? getComputedStyle(target) : null;
    const shown = !!box && box.width > 0 && box.height > 0 && style.visibility !== 'hidden' && style.display !== 'none';
    const label = target ? target.tagName.toLowerCase() + (target.id ? '#' + target.id : '') +
      (typeof target.className === 'string' && target.className ? '.' + target.className.trim().split(/\s+/).join('.') : '') +
      (animation.effect.pseudoElement || '') : '?';
    const group = groups.get(name) || {name, count: 0, shown: 0, example: label};
    group.count++; if (shown) group.shown++;
    groups.set(name, group);
  }
  return [...groups.values()].sort((a, b) => b.count - a.count);
};

async function open(changes) {
  const context = await browser.newContext({viewport, isMobile: true, hasTouch: true, deviceScaleFactor: scale});
  const page = await context.newPage();
  await page.addInitScript(sensorCounter);
  if (changes) {
    const source = patched(await readFile(resolve(root, 'native-bridge.js'), 'utf8'), changes);
    await page.route('**/native-bridge.js', route => route.fulfill({contentType: 'application/javascript', body: source}));
  }
  const errors = [];
  page.on('pageerror', error => errors.push(String(error).slice(0, 200)));
  await page.goto(url, {waitUntil: 'load'});
  await page.waitForFunction(() => !!window.ContinuumNative, null, {timeout: 15000});
  if (changes) await page.addStyleTag({content: REST_STYLE});
  const cdp = await context.newCDPSession(page);
  await cdp.send('Performance.enable');
  const system = await browser.newBrowserCDPSession();
  return {context, page, cdp, system, errors};
}

const metricsOf = async cdp => Object.fromEntries((await cdp.send('Performance.getMetrics')).metrics.map(m => [m.name, m.value]));
const cpuOf = async system => {
  const info = await system.send('SystemInfo.getProcessInfo');
  const byType = {};
  for (const process of info.processInfo) byType[process.type] = (byType[process.type] || 0) + process.cpuTime;
  return byType;
};
const round = (value, digits = 1) => Math.round(value * 10 ** digits) / 10 ** digits;

async function measure(stage, name, state) {
  const {page, cdp, system} = stage;
  await page.evaluate(snapshot => window.ContinuumNative.receive(snapshot), state);
  // Let entrances and the scene's own adaptation settle before counting.
  await page.waitForTimeout(2500);
  await page.evaluate(() => window.ContinuumNative.frameProbe('start'));
  const scene0 = await page.evaluate(() => window.ContinuumScene?.getStatus?.() ?? null);
  const before = await metricsOf(cdp), cpu0 = await cpuOf(system), t0 = Date.now();
  await page.waitForTimeout(seconds * 1000);
  const after = await metricsOf(cdp), cpu1 = await cpuOf(system), wall = (Date.now() - t0) / 1000;
  const probe = await page.evaluate(() => window.ContinuumNative.frameProbe('stop'));
  const page1 = await page.evaluate(() => ({
    effects: document.body.dataset.nativeEffects ?? null, frameLimit: document.body.dataset.frameLimit ?? null,
    rest: document.body.dataset.nativeRest ?? null, holo: document.body.classList.contains('holo-on'),
    sensors: {...window.__stageProbeSensors}, scene: window.ContinuumScene?.getStatus?.() ?? null}));
  const endless = await page.evaluate(endlessAnimations);
  const perSecond = key => round((after[key] - before[key]) * 1000 / wall);
  const cpu = {};
  for (const type of Object.keys(cpu1)) cpu[type] = round(((cpu1[type] || 0) - (cpu0[type] || 0)) * 1000 / wall);
  return {name, seconds: round(wall), effects: page1.effects, frameLimit: page1.frameLimit, rest: page1.rest,
    holoOpen: page1.holo,
    framesPerSecond: round(probe.delivered * 1000 / probe.observedMs), wakeUpsPerSecond: round(probe.ticks * 1000 / probe.observedMs),
    sceneFramesPerSecond: scene0 && page1.scene ? round((page1.scene.renderedFrames - scene0.renderedFrames) / wall) : null,
    sceneResolutionScale: page1.scene?.resolutionScale ?? null,
    mainThreadMsPerSecond: perSecond('TaskDuration'), scriptMsPerSecond: perSecond('ScriptDuration'),
    styleMsPerSecond: perSecond('RecalcStyleDuration'), layoutMsPerSecond: perSecond('LayoutDuration'),
    styleRunsPerSecond: round((after.RecalcStyleCount - before.RecalcStyleCount) / wall),
    processCpuMsPerSecond: cpu, sensors: page1.sensors,
    endlessRunning: endless.reduce((sum, group) => sum + group.count, 0),
    endlessShown: endless.reduce((sum, group) => sum + group.shown, 0), endless};
}

const idle = {...base};
const real = [
  ['Leerlauf FULL, Raum zu', {...idle}],
  ['Leerlauf FULL, Raum offen', {...idle, holo: room}],
  ['Leerlauf BALANCED, Raum offen', {...idle, quality: 'BALANCED', holo: room}],
  ['Leerlauf REDUCED, Raum offen', {...idle, quality: 'REDUCED', holo: room}],
  ['Spricht FULL, Raum offen', {...idle, speaking: true, presence: 'SPEAKING', holo: room}],
  ['Denkt mit Cloud FULL, Raum offen', {...idle, busy: true, cloudBrain: true, presence: 'THINKING', holo: room}],
  ['Denkt am Geraet FULL, Raum offen', {...idle, busy: true, presence: 'THINKING', holo: room}]];
const rested = [
  ['Leerlauf FULL, Raum offen, rest fehlt', {...idle, holo: room}],
  ['Leerlauf FULL, Raum offen, rest calm 12', {...idle, holo: room, rest: {level: 'calm', frameCap: 12, pauseLoops: false, quietSeconds: 20}}],
  ['Leerlauf FULL, Raum offen, rest still 2', {...idle, holo: room, rest: {level: 'still', frameCap: 2, pauseLoops: true, quietSeconds: 120}}],
  ['Leerlauf FULL, Raum offen, wieder wach', {...idle, holo: room, rest: {level: 'awake', frameCap: 30, pauseLoops: false, quietSeconds: 0}}],
  // Work on the device: the page's own limit of 5 holds, the rest level stays awake. Shows what the governor costs.
  ['Denkt am Geraet FULL, Raum offen, wach', {...idle, busy: true, presence: 'THINKING', holo: room,
    rest: {level: 'awake', frameCap: 30, pauseLoops: false, quietSeconds: 0}}]];

const mode = process.env.STAGE_PROBE_MODE || 'proposal';
if (mode !== 'proposal' && mode !== 'as-is') {console.error('STAGE_PROBE_BLOCKED: STAGE_PROBE_MODE is proposal or as-is'); process.exit(2);}
const plan = mode === 'as-is' ? [['Seite wie sie ist, alle Zustaende', null, [...real, ...rested]]] : [
  ['Seite wie sie ist', null, real],
  ['Vorschlag Ruhestufen (nur im Speicher)', REST_HOOK, rested],
  ['Vorschlag Ruhestufen + schlafender Bildtakt (nur im Speicher)', [...REST_HOOK, ...SLEEPING_GOVERNOR], rested]];
const results = {schema: 'continuum-stage-idle-probe-v1', assets: root, mode, secondsPerState: seconds, viewport, scale, passes: []};
let failed = false;
try {
  for (const [title, changes, states] of plan) {
    const stage = await open(changes);
    const rows = [];
    for (const [name, state] of states) rows.push(await measure(stage, name, state));
    results.passes.push({title, pageErrors: stage.errors, rows});
    await stage.context.close();
  }
} catch (error) {
  failed = true;
  console.error(String(error?.message || error));
} finally {
  await browser.close();
  server.close();
}

for (const pass of results.passes) {
  console.log('\n== ' + pass.title + (pass.pageErrors.length ? '  (Seitenfehler: ' + pass.pageErrors.length + ')' : ''));
  console.log(['Zustand', 'Effekte', 'Takt', 'Bilder/s', 'Wecken/s', 'Szene/s', 'Haupt ms/s', 'Skript ms/s', 'Stil/s',
    'Renderer ms/s', 'GPU ms/s', 'Endlos laeuft (sichtbar)', 'Sensor'].join(' | '));
  for (const row of pass.rows) console.log([row.name, row.effects, row.frameLimit, row.framesPerSecond, row.wakeUpsPerSecond,
    row.sceneFramesPerSecond, row.mainThreadMsPerSecond, row.scriptMsPerSecond, row.styleRunsPerSecond,
    row.processCpuMsPerSecond.renderer ?? '-', row.processCpuMsPerSecond.GPU ?? '-',
    row.endlessRunning + ' (' + row.endlessShown + ')', row.sensors.deviceorientation + row.sensors.devicemotion +
    row.sensors.deviceorientationabsolute].join(' | '));
}
if (output) await writeFile(output, JSON.stringify(results, null, 2));
console.log(failed ? '\nSTAGE_PROBE_FAILED' : '\nSTAGE_PROBE_DONE passes=' + results.passes.length);
process.exit(failed ? 1 : 0);
