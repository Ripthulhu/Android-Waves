#version 300 es
precision highp float;
uniform highp sampler2D source;
uniform int sourceLevel; // The vertical pass reads the filtered focus and terrain coverage.
uniform bool focusOnly;
uniform vec2 direction;
uniform vec3 skyColour;
in vec2 vUV;
out vec2 mask;

vec2 tap(float offset) {
    vec2 uv = vUV + offset * direction;
    vec4 value = textureLod(source, uv, float(max(0, sourceLevel)));
    if (sourceLevel < 0) return value.rg;
    // Coverage is only used by feedback trails and their sky reflections.
    if (focusOnly) return vec2(value.a, 0.);
    // Classify coverage before the lens filter spreads bright terrain into sky texels.
    ivec2 size = textureSize(source, 0);
    ivec2 at = clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1);
    vec3 difference = abs(texelFetch(source, at, 0).rgb - skyColour);
    float contrast = max(difference.r, max(difference.g, difference.b));
    return vec2(value.a, smoothstep(2. / 255., 8. / 255., contrast));
}

void main() {
    // Fold five 3-tap binomial passes per axis into six bilinear samples.
    mask = (336. * (tap(-.625) + tap(.625))
          + 165. * (tap(-2.272727) + tap(2.272727))
          +  11. * (tap(-4.090909) + tap(4.090909))) / 1024.;
}
