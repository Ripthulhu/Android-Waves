#version 300 es
precision highp float;

uniform vec2 fogDepth, terrainScale, detailScale, focus;
uniform vec3 eye, fogColour, lineColour, lineShape;
uniform float detailTravel, slide, bump, fadeColour, terrainGain;
uniform bool sdrTerrain;
uniform sampler2D surfaceDetail;
uniform highp sampler2D surfacePalette;
in vec3 world, normal;
out vec4 pixel;

void main() {
    float across = (world.x / max(.05, terrainScale.y) + slide + .5) / 127.;
    vec2 uv = vec2((.5 + across) * detailScale.x, world.z * detailScale.x / 128. + detailTravel);
    vec2 ripple = (texture(surfaceDetail, uv).rg - .5) * (2. * bump);
    vec3 n = normalize(normal);
    vec3 tangent = normalize(cross(n, abs(n.z) < .99 ? vec3(0., 0., 1.) : vec3(0., 1., 0.)));
    n = normalize(n + tangent * ripple.x + cross(n, tangent) * ripple.y);
    vec3 toEye = eye - world;
    float distanceToEye = max(length(toEye), .001);
    float incidence = abs(dot(toEye / distanceToEye, n));
    vec3 material = texture(surfacePalette, vec2(incidence, .5)).rgb;

    float stripe = 1. - smoothstep(0., max(.001, detailScale.y), abs(world.z - lineShape.x));
    float lineMix = stripe * abs(world.y) * .2;
    vec3 ground = mix(material, lineColour * fadeColour, lineMix);
    float fog = clamp((distanceToEye - fogDepth.x) / max(.01, fogDepth.y - fogDepth.x), 0., 1.);
    float side = min(1., abs(2. * across));
    float visible = (1. - fog) * (1. - side * side * side);
    float blur = clamp(abs(distanceToEye - focus.x) / max(1., abs(focus.y)), 0., 1.);
    // The original colour target bounds each channel before the focus pass.
    // HDR retains two more stops above diffuse white (linear 4.0 encodes to sRGB 1.8248).
    vec3 colour = mix(fogColour, ground * terrainGain, visible);
    pixel = vec4(clamp(colour, 0., sdrTerrain ? 1. : 1.8247963), blur);
}
