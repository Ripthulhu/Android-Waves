#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uTracks;
uniform int uNewest;
uniform vec2 uSize;
uniform vec3 uAudio;
uniform float uFraction;
out float vAcross, vAge;
flat out vec3 vPigment;

vec2 track(int member, int back, int samples) {
    int row = back == 0 ? 0 : 1 + (uNewest + samples - (back - 1)) % samples;
    return texelFetch(uTracks,ivec2(member,row),0).rg;
}

void main() {
    int samples = textureSize(uTracks,0).y - 1;
    int member = gl_InstanceID;
    int section = gl_VertexID / 2;
    int back = max(0, section - 8);
    vec2 p = track(member,back,samples);
    vec2 tangent = track(member,max(back-1,0),samples) - track(member,min(back+1,samples),samples);
    if (dot(tangent,tangent) < .0001) tangent = vec2(1.,0.);
    tangent = normalize(tangent);
    vec2 n = vec2(-tangent.y,tangent.x);
    float variation = fract(float(member) * .618034 + .19);
    vAcross = (gl_VertexID & 1) == 0 ? -1. : 1.;
    vAge = back == 0 ? 0. : min(1.,(float(back - 1) + uFraction) / float(samples - 1));
    float head = member < 30 ? 60. + 24.*variation : 26. + 14.*variation;
    head *= 1. + .21*uAudio.x;
    float width;
    if (section <= 8) {
        float theta = 1.5707963 * float(section) / 8.;
        p += tangent * (head * cos(theta));
        width = head * sin(theta);
    } else {
        // The brush leaves a narrow tail behind a round, overlapping head.
        float distanceToHead = length(p - track(member,0,samples));
        float neck = smoothstep(0., 1., distanceToHead / (1.45*head));
        width = mix(head, 6.+5.*variation, neck) * (1.-vAge);
    }
    p += n * (vAcross * width);
    float aspect = max(uSize.x,uSize.y) / min(uSize.x,uSize.y);
    vec2 clip = vec2(p.x/aspect,p.y) / 460.;
    if (member >= 30) {
        vec2 spacing = member < 45 ? vec2(.01) : vec2(.03,.2);
        clip += (round(clip / spacing)*spacing - clip) * (.13*uAudio.z);
    }
    if (uSize.y > uSize.x) clip = vec2(-clip.y,clip.x);
    gl_Position = vec4(clip,0.,1.);

    vec3 rose = vec3(.83,.66,.62), coral = vec3(1.,.61,.47), gold = vec3(.74,.65,.48);
    vPigment = member < 30 ? mix(gold,rose,.38+.62*variation)
             : member < 45 ? mix(rose,coral,.52+.47*variation) : mix(gold,coral,.65*uAudio.y);
}
