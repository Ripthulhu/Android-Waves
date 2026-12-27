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
highp float waveLight(highp vec4 params) {
  // The packed curves share a single level. Apply the interpolated edge
  // taper before the original per-sheet limit at each sample.
  highp vec2 lut=textureLod(uWaveMaterial,params.zw,0.0).rg;
  return clamp(dot(lut,params.xy)*vEdge,0.0,0.5);
}
void main() {
  // Narrow highlights run across the sheet. Two Gauss samples along Y
  // resolve them without widening the ribbon. Take derivatives before
  // discard and fade to the centre where a step on a steep fold would
  // extrapolate across the Fresnel peak and create a spurious glint.
  highp vec4 stepY=dFdy(vLightParams);
  highp float span=abs(stepY.z)*512.0;
  highp vec4 offset=stepY*(0.288675135*(1.0-smoothstep(14.0,28.0,span)));
  highp float sourceX=vSourceClipX*gl_FragCoord.w;
  if (abs(sourceX)>1.0) discard;
  // Both gradients follow the original 16:9 frame through pan, crop and edge fitting.
  highp float x=.5+.5*sourceX;
  highp float light=0.5*(waveLight(vLightParams-offset)+waveLight(vLightParams+offset));
  // The original 4096-step lookup packs light into 8-bit channels decoded
  // with weights 1/2 and 1/32. Approximate the mean truncation loss at the
  // first high-channel step (1/128), keeping black and peak unchanged.
  const highp float loss=1.0/255.0+1.0/4096.0+1.0/8160.0;
  light+=(light-0.5)*loss*smoothstep(3.0/512.0,5.0/512.0,light);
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
