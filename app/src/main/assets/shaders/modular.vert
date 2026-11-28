#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform vec2 uSize;
uniform float uTime;
uniform vec3 uAudio;
uniform float uPatchAge[12];
uniform int uMarks, uSegments;
out vec2 vLocal;
flat out float vHalfLength, vRadius;
flat out vec4 vInk;

float signal(int channel) {
    return channel == 0 ? uAudio.x : channel == 1 ? uAudio.y : uAudio.z;
}

vec2 centre(int group, vec2 extent) {
    float i = float(group);
    float x = fract(.26 + i * .618034);
    float y = (mod(3. * i + floor(i / 7.), 7.) + .5) / 7.;
    // Permanent patches form the anchors. Other groups enter on their own channel.
    if (group >= 7) {
        float gate = .5 + .5 * sin(.60 * uTime + 2.40 * i);
        float entry = smoothstep(.12, .50, signal(group % 3) * (.38 + .62 * gate));
        x += (1. - entry) * ((group & 1) == 0 ? 1.4 : -1.4);
        y += .054 * sin(3.17 * i);
    }
    return (vec2(x,y) * 2. - 1.) * extent * vec2(.9, .92);
}

float reach(int group, int row, bool right) {
    float seed = float(3 * group + row);
    float rest = 12. + 12. * fract(seed * .71);
    float open = 36. + 96. * fract(seed * .37 + (right ? .63 : .24));
    return mix(rest, open, signal((group + row + (right ? 1 : 0)) % 3));
}

vec3 ink(int group) {
    if (group < 7) return vec3(.97,.15,.25);
    // Each layer uses a single flat ink, including where its bars overlap.
    float depth = float(group % 4) * .135;
    return mix(vec3(.56,.20,.36), vec3(.99,.86,.87), .31 + depth);
}

void main() {
    int id = gl_InstanceID;
    float pixel = 1080. / min(uSize.x, uSize.y);
    vec2 extent = uSize * (.5 * pixel);
    float side = (gl_VertexID & 1) == 0 ? -1. : 1.;
    vec2 p;
    vRadius = 6.5;
    if (uMarks != 0) {
        int group = id / 3, row = id % 3;
        float left = reach(group,row,false), right = reach(group,row,true);
        vHalfLength = .5 * (right + left);
        vec2 corner = vec2((gl_VertexID & 2) == 0 ? -1. : 1., side);
        vLocal = corner * (vec2(vHalfLength, 0.) + vRadius + pixel);
        p = centre(group,extent) + vec2(.5 * (right-left), 16. * float(row-1)) + vLocal;
        vInk = vec4(ink(group), 1.);
    } else {
        int from = id % 7, to = (from + 2 + id / 7) % 7;
        int row = id % 3;
        vec2 start = centre(from,extent) + vec2(0., 16. * float(row - 1));
        vec2 end = centre(to,extent) + vec2(0., 16. * float(1 - row));
        float signX = end.x >= start.x ? 1. : -1.;
        start.x += signX * reach(from,row,signX > 0.);
        end.x -= signX * reach(to,2-row,signX < 0.);
        float age = uPatchAge[id], travel = (id % 3 == 0) ? .25 : 1./3.;
        float leading = min(1., age / travel);
        float trailing = clamp((age - travel - .30) * 3., 0., 1.);
        float t = mix(trailing,leading,float(gl_VertexID / 2) / float(uSegments));
        // A Hermite connection with horizontal tangents at both bar ends.
        vec2 delta = end-start;
        p = start + delta * vec2(t, t*t*(3.-2.*t));
        vec2 tangent = vec2(delta.x, delta.y * 6.*t*(1.-t));
        vec2 normal = vec2(-tangent.y,tangent.x) / max(length(tangent), .001);
        float offset = side * (vRadius + pixel);
        p += normal * offset;
        vLocal = vec2(0., offset);
        vHalfLength = 0.;
        vInk = vec4(ink(from), 1.);
    }
    gl_Position = vec4(p / extent, 0., 1.);
}
