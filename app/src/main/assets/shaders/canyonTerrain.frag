#version 300 es
precision highp float;

uniform vec2 detailScale;
uniform vec3 fogColour, lineColour, lineShape;
uniform float detailTravel, bump, fadeColour, terrainGain, skyBlur;
uniform bool hdrHighlights;
uniform highp sampler2D surfaceDetail;
uniform highp sampler2D surfacePalette;
in vec3 world, normal;
in vec4 viewAndVisibility;
in float across;
in float blur;
out vec4 pixel;

void main() {
    vec2 uv = vec2((.5 + across) * detailScale.x, world.z * detailScale.x / 127. + detailTravel);
    // Keep the original bilinear grain nearby and restore full mip filtering towards the horizon.
    vec2 texels = uv * 128.;
    vec2 dx = dFdx(texels), dy = dFdy(texels);
    float footprint2 = max(dot(dx, dx), dot(dy, dy));
    float detailBias = -.75 * (1. - smoothstep(2.25, 16., footprint2));
    vec2 ripple = (texture(surfaceDetail, uv, detailBias).rg - .5) * (2. * bump);
    vec3 n = normalize(normal);
    // The heightfield normal always points upward, so the across-terrain tangent stays continuous on steep slopes.
    vec3 tangent = normalize(vec3(n.y, -n.x, 0.));
    // Both texture axes increase with the grid. On flat ground the second slope points along positive Z.
    n = normalize(n + tangent * ripple.x + cross(tangent, n) * ripple.y);
    float facing = dot(viewAndVisibility.xyz, n);
    float incidence = abs(facing);
    // Average abs(facing) over both pixel axes. A diagonal crossing has a
    // triangular or trapezoidal distribution of angles across the pixel.
    vec2 change = abs(vec2(dFdx(facing), dFdy(facing)));
    float major = max(change.x, change.y);
    float minor = min(change.x, change.y);
    float overlap = max(0., .5 * (major + minor) - incidence);
    float edge = min(minor, overlap);
    float area = overlap * (overlap - edge) + edge * edge / 3.;
    incidence += area * overlap / max(major * max(overlap, minor), 1.e-16);
    // World Z is relative to the scroll time minus 127 rows.
    if (world.z > 126.9) discard;
    // Invert CanyonPalette's quartic spacing and sample between the two endpoint texel centres.
    float position = 1. - sqrt(sqrt(max(0., 1. - incidence)));
    float width = float(textureSize(surfacePalette, 0).x);
    vec3 material = texture(surfacePalette, vec2((position * (width - 1.) + .5) / width, .5)).rgb;

    // Sample the stripe between mesh rows so narrow presets keep a steady peak as they scroll.
    float stripe = 1. - smoothstep(0., max(.001, detailScale.y), abs(world.z - lineShape.x));
    float lineMix = .2 * abs(world.y) * stripe;
    vec3 line = lineColour * fadeColour;
    vec3 ground = mix(material, line, lineMix);
    if (lineMix > 1.) {
        // Extrapolating RGB separately can turn a pale Voyage sweep pure green.
        // Keep the peak, including overdrive, and darken the entire stripe together.
        float peak = max(ground.r, max(ground.g, ground.b));
        float linePeak = max(.0001, max(line.r, max(line.g, line.b)));
        // Unlit channels can still subtract from the fog. Ease that shadow out
        // as a preset blend brings the channel into the stripe.
        vec3 lit = smoothstep(vec3(0.), vec3(.5 * linePeak), line);
        ground = line * max(.5, peak / linePeak) + (1. - lit) * min(ground, vec3(0.));
    }
    float side = min(1., abs(2. * across));
    // Keep four rows at the near edge and just two at the distant clip.
    // Both fades stay fixed in world space when the row ring rolls over.
    float endFade = smoothstep(0., 4., min(world.z, 2. * (126.9 - world.z)));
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
