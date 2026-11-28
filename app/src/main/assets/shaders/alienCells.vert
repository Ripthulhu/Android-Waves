#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform vec2 uSize, uLight;
uniform float uTime;
uniform vec3 uAudio;
out vec2 vOffset;
out vec2 vCanvas;
flat out vec2 vEdgeA, vEdgeB;
flat out vec3 vColour;
flat out float vInk;

uint hash(ivec2 cell) {
    uint n = uint(cell.x) * 0x9e3779b9u ^ uint(cell.y) * 0x85ebca6bu;
    n ^= n >> 16; n *= 0x7feb352du; return n ^ (n >> 15);
}

vec2 site(ivec2 cell) {
    uint bits = hash(cell);
    vec2 phase = vec2(bits & 1023u, (bits >> 10) & 1023u) * .006136;
    vec2 c = vec2(float(cell.x) + .5 * float(cell.y & 1), .8660254 * float(cell.y));
    return c + .105 * sin(phase * 3.9) + (.115 + .038 * uAudio.y) * sin(phase + uTime * vec2(.29, .23));
}

vec2 neighbor(ivec2 cell, int k, vec2 centre) {
    const ivec2 delta[6] = ivec2[6](ivec2(1,0),ivec2(0,1),ivec2(-1,1),
        ivec2(-1,0),ivec2(-1,-1),ivec2(0,-1));
    ivec2 d = delta[k % 6];
    d.x += (cell.y & 1) * abs(d.y);
    return site(cell + d) - centre;
}

vec2 corner(vec2 a, vec2 b) {
    return .5 * (dot(a,a) * vec2(b.y,-b.x) + dot(b,b) * vec2(-a.y,a.x))
        / (a.x*b.y - a.y*b.x);
}

void main() {
    ivec2 cell = ivec2(gl_InstanceID % 24 - 1, gl_InstanceID / 24 - 1);
    vec2 centre = site(cell);
    int edge = gl_VertexID / 3;
    vec2 sharedSide = neighbor(cell, edge+1, centre);
    vEdgeA = corner(neighbor(cell,edge,centre),sharedSide);
    vEdgeB = corner(sharedSide,neighbor(cell,edge+2,centre));
    int k = gl_VertexID % 3;
    vOffset = k == 0 ? vec2(0.) : k == 1 ? vEdgeA : vEdgeB;
    // Fit about 250 sites across the visible canvas in either orientation.
    vec2 scale = vec2(2./20.5,2./10.65);
    vec2 clip = (centre + vOffset) * scale - 1.;
    vCanvas = clip;
    if (uSize.y > uSize.x) clip = vec2(-clip.y, clip.x);
    gl_Position = vec4(clip,0.,1.);

    vec2 p = (centre + (vEdgeA + vEdgeB) / 3.) * scale - 1.;
    vec2 cellPosition = centre * scale - 1.;
    vec2 border = vec2(.921 + .042*sin(4.*p.y + .11*uTime),
                       .946 + .045*sin(5.*p.x - .13*uTime));
    float rim = max(abs(cellPosition.x) / border.x, abs(cellPosition.y) / border.y);
    float field = 1. - smoothstep(.994,1.008,rim);
    vec2 pulseCentre = vec2(.65*sin(.29*uTime-.93), .58*sin(.37*uTime+.80));
    vec2 distanceToPulse = abs(p - pulseCentre) * vec2(1.75,1.);
    float radius = max(distanceToPulse.x,distanceToPulse.y);
    float ink = 1. - smoothstep(.072+.12*uAudio.x,.16+.23*uAudio.x,radius);
    float band = abs(p.y - .66 * sin(.39*uTime+2.3));
    ink = max(ink, (1. - smoothstep(.025,.11,band)) * uAudio.z * .66);
    float facet = float(hash(cell + ivec2(edge,0)) & 255u) / 255.;
    vec3 paper = vec3(.713,.618,.502) * uLight.x;
    vec3 ground = vec3(.481,.195,.190) * uLight.y;
    vec3 red = mix(vec3(.66,.178,.145),vec3(.87,.267,.202),facet) * uLight.y;
    vColour = mix(paper,mix(ground,red,ink),field);
    vInk = (.035 + .32*ink + .19*uAudio.z) * field;
}
