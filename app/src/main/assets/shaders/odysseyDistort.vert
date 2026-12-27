#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform vec2 uExtent;
uniform bool uSideways;
out vec2 vUV;

void main() {
    vUV = vec2(gl_VertexID >> 1, gl_InstanceID + (gl_VertexID & 1)) / 64.;
    vec2 p = 2. * vUV - 1.;
    // Native UVs run opposite the screen Y axis. The negative Y displacement
    // therefore pushes the image outwards. Saturate outside the authored corners.
    float radius = min(length(p * uExtent), 1.41421356);
    vec2 stretch = uSideways ? vec2(2., 1.) : vec2(1.14, 1.);
    vec2 bend = uSideways ? vec2(800., 0.) : vec2(-75.555565, 208.888916);
    gl_Position = vec4(p * (stretch + radius * bend / vec2(960., 540.)), 0., 1.);
}
