#version 300 es
precision highp float;
in vec2 vUV;
uniform highp sampler2D terrainImage, previousFrame;
uniform float softness, retention, presetMinScale;
uniform int focusSamples;
uniform bool nativeResolution;
uniform bool toDisplay, uSdr;
uniform vec3 focusScale; // Blur footprint in UV and pixels at this render size.
uniform vec2 feedbackScale, feedbackTurn;
out vec4 pixel;

#include "displayColour.glsl"

// Four equally weighted taps around a circle. Rotate in pixel space before correcting for aspect.
vec3 gatherFour(vec2 axis, vec2 footprint, float lod) {
    vec2 a = axis * footprint;
    vec2 b = vec2(-axis.y, axis.x) * footprint;
    return textureLod(terrainImage, vUV + a, lod).rgb + textureLod(terrainImage, vUV - a, lod).rgb
         + textureLod(terrainImage, vUV + b, lod).rgb + textureLod(terrainImage, vUV - b, lod).rgb;
}

void main() {
    vec4 sample0 = nativeResolution ? texelFetch(terrainImage, ivec2(gl_FragCoord.xy), 0)
                                    : textureLod(terrainImage, vUV, 0.);
    float blur = clamp(softness + .75 * sample0.a, 0., 1.);
    vec3 body = sample0.rgb;
    if (focusSamples != 1 && blur > 0.) {
        float spread = exp2(4. * blur) - 1.;
        float radius = spread * focusScale.z;
        vec2 footprint = spread * focusScale.xy;
        float lod = log2(1. + radius);
        if (focusSamples == 12 && radius >= 1.) {
            // Two rings cover the same blur diameter with a finer mip for small, bright reflections.
            lod = max(0., lod - 1.75);
            body = (gatherFour(vec2(.24, .10), footprint, lod)
                  + gatherFour(vec2(.55, .23), footprint, lod)
                  + gatherFour(vec2(.23, .55), footprint, lod)) / 12.;
        } else {
            body = .25 * gatherFour(vec2(.45, .20), footprint, max(0., lod - 1.25));
        }
    }
    // The PS3 composites its focus pass over the sharp terrain before adding the previous frame.
    body = mix(sample0.rgb, body, min(1., 3. * blur));
    if (retention > 0.) {
        vec2 offset = (vUV - .5) * feedbackScale;
        offset = mat2(feedbackTurn.x, feedbackTurn.y, -feedbackTurn.y, feedbackTurn.x) * offset;
        vec2 uv = .5 + offset;
        vec3 trail = texture(previousFrame, uv).rgb;
        if (presetMinScale < .5) {
            // A magnified horizon texel can cover a strip of empty sky. Keep its trail within
            // the colours seen at this screen pixel while the geometry moves through it.
            vec3 local = texture(previousFrame, vUV).rgb;
            vec3 bounded = clamp(trail, min(body, local), max(body, local));
            trail = mix(bounded, trail, smoothstep(.125, .5, presetMinScale));
        }
        body = mix(body, trail, retention);
    }
    pixel = toDisplay ? displayColour(body, uSdr) : vec4(body, 1.);
}
