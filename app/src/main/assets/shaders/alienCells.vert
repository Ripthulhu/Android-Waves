#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
layout(location=0) in vec2 aSite;
layout(location=1) in vec2 aEdgeA;
layout(location=2) in vec2 aEdgeB;
layout(location=3) in float aIndex;
uniform vec2 uSize;
uniform vec3 uLight;
uniform vec4 uPalette[21], uSpread, uHeight, uCentre, uDotRadii;
uniform float uWidthPhase, uBassWidth;
out vec2 vOffset, vCanvas;
flat out vec2 vEdgeA, vEdgeB;
flat out vec3 vColour;
flat out vec2 vSiteDot;
flat out vec3 vMarkCoverage;
out vec3 vBarycentric;
flat out vec2 vStroke;

const float centres[4] = float[4](-800.,-300.,300.,800.);

// The four ink bands never overlap, even at their maximum spread and feather.
int band(float x) {
    return x < -550. ? 0 : x < 0. ? 1 : x < 550. ? 2 : 3;
}

vec4 bounds(int i) {
    float height = mix(1000.*uSpread[i], i == 1 ? 1000. : 1500., uHeight[i]);
    float feather = mix(mix(1.,50.,uSpread[i]),50.,uHeight[i]);
    float halfWidth = mix(mix(50.,80.,uSpread[i]),120.,uWidthPhase);
    if (i == 1) halfWidth = mix(halfWidth,120.,uBassWidth);
    return vec4(mix(-500.,-550.,uCentre[i]),halfWidth,height,feather);
}

float mask(vec2 p, int i, vec4 area) {
    vec2 d = p-vec2(centres[i],area.x);
    return 1.-clamp(max(abs(d.x)-area.y, max(-d.y,d.y-area.z))/area.w,0.,1.);
}

float mark(vec2 p, int i, float coverage) {
    int j = band(p.x);
    return j == i ? coverage : mask(p,j,bounds(j));
}

void main() {
    int corner = gl_VertexID % 3;
    vOffset = corner == 0 ? vec2(0.) : corner == 1 ? aEdgeA : aEdgeB;
    vCanvas = aSite + vOffset;
    vEdgeA = aEdgeA;
    vEdgeB = aEdgeB;
    vec2 a = aSite+aEdgeA, b = aSite+aEdgeB;
    vec2 outer = max(abs(aSite), max(abs(a), abs(b)));
    float ground = 1.-clamp(max(outer.x-1200.,outer.y-800.)/10.,0.,1.);
    vColour = mix(uPalette[0].rgb * uLight.x, uPalette[1].rgb * uLight.y, ground);
    int group = int(aIndex) % 4;
    vSiteDot = vec2(uDotRadii[group], 1.-aIndex/250.);
    vec2 mid = (aSite+a+b)*.333;
    int i = band(mid.x);
    vec4 area = bounds(i);
    vec2 centre = vec2(centres[i],area.x);
    vec3 corners = vec3(mask(aSite,i,area), mask(a,i,area), mask(b,i,area));
    vMarkCoverage = vec3(mark(aSite,i,corners.x), mark(a,i,corners.y), mark(b,i,corners.z));
    vBarycentric = vec3(0.);
    vBarycentric[corner] = 1.;
    vStroke = vec2(0.);
    vec2 landscape = vec2(max(uSize.x,uSize.y), min(uSize.x,uSize.y));
    float scale = uSize.x >= uSize.y ? uSize.y / 1080. : max(landscape.x / 1920., landscape.y / 1080.);
    if (gl_VertexID >= 3) {
        float coverage = mask(mid,i,area);
        float weight = corners.x*corners.y*corners.z;
        if (weight < .001 || coverage == 0.) {
            gl_Position = vec4(2.,2.,0.,1.);
            return;
        }
        if (weight < 1.) {
            vec3 dist = vec3(distance(aSite,centre), distance(a,centre), distance(b,centre));
            int tip = dist.x >= max(dist.y,dist.z) ? 0 : dist.y >= dist.z ? 1 : 2;
            if (corner == tip) {
                vec2 opposite = .5*(aEdgeA+aEdgeB-vOffset);
                vOffset = mix(vOffset, opposite, (1.-weight)*(1.-weight));
                vCanvas = aSite+vOffset;
            }
        }
        // Key the ink to the site. Neighbours entering another cell can change its triangle count.
        vec4 cell = uPalette[2 + 4*i + group];
        vColour = mix(vColour, cell.rgb*uLight.y, cell.a*coverage);
        vStroke = vec2(scale, uPalette[20].a*coverage);
    }
    vec2 clip = vCanvas * (2. * scale) / landscape;
    if (uSize.y > uSize.x) clip = vec2(-clip.y, clip.x);
    gl_Position = vec4(clip,0.,1.);
}
