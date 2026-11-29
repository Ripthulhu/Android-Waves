#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uLayout;
uniform vec2 uSize;
uniform vec4 uInk;
uniform vec3 uChannels;
uniform vec4 uEntry[32];
uniform ivec2 uEnds[64];
uniform vec2 uTips[64];
uniform int uFirst, uMarks;
out vec2 vLocal;
flat out float vHalfLength, vRadius;
flat out vec4 vInk;

void bar(int index, out vec2 centre, out vec2 widths) {
    vec4 home = texelFetch(uLayout,ivec2(0,index),0);
    vec4 played = texelFetch(uLayout,ivec2(1,index),0);
    vec2 outside = texelFetch(uLayout,ivec2(2,index),0).xy;
    int ch = int(played.z);
    widths = mix(home.zw,played.xy,ch < 3 ? uChannels[clamp(ch,0,2)] : 0.);
    int group = int(played.w);
    centre = home.xy + outside*(1.-uEntry[group / 4][group % 4]);
}

void main() {
    float pixel = 1080. / min(uSize.x,uSize.y) / 1.16;
    float side = (gl_VertexID & 1) == 0 ? -1. : 1.;
    vec2 p;
    vRadius = 6.5;
    if (uMarks != 0) {
        vec2 centre, widths;
        bar(uFirst+gl_InstanceID,centre,widths);
        vHalfLength = .5*(widths.x+widths.y);
        vLocal = vec2((gl_VertexID & 2) == 0 ? -1. : 1.,side)*(vec2(vHalfLength,0.)+vRadius+pixel);
        p = centre + vec2(.5*(widths.y-widths.x),0.) + vLocal;
    } else {
        ivec2 ends = uEnds[gl_InstanceID];
        vec2 a,b,wa,wb;
        bar(ends.x,a,wa);
        bar(ends.y,b,wb);
        float direction = b.x >= a.x ? 1. : -1.;
        a.x += direction*(direction > 0. ? wa.y : wa.x);
        b.x -= direction*(direction > 0. ? wb.x : wb.y);
        vec2 tip = uTips[gl_InstanceID];
        float t = mix(tip.x,tip.y,float(gl_VertexID/2)/63.);
        float t2 = t*t, t3=t2*t;
        vec2 delta = b-a;
        vec2 tangent = vec2(1.5*delta.x,0.);
        p = a + delta*(3.*t2-2.*t3) + tangent*(2.*t3-3.*t2+t);
        vec2 d = delta*(6.*t-6.*t2) + tangent*(6.*t2-6.*t+1.);
        float offset = side*(vRadius+pixel);
        p += offset*vec2(-d.y,d.x)/max(length(d),.001);
        vLocal = vec2(0.,offset);
        vHalfLength = 0.;
    }
    // Source canvas has positive Y down; rotate the complete layout in portrait.
    vec2 size = vec2(max(uSize.x,uSize.y),min(uSize.x,uSize.y));
    vec2 clip = (1.16*p + vec2(0.,260.))*vec2(1.,-1.)/(size*(540./size.y));
    if (uSize.y > uSize.x) clip = vec2(-clip.y,clip.x);
    gl_Position = vec4(clip,0.,1.);
    vInk = uInk;
}
