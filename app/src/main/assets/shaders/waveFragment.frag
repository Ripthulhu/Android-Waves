#version 300 es
// The Android compositor accepts linear coverage. The native shader writes
// encoded light to an intermediate render target.
precision mediump float;
uniform highp sampler2D uWaveMaterial;
uniform vec3 uWave;
uniform float uMusicTint;
uniform float uBrightness;
in highp vec4 vLightParams;
in mediump float vEdge;
in highp float vSourceClipX;
layout(location=0) out highp vec4 outColor;
void main() {
  // The stock preset samples freslut1 across X and the stripe edge across Y.
  // Its green Fresnel channel is 1, so one bilinear lookup gives both terms.
  vec2 lut=texture(uWaveMaterial,vLightParams.zw).rg;
  // The original vertex program passes attribute 8.y through TEX1.w;
  // its fragment program multiplies light by that taper before encoding it.
  highp float light=dot(lut,vLightParams.xy)*vEdge;
  // User-selected Wave Lab ceiling; port tuning, not a recovered Sony constant.
  // Keep the existing ceiling on each sheet before additive accumulation.
  // At a faint edge exp() is close enough to 1 that mediump loses the difference.
  highp float coverage=min(1.0-exp(-light*5.0),0.30);
  vec3 tint=uWave;
  if (uMusicTint>0.0) {
    // Reference-screen position follows the wave when the launcher pans.
    float x=clamp(.5+.5*vSourceClipX*gl_FragCoord.w,0.0,1.0);
    tint=mix(tint,vec3(1.0,.74-.63*x,.85+.16*x),uMusicTint);
  }
  outColor=vec4(tint*coverage*uBrightness,coverage);
}
