/*
 * Holo-Werkstatt: a hologram that the answer itself describes, drawn in 3D as real bodies.
 *
 * An answer may bring a scene – a list of bodies, each with a name, a colour, a material and a label – and steps
 * that are released while the voice speaks: show these parts, look from there, take it apart, cut it open, an
 * effect, a change. Bodies are solid: they are lit, they hide what is behind them and they stand on the ground. What
 * is not being talked about turns into a glass ghost, so that the part in question shows through its housing.
 *
 * Kinds of body: box, sphere, cylinder, cone, ring, wedge, pipe and arrow along a path, a body turned on a lathe
 * (`lathe`, from a profile), a body pushed out of an outline (`extrude`, with rounded edges and a taper), gear, spring,
 * flat shapes, dimension lines, and on a globe a place (`pin`) and a way between two places (`arc`). A part may be
 * made of several bodies (`more`). A sphere may wear a surface (`skin`): the Earth from a picture that lies beside
 * this file, the Moon, the planets and the Sun computed. A body may be cut open (`cut`): a wedge out of a turned
 * body or a straight cut, with the cut faces closed.
 *
 *   ContinuumHoloScene.mount(host, {pick})   host: the element the hologram fills; pick(id, label): a part was tapped
 *   ContinuumHoloScene.show(scene, acts)     the scene and the steps reached so far (the full state, every time)
 *   ContinuumHoloScene.voice(active)         the voice is speaking (keeps the parts' own movement alive)
 *   ContinuumHoloScene.clear()               nothing to show
 *
 * Heat rules of the stage, kept here as well: one canvas, drawn only while something really changes; no timer of
 * its own; movement only with the stage's release (body[data-native-effects] "full" or "balanced"); the parts' own
 * movement ends a few seconds after the last step; with "light"/"rest" every state is drawn once, finished.
 * Text is only ever set as text. The only thing loaded is the Earth's surface, from the app's own files.
 */
(() => {
  'use strict';
  if (window.ContinuumHoloScene) return;
  const BASE = (document.currentScript && document.currentScript.src || '').replace(/[^/]*$/, '');

  const TONES = {cyan: [0.30, 0.92, 1.0], blue: [0.32, 0.56, 1.0], violet: [0.68, 0.50, 1.0], magenta: [1.0, 0.42, 0.86],
    green: [0.36, 1.0, 0.62], amber: [1.0, 0.72, 0.28], red: [1.0, 0.36, 0.32], white: [0.86, 0.94, 1.0]};
  const SHAPES = new Set(['box', 'sphere', 'cylinder', 'cone', 'torus', 'tube', 'arrow', 'line', 'wedge', 'rect', 'disc',
    'triangle', 'measure', 'lathe', 'extrude', 'gear', 'spring', 'pin', 'arc']);
  /** A material: how glossy, how metallic, how much it shines by itself. Glass is drawn see-through. */
  const MATS = {matte: [0.30, 0, 0], plastic: [0.58, 0, 0], metal: [0.80, 1, 0], paint: [0.95, 0.28, 0], rubber: [0.10, 0, 0],
    glow: [0.30, 0, 1], glass: [0.97, 0, 0]};
  const SKINS = {earth: 1, moon: 2, mars: 3, jupiter: 4, saturn: 5, venus: 6, mercury: 7, uranus: 8, neptune: 9, sun: 10,
    rock: 11, lava: 12, ice: 13, water: 14, rings: 15};
  const SPACE = new Set(['earth', 'moon', 'mars', 'jupiter', 'saturn', 'venus', 'mercury', 'uranus', 'neptune', 'sun', 'rings']);
  const TURNED = new Set(['sphere', 'cylinder', 'cone', 'torus', 'lathe']);
  const VIEWS = {iso: [0.62, 0.38], front: [0, 0.12], back: [Math.PI, 0.12], left: [-Math.PI / 2, 0.12],
    right: [Math.PI / 2, 0.12], top: [0, 1.42]};
  const MAX_PARTS = 96, MAX_PATH = 16, MAX_PROFILE = 48, MAX_OUTLINE = 160, MAX_MORE = 10, MAX_LABELS = 5;
  const MOTION_SECONDS = 14, FOV = 0.56, STRIDE = 48;
  const TAU = Math.PI * 2;

  // ---- small vector and matrix helpers (column-major 4×4, as WebGL wants them) ---------------------------------
  const finite = (value, fallback = 0) => (typeof value === 'number' && Number.isFinite(value) ? value : fallback);
  const clamp = (value, low, high) => Math.min(high, Math.max(low, value));
  const add = (a, b) => [a[0] + b[0], a[1] + b[1], a[2] + b[2]];
  const sub = (a, b) => [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
  const mul = (a, s) => [a[0] * s, a[1] * s, a[2] * s];
  const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
  const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
  const len = a => Math.hypot(a[0], a[1], a[2]);
  const unit = a => {const l = len(a); return l > 1e-9 ? mul(a, 1 / l) : [0, 1, 0];};
  const mix = (a, b, t) => a + (b - a) * t;
  const mat = {
    identity: () => [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1],
    multiply(a, b) {
      const out = new Array(16);
      for (let c = 0; c < 4; c++) for (let r = 0; r < 4; r++)
        out[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1] + a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3];
      return out;
    },
    perspective(fov, aspect, near, far) {
      const f = 1 / Math.tan(fov / 2), n = 1 / (near - far);
      return [f / aspect, 0, 0, 0, 0, f, 0, 0, 0, 0, (far + near) * n, -1, 0, 0, 2 * far * near * n, 0];
    },
    lookAt(eye, target) {
      const z = unit(sub(eye, target));
      let x = cross([0, 1, 0], z);
      x = len(x) < 1e-6 ? [1, 0, 0] : unit(x);
      const y = cross(z, x);
      return [x[0], y[0], z[0], 0, x[1], y[1], z[1], 0, x[2], y[2], z[2], 0, -dot(x, eye), -dot(y, eye), -dot(z, eye), 1];
    },
    /** Scale along the body's own axes, rotation about x, then y, then z (radians), then the move to `at`. */
    place(at, turn, size) {
      const [kx, ky, kz] = typeof size === 'number' ? [size, size, size] : size;
      const [cx, sx] = [Math.cos(turn[0]), Math.sin(turn[0])], [cy, sy] = [Math.cos(turn[1]), Math.sin(turn[1])],
        [cz, sz] = [Math.cos(turn[2]), Math.sin(turn[2])];
      return [cz * cy * kx, sz * cy * kx, -sy * kx, 0,
        (cz * sy * sx - sz * cx) * ky, (sz * sy * sx + cz * cx) * ky, cy * sx * ky, 0,
        (cz * sy * cx + sz * sx) * kz, (sz * sy * cx - cz * sx) * kz, cy * cx * kz, 0,
        at[0], at[1], at[2], 1];
    },
    point(m, p) {
      return [m[0] * p[0] + m[4] * p[1] + m[8] * p[2] + m[12], m[1] * p[0] + m[5] * p[1] + m[9] * p[2] + m[13],
        m[2] * p[0] + m[6] * p[1] + m[10] * p[2] + m[14], m[3] * p[0] + m[7] * p[1] + m[11] * p[2] + m[15]];
    },
    /** A direction turned by the matrix (no move). */
    turn: (m, v) => [m[0] * v[0] + m[4] * v[1] + m[8] * v[2], m[1] * v[0] + m[5] * v[1] + m[9] * v[2], m[2] * v[0] + m[6] * v[1] + m[10] * v[2]],
    /** The same direction turned back (for a matrix that only turns). */
    back: (m, v) => [m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[4] * v[0] + m[5] * v[1] + m[6] * v[2], m[8] * v[0] + m[9] * v[1] + m[10] * v[2]],
  };
  /** A fixed scatter instead of chance, so the same step always looks the same. */
  const scatter = (index, salt) => {
    const value = Math.sin(index * 127.1 + salt * 311.7) * 43758.5453;
    return value - Math.floor(value);
  };
  const linear = rgb => rgb.map(value => Math.pow(clamp(value, 0, 1), 2.2));

  // ---- reading what arrived: only known shapes, only finite numbers, only text -----------------------------------
  const point = value => (Array.isArray(value) && value.length >= 3
    ? [finite(value[0]), finite(value[1]), finite(value[2])] : [0, 0, 0]);
  const text = (value, max) => (typeof value === 'string' ? value.slice(0, max) : '');
  const axisOf = value => (value === 'x' || value === 'z' ? value : 'y');
  const rgbOf = value => (Array.isArray(value) && value.length >= 3 ? [0, 1, 2].map(k => clamp(finite(value[k], 0.5), 0, 1)) : null);
  const pairs = (value, max) => (Array.isArray(value) ? value : []).slice(0, max)
    .filter(entry => Array.isArray(entry) && entry.length >= 2).map(entry => [finite(entry[0]), finite(entry[1])]);
  function cutOf(value) {
    if (typeof value === 'number') return Number.isFinite(value) && value > 0 ? {mode: 'wedge', half: clamp(value, 5, 300) * Math.PI / 360, solid: true} : null;
    if (!value || typeof value !== 'object') return null;
    if (value.axis === 'x' || value.axis === 'y' || value.axis === 'z')
      return {mode: 'plane', axis: value.axis, share: clamp(finite(value.at), -0.95, 0.95), solid: value.solid === true};
    return finite(value.angle) > 0 ? {mode: 'wedge', half: clamp(value.angle, 5, 300) * Math.PI / 360, solid: value.solid !== false} : null;
  }
  /** One body: a part's own, or one of the further bodies it is made of. */
  function bodyDef(value) {
    if (!value || typeof value !== 'object' || !SHAPES.has(value.shape)) return null;
    return {shape: value.shape, at: point(value.at),
      size: (Array.isArray(value.size) ? value.size : []).slice(0, 3).map(entry => Math.abs(finite(entry))),
      path: (Array.isArray(value.path) ? value.path : []).slice(0, MAX_PATH).map(point), radius: Math.abs(finite(value.radius)),
      axis: axisOf(value.axis), turn: point(value.turn).map(angle => angle * Math.PI / 180),
      rgb: rgbOf(value.rgb), mat: MATS[value.mat] || value.mat === 'holo' ? value.mat : null,
      profile: pairs(value.profile, MAX_PROFILE).map(([r, h]) => [Math.abs(r), h]), outline: pairs(value.outline, MAX_OUTLINE),
      depth: Math.abs(finite(value.depth)), round: Math.abs(finite(value.round)), taper: clamp(finite(value.taper, 1), 0.2, 1.6),
      belt: clamp(finite(value.belt, 0.5), 0, 1), smooth: clamp(Math.round(finite(value.smooth)), 0, 3),
      plan: Math.abs(finite(value.plan)), crown: Math.abs(finite(value.crown)),
      teeth: clamp(Math.round(finite(value.teeth, 14)), 4, 64), coils: clamp(finite(value.coils, 6), 1, 30)};
  }
  function partOf(value) {
    const body = bodyDef(value);
    const id = body ? text(value.id, 24) : '';
    if (!id) return null;
    const motion = (entry, extra) => (entry && typeof entry === 'object'
      ? {axis: axisOf(entry.axis), rate: clamp(finite(entry.rate, 1), -4, 4), ...extra(entry)} : null);
    const around = value.orbit && typeof value.orbit === 'object' ? text(value.orbit.around, 24) : '';
    return {...body, id, tone: TONES[value.tone] ? value.tone : 'cyan', label: text(value.label, 40),
      look: value.look === 'ghost' || value.look === 'wire' ? value.look : 'solid',
      spin: motion(value.spin, () => ({})),
      swing: motion(value.swing, entry => ({span: Math.abs(finite(entry.span))})),
      pulse: value.pulse === true, flow: clamp(finite(value.flow), -4, 4),
      skin: SKINS[value.skin] ? value.skin : null, cut: cutOf(value.cut),
      on: text(value.on, 24), lat: clamp(finite(value.lat), -90, 90), lon: clamp(finite(value.lon), -180, 180),
      to: Array.isArray(value.to) && value.to.length >= 2 ? [clamp(finite(value.to[0]), -90, 90), clamp(finite(value.to[1]), -180, 180)] : null,
      orbit: around ? {around, rate: clamp(finite(value.orbit.rate, 0.1), -2, 2), tilt: clamp(finite(value.orbit.tilt), -90, 90) * Math.PI / 180} : null,
      more: (Array.isArray(value.more) ? value.more : []).slice(0, MAX_MORE).map(bodyDef).filter(Boolean)};
  }
  function sceneOf(value) {
    if (!value || typeof value !== 'object' || value.kind !== 'scene' || !Array.isArray(value.parts)) return null;
    const seen = new Set(), parts = [];
    for (const entry of value.parts) {
      const part = partOf(entry);
      if (!part || seen.has(part.id) || parts.length >= MAX_PARTS) continue;
      seen.add(part.id); parts.push(part);
    }
    return parts.length ? {title: text(value.title, 80), parts} : null;
  }
  function actOf(value) {
    if (!value || typeof value !== 'object') return null;
    const names = Array.isArray(value.parts) ? value.parts.filter(name => typeof name === 'string').slice(0, 12) : [];
    switch (value.op) {
      case 'show': return {op: 'show', parts: names, label: text(value.label, 60)};
      case 'view': return {op: 'view', to: VIEWS[value.to] || value.to === 'near' ? value.to : 'iso', part: text(value.part, 24)};
      case 'explode': return {op: 'explode', on: value.on !== false};
      case 'fx': return {op: 'fx', kind: text(value.kind, 12), part: text(value.part, 24)};
      case 'change': return {op: 'change', part: text(value.part, 24), tone: TONES[value.tone] ? value.tone : null,
        rgb: rgbOf(value.rgb),
        scale: Array.isArray(value.scale) ? point(value.scale).map(factor => clamp(factor || 1, 0.05, 8))
          : value.scale == null ? null : new Array(3).fill(clamp(finite(value.scale, 1), 0.05, 8)),
        grounded: value.grounded === true,
        move: Array.isArray(value.move) ? point(value.move) : null,
        fade: value.fade == null ? null : clamp(finite(value.fade, 1), 0, 1),
        // undefined: the cut stays as it is; null: closed again
        cut: value.cut === undefined ? undefined : cutOf(value.cut)};
      default: return null;
    }
  }

  // ---- bodies: triangles with normals, colour and material for the light; edges for the drawing ---------------------
  /**
   * Collects one body around its own middle. Every triangle faces outwards: by its normals where it has them, else
   * away from the middle – the cut faces of an opened body rely on that.
   */
  function builder() {
    const verts = [], edges = [];
    let colour = [0.8, 0.8, 0.8], material = MATS.matte;
    const put = (p, n) => {verts.push(p[0], p[1], p[2], n[0], n[1], n[2], colour[0], colour[1], colour[2], material[0], material[1], material[2]);};
    const api = {
      paint(rgb, look) {colour = rgb; material = look;},
      tri(a, b, c, na, nb, nc) {
        let g = cross(sub(b, a), sub(c, a));
        if (len(g) < 1e-12) return;
        const ref = na ? add(add(na, nb || na), nc || na) : mul(add(add(a, b), c), 1 / 3);
        if (dot(g, ref) < 0) {[b, c] = [c, b]; [nb, nc] = [nc, nb]; g = mul(g, -1);}
        const flat = na ? null : unit(g);
        put(a, na || flat); put(b, nb || na || flat); put(c, nc || na || flat);
      },
      quad(a, b, c, d, n) {api.tri(a, b, c, n, n, n); api.tri(a, c, d, n, n, n);},
      edge(a, b) {edges.push(a[0], a[1], a[2], b[0], b[1], b[2]);},
      loop(points) {for (let i = 0; i < points.length; i++) api.edge(points[i], points[(i + 1) % points.length]);},
      done: () => ({verts, edges}),
    };
    return api;
  }
  const axisIndex = axis => (axis === 'x' ? 0 : axis === 'z' ? 2 : 1);
  const axisVector = axis => (axis === 'x' ? [1, 0, 0] : axis === 'z' ? [0, 0, 1] : [0, 1, 0]);
  /** A point at distance `r` from the axis `k` (0 = x, 1 = y, 2 = z), at `h` along it, turned by `angle` around it. */
  const around = (k, r, h, angle) => {
    const a = Math.cos(angle) * r, b = Math.sin(angle) * r;
    return k === 0 ? [h, a, b] : k === 2 ? [a, b, h] : [b, h, a];
  };
  const ring = (radius, along, k, count, radiusB = radius) => Array.from({length: count}, (_, index) => {
    const angle = index / count * TAU, a = Math.cos(angle) * radius, b = Math.sin(angle) * radiusB;
    return k === 0 ? [along, a, b] : k === 2 ? [a, b, along] : [b, along, a];
  });

  function box(shape, w, h, d) {
    const x = w / 2, y = h / 2, z = d / 2;
    const c = [[-x, -y, -z], [x, -y, -z], [x, y, -z], [-x, y, -z], [-x, -y, z], [x, -y, z], [x, y, z], [-x, y, z]];
    shape.quad(c[4], c[5], c[6], c[7], [0, 0, 1]); shape.quad(c[1], c[0], c[3], c[2], [0, 0, -1]);
    shape.quad(c[5], c[1], c[2], c[6], [1, 0, 0]); shape.quad(c[0], c[4], c[7], c[3], [-1, 0, 0]);
    shape.quad(c[7], c[6], c[2], c[3], [0, 1, 0]); shape.quad(c[0], c[1], c[5], c[4], [0, -1, 0]);
    for (const [a, b] of [[0, 1], [1, 2], [2, 3], [3, 0], [4, 5], [5, 6], [6, 7], [7, 4], [0, 4], [1, 5], [2, 6], [3, 7]])
      shape.edge(c[a], c[b]);
  }
  function sphere(shape, rx, ry, rz, rows = 22, columns = 36) {
    const at = (row, column) => {
      const polar = row / rows * Math.PI, turn = column / columns * TAU;
      const n = [Math.sin(polar) * Math.sin(turn), Math.cos(polar), Math.sin(polar) * Math.cos(turn)];
      return {p: [n[0] * rx, n[1] * ry, n[2] * rz], n: unit([n[0] / rx, n[1] / ry, n[2] / rz])};
    };
    for (let row = 0; row < rows; row++) for (let column = 0; column < columns; column++) {
      const a = at(row, column), b = at(row + 1, column), c = at(row + 1, column + 1), d = at(row, column + 1);
      if (row > 0) shape.tri(a.p, b.p, d.p, a.n, b.n, d.n);
      if (row < rows - 1) shape.tri(d.p, b.p, c.p, d.n, b.n, c.n);
    }
    for (const k of [0, 1, 2]) {
      const [a, b] = k === 0 ? [ry, rz] : k === 1 ? [rz, rx] : [rx, ry];
      shape.loop(ring(a, 0, k, 40, b));
    }
  }
  /**
   * A body turned on a lathe: `profile` is a row of (distance from the axis, place along it). Where the profile bends
   * sharply the body gets an edge, otherwise it is smooth. Open ends are closed with a lid.
   */
  function lathe(shape, profile, axis, sides = 40) {
    const k = axisIndex(axis);
    let pts = profile.filter((p, i) => i === 0 || Math.hypot(p[0] - profile[i - 1][0], p[1] - profile[i - 1][1]) > 1e-7);
    if (pts.length < 2) return;
    const closed = pts.length > 3 && Math.hypot(pts[0][0] - pts[pts.length - 1][0], pts[0][1] - pts[pts.length - 1][1]) < 1e-6;
    if (closed ? area2(pts) < 0 : pts[pts.length - 1][1] < pts[0][1]) pts = pts.slice().reverse();
    const last = pts.length - 1;
    const flat = pts.slice(0, last).map((p, i) => {
      const dr = pts[i + 1][0] - p[0], dh = pts[i + 1][1] - p[1], l = Math.hypot(dr, dh) || 1;
      return [dh / l, -dr / l];
    });
    const crease = i => i > 0 && i < last && flat[i - 1][0] * flat[i][0] + flat[i - 1][1] * flat[i][1] < 0.80;
    const normalAt = (i, segment) => {
      const other = i === segment ? segment - 1 : segment + 1;
      if (other < 0 || other >= last || crease(i)) return flat[segment];
      const s = [flat[segment][0] + flat[other][0], flat[segment][1] + flat[other][1]], l = Math.hypot(s[0], s[1]) || 1;
      return [s[0] / l, s[1] / l];
    };
    for (let i = 0; i < last; i++) {
      const na = normalAt(i, i), nb = normalAt(i + 1, i);
      for (let j = 0; j < sides; j++) {
        const t0 = j / sides * TAU, t1 = (j + 1) / sides * TAU;
        const a = around(k, pts[i][0], pts[i][1], t0), b = around(k, pts[i][0], pts[i][1], t1);
        const c = around(k, pts[i + 1][0], pts[i + 1][1], t1), d = around(k, pts[i + 1][0], pts[i + 1][1], t0);
        const n0 = around(k, na[0], na[1], t0), n1 = around(k, na[0], na[1], t1), n2 = around(k, nb[0], nb[1], t1), n3 = around(k, nb[0], nb[1], t0);
        shape.tri(a, b, c, n0, n1, n2); shape.tri(a, c, d, n0, n2, n3);
      }
    }
    for (const [end, way] of [[0, -1], [last, 1]]) {
      if (closed || pts[end][0] <= 1e-7) continue;
      const centre = around(k, 0, pts[end][1], 0), normal = around(k, 0, way, 0);
      for (let j = 0; j < sides; j++)
        shape.tri(centre, around(k, pts[end][0], pts[end][1], j / sides * TAU), around(k, pts[end][0], pts[end][1], (j + 1) / sides * TAU), normal, normal, normal);
    }
    for (let i = 0; i <= last; i++) if ((i === 0 || i === last || crease(i)) && pts[i][0] > 1e-7) shape.loop(ring(pts[i][0], pts[i][1], k, 40));
    for (let j = 0; j < 4; j++) for (let i = 0; i < last; i++)
      shape.edge(around(k, pts[i][0], pts[i][1], j / 4 * TAU), around(k, pts[i + 1][0], pts[i + 1][1], j / 4 * TAU));
  }
  function torus(shape, major, minor, axis) {
    const k = axisIndex(axis), turns = 40, across = 14;
    const at = (i, j) => {
      const u = i / turns * TAU, v = j / across * TAU;
      return {p: around(k, major + minor * Math.cos(v), minor * Math.sin(v), u), n: around(k, Math.cos(v), Math.sin(v), u)};
    };
    for (let i = 0; i < turns; i++) for (let j = 0; j < across; j++) {
      const a = at(i, j), b = at(i + 1, j), c = at(i + 1, j + 1), d = at(i, j + 1);
      shape.tri(a.p, b.p, c.p, a.n, b.n, c.n); shape.tri(a.p, c.p, d.p, a.n, c.n, d.n);
    }
    shape.loop(ring(major + minor, 0, k, 48)); shape.loop(ring(Math.max(major - minor, 1e-4), 0, k, 48));
    shape.loop(ring(major, minor, k, 48)); shape.loop(ring(major, -minor, k, 48));
  }
  /** A bent path made smooth: the same points with a soft curve between them. */
  function curved(points) {
    if (points.length < 3) return points;
    const out = [], at = i => points[clamp(i, 0, points.length - 1)];
    for (let i = 0; i < points.length - 1; i++) {
      const p0 = at(i - 1), p1 = at(i), p2 = at(i + 1), p3 = at(i + 2);
      for (let s = 0; s < 5; s++) {
        const t = s / 5, t2 = t * t, t3 = t2 * t;
        out.push([0, 1, 2].map(k => 0.5 * (2 * p1[k] + (p2[k] - p0[k]) * t + (2 * p0[k] - 5 * p1[k] + 4 * p2[k] - p3[k]) * t2 + (3 * p1[k] - p0[k] - 3 * p2[k] + p3[k]) * t3)));
      }
    }
    out.push(points[points.length - 1]);
    return out;
  }
  /** A pipe along `points` (already around the body's middle); with `head` an arrow head at its end. */
  function pipe(shape, points, radius, head, sides = 12) {
    const count = points.length;
    if (count < 2) return;
    const total = points.slice(1).reduce((sum, p, i) => sum + len(sub(p, points[i])), 0);
    const tip = points[count - 1], headLength = head ? Math.min(total * 0.6, radius * 6) : 0;
    const centres = points.slice();
    if (head) centres[count - 1] = sub(tip, mul(unit(sub(tip, points[count - 2])), headLength));
    const tangent = i => unit(sub(centres[Math.min(i + 1, count - 1)], centres[Math.max(i - 1, 0)]));
    let u = null;
    const rings = centres.map((centre, i) => {
      const t = tangent(i);
      if (u) u = sub(u, mul(t, dot(u, t)));
      if (!u || len(u) < 1e-6) u = cross(t, Math.abs(t[1]) > 0.9 ? [1, 0, 0] : [0, 1, 0]);
      u = unit(u);
      const v = cross(t, u);
      return Array.from({length: sides}, (_, j) => {
        const angle = j / sides * TAU, n = add(mul(u, Math.cos(angle)), mul(v, Math.sin(angle)));
        return {p: add(centre, mul(n, radius)), n};
      });
    });
    for (let i = 0; i < count - 1; i++) for (let j = 0; j < sides; j++) {
      const a = rings[i][j], b = rings[i][(j + 1) % sides], c = rings[i + 1][(j + 1) % sides], d = rings[i + 1][j];
      shape.tri(a.p, b.p, c.p, a.n, b.n, c.n); shape.tri(a.p, c.p, d.p, a.n, c.n, d.n);
    }
    const lid = (i, way) => {
      const normal = mul(tangent(i), way);
      for (let j = 0; j < sides; j++) shape.tri(centres[i], rings[i][j].p, rings[i][(j + 1) % sides].p, normal, normal, normal);
    };
    lid(0, -1);
    if (!head) lid(count - 1, 1);
    else {
      const t = tangent(count - 1), wide = rings[count - 1].map(entry => ({p: add(centres[count - 1], mul(entry.n, radius * 2.6)), n: unit(add(entry.n, mul(t, 0.45)))}));
      for (let j = 0; j < sides; j++) {
        const a = wide[j], b = wide[(j + 1) % sides];
        shape.tri(a.p, b.p, tip, a.n, b.n, unit(add(a.n, b.n)));
        shape.tri(centres[count - 1], a.p, b.p, mul(t, -1), mul(t, -1), mul(t, -1));
      }
      shape.loop(wide.map(entry => entry.p));
      for (let j = 0; j < sides; j += Math.ceil(sides / 4)) shape.edge(wide[j].p, tip);
    }
    shape.loop(rings[0].map(entry => entry.p)); shape.loop(rings[count - 1].map(entry => entry.p));
    for (let j = 0; j < sides; j += Math.ceil(sides / 3)) for (let i = 0; i < count - 1; i++) shape.edge(rings[i][j].p, rings[i + 1][j].p);
  }
  function wedge(shape, w, h, d) {
    const x = w / 2, y = h / 2, z = d / 2;
    const f = [[-x, -y, z], [x, -y, z], [0, y, z]], b = [[-x, -y, -z], [x, -y, -z], [0, y, -z]];
    // The middle of a wedge is not where its box's middle is: every face is given its direction.
    const up = [0, 1, 0], side = unit([h, w / 2, 0]);
    shape.tri(f[0], f[1], f[2], [0, 0, 1], [0, 0, 1], [0, 0, 1]); shape.tri(b[1], b[0], b[2], [0, 0, -1], [0, 0, -1], [0, 0, -1]);
    shape.quad(b[0], b[1], f[1], f[0], mul(up, -1)); shape.quad(f[1], b[1], b[2], f[2], side); shape.quad(b[0], f[0], f[2], b[2], [-side[0], side[1], 0]);
    shape.loop(f); shape.loop(b);
    for (let i = 0; i < 3; i++) shape.edge(f[i], b[i]);
  }

  // ---- an outline pushed into depth --------------------------------------------------------------------------------
  const area2 = pts => pts.reduce((sum, p, i) => {const q = pts[(i + 1) % pts.length]; return sum + p[0] * q[1] - q[0] * p[1];}, 0);
  const chaikin = pts => pts.flatMap((p, i) => {
    const q = pts[(i + 1) % pts.length];
    return [[p[0] * 0.75 + q[0] * 0.25, p[1] * 0.75 + q[1] * 0.25], [p[0] * 0.25 + q[0] * 0.75, p[1] * 0.25 + q[1] * 0.75]];
  });
  /** Triangles of a polygon that runs counter-clockwise (ears cut off one by one). */
  function earclip(pts) {
    const order = pts.map((_, i) => i), out = [];
    const turn = (a, b, c) => (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
    let guard = pts.length * pts.length;
    while (order.length > 3 && guard-- > 0) {
      let cut = false;
      for (let i = 0; i < order.length; i++) {
        const ia = order[(i + order.length - 1) % order.length], ib = order[i], ic = order[(i + 1) % order.length];
        const a = pts[ia], b = pts[ib], c = pts[ic];
        if (turn(a, b, c) <= 1e-12) continue;
        let inside = false;
        for (const other of order) {
          if (other === ia || other === ib || other === ic) continue;
          const p = pts[other];
          if (turn(a, b, p) >= 0 && turn(b, c, p) >= 0 && turn(c, a, p) >= 0) {inside = true; break;}
        }
        if (inside) continue;
        out.push([ia, ib, ic]); order.splice(i, 1); cut = true; break;
      }
      if (!cut) order.splice(0, 1);                    // a knot in the outline: drop a corner rather than hang
    }
    if (order.length === 3) out.push([order[0], order[1], order[2]]);
    return out;
  }
  /**
   * `outline` (a closed row of points in a plane) pushed `depth` far along `axis`. `round`: how far the edge between
   * the outline and the two side faces is rounded. `taper`: how wide the body still is at its top, as a share (a car
   * is narrower at the roof); it narrows from `belt` (a share of the height) upwards. `smooth`: corners of the
   * outline rounded that many times. `plan`: seen from above, the four corners are rounded with this radius (the
   * nose and tail of a car). `crown`: how much lower the top is at the sides than in the middle (a roof, a bonnet).
   */
  function extrude(shape, outline, depth, axis, options = {}) {
    let pts = outline.filter((p, i) => {const q = outline[(i + outline.length - 1) % outline.length]; return Math.hypot(p[0] - q[0], p[1] - q[1]) > 1e-7;});
    if (pts.length < 3) return;
    if (area2(pts) < 0) pts = pts.slice().reverse();
    for (let i = 0; i < (options.smooth || 0) && pts.length * 2 <= 480; i++) pts = chaikin(pts);
    const n = pts.length;
    const map = axis === 'x' ? (u, v, a) => [a, v, u] : axis === 'y' ? (u, v, a) => [u, a, v] : (u, v, a) => [u, v, a];
    const edgeN = pts.map((p, i) => {const q = pts[(i + 1) % n], dx = q[0] - p[0], dy = q[1] - p[1], l = Math.hypot(dx, dy) || 1; return [dy / l, -dx / l];});
    const vertN = pts.map((_, i) => {
      const a = edgeN[(i + n - 1) % n], b = edgeN[i], s = [a[0] + b[0], a[1] + b[1]], l = Math.hypot(s[0], s[1]);
      return l > 1e-6 ? [s[0] / l, s[1] / l] : b;
    });
    const sharp = pts.map((_, i) => {const a = edgeN[(i + n - 1) % n], b = edgeN[i]; return a[0] * b[0] + a[1] * b[1] < 0.78;});
    const us = pts.map(p => p[0]), vs = pts.map(p => p[1]);
    const vmin = Math.min(...vs), vmax = Math.max(...vs), umin = Math.min(...us), umax = Math.max(...us);
    const r = Math.min(options.round || 0, depth * 0.45, (vmax - vmin) * 0.3, (umax - umin) * 0.3);
    const taper = options.taper == null ? 1 : options.taper, belt = vmin + (options.belt == null ? 0.5 : options.belt) * (vmax - vmin);
    const halfAt = v => depth / 2 * (taper === 1 || v <= belt ? 1 : 1 + (taper - 1) * Math.min(1, (v - belt) / Math.max(vmax - belt, 1e-6)));
    const plan = Math.min(options.plan || 0, depth * 0.5, (umax - umin) * 0.25), crown = Math.min(options.crown || 0, (vmax - vmin) * 0.3);
    const ends = plan * 1.3, vmid = vmin + (vmax - vmin) * 0.35;
    /** A point of the outline at the distance `x` from the middle: pulled in at the ends, lowered at the sides. */
    const morph = (p, x, half) => {
      if (!plan && !crown) return p;
      let u = p[0], v = p[1];
      const side = half - Math.abs(x);
      if (plan && side < plan) {
        const d = plan - Math.sqrt(Math.max(0, plan * plan - (plan - side) * (plan - side)));
        u += d * (clamp((umin + ends - p[0]) / ends, 0, 1) - clamp((p[0] - (umax - ends)) / ends, 0, 1));
      }
      if (crown) {const f = clamp(Math.abs(x) / half, 0, 1); v -= crown * f * f * clamp((v - vmid) / Math.max(vmax - vmid, 1e-6), 0, 1);}
      return [u, v];
    };
    const inset = (i, q) => {
      const c = Math.max(0.5, vertN[i][0] * edgeN[i][0] + vertN[i][1] * edgeN[i][1]);
      return [pts[i][0] - vertN[i][0] * q / c, pts[i][1] - vertN[i][1] * q / c];
    };
    // Slices across the width: the rounded edge on one side, the span between, the rounded edge on the other side.
    const steps = r > 1e-6 ? 4 : 0, slices = [];
    if (steps) for (let j = 0; j <= steps; j++) {const phi = (1 - j / steps) * Math.PI / 2; slices.push({sign: -1, sin: Math.sin(phi), cos: Math.cos(phi)});}
    else slices.push({sign: -1, sin: 0, cos: 1});
    const first = slices.length - 1;
    if (plan || crown) for (const a of [-0.97, -0.9, -0.8, -0.66, -0.45, 0, 0.45, 0.66, 0.8, 0.9, 0.97]) slices.push({a});
    const second = slices.length;
    if (steps) for (let j = 0; j <= steps; j++) {const phi = j / steps * Math.PI / 2; slices.push({sign: 1, sin: Math.sin(phi), cos: Math.cos(phi)});}
    else slices.push({sign: 1, sin: 0, cos: 1});
    const place = (i, s) => {
      const slice = slices[s], half = halfAt(pts[i][1]);
      const x = slice.a === undefined ? slice.sign * (half - r + r * slice.sin) : slice.a * (half - r);
      const p = morph(slice.a === undefined ? inset(i, r * (1 - slice.cos)) : pts[i], x, half);
      return map(p[0], p[1], x);
    };
    const lean = slice => (slice.a === undefined ? [slice.cos, slice.sign * slice.sin] : [1, 0]);
    // A sharp corner of the outline stands twice in the row, once for each of its two faces.
    const entries = [];
    for (let i = 0; i < n; i++) {if (sharp[i]) entries.push(i, i); else entries.push(i);}
    const count = entries.length, deep = slices.length;
    const P = entries.map(i => slices.map((_, s) => place(i, s))), N = entries.map(() => slices.map(() => [0, 0, 0]));
    const faces = [];
    for (let e = 0; e < count; e++) {
      const f = (e + 1) % count;
      if (entries[e] === entries[f]) continue;
      const i = entries[e];
      for (let s = 0; s < deep - 1; s++) {
        let g = cross(sub(P[f][s], P[e][s]), sub(P[e][s + 1], P[e][s]));
        if (len(g) < 1e-14) g = cross(sub(P[f][s + 1], P[f][s]), sub(P[e][s + 1], P[f][s + 1]));
        const a = lean(slices[s]), b = lean(slices[s + 1]), out = (a[0] + b[0]) / 2;
        if (dot(g, map(edgeN[i][0] * out, edgeN[i][1] * out, (a[1] + b[1]) / 2)) < 0) g = mul(g, -1);
        faces.push([e, f, s]);
        for (const [x, y] of [[e, s], [f, s], [f, s + 1], [e, s + 1]]) N[x][y] = add(N[x][y], g);
      }
    }
    for (const [e, f, s] of faces) {
      const na = unit(N[e][s]), nb = unit(N[f][s]), nc = unit(N[f][s + 1]), nd = unit(N[e][s + 1]);
      shape.tri(P[e][s], P[f][s], P[f][s + 1], na, nb, nc); shape.tri(P[e][s], P[f][s + 1], P[e][s + 1], na, nc, nd);
    }
    const lidPoints = pts.map((_, i) => inset(i, r)), ears = earclip(lidPoints);
    for (const sign of [-1, 1]) {
      const at = i => {const half = halfAt(pts[i][1]), p = morph(lidPoints[i], sign * half, half); return map(p[0], p[1], sign * half);};
      const facing = map(0, 0, sign);
      for (const [a, b, c] of ears) {
        let g = cross(sub(at(b), at(a)), sub(at(c), at(a)));
        if (len(g) < 1e-14) continue;
        if (dot(g, facing) < 0) g = mul(g, -1);
        const normal = unit(g);
        shape.tri(at(a), at(b), at(c), normal, normal, normal);
      }
    }
    const thin = Math.max(1, Math.ceil(n / 120)), drawn = plan || crown ? [first, first + 6, second] : [first, second];
    for (const s of drawn) for (let i = 0; i < n; i += thin) shape.edge(place(i, s), place(Math.min(i + thin, n) % n, s));
    for (let i = 0; i < n; i++) if (sharp[i]) for (let t = first; t < second; t++) shape.edge(place(i, t), place(i, t + 1));
  }
  function gearOutline(radius, teeth) {
    const root = radius * Math.max(0.74, 1 - 2.6 / teeth), out = [], step = TAU / teeth;
    for (let i = 0; i < teeth; i++) {
      const a = i * step;
      for (const [r, share] of [[root, 0.08], [radius, 0.30], [radius, 0.70], [root, 0.92]]) out.push([Math.cos(a + step * share) * r, Math.sin(a + step * share) * r]);
    }
    return out;
  }
  const roundedRect = (w, h, r) => {
    const out = [], x = w / 2 - r, y = h / 2 - r;
    for (const [cx, cy, from] of [[x, y, 0], [-x, y, 1], [-x, -y, 2], [x, -y, 3]])
      for (let s = 0; s <= 4; s++) {const angle = (from + s / 4) * Math.PI / 2; out.push([cx + Math.cos(angle) * r, cy + Math.sin(angle) * r]);}
    return out;
  };
  /** Where a place lies on a ball: north is up, longitude 0 looks to the front. */
  const onGlobe = (lat, lon) => {
    const a = lat * Math.PI / 180, b = lon * Math.PI / 180;
    return [Math.cos(a) * Math.sin(b), Math.sin(a), Math.cos(a) * Math.cos(b)];
  };

  /** One body around its own middle: its triangles and edges, the middle itself and, for a pipe, its path. */
  function shapeOf(body, part, parent) {
    const shape = builder();
    const glowing = body.shape === 'arrow' || body.shape === 'pin' || body.shape === 'arc';
    const rgb = body.rgb || part.rgb;
    shape.paint(rgb ? linear(rgb) : linear(TONES[part.tone].map(value => value * 0.94)),
      MATS[body.mat] || MATS[part.mat] || (glowing ? MATS.glow : MATS.matte));
    let at = body.at, path = null;
    const [a = 0, b = a, c = b] = body.size;
    const pathAround = smooth => {
      const given = body.path.length >= 2 ? body.path : [[-0.5, 0, 0], [0.5, 0, 0]];
      at = mul(given.reduce(add, [0, 0, 0]), 1 / given.length);
      const local = given.map(p => sub(p, at));
      return smooth ? curved(local) : local;
    };
    const reachOf = points => Math.max(...points.map(len), 1e-3);
    switch (body.shape) {
      case 'box':
        if (body.round > 0) {
          const w = a || 1, h = b || 1, r = Math.min(body.round, w * 0.45, h * 0.45);
          extrude(shape, roundedRect(w, h, r), c || 1, 'z', {round: Math.min(r, (c || 1) * 0.45)});
        } else box(shape, a || 1, b || 1, c || 1);
        break;
      case 'sphere': {
        const fine = part.skin && SPACE.has(part.skin);
        sphere(shape, a || 0.5, body.size.length > 1 ? b : a || 0.5, body.size.length > 2 ? c : body.size.length > 1 ? b : a || 0.5,
          fine ? 40 : 22, fine ? 64 : 36);
        break;
      }
      case 'cylinder': lathe(shape, [[a || 0.5, -(b || 1) / 2], [a || 0.5, (b || 1) / 2]], body.axis, 36); break;
      case 'cone': lathe(shape, [[a || 0.5, -(b || 1) / 2], [0, (b || 1) / 2]], body.axis, 36); break;
      case 'torus': torus(shape, a || 0.5, body.size.length > 1 ? b : (a || 0.5) * 0.25, body.axis); break;
      case 'wedge': wedge(shape, a || 1, b || 1, c || 1); break;
      case 'lathe': lathe(shape, body.profile.length >= 2 ? body.profile : [[0.5, -0.5], [0.5, 0.5]], body.axis, 44); break;
      case 'extrude':
        extrude(shape, body.outline.length >= 3 ? body.outline : roundedRect(1, 1, 0.1), body.depth || 1, body.axis === 'y' && !body.outline.length ? 'z' : body.axis,
          {round: body.round, taper: body.taper, belt: body.belt, smooth: body.smooth, plan: body.plan, crown: body.crown});
        break;
      case 'gear': extrude(shape, gearOutline(a || 0.5, body.teeth), b || (a || 0.5) * 0.3, body.axis, {}); break;
      case 'spring': {
        const radius = a || 0.3, height = b || 1, wire = c && body.size.length > 2 ? c : radius * 0.12, k = axisIndex(body.axis);
        const count = Math.round(body.coils * 14), points = [];
        for (let i = 0; i <= count; i++) points.push(around(k, radius, (i / count - 0.5) * height, i / 14 * TAU));
        pipe(shape, points, wire, false, 7);
        break;
      }
      case 'rect': {
        const x = (a || 1) / 2, y = (b || 1) / 2, corners = [[-x, -y, 0], [x, -y, 0], [x, y, 0], [-x, y, 0]];
        shape.quad(corners[0], corners[1], corners[2], corners[3], [0, 0, 1]); shape.loop(corners); break;
      }
      case 'disc': {
        const rim = ring(a || 0.5, 0, 2, 40);
        for (let i = 0; i < rim.length; i++) shape.tri([0, 0, 0], rim[i], rim[(i + 1) % rim.length], [0, 0, 1], [0, 0, 1], [0, 0, 1]);
        shape.loop(rim); shape.edge([0, 0, 0], rim[0]); break;
      }
      case 'triangle': {
        const local = pathAround(false).slice(0, 3);
        if (local.length === 3) {shape.tri(local[0], local[1], local[2], [0, 0, 1], [0, 0, 1], [0, 0, 1]); shape.loop(local);}
        break;
      }
      case 'tube': case 'arrow': {
        const local = pathAround(body.shape === 'tube');
        path = local;
        pipe(shape, local, body.radius || reachOf(local) * 0.04, body.shape === 'arrow'); break;
      }
      case 'line': case 'measure': {
        const local = pathAround(false), reach = reachOf(local);
        for (let i = 0; i < local.length - 1; i++) shape.edge(local[i], local[i + 1]);
        if (body.shape === 'measure') for (const end of [0, local.length - 1]) {
          const other = local[end === 0 ? 1 : local.length - 2], direction = unit(sub(other, local[end]));
          const side = Math.abs(direction[1]) > 0.9 ? [1, 0, 0] : [0, 1, 0], tick = mul(unit(cross(direction, cross(side, direction))), reach * 0.08);
          shape.edge(sub(local[end], tick), add(local[end], tick));
        }
        break;
      }
      case 'pin': case 'arc': {
        // A place and a way on a globe: they belong to the ball they are on and turn with it.
        if (!parent || parent.shape !== 'sphere') return null;
        const pa = parent.size[0] || 0.5, radii = [pa, parent.size.length > 1 ? parent.size[1] : pa, parent.size.length > 2 ? parent.size[2] : parent.size.length > 1 ? parent.size[1] : pa];
        const turn = mat.place([0, 0, 0], parent.turn, 1);
        const surface = (lat, lon, lift) => mat.turn(turn, onGlobe(lat, lon).map((value, k) => value * radii[k] * lift));
        if (body.shape === 'pin') {
          const foot = surface(part.lat, part.lon, 1), head = surface(part.lat, part.lon, 1.09), size = Math.max(...radii) * (body.radius || 0.035);
          at = head;
          sphere(shape, size, size, size, 10, 16);
          pipe(shape, [sub(foot, head), [0, 0, 0]], size * 0.28, false, 6);
        } else {
          const from = onGlobe(part.lat, part.lon), to = onGlobe(part.to ? part.to[0] : part.lat, part.to ? part.to[1] : part.lon + 40);
          const angle = Math.acos(clamp(dot(from, to), -1, 1)), points = [];
          for (let i = 0; i <= 28; i++) {
            const t = i / 28, k0 = angle < 1e-4 ? 1 - t : Math.sin((1 - t) * angle) / Math.sin(angle), k1 = angle < 1e-4 ? t : Math.sin(t * angle) / Math.sin(angle);
            const d = unit(add(mul(from, k0), mul(to, k1))), lift = 1.02 + 0.16 * Math.sin(t * Math.PI) * Math.min(1, angle);
            points.push(mat.turn(turn, d.map((value, k) => value * radii[k] * lift)));
          }
          at = mul(points.reduce(add, [0, 0, 0]), 1 / points.length);
          path = points.map(p => sub(p, at));
          pipe(shape, path, Math.max(...radii) * (body.radius || 0.012), false, 6);
        }
        break;
      }
    }
    return {...shape.done(), at, path};
  }
  /**
   * A part ready to draw: all its bodies around the middle of the first one, turned as they stand, and how far that
   * reaches. A place or a way on a globe is given relative to the middle of its ball.
   */
  function assemble(def, parent) {
    const verts = [], edges = [], lamps = [];
    let pivot = null, path = null;
    for (const [index, body] of [def, ...def.more].entries()) {
      const built = shapeOf(body, def, parent);
      if (!built) {if (index === 0) return null; continue;}
      if (index === 0) pivot = built.at;
      if ((body.mat || def.mat) === 'glow' && built.verts.length) {
        let own = 0;
        for (let i = 0; i < built.verts.length; i += 12) own = Math.max(own, Math.hypot(built.verts[i], built.verts[i + 1], built.verts[i + 2]));
        lamps.push({at: sub(built.at, pivot), reach: own});
      }
      const attached = def.shape === 'pin' || def.shape === 'arc';
      const turn = mat.place([0, 0, 0], attached ? [0, 0, 0] : body.turn, 1), offset = sub(built.at, pivot);
      const moved = p => add(mat.turn(turn, p), offset);
      for (let i = 0; i < built.verts.length; i += 12) {
        const p = moved([built.verts[i], built.verts[i + 1], built.verts[i + 2]]), n = mat.turn(turn, [built.verts[i + 3], built.verts[i + 4], built.verts[i + 5]]);
        verts.push(p[0], p[1], p[2], n[0], n[1], n[2], built.verts[i + 6], built.verts[i + 7], built.verts[i + 8], built.verts[i + 9], built.verts[i + 10], built.verts[i + 11]);
      }
      for (let i = 0; i < built.edges.length; i += 3) edges.push(...moved([built.edges[i], built.edges[i + 1], built.edges[i + 2]]));
      if (index === 0 && built.path) path = built.path.map(moved);
    }
    const low = [Infinity, Infinity, Infinity], high = [-Infinity, -Infinity, -Infinity];
    let reach = 0;
    const source = verts.length ? verts : edges, step = verts.length ? 12 : 3;
    for (let i = 0; i + 2 < source.length; i += step) {
      for (let k = 0; k < 3; k++) {low[k] = Math.min(low[k], source[i + k]); high[k] = Math.max(high[k], source[i + k]);}
      reach = Math.max(reach, Math.hypot(source[i], source[i + 1], source[i + 2]));
    }
    if (!Number.isFinite(low[0])) {low.fill(-0.5); high.fill(0.5); reach = 0.5;}
    return {at: pivot, reach: Math.max(reach, 1e-3), low, high, verts: new Float32Array(verts), edges, path, lamps};
  }

  // ---- drawing ---------------------------------------------------------------------------------------------------
  const PRECISION = `#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
`;
  const SOLID_VS = `attribute vec3 a_pos;attribute vec3 a_nrm;attribute vec3 a_col;attribute vec3 a_mat;uniform mat4 u_mvp;uniform mat4 u_model;
varying vec3 v_world;varying vec3 v_nrm;varying vec3 v_local;varying vec3 v_col;varying vec3 v_mat;
void main(){vec4 w=u_model*vec4(a_pos,1.0);v_world=w.xyz;v_nrm=(u_model*vec4(a_nrm,0.0)).xyz;v_local=a_pos;v_col=a_col;v_mat=a_mat;
gl_Position=u_mvp*vec4(a_pos,1.0);}`;
  /**
   * A lit body. Light: one from the upper left, one soft from the right, one from behind, the sky above and the
   * floor below, and a studio around it that shows in polished surfaces. `u_ghost` turns the body into its glass
   * ghost. A body that is cut open is closed again where it was cut: the far inside is painted as the cut face it
   * stands for, lit by the direction of that face.
   */
  const SOLID_FS = PRECISION + `uniform vec3 u_eye;uniform vec3 u_eyeLocal;uniform vec3 u_l1;uniform vec3 u_l2;uniform vec3 u_l3;
uniform vec3 u_tone;uniform vec3 u_cap;uniform vec3 u_e1;uniform vec3 u_e2;uniform vec4 u_tint;uniform vec4 u_cut;uniform vec2 u_reveal;
uniform float u_ghost;uniform float u_glow;uniform float u_fade;uniform float u_mark;uniform float u_scan;uniform float u_time;
uniform float u_skin;uniform float u_glass;uniform float u_capGlow;uniform float u_reach;uniform float u_bias;uniform mat4 u_fmodel;uniform mat4 u_fmvp;uniform sampler2D u_map;
varying vec3 v_world;varying vec3 v_nrm;varying vec3 v_local;varying vec3 v_col;varying vec3 v_mat;
float hash(vec3 p){p=fract(p*0.3183099+0.1);p*=17.0;return fract(p.x*p.y*p.z*(p.x+p.y+p.z));}
float noise(vec3 x){vec3 i=floor(x);vec3 f=fract(x);f=f*f*(3.0-2.0*f);
return mix(mix(mix(hash(i),hash(i+vec3(1.0,0.0,0.0)),f.x),mix(hash(i+vec3(0.0,1.0,0.0)),hash(i+vec3(1.0,1.0,0.0)),f.x),f.y),
mix(mix(hash(i+vec3(0.0,0.0,1.0)),hash(i+vec3(1.0,0.0,1.0)),f.x),mix(hash(i+vec3(0.0,1.0,1.0)),hash(i+vec3(1.0,1.0,1.0)),f.x),f.y),f.z);}
float fbm(vec3 p){float a=0.5;float s=0.0;for(int i=0;i<4;i++){s+=a*noise(p);p=p*2.03+7.1;a*=0.5;}return s;}
vec3 env(vec3 r){float h=r.y;vec3 sky=mix(vec3(0.16,0.20,0.27),vec3(0.62,0.74,0.92),smoothstep(0.0,0.9,h));
vec3 c=mix(vec3(0.035,0.04,0.05),sky,smoothstep(-0.06,0.05,h));float a=atan(r.z,r.x);
c+=vec3(1.25)*smoothstep(0.50,0.72,h)*(0.35+0.65*smoothstep(0.2,0.9,sin(a*2.0+0.6)));
c+=vec3(0.10,0.55,0.75)*exp(-abs(h-0.02)*14.0)*0.7;return c;}
vec3 skin(vec3 d,vec3 n,vec3 v,out float gloss,out float emit){gloss=0.2;emit=0.0;float lat=asin(clamp(d.y,-1.0,1.0));float k=u_skin;vec3 c=vec3(0.5);
if(k<1.5){vec2 uv=vec2(atan(d.x,d.z)/6.2831853+0.5,0.5-lat/3.14159265);vec3 t=texture2D(u_map,uv).rgb;
float water=smoothstep(0.02,0.09,t.b-max(t.r,t.g))*step(t.r,0.40);c=t*t;gloss=mix(0.20,0.80,water);
float cl=smoothstep(0.52,0.82,fbm(d*3.1+vec3(u_time*0.012,0.0,u_time*0.004))+0.10*abs(d.y));c=mix(c,vec3(0.90),cl*0.60);}
else if(k<2.5){float m=fbm(d*2.2);float cr=fbm(d*9.0);c=vec3(0.36,0.35,0.33)*(0.55+0.75*cr);c=mix(c,vec3(0.10,0.10,0.11),smoothstep(0.50,0.62,m)*0.75);gloss=0.06;}
else if(k<3.5){float m=fbm(d*2.6);c=mix(vec3(0.52,0.18,0.07),vec3(0.80,0.42,0.20),fbm(d*6.0));c=mix(c,vec3(0.22,0.10,0.07),smoothstep(0.55,0.68,m)*0.7);
c=mix(c,vec3(0.92,0.93,0.95),smoothstep(1.28,1.40,abs(lat)+0.10*fbm(d*8.0)));gloss=0.08;}
else if(k<4.5){float w=fbm(vec3(d.x*2.0,d.y*9.0,d.z*2.0)+vec3(u_time*0.004,0.0,0.0));float b=sin(lat*13.0+w*3.2);
c=mix(vec3(0.62,0.42,0.26),vec3(0.90,0.82,0.68),smoothstep(-0.4,0.6,b));c=mix(c,vec3(0.45,0.26,0.16),smoothstep(0.55,0.95,sin(lat*7.0+1.3+w*2.0))*0.6);
vec2 s=vec2(atan(d.x,d.z)-0.8,lat+0.38);c=mix(c,vec3(0.72,0.22,0.12),smoothstep(0.035,0.012,s.x*s.x*0.25+s.y*s.y));gloss=0.12;}
else if(k<5.5){float w=fbm(vec3(d.x*1.5,d.y*8.0,d.z*1.5));c=mix(vec3(0.72,0.60,0.40),vec3(0.93,0.86,0.66),smoothstep(-0.5,0.7,sin(lat*11.0+w*2.2)));gloss=0.12;}
else if(k<6.5){float w=fbm(d*2.4+vec3(0.0,u_time*0.004,0.0));c=mix(vec3(0.78,0.62,0.36),vec3(0.96,0.90,0.74),smoothstep(0.3,0.75,fbm(d*3.0+w*1.5)));}
else if(k<7.5){float cr=fbm(d*8.0);c=vec3(0.42,0.38,0.34)*(0.5+0.8*cr);gloss=0.06;}
else if(k<8.5){c=mix(vec3(0.55,0.80,0.84),vec3(0.70,0.90,0.92),smoothstep(-1.0,1.0,sin(lat*5.0)));gloss=0.3;}
else if(k<9.5){float w=fbm(vec3(d.x*2.0,d.y*7.0,d.z*2.0));c=mix(vec3(0.10,0.20,0.62),vec3(0.24,0.42,0.86),smoothstep(-0.4,0.7,sin(lat*8.0+w*2.5)));gloss=0.3;}
else if(k<10.5){float g=fbm(d*10.0+vec3(0.0,u_time*0.06,0.0));float s=fbm(d*2.6-vec3(u_time*0.02));
c=mix(vec3(1.0,0.36,0.04),vec3(1.0,0.86,0.42),smoothstep(0.25,0.75,g))*(0.75+0.7*s);
c=mix(c,vec3(0.25,0.06,0.01),smoothstep(0.70,0.76,fbm(d*3.3+11.0))*0.8);c*=mix(0.45,1.25,pow(max(dot(n,v),0.0),0.55));emit=1.0;}
else if(k<11.5){c=mix(vec3(0.20,0.17,0.15),vec3(0.50,0.44,0.38),fbm(d*5.0));gloss=0.08;}
else if(k<12.5){float r=fbm(d*4.0+vec3(0.0,u_time*0.02,0.0));float hot=smoothstep(0.42,0.60,r);c=mix(vec3(0.10,0.04,0.03),vec3(1.0,0.42,0.06),hot);emit=hot*0.9;}
else if(k<13.5){c=mix(vec3(0.70,0.84,0.94),vec3(0.95,0.98,1.0),fbm(d*6.0));gloss=0.7;}
else if(k<14.5){c=mix(vec3(0.02,0.12,0.30),vec3(0.06,0.30,0.50),fbm(d*5.0+vec3(u_time*0.05)));gloss=0.85;}
else{float rr=length(v_local)/max(u_reach,0.0001);float band=fbm(vec3(rr*46.0,0.3,0.7));c=mix(vec3(0.40,0.34,0.26),vec3(0.88,0.80,0.64),band);
c*=1.0-0.85*smoothstep(0.022,0.0,abs(rr-0.78));c*=0.55+0.45*smoothstep(0.45,0.60,rr);gloss=0.1;}
return c;}
void main(){if(v_world.y>u_reveal.x)discard;
float depth=gl_FragCoord.z;bool cap=false;vec3 capN=vec3(0.0,1.0,0.0);vec3 capP=v_local;
if(u_cut.x>0.5){
if(u_cut.x<1.5){float az=atan(dot(v_local,u_e2),dot(v_local,u_e1));float away=abs(mod(az-u_cut.y+3.14159265,6.2831853)-3.14159265);if(away<u_cut.z)discard;}
else if(dot(v_local,u_e1)>u_cut.y)discard;
if(!gl_FrontFacing&&u_cut.w>0.5){cap=true;vec3 o=u_eyeLocal;float far=length(v_local-o);vec3 dir=(v_local-o)/far;float best=-1.0;capN=-dir;
if(u_cut.x<1.5){
for(int i=0;i<2;i++){float way=i==0?1.0:-1.0;float th=u_cut.y+way*u_cut.z;vec3 U=cos(th)*u_e1+sin(th)*u_e2;vec3 n=way*(sin(th)*u_e1-cos(th)*u_e2);
float dn=dot(dir,n);if(abs(dn)>1.0e-5){float t=-dot(o,n)/dn;vec3 h=o+t*dir;if(t>0.0&&t<far*1.001&&t>best&&dot(h,U)>0.0){best=t;capN=n;capP=h;}}}}
else{float dn=dot(dir,u_e1);if(abs(dn)>1.0e-5){float t=(u_cut.y-dot(o,u_e1))/dn;if(t>0.0&&t<far*1.001){best=t;capN=u_e1;capP=o+t*dir;}}}
if(best>0.0){vec4 c=u_fmvp*vec4(capP,1.0);depth=clamp(c.z/c.w*0.5+0.5-u_bias,0.0,1.0);}}}
vec3 V=normalize(u_eye-v_world);vec3 N=normalize(v_nrm);if(!gl_FrontFacing)N=-N;
float facing=max(dot(N,V),0.0);float fres=pow(1.0-facing,5.0);
vec3 albedo=mix(v_col,u_tint.rgb,u_tint.a);float gloss=v_mat.x;float metal=v_mat.y;float emit=v_mat.z;
if(u_skin>0.5){float sg;float se;albedo=skin(normalize(v_local),N,V,sg,se);gloss=sg;emit=se;metal=0.0;}
vec3 col;float alpha=1.0;
if(cap){vec3 wn=normalize((u_fmodel*vec4(capN,0.0)).xyz);float sh=0.42+0.58*max(dot(wn,u_l1),0.0)+0.16*max(dot(wn,u_l2),0.0);
float grain=0.90+0.20*noise(capP*u_scan*0.30);col=u_cap*sh*grain+u_cap*u_capGlow*1.4;}
else{if(!gl_FrontFacing)albedo*=0.5;
float d1=max(dot(N,u_l1),0.0);float d2=max(dot(N,u_l2),0.0);float d3=max(dot(N,u_l3),0.0);
vec3 amb=mix(vec3(0.10,0.095,0.09),vec3(0.30,0.34,0.42),N.y*0.5+0.5);
vec3 diff=albedo*(amb+vec3(1.0,0.97,0.92)*d1*0.95+vec3(0.45,0.55,0.70)*d2*0.35+vec3(0.6,0.8,1.0)*d3*0.25);
vec3 H=normalize(u_l1+V);float g2=gloss*gloss;float spec=pow(max(dot(N,H),0.0),mix(8.0,260.0,g2))*(0.04+g2*1.6)*d1;
vec3 e=env(reflect(-V,N));
vec3 plain=diff+e*(0.04+0.96*fres)*g2*0.9+vec3(spec);
vec3 shiny=albedo*(e*(0.35+gloss)+amb*0.4)+albedo*spec*2.0+e*fres*0.3;
col=mix(plain,shiny,metal);
if(u_glass>0.5){float lum=dot(albedo,vec3(0.3,0.59,0.11));float dark=1.0-smoothstep(0.02,0.30,lum);
col=albedo*(0.35+0.4*d1)+e*mix(0.05+0.95*fres,0.012+0.6*fres,dark)*0.85+vec3(spec*mix(2.0,1.2,dark));alpha=clamp(mix(0.24,0.93,dark)+0.70*fres+spec,0.0,1.0);}
col=mix(col,albedo*(1.15+0.75*facing)+albedo*fres,emit*(u_skin>0.5?1.0:0.86));
if(u_skin>0.5&&u_skin<1.5)col+=vec3(0.22,0.50,1.0)*pow(1.0-facing,2.4)*0.9;}
col+=u_tone*u_mark*(0.06+0.9*pow(1.0-facing,2.2))*0.55;
col=col/(col+vec3(0.85))*1.55;col=pow(clamp(col,0.0,1.0),vec3(0.4545));
float front=smoothstep(u_reveal.x-u_reveal.y,u_reveal.x,v_world.y);col+=u_tone*front*0.8;
float f=1.0-abs(dot(N,V));float rim=f*f*sqrt(f);float scan=0.80+0.20*sin(v_world.y*u_scan-u_time*1.6);
float ga=u_glow*(0.16+1.25*rim)*scan+front*0.5*u_glow;
gl_FragColor=(vec4(col*alpha,alpha)*(1.0-u_ghost)+vec4(u_tone*ga,ga*0.10)*u_ghost)*u_fade;
#ifdef CUT_DEPTH
gl_FragDepthEXT=depth;
#endif
}`;
  /** Where the device can say how far away a point of a picture is, a cut face lies exactly where the body was cut. */
  const CUT_DEPTH = '#extension GL_EXT_frag_depth : enable\n#define CUT_DEPTH\n';
  const FACE_VS = `attribute vec3 a_pos;attribute vec3 a_nrm;uniform mat4 u_mvp;uniform mat4 u_model;
varying vec3 v_world;varying vec3 v_nrm;
void main(){vec4 w=u_model*vec4(a_pos,1.0);v_world=w.xyz;v_nrm=(u_model*vec4(a_nrm,0.0)).xyz;gl_Position=u_mvp*vec4(a_pos,1.0);}`;
  const FACE_FS = `precision mediump float;uniform vec3 u_color;uniform float u_alpha;uniform vec3 u_eye;uniform float u_scan;
uniform float u_time;uniform vec2 u_reveal;uniform vec2 u_sheet;varying vec3 v_world;varying vec3 v_nrm;
void main(){if(v_world.y>u_reveal.x)discard;vec3 n=normalize(v_nrm);vec3 v=normalize(u_eye-v_world);
float f=1.0-abs(dot(n,v));float rim=f*f*sqrt(f);float scan=0.80+0.20*sin(v_world.y*u_scan-u_time*1.6);
float front=smoothstep(u_reveal.x-u_reveal.y,u_reveal.x,v_world.y);
float a=u_alpha*(u_sheet.x+1.25*rim)*scan+front*0.5*u_alpha;gl_FragColor=vec4(u_color*a,a*u_sheet.y);}`;
  const EDGE_VS = `attribute vec3 a_pos;attribute vec3 a_other;attribute vec3 a_side;attribute float a_cum;uniform mat4 u_mvp;uniform mat4 u_model;
uniform vec2 u_view;uniform mediump float u_width;varying float v_side;varying float v_along;varying float v_length;varying vec3 v_world;varying float v_cum;
void main(){vec4 p=u_mvp*vec4(a_pos,1.0);vec4 q=u_mvp*vec4(a_other,1.0);vec2 d=(q.xy/q.w-p.xy/p.w)*u_view;
float l=length(d);vec2 t=l>0.0001?d/l:vec2(1.0,0.0);vec2 n=vec2(-t.y,t.x);
p.xy+=(n*a_side.x-t)*u_width/u_view*p.w;p.z-=0.0012*p.w;
v_side=a_side.y;v_length=l;v_along=mix(-u_width,l+u_width,a_side.z);v_world=(u_model*vec4(a_pos,1.0)).xyz;v_cum=a_cum;gl_Position=p;}`;
  const EDGE_FS = `precision mediump float;uniform vec3 u_color;uniform float u_alpha;uniform vec2 u_reveal;uniform float u_halo;
uniform float u_width;uniform float u_front;uniform float u_band;uniform float u_ink;varying float v_side;varying float v_along;varying float v_length;varying vec3 v_world;varying float v_cum;
void main(){if(v_world.y>u_reveal.x)discard;if(v_cum>u_front)discard;float cap=max(max(-v_along,v_along-v_length),0.0)/u_width;
float s=min(1.0,length(vec2(v_side,cap)));
float soft=mix(1.0-smoothstep(0.35,1.0,s),(1.0-s)*(1.0-s)*(1.0-s),u_halo);
float wet=u_ink*smoothstep(u_front-u_band,u_front,v_cum);
float a=u_alpha*soft*(1.0+wet*2.4);
gl_FragColor=vec4((u_color+vec3(0.9,0.85,0.6)*wet)*a,a*0.7);}`;
  const POINT_VS = `attribute vec3 a_pos;attribute vec3 a_color;attribute vec2 a_look;uniform mat4 u_mvp;uniform float u_px;
varying vec3 v_color;varying float v_strength;
void main(){gl_Position=u_mvp*vec4(a_pos,1.0);gl_PointSize=max(1.0,a_look.y*u_px/gl_Position.w);v_color=a_color;v_strength=a_look.x;}`;
  const POINT_FS = `precision mediump float;varying vec3 v_color;varying float v_strength;
void main(){float d=length(gl_PointCoord-0.5)*2.0;float a=(1.0-smoothstep(0.0,1.0,d))*v_strength;gl_FragColor=vec4(v_color*a,a*0.5);}`;
  /** A soft light around something that shines (a lamp, the Sun, the air around the Earth) and the shadow on the ground. */
  const GLARE_VS = `attribute vec3 a_pos;attribute vec2 a_uv;attribute vec4 a_col;attribute float a_fall;uniform mat4 u_mvp;
varying vec2 v_uv;varying vec4 v_col;varying float v_fall;
void main(){v_uv=a_uv;v_col=a_col;v_fall=a_fall;gl_Position=u_mvp*vec4(a_pos,1.0);}`;
  const GLARE_FS = `precision mediump float;varying vec2 v_uv;varying vec4 v_col;varying float v_fall;uniform float u_shadow;
void main(){if(u_shadow>0.5){vec2 q=abs(v_uv)-vec2(0.62);float d=length(max(q,0.0))+min(max(q.x,q.y),0.0);
float a=v_col.a*(1.0-smoothstep(-0.22,0.36,d));gl_FragColor=vec4(0.0,0.0,0.0,a);}
else if(u_shadow<-0.5||v_fall<0.0){float d=length(v_uv);float a=v_col.a*pow(max(0.0,1.0-d),v_fall<0.0?-v_fall:1.6);gl_FragColor=vec4(v_col.rgb*a,0.0);}
else{float d=length(v_uv);float a=v_col.a*smoothstep(0.90,1.0,d)*exp(-max(d-1.0,0.0)*v_fall)*(1.0-smoothstep(1.7,2.4,d));gl_FragColor=vec4(v_col.rgb*a,0.0);}}`;
  const GLARE_REACH = 2.4;

  function program(gl, vertex, fragment) {
    const compile = (type, source) => {
      const shader = gl.createShader(type);
      gl.shaderSource(shader, source); gl.compileShader(shader);
      if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) throw new Error('holo shader: ' + gl.getShaderInfoLog(shader));
      return shader;
    };
    const made = gl.createProgram();
    gl.attachShader(made, compile(gl.VERTEX_SHADER, vertex)); gl.attachShader(made, compile(gl.FRAGMENT_SHADER, fragment));
    gl.linkProgram(made);
    if (!gl.getProgramParameter(made, gl.LINK_STATUS)) throw new Error('holo program: ' + gl.getProgramInfoLog(made));
    const uniforms = {}, attributes = {};
    for (let i = 0; i < gl.getProgramParameter(made, gl.ACTIVE_UNIFORMS); i++) {
      const name = gl.getActiveUniform(made, i).name.replace(/\[0\]$/, '');
      uniforms[name] = gl.getUniformLocation(made, name);
    }
    for (let i = 0; i < gl.getProgramParameter(made, gl.ACTIVE_ATTRIBUTES); i++) {
      const name = gl.getActiveAttrib(made, i).name;
      attributes[name] = gl.getAttribLocation(made, name);
    }
    return {made, uniforms, attributes};
  }
  /**
   * The order a draughtsman would draw the edges in: chain them into continuous strokes, so a pen can trace them
   * end to end. Returns the reordered edges, the drawn length at each edge's two ends (a pen-jump to a new stroke
   * adds no length, so the front skips it at once), the whole length, and the strokes as segments for the pen tip.
   */
  function penPath(edges) {
    const n = edges.length / 6;
    if (!n) return {ordered: new Float32Array(0), cum0: new Float32Array(0), cum1: new Float32Array(0), total: 0, segs: []};
    const A = i => [edges[i * 6], edges[i * 6 + 1], edges[i * 6 + 2]];
    const B = i => [edges[i * 6 + 3], edges[i * 6 + 4], edges[i * 6 + 5]];
    const key = p => Math.round(p[0] * 1000) + ',' + Math.round(p[1] * 1000) + ',' + Math.round(p[2] * 1000);
    const ends = new Map();
    for (let i = 0; i < n; i++) {
      for (const k of [key(A(i)), key(B(i))]) {(ends.get(k) || ends.set(k, []).get(k)).push([i, k === key(A(i)) ? 0 : 1]);}
    }
    const used = new Array(n).fill(false), ordered = [], cum0 = [], cum1 = [], segs = [];
    let cum = 0;
    const emit = (a, b) => {
      const l = Math.max(len(sub(b, a)), 0);
      ordered.push(a[0], a[1], a[2], b[0], b[1], b[2]); cum0.push(cum); cum1.push(cum + l);
      segs.push({a: a.slice(), b: b.slice(), c0: cum, c1: cum + l}); cum += l;
    };
    for (let s = 0; s < n; s++) {
      if (used[s]) continue;
      used[s] = true; emit(A(s), B(s)); let cur = B(s);
      for (;;) {
        const next = (ends.get(key(cur)) || []).find(([j]) => !used[j]);
        if (!next) break;
        const [j, e] = next; used[j] = true;
        const nb = e === 0 ? B(j) : A(j); emit(cur, nb); cur = nb;
      }
    }
    return {ordered: new Float32Array(ordered), cum0: new Float32Array(cum0), cum1: new Float32Array(cum1), total: cum, segs};
  }
  /** Where the pen is once it has drawn `f` of a part's length: the point on the stroke it is tracing just now. */
  function penAt(part, f) {
    const segs = part.penSegs;
    if (!segs || !segs.length) return null;
    for (const seg of segs) if (f >= seg.c0 && f <= seg.c1) {
      const t = (f - seg.c0) / Math.max(seg.c1 - seg.c0, 1e-6);
      return [seg.a[0] + (seg.b[0] - seg.a[0]) * t, seg.a[1] + (seg.b[1] - seg.a[1]) * t, seg.a[2] + (seg.b[2] - seg.a[2]) * t];
    }
    return segs[segs.length - 1].b;
  }
  /**
   * Edges as two triangles each, so a line has a real width on every device. Per corner: this end, the other end,
   * which way to step aside, which side of the line (0 at the first end, 1 at the second), and how much of the whole
   * drawing is finished at this corner — so the pen can trace the outline stroke by stroke before the fill floods in.
   */
  function ribbon(ordered, cum0, cum1) {
    const m = ordered.length / 6;
    const out = new Float32Array(m * 60);
    let at = 0;
    const put = (p, q, offset, side, end, cum) => {
      out.set(p, at); out.set(q, at + 3); out[at + 6] = offset; out[at + 7] = side; out[at + 8] = end; out[at + 9] = cum; at += 10;
    };
    for (let i = 0; i < m; i++) {
      const a = ordered.slice(i * 6, i * 6 + 3), b = ordered.slice(i * 6 + 3, i * 6 + 6), c0 = cum0[i], c1 = cum1[i];
      put(a, b, 1, 1, 0, c0); put(a, b, -1, -1, 0, c0); put(b, a, 1, -1, 1, c1);
      put(b, a, 1, -1, 1, c1); put(b, a, -1, 1, 1, c1); put(a, b, 1, 1, 0, c0);
    }
    return out;
  }

  // ---- the stage of one hologram -------------------------------------------------------------------------------------
  let root = null, host = null, canvas = null, labels = null, gl = null, flat = null, programs = null, pick = null;
  let scene = null, signature = '', applied = 0, parts = [], byId = new Map(), floor = null, effects = [], stars = null;
  let centre = [0, 0, 0], radius = 1, lowest = 0, highest = 1, half = [1, 1, 1], flatScene = false, floating = false, home = VIEWS.iso;
  let highlight = null, lead = null, exploded = {now: 0, to: 0}, reveal = {now: 1, to: 1}, drawTotal = 1, drawDur = 0.9;
  const camera = {yaw: VIEWS.iso[0], pitch: VIEWS.iso[1], zoom: 1, target: [0, 0, 0], follow: null,
    to: {yaw: VIEWS.iso[0], pitch: VIEWS.iso[1], zoom: 1, target: [0, 0, 0]}};
  let frame = 0, lastTime = 0, clock = 0, motionUntil = 0, speaking = false, skip = false, halfRate = false, drag = null, lost = false;
  let sizeDirty = true, stamp = 0;
  const enabled = new Set();
  const stats = {frames: 0, webgl: false};
  let pointBuffer = null, glareBuffer = null, viewport = [1, 1], pixel = 1, observer = null, sizeWatch = null, brightest = null;
  let map = null, mapImage = null, mapState = 'none';

  const level = () => document.body?.dataset?.nativeEffects || 'full';
  const moves = () => level() === 'full' || level() === 'balanced';
  const pixelRatio = () => {
    const cap = level() === 'full' ? 2 : level() === 'balanced' ? 1.5 : 1.25;
    return Math.min(window.devicePixelRatio || 1, cap);
  };

  function setup() {
    gl = null; flat = null; programs = null; map = null; enabled.clear();
    try {
      gl = canvas.getContext('webgl', {alpha: true, premultipliedAlpha: true, antialias: true, depth: true, stencil: true,
        powerPreference: 'low-power'});
    } catch {gl = null;}
    if (gl) {
      try {
        programs = {solid: program(gl, SOLID_VS, SOLID_FS), face: program(gl, FACE_VS, FACE_FS), edge: program(gl, EDGE_VS, EDGE_FS),
          point: program(gl, POINT_VS, POINT_FS), glare: program(gl, GLARE_VS, GLARE_FS)};
        // Only a body that is cut open pays for the exact place of its cut faces.
        programs.carve = programs.solid;
        if (gl.getExtension('EXT_frag_depth')) {
          try {programs.carve = program(gl, SOLID_VS, CUT_DEPTH + SOLID_FS);} catch {programs.carve = programs.solid;}
        }
        pointBuffer = gl.createBuffer(); glareBuffer = gl.createBuffer();
        brightest = gl.getExtension('EXT_blend_minmax');
        gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LEQUAL); gl.disable(gl.CULL_FACE);
        gl.clearColor(0, 0, 0, 0);
        bindMap();
      } catch (error) {
        // This device cannot run the light: the hologram stays, as a line drawing. A canvas that once held a 3D
        // context cannot be drawn on any other way, so it is replaced.
        console.warn('Holo-Werkstatt: nur Linienzeichnung – ' + (error?.message || error));
        gl = null; programs = null;
        const fresh = document.createElement('canvas');
        fresh.className = canvas.className; fresh.setAttribute('role', 'img');
        canvas.replaceWith(fresh); canvas = fresh; sizeDirty = true;
        pointers();
      }
    }
    if (!gl) flat = canvas.getContext('2d');
    stats.webgl = !!gl;
  }
  /** The Earth's surface. Until the picture is there, the ball is plain sea blue. */
  function bindMap() {
    if (!gl || lost) return;
    if (!map) {
      map = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, map);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, 1, 1, 0, gl.RGB, gl.UNSIGNED_BYTE, new Uint8Array([10, 40, 90]));
    }
    gl.bindTexture(gl.TEXTURE_2D, map);
    if (mapState === 'ready') {
      try {gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, mapImage);} catch {mapState = 'failed';}
    }
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.REPEAT); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  }
  function wantMap() {
    if (mapState !== 'none' || !gl) return;
    mapState = 'loading';
    mapImage = new Image();
    mapImage.onload = () => {mapState = 'ready'; bindMap(); wake();};
    mapImage.onerror = () => {mapState = 'failed';};
    mapImage.src = BASE + 'holo-erde.jpg';
  }
  function upload(part) {
    if (!gl) return;
    part.faceBuffer = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, part.faceBuffer);
    gl.bufferData(gl.ARRAY_BUFFER, part.body.verts, gl.STATIC_DRAW);
    part.faceCount = part.body.verts.length / 12;
    const pen = penPath(part.body.edges);
    part.penSegs = pen.segs; part.penTotal = pen.total;
    part.edgeBuffer = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, part.edgeBuffer);
    gl.bufferData(gl.ARRAY_BUFFER, ribbon(pen.ordered, pen.cum0, pen.cum1), gl.STATIC_DRAW);
    part.edgeCount = pen.ordered.length / 6 * 6;
  }
  function release() {
    if (gl) for (const part of [...parts, floor].filter(Boolean)) {gl.deleteBuffer(part.faceBuffer); gl.deleteBuffer(part.edgeBuffer);}
    parts = []; byId = new Map(); floor = null; effects = []; stars = null; camera.follow = null;
  }

  function build(next) {
    release();
    scene = next; highlight = null; lead = null; exploded = {now: 0, to: 0}; applied = 0;
    const defs = new Map(scene.parts.map(def => [def.id, def]));
    parts = scene.parts.map(def => {
      const attached = def.shape === 'pin' || def.shape === 'arc';
      const body = assemble(def, attached ? defs.get(def.on) : null);
      if (!body) return null;
      const sheet = def.shape === 'rect' || def.shape === 'disc' || def.shape === 'triangle';
      const holo = def.mat === 'holo', glass = def.mat === 'glass';
      const turned = TURNED.has(def.shape), k = axisIndex(def.axis);
      // The two directions across a turned body's axis; the wedge that is cut out of it opens towards the viewer.
      const spun = mat.place([0, 0, 0], def.turn, 1);
      const e1 = mat.turn(spun, k === 0 ? [0, 1, 0] : k === 2 ? [1, 0, 0] : [0, 0, 1]), e2 = mat.turn(spun, k === 0 ? [0, 0, 1] : k === 2 ? [0, 1, 0] : [1, 0, 0]);
      const surface = def.rgb ? linear(def.rgb) : linear(TONES[def.tone].map(value => value * 0.94));
      return {def, body, attached, parent: null, around: null, local: body.at, tone: TONES[def.tone].slice(), toneTo: TONES[def.tone],
        tint: [surface[0], surface[1], surface[2], 0], tintTo: [surface[0], surface[1], surface[2], 0], surface,
        glow: 0.7, glowTo: 0.7, ghost: 0, ghostTo: 0, mark: 0, markTo: 0, scale: [1, 1, 1], scaleTo: [1, 1, 1],
        shift: [0, 0, 0], shiftTo: [0, 0, 0], fade: 1, fadeTo: 1, angle: 0, phase: 0, circled: 0, label: null, lead: null,
        cut: def.cut, open: def.cut ? 1 : 0, openTo: def.cut ? 1 : 0, turned, e1, e2, wedgeAt: k === 1 ? VIEWS.iso[0] : Math.PI / 4,
        sheet, holo, glass, lit: body.verts.length > 0 && !sheet && !holo && def.look !== 'wire', grounded: false, hold: false,
        stamp: -1, placed: null};
    }).filter(Boolean);
    byId = new Map(parts.map(part => [part.def.id, part]));
    for (const part of parts) {
      if (part.attached) part.parent = byId.get(part.def.on) || null;
      if (part.def.orbit) part.around = byId.get(part.def.orbit.around) || null;
      if (part.around === part) part.around = null;
      if (part.def.skin === 'earth') wantMap();
    }
    parts = parts.filter(part => !part.attached || part.parent);
    byId = new Map(parts.map(part => [part.def.id, part]));
    const restAt = part => (part.parent ? add(part.parent.body.at, part.local) : part.body.at);
    let low = [Infinity, Infinity, Infinity], high = [-Infinity, -Infinity, -Infinity];
    for (const part of parts) {
      const at = restAt(part);
      // What circles around something needs the whole circle's room.
      const swing = part.around ? len(sub(part.body.at, part.around.body.at)) : 0, base = part.around ? part.around.body.at : at;
      for (let k = 0; k < 3; k++) {
        low[k] = Math.min(low[k], at[k] + part.body.low[k], part.around && k !== 1 ? base[k] - swing - part.body.reach : Infinity);
        high[k] = Math.max(high[k], at[k] + part.body.high[k], part.around && k !== 1 ? base[k] + swing + part.body.reach : -Infinity);
      }
    }
    centre = mul(add(low, high), 0.5);
    radius = Math.max(len(sub(high, low)) / 2, 1e-3);
    lowest = low[1]; highest = high[1];
    half = mul(sub(high, low), 0.5);
    // A drawing on a sheet (only flat shapes) is looked at straight from the front and gets a grid behind it; a
    // body stands on a ground of rings and ticks; what belongs to space floats before stars.
    flatScene = half[2] < radius * 0.03;
    floating = !flatScene && parts.some(part => (part.def.skin && SPACE.has(part.def.skin)) || part.around);
    home = flatScene ? [0, 0] : VIEWS.iso;
    const ground = builder();
    if (flatScene) {
      const span = Math.max(half[0], half[1]) * 1.25, cell = span / 5, z = centre[2] - radius * 0.01;
      for (let i = -5; i <= 5; i++) {
        ground.edge([centre[0] + i * cell, centre[1] - span, z], [centre[0] + i * cell, centre[1] + span, z]);
        ground.edge([centre[0] - span, centre[1] + i * cell, z], [centre[0] + span, centre[1] + i * cell, z]);
      }
    } else if (floating) {
      for (const part of parts) {
        if (!part.around) continue;
        const from = sub(part.body.at, part.around.body.at), reach = len(from), tilt = part.def.orbit.tilt, points = [];
        for (let i = 0; i < 72; i++) {
          const angle = i / 72 * TAU, flatPoint = [Math.sin(angle) * reach, 0, Math.cos(angle) * reach];
          points.push(add(part.around.body.at, [flatPoint[0], -flatPoint[2] * Math.sin(tilt), flatPoint[2] * Math.cos(tilt)]));
        }
        ground.loop(points);
      }
    } else {
      const y = lowest - radius * 0.015;
      for (const share of [1.12, 0.78, 0.44]) ground.loop(ring(radius * share, y, 1, 64).map(p => add(p, [centre[0], 0, centre[2]])));
      for (let i = 0; i < 24; i++) {
        const angle = i / 24 * TAU, inner = radius * (i % 2 ? 1.06 : 1.0), outer = radius * 1.12;
        ground.edge([centre[0] + Math.cos(angle) * inner, y, centre[2] + Math.sin(angle) * inner],
          [centre[0] + Math.cos(angle) * outer, y, centre[2] + Math.sin(angle) * outer]);
      }
    }
    floor = {body: {verts: new Float32Array(0), edges: ground.done().edges, at: [0, 0, 0]}};
    if (floating) {
      stars = [];
      for (let i = 0; i < 240; i++) {
        const turn = scatter(i, 1) * TAU, tilt = Math.acos(1 - 2 * scatter(i, 2)), shine = 0.25 + 0.75 * scatter(i, 3) * scatter(i, 4);
        const p = add(centre, mul([Math.sin(tilt) * Math.cos(turn), Math.cos(tilt), Math.sin(tilt) * Math.sin(turn)], radius * 7));
        stars.push(p[0], p[1], p[2], 0.82, 0.90, 1.0, shine, radius * (0.035 + 0.05 * scatter(i, 5)));
      }
    }
    // Which part lies wholly inside which other one (the layers of a ball, the engine in its car).
    for (const part of parts) {
      part.inside = parts.filter(other => other !== part && other !== part.parent && other.lit && !part.attached && [0, 1, 2].every(k => {
        const room = (other.body.high[k] - other.body.low[k]) * 0.01;
        return restAt(part)[k] + part.body.low[k] >= restAt(other)[k] + other.body.low[k] + room - 1e-9
          && restAt(part)[k] + part.body.high[k] <= restAt(other)[k] + other.body.high[k] - room + 1e-9;
      }));
    }
    for (const part of parts) upload(part);
    upload(floor);
    // The order a draughtsman draws in: a body that holds others first, then the parts inside it, places pinned on last.
    const order = parts.map((_, i) => i).sort((x, y) => {
      const rank = p => (p.attached ? 2 : 0) + (p.inside && p.inside.length ? 0 : 1);
      return rank(parts[x]) - rank(parts[y]) || x - y;
    });
    let acc = 0;
    for (const i of order) {parts[i].drawStart = acc; parts[i].drawLen = Math.max(parts[i].penTotal || 0, 1e-4); acc += parts[i].drawLen;}
    drawTotal = Math.max(acc, 1e-4);
    drawDur = clamp(acc / Math.max(radius * 4, 1e-3), 0.9, 3.2);
    Object.assign(camera, {yaw: home[0], pitch: home[1], zoom: 1, target: centre.slice(), follow: null});
    camera.to = {yaw: camera.yaw, pitch: camera.pitch, zoom: 1, target: centre.slice()};
    reveal = moves() ? {now: 0, to: 1} : {now: 1, to: 1};
    labels.replaceChildren();
    for (const part of parts) {
      if (!part.def.label) continue;
      part.label = document.createElement('span');
      part.label.className = 'holo-scene-label'; part.label.dataset.tone = part.def.tone; part.label.dataset.shown = 'false';
      if (part.def.shape === 'measure') part.label.dataset.measure = 'true';
      part.label.textContent = part.def.label;
      part.lead = document.createElement('i');
      part.lead.className = 'holo-scene-lead'; part.lead.dataset.tone = part.def.tone; part.lead.dataset.shown = 'false';
      labels.append(part.lead, part.label);
    }
  }
  /** Back to how the hologram was built: nothing marked, nothing changed, the first view. */
  function rest() {
    highlight = null; lead = null; exploded.to = 0; effects = []; camera.follow = null;
    Object.assign(camera.to, {yaw: home[0], pitch: home[1], zoom: 1, target: centre.slice()});
    for (const part of parts) {
      part.toneTo = TONES[part.def.tone]; part.tintTo = [part.surface[0], part.surface[1], part.surface[2], 0];
      part.scaleTo = [1, 1, 1]; part.shiftTo = [0, 0, 0]; part.fadeTo = 1; part.grounded = false; part.hold = false;
      part.cut = part.def.cut; part.openTo = part.def.cut ? 1 : 0;
    }
  }

  const named = names => {
    const found = new Set();
    for (const name of names) {
      if (name.endsWith('*')) {for (const part of parts) if (part.def.id.startsWith(name.slice(0, -1))) found.add(part);}
      else if (byId.has(name)) found.add(byId.get(name));
    }
    return found;
  };
  function perform(act, instant) {
    switch (act.op) {
      case 'show': {
        const chosen = named(act.parts);
        highlight = chosen.size ? chosen : null;
        lead = chosen.size && act.label ? {part: [...chosen][0], text: act.label} : null;
        break;
      }
      case 'view': {
        camera.follow = null;
        for (const part of parts) part.hold = false;
        if (act.to === 'near') {
          const part = byId.get(act.part);
          if (part && part.parent) {
            // A place on a globe: the globe turns its place to the viewer and stops turning by itself.
            const out = unit(sub(modelOf(part).at, modelOf(part.parent).at));
            part.parent.hold = true;
            Object.assign(camera.to, {yaw: Math.atan2(out[0], out[2]), pitch: clamp(Math.asin(clamp(out[1], -1, 1)), -0.4, 1.2),
              zoom: 1.5, target: modelOf(part.parent).at.slice()});
          } else if (part) {
            camera.follow = part;
            Object.assign(camera.to, {target: add(part.body.at, part.shift), zoom: clamp(radius / (part.body.reach * 2.6), 1, 5)});
          }
        } else {
          const [yaw, pitch] = act.to === 'iso' ? home : flatScene && act.to === 'front' ? [0, 0] : VIEWS[act.to];
          Object.assign(camera.to, {yaw, pitch, zoom: 1, target: centre.slice()});
        }
        break;
      }
      case 'explode': exploded.to = act.on ? 1 : 0; break;
      case 'change': {
        for (const part of named([act.part])) {
          highlight?.add(part);
          if (act.tone) {part.toneTo = TONES[act.tone]; part.tintTo = [...linear(TONES[act.tone].map(value => value * 0.94)), 1];}
          if (act.rgb) part.tintTo = [...linear(act.rgb), 1];
          if (act.scale) {part.scaleTo = act.scale; part.grounded = act.grounded;}
          if (act.move) part.shiftTo = act.move;
          if (act.fade != null) part.fadeTo = act.fade;
          if (act.cut !== undefined) {
            if (act.cut) {part.cut = act.cut; part.openTo = 1;} else part.openTo = 0;
          }
        }
        break;
      }
      case 'fx': {
        for (const part of named([act.part])) {
          highlight?.add(part);
          // An effect is movement: without the stage's release, and for a step that is already past, there is none.
          if (FX[act.kind] && !instant) effects.push({kind: act.kind, part, born: clock, spec: FX[act.kind]});
        }
        break;
      }
    }
  }
  /**
   * What every effect is made of. `life` seconds per round, `loops` rounds. A particle starts somewhere in the part
   * (`area`: how much of its footprint, `from`: bottom -1 … top 1), flies outwards (`out`, in part sizes) and rises
   * or falls (`rise`); `grow`: how its size changes on the way.
   */
  const FX = {
    burst: {tone: 'amber', count: 110, life: 1.2, loops: 1, area: 0.1, from: 0, out: 3.2, rise: -0.4, size: 0.07, grow: 0.4},
    sparks: {tone: 'amber', count: 40, life: 0.8, loops: 4, area: 0.2, from: 0.5, out: 1.6, rise: -1.4, size: 0.035, grow: -0.5},
    flash: {tone: 'white', count: 1, life: 0.55, loops: 1, area: 0, from: 0, out: 0, rise: 0, size: 2.6, grow: 0.8},
    wave: {tone: 'cyan', count: 72, life: 1.3, loops: 3, area: 0, from: 0, out: 3.0, rise: 0, size: 0.04, grow: 0, ring: true},
    flame: {tone: 'amber', count: 46, life: 0.8, loops: 9, area: 0.55, from: 0.2, out: 0.15, rise: 1.5, size: 0.13, grow: -0.7},
    smoke: {tone: 'white', count: 30, life: 2.6, loops: 3, area: 0.5, from: 1, out: 0.5, rise: 1.9, size: 0.16, grow: 1.6, dim: 0.3},
    steam: {tone: 'white', count: 26, life: 2.0, loops: 4, area: 0.6, from: 1, out: 0.3, rise: 1.3, size: 0.12, grow: 1.4, dim: 0.34},
    bubbles: {tone: 'cyan', count: 34, life: 1.5, loops: 5, area: 0.8, from: -0.9, out: 0.05, rise: 1.8, size: 0.045, grow: 0.3},
  };

  /** What each part is to look like now: solid, or the glass ghost of itself while something else is being shown. */
  function targets() {
    for (const part of parts) {
      const native = part.def.look === 'ghost', wire = part.def.look === 'wire';
      const marked = !!highlight && highlight.has(part), dimmed = !!highlight && !marked;
      const base = native ? 0.28 : wire ? 0.55 : 0.7;
      part.glowTo = (highlight ? (marked ? 1.15 : 0.16) : base) * part.fadeTo;
      part.ghostTo = native || dimmed ? 1 : 0;
      part.markTo = marked && !native ? 1 : 0;
    }
  }
  /** Moves every value towards its goal. @return true while something is still on its way. */
  function step(dt, instant) {
    let busy = false;
    const ease = (now, to, rate) => {
      if (instant || Math.abs(to - now) < 1e-3) return to;
      busy = true;
      return now + (to - now) * (1 - Math.exp(-dt * rate));
    };
    targets();
    for (const part of parts) {
      part.glow = ease(part.glow, part.glowTo, 7); part.fade = ease(part.fade, part.fadeTo, 5);
      part.ghost = ease(part.ghost, part.ghostTo, 6); part.mark = ease(part.mark, part.markTo, 6); part.open = ease(part.open, part.openTo, 2.6);
      for (let k = 0; k < 3; k++) {
        part.tone[k] = ease(part.tone[k], part.toneTo[k], 4); part.shift[k] = ease(part.shift[k], part.shiftTo[k], 3.5);
        part.scale[k] = ease(part.scale[k], part.scaleTo[k], 4);
      }
      for (let k = 0; k < 4; k++) part.tint[k] = ease(part.tint[k], part.tintTo[k], 4);
    }
    exploded.now = ease(exploded.now, exploded.to, 3.2);
    if (camera.follow) camera.to.target = modelOf(camera.follow).at.slice();
    camera.zoom = ease(camera.zoom, camera.to.zoom, 3.4); camera.pitch = ease(camera.pitch, camera.to.pitch, 3.4);
    let turn = camera.to.yaw - camera.yaw;
    turn -= Math.round(turn / TAU) * TAU;                    // the short way round
    if (instant || Math.abs(turn) < 1e-3) {camera.yaw = camera.to.yaw;}
    else {busy = true; camera.yaw += turn * (1 - Math.exp(-dt * 3.4));}
    for (let k = 0; k < 3; k++) camera.target[k] = ease(camera.target[k], camera.to.target[k], 3.4);
    if (reveal.now < reveal.to) {
      reveal.now = instant ? reveal.to : Math.min(reveal.to, reveal.now + dt / drawDur);
      busy = busy || reveal.now < reveal.to;
    }
    return busy;
  }
  const alive = () => moves() && (speaking || clock < motionUntil);
  function animate(dt) {
    if (!alive()) return false;
    let any = false;
    for (const part of parts) {
      if (part.around) {part.circled += part.def.orbit.rate * TAU * dt; any = true;}
      if (highlight && !highlight.has(part)) continue;
      if (part.def.spin && !part.hold && !(part.cut && part.openTo > 0)) {part.angle += part.def.spin.rate * TAU * dt; any = true;}
      if (part.def.swing || part.def.pulse || part.def.flow) {part.phase += dt; any = true;}
      if (part.def.skin === 'sun' || part.def.skin === 'earth' || part.def.skin === 'lava') any = true;
    }
    return any;
  }

  /** Where a part stands right now. Asked many times per picture, worked out once. */
  function modelOf(part) {
    if (part.stamp === stamp && part.placed) return part.placed;
    const def = part.def, body = part.body;
    const beat = def.pulse ? 1 + 0.06 * Math.sin(part.phase * 1.2 * TAU) : 1, scale = mul(part.scale, beat);
    part.stamp = stamp;
    part.placed = part.placed || {matrix: mat.place(body.at, [0, 0, 0], 1), at: body.at.slice(), turn: [0, 0, 0], scale: [1, 1, 1]};
    if (part.parent) {
      const base = modelOf(part.parent), matrix = mat.multiply(base.matrix, mat.place(add(part.local, part.shift), [0, 0, 0], scale));
      part.placed = {matrix, at: mat.point(matrix, [0, 0, 0]).slice(0, 3), turn: [0, 0, 0], scale, under: base, offset: add(part.local, part.shift)};
      return part.placed;
    }
    const turn = [0, 0, 0];
    if (def.spin) turn[axisIndex(def.spin.axis)] = part.angle;
    let at = body.at;
    if (part.around) {
      const from = sub(body.at, part.around.body.at), c = Math.cos(part.circled), s = Math.sin(part.circled), tilt = def.orbit.tilt;
      const flatWay = [from[0] * c + from[2] * s, from[1], -from[0] * s + from[2] * c];
      at = add(modelOf(part.around).at, [flatWay[0], flatWay[1] * Math.cos(tilt) - flatWay[2] * Math.sin(tilt), flatWay[1] * Math.sin(tilt) + flatWay[2] * Math.cos(tilt)]);
    }
    at = add(at, part.shift);
    if (def.swing) at = add(at, mul(axisVector(def.swing.axis),
      (def.swing.span || body.reach * 0.3) * Math.sin(part.phase * def.swing.rate * TAU)));
    if (exploded.now > 0) {
      const away = sub(body.at, centre), distance = len(away);
      at = add(at, mul(distance > radius * 0.02 ? away : [0, radius * 0.2, 0], exploded.now * 0.85));
    }
    // What grows upwards keeps standing where it stood.
    if (part.grounded) at = add(at, [0, (part.scale[1] - 1) * -body.low[1], 0]);
    part.placed = {matrix: mat.place(at, turn, scale), at, turn, scale};
    return part.placed;
  }
  /** A place or a way on a ball whose spot was cut away with the wedge. */
  function cutAway(part) {
    const ball = part.parent;
    if (!ball || !ball.cut || ball.cut.mode !== 'wedge' || ball.open < 0.5) return false;
    const angle = Math.atan2(dot(part.local, ball.e2), dot(part.local, ball.e1)) - ball.wedgeAt;
    return Math.abs(angle - Math.round(angle / TAU) * TAU) < ball.cut.half;
  }
  /** A point of the room as the part itself sees it (for the cut faces). */
  function seenBy(placed, p) {
    if (placed.under) return sub(seenBy(placed.under, p), placed.offset).map((value, k) => value / placed.scale[k]);
    const turned = mat.back(mat.place([0, 0, 0], placed.turn, 1), sub(p, placed.at));
    return turned.map((value, k) => value / placed.scale[k]);
  }
  function eyeAndMatrices() {
    const aspect = viewport[0] / Math.max(1, viewport[1]);
    const sway = speaking && level() === 'full' ? Math.sin(clock * 0.45) * (flatScene ? 0.05 : 0.16) : 0;
    const yaw = camera.yaw + sway, pitch = clamp(camera.pitch, -1.45, 1.5);
    const back = [Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)];
    let right = cross([0, 1, 0], back);
    right = len(right) < 1e-6 ? [1, 0, 0] : unit(right);
    const up = cross(back, right);
    // As near as the scene's box allows from this side: every corner stays inside the picture, taken apart or not.
    const grow = 1 + exploded.now * 0.85, tanV = Math.tan(FOV / 2) * 0.86, tanH = Math.tan(FOV / 2) * aspect * 0.9;
    let distance = radius * 0.2;
    for (let corner = 0; corner < 8; corner++) {
      const c = [half[0] * (corner & 1 ? 1 : -1) * grow, half[1] * (corner & 2 ? 1 : -1) * grow, half[2] * (corner & 4 ? 1 : -1) * grow];
      const depth = dot(c, back);
      distance = Math.max(distance, depth + Math.abs(dot(c, right)) / tanH, depth + Math.abs(dot(c, up)) / tanV);
    }
    // Looking at one part moves the eye's aim; the distance stays that of the whole, divided by the zoom.
    distance /= camera.zoom;
    const eye = add(camera.target, mul(back, distance));
    const view = mat.lookAt(eye, camera.target), reach = radius * grow * 2.2;
    const projection = mat.perspective(FOV, aspect, Math.max(distance - reach, distance * 0.03), distance + (stars ? radius * 9 : reach));
    return {eye, right, up, back, viewProjection: mat.multiply(projection, view)};
  }

  function particles() {
    const out = [];
    if (alive()) for (const part of parts) {
      if (!part.def.flow || !part.body.path || (highlight && !highlight.has(part))) continue;
      const path = part.body.path, lengths = [], matrix = modelOf(part).matrix;
      let total = 0;
      for (let i = 0; i < path.length - 1; i++) {lengths.push(len(sub(path[i + 1], path[i]))); total += lengths[i];}
      const count = clamp(Math.round(total / radius * 9), 4, 18);
      const bead = part.tone.map(value => value * 0.5 + 0.5);
      for (let i = 0; i < count; i++) {
        let along = ((i / count + part.phase * part.def.flow * 0.35) % 1 + 1) % 1 * total, segment = 0;
        while (segment < lengths.length - 1 && along > lengths[segment]) along -= lengths[segment++];
        const p = add(path[segment], mul(sub(path[segment + 1], path[segment]), along / Math.max(lengths[segment], 1e-6)));
        out.push(...mat.point(matrix, p).slice(0, 3), ...bead, 0.85 * part.fade, Math.max(part.def.radius * 3.2, radius * 0.022));
      }
    }
    effects = effects.filter(effect => clock - effect.born < effect.spec.life * effect.spec.loops);
    for (const effect of effects) {
      const spec = effect.spec, body = effect.part.body, origin = modelOf(effect.part).at, scale = effect.part.scale;
      const reach = Math.max(body.reach * Math.max(...scale), radius * 0.1);
      const wide = [0, 1, 2].map(k => (body.high[k] - body.low[k]) / 2 * scale[k]);
      const age = clock - effect.born, cycle = (age % spec.life) / spec.life;
      // The last round fades out, so nothing vanishes at once.
      const ending = Math.min(1, (spec.life * spec.loops - age) / spec.life * 1.5);
      for (let i = 0; i < spec.count; i++) {
        const t = spec.loops > 1 && !spec.ring ? (cycle + scatter(i, 7)) % 1 : cycle;
        const turn = spec.ring ? i / spec.count * TAU : scatter(i, 1) * TAU;
        const tilt = spec.ring ? Math.PI / 2 : Math.acos(1 - 2 * scatter(i, 2)), far = Math.sqrt(scatter(i, 4)) * spec.area;
        const start = [Math.cos(scatter(i, 5) * TAU) * wide[0] * far, wide[1] * spec.from, Math.sin(scatter(i, 5) * TAU) * wide[2] * far];
        const away = spec.out * reach * t * (spec.ring ? 1 : 0.4 + 0.6 * scatter(i, 3));
        const direction = [Math.sin(tilt) * Math.cos(turn), spec.ring ? 0 : Math.cos(tilt), Math.sin(tilt) * Math.sin(turn)];
        const lift = spec.rise >= 0 ? spec.rise * reach * t : spec.rise * reach * t * t;
        const p = add(origin, add(start, add(mul(direction, away), [0, lift, 0])));
        const strength = Math.sin(Math.min(1, t * 6) * Math.PI / 2) * (1 - t) * (spec.dim || 1) * ending;
        out.push(...p, ...TONES[spec.tone], strength, radius * spec.size * Math.max(0.15, 1 + spec.grow * t));
      }
    }
    return out;
  }
  /** The soft lights (and the shadow on the ground) as squares that face the viewer. */
  function glares(placed, right, up) {
    const lights = [], shadow = [], pool = [];
    const square = (out, at, a, b, colour, fall = 0, span = 1) => {
      for (const [x, y] of [[-1, -1], [1, -1], [1, 1], [-1, -1], [1, 1], [-1, 1]])
        out.push(...add(at, add(mul(a, x * span), mul(b, y * span))), x * span, y * span, ...colour, fall);
    };
    for (const {part, at, matrix} of placed) {
      if (part.ghost > 0.5 || part.fade < 0.3 || !part.lit) continue;
      // What lies inside another body does not shine through it.
      if (exploded.now < 0.3 && part.inside.some(other => other.ghost < 0.5 && other.fade > 0.5)) continue;
      const grown = Math.max(...part.scale), reach = part.body.reach * grown, shown = (1 - part.ghost) * part.fade * (reveal.now >= 1 ? 1 : 0);
      if (!shown) continue;
      if (part.def.skin === 'sun') square(lights, at, mul(right, reach), mul(up, reach), [1.0, 0.50, 0.14, 1.1 * shown], 2.6, GLARE_REACH);
      else if (part.def.skin === 'earth') square(lights, at, mul(right, reach), mul(up, reach), [0.22, 0.50, 1.0, 0.85 * shown], 14, GLARE_REACH);
      else if (part.def.skin === 'lava') square(lights, at, mul(right, reach), mul(up, reach), [1.0, 0.45, 0.1, 0.4 * shown], 4, GLARE_REACH);
      else for (const lamp of part.body.lamps) {
        const spot = mat.point(matrix, lamp.at).slice(0, 3), size = lamp.reach * grown;
        square(lights, spot, mul(right, size * 1.9), mul(up, size * 1.9), [...part.tint.slice(0, 3).map(value => Math.sqrt(value)), 0.55 * shown], -2.4, 1);
      }
    }
    if (!flatScene && !floating && reveal.now >= 1) {
      let low = [Infinity, Infinity], high = [-Infinity, -Infinity], weight = 0;
      for (const {part, at} of placed) {
        if (!part.lit || part.glass) continue;
        const solid = (1 - part.ghost * 0.75) * part.fade;
        weight = Math.max(weight, solid);
        low = [Math.min(low[0], at[0] + part.body.low[0] * part.scale[0]), Math.min(low[1], at[2] + part.body.low[2] * part.scale[2])];
        high = [Math.max(high[0], at[0] + part.body.high[0] * part.scale[0]), Math.max(high[1], at[2] + part.body.high[2] * part.scale[2])];
      }
      pool.push(...[[-1, -1], [1, -1], [1, 1], [-1, -1], [1, 1], [-1, 1]].flatMap(([x, y]) =>
        [centre[0] + x * radius * 1.25, lowest - radius * 0.02, centre[2] + y * radius * 1.25, x, y, 0.30, 0.78, 1.0, 0.13, 0]));
      if (weight > 0.05 && Number.isFinite(low[0])) {
        const middle = [(low[0] + high[0]) / 2, lowest - radius * 0.012, (low[1] + high[1]) / 2];
        square(shadow, middle, [(high[0] - low[0]) / 2 / 0.62 + radius * 0.02, 0, 0], [0, 0, (high[1] - low[1]) / 2 / 0.62 + radius * 0.02], [0, 0, 0, 0.5 * weight]);
      }
    }
    return {lights, shadow, pool};
  }

  function draw() {
    stats.frames++; stamp++;
    const {eye, right, up, back, viewProjection} = eyeAndMatrices();
    const line = reveal.now >= 1 ? [1e9, 1] : [lowest + (highest - lowest) * 1.02 * reveal.now, (highest - lowest) * 0.08 + 1e-6];
    const frontLen = reveal.now >= 1 ? Infinity : reveal.now * drawTotal;
    const placed = parts.map(part => ({part, ...modelOf(part)}));
    if (gl && !lost) {
      gl.viewport(0, 0, canvas.width, canvas.height);
      gl.depthMask(true); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT | gl.STENCIL_BUFFER_BIT);
      // Only the arrays of the program in use stay switched on (another program's array may point at a freed buffer).
      const use = (prog, attributes) => {
        gl.useProgram(prog.made);
        const wanted = new Set();
        for (const [name, size, stride, offset] of attributes) {
          const at = prog.attributes[name];
          if (at == null || at < 0) continue;
          wanted.add(at); enabled.add(at);
          gl.enableVertexAttribArray(at); gl.vertexAttribPointer(at, size, gl.FLOAT, false, stride, offset);
        }
        for (const at of [...enabled]) if (!wanted.has(at)) {gl.disableVertexAttribArray(at); enabled.delete(at);}
      };
      const time = moves() ? clock : 0;
      const face = programs.face, edge = programs.edge;
      const lights = [unit(add(add(mul(right, -0.55), mul(up, 0.75)), mul(back, 0.5))), unit(add(add(mul(right, 0.8), mul(up, 0.15)), mul(back, 0.45))),
        unit(add(add(mul(right, 0.3), mul(up, 0.5)), mul(back, -0.85)))];
      for (const solid of new Set([programs.solid, programs.carve])) {
        gl.useProgram(solid.made);
        gl.uniform3fv(solid.uniforms.u_eye, eye);
        gl.uniform3fv(solid.uniforms.u_l1, lights[0]); gl.uniform3fv(solid.uniforms.u_l2, lights[1]); gl.uniform3fv(solid.uniforms.u_l3, lights[2]);
        gl.uniform1f(solid.uniforms.u_scan, 70 / radius); gl.uniform1f(solid.uniforms.u_time, time);
        gl.uniform2fv(solid.uniforms.u_reveal, line); gl.uniform1i(solid.uniforms.u_map, 0);
      }
      gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, map);
      let carved = 0;
      const lit = (entry, firm) => {
        const {part, matrix} = entry;
        const cut = part.cut && part.open > 0.002 ? part.cut : null;
        const solid = cut && cut.solid ? programs.carve : programs.solid, full = mat.multiply(viewProjection, matrix);
        gl.bindBuffer(gl.ARRAY_BUFFER, part.faceBuffer);
        use(solid, [['a_pos', 3, STRIDE, 0], ['a_nrm', 3, STRIDE, 12], ['a_col', 3, STRIDE, 24], ['a_mat', 3, STRIDE, 36]]);
        gl.uniformMatrix4fv(solid.uniforms.u_model, false, matrix); gl.uniformMatrix4fv(solid.uniforms.u_mvp, false, full);
        // While the scene is being drawn, each body's fill floods up from its base just behind the pen that traced it.
        if (reveal.now >= 1 || part.drawStart == null) gl.uniform2f(solid.uniforms.u_reveal, 1e9, 1);
        else {
          const lf = frontLen - part.drawStart, fillP = clamp((lf - part.drawLen * 0.5) / Math.max(part.drawLen * 0.5, 1e-4), 0, 1);
          const lo = entry.at[1] - part.body.reach, hi = entry.at[1] + part.body.reach;
          gl.uniform2f(solid.uniforms.u_reveal, lo + (hi - lo) * 1.08 * fillP, part.body.reach * 0.2 + 1e-6);
        }
        gl.uniform3fv(solid.uniforms.u_tone, part.tone); gl.uniform4fv(solid.uniforms.u_tint, part.tint);
        gl.uniform1f(solid.uniforms.u_ghost, part.ghost); gl.uniform1f(solid.uniforms.u_glow, part.glow * 0.55);
        gl.uniform1f(solid.uniforms.u_fade, part.fade); gl.uniform1f(solid.uniforms.u_mark, part.mark * (moves() ? 0.75 + 0.25 * Math.sin(clock * 3.2) : 1));
        gl.uniform1f(solid.uniforms.u_skin, part.def.skin ? SKINS[part.def.skin] : 0);
        gl.uniform1f(solid.uniforms.u_glass, part.glass ? 1 : 0); gl.uniform1f(solid.uniforms.u_reach, part.body.reach);
        if (!cut) gl.uniform4f(solid.uniforms.u_cut, 0, 0, 0, 0);
        else {
          gl.uniformMatrix4fv(solid.uniforms.u_fmodel, false, matrix); gl.uniformMatrix4fv(solid.uniforms.u_fmvp, false, full);
          // Of bodies that lie inside each other and are cut alike, the cut face of the inner one is the one to see.
          gl.uniform1f(solid.uniforms.u_bias, 0.004 * (1 - clamp(part.body.reach / radius, 0, 1)));
          gl.uniform3fv(solid.uniforms.u_eyeLocal, seenBy(entry, eye));
          gl.uniform3fv(solid.uniforms.u_cap, part.tint[3] > 0.5 ? part.tint.slice(0, 3) : part.surface);
          gl.uniform1f(solid.uniforms.u_capGlow, part.def.mat === 'glow' ? 1 : 0);
          if (cut.mode === 'wedge' && part.turned) {
            gl.uniform3fv(solid.uniforms.u_e1, part.e1); gl.uniform3fv(solid.uniforms.u_e2, part.e2);
            // The wedge stays where the viewer looks in, however far the body has turned by itself.
            const turned = part.def.spin && part.def.spin.axis === part.def.axis ? part.angle : 0;
            gl.uniform4f(solid.uniforms.u_cut, 1, part.wedgeAt - turned, cut.half * part.open, cut.solid ? 1 : 0);
          } else {
            const k = cut.mode === 'plane' ? axisIndex(cut.axis) : 0, share = cut.mode === 'plane' ? cut.share : 0;
            const goal = share >= 0 ? part.body.high[k] * share : -part.body.low[k] * share;
            gl.uniform3fv(solid.uniforms.u_e1, axisVector(k === 0 ? 'x' : k === 2 ? 'z' : 'y')); gl.uniform3f(solid.uniforms.u_e2, 0, 0, 0);
            gl.uniform4f(solid.uniforms.u_cut, 2, mix(part.body.high[k] * 1.02, goal, part.open), 0, cut.solid ? 1 : 0);
          }
        }
        if (!(firm && cut && cut.solid && solid !== programs.solid)) {gl.drawArrays(gl.TRIANGLES, 0, part.faceCount); return;}
        // A body cut open, in two steps: first what is left of its outside, which also notes where it stands;
        // then its cut faces, only where no outside of the same body lies before them.
        const mark = carved++ % 255 + 1;
        gl.enable(gl.CULL_FACE); gl.enable(gl.STENCIL_TEST);
        gl.cullFace(gl.BACK); gl.stencilFunc(gl.ALWAYS, mark, 0xff); gl.stencilOp(gl.KEEP, gl.REPLACE, gl.REPLACE);
        gl.drawArrays(gl.TRIANGLES, 0, part.faceCount);
        gl.cullFace(gl.FRONT); gl.stencilFunc(gl.NOTEQUAL, mark, 0xff); gl.stencilOp(gl.KEEP, gl.KEEP, gl.KEEP);
        gl.drawArrays(gl.TRIANGLES, 0, part.faceCount);
        gl.disable(gl.CULL_FACE); gl.disable(gl.STENCIL_TEST);
      };
      const visible = placed.filter(({part}) => part.lit && part.faceCount && part.fade > 0.01 && (part.ghost < 0.999 || part.glow > 0.02) && !cutAway(part));
      const opaque = visible.filter(({part}) => part.ghost < 0.01 && part.fade > 0.99 && !part.glass);
      const sheer = visible.filter(entry => !opaque.includes(entry))
        .map(entry => ({...entry, far: len(sub(entry.at, eye))})).sort((a, b) => b.far - a.far);
      gl.disable(gl.BLEND);
      for (const entry of opaque) lit(entry, true);
      gl.enable(gl.BLEND); gl.depthMask(false);
      const {lights: halos, shadow, pool} = glares(placed, right, up);
      const squares = (data, shade) => {
        if (!data.length) return;
        const prog = programs.glare;
        gl.bindBuffer(gl.ARRAY_BUFFER, glareBuffer); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(data), gl.DYNAMIC_DRAW);
        use(prog, [['a_pos', 3, 40, 0], ['a_uv', 2, 40, 12], ['a_col', 4, 40, 20], ['a_fall', 1, 40, 36]]);
        gl.uniformMatrix4fv(prog.uniforms.u_mvp, false, viewProjection); gl.uniform1f(prog.uniforms.u_shadow, shade);
        gl.drawArrays(gl.TRIANGLES, 0, data.length / 10);
      };
      const dots = data => {
        if (!data.length) return;
        const prog = programs.point;
        gl.bindBuffer(gl.ARRAY_BUFFER, pointBuffer); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(data), gl.DYNAMIC_DRAW);
        use(prog, [['a_pos', 3, 32, 0], ['a_color', 3, 32, 12], ['a_look', 2, 32, 24]]);
        gl.uniformMatrix4fv(prog.uniforms.u_mvp, false, viewProjection);
        gl.uniform1f(prog.uniforms.u_px, viewport[1] / (2 * Math.tan(FOV / 2)));
        gl.drawArrays(gl.POINTS, 0, data.length / 8);
      };
      gl.blendFunc(gl.ONE, gl.ONE);
      squares(pool, -1);
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      squares(shadow, 1);
      gl.blendFunc(gl.ONE, gl.ONE);
      if (stars && reveal.now >= 1) dots(stars);
      // Lines take the brighter of line and background where the device can: crossing lines do not pile up to white.
      gl.useProgram(edge.made);
      gl.uniform2f(edge.uniforms.u_view, viewport[0] / 2, viewport[1] / 2); gl.uniform2f(edge.uniforms.u_reveal, 1e9, 1);
      const edges = (item, matrix, tone, alpha, width, soft = 0, front = 1e9, band = 1, ink = 0) => {
        if (!item.edgeCount) return;
        gl.uniform1f(edge.uniforms.u_halo, soft);
        gl.uniform1f(edge.uniforms.u_front, front); gl.uniform1f(edge.uniforms.u_band, band); gl.uniform1f(edge.uniforms.u_ink, ink);
        gl.bindBuffer(gl.ARRAY_BUFFER, item.edgeBuffer);
        use(edge, [['a_pos', 3, 40, 0], ['a_other', 3, 40, 12], ['a_side', 3, 40, 24], ['a_cum', 1, 40, 36]]);
        gl.uniformMatrix4fv(edge.uniforms.u_model, false, matrix);
        gl.uniformMatrix4fv(edge.uniforms.u_mvp, false, mat.multiply(viewProjection, matrix));
        gl.uniform3fv(edge.uniforms.u_color, tone); gl.uniform1f(edge.uniforms.u_alpha, alpha);
        gl.uniform1f(edge.uniforms.u_width, width * pixel);
        gl.drawArrays(gl.TRIANGLES, 0, item.edgeCount);
      };
      if (brightest) gl.blendEquation(brightest.MAX_EXT);
      edges(floor, mat.identity(), TONES.cyan, flatScene ? 0.1 : floating ? 0.16 : 0.22, flatScene ? 0.8 : 1.1);
      if (brightest) gl.blendEquation(gl.FUNC_ADD);
      // What is see-through, from the back to the front: ghosts, glass, bodies on their way from one to the other.
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      for (const entry of sheer) lit(entry, false);
      gl.blendFunc(gl.ONE, gl.ONE);
      gl.useProgram(face.made);
      gl.uniform3fv(face.uniforms.u_eye, eye); gl.uniform1f(face.uniforms.u_scan, 70 / radius);
      gl.uniform1f(face.uniforms.u_time, time); gl.uniform2fv(face.uniforms.u_reveal, line);
      for (const {part, matrix} of placed) {
        if (!part.faceCount || !(part.sheet || part.holo) || part.def.look === 'wire' || part.glow < 0.02) continue;
        gl.bindBuffer(gl.ARRAY_BUFFER, part.faceBuffer);
        use(face, [['a_pos', 3, STRIDE, 0], ['a_nrm', 3, STRIDE, 12]]);
        gl.uniformMatrix4fv(face.uniforms.u_model, false, matrix);
        gl.uniformMatrix4fv(face.uniforms.u_mvp, false, mat.multiply(viewProjection, matrix));
        gl.uniform3fv(face.uniforms.u_color, part.tone);
        gl.uniform1f(face.uniforms.u_alpha, part.glow * (part.def.look === 'ghost' ? 0.35 : 0.62));
        // A flat sheet is a tinted pane; a body of light only adds light and never darkens what is behind it.
        gl.uniform2f(face.uniforms.u_sheet, part.sheet ? 0.5 : 0.16, part.sheet ? 0.85 : 0);
        gl.drawArrays(gl.TRIANGLES, 0, part.faceCount);
      }
      gl.useProgram(edge.made);
      if (brightest) gl.blendEquation(brightest.MAX_EXT);
      const halo = level() === 'full';
      for (const {part, matrix} of placed) {
        const lf = frontLen - (part.drawStart || 0);
        // While drawing, a solid body shows the outline being traced (the ink), which fades once its fill floods in.
        const tracing = reveal.now < 1 && part.fade > 0.25 && lf >= 0;
        const base = part.glow * (part.lit ? part.ghost : 1);
        // A solid body has no drawn edges once settled; they come with its ghost.
        const drawn = tracing ? Math.max(base, 0.9 * part.fade) : base;
        if (drawn < 0.02) continue;
        const front = reveal.now >= 1 ? 1e9 : lf;
        const bandL = Math.max((part.drawLen || 1) * 0.07, radius * 0.02);
        const marked = highlight?.has(part), strength = Math.min(1, drawn * (part.def.look === 'ghost' ? 0.55 : 0.95));
        // The light around a line: the same line once more, wide and faint (no blur filter anywhere).
        if (halo && drawn > 0.3) edges(part, matrix, part.tone, strength * (marked ? 0.5 : 0.26), marked ? 7 : 4.5, 1, front, bandL, 0);
        edges(part, matrix, part.tone, strength, marked ? 1.9 : 1.25, 0, front, bandL, tracing ? 1 : 0);
      }
      if (brightest) gl.blendEquation(gl.FUNC_ADD);
      squares(halos, 0);
      dots(particles());
      // The pen tip: a bright point on the stroke the draughtsman is tracing just now.
      if (reveal.now < 1) {
        for (const {part, matrix} of placed) {
          if (part.drawStart == null || part.fade < 0.25) continue;
          const lf = frontLen - part.drawStart;
          if (lf < 0 || lf > part.drawLen) continue;
          const spot = penAt(part, lf);
          if (spot) {const w = mat.point(matrix, spot);
            dots([w[0], w[1], w[2], 0.7, 0.82, 0.95, 0.7, radius * 0.3, w[0], w[1], w[2], 1.0, 0.96, 0.78, 1.5, radius * 0.13]);}
          break;
        }
      }
      gl.depthMask(true);
    } else if (flat) drawFlat(placed, viewProjection);
    placeLabels(placed, viewProjection, right);
  }
  /** Without WebGL: the same hologram as a line drawing. */
  function drawFlat(placed, viewProjection) {
    flat.setTransform(1, 0, 0, 1, 0, 0); flat.clearRect(0, 0, canvas.width, canvas.height);
    flat.globalCompositeOperation = 'lighter'; flat.lineCap = 'round';
    const strokes = (item, matrix, tone, alpha, width) => {
      const full = mat.multiply(viewProjection, matrix), edges = item.body.edges;
      flat.strokeStyle = `rgba(${tone.map(value => Math.round(value * 255)).join(',')},${clamp(alpha, 0, 1).toFixed(3)})`;
      flat.lineWidth = width * pixel; flat.beginPath();
      for (let i = 0; i < edges.length; i += 6) {
        const a = mat.point(full, [edges[i], edges[i + 1], edges[i + 2]]), b = mat.point(full, [edges[i + 3], edges[i + 4], edges[i + 5]]);
        if (a[3] <= 0 || b[3] <= 0) continue;
        flat.moveTo((a[0] / a[3] + 1) / 2 * canvas.width, (1 - a[1] / a[3]) / 2 * canvas.height);
        flat.lineTo((b[0] / b[3] + 1) / 2 * canvas.width, (1 - b[1] / b[3]) / 2 * canvas.height);
      }
      flat.stroke();
    };
    strokes(floor, mat.identity(), TONES.cyan, flatScene ? 0.14 : 0.3, 1.1);
    for (const {part, matrix} of placed) if (part.glow >= 0.02) strokes(part, matrix, part.tone, part.glow, highlight?.has(part) ? 2 : 1.3);
  }

  function project(viewProjection, p) {
    const c = mat.point(viewProjection, p);
    return c[3] > 0 ? [(c[0] / c[3] + 1) / 2 * viewport[0] / pixel, (1 - c[1] / c[3]) / 2 * viewport[1] / pixel, c[3]] : null;
  }
  function placeLabels(placed, viewProjection, right) {
    const width = viewport[0] / pixel, height = viewport[1] / pixel;
    const labelled = parts.filter(part => part.label).length;
    const wanted = [];
    for (const {part, at} of placed) {
      if (!part.label) continue;
      const measure = part.def.shape === 'measure';
      const hidden = !highlight && part.inside.some(other => other.ghost < 0.5 && other.fade > 0.5 && !other.glass && other.open < 0.5);
      const show = reveal.now >= 1 && part.fade > 0.2 && !hidden && !cutAway(part) && (measure || (highlight ? highlight.has(part) : labelled <= MAX_LABELS));
      let spot = measure || part.attached ? at : add(at, [0, part.body.high[1] * part.scale[1], 0]);
      if (show && part.inside.length && part.turned && part.cut && part.cut.mode === 'wedge' && part.open > 0.5) {
        // a layer of a ball: its name points at the face the cut laid bare
        const angle = part.wedgeAt + part.cut.half, k = axisIndex(part.def.axis), wide = part.body.high[k === 0 ? 1 : 0] * 0.86;
        spot = mat.point(modelOf(part).matrix, add(mul(part.e1, Math.cos(angle) * wide), mul(part.e2, Math.sin(angle) * wide))).slice(0, 3);
      }
      const anchor = show ? project(viewProjection, spot) : null;
      const said = lead && lead.part === part ? lead.text : part.def.label;
      if (part.label.textContent !== said) part.label.textContent = said;
      let beside = null;
      if (anchor && part.inside.length && exploded.now < 0.3) {
        const hull = part.inside.reduce((a, b) => (b.body.reach > a.body.reach ? b : a)), middle = modelOf(hull).at;
        const c = project(viewProjection, middle), rim = project(viewProjection, add(middle, mul(right, hull.body.reach * Math.max(...hull.scale))));
        if (c && rim) beside = {x: c[0], reach: Math.abs(rim[0] - c[0])};
      }
      if (anchor && wanted.length < MAX_LABELS + 3) wanted.push({part, measure, x: anchor[0], y: anchor[1], chars: said.length, beside});
      else if (part.label.dataset.shown !== 'false') {part.label.dataset.shown = 'false'; part.lead.dataset.shown = 'false';}
    }
    // A plate stands above its part and is tied to it by a line; plates make room for each other upwards.
    wanted.sort((a, b) => b.y - a.y);
    const taken = [];
    for (const entry of wanted) {
      const wide = Math.min(width * 0.46, entry.chars * 7.4 + 24), tall = 24;
      const aside = entry.measure ? 0 : clamp((entry.x - width / 2) * 0.3, -70, 70);
      let x = clamp(entry.x + aside, wide / 2 + 6, width - wide / 2 - 6), y = entry.measure ? entry.y : entry.y - 40;
      if (entry.beside) {
        const side = entry.x >= entry.beside.x ? 1 : -1, out = entry.beside.reach + 22 + wide / 2;
        const fits = way => entry.beside.x + way * out + wide / 2 <= width - 6 && entry.beside.x + way * out - wide / 2 >= 6;
        const way = fits(side) ? side : fits(-side) ? -side : 0;
        if (way) {x = entry.beside.x + way * out; y = entry.y;}
      }
      if (!entry.measure) for (let tries = 0; tries < 8; tries++) {
        const hit = taken.find(box => Math.abs(box.x - x) < (box.wide + wide) / 2 + 6 && Math.abs(box.y - y) < tall + 2);
        if (!hit) break;
        y = hit.y - tall - 4;
      }
      y = clamp(y, tall / 2 + 4, height - tall / 2 - 4);
      taken.push({x, y, wide});
      entry.part.label.style.transform = `translate(${x.toFixed(1)}px, ${y.toFixed(1)}px) translate(-50%, -50%)`;
      if (entry.part.label.dataset.shown !== 'true') entry.part.label.dataset.shown = 'true';
      const fromSide = entry.beside && Math.abs(entry.x - x) > wide / 2;
      const startX = fromSide ? x + Math.sign(entry.x - x) * wide / 2 : x, startY = fromSide ? y : y + tall / 2;
      const dx = entry.x - startX, dy = entry.y - startY, length = Math.hypot(dx, dy);
      if (entry.measure || length < 6) {if (entry.part.lead.dataset.shown !== 'false') entry.part.lead.dataset.shown = 'false';}
      else {
        entry.part.lead.style.transform = `translate(${startX.toFixed(1)}px, ${startY.toFixed(1)}px) rotate(${Math.atan2(dy, dx).toFixed(4)}rad) scaleX(${length.toFixed(1)})`;
        if (entry.part.lead.dataset.shown !== 'true') entry.part.lead.dataset.shown = 'true';
      }
    }
  }

  // ---- when to draw ------------------------------------------------------------------------------------------------
  function resize() {
    if (!canvas) return false;
    sizeDirty = false;
    const box = host.getBoundingClientRect();
    pixel = pixelRatio();
    const width = Math.max(1, Math.round(box.width * pixel)), height = Math.max(1, Math.round(box.height * pixel));
    if (canvas.width === width && canvas.height === height) return false;
    canvas.width = width; canvas.height = height; viewport = [width, height];
    return true;
  }
  function tick(time) {
    frame = 0;
    if (!scene || document.hidden) {lastTime = 0; return;}
    const still = !moves();
    // Half the frames are enough for everything but a transition in "full".
    if (!still && halfRate && (skip = !skip)) {frame = requestAnimationFrame(tick); return;}
    const seconds = time / 1000, dt = lastTime ? clamp(seconds - lastTime, 0, 0.1) : 0;
    lastTime = seconds; clock += dt; stamp++;
    const busy = step(dt, still), moving = animate(dt), flying = !still && effects.length > 0;
    if (still) effects = [];
    if (sizeDirty) resize();
    draw();
    const swaying = !still && speaking && level() === 'full';
    halfRate = level() === 'balanced' || (!busy && !flying && !drag);
    if (busy || moving || flying || drag || swaying) frame = requestAnimationFrame(tick);
    else lastTime = 0;
  }
  const wake = () => {if (!frame && scene && canvas) frame = requestAnimationFrame(tick);};
  const touch = () => {motionUntil = clock + MOTION_SECONDS; wake();};

  // ---- the owner's hand: turn, zoom, tap a part -----------------------------------------------------------------------
  function pointers() {
    const active = new Map();
    let pinch = 0;
    canvas.addEventListener('webglcontextlost', event => {event.preventDefault(); lost = true;});
    canvas.addEventListener('webglcontextrestored', () => {
      const wire = keepWire, acts = lastActs;
      lost = false; parts = []; floor = null; scene = null; signature = '';
      setup();
      if (wire) show(wire, acts);
    });
    canvas.addEventListener('pointerdown', event => {
      active.set(event.pointerId, [event.clientX, event.clientY]);
      canvas.setPointerCapture?.(event.pointerId);
      drag = {x: event.clientX, y: event.clientY, moved: 0};
      pinch = 0; touch();
    });
    canvas.addEventListener('pointermove', event => {
      if (!active.has(event.pointerId) || !drag) return;
      const before = active.get(event.pointerId);
      active.set(event.pointerId, [event.clientX, event.clientY]);
      if (active.size >= 2) {
        const [a, b] = [...active.values()], distance = Math.hypot(a[0] - b[0], a[1] - b[1]);
        if (pinch) camera.to.zoom = camera.zoom = clamp(camera.zoom * distance / pinch, 0.6, 6);
        pinch = distance; drag.moved = 99;
      } else {
        const dx = event.clientX - before[0], dy = event.clientY - before[1];
        drag.moved += Math.abs(dx) + Math.abs(dy);
        camera.to.yaw = camera.yaw = camera.yaw - dx * 0.008;
        camera.to.pitch = camera.pitch = clamp(camera.pitch + dy * 0.006, -0.4, 1.45);
      }
      touch();
    });
    const lift = event => {
      active.delete(event.pointerId);
      if (!drag || active.size) return;
      const tapped = drag.moved < 8 ? partAt(event.clientX, event.clientY) : null;
      drag = null; pinch = 0;
      if (tapped) {
        highlight = new Set([tapped]); lead = null; touch();
        pick?.(tapped.def.id, tapped.def.label || tapped.def.id);
      } else wake();
    };
    canvas.addEventListener('pointerup', lift);
    canvas.addEventListener('pointercancel', event => {active.delete(event.pointerId); if (!active.size) {drag = null; pinch = 0;}});
    canvas.addEventListener('wheel', event => {
      event.preventDefault();
      camera.to.zoom = clamp(camera.to.zoom * (event.deltaY < 0 ? 1.12 : 0.89), 0.6, 6); touch();
    }, {passive: false});
  }
  function partAt(clientX, clientY) {
    const box = canvas.getBoundingClientRect(), x = clientX - box.left, y = clientY - box.top;
    stamp++;
    const {eye, viewProjection} = eyeAndMatrices();
    let best = null, bestScore = Infinity;
    for (const part of parts) {
      if (part.glow < 0.02) continue;
      const {at} = modelOf(part), centrePoint = project(viewProjection, at);
      if (!centrePoint) continue;
      const side = unit(cross(sub(eye, at), [0, 1, 0]));
      const edgePoint = project(viewProjection, add(at, mul(side, part.body.reach * Math.max(...part.scale))));
      const reach = (edgePoint ? Math.hypot(edgePoint[0] - centrePoint[0], edgePoint[1] - centrePoint[1]) : 0) + 12;
      const distance = Math.hypot(centrePoint[0] - x, centrePoint[1] - y);
      // The smaller body wins where two overlap: the part inside the hull is the one meant.
      if (distance <= reach && reach < bestScore) {best = part; bestScore = reach;}
    }
    return best;
  }

  // ---- the three calls of the room -----------------------------------------------------------------------------------
  function mount(element, options = {}) {
    if (!element || root === element) {pick = options.pick || pick; return;}
    root = element; pick = options.pick || null;
    const frameElement = document.createElement('div');
    frameElement.className = 'holo-scene';
    canvas = document.createElement('canvas'); canvas.className = 'holo-scene-canvas';
    canvas.setAttribute('role', 'img');
    labels = document.createElement('div'); labels.className = 'holo-scene-labels';
    frameElement.append(canvas, labels); root.replaceChildren(frameElement);
    host = frameElement;
    pointers(); setup();
    if (typeof ResizeObserver === 'function') {sizeWatch = new ResizeObserver(() => {sizeDirty = true; wake();}); sizeWatch.observe(host);}
    if (typeof MutationObserver === 'function') {
      observer = new MutationObserver(() => {sizeDirty = true; wake();});
      observer.observe(document.body, {attributes: true, attributeFilter: ['data-native-effects']});
    }
    document.addEventListener('visibilitychange', () => {if (!document.hidden) wake();});
  }
  let keepWire = null, lastActs = [];
  function show(wire, acts) {
    if (!canvas) return false;
    const next = sceneOf(wire);
    if (!next) {clear(); return false;}
    const list = (Array.isArray(acts) ? acts : []).map(actOf).filter(Boolean);
    const mark = JSON.stringify(next);
    if (mark !== signature) {
      signature = mark; keepWire = wire; build(next);
      canvas.setAttribute('aria-label', next.title || 'Hologramm');
      // Steps that were reached before this state arrived are simply there; only what comes now is played.
      for (const act of list) perform(act, true);
      applied = list.length;
      stamp++; step(0, true);
      reveal = moves() ? {now: 0, to: 1} : {now: 1, to: 1};
    } else if (list.length < applied) {
      // The same hologram with fewer steps (the owner asked again): it goes back to how it was built, without
      // being built again, and takes the steps that are left.
      rest();
      for (const act of list) perform(act, !moves());
      applied = list.length;
    } else {
      for (const act of list.slice(applied)) perform(act, !moves());
      applied = list.length;
    }
    lastActs = Array.isArray(acts) ? acts : [];
    touch();
    return true;
  }
  function clear() {
    if (!canvas) return;
    if (frame) {cancelAnimationFrame(frame); frame = 0;}
    release(); scene = null; signature = ''; keepWire = null; lastActs = []; applied = 0; lastTime = 0;
    labels.replaceChildren();
    if (gl && !lost) gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    else if (flat) flat.clearRect(0, 0, canvas.width, canvas.height);
  }
  function voice(active) {
    const next = !!active;
    if (next === speaking) return;
    speaking = next;
    if (scene) touch();
  }
  /** For the checks: what is on the stage, and how much of the canvas is lit. */
  function probe() {
    if (!scene) return {scene: false, frames: stats.frames, running: !!frame};
    let lit = 0, total = 0;
    if (gl && !lost) {
      resize(); draw();
      const pixels = new Uint8Array(canvas.width * canvas.height * 4);
      gl.readPixels(0, 0, canvas.width, canvas.height, gl.RGBA, gl.UNSIGNED_BYTE, pixels);
      for (let i = 0; i < pixels.length; i += 16) {total++; if (pixels[i] + pixels[i + 1] + pixels[i + 2] > 60) lit++;}
    } else if (flat) {
      resize(); draw();
      const pixels = flat.getImageData(0, 0, canvas.width, canvas.height).data;
      for (let i = 0; i < pixels.length; i += 16) {total++; if (pixels[i + 3] > 20) lit++;}
    }
    return {scene: true, title: scene.title, webgl: stats.webgl, frames: stats.frames, running: !!frame, lit: total ? lit / total : 0,
      floating, map: mapState,
      parts: parts.map(part => ({id: part.def.id, glow: +part.glow.toFixed(3), marked: !!highlight?.has(part),
        solid: part.lit ? +(1 - part.ghost).toFixed(3) : 0, open: +part.open.toFixed(3), triangles: part.body.verts.length / 36,
        label: part.label ? {text: part.label.textContent, shown: part.label.dataset.shown === 'true'} : null,
        angle: +part.angle.toFixed(3), phase: +part.phase.toFixed(3), scale: part.scale.map(value => +value.toFixed(3))})),
      camera: {yaw: +camera.yaw.toFixed(3), pitch: +camera.pitch.toFixed(3), zoom: +camera.zoom.toFixed(3)},
      exploded: +exploded.now.toFixed(3), reveal: +reveal.now.toFixed(3), drawTotal: +drawTotal.toFixed(3),
      drawFront: +(reveal.now >= 1 ? drawTotal : reveal.now * drawTotal).toFixed(3), effects: effects.length, applied, size: [canvas.width, canvas.height]};
  }

  window.ContinuumHoloScene = {mount, show, clear, voice, probe, sceneOf, actOf};
})();
