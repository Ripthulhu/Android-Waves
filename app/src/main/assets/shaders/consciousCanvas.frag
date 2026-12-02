#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform sampler2D uPaint;
uniform vec3 uBackground;
uniform vec2 uLight;
uniform bool uPortrait, uOpaque;
in vec2 vUV;
out vec4 outColor;
void main() {
    vec2 uv = uPortrait ? vec2(vUV.y,1.-vUV.x) : vUV;
    vec4 ink = texture(uPaint,uv);
    float coverage = ink.a*uLight.y;
    outColor = vec4(uBackground*(1.-coverage)+ink.rgb*uLight.x,uOpaque ? 1. : coverage);
}
