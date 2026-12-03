#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uGlare, uScene;
uniform float uWhite;
uniform bool uHdr, uFixedPoint;
in vec2 vUV;
in vec3 vRay, vEye;
flat in vec3 vSun;
flat in float vSunClearance;
out vec4 pixel;

void main() {
    vec4 scene = texture(uScene, vUV);
    vec3 glow = texture(uGlare, vUV).rgb;
    float veil = smoothstep(.50, .94, min(glow.r, min(glow.g, glow.b)) / uWhite);
    float knee = .18 * uWhite;
    if (veil > 0.0 || (uHdr && any(greaterThan(glow, vec3(knee))))) {
        vec3 ray = normalize(vRay);
        float contact = smoothstep(-.009, .002, vSunClearance) * (1.0 - smoothstep(.011, .040, vSunClearance))
                      * (1.0 - smoothstep(.040, .100, length(ray - vSun)));
        veil *= contact;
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
    // At the disc, make HDR glare neutral and keep the sun's own tint away from the limb.
    float disc = smoothstep(.31, .80, scene.a);
    vec3 surface = scene.rgb * (1.0 - veil * (1.0 - disc));
    vec3 light = glow + surface;
    vec3 neutral = uHdr ? glow + veil * surface : light;
    light += (vec3(dot(neutral, vec3(.2126, .7152, .0722))) - neutral) * (uHdr ? disc : veil);
    // Keep the rim's colour when the scene must fit in an 8-bit target.
    if (uFixedPoint) light /= max(1.0, max(light.r, max(light.g, light.b)));
    pixel = vec4(light, scene.a);
}
