// SPDX-License-Identifier: GPL-3.0-or-later
uniform float uWideGamut;
uniform int uOutput;
uniform bool uEightBitOutput;
const int HDR10 = 0, SRGB = 1, DISPLAY_P3 = 2;

vec3 linearSrgb(vec3 rgb) {
    return mix(pow((rgb + .055) / 1.055, vec3(2.4)), rgb / 12.92, lessThanEqual(rgb, vec3(.04045)));
}

vec3 encodePq(vec3 linear) {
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

vec3 displayP3(vec3 linear) {
    vec3 p3 = vec3(dot(linear, vec3(.82246197, .17753803, 0.)),
                  dot(linear, vec3(.03319420, .96680580, 0.)),
                  dot(linear, vec3(.01708263, .07239744, .91051993)));
    if (uWideGamut > 0.) {
        p3 = mix(p3, linear, .5 * uWideGamut);
        float sourceLuma = dot(linear, vec3(.212639, .715169, .072192));
        p3 *= sourceLuma / max(dot(p3, vec3(.228975, .691739, .079287)), 1e-8);
    }
    return p3;
}

vec3 encodeSdr(vec3 linear) {
    float peak = max(linear.r, max(linear.g, linear.b));
    // Roll off the last five percent of linear light with one gain for all channels.
    const float room = .05;
    if (peak > 1. - room) {
        float excess = peak - (1. - room);
        linear *= (1. - room + room * excess / (room + excess)) / peak;
    }
    return mix(1.055 * pow(linear, vec3(1. / 2.4)) - .055, linear * 12.92,
               lessThanEqual(linear, vec3(.0031308)));
}

vec4 displayColour(vec3 rgb) {
    vec3 scene = max(rgb, 0.);
    vec3 encoded;
    if (uOutput == HDR10) {
        encoded = encodePq(linearSrgb(scene));
    } else if (uOutput == DISPLAY_P3) {
        encoded = encodeSdr(displayP3(linearSrgb(scene)));
    } else {
        // Skip the round trip through linear light below the start of the SDR shoulder.
        encoded = max(scene.r, max(scene.g, scene.b)) <= .97769 ? scene : encodeSdr(linearSrgb(scene));
    }
    // Dot products can round equal inputs differently before PQ and final dithering.
    if (all(equal(scene.rg, scene.gb))) encoded = encoded.ggg;
    float levels = uEightBitOutput ? 255. : 1023.;
    // One fixed threshold for all channels keeps grey neutral and still gradients steady.
    float threshold = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(.06711056, .00583715))));
    return vec4(floor(encoded * levels + threshold) / levels, 1.);
}
