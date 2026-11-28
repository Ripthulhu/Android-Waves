#version 300 es
precision highp float;
uniform highp sampler2D source;
in vec2 vUV;
out vec4 pixel;

void main() {
    // A separable [1, 3, 3, 1] filter spreads a moving highlight across neighbouring mip texels.
    vec2 d = .75 / vec2(textureSize(source, 0));
    pixel = .25 * (textureLod(source, vUV + d, 0.) + textureLod(source, vUV - d, 0.)
                 + textureLod(source, vUV + vec2(d.x, -d.y), 0.)
                 + textureLod(source, vUV + vec2(-d.x, d.y), 0.));
}
