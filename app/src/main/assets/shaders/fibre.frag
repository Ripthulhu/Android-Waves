#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
in vec4 vColour;
in float vDistance;
flat in float vHalfWidth;
uniform float uLight, uOpacity;
out vec4 colour;

void main() {
    float pixel = max(fwidth(vDistance), .0001);
    float coverage = clamp((vHalfWidth - abs(vDistance)) / pixel + .5, 0.0, min(1.0, 2.0 * vHalfWidth / pixel));
    float alpha = coverage * vColour.a;
    colour = vec4(vColour.rgb * (uLight * alpha), uOpacity * alpha);
}
