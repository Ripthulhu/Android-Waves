#version 300 es
precision highp float;
in vec2 vUV;
layout(location=0) out vec4 outColor;
uniform float _Alpha;
uniform float _DayTime;

// PS3 music Lines uses back_colours1 with the same fullscreen UV as the monthly shader.
void main() {
    vec2 corner = vUV - 1.5;
    float haze = exp(-.5 * dot(corner, corner));
    vec2 light = vUV - vec2(.4, .1);
    float radius = light.x * light.x / 6.0 + light.y * light.y;
    float height = 1.0 - vUV.y;
    float red = .4 * exp(-.4 * height)
              + .6 * exp(-16.0 * (1.0 + .5 * cos(_DayTime)) * radius)
              + .375 * haze;
    float green = .3 * exp(-.2 * height) + .3 * haze + .25 * exp(-12.0 * radius);
    float blue = .45 * exp(-8.0 * radius) + .6 * haze + .5 * exp(-.1 * height);
    float fade = .4 * (1.0 + tanh(clamp(2.5 * (vUV.y - .2 * vUV.x - .4), -10.0, 10.0)));
    // The PS3 processes this intermediate through its display passes. Match
    // the visible gradient in Android's direct-to-display compositor.
    vec3 display = vUV.y * fade * vec3(red, green, blue);
    outColor = vec4(clamp(display * display * vec3(2.13, 1.41, 1.31), 0.0, 1.0), _Alpha);
}
