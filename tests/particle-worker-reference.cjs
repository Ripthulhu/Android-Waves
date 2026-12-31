// SPDX-License-Identifier: GPL-3.0-or-later
// Adapt the pinned port's CPU sheet trig, emitter cadence and SPU worker
// operations. Fail if the pinned equations change under the adapter.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const single = new Float32Array(1);
const bits = new Uint32Array(single.buffer);
function towardZero(x) {
  single[0] = x;
  if (Math.abs(single[0]) > Math.abs(x)) bits[0]--;
  return single[0];
}

// 3.01 _FSin parameters from Steinkoloss/ps3-xmb v0.7.0 (RopeSolver.cpp).
// Evaluate the polynomials in float32 for the three PPU calls only.
const sin = new Float32Array([-.0001950727019, .008332075551, -.1666665226]);
const cos = new Float32Array([-.001360224909, .04165669531, -.4999990165]);
function sheetTrig(angle, shift) {
  const f = Math.fround;
  const x = Math.abs(angle) > 40.7 ? angle % f(2 * Math.PI) : angle;
  const scaled = f(x * f(2 / Math.PI));
  const n = Math.trunc(f(scaled + (scaled < 0 ? -.5 : .5)));
  const r = f(f(x - n * f(1.570796251)) - n * f(7.549790126e-8));
  const polynomial = (n + shift) & 1 ? cos : sin;
  let value = polynomial === cos ? 1 : r;
  if (Math.abs(r) >= 1 / 4096) {
    const z = f(r * r);
    const correction = polynomial.reduce((p, coefficient) => f(p * z + coefficient));
    value = f(value + f(value * z) * correction);
  }
  return (n + shift) & 2 ? -value : value;
}

module.exports = function workerReference(source) {
  const filename = path.join(source, 'app/ps3-native-core.js');
  let code = fs.readFileSync(filename, 'utf8').replace(/\r\n/g, '\n');
  function adapt(expression, replacement) {
    const start = code.indexOf(expression);
    if (start < 0 || code.lastIndexOf(expression) !== start)
      throw new Error('Review the upstream simulation expression: ' + expression);
    // Decimal constants keep the source port's float32 rounding.
    code = code.replace(expression, replacement ?? expression.replace(/\bf\((?!-?\d)/g, 'towardZero('));
  }
  adapt('Math.sin(f(phase * 11))', 'sheetTrig(f(phase * 11), 0)');
  adapt('Math.cos(f(phase * 15))', 'sheetTrig(f(phase * 15), 1)');
  adapt('Math.cos(phase)', 'sheetTrig(phase, 1)');
  adapt('f(random * p.brownian + p.extra[k])');
  adapt('f(f(this.fieldSample[k] * p.fieldGain + force) + p.force[k])');
  adapt('f(-velocity * p.drag[k] + force)');
  adapt('f(acceleration * p.dt[k] + velocity)');
  adapt('f(velocity * p.dt[k] + s[at + k])');
  adapt('f(s[at + 3] + s[at + 7])');
  adapt('f(p.angularRate * value(0x3c888888))');
  adapt('f(age * f(2 * Math.PI))');
  adapt('f(Math.sin(f(phase * f(0.37))))');
  adapt('f(Math.cos(f(phase * f(0.17))))');
  adapt('f(Math.cos(f(phase * f(0.31))))');
  adapt('f(f(w * ox) + f(f(oy * z) - f(oz * y)))');
  adapt('f(f(w * oy) + f(f(oz * x) - f(ox * z)))');
  adapt('f(f(w * oz) + f(f(ox * y) - f(oy * x)))');
  adapt('f(f(f(ox * x) + f(oy * y)) + f(oz * z))');
  adapt('f(f(0.5 * q[k]) * step + s[at + 8 + k])');
  adapt('f(len + f(q[k] * q[k]))');
  adapt('len = f(Math.sqrt(len));', 'len = 1 / Math.sqrt(len);');
  adapt('f(q[k] / len)', 'f(q[k] * len)');
  adapt('f(\n      f(Math.min(age, f(0.02)) * 50) * f(Math.max(f(age - f(0.94)), 0) * f(-16.666664123535156) + 1)\n    )');
  const target = {exports: {}};
  vm.compileFunction(code, ['module', 'towardZero', 'sheetTrig'], {filename})(target, towardZero, sheetTrig);
  // The Home seed ends at QGL draw 158514. The inferred four shared
  // draws precede each new batch, including skipped and grouped batches.
  const core = target.exports;
  class Emitter extends core.Emitter {
    constructor(wave, particles, basis, view, birth) {
      const stream = new birth.HostRandom(158514);
      super(wave, particles, basis, view, {
        ...birth,
        batchCandidates(...args) {
          for (let i = 0; i < 4; i++) stream.signed();
          return birth.batchCandidates(...args);
        }
      });
      // 3.01 dead_indices.bin before the first nine retirements.
      const slots = [401,622,732,1383,1403,123,160,362,828,1216,1251,107,
                     226,1255,1606,1662,1672,111,157,398,438,604,1683];
      if (this.free.length !== slots.length || !slots.every(i => this.free.includes(i)))
        throw new Error('Particle seed does not match the captured free list');
      this.free = slots;
      this.signed = () => stream.signed();
    }
  }
  return {...core, Emitter};
};
