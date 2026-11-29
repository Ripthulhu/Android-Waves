#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform vec2 uSize;
uniform vec3 uAudio;
uniform float uTime;
uniform vec4 uPalette[14];
uniform vec2 uBassAccent;
uniform vec4 uHatPhase[128];
uniform vec2 uTurn[6];
uniform int uMarks;
out vec2 vLocal;
flat out float vHalfLength, vRadius;
flat out vec4 vInk;
const float TAU = 6.283185307;

mat2 rotation(float angle) {
    float c = cos(angle), s = sin(angle);
    return mat2(c, s, -s, c);
}

// Model-space bounds of the distance fields, in draw order. The two bass layers share a model.
vec4 modelBounds(int part) {
    // Older Android GLES drivers miscompile dynamic indexing of constant arrays.
    if (part == 0) return vec4(-31,-33,31,33);
    if (part == 1) return vec4(-21,-51,21,51);
    if (part == 2) return vec4(-11,-17,11,17);
    if (part == 3) return vec4(-9,-14,9,14);
    if (part == 4) return vec4(-13,-15,13,15);
    if (part == 5) return vec4(-32,-57,32,57);
    if (part == 6) return vec4(-26,-87,26,87);
    if (part == 7) return vec4(-55,-228,61,-132);
    if (part == 8) return vec4(-49,-139,18,-93);
    if (part == 9) return vec4(-14,-145,29,5);
    if (part == 10) return vec4(-55,-228,61,5);
    return vec4(-42,-66,44,59);
}

float jumpSeed(int branch) {
    int lane = branch % 4;
    int stride = lane == 0 ? 115 : (lane == 3 ? 229 : 172);
    uint seed = uint((branch/4)*stride + lane);
    seed ^= seed << 13u;
    return float((seed*(seed*seed*15731u+789221u)+1376312589u) & 0x7fffffffu) / 2147483648.;
}

void main() {
    int id = gl_InstanceID;
    float pixel = 1080. / min(uSize.x, uSize.y);
    vec2 extent = uSize * (.5 * pixel);
    vec2 p;
    vHalfLength = 0.;
    if (uMarks != 1) {
        int part, layer, lane, count;
        float radius, pivot = 0.;
        vec2 scale = vec2(1.);
        if (uMarks == 2) {
            layer = 6; part = 11; count = 32; lane = id%32; radius = id < 128 ? -780. : -850.;
            vec4 sizes = vec4(1.,1.151018,1.065027,1.238373);
            scale = vec2(2.5 * sizes[(id/32)%4]);
        } else if (id < 52) {
            layer = 4; part = 0; count = 52; lane = id; radius = 90.;
            scale = mix(vec2(2.), vec2(2.055556, 2.166667), uAudio.x);
        } else if (id < 244) {
            layer = 0; part = 1 + (id-52)/32; count = 32; lane = (id-52)%32; radius = 216.6667;
            scale = vec2(mix(1.5,.833334,uAudio.x),1.5);
        } else if (id < 372) {
            layer = (id < 308) ? 1 : 2; part = 7; count = 64; lane = (id-244)%64;
            radius = 83.3333; pivot = 47.2222; scale = vec2(1.5);
        } else if (id < 468) {
            layer = 3; part = 8 + (id-372)/48; count = 48; lane = (id-372)%48; radius = 33.3333;
        } else {
            layer = 5; part = 10; count = 48; lane = id-468; radius = -33.*uAudio.z;
        }
        vec2 uv = vec2((gl_VertexID & 2) >> 1, gl_VertexID & 1);
        vec4 bounds = modelBounds(part);
        vec2 local = mix(bounds.xy, bounds.zw, uv) * scale;
        vec2 turn = layer == 6 ? vec2(uTurn[5].x,uBassAccent.x + (id < 128 ? 0. : 3.14)) : uTurn[layer];
        float a = TAU * float(lane) / float(count) + turn.x;
        p = rotation(a) * (vec2(radius, 0.) + rotation(.25*TAU + turn.y) *
                           (local + vec2(0., pivot)));
        // The captured bass layers use twice the projection scale of the kick layers.
        if (layer != 0 && layer != 4 && layer != 6) p *= 2.;
        vLocal = (vec2(part % 4, part / 4) + uv) / vec2(4.,3.);
        vRadius = 0.;
        vInk = uPalette[layer == 6 ? 13 : 1+layer];
        if (layer == 6) vInk.a *= uBassAccent.y;
    } else {
        float a, radius;
        if (id < 248) {
            bool inner = id < 128;
            int lane = inner ? id : id - 128;
            float seed = jumpSeed(lane);
            a = TAU * float(lane) / (inner ? 128. : 120.) + uTime * (inner ? .0288 : -.0288);
            float phase = fract(uTime*.96*mix(.05,.094444,seed) + jumpSeed(lane+248));
            float jump = sin(.5*TAU*phase);
            radius = 800. + jump*(130.5556 + 300.*(1.-seed));
            vRadius = 19.75 * mix(.1,seed,.7);
            vec4 rest = uPalette[inner ? 7 : 8];
            rest.a = mix(rest.a, .5, uAudio.y);
            vInk = mix(rest, uPalette[inner ? 10 : 11], jump);
        } else {
            int lane = id - 248;
            float seed = jumpSeed(lane);
            a = TAU * float(lane) / 512. + .026667 * uTime;
            float phase = uHatPhase[lane/4][lane%4];
            float jump = max(0.,sin(.5*TAU*phase));
            radius = 200. + jump*(419.4444 + 300.*(1.-seed));
            vRadius = max(.001,19.75*seed);
            vInk = mix(uPalette[9],uPalette[12],jump);
        }
        vec2 corner = vec2((gl_VertexID & 2) == 0 ? -1. : 1., (gl_VertexID & 1) == 0 ? -1. : 1.);
        vLocal = corner * (vRadius + pixel);
        p = radius * vec2(cos(a), sin(a)) + vLocal;
    }
    gl_Position = vec4(p * vec2(1.,-1.) / extent, 0., 1.);
}
