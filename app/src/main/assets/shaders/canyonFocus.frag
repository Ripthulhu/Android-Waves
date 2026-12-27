#version 300 es
precision highp float;
uniform highp sampler2D source, fullResolution;
uniform bool vertical, focusOnly;
uniform vec2 direction;
uniform vec3 skyColour;
in vec2 vUV;
out vec2 mask;

vec2 tap(float offset) {
    vec2 uv = vUV + offset * direction;
    vec4 value = texture(source, uv);
    if (vertical) return value.rg;
    // Coverage is only used by feedback trails and their sky reflections.
    if (focusOnly) return vec2(value.a, 0.);
    // Classify coverage before the lens filter spreads bright terrain into sky texels.
    ivec2 size = textureSize(fullResolution, 0);
    ivec2 at = clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1);
    vec3 difference = abs(texelFetch(fullResolution, at, 0).rgb - skyColour);
    float contrast = max(difference.r, max(difference.g, difference.b));
    return vec2(value.a, smoothstep(2. / 255., 8. / 255., contrast));
}

void main() {
    // Fold five 3-tap binomial passes per axis into six bilinear samples.
    vec2 l0 = tap(-.625), r0 = tap(.625);
    vec2 l1 = tap(-2.272727), r1 = tap(2.272727);
    vec2 l2 = tap(-4.090909), r2 = tap(4.090909);
    mask = (336. * (l0 + r0) + 165. * (l1 + r1) + 11. * (l2 + r2)) / 1024.;
    // Let a defocused tile carry its blur into the surrounding sky. A sharper
    // lens just outside the tile would draw a bright rim around a hollow centre.
    // Give the more defocused side 3/4 of the weight in this wider estimate.
    // Reuse the same taps without widening the coverage used by feedback.
    float left = l0.r + l1.r + l2.r, right = r0.r + r1.r + r2.r;
    mask.r = max(mask.r, (left + right + .5 * abs(left - right)) / 6.);
}
