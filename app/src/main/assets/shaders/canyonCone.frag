#version 300 es
precision highp float;
uniform highp sampler2D source;
uniform vec2 stockTexel;
uniform vec2 ringAxis;
in vec2 vUV;
out vec4 pixel;

vec3 colourAt(vec2 offset) {
    return texture(source, vUV + offset * stockTexel).rgb;
}

vec3 spread(vec2 axis) {
    vec2 opposite = vec2(-axis.y, axis.x);
    return colourAt(axis) + colourAt(-axis) + colourAt(opposite) + colourAt(-opposite);
}

void main() {
    vec2 diagonal = .70710678 * vec2(ringAxis.x - ringAxis.y, ringAxis.x + ringAxis.y);
    vec3 ring = spread(ringAxis) + spread(diagonal);
    pixel = vec4(.25 * colourAt(vec2(0.)) + (.75 / 8.) * ring, 1.);
}
