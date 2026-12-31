// SPDX-License-Identifier: GPL-3.0-or-later
// Spacing of the 128 exposure entries, reciprocal white squared, glare threshold.
// A zero spacing keeps Android and custom palettes in their chosen colour space.
uniform highp vec3 uHomeTone;
uniform highp float uRibbon;

highp vec3 homeIndex(highp vec3 light) {
    return clamp(8. * light - .5, 0., 127.);
}

highp vec3 homeTone(highp vec3 light) {
    if (uHomeTone.x == 0.) return light;
    highp vec3 index = homeIndex(light);
    highp vec3 x = index * uHomeTone.x;
    highp vec3 lo = floor(index) * uHomeTone.x, hi = lo + uHomeTone.x;
    // Interpolate x*(1+x/white²)/(1+x) between adjacent table entries.
    // Keep the result above diffuse white available to the HDR output.
    return mix((x + lo * hi) / ((1. + lo) * (1. + hi)), x, uHomeTone.y);
}

highp vec3 homeRibbon(highp vec4 sheet) {
    // The two additive channels saturate independently, even on a float target.
    highp float light = dot(min(sheet.rg, 1.), vec2(1./32., .5));
    highp float x = sheet.a > 0. ? clamp(sheet.b / sheet.a, 0., 1.) : 0.;
    return mix(vec3(.847347,.846155,.846448), vec3(.924870,.922603,.922933), x)
            * (light * uRibbon);
}
