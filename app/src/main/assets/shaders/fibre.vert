#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uField;
uniform vec4 uSeeds[50], uParams[11], uPhase;
uniform vec2 uSize;
uniform vec2 uBend;
uniform int uCount, uExtraPoints;
out vec4 vColour;
out float vDistance;
flat out float vHalfWidth;

float field(vec2 p) {
    vec2 mirrored = 1.0 - abs(mod(p, 2.0) - 1.0);
    vec2 grid = clamp(mirrored * 127.0, 0.0, 127.0);
    vec4 corners = texelFetch(uField, ivec2(grid), 0);
    vec2 f = fract(grid);
    return mix(mix(corners.x, corners.y, f.x), mix(corners.z, corners.w, f.x), f.y);
}

void main() {
    int hair = gl_InstanceID, point = gl_VertexID / 2 - uExtraPoints;
    float seed = uSeeds[hair / 4][hair % 4];
    ivec4 slots = ivec4(uParams[7] + .5);
    int slot = hair % max(1, slots.x + slots.y + slots.z + slots.w);
    int channel = slot < slots.x ? 0 : slot < slots.x + slots.y ? 1 : slot < slots.x + slots.y + slots.z ? 2 : 3;
    float t = float(point) / 127.0, u = float(point) / 128.0;
    if ((hair & 1) != 0) { t = 1.0 - t; u = 1.0 - u; }

    vec4 shape = uParams[0]; // height, frequency, strand spacing, cohesion
    vec4 base = uParams[1];  // separation, tilt, tilt frequency, tint strength
    float baseline = seed * base.x;
    // The original worker starts the tilt sample row anew at each 128-strand job.
    int batch = hair / 128;
    float row = float(hair % 128) / float(min(128, uCount - batch * 128)) * base.z;
    float arc = field(vec2(u * shape.y + uPhase.y + float(hair) * shape.z, baseline * shape.w + uPhase.x));
    float tilt = mix(field(vec2(uPhase.z, row)), field(vec2(uPhase.z, row + .3)), t);
    float center = baseline + base.y * tilt + shape.x * arc;
    float delta = mod(uPhase.w + 2.0, 4.0) - 2.0 - seed;
    float tint = max(0.0, 1.0 - abs(delta) / max(.00001, delta >= 0.0 ? uParams[3].w : uParams[4].w));
    // The strand worker packs each vertex to RGBA8 before interpolation and blending.
    vec4 colour = vec4(mix(uParams[3].rgb, uParams[4].rgb, base.w * tint), uParams[6][channel]);
    vColour = floor(clamp(colour, 0.0, 1.0) * 255.0) / 255.0;
    vHalfWidth = uParams[5][channel] * .5;
    float side = (gl_VertexID & 1) == 0 ? 1.0 : -1.0;
    vec2 landscape = vec2(max(uSize.x, uSize.y), min(uSize.x, uSize.y));
    vec2 canvas = vec2(1920.0, 1080.0);
    float screenScale = uSize.x >= uSize.y ? uSize.y / canvas.y : max(landscape.x / canvas.x, landscape.y / canvas.y);
    vDistance = side * (vHalfWidth + 1.0 / screenScale);
    vec2 position = vec2(mix(-960.0, 960.0, t), center);

    vec4 transform = uParams[8]; // translation, rotation, x scale
    vec4 material = uParams[9];  // y scale, shader, parameters 0–1
    vec4 extra = uParams[10];    // shader parameters 2–5
    int shader = int(material.y + .5);
    // Both sides must sample the same cell. Otherwise the modulo seam can pull
    // a thin strand apart, and changing the antialiasing margin moves the seam.
    if (shader != 1) position.y += vDistance;
    if (shader == 3) {
        vec2 angle = .01 * position + float(hair) * extra.xy + uBend;
        position += material.zw * vec2(sin(angle.x), cos(angle.y));
    }
    float sn = sin(transform.z), cs = cos(transform.z);
    vec2 scaled = position * vec2(transform.w, material.x);
    vec2 clip = (vec2(dot(scaled, vec2(cs, -sn)), -dot(scaled, vec2(sn, cs))) + transform.xy) / vec2(960, 540);
    if (shader == 1) {
        if (abs(material.z) > .00001) {
            vec2 cell = clip + float(hair);
            clip += sign(cell) * mod(abs(cell), abs(material.z)) * vec2(material.w, extra.x);
        }
        clip -= vec2(sn, cs) * (material.x * vDistance) / vec2(960, 540);
    } else if (shader == 2) {
        vColour.a = step(fract(clip.x * material.w + sin(float(hair)) + extra.x), material.z);
    } else if (shader == 4) {
        clip += material.zw * step(vec2(sin(position.x), cos(position.x)), extra.xy);
    }
    clip *= canvas * screenScale / landscape;
    if (uSize.y > uSize.x) clip = vec2(-clip.y, clip.x);
    gl_Position = vec4(clip, 0.0, 1.0);
}
