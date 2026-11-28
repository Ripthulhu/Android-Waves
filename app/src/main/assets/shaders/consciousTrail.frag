#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform float uLight;
in float vAcross, vAge;
flat in vec3 vPigment;
out vec4 outColor;

void main() {
    float edge = 1. - abs(vAcross);
    float coverage = smoothstep(0., max(.038, fwidth(vAcross)), edge);
    float opacity = coverage * (.84 - .29*vAge) * (1.-smoothstep(.69,1.,vAge));
    outColor = vec4(vPigment * (opacity * uLight),opacity * min(1.,uLight));
}
