// Holo-Deck in a real browser: the packets that the Kotlin side really produces are played against the real page.
//
//   1. ./gradlew :app:testDebugUnitTest --tests 'at.heinz.deviceai.ui.Command03HoloTopicsTest'
//      (writes app/build/holo-replay/topics.json: per subject the answer's snapshot and every light cue with its time)
//   2. COMMAND03_PLAYWRIGHT_MODULE=… node tools/command03-native-qa/holo-deck.checks.mjs
//
// Checked: every display is in the page in the same call that releases it (no wait for another snapshot), the page
// folds its queue to exactly the state Android reports at the end, a lost light cue heals with the next one, the
// room never scrolls sideways, and the motion rules of the stage hold (movement only with the stage's release, only
// transform and opacity, endless loops only in "full", no timer of its own, no markup from data).
//
// This is a browser on a build machine, not the Fold: it proves the page's logic and its own latency, not the
// device's frame rate or the real voice.
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {createServer} from 'node:http';
import {readFile, mkdir, writeFile} from 'node:fs/promises';
import {resolve, extname, sep} from 'node:path';
import {fileURLToPath} from 'node:url';

const require = createRequire(import.meta.url);
const {chromium} = require(process.env.COMMAND03_PLAYWRIGHT_MODULE || 'playwright');
const root = resolve(fileURLToPath(new URL('../../app/src/main/assets/continuum-command03/', import.meta.url)));
const replayPath = resolve(process.env.COMMAND03_HOLO_REPLAY ||
  fileURLToPath(new URL('../../app/build/holo-replay/topics.json', import.meta.url)));
const output = process.env.COMMAND03_HOLO_OUTPUT ? resolve(process.env.COMMAND03_HOLO_OUTPUT) : null;
const speed = Math.max(1, Number(process.env.COMMAND03_HOLO_SPEED || 6));
// Limits; the measured values are printed and stored. The page's own work per cue is bounded strictly. The time to
// the next drawn frame is judged by what is typical (median, 90 %): a single frame of a software-rendering build
// machine varies between identical runs (30 … 116 ms measured), so the single worst frame only has an outer bound.
const MAX_PROCESS_MS = Number(process.env.COMMAND03_HOLO_MAX_PROCESS_MS || 50);
const MAX_FRAME_MEDIAN_MS = Number(process.env.COMMAND03_HOLO_MAX_FRAME_MEDIAN_MS || 34);
const MAX_FRAME_P90_MS = Number(process.env.COMMAND03_HOLO_MAX_FRAME_P90_MS || 67);
const MAX_FRAME_MS = Number(process.env.COMMAND03_HOLO_MAX_FRAME_MS || 250);
const mime = {'.html': 'text/html', '.css': 'text/css', '.js': 'application/javascript', '.png': 'image/png',
  '.ttf': 'font/ttf', '.glb': 'model/gltf-binary', '.json': 'application/json'};
const scope = {sessionId: '12345678-1234-1234-1234-123456789abc', pageId: '11111111-1111-4111-8111-111111111111',
  viewId: '22222222-2222-4222-8222-222222222222', viewRevision: 1};
const base = {...scope, draftRevision: 1, ackEditRevision: 0, viewKind: 'CENTRAL', viewLabel: 'JARVIS', cpu: 12, ram: 84,
  telemetryAtElapsedMs: 100, chats: [], workRows: [], status: 'Bereit', busy: false, speaking: true, cloudBrain: true,
  presence: 'SPEAKING', tactical: {brain: 'LOCAL', internet: 'ALWAYS_ON', thermal: 0, battery: 84, charging: false},
  quality: 'FULL'};

let replay;
try {replay = JSON.parse(await readFile(replayPath, 'utf8'));}
catch (error) {
  console.error('HOLO_DECK_CHECKS_BLOCKED: no replay at ' + replayPath +
    ' – run the unit test Command03HoloTopicsTest first (it writes the packets).');
  process.exit(2);
}
assert.equal(replay.session, scope.sessionId, 'the replay was recorded for the scope used here');
assert.equal(replay.topics.length, 7, 'seven subjects');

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
const browser = await chromium.launch({executablePath: process.env.COMMAND03_CHROMIUM_PATH || undefined, headless: true,
  args: ['--no-sandbox', '--enable-unsafe-swiftshader']});

/** What the room shows right now, read from the page. */
const readRoom = () => {
  const deck = document.querySelector('#holo-deck'), stage = document.querySelector('.center-stage .presence');
  const slots = {};
  for (const slot of deck.querySelectorAll('.holo-slot')) slots[slot.dataset.slot] = {
    live: slot.dataset.live === 'true', title: slot.querySelector('.holo-title').textContent,
    visible: slot.getBoundingClientRect().width > 0};
  const board = deck.querySelector('.holo-board');
  return {open: document.body.classList.contains('holo-on'), mode: stage.dataset.holoMode, focus: deck.dataset.focus ?? null,
    caption: deck.querySelector('.holo-caption-text').textContent, slots,
    board: board.dataset.empty === 'true' ? null : {title: board.querySelector('.holo-board-head span').textContent,
      lines: board.querySelectorAll('.holo-board-lines li').length},
    big: stage.dataset.holoMode === 'big' ? deck.querySelector('.holo-big .holo-title').textContent : null,
    scroll: [document.documentElement.scrollWidth, window.innerWidth]};
};

async function open(viewport) {
  const context = await browser.newContext({viewport, isMobile: true, hasTouch: true, deviceScaleFactor: 1});
  const page = await context.newPage();
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {if (message.type() === 'error') errors.push('console: ' + message.text());});
  await page.goto(url, {waitUntil: 'load'});
  await page.waitForFunction(() => !!window.ContinuumHolo && !!window.ContinuumNative, null, {timeout: 10000});
  return {context, page, errors};
}

/** The expected room after the first [count] entries of the answer's queue, by the rule both sides share. */
function fold(snapshot, count) {
  const slots = {}, state = {slots, board: null, big: null};
  for (const display of snapshot.displays) slots[display.slot] = display.title;
  if (snapshot.board) state.board = snapshot.board.title;
  if (snapshot.big) state.big = snapshot.big.title;
  for (const entry of snapshot.queue.slice(0, count)) {
    if (entry.slot === 'TAFEL') state.board = entry.board.title;
    else if (entry.slot === 'GROSS') state.big = entry.title;
    else {slots[entry.slot] = entry.title; if (entry.slot === 'D1' || entry.slot === 'D2') state.big = null;}
  }
  return state;
}

const evidence = {speed, limits: {processMs: MAX_PROCESS_MS, frameMedianMs: MAX_FRAME_MEDIAN_MS, frameP90Ms: MAX_FRAME_P90_MS,
  frameMs: MAX_FRAME_MS}, subjects: [], rules: {}};
const sizes = [['fold', {width: 834, height: 1112}], ['phone', {width: 412, height: 915}]];
let worstProcess = 0, worstFrame = 0, reveals = 0;
const frames = [];

try {
  for (const [sizeName, viewport] of sizes) {
    for (const topic of replay.topics) {
      const {context, page, errors} = await open(viewport);
      await page.evaluate(state => window.ContinuumNative.receive(state), {...base, holo: topic.snapshot});
      await page.evaluate(() => document.fonts.ready);
      await page.waitForTimeout(350);
      const start = await page.evaluate(readRoom);
      assert.equal(start.open, true, `${topic.name}/${sizeName}: the room is open`);
      assert.equal(start.mode, 'talk');
      assert.equal(start.board, null, `${topic.name}/${sizeName}: nothing of the answer is shown before the voice`);
      const startFold = fold(topic.snapshot, 0);
      assert.deepEqual(Object.keys(startFold.slots), [], 'the answer starts with an empty room');

      // The whole spoken answer inside the page, on the page's own clock.
      const steps = await page.evaluate(async ({steps, speed, scope, readRoomSource}) => {
        const read = new Function('return (' + readRoomSource + ')()');
        const results = [], origin = performance.now();
        for (const step of steps) {
          const due = origin + step.atMs / speed, wait = due - performance.now();
          if (wait > 0) await new Promise(done => setTimeout(done, wait));
          const before = performance.now();
          window.ContinuumNative.holo({...scope, ...step.live});
          const after = performance.now();
          const room = read();                       // read in the same task: what is in the page after this very call
          const frame = await new Promise(done => requestAnimationFrame(() => done(performance.now())));
          results.push({atMs: step.atMs, shown: step.live.shown, focus: step.live.focus, processMs: after - before,
            frameMs: frame - before, room});
        }
        return results;
      }, {steps: topic.steps, speed, scope, readRoomSource: readRoom.toString()});

      const rows = [];
      let seen = 0;
      for (const step of steps) {
        const expected = fold(topic.snapshot, step.shown);
        for (const [slot, title] of Object.entries(expected.slots)) {
          assert.equal(step.room.slots[slot].live, true, `${topic.name}/${sizeName} @${step.atMs} ms: ${slot} is on`);
          assert.equal(step.room.slots[slot].title, title, `${topic.name}/${sizeName} @${step.atMs} ms: ${slot} shows its display`);
        }
        assert.equal(step.room.board?.title ?? null, expected.board, `${topic.name}/${sizeName} @${step.atMs} ms: board`);
        assert.equal(step.room.mode, expected.big ? 'big' : 'talk', `${topic.name}/${sizeName} @${step.atMs} ms: layout`);
        assert.equal(step.room.big, expected.big, `${topic.name}/${sizeName} @${step.atMs} ms: large screen`);
        assert.equal(step.room.focus, step.focus, `${topic.name}/${sizeName} @${step.atMs} ms: the beam's display`);
        assert.equal(step.room.scroll[0], step.room.scroll[1], `${topic.name}/${sizeName} @${step.atMs} ms: no sideways scroll`);
        if (step.shown > seen) {
          for (const reveal of topic.reveals.slice(seen, step.shown)) {
            assert.equal(reveal.atMs, step.atMs, `${topic.name}: ${reveal.slot} is released by the cue of its own moment`);
            rows.push({slot: reveal.slot, atMs: reveal.atMs, processMs: +step.processMs.toFixed(2), frameMs: +step.frameMs.toFixed(2)});
            worstProcess = Math.max(worstProcess, step.processMs); worstFrame = Math.max(worstFrame, step.frameMs); reveals++;
            frames.push(step.frameMs);
          }
          seen = step.shown;
        }
      }
      assert.equal(seen, topic.reveals.length, `${topic.name}/${sizeName}: every display appeared during the answer`);

      // Android's final snapshot must describe exactly the room the light cues built.
      const built = await page.evaluate(readRoom);
      await page.evaluate(state => window.ContinuumNative.receive(state), {...base, speaking: false, presence: 'IDLE', holo: topic.end});
      const settled = await page.evaluate(readRoom);
      for (const key of ['mode', 'slots', 'board', 'big'])
        assert.deepEqual(settled[key], built[key], `${topic.name}/${sizeName}: the final snapshot changes nothing (${key})`);
      assert.deepEqual(errors, [], `${topic.name}/${sizeName}: no page errors`);
      if (output && sizeName === 'fold') {
        await mkdir(output, {recursive: true});
        await page.waitForTimeout(900);
        await page.screenshot({path: resolve(output, `holo-${topic.name}.png`)});
      }
      evidence.subjects.push({subject: topic.name, size: sizeName, displays: rows});
      await context.close();
    }
  }

  // A lost light cue heals: only the last cue of an answer arrives and still brings every display.
  {
    const topic = replay.topics[1], {context, page, errors} = await open(sizes[0][1]);
    await page.evaluate(state => window.ContinuumNative.receive(state), {...base, holo: topic.snapshot});
    const last = topic.steps.at(-1);
    await page.evaluate(packet => window.ContinuumNative.holo(packet), {...scope, ...last.live});
    const room = await page.evaluate(readRoom), expected = fold(topic.snapshot, last.live.shown);
    for (const [slot, title] of Object.entries(expected.slots)) assert.equal(room.slots[slot].title, title, 'healed: ' + slot);
    // A cue of another revision or another conversation is not applied.
    const fresh = await open(sizes[0][1]);
    await fresh.page.evaluate(state => window.ContinuumNative.receive(state), {...base, holo: topic.snapshot});
    await fresh.page.evaluate(packet => window.ContinuumNative.holo(packet), {...scope, ...last.live, revision: last.live.revision + 1});
    await fresh.page.evaluate(packet => window.ContinuumNative.holo(packet),
      {...scope, sessionId: '99999999-9999-4999-8999-999999999999', ...last.live});
    const untouched = await fresh.page.evaluate(readRoom);
    assert.equal(Object.values(untouched.slots).some(slot => slot.title === Object.values(expected.slots)[0]), false,
      'a cue of another revision or conversation shows nothing');
    assert.deepEqual([...errors, ...fresh.errors], []);
    evidence.rules.lostCueHeals = true; evidence.rules.foreignCueIgnored = true;
    await context.close(); await fresh.context.close();
  }

  // Motion rules, read from the style sheet the browser really parsed, and from the running page.
  {
    const {context, page, errors} = await open(sizes[0][1]);
    await page.evaluate(state => window.ContinuumNative.receive(state), {...base, holo: replay.topics[5].end});
    // One-shot entrances end by themselves. Wait for exactly those (bounded), not for a guessed time: what still
    // runs afterwards is an endless loop.
    const settled = await page.evaluate(async () => {
      const oneShots = () => document.getAnimations().filter(animation => animation.effect?.target?.closest?.('#holo-deck') &&
        animation.playState !== 'finished' && Number.isFinite(animation.effect.getComputedTiming().endTime));
      const started = performance.now();
      while (oneShots().length && performance.now() - started < 10000)
        await Promise.race([Promise.all(oneShots().map(animation => animation.finished.catch(() => null))),
          new Promise(done => setTimeout(done, 500))]);
      return {left: oneShots().length, waitedMs: Math.round(performance.now() - started)};
    });
    assert.equal(settled.left, 0, 'the one-shot entrances of the displays end by themselves');
    const report = await page.evaluate(other => {
      const sheet = [...document.styleSheets].find(entry => (entry.href || '').endsWith('holo-deck.css'));
      const problems = [], keyframes = [];
      let moving = 0, endless = 0;
      const walk = rules => {
        for (const rule of rules) {
          if (rule instanceof CSSKeyframesRule) {
            for (const frame of rule.cssRules) for (const name of frame.style) {
              keyframes.push(name);
              if (name !== 'transform' && name !== 'opacity') problems.push(`keyframes ${rule.name} move ${name}`);
            }
          } else if (rule instanceof CSSStyleRule) {
            const style = rule.style, animation = style.getPropertyValue('animation-name'),
              transition = style.getPropertyValue('transition-property') || style.getPropertyValue('transition');
            for (const name of ['filter', 'backdrop-filter', '-webkit-backdrop-filter'])
              if (style.getPropertyValue(name)) problems.push(`${rule.selectorText} uses ${name}`);
            const animates = animation && animation !== 'none', transitions = transition && !/^none/.test(transition);
            if (animates || transitions) {
              moving++;
              const selectors = rule.selectorText.split(',').map(part => part.trim());
              if (!selectors.every(part => /^body\[data-native-effects="(full|balanced)"\]/.test(part)))
                problems.push(`moves without the stage's release: ${rule.selectorText}`);
              if (animates && style.getPropertyValue('animation-iteration-count') === 'infinite') {
                endless++;
                if (!selectors.every(part => part.startsWith('body[data-native-effects="full"]')))
                  problems.push(`endless outside "full": ${rule.selectorText}`);
              }
              if (transitions) for (const name of style.getPropertyValue('transition-property').split(',').map(part => part.trim()))
                if (name && name !== 'transform' && name !== 'opacity') problems.push(`transition of ${name}: ${rule.selectorText}`);
            }
          } else if (rule.cssRules) walk(rule.cssRules);
        }
      };
      walk(sheet.cssRules);
      // With the stage's release withdrawn nothing in the room moves – neither the loops that ran before nor the
      // entrance of displays that arrive while the device is computing.
      const names = () => document.getAnimations().filter(animation => animation.effect?.target?.closest?.('#holo-deck') &&
        animation.playState === 'running').map(animation => (animation.animationName || 'transition ' + animation.transitionProperty) +
        ' on ' + String(animation.effect.target.getAttribute('class') || animation.effect.target.tagName));
      const before = document.body.dataset.nativeEffects, released = names().length;
      document.body.dataset.nativeEffects = 'rest';
      const resting = names();
      window.ContinuumHolo.apply(other, null);
      const arriving = names();
      const shown = [...document.querySelectorAll('#holo-deck .holo-slot[data-live="true"]')].map(slot => slot.dataset.slot);
      document.body.dataset.nativeEffects = before;
      return {problems, moving, endless, keyframeProperties: [...new Set(keyframes)].sort(), released, resting, arriving, shown,
        effects: before};
    }, {...replay.topics[0].end, revision: replay.topics[0].end.revision + 100});
    assert.deepEqual(report.problems, [], 'motion rules of the stage');
    assert.ok(report.released > 0, 'with the release the room does move (the check sees animations at all)');
    assert.deepEqual(report.resting, [], 'nothing in the room moves once the stage withdraws its release');
    assert.deepEqual(report.arriving, [], 'displays that arrive while the stage rests appear without movement');
    assert.deepEqual(report.shown, ['D1', 'D2', 'D3', 'D4'], 'and they are fully there');
    assert.ok(report.moving > 10 && report.endless >= 4, 'the style sheet was really read');
    const script = await readFile(resolve(root, 'holo-deck.js'), 'utf8');
    for (const [name, pattern] of [['setInterval', /\bsetInterval\s*\(/], ['innerHTML', /\.innerHTML\b/], ['outerHTML', /\.outerHTML\b/],
      ['insertAdjacentHTML', /insertAdjacentHTML/], ['document.write', /document\.write/], ['eval', /\beval\s*\(/],
      ['new canvas', /createElement\(\s*['"]canvas/], ['fetch', /\bfetch\s*\(/], ['XMLHttpRequest', /XMLHttpRequest/]])
      assert.equal(pattern.test(script), false, `holo-deck.js must not use ${name}`);
    assert.deepEqual(errors, []);
    evidence.rules.motion = {...report, oneShotsEndedAfterMs: settled.waitedMs};
    await context.close();
  }
} finally {
  await browser.close();
  server.close();
}

const ordered = [...frames].sort((a, b) => a - b);
const medianFrame = ordered.length ? ordered[Math.floor((ordered.length - 1) / 2)] : 0;
const p90Frame = ordered.length ? ordered[Math.min(ordered.length - 1, Math.ceil(ordered.length * 0.9) - 1)] : 0;
evidence.worst = {processMs: +worstProcess.toFixed(2), frameMs: +worstFrame.toFixed(2), reveals};
evidence.frames = {medianMs: +medianFrame.toFixed(2), p90Ms: +p90Frame.toFixed(2), worstMs: +worstFrame.toFixed(2)};
// The evidence is written before the limits are judged, so a failed run still leaves its numbers.
if (output) {await mkdir(output, {recursive: true}); await writeFile(resolve(output, 'holo-deck-evidence.json'), JSON.stringify(evidence, null, 1));}
assert.equal(reveals, replay.topics.reduce((sum, topic) => sum + topic.reveals.length, 0) * sizes.length, 'every display of every subject was measured');
assert.ok(worstProcess <= MAX_PROCESS_MS, `a display was in the page ${worstProcess.toFixed(1)} ms after its cue (limit ${MAX_PROCESS_MS})`);
assert.ok(medianFrame <= MAX_FRAME_MEDIAN_MS, `typical time from cue to drawn frame ${medianFrame.toFixed(1)} ms (limit ${MAX_FRAME_MEDIAN_MS})`);
assert.ok(p90Frame <= MAX_FRAME_P90_MS, `nine of ten displays reached a frame within ${p90Frame.toFixed(1)} ms (limit ${MAX_FRAME_P90_MS})`);
assert.ok(worstFrame <= MAX_FRAME_MS, `a display reached a frame ${worstFrame.toFixed(1)} ms after its cue (limit ${MAX_FRAME_MS})`);
console.log(`HOLO_DECK_CHECKS_PASS subjects=${replay.topics.length} sizes=${sizes.length} reveals=${reveals} ` +
  `worstProcessMs=${worstProcess.toFixed(2)} frameMedianMs=${medianFrame.toFixed(2)} frameP90Ms=${p90Frame.toFixed(2)} ` +
  `worstFrameMs=${worstFrame.toFixed(2)} ` +
  '(browser on a build machine: page logic and page latency, NOT device frame rate or the real voice)');
