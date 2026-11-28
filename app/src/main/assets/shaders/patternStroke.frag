#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
in vec2 vLocal;
flat in float vHalfLength, vRadius;
flat in vec4 vInk;
uniform float uLight;
out vec4 outColor;

void main() {
    vec2 offset = vec2(max(abs(vLocal.x) - vHalfLength, 0.), vLocal.y);
    float distance = length(offset) - vRadius;
    float pixel = max(fwidth(distance), .001);
    float coverage = clamp(.5 - distance / pixel, 0., min(1., 2. * vRadius / pixel));
    float alpha = coverage * vInk.a;
    outColor = vec4(vInk.rgb * (alpha * uLight), alpha * min(1., uLight));
}
