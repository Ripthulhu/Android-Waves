#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uSource;
uniform vec2 uStep;
uniform int uRadius;
uniform bool uBounded;
uniform vec3 uWeight[8];
in vec2 vUV;
out vec4 pixel;

void main() {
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
