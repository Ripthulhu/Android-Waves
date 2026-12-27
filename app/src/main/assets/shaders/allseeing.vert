#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform vec2 uSize;
uniform vec3 uAudio;
uniform vec3 uKick; // k01 filtered K0, k02 K5 grid and K7 stretch
uniform vec3 uDotResponse; // S1 size, S5 tint, S6 grid and stretch
uniform int uFirstMark;
uniform vec4 uBallXY[32];
uniform float uBallOpacity;
uniform int uBallVariant;
uniform vec4 uSnare; // global angle, local angle, wobble phase, opacity
uniform vec2 uOrbit;
uniform vec4 uJumpPhase[32];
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
    // Keep the outside orbits visible on near-square surfaces without changing
    // the centre masks or the stock 16:9 camera.
    float orbitFit = min(1., max(extent.x, extent.y) / 960.);
    vec2 p;
    vHalfLength = 0.;
    if (uMarks == 4) {
        // A strip follows each of the 27 S0 loops. Widen its inside edge at
        // seven equally spaced points and bend both edges together.
        int stepIndex = (gl_VertexID / 2) % 168;
        float angle = TAU * float(stepIndex) / 168.;
        vec2 q = vec2(cos(angle), sin(angle));
        float orbit = TAU * float(id) / 27. + uSnare.x;
        float bead = max(0., 1. - abs(float(stepIndex % 24) - 12.) / 2.5);
        vRadius = 12.5;
        bool inside = (gl_VertexID & 1) == 0;
        float edge = (inside ? -1. : 1.) * (vRadius + pixel);
        vLocal = vec2(0., edge);
        vec2 ring = q * (173. + edge - (inside ? 20. * bead : 0.));
        ring += 15. * sin(5. * (q + 1.) + uSnare.z);
        p = rotation(orbit) * (vec2(400.,0.) + rotation(.25*TAU + uSnare.y) * ring);
        vec3 colour = uBallVariant == 0 ? uPalette[5].rgb
                    : (uBallVariant == 1 || uBallVariant == 3 ? uPalette[7].rgb : uPalette[13].rgb);
        vInk = vec4(colour, uSnare.w);
    } else if (uMarks == 3) {
        int lane = id % 63;
        vec4 pair = uBallXY[lane/2];
        vec2 centre = (lane & 1) == 0 ? pair.xy : pair.zw;
        // The recorded H5 meshes have 35, 17 and 12 sides, all 3.18 units thick.
        int sides = lane < 21 ? 35 : (lane < 42 ? 17 : 12);
        float radius = lane < 21 ? 55.67 : (lane < 42 ? 26.69 : 12.20);
        float a = TAU * float(min(gl_VertexID / 2, sides)) / float(sides);
        vRadius = 1.59;
        float edge = ((gl_VertexID & 1) == 0 ? -1. : 1.) * (vRadius + pixel);
        vLocal = vec2(0., edge);
        p = centre + vec2(cos(a), sin(a)) * (radius + edge);
        vec3 colour = uPalette[5].rgb;
        if (uBallVariant == 1) colour = uPalette[7].rgb;
        if (uBallVariant == 2) colour = uPalette[3].rgb;
        if (uBallVariant == 3) colour = vec3(160.,43.,91.) / 255.;
        if (uBallVariant == 4) colour = vec3(142.,id + uFirstMark < 63 ? 26. : 16.,117.) / 255.;
        vInk = vec4(colour, uBallOpacity);
    } else if (uMarks != 1) {
        int part, layer, lane, count;
        float radius, pivot = 0.;
        vec2 scale = vec2(1.);
        if (uMarks == 2) {
            layer = 6; part = 11; count = 32; lane = id%32; radius = id < 128 ? -780. : -850.;
            vec4 sizes = vec4(1.,1.151018,1.065027,1.238373);
            scale = vec2(2.5 * sizes[(id/32)%4]);
        } else if (id < 52) {
            layer = 4; part = 0; count = 52; lane = id; radius = 90.;
            scale = mix(vec2(2.), vec2(2.055556, 2.166667), uKick.x);
        } else if (id < 244) {
            layer = 0; part = 1 + (id-52)/32; count = 32; lane = (id-52)%32; radius = 216.6667;
            // Both width rules contribute a change from k02's resting scale.
            scale = vec2(1.5 + (.833334 - 1.5)*uAudio.x + (10. - 1.5)*uKick.z, 1.5);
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
        if (layer == 0 && uKick.y > 0.) {
            // Apply the 8-bit projection grid to the k02 silhouette corners.
            vec2 grid = vec2(960., 540.) * .035638;
            p = mix(p, round(p / grid) * grid, uKick.y);
        }
        // The captured bass layers use twice the projection scale of the kick layers.
        if (layer != 0 && layer != 4 && layer != 6) p *= 2.;
        if (layer == 6) p *= orbitFit;
        vLocal = (vec2(part % 4, part / 4) + uv) / vec2(4.,3.);
        vRadius = 0.;
        vInk = uPalette[layer == 6 ? 13 : 1+layer];
        if (layer == 6) vInk.a *= uBassAccent.y;
    } else {
        id += uFirstMark;
        float a, radius;
        vec2 corner = vec2((gl_VertexID & 2) == 0 ? -1. : 1., (gl_VertexID & 1) == 0 ? -1. : 1.);
        if (id < 248) {
            bool inner = id < 128;
            int lane = inner ? id : id - 128;
            float seed = jumpSeed(lane);
            a = TAU * float(lane) / (inner ? 128. : 120.) + (inner ? uOrbit.x : -uOrbit.x);
            float phase = uJumpPhase[lane/4][lane%4];
            float jump = sin(.5*TAU*phase);
            radius = orbitFit * (800. + jump*(130.5556 + 300.*(1.-seed)));
            vec2 scale = vec2(mix(.1, 10., uDotResponse.x));
            if (!inner) scale = mix(scale, vec2(.1, 1.444445), uDotResponse.z);
            scale = mix(scale, vec2(seed), .7);
            vRadius = 19.75 * orbitFit * scale.x;
            vec4 rest = uPalette[inner ? 7 : 8];
            rest.rgb = mix(rest.rgb, vec3(42.,49.,53.) / 255., uDotResponse.y);
            rest.a = mix(rest.a, .5, uAudio.y);
            vInk = mix(rest, uPalette[inner ? 10 : 11], jump);
            vec2 centre = radius * vec2(cos(a), sin(a));
            if (inner && uDotResponse.z > 0.) {
                // The original 37-sided disc snaps projected vertices independently.
                float theta = a + TAU * float(gl_VertexID - 1) / 37.;
                vLocal = gl_VertexID == 0 ? vec2(0.) : vec2(cos(theta), sin(theta)) * (vRadius + pixel);
                p = centre + vLocal;
                vec2 grid = vec2(.008984, .01) * vec2(960., 540.) * orbitFit;
                p = mix(p, round(p / grid) * grid, uDotResponse.z);
            } else {
                vLocal = corner * (vRadius + pixel);
                p = centre + rotation(a + .25*TAU) * (vLocal * vec2(1., scale.y / scale.x));
            }
        } else {
            int lane = id - 248;
            float seed = jumpSeed(lane);
            a = TAU * float(lane) / 512. + uOrbit.y;
            float phase = uHatPhase[lane/4][lane%4];
            float jump = max(0.,sin(.5*TAU*phase));
            radius = 200. + jump*(419.4444 + 300.*(1.-seed));
            vRadius = max(.001,19.75*seed);
            vInk = mix(uPalette[9],uPalette[12],jump);
            vLocal = corner * (vRadius + pixel);
            p = radius * vec2(cos(a), sin(a)) + vLocal;
        }
    }
    gl_Position = vec4(p * vec2(1.,-1.) / extent, 0., 1.);
}
