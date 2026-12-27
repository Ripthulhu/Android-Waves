#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uGlare, uScene, uClouds;
uniform float uStarGain, uCloudBlend;
uniform float uWhite, uDistance;
uniform bool uHdr, uFixedPoint, uDistantCrescent;
in vec2 vUV;
in vec3 vRay, vEye, vStarRay;
flat in vec3 vSun;
flat in float vSunClearance;
out vec4 pixel;

#include "gaiaStars.glsl"

void main() {
    vec4 scene = texture(uScene, vUV);
    vec3 glow = texture(uGlare, vUV).rgb;
    float veil = smoothstep(.50, .94, min(glow.r, min(glow.g, glow.b)) / uWhite);
    // The blue eclipse halo can hide the rim well before its red channel reaches white.
    float blueGlow = smoothstep(.02, .20, (glow.b - glow.r) / uWhite);
    float blueVeil = blueGlow;
    float knee = .18 * uWhite;
    if (max(veil, blueVeil) > 0.0 || (uHdr && any(greaterThan(glow, vec3(knee))))) {
        vec3 ray = normalize(vRay);
        float angle = length(ray - vSun);
        float contact = smoothstep(-.009, .002, vSunClearance) * (1.0 - smoothstep(.011, .040, vSunClearance))
                      * (1.0 - smoothstep(.040, .100, angle));
        veil *= contact;
        // Keep the rest of the thin crescent intact outside the bright centre.
        blueVeil *= smoothstep(0.0, .85, contact) * (1.0 - smoothstep(.004, .032, angle));
        if (uHdr && contact > 0.0) {
            // Keep the glare warm and let its brightest part fall away over the dark globe.
            float distanceToLimb = max(.001, -dot(vEye, ray));
            float depth = (1.0 - length(vEye + distanceToLimb * ray)) / distanceToLimb;
            float groundFalloff = smoothstep(-.004, .022, depth);
            vec3 transmission = vec3(.98, .78, .50) * mix(1.0, .52, groundFalloff);
            vec3 excess = max(glow - knee, 0.0);
            glow -= contact * (1.0 - transmission) * excess * excess / (excess + .14 * uWhite);
        }
    }
    // Keep the visible disc white even after contact ends. Leave the halo blue.
    float disc = smoothstep(.31, .80, scene.a);
    vec3 surface = scene.rgb * (1.0 - max(veil, blueVeil) * (1.0 - disc));
    vec3 light = glow + surface;
    // In distant 8b the red halo reaches SDR white before the narrow crest.
    // Recover its warm highlight only where the halo overlaps luminous air.
    // Fade out on approach, well before the disc touches the limb.
    if (uDistantCrescent && !uHdr && !uFixedPoint && uDistance > 4.) {
        vec3 ray = normalize(vRay);
        float impact = length(vEye - dot(vEye, ray) * ray);
        float rim = smoothstep(4., 8., uDistance) * smoothstep(.95, .98, impact)
                  * (1. - smoothstep(1.01, atmosphereRadius, impact))
                  * smoothstep(.30, .60, glow.r / uWhite) * smoothstep(0., .16, surface.g / uWhite);
        light.gb += vec2(.65, .40) * rim * max(light.rr - light.gb, 0.);
    }
    vec3 neutral = uHdr ? glow + veil * surface : light;
    // In clear sky, even a trace of sunlight supplies the entire solar share.
    // Fade whitening with actual brightness at the feather. Keep the veil intact.
    float peak = max(scene.r, max(scene.g, scene.b));
    float whiteDisc = disc * smoothstep(0.0, uWhite, peak);
    float neutralWeight = uHdr ? whiteDisc : max(veil, blueGlow * whiteDisc);
    light += (vec3(dot(neutral, vec3(.2126, .7152, .0722))) - neutral) * neutralWeight;
    // Gaia's star batches use a per-channel maximum over the finished glare.
    light = max(light, starField(uStarGain, uCloudBlend));
    // Keep the rim's colour when the scene must fit in an 8-bit target.
    if (uFixedPoint) light /= max(1.0, max(light.r, max(light.g, light.b)));
    pixel = vec4(light, scene.a);
}
