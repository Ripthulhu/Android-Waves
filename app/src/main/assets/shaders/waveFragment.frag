#version 300 es
precision mediump float;
uniform highp sampler2D uWaveMaterial;
in highp vec4 vLightParams;
in mediump float vEdge;
in highp float vSourceClipX;
layout(location=0) out highp vec4 outColor;
highp float waveLight(highp vec4 params) {
  highp vec2 lut=textureLod(uWaveMaterial,params.zw,0.0).rg;
  return clamp(dot(lut,params.xy)*vEdge,0.0,1.0);
}
highp vec2 encodeLight(highp float light) {
  // Evaluate the 4096-entry two-channel lookup at each subpixel before
  // averaging. Keep the low bits separate across overlapping folds.
  highp float v=min(floor(4096.0*light),4095.0)*(128.0/4095.0);
  highp vec2 code=vec2(fract(v)*.25,min(floor(v)/64.0,1.0));
  return floor(255.0*code)/255.0;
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
  highp float a=waveLight(vLightParams-offset), b=waveLight(vLightParams+offset);
  highp vec2 encoded=.5*(encodeLight(a)+encodeLight(b));
  // Preserve continuous coverage for FXAA and Purple's linear highlights.
  // Weight the original horizontal coordinate so filtering respects the tint.
  highp float light=.5*(min(a,.5)+min(b,.5));
  const highp float loss=1.0/255.0+1.0/4096.0+1.0/8160.0;
  light+=(light-0.5)*loss*smoothstep(3.0/512.0,5.0/512.0,light);
  outColor=vec4(encoded,light*x,light);
}
