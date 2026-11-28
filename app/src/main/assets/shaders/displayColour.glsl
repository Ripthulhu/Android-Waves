// SPDX-License-Identifier: GPL-3.0-or-later
uniform float uWideGamut;

vec3 encodePq(vec3 rgb) {
    // The PS3-style materials and palettes produce display-referred sRGB, including over-white highlights.
    vec3 linear = mix(pow((rgb + .055) / 1.055, vec3(2.4)), rgb / 12.92,
                      lessThanEqual(rgb, vec3(.04045)));
    // Interpolate the primaries once in the conversion to BT.2020.
    float gamut = .5 * uWideGamut;
    vec3 bt2020 = vec3(dot(linear, mix(vec3(.627404, .329283, .043313), vec3(.753833, .198597, .047570), gamut)),
                       dot(linear, mix(vec3(.069097, .919540, .011363), vec3(.045744, .941777, .012479), gamut)),
                       dot(linear, mix(vec3(.016392, .088013, .895595), vec3(-.001210, .017602, .983608), gamut)));
    if (gamut > 0.) {
        float originalLuma = dot(linear, vec3(.212639, .715169, .072192));
        float wideLuma = dot(bt2020, vec3(.262700, .677998, .059302));
        bt2020 *= originalLuma / max(wideLuma, 1e-8);
    }
    // BT.2408 diffuse white is 203 nits. Limit highlights together to preserve their hue.
    float peak = max(bt2020.r, max(bt2020.g, bt2020.b));
    vec3 luminance = bt2020 * ((203. / 10000.) * (4. / max(4., peak)));
    vec3 p = pow(luminance, vec3(2610. / 16384.));
    vec3 code = pow((3424. / 4096. + (2413. / 128.) * p) / (1. + (2392. / 128.) * p),
                    vec3(2523. / 32.));
    return mix(code, vec3(0.), equal(luminance, vec3(0.)));
}

vec4 displayColour(vec3 rgb, bool sdr) {
    vec3 scene = max(rgb, 0.);
    vec3 encoded = sdr ? min(scene, 1.) : encodePq(scene);
    float levels = sdr ? 255. : 1023.;
    // One fixed threshold for all channels keeps grey neutral and still gradients steady.
    float threshold = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(.06711056, .00583715))));
    return vec4(floor(encoded * levels + threshold) / levels, 1.);
}
