#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
#include "waveFrame.glsl"
uniform highp sampler2D uSource;
uniform ivec2 uSeedSize;
uniform vec2 uBoxSize;
uniform vec2 uKnee;
uniform vec2 uWaveBand;
uniform bool uHome;
uniform highp sampler2D uBackdrop;
uniform vec3 uBackdropParams; // horizontal crop, pan offset, relative background brightness
in vec2 vUV;
out vec4 pixel;

#include "homeLight.glsl"

vec3 homeSeed(vec3 light) {
    vec3 rgb = homeTone(light);
    float mask;
    if (uHomeTone.x > 0.) {
        // The glare table stores the larger of blue and max(red, green)
        // at each corner. Both coordinates matter when they share a cell.
        vec3 index = homeIndex(light);
        float rg = max(index.r, index.g);
        float top = max(rg, index.b), low = floor(top);
        float blend = mix(fract(top), 1., max(0., min(rg, index.b) - low));
        vec2 x = (low + vec2(0., 1.)) * uHomeTone.x;
        vec2 y = x * (1. + x * uHomeTone.y) / (1. + x);
        vec2 weight = (y - uHomeTone.z) * max(y, 1.);
        mask = mix(weight.x, weight.y, blend);
    } else {
        float peak = max(rgb.r, max(rgb.g, rgb.b));
        mask = (peak - uHomeTone.z) * max(peak, 1.);
    }
    return min(rgb, 1.) * clamp(mask, 0., 8.);
}

vec3 brightPart(vec4 colour, vec3 base) {
    if (uHome) return homeSeed(base + homeRibbon(colour));
    // Purple already carries HDR energy. Normalize its threshold at diffuse white.
    float peak = max(colour.r, max(colour.g, colour.b));
    float weight = clamp((peak - uKnee.x) / (uKnee.y - uKnee.x), 0., 1.);
    return colour.rgb * (clamp(colour.a, 0., 1.) * weight);
}

vec4 seedColour(vec3 light, vec3 backdropSeed) {
    // The user's own palette should only receive the extra light from the wave.
    if (uHome && uHomeTone.x == 0.) light = max(light - backdropSeed, 0.);
    return vec4(light, 1.);
}

// Combine two adjoining texels in one bilinear sample, including their fractional edge coverage.
vec2 boxPair(float start, float lo, float hi) {
    float weight = min(start + 2., hi) - max(start, lo);
    float second = clamp(hi - (start + 1.), 0., 1.);
    return vec2(start + .5 + second / weight, weight);
}

void main() {
    if (uSeedSize.x > 0) {
        vec3 base = vec3(0.), backdropSeed = vec3(0.);
        float darkRoom = 0.;
        if (uHome) {
            // The background varies slowly. Read it once per reduction footprint.
            float x = vUV.x - .5;
            if (uWaveEdgeFit > 0.) x = mix(x, .5 * waveEdge(2. * x), uWaveEdgeFit);
            vec2 uv = vec2(x * uBackdropParams.x + .5 + uBackdropParams.y, vUV.y);
            base = textureLod(uBackdrop, uv, 0.).rgb * uBackdropParams.z;
            // Bound even the upper corner of the tone table. A dark block
            // cannot reach the threshold, even if all its light is one glint.
            float limit = uHomeTone.x > 0. ? (uHomeTone.z / (uHomeTone.x * uHomeTone.y) - .5) / 8.
                                          : uHomeTone.z;
            darkRoom = limit - max(base.r, max(base.g, base.b));
            if (darkRoom > .53125 * uRibbon) {
                pixel = vec4(0., 0., 0., 1.);
                return;
            }
            backdropSeed = homeSeed(base);
        }
        float margin = 1. / float(uSeedSize.y);
        if (uWaveBand.y > 0. && (vUV.y < uWaveBand.x - margin || vUV.y > uWaveBand.y + margin)) {
            pixel = uHome ? seedColour(backdropSeed, backdropSeed)
                          : vec4(brightPart(textureLod(uSource, vUV, 0.), base), 1.);
            return;
        }
        // Extract before averaging so even a moving one-pixel glint survives.
        ivec2 size = textureSize(uSource, 0), dst = ivec2(gl_FragCoord.xy);
        vec3 sum = vec3(0.);
        if (all(equal(size, 4 * uSeedSize))) {
            vec2 texel = 1. / vec2(size);
            for (int y = 0; y < 4; y += 2) {
                for (int x = 0; x < 4; x += 2) {
                    ivec2 p = 4 * dst + ivec2(x,y);
                    if (uHome) {
                        vec2 avg = textureLod(uSource, (vec2(p) + 1.) * texel, 0.).rg;
                        float bound = dot(avg, vec2(.125, 2.)) * uRibbon;
                        if (bound <= darkRoom) continue;
                        if (bound == 0.) {
                            sum += 4. * backdropSeed;
                            continue;
                        }
                    }
                    sum += brightPart(texelFetch(uSource,p,0), base)
                         + brightPart(texelFetchOffset(uSource,p,0,ivec2(1,0)), base)
                         + brightPart(texelFetchOffset(uSource,p,0,ivec2(0,1)), base)
                         + brightPart(texelFetchOffset(uSource,p,0,ivec2(1,1)), base);
                }
            }
            pixel = seedColour(sum * .0625, backdropSeed);
            return;
        }
        vec2 footprint = vec2(size) / vec2(uSeedSize);
        vec2 lo = vec2(dst) * footprint, hi = min(lo + footprint, vec2(size));
        for (int y = int(lo.y); float(y) < hi.y; y++) {
            float wy = min(float(y+1),hi.y) - max(float(y),lo.y);
            for (int x = int(lo.x); float(x) < hi.x; x++) {
                float wx = min(float(x+1),hi.x) - max(float(x),lo.x);
                sum += brightPart(texelFetch(uSource,ivec2(x,y),0), base) * (wx * wy);
            }
        }
        pixel = seedColour(sum / (footprint.x * footprint.y), backdropSeed);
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
    pixel = texture(uSource, vUV);
}
