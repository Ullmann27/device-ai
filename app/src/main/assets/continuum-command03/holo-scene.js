/*
 * Holo-Werkstatt: a hologram that the answer itself describes, drawn in 3D.
 *
 * An answer may bring a scene – a list of simple bodies (box, sphere, cylinder, cone, ring, tube, arrow, wedge, flat
 * shapes, dimension lines), each with a name, a colour and a label – and steps that are released while the voice
 * speaks: show these parts, look from there, take it apart, an effect, a change. Nothing here is a ready-made
 * picture of a car or an engine: whatever is drawn was composed for this one answer.
 *
 *   ContinuumHoloScene.mount(host, {pick})   host: the element the hologram fills; pick(id, label): a part was tapped
 *   ContinuumHoloScene.show(scene, acts)     the scene and the steps reached so far (the full state, every time)
 *   ContinuumHoloScene.voice(active)         the voice is speaking (keeps the parts' own movement alive)
 *   ContinuumHoloScene.clear()               nothing to show
 *
 * Heat rules of the stage, kept here as well: one canvas, drawn only while something really changes; no timer of
 * its own; movement only with the stage's release (body[data-native-effects] "full" or "balanced"); the parts' own
 * movement ends a few seconds after the last step; with "light"/"rest" every state is drawn once, finished.
 * Text is only ever set as text. Nothing is loaded from anywhere.
 */
(() => {
  'use strict';
  if (window.ContinuumHoloScene) return;

  const TONES = {cyan: [0.30, 0.92, 1.0], blue: [0.32, 0.56, 1.0], violet: [0.68, 0.50, 1.0], magenta: [1.0, 0.42, 0.86],
    green: [0.36, 1.0, 0.62], amber: [1.0, 0.72, 0.28], red: [1.0, 0.36, 0.32], white: [0.86, 0.94, 1.0]};
  const SHAPES = new Set(['box', 'sphere', 'cylinder', 'cone', 'torus', 'tube', 'arrow', 'line', 'wedge', 'rect', 'disc',
    'triangle', 'measure']);
  const VIEWS = {iso: [0.62, 0.38], front: [0, 0.12], back: [Math.PI, 0.12], left: [-Math.PI / 2, 0.12],
    right: [Math.PI / 2, 0.12], top: [0, 1.42]};
  const MAX_PARTS = 48, MAX_PATH = 16, MAX_LABELS = 5, MOTION_SECONDS = 14, FOV = 0.56;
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
  };
  /** A fixed scatter instead of chance, so the same step always looks the same. */
  const scatter = (index, salt) => {
    const value = Math.sin(index * 127.1 + salt * 311.7) * 43758.5453;
    return value - Math.floor(value);
  };

  // ---- reading what arrived: only known shapes, only finite numbers, only text -----------------------------------
  const point = value => (Array.isArray(value) && value.length >= 3
    ? [finite(value[0]), finite(value[1]), finite(value[2])] : [0, 0, 0]);
  const text = (value, max) => (typeof value === 'string' ? value.slice(0, max) : '');
  const axisOf = value => (value === 'x' || value === 'z' ? value : 'y');
  function partOf(value) {
    if (!value || typeof value !== 'object' || !SHAPES.has(value.shape)) return null;
    const id = text(value.id, 24);
    if (!id) return null;
    const size = (Array.isArray(value.size) ? value.size : []).slice(0, 3).map(entry => Math.abs(finite(entry)));
    const path = (Array.isArray(value.path) ? value.path : []).slice(0, MAX_PATH).map(point);
    const motion = (entry, extra) => (entry && typeof entry === 'object'
      ? {axis: axisOf(entry.axis), rate: clamp(finite(entry.rate, 1), -4, 4), ...extra(entry)} : null);
    return {id, shape: value.shape, at: point(value.at), size, path, radius: Math.abs(finite(value.radius)),
      tone: TONES[value.tone] ? value.tone : 'cyan', label: text(value.label, 40), axis: axisOf(value.axis),
      turn: point(value.turn).map(angle => angle * Math.PI / 180),
      look: value.look === 'ghost' || value.look === 'wire' ? value.look : 'solid',
      spin: motion(value.spin, () => ({})),
      swing: motion(value.swing, entry => ({span: Math.abs(finite(entry.span))})),
      pulse: value.pulse === true, flow: clamp(finite(value.flow), -4, 4)};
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
        scale: Array.isArray(value.scale) ? point(value.scale).map(factor => clamp(factor || 1, 0.05, 8))
          : value.scale == null ? null : new Array(3).fill(clamp(finite(value.scale, 1), 0.05, 8)),
        grounded: value.grounded === true,
        move: Array.isArray(value.move) ? point(value.move) : null,
        fade: value.fade == null ? null : clamp(finite(value.fade, 1), 0, 1)};
      default: return null;
    }
  }

  // ---- bodies: triangles with normals for the light, edges for the drawing -----------------------------------------
  /** Collects one body around its own middle. */
  function builder() {
    const tris = [], edges = [];
    const api = {
      tri(a, b, c, na, nb, nc) {
        const flat = na || unit(cross(sub(b, a), sub(c, a)));
        tris.push(...a, ...(na || flat), ...b, ...(nb || flat), ...c, ...(nc || flat));
      },
      quad(a, b, c, d, n) {api.tri(a, b, c, n, n, n); api.tri(a, c, d, n, n, n);},
      edge(a, b) {edges.push(...a, ...b);},
      loop(points) {for (let i = 0; i < points.length; i++) api.edge(points[i], points[(i + 1) % points.length]);},
      done: () => ({tris, edges}),
    };
    return api;
  }
  /** A ring of points around `axis` (0 = x, 1 = y, 2 = z) at height `along`. */
  const ring = (radius, along, axis, count, radiusB = radius) => Array.from({length: count}, (_, index) => {
    const angle = index / count * TAU, a = Math.cos(angle) * radius, b = Math.sin(angle) * radiusB;
    return axis === 0 ? [along, a, b] : axis === 2 ? [a, b, along] : [b, along, a];
  });
  const axisIndex = axis => (axis === 'x' ? 0 : axis === 'z' ? 2 : 1);
  const axisVector = axis => (axis === 'x' ? [1, 0, 0] : axis === 'z' ? [0, 0, 1] : [0, 1, 0]);

  function box(shape, w, h, d) {
    const x = w / 2, y = h / 2, z = d / 2;
    const c = [[-x, -y, -z], [x, -y, -z], [x, y, -z], [-x, y, -z], [-x, -y, z], [x, -y, z], [x, y, z], [-x, y, z]];
    shape.quad(c[4], c[5], c[6], c[7], [0, 0, 1]); shape.quad(c[1], c[0], c[3], c[2], [0, 0, -1]);
    shape.quad(c[5], c[1], c[2], c[6], [1, 0, 0]); shape.quad(c[0], c[4], c[7], c[3], [-1, 0, 0]);
    shape.quad(c[7], c[6], c[2], c[3], [0, 1, 0]); shape.quad(c[0], c[1], c[5], c[4], [0, -1, 0]);
    for (const [a, b] of [[0, 1], [1, 2], [2, 3], [3, 0], [4, 5], [5, 6], [6, 7], [7, 4], [0, 4], [1, 5], [2, 6], [3, 7]])
      shape.edge(c[a], c[b]);
  }
  function sphere(shape, rx, ry, rz) {
    const rows = 10, columns = 18;
    const at = (row, column) => {
      const polar = row / rows * Math.PI, around = column / columns * TAU;
      const n = [Math.sin(polar) * Math.cos(around), Math.cos(polar), Math.sin(polar) * Math.sin(around)];
      return {p: [n[0] * rx, n[1] * ry, n[2] * rz], n: unit([n[0] / rx, n[1] / ry, n[2] / rz])};
    };
    for (let row = 0; row < rows; row++) for (let column = 0; column < columns; column++) {
      const a = at(row, column), b = at(row + 1, column), c = at(row + 1, column + 1), d = at(row, column + 1);
      if (row > 0) shape.tri(a.p, b.p, d.p, a.n, b.n, d.n);
      if (row < rows - 1) shape.tri(d.p, b.p, c.p, d.n, b.n, c.n);
    }
    for (const axis of [0, 1, 2]) {
      const [a, b] = axis === 0 ? [ry, rz] : axis === 1 ? [rz, rx] : [rx, ry];
      shape.loop(ring(a, 0, axis, 40, b));
    }
  }
  /** A cylinder (or, with `top` 0, a cone) of height `h` around `axis`. */
  function barrel(shape, bottom, top, h, axis, sides = 28) {
    const k = axisIndex(axis), low = ring(bottom, -h / 2, k, sides), high = ring(Math.max(top, 1e-5), h / 2, k, sides);
    const slope = (bottom - top) / Math.max(h, 1e-6);
    const normal = index => {
      const angle = index / sides * TAU, a = Math.cos(angle), b = Math.sin(angle);
      return unit(k === 0 ? [slope, a, b] : k === 2 ? [a, b, slope] : [b, slope, a]);
    };
    const up = axisVector(axis), down = mul(up, -1), floor = mul(up, -h / 2), roof = mul(up, h / 2);
    for (let index = 0; index < sides; index++) {
      const next = (index + 1) % sides, n0 = normal(index), n1 = normal(next);
      shape.tri(low[index], low[next], high[next], n0, n1, n1);
      shape.tri(low[index], high[next], high[index], n0, n1, n0);
      shape.tri(floor, low[next], low[index], down, down, down);
      if (top > 0) shape.tri(roof, high[index], high[next], up, up, up);
    }
    shape.loop(ring(bottom, -h / 2, k, 36));
    if (top > 0) shape.loop(ring(top, h / 2, k, 36));
    for (let index = 0; index < 4; index++) {
      const at = Math.round(index * sides / 4) % sides;
      shape.edge(low[at], top > 0 ? high[at] : roof);
    }
  }
  function torus(shape, major, minor, axis) {
    const k = axisIndex(axis), around = 32, across = 10;
    const at = (i, j) => {
      const u = i / around * TAU, v = j / across * TAU, r = major + minor * Math.cos(v);
      const flat = [Math.cos(u) * r, minor * Math.sin(v), Math.sin(u) * r];
      const n = [Math.cos(u) * Math.cos(v), Math.sin(v), Math.sin(u) * Math.cos(v)];
      const turn = p => (k === 0 ? [p[1], p[2], p[0]] : k === 2 ? [p[2], p[0], p[1]] : p);
      return {p: turn(flat), n: turn(n)};
    };
    for (let i = 0; i < around; i++) for (let j = 0; j < across; j++) {
      const a = at(i, j), b = at(i + 1, j), c = at(i + 1, j + 1), d = at(i, j + 1);
      shape.tri(a.p, b.p, c.p, a.n, b.n, c.n); shape.tri(a.p, c.p, d.p, a.n, c.n, d.n);
    }
    shape.loop(ring(major + minor, 0, k, 48)); shape.loop(ring(Math.max(major - minor, 1e-4), 0, k, 48));
    shape.loop(ring(major, minor, k, 48)); shape.loop(ring(major, -minor, k, 48));
  }
  /** A pipe along `points` (already around the body's middle); with `head` an arrow head at its end. */
  function pipe(shape, points, radius, head) {
    const sides = 10;
    const frame = direction => {
      const side = Math.abs(direction[1]) > 0.9 ? [1, 0, 0] : [0, 1, 0];
      const u = unit(cross(direction, side));
      return [u, cross(direction, u)];
    };
    const circle = (centre, u, v, r) => Array.from({length: sides}, (_, index) => {
      const angle = index / sides * TAU;
      return add(centre, add(mul(u, Math.cos(angle) * r), mul(v, Math.sin(angle) * r)));
    });
    const last = points.length - 1;
    for (let index = 0; index < last; index++) {
      const from = points[index], to = points[index + 1];
      const direction = unit(sub(to, from)), [u, v] = frame(direction);
      const headLength = head && index === last - 1 ? Math.min(len(sub(to, from)) * 0.6, radius * 6) : 0;
      const neck = headLength ? sub(to, mul(direction, headLength)) : to;
      const a = circle(from, u, v, radius), b = circle(neck, u, v, radius);
      for (let i = 0; i < sides; i++) {
        const j = (i + 1) % sides, n0 = unit(sub(a[i], from)), n1 = unit(sub(a[j], from));
        shape.tri(a[i], a[j], b[j], n0, n1, n1); shape.tri(a[i], b[j], b[i], n0, n1, n0);
      }
      if (index === 0) shape.loop(a);
      shape.loop(b);
      for (let i = 0; i < sides; i += Math.ceil(sides / 3)) shape.edge(a[i], b[i]);
      if (headLength) {
        const wide = circle(neck, u, v, radius * 2.6);
        for (let i = 0; i < sides; i++) {
          const j = (i + 1) % sides;
          shape.tri(wide[i], wide[j], to); shape.tri(neck, wide[j], wide[i]);
        }
        shape.loop(wide);
        for (let i = 0; i < sides; i += Math.ceil(sides / 4)) shape.edge(wide[i], to);
      }
    }
  }
  function wedge(shape, w, h, d) {
    const x = w / 2, y = h / 2, z = d / 2;
    const f = [[-x, -y, z], [x, -y, z], [0, y, z]], b = [[-x, -y, -z], [x, -y, -z], [0, y, -z]];
    shape.tri(f[0], f[1], f[2]); shape.tri(b[1], b[0], b[2]);
    shape.quad(b[0], b[1], f[1], f[0]); shape.quad(f[1], b[1], b[2], f[2]); shape.quad(b[0], f[0], f[2], b[2]);
    shape.loop(f); shape.loop(b);
    for (let i = 0; i < 3; i++) shape.edge(f[i], b[i]);
  }

  /** The body of a part around its own middle, the middle itself and how far the body reaches. */
  function bodyOf(part) {
    const shape = builder();
    let at = part.at, reach = 0.5;
    const [a = 1, b = a, c = b] = part.size.map(value => value || 0);
    const pathAround = () => {
      const points = part.path.length >= 2 ? part.path : [[-0.5, 0, 0], [0.5, 0, 0]];
      const middle = mul(points.reduce(add, [0, 0, 0]), 1 / points.length);
      at = middle;
      const local = points.map(p => sub(p, middle));
      reach = Math.max(...local.map(len), 1e-3);
      return local;
    };
    switch (part.shape) {
      case 'box': box(shape, a || 1, b || 1, c || 1); reach = Math.hypot(a || 1, b || 1, c || 1) / 2; break;
      case 'sphere': sphere(shape, a || 0.5, b || a || 0.5, c || b || a || 0.5); reach = Math.max(a, b, c) || 0.5; break;
      case 'cylinder': barrel(shape, a || 0.5, a || 0.5, b || 1, part.axis); reach = Math.hypot(a || 0.5, (b || 1) / 2); break;
      case 'cone': barrel(shape, a || 0.5, 0, b || 1, part.axis); reach = Math.hypot(a || 0.5, (b || 1) / 2); break;
      case 'torus': torus(shape, a || 0.5, part.size.length > 1 ? b : (a || 0.5) * 0.25, part.axis);
        reach = (a || 0.5) + (part.size.length > 1 ? b : (a || 0.5) * 0.25); break;
      case 'wedge': wedge(shape, a || 1, b || 1, c || 1); reach = Math.hypot(a || 1, b || 1, c || 1) / 2; break;
      case 'rect': {
        const x = (a || 1) / 2, y = (b || 1) / 2, corners = [[-x, -y, 0], [x, -y, 0], [x, y, 0], [-x, y, 0]];
        shape.quad(corners[0], corners[1], corners[2], corners[3], [0, 0, 1]); shape.loop(corners);
        reach = Math.hypot(x, y); break;
      }
      case 'disc': {
        const r = a || 0.5, rim = ring(r, 0, 2, 40);
        for (let i = 0; i < rim.length; i++) shape.tri([0, 0, 0], rim[i], rim[(i + 1) % rim.length], [0, 0, 1], [0, 0, 1], [0, 0, 1]);
        shape.loop(rim); shape.edge([0, 0, 0], rim[0]); reach = r; break;
      }
      case 'triangle': {
        const local = pathAround().slice(0, 3);
        if (local.length === 3) {shape.tri(local[0], local[1], local[2]); shape.loop(local);}
        break;
      }
      case 'tube': case 'arrow': {
        const local = pathAround(), radius = part.radius || reach * 0.04;
        pipe(shape, local, radius, part.shape === 'arrow'); reach += radius; break;
      }
      case 'line': case 'measure': {
        const local = pathAround();
        for (let i = 0; i < local.length - 1; i++) shape.edge(local[i], local[i + 1]);
        if (part.shape === 'measure') for (const end of [0, local.length - 1]) {
          const other = local[end === 0 ? 1 : local.length - 2], direction = unit(sub(other, local[end]));
          const side = Math.abs(direction[1]) > 0.9 ? [1, 0, 0] : [0, 1, 0], tick = mul(unit(cross(direction, cross(side, direction))), reach * 0.08);
          shape.edge(sub(local[end], tick), add(local[end], tick));
        }
        break;
      }
    }
    const built = shape.done();
    // How far the body really reaches in the room, turned as it stands (not just a ball around it).
    const turned = mat.place([0, 0, 0], part.turn, 1), low = [Infinity, Infinity, Infinity], high = [-Infinity, -Infinity, -Infinity];
    const source = built.edges.length ? built.edges : built.tris, stride = built.edges.length ? 3 : 6;
    for (let i = 0; i + 2 < source.length; i += stride) {
      const p = mat.point(turned, [source[i], source[i + 1], source[i + 2]]);
      for (let k = 0; k < 3; k++) {low[k] = Math.min(low[k], p[k]); high[k] = Math.max(high[k], p[k]);}
    }
    if (!Number.isFinite(low[0])) {low.fill(-reach); high.fill(reach);}
    return {at, reach: Math.max(reach, 1e-3), low, high, tris: built.tris, edges: built.edges,
      path: part.shape === 'tube' || part.shape === 'arrow' ? part.path.map(p => sub(p, at)) : null};
  }

  // ---- drawing ---------------------------------------------------------------------------------------------------
  const FACE_VS = `attribute vec3 a_pos;attribute vec3 a_nrm;uniform mat4 u_mvp;uniform mat4 u_model;
varying vec3 v_world;varying vec3 v_nrm;
void main(){vec4 w=u_model*vec4(a_pos,1.0);v_world=w.xyz;v_nrm=(u_model*vec4(a_nrm,0.0)).xyz;gl_Position=u_mvp*vec4(a_pos,1.0);}`;
  const FACE_FS = `precision mediump float;uniform vec3 u_color;uniform float u_alpha;uniform vec3 u_eye;uniform float u_scan;
uniform float u_time;uniform vec2 u_reveal;uniform vec2 u_sheet;varying vec3 v_world;varying vec3 v_nrm;
void main(){if(v_world.y>u_reveal.x)discard;vec3 n=normalize(v_nrm);vec3 v=normalize(u_eye-v_world);
float f=1.0-abs(dot(n,v));float rim=f*f*sqrt(f);float scan=0.80+0.20*sin(v_world.y*u_scan-u_time*1.6);
float front=smoothstep(u_reveal.x-u_reveal.y,u_reveal.x,v_world.y);
float a=u_alpha*(u_sheet.x+1.25*rim)*scan+front*0.5*u_alpha;gl_FragColor=vec4(u_color*a,a*u_sheet.y);}`;
  const EDGE_VS = `attribute vec3 a_pos;attribute vec3 a_other;attribute vec3 a_side;uniform mat4 u_mvp;uniform mat4 u_model;
uniform vec2 u_view;uniform mediump float u_width;varying float v_side;varying float v_along;varying float v_length;varying vec3 v_world;
void main(){vec4 p=u_mvp*vec4(a_pos,1.0);vec4 q=u_mvp*vec4(a_other,1.0);vec2 d=(q.xy/q.w-p.xy/p.w)*u_view;
float l=length(d);vec2 t=l>0.0001?d/l:vec2(1.0,0.0);vec2 n=vec2(-t.y,t.x);
p.xy+=(n*a_side.x-t)*u_width/u_view*p.w;
v_side=a_side.y;v_length=l;v_along=mix(-u_width,l+u_width,a_side.z);v_world=(u_model*vec4(a_pos,1.0)).xyz;gl_Position=p;}`;
  const EDGE_FS = `precision mediump float;uniform vec3 u_color;uniform float u_alpha;uniform vec2 u_reveal;uniform float u_halo;
uniform float u_width;varying float v_side;varying float v_along;varying float v_length;varying vec3 v_world;
void main(){if(v_world.y>u_reveal.x)discard;float cap=max(max(-v_along,v_along-v_length),0.0)/u_width;
float s=min(1.0,length(vec2(v_side,cap)));
float soft=mix(1.0-smoothstep(0.35,1.0,s),(1.0-s)*(1.0-s)*(1.0-s),u_halo);
float front=smoothstep(u_reveal.x-u_reveal.y,u_reveal.x,v_world.y);float a=u_alpha*soft*(1.0+front*1.5);
gl_FragColor=vec4(u_color*a,a*0.7);}`;
  const POINT_VS = `attribute vec3 a_pos;attribute vec3 a_color;attribute vec2 a_look;uniform mat4 u_mvp;uniform float u_px;
varying vec3 v_color;varying float v_strength;
void main(){gl_Position=u_mvp*vec4(a_pos,1.0);gl_PointSize=max(1.0,a_look.y*u_px/gl_Position.w);v_color=a_color;v_strength=a_look.x;}`;
  const POINT_FS = `precision mediump float;varying vec3 v_color;varying float v_strength;
void main(){float d=length(gl_PointCoord-0.5)*2.0;float a=(1.0-smoothstep(0.0,1.0,d))*v_strength;gl_FragColor=vec4(v_color*a,a*0.5);}`;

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
   * Edges as two triangles each, so a line has a real width on every device. Per corner: this end, the other end,
   * and (which way to step aside, which side of the line that is, 0 for the first end or 1 for the second).
   */
  function ribbon(edges) {
    const out = new Float32Array(edges.length / 6 * 54);
    let at = 0;
    const put = (p, q, offset, side, end) => {
      out.set(p, at); out.set(q, at + 3); out[at + 6] = offset; out[at + 7] = side; out[at + 8] = end; at += 9;
    };
    for (let i = 0; i < edges.length; i += 6) {
      const a = edges.slice(i, i + 3), b = edges.slice(i + 3, i + 6);
      put(a, b, 1, 1, 0); put(a, b, -1, -1, 0); put(b, a, 1, -1, 1);
      put(b, a, 1, -1, 1); put(b, a, -1, 1, 1); put(a, b, 1, 1, 0);
    }
    return out;
  }

  // ---- the stage of one hologram -------------------------------------------------------------------------------------
  let root = null, host = null, canvas = null, labels = null, gl = null, flat = null, programs = null, pick = null;
  let scene = null, signature = '', applied = 0, parts = [], byId = new Map(), floor = null, effects = [];
  let centre = [0, 0, 0], radius = 1, lowest = 0, highest = 1, half = [1, 1, 1], flatScene = false, home = VIEWS.iso;
  let highlight = null, lead = null, exploded = {now: 0, to: 0}, reveal = {now: 1, to: 1};
  const camera = {yaw: VIEWS.iso[0], pitch: VIEWS.iso[1], zoom: 1, target: [0, 0, 0],
    to: {yaw: VIEWS.iso[0], pitch: VIEWS.iso[1], zoom: 1, target: [0, 0, 0]}};
  let frame = 0, lastTime = 0, clock = 0, motionUntil = 0, speaking = false, skip = false, halfRate = false, drag = null, lost = false;
  let sizeDirty = true;
  const enabled = new Set();
  const stats = {frames: 0, webgl: false};
  let pointBuffer = null, viewport = [1, 1], pixel = 1, observer = null, sizeWatch = null, brightest = null;

  const level = () => document.body?.dataset?.nativeEffects || 'full';
  const moves = () => level() === 'full' || level() === 'balanced';
  const pixelRatio = () => {
    const cap = level() === 'full' ? 2 : level() === 'balanced' ? 1.5 : 1.25;
    return Math.min(window.devicePixelRatio || 1, cap);
  };

  function setup() {
    gl = null; flat = null; programs = null; enabled.clear();
    try {
      gl = canvas.getContext('webgl', {alpha: true, premultipliedAlpha: true, antialias: true, depth: false, stencil: false,
        powerPreference: 'low-power'});
    } catch {gl = null;}
    if (gl) {
      try {
        programs = {face: program(gl, FACE_VS, FACE_FS), edge: program(gl, EDGE_VS, EDGE_FS), point: program(gl, POINT_VS, POINT_FS)};
        pointBuffer = gl.createBuffer();
        brightest = gl.getExtension('EXT_blend_minmax');
        gl.disable(gl.DEPTH_TEST); gl.disable(gl.CULL_FACE); gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE);
        gl.clearColor(0, 0, 0, 0);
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
  function upload(part) {
    if (!gl) return;
    part.faceBuffer = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, part.faceBuffer);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(part.body.tris), gl.STATIC_DRAW);
    part.faceCount = part.body.tris.length / 6;
    part.edgeBuffer = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, part.edgeBuffer);
    gl.bufferData(gl.ARRAY_BUFFER, ribbon(part.body.edges), gl.STATIC_DRAW);
    part.edgeCount = part.body.edges.length / 6 * 6;
  }
  function release() {
    if (gl) for (const part of [...parts, floor].filter(Boolean)) {gl.deleteBuffer(part.faceBuffer); gl.deleteBuffer(part.edgeBuffer);}
    parts = []; byId = new Map(); floor = null; effects = [];
  }

  function build(next) {
    release();
    scene = next; highlight = null; lead = null; exploded = {now: 0, to: 0}; applied = 0;
    parts = scene.parts.map(def => {
      const body = bodyOf(def);
      return {def, body, tone: TONES[def.tone].slice(), toneTo: TONES[def.tone], glow: 0.7, glowTo: 0.7, scale: [1, 1, 1], scaleTo: [1, 1, 1],
        shift: [0, 0, 0], shiftTo: [0, 0, 0], fade: 1, fadeTo: 1, angle: 0, phase: 0, label: null, lead: null,
        sheet: def.shape === 'rect' || def.shape === 'disc' || def.shape === 'triangle', grounded: false};
    });
    byId = new Map(parts.map(part => [part.def.id, part]));
    let low = [Infinity, Infinity, Infinity], high = [-Infinity, -Infinity, -Infinity];
    for (const part of parts) for (let k = 0; k < 3; k++) {
      low[k] = Math.min(low[k], part.body.at[k] + part.body.low[k]); high[k] = Math.max(high[k], part.body.at[k] + part.body.high[k]);
    }
    centre = mul(add(low, high), 0.5);
    radius = Math.max(len(sub(high, low)) / 2, 1e-3);
    lowest = low[1]; highest = high[1];
    half = mul(sub(high, low), 0.5);
    // A drawing on a sheet (only flat shapes) is looked at straight from the front and gets a grid behind it; a
    // body stands on a ground of rings and ticks. Both are drawn like any edge.
    flatScene = half[2] < radius * 0.03;
    home = flatScene ? [0, 0] : VIEWS.iso;
    const ground = builder();
    if (flatScene) {
      const span = Math.max(half[0], half[1]) * 1.25, cell = span / 5, z = centre[2] - radius * 0.01;
      for (let i = -5; i <= 5; i++) {
        ground.edge([centre[0] + i * cell, centre[1] - span, z], [centre[0] + i * cell, centre[1] + span, z]);
        ground.edge([centre[0] - span, centre[1] + i * cell, z], [centre[0] + span, centre[1] + i * cell, z]);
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
    floor = {body: {tris: [], edges: ground.done().edges, at: [0, 0, 0]}};
    for (const part of parts) upload(part);
    upload(floor);
    Object.assign(camera, {yaw: home[0], pitch: home[1], zoom: 1, target: centre.slice()});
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
        if (act.to === 'near') {
          const part = byId.get(act.part);
          if (part) Object.assign(camera.to, {target: add(part.body.at, part.shift), zoom: clamp(radius / (part.body.reach * 2.6), 1, 5)});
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
          if (act.tone) part.toneTo = TONES[act.tone];
          if (act.scale) {part.scaleTo = act.scale; part.grounded = act.grounded;}
          if (act.move) part.shiftTo = act.move;
          if (act.fade != null) part.fadeTo = act.fade;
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

  function glowTargets() {
    for (const part of parts) {
      const base = part.def.look === 'ghost' ? 0.28 : part.def.look === 'wire' ? 0.55 : 0.7;
      part.glowTo = (highlight ? (highlight.has(part) ? 1.15 : 0.16) : base) * part.fadeTo;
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
    glowTargets();
    for (const part of parts) {
      part.glow = ease(part.glow, part.glowTo, 7); part.fade = ease(part.fade, part.fadeTo, 5);
      for (let k = 0; k < 3; k++) {
        part.tone[k] = ease(part.tone[k], part.toneTo[k], 4); part.shift[k] = ease(part.shift[k], part.shiftTo[k], 3.5);
        part.scale[k] = ease(part.scale[k], part.scaleTo[k], 4);
      }
    }
    exploded.now = ease(exploded.now, exploded.to, 3.2);
    camera.zoom = ease(camera.zoom, camera.to.zoom, 3.4); camera.pitch = ease(camera.pitch, camera.to.pitch, 3.4);
    let turn = camera.to.yaw - camera.yaw;
    turn -= Math.round(turn / TAU) * TAU;                    // the short way round
    if (instant || Math.abs(turn) < 1e-3) {camera.yaw = camera.to.yaw;}
    else {busy = true; camera.yaw += turn * (1 - Math.exp(-dt * 3.4));}
    for (let k = 0; k < 3; k++) camera.target[k] = ease(camera.target[k], camera.to.target[k], 3.4);
    if (reveal.now < reveal.to) {
      reveal.now = instant ? reveal.to : Math.min(reveal.to, reveal.now + dt / 0.9);
      busy = busy || reveal.now < reveal.to;
    }
    return busy;
  }
  const alive = () => moves() && (speaking || clock < motionUntil);
  function animate(dt) {
    if (!alive()) return false;
    let any = false;
    for (const part of parts) {
      if (highlight && !highlight.has(part)) continue;
      if (part.def.spin) {part.angle += part.def.spin.rate * TAU * dt; any = true;}
      if (part.def.swing || part.def.pulse || part.def.flow) {part.phase += dt; any = true;}
    }
    return any;
  }

  function modelOf(part) {
    const def = part.def, body = part.body, turn = def.turn.slice();
    if (def.spin) turn[axisIndex(def.spin.axis)] += part.angle;
    let at = add(body.at, part.shift);
    if (def.swing) at = add(at, mul(axisVector(def.swing.axis),
      (def.swing.span || body.reach * 0.3) * Math.sin(part.phase * def.swing.rate * TAU)));
    if (exploded.now > 0) {
      const away = sub(body.at, centre), distance = len(away);
      at = add(at, mul(distance > radius * 0.02 ? away : [0, radius * 0.2, 0], exploded.now * 0.85));
    }
    // What grows upwards keeps standing where it stood.
    if (part.grounded) at = add(at, [0, (part.scale[1] - 1) * -body.low[1], 0]);
    const beat = def.pulse ? 1 + 0.06 * Math.sin(part.phase * 1.2 * TAU) : 1;
    return {matrix: mat.place(at, turn, mul(part.scale, beat)), at};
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
    const projection = mat.perspective(FOV, aspect, Math.max(distance - reach, distance * 0.02), distance + reach);
    return {eye, viewProjection: mat.multiply(projection, view)};
  }

  function particles() {
    const out = [];
    if (alive()) for (const part of parts) {
      if (!part.def.flow || !part.body.path || (highlight && !highlight.has(part))) continue;
      const path = part.body.path, lengths = [];
      let total = 0;
      for (let i = 0; i < path.length - 1; i++) {lengths.push(len(sub(path[i + 1], path[i]))); total += lengths[i];}
      const count = clamp(Math.round(total / radius * 9), 4, 18), base = add(part.body.at, part.shift);
      const bead = part.tone.map(value => value * 0.5 + 0.5);
      for (let i = 0; i < count; i++) {
        let along = ((i / count + part.phase * part.def.flow * 0.35) % 1 + 1) % 1 * total, segment = 0;
        while (segment < lengths.length - 1 && along > lengths[segment]) along -= lengths[segment++];
        const p = add(path[segment], mul(sub(path[segment + 1], path[segment]), along / Math.max(lengths[segment], 1e-6)));
        out.push(...add(base, p), ...bead, 0.85 * part.fade, Math.max(part.def.radius * 3.2, radius * 0.022));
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
        const around = spec.ring ? i / spec.count * TAU : scatter(i, 1) * TAU;
        const tilt = spec.ring ? Math.PI / 2 : Math.acos(1 - 2 * scatter(i, 2)), far = Math.sqrt(scatter(i, 4)) * spec.area;
        const start = [Math.cos(scatter(i, 5) * TAU) * wide[0] * far, wide[1] * spec.from, Math.sin(scatter(i, 5) * TAU) * wide[2] * far];
        const away = spec.out * reach * t * (spec.ring ? 1 : 0.4 + 0.6 * scatter(i, 3));
        const direction = [Math.sin(tilt) * Math.cos(around), spec.ring ? 0 : Math.cos(tilt), Math.sin(tilt) * Math.sin(around)];
        const lift = spec.rise >= 0 ? spec.rise * reach * t : spec.rise * reach * t * t;
        const p = add(origin, add(start, add(mul(direction, away), [0, lift, 0])));
        const strength = Math.sin(Math.min(1, t * 6) * Math.PI / 2) * (1 - t) * (spec.dim || 1) * ending;
        out.push(...p, ...TONES[spec.tone], strength, radius * spec.size * Math.max(0.15, 1 + spec.grow * t));
      }
    }
    return out;
  }

  function draw() {
    stats.frames++;
    const {eye, viewProjection} = eyeAndMatrices();
    const line = reveal.now >= 1 ? [1e9, 1] : [lowest + (highest - lowest) * 1.02 * reveal.now, (highest - lowest) * 0.08 + 1e-6];
    const placed = parts.map(part => ({part, ...modelOf(part)}));
    if (gl && !lost) {
      gl.viewport(0, 0, canvas.width, canvas.height); gl.clear(gl.COLOR_BUFFER_BIT);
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
      const face = programs.face, edge = programs.edge;
      gl.useProgram(face.made);
      gl.uniform3fv(face.uniforms.u_eye, eye); gl.uniform1f(face.uniforms.u_scan, 70 / radius);
      gl.uniform1f(face.uniforms.u_time, moves() ? clock : 0); gl.uniform2fv(face.uniforms.u_reveal, line);
      for (const {part, matrix} of placed) {
        if (!part.faceCount || part.def.look === 'wire' || part.glow < 0.02) continue;
        gl.bindBuffer(gl.ARRAY_BUFFER, part.faceBuffer);
        use(face, [['a_pos', 3, 24, 0], ['a_nrm', 3, 24, 12]]);
        gl.uniformMatrix4fv(face.uniforms.u_model, false, matrix);
        gl.uniformMatrix4fv(face.uniforms.u_mvp, false, mat.multiply(viewProjection, matrix));
        gl.uniform3fv(face.uniforms.u_color, part.tone);
        gl.uniform1f(face.uniforms.u_alpha, part.glow * (part.def.look === 'ghost' ? 0.35 : 0.62));
        // A flat sheet is a tinted pane; a body only adds light and never darkens what is behind it.
        gl.uniform2f(face.uniforms.u_sheet, part.sheet ? 0.5 : 0.16, part.sheet ? 0.85 : 0);
        gl.drawArrays(gl.TRIANGLES, 0, part.faceCount);
      }
      gl.useProgram(edge.made);
      // Lines take the brighter of line and background where the device can: crossing lines do not pile up to white.
      if (brightest) gl.blendEquation(brightest.MAX_EXT);
      gl.uniform2f(edge.uniforms.u_view, viewport[0] / 2, viewport[1] / 2); gl.uniform2fv(edge.uniforms.u_reveal, line);
      const edges = (item, matrix, tone, alpha, width, soft = 0) => {
        if (!item.edgeCount) return;
        gl.uniform1f(edge.uniforms.u_halo, soft);
        gl.bindBuffer(gl.ARRAY_BUFFER, item.edgeBuffer);
        use(edge, [['a_pos', 3, 36, 0], ['a_other', 3, 36, 12], ['a_side', 3, 36, 24]]);
        gl.uniformMatrix4fv(edge.uniforms.u_model, false, matrix);
        gl.uniformMatrix4fv(edge.uniforms.u_mvp, false, mat.multiply(viewProjection, matrix));
        gl.uniform3fv(edge.uniforms.u_color, tone); gl.uniform1f(edge.uniforms.u_alpha, alpha);
        gl.uniform1f(edge.uniforms.u_width, width * pixel);
        gl.drawArrays(gl.TRIANGLES, 0, item.edgeCount);
      };
      edges(floor, mat.identity(), TONES.cyan, flatScene ? 0.1 : 0.22, flatScene ? 0.8 : 1.1);
      const halo = level() === 'full';
      for (const {part, matrix} of placed) {
        if (part.glow < 0.02) continue;
        const marked = highlight?.has(part), strength = Math.min(1, part.glow * (part.def.look === 'ghost' ? 0.55 : 0.95));
        // The light around a line: the same line once more, wide and faint (no blur filter anywhere).
        if (halo && part.glow > 0.3) edges(part, matrix, part.tone, strength * (marked ? 0.5 : 0.26), marked ? 7 : 4.5, 1);
        edges(part, matrix, part.tone, strength, marked ? 1.9 : 1.25);
      }
      if (brightest) gl.blendEquation(gl.FUNC_ADD);
      const dots = particles();
      if (dots.length) {
        const prog = programs.point;
        gl.bindBuffer(gl.ARRAY_BUFFER, pointBuffer); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(dots), gl.DYNAMIC_DRAW);
        use(prog, [['a_pos', 3, 32, 0], ['a_color', 3, 32, 12], ['a_look', 2, 32, 24]]);
        gl.uniformMatrix4fv(prog.uniforms.u_mvp, false, viewProjection);
        gl.uniform1f(prog.uniforms.u_px, viewport[1] / (2 * Math.tan(FOV / 2)));
        gl.drawArrays(gl.POINTS, 0, dots.length / 8);
      }
    } else if (flat) drawFlat(placed, viewProjection);
    placeLabels(placed, viewProjection);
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
  function placeLabels(placed, viewProjection) {
    const width = viewport[0] / pixel, height = viewport[1] / pixel;
    const labelled = parts.filter(part => part.label).length;
    const wanted = [];
    for (const {part, at} of placed) {
      if (!part.label) continue;
      const measure = part.def.shape === 'measure';
      const show = reveal.now >= 1 && part.fade > 0.2 && (measure || (highlight ? highlight.has(part) : labelled <= MAX_LABELS));
      const anchor = show ? project(viewProjection, measure ? at : add(at, [0, part.body.high[1] * part.scale[1], 0])) : null;
      const said = lead && lead.part === part ? lead.text : part.def.label;
      if (part.label.textContent !== said) part.label.textContent = said;
      if (anchor && wanted.length < MAX_LABELS + 3) wanted.push({part, measure, x: anchor[0], y: anchor[1], chars: said.length});
      else if (part.label.dataset.shown !== 'false') {part.label.dataset.shown = 'false'; part.lead.dataset.shown = 'false';}
    }
    // A plate stands above its part and is tied to it by a line; plates make room for each other upwards.
    wanted.sort((a, b) => b.y - a.y);
    const taken = [];
    for (const entry of wanted) {
      const wide = Math.min(width * 0.46, entry.chars * 7.4 + 24), tall = 24;
      const aside = entry.measure ? 0 : clamp((entry.x - width / 2) * 0.3, -70, 70);
      let x = clamp(entry.x + aside, wide / 2 + 6, width - wide / 2 - 6), y = entry.measure ? entry.y : entry.y - 40;
      if (!entry.measure) for (let tries = 0; tries < 8; tries++) {
        const hit = taken.find(box => Math.abs(box.x - x) < (box.wide + wide) / 2 + 6 && Math.abs(box.y - y) < tall + 2);
        if (!hit) break;
        y = hit.y - tall - 4;
      }
      y = clamp(y, tall / 2 + 4, height - tall / 2 - 4);
      taken.push({x, y, wide});
      entry.part.label.style.transform = `translate(${x.toFixed(1)}px, ${y.toFixed(1)}px) translate(-50%, -50%)`;
      if (entry.part.label.dataset.shown !== 'true') entry.part.label.dataset.shown = 'true';
      const dx = entry.x - x, dy = entry.y - (y + tall / 2), length = Math.hypot(dx, dy);
      if (entry.measure || length < 6) {if (entry.part.lead.dataset.shown !== 'false') entry.part.lead.dataset.shown = 'false';}
      else {
        entry.part.lead.style.transform = `translate(${x.toFixed(1)}px, ${(y + tall / 2).toFixed(1)}px) rotate(${Math.atan2(dy, dx).toFixed(4)}rad) scaleX(${length.toFixed(1)})`;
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
    lastTime = seconds; clock += dt;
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
      step(0, true);
      reveal = moves() ? {now: 0, to: 1} : {now: 1, to: 1};
    } else if (list.length < applied) {
      const keep = keepWire; signature = ''; return show(keep, acts);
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
    if (gl && !lost) gl.clear(gl.COLOR_BUFFER_BIT);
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
      parts: parts.map(part => ({id: part.def.id, glow: +part.glow.toFixed(3), marked: !!highlight?.has(part),
        label: part.label ? {text: part.label.textContent, shown: part.label.dataset.shown === 'true'} : null,
        angle: +part.angle.toFixed(3), phase: +part.phase.toFixed(3), scale: part.scale.map(value => +value.toFixed(3))})),
      camera: {yaw: +camera.yaw.toFixed(3), pitch: +camera.pitch.toFixed(3), zoom: +camera.zoom.toFixed(3)},
      exploded: +exploded.now.toFixed(3), effects: effects.length, applied, size: [canvas.width, canvas.height]};
  }

  window.ContinuumHoloScene = {mount, show, clear, voice, probe, sceneOf, actOf};
})();
