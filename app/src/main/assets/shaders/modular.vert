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
uniform vec4 uContacts[64];
uniform int uFirst, uMarks, uActive;
out vec2 vLocal;
flat out float vHalfLength, vRadius;
flat out vec4 vInk;

// A connected side relaxes to its resting width, including after slot release.
vec2 suppression(int index, float x) {
    vec2 amount = vec2(0.);
    for (int i = 0; i < uActive; ++i) {
        vec4 contact = uContacts[i];
        bool from = int(contact.x) == index;
        if (!from && int(contact.y) != index) continue;
        int other = int(from ? contact.y : contact.x);
        float weight = from ? contact.z : contact.w;
        if (texelFetch(uLayout,ivec2(0,other),0).x < x) amount.x = max(amount.x,weight);
        else amount.y = max(amount.y,weight);
    }
    return amount;
}

vec2 barCentre(int index, vec2 home, int group, float extra, float fitX) {
    vec3 outside = texelFetch(uLayout,ivec2(2,index),0).xyz;
    float entry = uEntry[group / 4][group % 4];
    vec2 centre = home + outside.xy*(1.-entry);
    centre.x *= fitX;
    // Extend only the part of the slide beyond the 16:9 frame. A fully played
    // bar must reach its original trajectory before its leading cap enters.
    if (extra > 0. && outside.x != 0.) {
        float clearance = outside.z - (960./1.16 + vRadius);
        centre.x += sign(outside.x)*extra*(1.-smoothstep(0.,clearance,abs(outside.x)*entry));
    }
    return centre;
}

vec2 anchor(int index, float extra, float fitX, out float homeX) {
    vec2 home = texelFetch(uLayout,ivec2(0,index),0).xy;
    homeX = home.x;
    int group = int(texelFetch(uLayout,ivec2(1,index),0).w);
    return barCentre(index,home,group,extra,fitX);
}

void main() {
    vec2 size = vec2(max(uSize.x,uSize.y),min(uSize.x,uSize.y));
    float pixel = 1080. / size.y / 1.16;
    float extra = max(0., 540.*size.x/size.y - 960.) / 1.16;
    // Fit every column on narrow displays while preserving row spacing, cap
    // radii and cable thickness. Wide displays keep the original centre.
    float fitX = min(1., (9.*size.x)/(16.*size.y));
    float side = (gl_VertexID & 1) == 0 ? -1. : 1.;
    vec2 p;
    vRadius = 6.5;
    if (uMarks != 0) {
        int index = uFirst+gl_InstanceID;
        vec4 home = texelFetch(uLayout,ivec2(0,index),0);
        vec4 played = texelFetch(uLayout,ivec2(1,index),0);
        vec2 centre = barCentre(index,home.xy,int(played.w),extra,fitX);
        int ch = int(played.z);
        float channel = ch < 3 ? uChannels[clamp(ch,0,2)] : 0.;
        vec2 widths = mix(home.zw,played.xy,channel*(1.-suppression(index,home.x))) * fitX;
        vHalfLength = .5*(widths.x+widths.y);
        vLocal = vec2((gl_VertexID & 2) == 0 ? -1. : 1.,side)*(vec2(vHalfLength,0.)+vRadius+pixel);
        p = centre + vec2(.5*(widths.y-widths.x),0.) + vLocal;
    } else {
        ivec2 ends = uEnds[gl_InstanceID];
        float homeA, homeB;
        vec2 a = anchor(ends.x,extra,fitX,homeA);
        vec2 b = anchor(ends.y,extra,fitX,homeB);
        vec2 tip = uTips[gl_InstanceID];
        float t = mix(tip.x,tip.y,float(gl_VertexID/2)/63.);
        float t2 = t*t, t3=t2*t;
        vec2 delta = b-a;
        // Keep the original bend direction when a departing bar slides past
        // the other end. The curve still follows both moving centres.
        float distanceX = length(vec2(delta.x,delta.y*fitX));
        vec2 tangent = vec2((homeB > homeA ? 1.5 : -1.5)*distanceX,0.);
        p = a + delta*(3.*t2-2.*t3) + tangent*(2.*t3-3.*t2+t);
        vec2 d = delta*(6.*t-6.*t2) + tangent*(6.*t2-6.*t+1.);
        float offset = side*(vRadius+pixel);
        p += offset*vec2(-d.y,d.x)/max(length(d),.001);
        vLocal = vec2(0.,offset);
        vHalfLength = 0.;
    }
    // Source canvas has positive Y down; rotate the complete layout in portrait.
    vec2 clip = (1.16*p + vec2(0.,260.))*vec2(1.,-1.)/(size*(540./size.y));
    if (uSize.y > uSize.x) clip = vec2(-clip.y,clip.x);
    gl_Position = vec4(clip,0.,1.);
    vInk = uInk;
}
