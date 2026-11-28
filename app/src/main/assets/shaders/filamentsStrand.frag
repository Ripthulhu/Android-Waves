#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform vec3 uAudio;
uniform float uLight;
uniform float uStrandScale;
in float vOffset, vPulse;
flat in vec3 vTint;
out vec4 outColor;

void main() {
    // Convert the strip's interpolated offset to distance normal to the curve, in pixels.
    float distancePx = abs(vOffset) / max(length(vec2(dFdx(vOffset), dFdy(vOffset))), 0.001);
    float width = 0.64 * uStrandScale;
    float core = clamp(width + 0.5 - distancePx, 0.0, min(1.0, 2.0 * width));
    float halo = 1.0 - smoothstep(0.0, 3.4 * uStrandScale, distancePx);
    float alpha = 0.85 * core + 0.15 * halo * halo;
    float crest = abs(fract(vPulse + 0.5) - 0.5);
    float glint = uAudio.z * (1.0 - smoothstep(0.005, 0.047, crest));
    vec3 tint = mix(0.76 * vTint, vTint * 1.12 + vec3(0.26), glint);
    outColor = vec4(tint * alpha * uLight, alpha * min(uLight, 1.0));
}
