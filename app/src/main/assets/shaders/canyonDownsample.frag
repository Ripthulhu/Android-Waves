#version 300 es
precision highp float;
uniform highp sampler2D source;
in vec2 vUV;
out vec4 pixel;

void main() {
    ivec2 dims = textureSize(source, 0);
    if (((dims.x | dims.y) & 1) != 0) {
        // An odd size shifts the source centre between texels over the image.
        // Interpolate [1,2,1]/4 at that centre. At phase .5 this is [1,3,3,1]/8.
        // Fold the four weights per axis into two bilinear samples.
        vec2 f = fract(vUV * vec2(dims) - .5);
        vec2 w = .25 + .5 * f;
        vec2 lo = vUV - (f + (1. - f) / (3. - 2. * f)) / vec2(dims);
        vec2 hi = vUV + (1. - f + f / (1. + 2. * f)) / vec2(dims);
        vec4 row0 = mix(textureLod(source, lo, 0.), textureLod(source, vec2(hi.x, lo.y), 0.), w.x);
        vec4 row1 = mix(textureLod(source, vec2(lo.x, hi.y), 0.), textureLod(source, hi, 0.), w.x);
        pixel = mix(row0, row1, w.y);
        return;
    }
    // A separable [1, 3, 3, 1] filter spreads a moving highlight across neighbouring mip texels.
    vec2 d = .75 / vec2(textureSize(source, 0));
    pixel = .25 * (textureLod(source, vUV + d, 0.) + textureLod(source, vUV - d, 0.)
                 + textureLod(source, vUV + vec2(d.x, -d.y), 0.)
                 + textureLod(source, vUV + vec2(-d.x, d.y), 0.));
}
