#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uLevels[6];
uniform float uWeight[6];
in vec2 vUV;
out vec4 pixel;

#include "glareSample.glsl"

void main() {
    vec3 light = glareSample(uLevels[0], vUV) * uWeight[0]
               + glareSample(uLevels[1], vUV) * uWeight[1]
               + glareSample(uLevels[2], vUV) * uWeight[2]
               + glareSample(uLevels[3], vUV) * uWeight[3]
               + glareSample(uLevels[4], vUV) * uWeight[4]
               + glareSample(uLevels[5], vUV) * uWeight[5];
    pixel = vec4(light, 1.);
}
