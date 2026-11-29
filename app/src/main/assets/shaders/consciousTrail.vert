#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
layout(location=0) in vec4 aPose;  // centre and unit heading
layout(location=1) in vec2 aScale;
layout(location=2) in vec4 aInk;   // pigment and grid weight on this simulation tick
uniform vec2 uSize;
uniform float uRotation;
out vec2 vLocal;
flat out vec3 vPigment;
void main() {
    vec2 corners = vec2(gl_VertexID & 1, gl_VertexID >> 1)*2.-1.;
    vec2 axes = max(vec2(.001),vec2(13.4335,13.4601)*aScale);
    vec2 extent = vec2(uSize.x/uSize.y,1.)*540.;
    mat2 rotation = mat2(cos(uRotation),sin(uRotation),-sin(uRotation),cos(uRotation));
    vec2 centre = rotation*aPose.xy;
    int member = gl_InstanceID % 60;
    if (member >= 30) {
        vec2 spacing = (member < 45 ? vec2(.01) : vec2(.03,.2))*extent;
        vec2 offset = floor(centre/spacing+.5)*spacing-centre;
        // Move the stamp together so a coarse beat grid cannot fold its triangles.
        centre += offset * min(1.,.5*min(axes.x,axes.y)/max(.001,length(offset))) * aInk.a;
    }
    vec2 quad = corners*(axes + 1080./uSize.y);
    vec2 heading = aPose.zw;
    vec2 point = centre + rotation*(heading*quad.x + vec2(-heading.y,heading.x)*quad.y);
    gl_Position = vec4(point/extent,0.,1.);
    vLocal = quad/axes;
    vPigment = aInk.rgb;
}
