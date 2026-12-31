#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp sampler2D;
uniform sampler2D uScene;
uniform vec4 uBackdropFrame;
in vec2 vUV;
layout(location=0) out vec4 pixel;

#include "displayColour.glsl"
#include "homeLight.glsl"

void main() {
    vec3 scene;
    if (uBackdropFrame.w > 0.) {
        vec2 uv = vUV + (vUV - .5) * uBackdropFrame.xy + vec2(uBackdropFrame.z, 0.);
        scene = homeTone(texture(uScene, uv).rgb) * (uBackdropFrame.w - 1.);
    } else {
        scene = texture(uScene, vUV).rgb;
    }
    pixel = displayColour(scene);
}
