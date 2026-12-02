#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uGlare, uScene;
uniform float uWhite;
in vec2 vUV;
in vec3 vRay, vEye;
flat in vec3 vSun;
out vec4 pixel;

void main() {
    vec4 scene = texture(uScene, vUV);
    vec3 glow = texture(uGlare, vUV).rgb;
    float veil = smoothstep(.50, .94, min(glow.r, min(glow.g, glow.b)) / uWhite);
    if (veil > 0.0) {
        float distanceToSunRay = max(.001, -dot(vEye, vSun));
        float clearance = (length(vEye + distanceToSunRay * vSun) - 1.0) / distanceToSunRay;
        // Confine the washout to the emerging sun, away from ocean reflections and detached rims.
        veil *= smoothstep(-.009, .002, clearance) * (1.0 - smoothstep(.011, .040, clearance))
              * (1.0 - smoothstep(.040, .100, length(normalize(vRay) - vSun)));
    }
    // The glare washes out the rim underneath it. Preserve the exposed disc's HDR peak.
    float disc = smoothstep(.31, .80, scene.a);
    vec3 light = glow + scene.rgb * (1.0 - veil * (1.0 - disc));
    pixel = vec4(mix(light, vec3(dot(light, vec3(.2126, .7152, .0722))), veil), scene.a);
}
