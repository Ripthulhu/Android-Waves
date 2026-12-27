#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform vec3 uLight;
uniform vec4 uPalette[21];
in vec2 vOffset, vCanvas;
flat in vec2 vEdgeA, vEdgeB;
flat in vec3 vColour;
flat in vec2 vSiteDot;
flat in vec3 vMarkCoverage;
in vec3 vBarycentric;
flat in vec2 vStroke;
out vec4 outColor;

void main() {
    float site = length(vOffset) - vSiteDot.x;
    float aa = max(fwidth(site), .001);
    // Both RGB and alpha interpolate along the captured two-ring strip.
    float ring = clamp(length(vCanvas)/740.4447 - 1.,0.,1.);
    vec3 shade = mix(vec3(114.,99.,82.)/255.,uPalette[19].rgb,ring) * uLight.y;
    if (vStroke.x < 0.) {
        float alpha = (1. - smoothstep(-.5*aa,.5*aa,site)) * vStroke.y;
        vec3 disk = mix(vColour,shade,ring*uPalette[19].a);
        outColor = vec4(mix(uPalette[0].rgb*uLight.x,disk,uLight.z),alpha);
        return;
    }
    vec2 endDist = vec2(length(vOffset-vEdgeA),length(vOffset-vEdgeB));
    float junction = min(endDist.x,endDist.y) - 2.;
    float dots = (1. - smoothstep(-.5*aa,.5*aa,site)) * mix(vSiteDot.y*uPalette[18].a,1.,vMarkCoverage.x);
    aa = max(fwidth(junction), .001);
    float endMask = endDist.x < endDist.y ? vMarkCoverage.y : vMarkCoverage.z;
    dots = max(dots, (1.-smoothstep(-.5*aa,.5*aa,junction))*mix(uPalette[18].a/3.,1.,endMask));
    // Perpendicular distances keep a diagonal stroke as thin as a horizontal one.
    vec3 dx = dFdx(vBarycentric), dy = dFdy(vBarycentric);
    vec3 edgePixels = vBarycentric * inversesqrt(max(dx*dx+dy*dy,vec3(1e-10)));
    float nearest = min(edgePixels.x,min(edgePixels.y,edgePixels.z));
    float line = clamp(.5+.5*vStroke.x-nearest,0.,min(1.,vStroke.x))*vStroke.y;
    vec3 colour = mix(vColour, uPalette[20].rgb*uLight.y, line);
    colour = mix(colour,uPalette[18].rgb*uLight.y,dots);
    colour = mix(colour,shade,ring*uPalette[19].a);
    outColor = vec4(mix(uPalette[0].rgb*uLight.x,colour,uLight.z),1.);
}
