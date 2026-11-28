#version 300 es
precision mediump float;
in highp vec2 vUV;
uniform highp sampler2D scene;
layout(location=0) out vec4 outColor;
void main() {
    outColor = texture(scene, vUV);
}
