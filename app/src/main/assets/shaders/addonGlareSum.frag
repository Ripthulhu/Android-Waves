#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uLevels[8];
uniform float uWeight[8];
uniform int uCount;
uniform float uGaiaWhite;
uniform bool uGaiaHdr;
in vec2 vUV;
out vec4 pixel;

vec3 glareSample(highp sampler2D level) {
    if (uGaiaWhite <= 0.) return texture(level, vUV).rgb;
    vec2 size = vec2(textureSize(level, 0));
    if (min(size.x, size.y) >= 64. || max(size.x, size.y) == 1.)
        return texture(level, vUV).rgb;

    // Reconstruct coarse halos with a cubic B-spline. Bilinear cells leave flat sides on glows.
    vec2 pos = vUV * size - .5;
    vec2 base = floor(pos);
    vec2 f = fract(pos);
    vec2 t = 1. - f, f2 = f * f, f3 = f2 * f;
    vec2 w0 = t * t * t / 6.;
    vec2 w1 = (4. + 3. * f3 - 6. * f2) / 6.;
    vec2 w2 = (1. + 3. * f + 3. * f2 - 3. * f3) / 6.;
    vec2 w3 = f3 / 6.;
    // Each bilinear lookup combines two B-spline weights along each axis.
    vec2 high = w2 + w3;
    vec2 lo = (base - .5 + w1 / (w0 + w1)) / size;
    vec2 hi = (base + 1.5 + w3 / high) / size;
    return mix(mix(texture(level, lo).rgb, texture(level, vec2(hi.x, lo.y)).rgb, high.x),
               mix(texture(level, vec2(lo.x, hi.y)).rgb, texture(level, hi).rgb, high.x), high.y);
}

void main() {
    vec3 light = glareSample(uLevels[0]) * uWeight[0];
    if (uCount > 1) light += glareSample(uLevels[1]) * uWeight[1];
    if (uCount > 2) light += glareSample(uLevels[2]) * uWeight[2];
    if (uCount > 3) light += glareSample(uLevels[3]) * uWeight[3];
    if (uCount > 4) light += glareSample(uLevels[4]) * uWeight[4];
    if (uCount > 5) light += glareSample(uLevels[5]) * uWeight[5];
    if (uCount > 6) light += glareSample(uLevels[6]) * uWeight[6];
    if (uCount > 7) light += glareSample(uLevels[7]) * uWeight[7];
    if (uGaiaWhite > 0.) {
        if (uGaiaHdr) {
            // Let the halo climb smoothly above diffuse white without clipping its channels.
            vec3 relative = light / uGaiaWhite;
            const float knee = .85;
            const float room = .98;
            vec3 excess = max(relative - knee, 0.);
            light = uGaiaWhite * (min(relative, knee) + room * excess / (room + excess));
        } else {
            light = min(light, vec3(uGaiaWhite));
        }
    }
    pixel = vec4(light, 1.);
}
