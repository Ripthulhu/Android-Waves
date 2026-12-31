#version 300 es
precision highp float;
precision highp sampler2D;
uniform highp sampler2D uMonthly;
uniform float uCacheLevels;
in vec2 vUV;
layout(location=0) out highp vec4 outColor;
// Four bilinear reads implement the existing cubic B-spline upsample.
vec3 monthlyColour() {
  vec2 size=vec2(64.0,32.0), inv=1.0/size;
  vec2 c=vUV*size-0.5, f=fract(c); c-=f;
  vec2 f2=f*f, f3=f2*f;
  vec2 w0=(1.0-3.0*f+3.0*f2-f3)/6.0, w1=(4.0-6.0*f2+3.0*f3)/6.0;
  vec2 w2=(1.0+3.0*f+3.0*f2-3.0*f3)/6.0, w3=f3/6.0;
  vec2 g0=w0+w1, g1=w2+w3;
  vec2 t0=(c-1.0+w1/g0+0.5)*inv, t1=(c+1.0+w3/g1+0.5)*inv;
  return g0.y*(g0.x*texture(uMonthly,vec2(t0.x,t0.y)).rgb+g1.x*texture(uMonthly,vec2(t1.x,t0.y)).rgb)
        +g1.y*(g0.x*texture(uMonthly,vec2(t0.x,t1.y)).rgb+g1.x*texture(uMonthly,vec2(t1.x,t1.y)).rgb);
}
void main() {
  vec3 rgb=monthlyColour();
  if(uCacheLevels==0.0) {
    outColor=vec4(rgb,1.0);
    return;
  }
  // Only the fixed-point fallback cache needs rounding here.
  float d=fract(dot(gl_FragCoord.xy,vec2(0.7548776662,0.5698402909)))-0.5;
  // Keep the selected UNORM code valid on nearest and truncating stores.
  vec3 code=floor(clamp(rgb,0.0,1.0)*uCacheLevels+d+0.5);
  outColor=vec4(clamp((code+0.25)/uCacheLevels,0.0,1.0),1.0);
}
