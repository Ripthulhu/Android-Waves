#version 300 es
precision highp float;

uniform vec2 terrainScale, detailScale;
uniform vec3 fogColour, lineColour, lineShape;
uniform float detailTravel, slide, bump, fadeColour, terrainGain, progress, skyBlur;
uniform bool hdrHighlights;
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
    vec2 texels = uv * 128.;
    vec2 dx = dFdx(texels), dy = dFdy(texels);
    float footprint2 = max(dot(dx, dx), dot(dy, dy));
    float detailBias = -.75 * (1. - smoothstep(2.25, 16., footprint2));
    vec2 ripple = (texture(surfaceDetail, uv, detailBias).rg - .5) * (2. * bump);
    vec3 n = normalize(normal);
    // The heightfield normal always points upward, so the across-terrain tangent stays continuous on steep slopes.
    vec3 tangent = normalize(vec3(n.y, -n.x, 0.));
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
    // Let the last rows disappear into fog before the mesh ends, even in clear presets.
    float endFade = smoothstep(0., 4., min(world.z + progress, 126.9 - world.z));
    float visible = viewAndVisibility.w * (1. - side * side * side) * endFade;
    vec3 colour = mix(fogColour, ground * terrainGain, visible);
    vec3 surface = clamp(colour, 0., 1.);
    if (hdrHighlights) {
        // Keep the SDR palette and give its brightest reflections room to vary before the lens passes.
        vec3 highlight = max(colour - 1., 0.);
        float peak = max(highlight.r, max(highlight.g, highlight.b));
        surface += .35 * highlight / (.35 + peak);
    }
    // At the side of the mesh the colour has faded to sky. Let its focus input fade there too.
    float focusSupport = endFade * smoothstep(0., .1, 1. - side);
    pixel = vec4(surface, mix(skyBlur, blur, focusSupport));
}
