#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform highp sampler2D uSource;
uniform vec2 uStep;
in vec2 vUV;
out vec4 pixel;

vec3 pair(float distance) {
    vec2 offset = uStep * distance;
    return texture(uSource, vUV - offset).rgb + texture(uSource, vUV + offset).rgb;
}

void main() {
    // The Purple Wave halo spreads farther in blue than it does in red.
    vec3 light = texture(uSource, vUV).rgb * vec3(.23865032, .21311022, .18759087)
               + pair(1.) * vec3(.20002578, .18565437, .16831830)
               + pair(2.) * vec3(.11777626, .12274613, .12158787)
               + pair(3.) * vec3(.04871665, .06159028, .07071123)
               + pair(4.) * vec3(.01415614, .02345408, .03310746)
               + pair(5.) * vec3(0., 0., .01247965);
    pixel = vec4(light, 1.);
}
