#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform vec2 uSize;
uniform vec3 uAudio;
uniform float uTime;
uniform int uMarks, uSegments;
out vec2 vLocal;
flat out float vHalfLength, vRadius;
flat out vec4 vInk;
const float TAU = 6.283185307;

mat2 rotation(float angle) {
    float c = cos(angle), s = sin(angle);
    return mat2(c, s, -s, c);
}

void main() {
    int id = gl_InstanceID;
    float pixel = 1080. / min(uSize.x, uSize.y);
    vec2 extent = uSize * (.5 * pixel);
    vec2 p;
    vHalfLength = 0.;
    if (uMarks == 0) {
        // Counter-rotating ellipses make the interlocking outer shells and the smaller iris.
        int lane, count;
        float radius, turn, lean;
        vec2 axes;
        if (id < 32) {
            lane = id; count = 32; radius = 213.; axes = vec2(122., 28.);
            lean = .29; turn = .12; vRadius = 3.4; vInk = vec4(.24,.36,.28,.55);
        } else if (id < 96) {
            lane = id-32; count = 64; radius = 225.; axes = vec2(89., 41.);
            lean = -.44; turn = -.082; vRadius = 2.8; vInk = vec4(.028,.33,.44,.65);
        } else if (id < 160) {
            lane = id-96; count = 64; radius = 178.; axes = vec2(72., 34.);
            lean = .66; turn = .09; vRadius = 2.7; vInk = vec4(.04,.30,.39,.45);
        } else if (id < 208) {
            lane = id-160; count = 48; radius = 130.; axes = vec2(36., 11.);
            lean = -.35; turn = -.17; vRadius = 3.; vInk = vec4(.28,.53,.39,.47);
        } else if (id < 260) {
            lane = id-208; count = 52; radius = 88.; axes = vec2(59., 38.);
            lean = .35; turn = .14; vRadius = 2.25; vInk = vec4(.93,.23,.14,.80);
        } else {
            lane = id-260; count = 48; radius = 141.; axes = vec2(22., 8.);
            lean = -.39; turn = -.16; vRadius = 2.; vInk = vec4(.89,.32,.20,.58);
        }
        float a = TAU * float(lane) / float(count) + turn * uTime + turn * 1.2 * uAudio.y;
        float t = TAU * float(gl_VertexID / 2) / float(uSegments);
        float swing = lean + .31 * sin(.41 * uTime + lean * 3.) + lean * uAudio.y;
        axes *= vec2(1. + .18 * uAudio.z, 1. + .26 * uAudio.x);
        radius *= 1. + .12 * uAudio.x;
        mat2 orient = rotation(a + swing);
        vec2 tangent = orient * vec2(-axes.x * sin(t), axes.y * cos(t));
        float side = (gl_VertexID & 1) == 0 ? -1. : 1.;
        float offset = side * (vRadius + pixel);
        p = radius * vec2(cos(a), sin(a)) + orient * (axes * vec2(cos(t), sin(t)));
        p += normalize(vec2(-tangent.y, tangent.x)) * offset;
        vLocal = vec2(0., offset);
    } else {
        float a, radius;
        if (id < 248) {
            // The two loose satellite rings pass in and out of the long edges of the screen.
            bool inner = id < 128;
            float n = float(inner ? id : id - 128);
            a = TAU * n / (inner ? 128. : 120.) + uTime * (inner ? .026 : -.019);
            float phase = 2.39996 * n;
            radius = max(extent.x, extent.y) * (.95 + .08 * sin(.56 * uTime + phase));
            radius += (inner ? 32. : 85.) * sin(3. * a + .35 * uTime) + 48. * uAudio.x;
            vRadius = 3. + 7. * (.5 + .5 * sin(phase)) + 6. * uAudio.z;
            vInk = vec4(.99,.36,.34, .12 + .69 * (.5 + .5 * sin(phase + uTime * .5)));
        } else {
            float n = float(id - 248);
            a = TAU * n / 192. - .07 * uTime;
            float jump = max(0., sin(4.2 * uTime + n * 2.40));
            radius = 200. + uAudio.z * jump * (26. + 94. * fract(n * .618));
            vRadius = 1.5 + 3.5 * jump;
            vInk = vec4(.18,.54,.57, .65 * smoothstep(.20,.75,uAudio.z) * jump);
        }
        vec2 corner = vec2((gl_VertexID & 2) == 0 ? -1. : 1., (gl_VertexID & 1) == 0 ? -1. : 1.);
        vLocal = corner * (vRadius + pixel);
        p = radius * vec2(cos(a), sin(a)) + vLocal;
    }
    gl_Position = vec4(p / extent, 0., 1.);
}
