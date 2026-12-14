// SPDX-License-Identifier: GPL-3.0-or-later
// Query the bound sampler directly. SwiftShader can report a stale size for a function parameter on the first frame.
#define glareSample(level, uv) sampleGlareLevel(level, uv, vec2(textureSize(level, 0)))

vec3 sampleGlareLevel(highp sampler2D level, vec2 uv, vec2 size) {
    if (min(size.x, size.y) >= 64. || max(size.x, size.y) == 1.)
        return texture(level, uv).rgb;

    // Reconstruct coarse halos with a cubic B-spline. Bilinear cells leave flat sides on glows.
    vec2 pos = uv * size - .5;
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
