#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uSource;
uniform vec2 uStep;
uniform highp ivec2 uPackedRows; // first row, height of the current wave level, or zero for a separate texture
uniform int uRadius;
uniform bool uBounded;
uniform vec3 uWeight[8];
in vec2 vUV;
out vec4 pixel;

void main() {
    if (uPackedRows.y > 0) {
        // Vertical taps land on texel centres. Clamp to this level, never its neighbours.
        ivec2 p = ivec2(gl_FragCoord.xy) + ivec2(0, uPackedRows.x);
        int last = uPackedRows.x + uPackedRows.y - 1;
        vec3 light = texelFetch(uSource, p, 0).rgb * uWeight[0];
        for (int i = 1; i <= uRadius; i++) {
            vec3 pair = texelFetch(uSource, ivec2(p.x, min(p.y + i, last)), 0).rgb
                      + texelFetch(uSource, ivec2(p.x, max(p.y - i, uPackedRows.x)), 0).rgb;
            light += pair * uWeight[i];
        }
        pixel = vec4(light, 1.);
        return;
    }
    vec3 light = texture(uSource, vUV).rgb * uWeight[0];
    // Extending a bright edge texel far outside a tiny glare level can flood the whole sky.
    float before = uStep.x > 0. ? gl_FragCoord.x : gl_FragCoord.y;
    float after = 1. / max(uStep.x,uStep.y) - before;
    for (int i = 1; i <= uRadius; i++) {
        vec2 offset = float(i) * uStep;
        vec3 pair = vec3(0.);
        if (!uBounded || float(i) < after) pair += textureLod(uSource, vUV + offset, 0.).rgb;
        if (!uBounded || float(i) < before) pair += textureLod(uSource, vUV - offset, 0.).rgb;
        light += pair * uWeight[i];
    }
    pixel = vec4(light, 1.);
}
