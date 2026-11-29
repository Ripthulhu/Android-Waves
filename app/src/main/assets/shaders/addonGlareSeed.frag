#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uSource;
uniform bool uHorizontal, uGaia, uBrushesOnly;
uniform float uFootprint, uThreshold, uWhite, uSunGain;
out vec4 pixel;

void main() {
    ivec2 dst = ivec2(gl_FragCoord.xy);
    float lo = float(uHorizontal ? dst.x : dst.y) * uFootprint;
    int extent = uHorizontal ? textureSize(uSource, 0).x : textureSize(uSource, 0).y;
    float hi = min(float(extent), lo + uFootprint);
    vec4 sum = vec4(0.);
    for (int i = int(lo); float(i) < hi; i++) {
        vec4 source = texelFetch(uSource, uHorizontal ? ivec2(i,dst.y) : ivec2(dst.x,i), 0);
        vec3 light = source.rgb;
        float solarEnergy = 0.;
        // The PS3 extracts glare from an eight-bit scene. Keep over-white HDR values in the main scene.
        if (uHorizontal) {
            if (uGaia) {
                // Gaia supplies display-encoded radiance. Derive the glare mask before averaging.
                float peak = max(light.r, max(light.g, light.b)) / uWhite;
                float energy = peak * peak;
                vec3 solar = min(light, vec3(uWhite)) * source.a;
                light *= (1.-source.a) * .25 * clamp(energy - uThreshold, 0., 1.);
                light += solar;
                solarEnergy = dot(solar, vec3(1./3.));
            } else {
                float peak = max(light.r, max(light.g, light.b));
                light *= uWhite / max(peak, uWhite);
                light = max(light - uThreshold, 0.);
                // The brush scene keeps its backdrop at zero coverage, even on bright presets.
                if (uBrushesOnly) light *= source.a;
            }
        } else if (uGaia) {
            // Only the finest level includes the solar disc. Normalize it for fixed-point targets.
            light *= uSunGain > 0. ? mix(1./uSunGain, 1., source.a) : 1.-source.a;
        }
        sum += vec4(light,solarEnergy) * (min(float(i+1), hi) - max(float(i), lo));
    }
    float share = uGaia && uHorizontal ? sum.a/max(dot(sum.rgb,vec3(1./3.)),.000001) : 1.;
    pixel = vec4(sum.rgb / uFootprint, share);
}
