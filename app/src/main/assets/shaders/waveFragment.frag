#version 300 es
// The Android compositor accepts linear coverage. The native shader writes
// encoded light to an intermediate render target.
precision mediump float;
uniform highp sampler2D uWaveMaterial;
uniform highp vec3 uWave, uWaveTintDelta;
uniform float uMusicTint;
uniform float uBrightness;
in highp vec4 vLightParams;
in mediump float vEdge;
in highp float vSourceClipX;
layout(location=0) out highp vec4 outColor;
void main() {
  highp float sourceX=vSourceClipX*gl_FragCoord.w;
  if (abs(sourceX)>1.0) discard;
  // Both gradients follow the original 16:9 frame through pan, crop and edge fitting.
  highp float x=.5+.5*sourceX;
  // The stock preset samples freslut1 across X and the stripe edge across Y.
  // Its green Fresnel channel is 1, so one bilinear lookup gives both terms.
  vec2 lut=texture(uWaveMaterial,vLightParams.zw).rg;
  // The original vertex program passes attribute 8.y through TEX1.w;
  // its fragment program multiplies light by that taper before encoding it.
  highp float light=clamp(dot(lut,vLightParams.xy)*vEdge,0.0,0.5);
  // Match the linear range of the ribbon lighting before the backdrop composite.
  highp float coverage=3.4*light;
  highp vec3 radiance=(uWave+uWaveTintDelta*x)*coverage;
  if (uMusicTint>0.0) {
    // Keep the light linear up to its measured encoding limit. The gain maps
    // the ribbon into Android's linear scene, where bright folds feed bloom.
    highp float musicLight=4.0*light;
    vec3 tint=mix(vec3(1.0,5.0/6.0,11.0/12.0),vec3(5.0/12.0,0.0,5.0/12.0),x);
    radiance=mix(radiance,tint*musicLight,uMusicTint);
    coverage=mix(coverage,musicLight,uMusicTint);
  }
  outColor=vec4(radiance*uBrightness,coverage);
}
