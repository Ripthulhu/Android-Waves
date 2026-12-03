#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uSource;
uniform bool uHorizontal, uGaia, uBrushesOnly, uFixedPoint;
uniform float uFootprint, uThreshold, uWhite;
out vec4 pixel;

void main() {
    ivec2 dst = ivec2(gl_FragCoord.xy);
    float lo = float(uHorizontal ? dst.x : dst.y) * uFootprint;
    int extent = uHorizontal ? textureSize(uSource, 0).x : textureSize(uSource, 0).y;
    float hi = min(float(extent), lo + uFootprint);
    vec3 sum = vec3(0.);
    for (int i = int(lo); float(i) < hi; i++) {
        vec4 source = texelFetch(uSource, uHorizontal ? ivec2(i,dst.y) : ivec2(dst.x,i), 0);
        vec3 light = source.rgb;
        if (uHorizontal) {
            if (uGaia) {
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
            } else {
                float peak = max(light.r, max(light.g, light.b));
                light *= uWhite / max(peak, uWhite);
                light = max(light - uThreshold, 0.);
                // The brush scene keeps its backdrop at zero coverage, even on bright presets.
                if (uBrushesOnly) light *= source.a;
            }
        }
        sum += light * (min(float(i+1), hi) - max(float(i), lo));
    }
    pixel = vec4(sum / uFootprint, 1.);
}
