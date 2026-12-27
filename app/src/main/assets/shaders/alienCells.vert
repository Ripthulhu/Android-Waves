#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
layout(location=0) in vec2 aSite;
layout(location=1) in vec2 aEdgeA;
layout(location=2) in vec2 aEdgeB;
layout(location=3) in vec4 aIndex; // site, current ink, previous ink, transition
uniform vec2 uSize;
uniform vec3 uLight;
uniform vec4 uPalette[21], uSpread, uHeight, uCentre, uDotRadii, uSlowInk;
uniform float uWidthPhase, uBassWidth;
out vec2 vOffset, vCanvas;
flat out vec2 vEdgeA, vEdgeB;
flat out vec3 vColour;
flat out vec2 vSiteDot;
flat out vec3 vMarkCoverage;
out vec3 vBarycentric;
flat out vec2 vStroke;

// All six cell layers use this transform. Masks and radii stay in worker
// coordinates. The final radial shade and wire width use screen coordinates.
const vec2 cellToCanvas = vec2(.8, -.8);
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
    return vec4(mix(500.,550.,uCentre[i]),halfWidth,height,feather);
}

float mask(vec2 p, int i, vec4 area) {
    vec2 d = p-vec2(centres[i],area.x);
    return 1.-clamp(max(abs(d.x)-area.y, max(d.y,-d.y-area.z))/area.w,0.,1.);
}

float mark(vec2 p, int i, vec4 area) {
    int j = band(p.x);
    vec4 disk = j == i ? area : bounds(j);
    // Both disk masks use the oscillator's narrower horizontal spread.
    disk.y = mix(50.,110.,uWidthPhase);
    return mask(p,j,disk);
}

void main() {
    vec2 landscape = vec2(max(uSize.x,uSize.y), min(uSize.x,uSize.y));
    float scale = uSize.x >= uSize.y ? uSize.y / 1080. : max(landscape.x / 1920., landscape.y / 1080.);
    if (gl_VertexID >= 6) {
        int k = gl_VertexID - 6;
        float radius = uDotRadii[gl_InstanceID % 4];
        vOffset = (2.*vec2(k % 2, k / 2)-1.) * (radius + 1./(scale*cellToCanvas.x));
        vCanvas = (aSite + vOffset) * cellToCanvas;
        vSiteDot = vec2(radius, 0.);
        vColour = uSlowInk.rgb * uLight.y;
        vStroke = vec2(-1., floor(255.*uSlowInk.a*(1.-float(gl_InstanceID)/250.))/255.);
        vec2 clip = vCanvas * (2. * scale) / landscape;
        if (uSize.y > uSize.x) clip = vec2(-clip.y, clip.x);
        gl_Position = vec4(clip,0.,1.);
        return;
    }
    int corner = gl_VertexID % 3;
    vOffset = corner == 0 ? vec2(0.) : corner == 1 ? aEdgeA : aEdgeB;
    vCanvas = aSite + vOffset;
    vEdgeA = aEdgeA;
    vEdgeB = aEdgeB;
    vec2 a = aSite+aEdgeA, b = aSite+aEdgeB;
    // The ground covers every cell, even when a corner extends outside the canvas.
    vColour = uPalette[1].rgb * uLight.y;
    int group = int(aIndex.x) % 4;
    vSiteDot = vec2(uDotRadii[group], 1.-aIndex.x/250.);
    vec2 mid = (aSite+a+b)*.333;
    int i = band(mid.x);
    vec4 area = bounds(i);
    vec2 centre = vec2(centres[i],area.x);
    vec3 corners = vec3(mask(aSite,i,area), mask(a,i,area), mask(b,i,area));
    vMarkCoverage = vec3(mark(aSite,i,area), mark(a,i,area), mark(b,i,area));
    vBarycentric = vec3(0.);
    vBarycentric[corner] = 1.;
    vStroke = vec2(0.);
    if (gl_VertexID >= 3) {
        float coverage = mask(mid,i,area);
        float weight = corners.x*corners.y*corners.z;
        if (weight < .001 || coverage == 0.) {
            gl_Position = vec4(2.,2.,0.,1.);
            return;
        }
        if (weight < 1.) {
            vec3 dist = vec3(distance(aSite,centre), distance(a,centre), distance(b,centre));
            // Share the pull near a tie so the retracting tip cannot jump across the cell.
            float farthest = max(dist.x,max(dist.y,dist.z));
            vec3 pull = smoothstep(farthest-32., farthest, dist);
            pull /= pull.x+pull.y+pull.z;
            // Moving each corner towards its opposite midpoint by t*pull removes
            // t - .75*t*t*pairSum of the area. Keep the original area at every tie.
            float pairSum = dot(pull,pull.yzx);
            float removed = (1.-weight)*(1.-weight);
            float t = 2.*removed / (1.+sqrt(max(0.,1.-3.*pairSum*removed)));
            vec2 opposite = .5*(aEdgeA+aEdgeB-vOffset);
            vOffset = mix(vOffset, opposite, t*pull[corner]);
            vCanvas = aSite+vOffset;
        }
        int base = 2 + 4*i;
        vec4 cell = mix(uPalette[base + int(aIndex.z)], uPalette[base + int(aIndex.y)], aIndex.w);
        vColour = mix(vColour, cell.rgb*uLight.y, cell.a*coverage);
        vStroke = vec2(scale, uPalette[20].a*coverage);
    }
    vCanvas *= cellToCanvas;
    vec2 clip = vCanvas * (2. * scale) / landscape;
    if (uSize.y > uSize.x) clip = vec2(-clip.y, clip.x);
    gl_Position = vec4(clip,0.,1.);
}
