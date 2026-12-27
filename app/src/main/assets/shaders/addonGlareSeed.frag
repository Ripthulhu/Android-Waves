#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uSource;
uniform bool uHorizontal, uTranspose, uGaia, uBrushesOnly, uFixedPoint;
uniform float uFootprint, uThreshold, uWhite;
uniform vec3 uBrushBackground;
out vec4 pixel;

void main() {
    ivec2 dst = ivec2(gl_FragCoord.xy);
    // uHorizontal denotes the first pass in canvas space, not necessarily screen X.
    bool reduceX = uHorizontal != uTranspose;
    float lo = float(reduceX ? dst.x : dst.y) * uFootprint;
    int extent = reduceX ? textureSize(uSource, 0).x : textureSize(uSource, 0).y;
    float hi = min(float(extent), lo + uFootprint);
    vec4 sum = vec4(0.);
    for (int i = int(lo); float(i) < hi; i++) {
        vec4 source = texelFetch(uSource, reduceX ? ivec2(i,dst.y) : ivec2(dst.x,i), 0);
        if (uHorizontal && uGaia) {
            vec3 light = source.rgb;
            // Gaia supplies display-encoded radiance. Derive the glare mask before averaging.
            float peak = max(light.r, max(light.g, light.b)) / uWhite;
            float energy = peak * peak;
            // Give the bright disc a tighter halo than the already diffuse atmospheric rim.
            float glareGain = mix(5.5, 3.8, smoothstep(.31, .80, source.a));
            light = mix(light * .25 * clamp(energy - uThreshold, 0., 1.),
                        light * (glareGain / max(peak, 1.)), source.a);
            if (uFixedPoint) {
                float seedPeak = max(light.r, max(light.g, light.b));
                light *= uWhite / max(seedPeak, uWhite);
            }
            source.rgb = light;
        }
        sum += source * (min(float(i+1), hi) - max(float(i), lo));
    }
    vec4 reduced = sum / uFootprint;
    vec3 light = reduced.rgb;
    if (uHorizontal && !uGaia) {
        // The captured threshold draw writes 512 x 1080, before vertical reduction.
        float peak = max(light.r, max(light.g, light.b));
        light *= uWhite / max(peak, uWhite);
        vec3 cutoff = vec3(uThreshold);
        if (uBrushesOnly) {
            // RGB already includes ink coverage. Exclude only the uncovered backdrop's
            // excess over the cutoff so bright paper cannot flash with the music.
            cutoff += (1. - reduced.a) * max(uBrushBackground - uThreshold, 0.);
            if (reduced.a <= 0.) light = vec3(0.);
        }
        light = max(light - cutoff, 0.);
    }
    pixel = vec4(light, 1.);
}
