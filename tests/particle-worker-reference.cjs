// SPDX-License-Identifier: GPL-3.0-or-later
// Adapt the measured emitter cadence and worker operations of the pinned port
// for the two captured SPU ticks. Keep the birth and wave equations untouched,
// and fail if the pinned equations change under the adapter.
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

module.exports = function workerReference(source) {
  const filename = path.join(source, 'app/ps3-native-core.js');
  let code = fs.readFileSync(filename, 'utf8').replace(/\r\n/g, '\n');
  function adapt(expression, replacement) {
    const start = code.indexOf(expression);
    if (start < 0 || code.lastIndexOf(expression) !== start)
      throw new Error('Review the upstream particle expression: ' + expression);
    // Decimal constants keep the source port's float32 rounding.
    code = code.replace(expression, replacement ?? expression.replace(/\bf\((?!-?\d)/g, 'towardZero('));
  }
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
  vm.compileFunction(code, ['module', 'towardZero'], {filename})(target, towardZero);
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
      this.signed = () => stream.signed();
    }
  }
  return {...core, Emitter};
};
