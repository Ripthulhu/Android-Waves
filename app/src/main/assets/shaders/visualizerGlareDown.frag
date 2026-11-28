#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uSource;
uniform ivec2 uSeedSize;
uniform vec2 uBoxSize;
uniform vec2 uStep;
uniform vec2 uKnee;
uniform vec2 uWaveBand;
uniform bool uSparseWave;
uniform float uGain;
in vec2 vUV;
out vec4 pixel;

vec3 brightPart(vec3 colour) {
    float peak = max(colour.r, max(colour.g, colour.b));
    return colour * smoothstep(uKnee.x, uKnee.y, peak);
}

// Combine two adjoining texels in one bilinear sample, including their fractional edge coverage.
vec2 boxPair(float start, float lo, float hi) {
    float weight = min(start + 2., hi) - max(start, lo);
    float second = clamp(hi - (start + 1.), 0., 1.);
    return vec2(start + .5 + second / weight, weight);
}

void main() {
    if (uSeedSize.x > 0) {
        // Home's bare ribbon target was cleared to black. Purple Wave already includes the backdrop.
        float margin = 1. / float(uSeedSize.y);
        if (uWaveBand.y > 0. && (vUV.y < uWaveBand.x - margin || vUV.y > uWaveBand.y + margin)) {
            pixel = vec4(uSparseWave ? vec3(0.) : brightPart(textureLod(uSource, vUV, 0.).rgb), 1.);
            return;
        }
        // Extract bright source texels before averaging, so even a moving one-pixel glint survives.
        ivec2 size = textureSize(uSource, 0), dst = ivec2(gl_FragCoord.xy);
        if (all(equal(size, 4 * uSeedSize))) {
            vec3 sum = vec3(0.);
            vec2 texel = 1. / vec2(size);
            for (int y = 0; y < 4; y += 2) {
                for (int x = 0; x < 4; x += 2) {
                    ivec2 p = 4 * dst + ivec2(x,y);
                    if (uSparseWave) {
                        // The bare wave texture is mostly black. Its 2x2 sum bounds every highlight.
                        vec3 avg = textureLod(uSource, (vec2(p) + 1.) * texel, 0.).rgb;
                        if (4. * max(avg.r, max(avg.g, avg.b)) <= uKnee.x) continue;
                    }
                    sum += brightPart(texelFetch(uSource,p,0).rgb)
                         + brightPart(texelFetchOffset(uSource,p,0,ivec2(1,0)).rgb)
                         + brightPart(texelFetchOffset(uSource,p,0,ivec2(0,1)).rgb)
                         + brightPart(texelFetchOffset(uSource,p,0,ivec2(1,1)).rgb);
                }
            }
            pixel = vec4(sum * .0625, 1.);
            return;
        }
        vec2 footprint = vec2(size) / vec2(uSeedSize);
        vec2 lo = vec2(dst) * footprint, hi = min(lo + footprint, vec2(size));
        vec3 sum = vec3(0.);
        for (int y = int(lo.y); float(y) < hi.y; y++) {
            float wy = min(float(y+1),hi.y) - max(float(y),lo.y);
            for (int x = int(lo.x); float(x) < hi.x; x++) {
                float wx = min(float(x+1),hi.x) - max(float(x),lo.x);
                sum += brightPart(texelFetch(uSource,ivec2(x,y),0).rgb) * (wx * wy);
            }
        }
        pixel = vec4(sum / (footprint.x * footprint.y), 1.);
        return;
    }
    if (uBoxSize.x > 0.) {
        vec2 lo = floor(gl_FragCoord.xy) * uBoxSize;
        vec2 hi = lo + uBoxSize;
        vec2 texel = 1. / vec2(textureSize(uSource,0));
        vec3 light = vec3(0.);
        for (float y = floor(lo.y); y < hi.y; y += 2.) {
            vec2 row = boxPair(y,lo.y,hi.y);
            for (float x = floor(lo.x); x < hi.x; x += 2.) {
                vec2 col = boxPair(x,lo.x,hi.x);
                light += textureLod(uSource, vec2(col.x,row.x) * texel, 0.).rgb * (col.y * row.y);
            }
        }
        pixel = vec4(light / (uBoxSize.x * uBoxSize.y), 1.);
        return;
    }
    vec2 diagonal = uStep * vec2(1., -1.);
    vec3 light = texture(uSource, vUV + uStep).rgb + texture(uSource, vUV - uStep).rgb
               + texture(uSource, vUV + diagonal).rgb + texture(uSource, vUV - diagonal).rgb;
    pixel = vec4(.25 * uGain * light, 1.);
}
