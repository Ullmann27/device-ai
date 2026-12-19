// The stage's computer window (holo kind "computer", fed by computer/desk/DeskStageFeed) in a real browser.
//
//   COMMAND03_PLAYWRIGHT_MODULE=… [COMMAND03_DESK_OUTPUT=dir] node tools/command03-native-qa/computer-desk.checks.mjs
//
// Checked with an invented sample app: while the room covers the page, the live device pictures lie in the computer
// window and are acknowledged there by the unchanged visibility rule (decoded, connected, opaque, in view, topmost);
// a later window update changes it in place (same element, no new entrance) while pictures keep being acknowledged;
// the marker sits on the spot it names; when the window leaves, the next picture is covered and therefore reported
// hidden, never presented; with the room closed the page's own monitor is used as before. Also printed: packet →
// acknowledgement of the first picture in the room and on the page's monitor (which waits for the 950 ms flight).
//
// Pictures are fed as the projection feeds them: the next one shortly after the page answered the previous one, so
// that every picture's own 1.5 s lease is renewed in time even on a loaded build machine.
//
// This is a browser on a build machine, not the Fold: it proves the page's logic, not the device's timing.
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {createServer} from 'node:http';
import {readFile, mkdir} from 'node:fs/promises';
import {resolve, extname, sep} from 'node:path';
import {fileURLToPath} from 'node:url';

const require = createRequire(import.meta.url);
const {chromium} = require(process.env.COMMAND03_PLAYWRIGHT_MODULE || 'playwright');
const root = resolve(fileURLToPath(new URL('../../app/src/main/assets/continuum-command03/', import.meta.url)));
const output = process.env.COMMAND03_DESK_OUTPUT ? resolve(process.env.COMMAND03_DESK_OUTPUT) : null;
if (output) await mkdir(output, {recursive: true});
const mime = {'.html': 'text/html', '.css': 'text/css', '.js': 'application/javascript', '.png': 'image/png',
  '.ttf': 'font/ttf', '.glb': 'model/gltf-binary', '.json': 'application/json'};
const server = createServer(async (req, res) => {
  const path = resolve(root, '.' + decodeURIComponent(new URL(req.url, 'http://x').pathname));
  if (path !== root && !path.startsWith(root + sep)) {res.writeHead(403).end(); return;}
  try {res.writeHead(200, {'Content-Type': mime[extname(path)] || 'application/octet-stream'}).end(await readFile(path));}
  catch {res.writeHead(404).end();}
});
await new Promise(done => server.listen(0, '127.0.0.1', done));
const url = 'http://127.0.0.1:' + server.address().port + '/index.android.html';
const browser = await chromium.launch({headless: true, args: ['--no-sandbox', '--enable-unsafe-swiftshader']});
const scope = {sessionId: '12345678-1234-1234-1234-123456789abc', pageId: '11111111-1111-4111-8111-111111111111',
  viewId: '22222222-2222-4222-8222-222222222222', viewRevision: 1};
const base = {...scope, draftRevision: 1, ackEditRevision: 0, viewKind: 'CENTRAL', viewLabel: 'JARVIS', cpu: 12, ram: 84,
  telemetryAtElapsedMs: 100, chats: [], workRows: [], status: 'Bereit', busy: true, speaking: false, cloudBrain: true,
  presence: 'IDLE', tactical: {brain: 'LOCAL', internet: 'ALWAYS_ON', thermal: 0, battery: 84, charging: false}, quality: 'FULL'};
const holoOf = (revision, open, big) => ({revision, open, mode: big ? 'big' : 'talk', title: '', focus: null, caption: '',
  displays: [], board: null, big: big ? {...big, slot: 'GROSS', live: true, tone: 'cyan', standing: true} : null,
  screen: null, shown: 0, queue: []});
const window_ = (status, extra = {}) => ({kind: 'computer', title: 'Computer', note: extra.note || '',
  screen: {app: 'Beispiel-App', status, halt: !!extra.halt, ...(extra.thumb ? {thumbDataUri: extra.thumb, aspect: extra.aspect} : {})},
  ...(extra.marker ? {marker: extra.marker} : {})});
const packet = (sequence, extra) => ({...scope, generation: 1, sequence, active: true, status: 'LIVE', reason: 'Live',
  taskId: 'computer-sample', captureSession: '7', targetPackage: 'org.example.sample', sourceEpoch: 1, ...extra});
const framePacket = (sequence, picture) => packet(sequence, {frameDataUri: picture.frame, width: 360, height: 640,
  ageMs: 10, staleAfterMs: 1500, sourceSequence: sequence - 1, viewport: [0, 0, 1, 1]});

async function open(viewport) {
  const context = await browser.newContext({viewport, isMobile: true, hasTouch: true, deviceScaleFactor: 1});
  const page = await context.newPage();
  const sent = [];
  page.on('request', request => {
    const match = /frame-(presented|hidden)/.exec(request.url());
    if (match) sent.push({what: match[0], at: Date.now(), sequence: Number(new URL(request.url()).searchParams.get('sequence'))});
  });
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.goto(url, {waitUntil: 'load'});
  await page.waitForFunction(() => !!window.ContinuumHolo?.computerHost && !!window.ContinuumNative, null, {timeout: 10000});
  // An invented app screen, 360 × 640 as a capture would deliver it, and its reduced preview.
  const picture = await page.evaluate(() => {
    const draw = (w, h) => {
      const canvas = document.createElement('canvas'); canvas.width = w; canvas.height = h;
      const g = canvas.getContext('2d'); g.scale(w / 360, h / 640);
      g.fillStyle = '#f4f6f8'; g.fillRect(0, 0, 360, 640);
      g.fillStyle = '#2b5fd9'; g.fillRect(0, 0, 360, 64);
      g.fillStyle = '#fff'; g.font = 'bold 20px sans-serif'; g.fillText('Beispiel-App', 16, 40);
      g.fillStyle = '#fff'; g.fillRect(16, 84, 328, 44); g.strokeStyle = '#9aa7b4'; g.strokeRect(16, 84, 328, 44);
      g.fillStyle = '#7b8794'; g.font = '16px sans-serif'; g.fillText('Suchen', 30, 112);
      for (let i = 0; i < 5; i++) {
        g.fillStyle = '#fff'; g.fillRect(16, 150 + i * 78, 328, 66);
        g.fillStyle = '#1f2933'; g.font = '15px sans-serif'; g.fillText('Eintrag ' + (i + 1), 78, 178 + i * 78);
      }
      return canvas.toDataURL('image/jpeg', .7);
    };
    return {frame: draw(360, 640), thumb: draw(180, 320)};
  });
  return {page, context, sent, errors, picture};
}
const receive = (page, holo) => page.evaluate(state => window.ContinuumNative.receive(state), {...base, holo});
const computer = (page, data) => page.evaluate(value => window.ContinuumNative.computer(value), data);
const shot = async (page, name) => { if (output) await page.screenshot({path: resolve(output, name + '.png')}); };
const pause = ms => new Promise(done => setTimeout(done, ms));

// The page's first answer for one picture (by its sequence): presented (decoded, visible, topmost) or hidden.
const answer = async (sent, sequence, wait = 4000) => {
  const end = Date.now() + wait;
  while (Date.now() < end) {
    const found = sent.find(entry => entry.sequence === sequence);
    if (found) return found;
    await pause(10);
  }
  return null;
};

// Feeds pictures as the projection does: the next one 200 ms after the page answered the previous one.
function feeder(page, sent, picture, first) {
  const fed = new Map();
  let next = first, running = true;
  const loop = (async () => {
    while (running) {
      const sequence = next++;
      fed.set(sequence, Date.now());
      await computer(page, framePacket(sequence, picture));
      await answer(sent, sequence, 3000);
      await pause(200);
    }
  })();
  return {fed, stop: async () => {running = false; await loop; return {next, at: Date.now()};}};
}

// Judges a fed run: every picture's first answer is "presented"; a picture is reported hidden only after its
// successor was sent (a replaced picture, which Android ignores once a newer one is pending), never while it was the
// newest one – that report would stop the task on the device.
function judge(name, sent, fed, until) {
  const answers = [...fed.keys()].map(sequence => [sequence, sent.find(entry => entry.sequence === sequence)?.what]);
  for (const [sequence, what] of answers) {
    if (what) assert.equal(what, 'frame-presented', name + ': picture ' + sequence + ' was answered ' + what + ' ' +
      JSON.stringify(sent));
  }
  for (const report of sent.filter(entry => entry.what === 'frame-hidden' && entry.at < until)) {
    const successor = fed.get(report.sequence + 1);
    assert.ok(successor !== undefined && successor < report.at, name + ': the newest picture was reported hidden ' +
      JSON.stringify(report) + ' ' + JSON.stringify(sent));
  }
  return answers.filter(([, what]) => what === 'frame-presented').map(([sequence]) => sequence);
}
const results = {};

// 1. The room covers the page: the pictures are acknowledged in the computer window, the window is updated in place
//    while they flow, then it leaves and the next picture is covered.
for (const [name, viewport] of [['fold', {width: 834, height: 1112}], ['cover', {width: 412, height: 915}]]) {
  const {page, context, sent, errors, picture} = await open(viewport);
  await receive(page, holoOf(1, true, window_('FREIGABE', {note: 'Wartet auf deine Freigabe'})));
  await page.waitForTimeout(1200);
  await shot(page, name + '-1-freigabe');
  await computer(page, packet(1, {status: 'WAITING', reason: 'Warte auf erstes echtes Bild'}));
  const pictures = feeder(page, sent, picture, 2);
  const first = await answer(sent, 2, 5000);
  assert.equal(first?.what, 'frame-presented', name + ': the first picture in the computer window is acknowledged ' +
    JSON.stringify(sent));
  const before = await page.evaluate(() => {
    const image = document.querySelector('img.native-computer-image'), win = document.querySelector('#holo-deck .holo-computer');
    window.__desk = {win, enter: document.querySelector('#holo-deck .holo-big')?.dataset.enter};
    return {inWindow: !!image?.closest('#holo-deck .holo-computer-live')};
  });
  assert.ok(before.inWindow, name + ': the picture lies in the computer window while the room is open');
  // The window's update (state, preview, marker) arrives while pictures keep flowing.
  const marker = {x: .5, y: 106 / 640, label: 'als Nächstes', mode: 'machen'};
  const updated = Date.now();
  await receive(page, holoOf(2, true, window_('LIVE', {note: 'Ziel gewählt', thumb: picture.thumb, aspect: .5625, marker})));
  await page.waitForTimeout(1500);
  const after = await page.evaluate(() => {
    const image = document.querySelector('img.native-computer-image'), win = document.querySelector('#holo-deck .holo-computer');
    if (!image) return {missing: document.querySelector('.native-computer-status')?.textContent || 'no status'};
    const rect = image.getBoundingClientRect(), top = document.elementFromPoint((rect.left + rect.right) / 2, (rect.top + rect.bottom) / 2);
    const ring = document.querySelector('#holo-deck .holo-computer-marker')?.getBoundingClientRect();
    return {sameWindow: win === window.__desk.win, sameEntrance: document.querySelector('#holo-deck .holo-big')?.dataset.enter === window.__desk.enter,
      inWindow: !!image.closest('#holo-deck .holo-computer-live'), topmost: top === image,
      rect: [rect.left, rect.top, rect.width, rect.height], ring: ring && [ring.left + ring.width / 2, ring.top + ring.height / 2],
      status: win?.querySelector('.holo-computer-state')?.textContent};
  });
  await shot(page, name + '-2-live');
  const stopped = await pictures.stop();
  const presented = judge(name, sent, pictures.fed, stopped.at);
  assert.ok(presented.filter(sequence => pictures.fed.get(sequence) > updated).length >= 2,
    name + ': pictures keep being acknowledged after the window update ' + JSON.stringify(sent));
  assert.ok(!after.missing, name + ': picture missing after the update: ' + after.missing);
  assert.ok(after.sameWindow && after.sameEntrance, name + ': an update changes the window in place, without a new entrance');
  assert.ok(after.inWindow && after.topmost, name + ': the picture stays in the window and is what the owner sees');
  assert.equal(after.status, 'LIVE');
  assert.ok(Math.abs(after.ring[0] - (after.rect[0] + .5 * after.rect[2])) <= 2 &&
    Math.abs(after.ring[1] - (after.rect[1] + marker.y * after.rect[3])) <= 2, name + ': the marker sits on the spot it names');
  // The window leaves (panel null) while the room stays open: the next picture is covered and never acknowledged.
  await receive(page, holoOf(3, true, null));
  await computer(page, framePacket(stopped.next, picture));
  const covered = await answer(sent, stopped.next, 5000);
  assert.equal(covered?.what, 'frame-hidden', name + ': a covered picture is reported hidden, never presented');
  assert.ok(!sent.some(entry => entry.sequence === stopped.next && entry.what === 'frame-presented'));
  assert.equal(await page.evaluate(() => !!document.querySelector('#holo-deck .holo-computer')), false);
  assert.deepEqual(errors, []);
  results[name] = {firstAckMs: first.at - pictures.fed.get(2), presented: presented.length};
  await context.close();
}

// 2. The room is closed: the page's own monitor is used as before (tall view, so that it is on screen).
{
  const {page, context, sent, errors, picture} = await open({width: 834, height: 2600});
  await receive(page, holoOf(1, false, window_('FREIGABE')));
  await page.waitForTimeout(1200);
  await computer(page, packet(1, {status: 'WAITING', reason: 'Warte auf erstes echtes Bild'}));
  const pictures = feeder(page, sent, picture, 2);
  const first = await answer(sent, 2, 5000);
  await page.waitForTimeout(1200);
  const where = await page.evaluate(() => document.querySelector('img.native-computer-image')?.closest('#native-computer-panel') ? 'panel' : 'other');
  const stopped = await pictures.stop();
  const presented = [...pictures.fed.keys()].filter(sequence =>
    sent.find(entry => entry.sequence === sequence)?.what === 'frame-presented');
  assert.ok(presented.length > 0, 'closed room: the page monitor acknowledges as before ' + JSON.stringify(sent));
  assert.equal(where, 'panel');
  assert.deepEqual(errors, []);
  // The first picture's answer is reported as it came: on a loaded machine it can outlast its lease during the flight.
  results.closedRoomPanel = {firstAnswer: first?.what ?? 'none', firstAckMs: first ? first.at - pictures.fed.get(2) : null,
    presented: presented.length, fed: stopped.next - 2};
  await context.close();
}
console.log('COMMAND03_COMPUTER_DESK_PASS ' + JSON.stringify(results));
await browser.close();
server.close();
