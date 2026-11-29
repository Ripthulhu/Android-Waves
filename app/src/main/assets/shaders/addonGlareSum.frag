#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uLevels[8];
uniform float uWeight[8];
uniform int uCount;
uniform float uGaiaWhite;
in vec2 vUV;
out vec4 pixel;

void main() {
    vec3 light = texture(uLevels[0], vUV).rgb * uWeight[0];
    if (uCount > 1) light += texture(uLevels[1], vUV).rgb * uWeight[1];
    if (uCount > 2) light += texture(uLevels[2], vUV).rgb * uWeight[2];
    if (uCount > 3) light += texture(uLevels[3], vUV).rgb * uWeight[3];
    if (uCount > 4) light += texture(uLevels[4], vUV).rgb * uWeight[4];
    if (uCount > 5) light += texture(uLevels[5], vUV).rgb * uWeight[5];
    if (uCount > 6) light += texture(uLevels[6], vUV).rgb * uWeight[6];
    if (uCount > 7) light += texture(uLevels[7], vUV).rgb * uWeight[7];
    // Keep the coloured fringe below scene white. The solar disc itself supplies the HDR peak.
    if (uGaiaWhite > 0.) light = min(light, vec3(uGaiaWhite));
    pixel = vec4(light, 1.);
}
