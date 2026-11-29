#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uSource;
uniform vec2 uStep;
uniform int uRadius;
uniform vec3 uWeight[8];
in vec2 vUV;
out vec4 pixel;

void main() {
    vec3 light = texture(uSource, vUV).rgb * uWeight[0];
    for (int i = 1; i <= uRadius; i++) {
        vec2 offset = float(i) * uStep;
        light += (texture(uSource, vUV + offset).rgb + texture(uSource, vUV - offset).rgb) * uWeight[i];
    }
    pixel = vec4(light, 1.);
}
