#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uLevels[8];
uniform float uWeight[8];
uniform int uCount;
uniform float uGaiaWhite;
uniform bool uGaiaHdr;
in vec2 vUV;
out vec4 pixel;

#include "glareSample.glsl"

void main() {
    vec3 light = glareSample(uLevels[0], vUV) * uWeight[0];
    if (uCount > 1) light += glareSample(uLevels[1], vUV) * uWeight[1];
    if (uCount > 2) light += glareSample(uLevels[2], vUV) * uWeight[2];
    if (uCount > 3) light += glareSample(uLevels[3], vUV) * uWeight[3];
    if (uCount > 4) light += glareSample(uLevels[4], vUV) * uWeight[4];
    if (uCount > 5) light += glareSample(uLevels[5], vUV) * uWeight[5];
    if (uCount > 6) light += glareSample(uLevels[6], vUV) * uWeight[6];
    if (uCount > 7) light += glareSample(uLevels[7], vUV) * uWeight[7];
    if (uGaiaWhite > 0.) {
        if (uGaiaHdr) {
            // Let the halo climb smoothly above diffuse white without clipping its channels.
            vec3 relative = light / uGaiaWhite;
            const float knee = .85;
            const float room = .98;
            vec3 excess = max(relative - knee, 0.);
            light = uGaiaWhite * (min(relative, knee) + room * excess / (room + excess));
        } else {
            light = min(light, vec3(uGaiaWhite));
        }
    }
    pixel = vec4(light, 1.);
}
