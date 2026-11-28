#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
in vec2 vUV;
uniform vec2 uSize;
uniform float uLight;
out vec4 outColor;

void main() {
    vec2 p = (2.0 * vUV - 1.0) * uSize / min(uSize.x, uSize.y);
    if (uSize.y > uSize.x) p = vec2(p.y, -p.x);
    // Two pools of color leave a dark recess between the bundles.
    vec2 cool = (p - vec2(-0.80, 0.12)) * vec2(0.80, 2.2);
    vec2 warm = (p - vec2(0.95, -0.22)) * vec2(1.0, 2.8);
    vec3 sky = vec3(0.014, 0.024, 0.049);
    sky += vec3(0.009, 0.064, 0.074) / (1.0 + dot(cool, cool));
    sky += vec3(0.054, 0.020, 0.008) / (1.0 + dot(warm, warm));
    outColor = vec4(sky * uLight, 1.0);
}
