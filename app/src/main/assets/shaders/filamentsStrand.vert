#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform vec2 uSize;
uniform int uExtraSegments, uSubdivisions;
uniform float uPhase;
uniform float uStrandScale;
uniform vec3 uAudio;
out float vOffset, vPulse;
flat out vec3 vTint;

void main() {
    const float tau = 6.283185307;
    float t = uPhase * tau;
    int bank = gl_InstanceID / 12;
    float lane = float(gl_InstanceID % 12) / 11.0;
    float side = (bank & 1) == 0 ? -1.0 : 1.0;
    float outer = float(bank >> 1);
    float shortSide = min(uSize.x, uSize.y);
    float aspect = max(uSize.x, uSize.y) / shortSide;
    // Continue the same sampling grid beyond the original frame on wider screens.
    float index = float(gl_VertexID >> 1) / float(uSubdivisions) - float(uExtraSegments);
    float x = (index / 64.0 - 1.0) * min(aspect, 16.0 / 9.0);

    // The strands part around a rounded diamond and rejoin on its far side.
    float dx = x - 0.11 * sin(t * 2.0);
    float reach = 0.65 + 0.27 * uAudio.x + 0.18 * outer + 0.12 * lane;
    float ramp = 1.0 - (sqrt(dx * dx + 0.0036) - 0.06) / reach;
    float diamond = 0.5 * (ramp + sqrt(ramp * ramp + 0.012));
    float opening = (0.28 + 0.21 * uAudio.x) * diamond;
    float spine = 0.095 * x + 0.11 * sin(1.22 * x + t * 2.0);
    float fan = 0.13 + 0.13 * diamond + 0.05 * sin(x * 1.6 + t * 3.0 + side);
    float curl = sin(x * 2.2 - t * 4.0 + side * 1.1);
    float ripple = sin(4.1 * x + t * 5.0 + lane * 1.6 + float(bank) * 1.8);
    float y = spine + side * (0.018 + opening + lane * fan
              + outer * (0.085 + 0.16 * curl)) + (0.012 + 0.077 * uAudio.y) * ripple;

    // Ease only the highest arches into the frame. Keep the slope continuous
    // and let the tails continue offscreen in the original direction.
    float excess = max(abs(y) - 0.80, 0.0);
    y -= sign(y) * excess * excess / (0.28 + excess) * (1.0 - smoothstep(0.75, 1.75, abs(x)));

    vOffset = ((gl_VertexID & 1) == 0 ? -1.0 : 1.0) * (4.8 * uStrandScale + 1.5);
    y += vOffset * 2.0 / shortSide;
    vec2 clip = vec2(x / aspect, y);
    if (uSize.y > uSize.x) clip = vec2(-clip.y, clip.x);
    gl_Position = vec4(clip, 0.0, 1.0);

    vec3 mint = vec3(0.33, 0.91, 0.76);
    vec3 ice = vec3(0.39, 0.65, 1.00);
    vec3 amber = vec3(0.99, 0.63, 0.27);
    vTint = mix(bank == 3 ? amber : (bank == 1 ? ice : mint), vec3(0.86, 0.95, 1.0),
                0.17 * lane);
    vPulse = 0.29 * side * x - 9.0 * uPhase + 0.39 * lane + 0.23 * float(bank);
}
