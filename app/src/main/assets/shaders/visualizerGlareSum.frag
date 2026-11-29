#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uLevels[6];
uniform float uWeight[6];
in vec2 vUV;
out vec4 pixel;

void main() {
    vec3 light = texture(uLevels[0], vUV).rgb * uWeight[0]
               + texture(uLevels[1], vUV).rgb * uWeight[1]
               + texture(uLevels[2], vUV).rgb * uWeight[2]
               + texture(uLevels[3], vUV).rgb * uWeight[3]
               + texture(uLevels[4], vUV).rgb * uWeight[4]
               + texture(uLevels[5], vUV).rgb * uWeight[5];
    pixel = vec4(light, 1.);
}
