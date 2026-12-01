#version 300 es
precision highp float;
precision highp int;
in vec2 vUV;
uniform highp sampler2D terrainImage, previousFrame, focusMask;
uniform highp sampler2D cone0, cone1, cone2, cone3;
uniform float softness, retention, presetMinScale, skyReflection;
uniform int focusSamples;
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

vec3 defocused(float layer) {
    if (layer <= 0.) return texture(cone0, vUV).rgb;
    if (layer < 1.) return mix(texture(cone0, vUV).rgb, texture(cone1, vUV).rgb, layer);
    if (layer < 2.) return mix(texture(cone1, vUV).rgb, texture(cone2, vUV).rgb, layer - 1.);
    if (layer < 3.) return mix(texture(cone2, vUV).rgb, texture(cone3, vUV).rgb, layer - 2.);
    return texture(cone3, vUV).rgb;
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
    if (retention > 0.) {
        float skyDifference = peakContrast(sample0.rgb - skyColour);
        float sharpSupport = smoothstep(2. / 255., 8. / 255., skyDifference);
        vec3 sceneDelta = body - skyColour;
        float currentContrast = peakContrast(sceneDelta);
        float signal = currentContrast;
        if (blurWeight > 0. && layer < 1. && terrainCoverage > 0.) {
            // A dark fold can match the sky. Only borrow support from a wider lens footprint.
            vec3 surround = texture(cone1, vUV).rgb - skyColour;
            signal = max(signal, terrainCoverage * peakContrast(surround));
        }
        float softLimit = 2. * max(0., signal - 1. / 255.);
        float historyWeight = retention * mix(sharpSupport, 1., blurWeight);
        if (historyWeight > 0. && (sharpSupport > 0. || softLimit > 0.)) {
            vec2 offset = feedbackTransform * (vUV - .5);
            vec3 trail = texture(previousFrame, .5 + offset).rgb;
            if (presetMinScale < .5) {
                vec3 local = texture(previousFrame, vUV).rgb;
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
            body += trust * (retention * mix(sharpSupport, softSupport, blurWeight) * trailDelta
                             - historyWeight * sceneDelta);
        }
    }
    float skyWeight = skyReflection * (1. - edgeWeight) * smoothstep(.3, .65, presetMinScale);
    if (skyWeight > 0.) {
        // Current blurred reflections keep the sky moving without revealing the sharp history edge.
        vec2 uv = .5 + mat2(skyTransform) * (vUV - .5);
        vec2 mirror = 1. - abs(mod(uv, 2.) - 1.);
        vec3 reflection = texture(cone3, mirror).rgb - skyColour;
        float peak = peakContrast(reflection);
        body = max(vec3(0.), body + reflection * (skyWeight / (1. + skyWeight * peak * (255. / 4.))));
    }
    // The lens composite adds signed RGB grain at 1/64. Fade it over the sky and bound it inside repeated trails.
    float strength = grain.z * (1. - retention) * mix(blurWeight, 1., retention)
                   * smoothstep(0., 8. / 255., peakContrast(body - skyColour)) / 64.;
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
