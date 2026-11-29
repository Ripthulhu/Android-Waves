#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
in float vAlpha;
out vec4 colour;
void main() { colour = vec4(0.0, 0.0, 0.0, vAlpha); }
