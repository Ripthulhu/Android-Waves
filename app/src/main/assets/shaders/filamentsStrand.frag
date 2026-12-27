#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform vec3 uAudio;
uniform vec2 uLight;
uniform float uStrandScale;
in float vOffset, vPulse;
flat in vec3 vTint;
out vec4 outColor;

void main() {
    // A diagonal line sweeps a trapezoid across a square pixel. Integrate both
    // core edges against that footprint rather than a one-dimensional ramp.
    vec2 gradient = abs(vec2(dFdx(vOffset), dFdy(vOffset)));
    float invLength = inversesqrt(max(dot(gradient, gradient), 1e-6));
    float distancePx = abs(vOffset) * invLength;
    float major = max(gradient.x, gradient.y) * invLength;
    float minor = min(gradient.x, gradient.y) * invLength;
    vec2 edges = 0.64 * uStrandScale + vec2(distancePx, -distancePx);
    vec2 span = min(abs(edges), vec2(0.5 * (major + minor)));
    vec2 cap = max(span - 0.5 * (major - minor), vec2(0.0));
    vec2 area = span - cap * cap / max(2.0 * minor, 1e-6);
    float core = clamp(dot(sign(edges), area) / max(major, 1e-6), 0.0, 1.0);
    float halo = 1.0 - smoothstep(0.0, 3.4 * uStrandScale, distancePx);
    float alpha = 0.85 * core + 0.15 * halo * halo;
    float crest = abs(fract(vPulse + 0.5) - 0.5);
    float glint = uAudio.z * (1.0 - smoothstep(0.005, 0.047, crest));
    vec3 tint = mix(0.76 * vTint, vTint * 1.12 + vec3(0.26), glint);
    outColor = vec4(tint * alpha * uLight.x, alpha * uLight.y);
}
