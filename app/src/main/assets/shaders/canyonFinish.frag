#version 300 es
precision highp float;
precision highp int;
in vec2 vUV;
uniform highp sampler2D terrainImage, previousFrame, focusMask;
uniform highp sampler2D cone0, cone1, cone2, cone3;
uniform float softness, retention, presetMinScale, presetRetention;
uniform int focusSamples, mirroredTicks;
uniform bool nativeResolution;
uniform bool toDisplay;
uniform vec3 skyColour, grain;
uniform mat2 feedbackTransform;
uniform vec4 skyTransform;
out vec4 pixel;

#include "displayColour.glsl"

float peakContrast(vec3 difference) {
    vec3 magnitude = abs(difference);
    return max(magnitude.r, max(magnitude.g, magnitude.b));
}

// Keep the 60 Hz grain variance. A stationary trail sums squared weights
// 1/(1-r²), with the same grain tile repeated on sub-tick draws. A moving
// trail also filters the grain. Averaging linear interpolation over tap phase
// gives power (2 + cos(w))/3, hence variance 1/sqrt((1-r²)(1-r²/3)).
float grainGain(vec2 drift) {
    float tick = 1. - presetRetention;
    if (retention == 0. || retention == presetRetention) return tick;
    float r2 = retention * retention, p2 = presetRetention * presetRetention;
    float ratio = (1. - r2) / (1. - p2);
    float still = sqrt(ratio * tick * min(tick, 1. - retention));
    float moving = tick * sqrt(sqrt(ratio * (3. - r2) / (3. - p2)));
    vec2 shift = drift * vec2(textureSize(previousFrame, 0));
    return mix(still, moving, smoothstep(0., 1., dot(shift, shift)));
}

vec3 defocused(float layer) {
    // Adjacent fragments can select different cones. These are single-level targets.
    if (layer <= 0.) return textureLod(cone0, vUV, 0.).rgb;
    if (layer < 1.) return mix(textureLod(cone0, vUV, 0.).rgb, textureLod(cone1, vUV, 0.).rgb, layer);
    if (layer < 2.) return mix(textureLod(cone1, vUV, 0.).rgb, textureLod(cone2, vUV, 0.).rgb, layer - 1.);
    if (layer < 3.) return mix(textureLod(cone2, vUV, 0.).rgb, textureLod(cone3, vUV, 0.).rgb, layer - 2.);
    return textureLod(cone3, vUV, 0.).rgb;
}

void main() {
    vec4 sample0 = nativeResolution ? texelFetch(terrainImage, ivec2(gl_FragCoord.xy), 0)
                                    : textureLod(terrainImage, vUV, 0.);
    vec3 body = sample0.rgb;
    float blurWeight = 0., terrainCoverage = 1., layer = 0.;
    if (focusSamples != 1) {
        vec2 optics = texture(focusMask, vUV).rg;
        float blur = clamp(softness + .75 * optics.r, 0., 1.);
        blurWeight = min(1., 3. * blur);
        terrainCoverage = optics.g;
        if (blur > 0.) {
            layer = clamp(6. * blur - 2.1, 0., 3.);
            body = mix(body, defocused(layer), blurWeight);
        }
    }
    float edgeWeight = mix(1., smoothstep(.55, .95, terrainCoverage), blurWeight);
    float historySupport = 0.;
    vec2 drift = vec2(0.);
    if (retention > 0.) {
        float skyDifference = peakContrast(sample0.rgb - skyColour);
        float sharpSupport = smoothstep(2. / 255., 8. / 255., skyDifference);
        vec3 sceneDelta = body - skyColour;
        float currentContrast = peakContrast(sceneDelta);
        float signal = currentContrast;
        if (blurWeight > 0. && layer < 1. && terrainCoverage > 0.) {
            // A dark fold can match the sky. Only borrow support from a wider lens footprint.
            vec3 surround = textureLod(cone1, vUV, 0.).rgb - skyColour;
            signal = max(signal, terrainCoverage * peakContrast(surround));
        }
        float softLimit = 2. * max(0., signal - 1. / 255.);
        float historyWeight = retention * mix(sharpSupport, 1., blurWeight);
        if (historyWeight > 0. && (sharpSupport > 0. || softLimit > 0.)) {
            vec2 offset = vUV - .5;
            for (int i = 0; i < mirroredTicks; ++i) {
                vec2 uv = .5 + mat2(skyTransform) * offset;
                offset = .5 - abs(mod(uv, 2.) - 1.);
            }
            offset = feedbackTransform * offset;
            drift = offset - (vUV - .5);
            vec3 trail = textureLod(previousFrame, .5 + offset, 0.).rgb;
            if (presetMinScale < .5) {
                vec3 local = textureLod(previousFrame, vUV, 0.).rgb;
                vec3 bounded = clamp(trail, min(body, local), max(body, local));
                float support = smoothstep(2. / 255., 26. / 255., skyDifference);
                vec3 extra = (trail - bounded) * support;
                float change = historyWeight * peakContrast(extra);
                bounded += extra / (1. + change * (255. / 2.));
                trail = mix(bounded, trail, smoothstep(.125, .5, presetMinScale));
            }
            vec3 trailDelta = trail - skyColour;
            float trailContrast = peakContrast(trailDelta);
            float softSupport = min(1., softLimit / max(.00001, trailContrast));
            // Newly uncovered terrain can still have sky in its history. Keep that echo from cutting a dark band.
            float oldCoverage = smoothstep(.08, .65, trailContrast / max(.00001, currentContrast));
            float trust = 1. - .8 * smoothstep(.06, .3, currentContrast) * (1. - oldCoverage);
            float support = mix(sharpSupport, softSupport, blurWeight);
            historySupport = trust * support;
            body += trust * (retention * support * trailDelta - historyWeight * sceneDelta);
        }
    }
    // Measure terrain before adding the sky reflection so clear sky stays clean.
    float grainMask = smoothstep(0., 8. / 255., peakContrast(body - skyColour));
    float skyWeight = .75 * presetRetention * (1. - edgeWeight) * smoothstep(.3, .65, presetMinScale);
    if (skyWeight > 0.) {
        // Current blurred reflections keep the sky moving without revealing the sharp history edge.
        vec2 uv = .5 + mat2(skyTransform) * (vUV - .5);
        vec2 mirror = 1. - abs(mod(uv, 2.) - 1.);
        vec3 reflection = textureLod(cone3, mirror, 0.).rgb - skyColour;
        float peak = peakContrast(reflection);
        float glow = skyWeight / (1. + skyWeight * peak * (255. / 4.));
        // The capped glow also enters history. Replace the fraction that decayed
        // since the last draw, relative to one 60 Hz tick. Clear sky keeps its full glow.
        if (retention != presetRetention)
            glow *= (1. - retention * historySupport) / (1. - presetRetention * historySupport);
        body = max(vec3(0.), body + reflection * glow);
    }
    float strength = grain.z * grainMask * mix(blurWeight, 1., presetRetention) * grainGain(drift) / 64.;
    if (strength > 0.) {
        uvec2 xy = uvec2(gl_FragCoord.xy + grain.xy) & 127u;
        uint hash = (xy.x + 128u * xy.y) * 747796405u + 2891336453u;
        hash = ((hash >> ((hash >> 28u) + 4u)) ^ hash) * 277803737u;
        hash ^= hash >> 22u;
        vec3 signedNoise = vec3(uvec3(hash, hash >> 8u, hash >> 16u) & 255u) / 127.5 - 1.;
        body += signedNoise * clamp(min(body, 1. - body), 0., strength);
    }
    pixel = toDisplay ? displayColour(body) : vec4(body, 1.);
}
