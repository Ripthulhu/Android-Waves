#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uField;
uniform vec2 uSize;
uniform float uRadius, uPhase;
uniform int uRound;
out float vAlpha;

float strength(vec2 xy) {
    vec2 mirror = 1.0 - abs(mod(xy, 2.0) - 1.0);
    return .5 + .5 * textureLod(uField, (mirror * 127.0 + .5) / 128.0, 0.0).r;
}

void main() {
    float angle = 6.28318530718 * float((gl_VertexID % 256) / 2) / 127.0;
    vec2 direction = vec2(cos(angle), sin(angle));
    vAlpha = gl_VertexID >= 256 ? 1.0 : float(gl_VertexID & 1);
    float radius = uRadius;
    if (uRound != 0) {
        radius += 200.0 * strength(vec2(uPhase, 0.0));
        radius += vAlpha * (500.0 + 200.0 * strength(vec2(0.0)));
    } else {
        radius += vAlpha * (307.330505 + 250.0 * strength(.25 * direction));
    }
    float scale = uSize.y / 1080.0;
    // Continue the opaque edge of the shade past the corners of ultrawide frames.
    if (gl_VertexID >= 256 && (gl_VertexID & 1) != 0)
        radius = max(radius, .501 * length(uSize / vec2(3.5, 1.0)) / scale);
    gl_Position = vec4(direction * vec2(3.5, 1.0) * radius * 2.0 * scale / uSize, 0.0, 1.0);
}
