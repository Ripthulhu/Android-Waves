#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
in vec3 vColour;
in float vRadius, vAcross, vAlong, vHalo;
out vec4 outColor;

void main() {
    float tip = min(vAlong,1.-vAlong);
    float radius = vRadius * smoothstep(0.,.07,tip);
    float d = abs(vAcross);
    float core = clamp(radius + .5 - d, 0., min(1., 2. * radius));
    float halo = 1. - smoothstep(0.,vHalo,max(0.,d-radius));
    float endCover = smoothstep(0.,max(.001,.5 * fwidth(vAlong)),tip);
    float peak = max(vColour.r,max(vColour.g,vColour.b));
    outColor = vec4(vColour * (core + .26 * peak * halo * halo * min(1.,radius)) * endCover, 0.);
}
