#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp sampler2D;
uniform sampler2D uScene;
uniform bool uSdr;
in vec2 vUV;
layout(location=0) out vec4 pixel;

#include "displayColour.glsl"

void main() {
    pixel = displayColour(texture(uScene, vUV).rgb, uSdr);
}
