#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
in vec4 vColour;
in float vRadius, vAcross, vAlong;
flat in float vTaper;
uniform int uKind;
uniform vec2 uSize;
uniform float uOpacity;
out vec4 outColor;

void main() {
    float tip = min(vAlong,1.-vAlong);
    float radius = vRadius * gl_FragCoord.w;
    if (vTaper > 0.) radius *= min(1.,tip/(.5*vTaper));
    float d = abs(vAcross) * gl_FragCoord.w;
    float core = clamp(radius + .5 - d, 0., min(1., 2. * radius));
    float endCover = vTaper > 0. ? smoothstep(0.,max(.001,.5 * fwidth(vAlong)),tip) : 1.;
    float alpha = vColour.a * core * endCover;
    if (uKind == 2) {
        // Each native ribbon quad also draws its two longitudinal edges as one-pixel lines.
        float line = min(uSize.x, uSize.y) / 1080.;
        float side = vAcross * gl_FragCoord.w;
        vec2 cover = clamp(.5 * line + .5 - abs(side + vec2(-radius, radius)), 0., min(1., line));
        vec2 transmit = 1. - vColour.a * cover;
        alpha = 1. - (1. - alpha) * transmit.x * transmit.y;
    }
    outColor = vec4(vColour.rgb * alpha, alpha * uOpacity);
}
