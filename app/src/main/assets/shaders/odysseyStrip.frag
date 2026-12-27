#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
flat in vec3 vBirth;
flat in vec4 vExitWeights, vAlphas;
in float vRadius, vAcross, vAlong;
flat in float vTaper;
uniform int uKind;
uniform vec2 uSize;
uniform float uOpacity, uLight;
uniform vec4 uExit;
out vec4 outColor;

void main() {
    float tip = min(vAlong,1.-vAlong);
    float radius = vRadius * gl_FragCoord.w;
    vec4 weights = vec4(1.-vAlong, 0., 0., vAlong);
    if (vTaper > 0.) {
        // Interpolate across the two tips and the centre using the same local
        // depths as their widths. Keep one antialiased quad per strip.
        float shoulder = .5*vTaper;
        vec3 span = vec3(shoulder, max(.00001, 1.-vTaper), shoulder);
        vec3 t = clamp((vAlong - vec3(0.,shoulder,1.-shoulder)) / span, 0., 1.);
        weights = vec4(1.,t) - vec4(t,0.);
        radius *= min(t.x,1.-t.z);
    }
    vec3 colour = mix(vBirth, uExit.rgb * uLight, dot(vExitWeights, weights));
    float opacity = clamp(dot(vAlphas, weights),0.,1.);
    float d = abs(vAcross) * gl_FragCoord.w;
    float core = clamp(radius + .5 - d, 0., min(1., 2. * radius));
    float endCover = vTaper > 0. ? smoothstep(0.,max(.001,.5 * fwidth(vAlong)),tip) : 1.;
    float alpha = opacity * core * endCover;
    if (uKind == 2) {
        // Each native ribbon quad also draws its two longitudinal edges as one-pixel lines.
        float line = min(uSize.x, uSize.y) / 1080.;
        float side = vAcross * gl_FragCoord.w;
        vec2 cover = clamp(.5 * line + .5 - abs(side + vec2(-radius, radius)), 0., min(1., line));
        vec2 transmit = 1. - opacity * cover;
        alpha = 1. - (1. - alpha) * transmit.x * transmit.y;
    }
    outColor = vec4(colour * alpha, alpha * uOpacity);
}
