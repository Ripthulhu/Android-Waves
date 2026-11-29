#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
in vec2 vLocal;
flat in vec3 vPigment;
out vec4 outColor;
void main() {
    float edge = 1.-length(vLocal);
    float coverage = clamp(.5+edge/max(fwidth(edge),.0001),0.,1.);
    float alpha = .5*coverage;
    outColor = vec4(vPigment*alpha,alpha);
}
