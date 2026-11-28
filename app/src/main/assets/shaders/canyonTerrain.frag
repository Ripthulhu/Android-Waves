#version 300 es
precision highp float;

uniform vec2 terrainScale, detailScale;
uniform vec3 fogColour, lineColour, lineShape;
uniform float detailTravel, slide, bump, fadeColour, terrainGain;
uniform sampler2D surfaceDetail;
uniform highp sampler2D surfacePalette;
in vec3 world, normal;
in vec4 viewAndVisibility;
in float blur;
out vec4 pixel;

void main() {
    float across = (world.x / max(.05, terrainScale.y) + slide + .5) / 127.;
    vec2 uv = vec2((.5 + across) * detailScale.x, world.z * detailScale.x / 128. + detailTravel);
    // Keep the original bilinear grain nearby and restore full mip filtering towards the horizon.
    vec2 texels = uv * vec2(textureSize(surfaceDetail, 0));
    vec2 dx = dFdx(texels), dy = dFdy(texels);
    float footprint2 = max(dot(dx, dx), dot(dy, dy));
    float detailBias = -.75 * (1. - smoothstep(2.25, 16., footprint2));
    vec2 ripple = (texture(surfaceDetail, uv, detailBias).rg - .5) * (2. * bump);
    vec3 n = normalize(normal);
    vec3 tangent = normalize(cross(n, abs(n.z) < .99 ? vec3(0., 0., 1.) : vec3(0., 1., 0.)));
    n = normalize(n + tangent * ripple.x + cross(n, tangent) * ripple.y);
    float facing = dot(viewAndVisibility.xyz, n);
    float incidence = abs(facing);
    // Average the fold in abs(dot) across the pixel. The bright peak
    // otherwise snaps through a single sample as a ridge moves past.
    float span = fwidth(facing);
    float overlap = max(0., .5 * span - incidence);
    incidence += overlap * overlap / max(span, .000001);
    // World Z is relative to the scroll time minus 127 rows.
    if (world.z > 126.9) discard;
    vec3 material = texture(surfacePalette, vec2(incidence, .5)).rgb;

    // Sample the stripe between mesh rows so narrow presets keep a steady peak as they scroll.
    float stripe = 1. - smoothstep(0., max(.001, detailScale.y), abs(world.z - lineShape.x));
    float lineMix = .2 * abs(world.y) * stripe;
    vec3 ground = mix(material, lineColour * fadeColour, lineMix);
    float side = min(1., abs(2. * across));
    float visible = viewAndVisibility.w * (1. - side * side * side);
    // The stock terrain target caps the fogged colour before focus and feedback can spread it.
    vec3 colour = mix(fogColour, ground * terrainGain, visible);
    pixel = vec4(clamp(colour, 0., 1.), blur);
}
