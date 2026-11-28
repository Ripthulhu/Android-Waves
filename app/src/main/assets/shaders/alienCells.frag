#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
uniform vec2 uLight;
in vec2 vOffset;
in vec2 vCanvas;
flat in vec2 vEdgeA, vEdgeB;
flat in vec3 vColour;
flat in float vInk;
out vec4 outColor;

void main() {
    float site = length(vOffset) - .021;
    float junction = min(length(vOffset-vEdgeA),length(vOffset-vEdgeB)) - .014;
    float d = min(site,junction);
    float aa = max(fwidth(d), .0001);
    float dots = 1. - smoothstep(-.5*aa,.5*aa,d);
    vec3 colour = vColour + vec3(.63,.14,.08) * (vInk * dots * uLight.y);
    // The captured ring has a transparent inner radius and a broad, darker outer edge.
    float ring = clamp((length(vCanvas * vec2(960.,540.)) - 715.) / 715., 0., 1.);
    outColor = vec4(colour * (1. - .42 * ring),1.);
}
