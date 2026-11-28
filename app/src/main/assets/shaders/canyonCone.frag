#version 300 es
precision highp float;
uniform highp sampler2D source;
uniform vec2 stockTexel;
uniform float stepSize, sourceLevel;
uniform bool fineSeed;
in vec2 vUV;
out vec4 pixel;

vec3 colourAt(vec2 offset) {
    return textureLod(source, vUV + offset * stockTexel, sourceLevel).rgb;
}

vec3 spread(vec2 axis) {
    vec2 opposite = vec2(-axis.y, axis.x);
    return colourAt(axis) + colourAt(-axis) + colourAt(opposite) + colourAt(-opposite);
}

void main() {
    vec3 colour = spread(vec2(stepSize));
    if (fineSeed) {
        // More angles at the same radius stabilize the seed without changing the lens.
        colour += spread(vec2(.541196, 1.306563) * stepSize)
                + spread(vec2(1.306563, .541196) * stepSize);
    }
    pixel = vec4(colour * (fineSeed ? 1. / 12. : .25), 1.);
}
