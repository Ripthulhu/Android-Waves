#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
layout(location=0) in vec4 aPose;  // centre and unit heading
layout(location=1) in vec2 aScale;
layout(location=2) in vec4 aInk;   // pigment and grid weight on this simulation tick
layout(location=3) in vec4 aPreviousPose;
layout(location=4) in vec2 aPreviousScale;
layout(location=5) in vec4 aPreviousInk;
layout(location=6) in vec2 aGridSpacing;
layout(location=7) in vec2 aPreviousGridSpacing;
uniform vec2 uSize;
uniform float uRotation;
uniform float uGridFraction;
uniform bool uPortrait;
uniform vec4 uDisplay;
out vec2 vLocal;
flat out vec3 vPigment;
vec2 brushAxes(vec2 scale) {
    return max(vec2(.001),vec2(13.4335,13.4601)*scale);
}
vec2 onGrid(vec2 centre,vec2 spacing,vec2 axes,float weight) {
    vec2 offset = floor(centre/spacing+.5)*spacing-centre;
    return centre + offset * min(1.,.5*min(axes.x,axes.y)/max(.001,length(offset))) * weight;
}
void main() {
    vec2 corners = vec2(gl_VertexID & 1, gl_VertexID >> 1)*2.-1.;
    vec2 axes = brushAxes(aScale);
    vec2 extent = vec2(uSize.x/uSize.y,1.)*540.;
    mat2 rotation = mat2(cos(uRotation),sin(uRotation),-sin(uRotation),cos(uRotation));
    vec2 centre = rotation*aPose.xy;
    vec2 previous = rotation*aPreviousPose.xy;
    int member = gl_InstanceID % 60;
    if (member >= 30) {
        if (aInk.a > 0.)
            centre = onGrid(centre,aGridSpacing*extent,axes,aInk.a);
        if (uGridFraction > 0. && aPreviousInk.a > 0.)
            previous = onGrid(previous,aPreviousGridSpacing*extent,brushAxes(aPreviousScale),aPreviousInk.a);
    }
    // Snap only the two worker samples. Snapping a subframe can throw a brush
    // past both endpoints when the stroke crosses a grid boundary.
    if (uGridFraction > 0.) centre = mix(previous,centre,uGridFraction);
    vec2 quad = corners*(axes + 1080./uSize.y);
    vec2 heading = aPose.zw;
    vec2 point = centre + rotation*(heading*quad.x + vec2(-heading.y,heading.x)*quad.y);
    gl_Position = vec4(point/extent,0.,1.);
    if (uPortrait) gl_Position.xy = vec2(-gl_Position.y,gl_Position.x);
    vLocal = quad/axes;
    vPigment = uDisplay.w > 0. ? aInk.rgb*uDisplay.w+uDisplay.rgb : aInk.rgb;
}
