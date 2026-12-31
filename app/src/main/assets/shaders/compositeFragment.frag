#version 300 es
// FXAA edge search adapted from three.js FXAAShader.js caddbf4cd84b62d7edf6b9fc937ca709afdfe915.
// Copyright 2010-2025 three.js authors. MIT: licenses/THREE-FXAA-MIT.txt.
// Native ES 3.00 and integration: lg-xmb contributors.
// Keep the FXAA and colour math in mediump. Use highp for texture coordinates.
precision mediump float;
precision mediump sampler2D;
uniform sampler2D uScene;
uniform sampler2D uBackdrop;
uniform sampler2D uMusicBackdrop;
uniform highp sampler2D uHomeGlow;
uniform bool uHomeGlowEnabled;
uniform highp vec3 uBackdropCrop;
uniform float uMusicMix;
uniform sampler2D uAmbient;
uniform bool uAmbientEnabled;
uniform float uBackdropScale;
uniform float uBrightness;
uniform vec2 uIdleBrightness; // background, wave
uniform highp vec2 uTexel;
uniform float uSoftness;
uniform bool uFilter;
uniform bool uHdr;
uniform vec3 uTuning;
uniform highp vec2 uBand;
uniform highp float uWaveSampleFit;
in highp vec2 vUV;
layout(location=0) out mediump vec4 outColor;
float signalAt(highp vec2 uv) {
  return min(texture(uScene,uv).a,1.0);
}
float stepSize(int i) {
  if(i==0) return 1.5;
  if(i==4) return 4.0;
  return 2.0;
}
// Invert waveFrame.glsl's centre, quadratic shoulder and outer edge.
// The rational form stays accurate as the quadratic starts to flatten.
highp float ribbonX(highp float u) {
  highp float fit=uWaveSampleFit;
  if(fit<=0.0) return u;
  highp float x=2.0*u-1.0, y=abs(x), a=1.0-fit;
  highp float t=y-.25*a, src;
  if(t<=0.0) src=y/a;
  else if(y<.75*a+.5*fit) src=.25+2.0*t/(a+sqrt(a*a+8.0*fit*t));
  else src=(y+fit)/(a+2.0*fit);
  return .5+.5*sign(x)*src;
}
vec4 ribbonSample(highp vec2 source, out highp vec2 uv) {
  uv=source;
  vec4 center=texture(uScene,source);
  if(!uFilter) return center;
  float m=min(center.a,1.0);
  float n=signalAt(source+vec2(0.0,uTexel.y));
  float s=signalAt(source-vec2(0.0,uTexel.y));
  float e=signalAt(source+vec2(uTexel.x,0.0));
  float w=signalAt(source-vec2(uTexel.x,0.0));
  float hi=max(m,max(max(n,s),max(e,w)));
  float lo=min(m,min(min(n,s),min(e,w)));
  float contrast=hi-lo;
  if(contrast<max(uTuning.x,uTuning.y*hi)) {
    return center;
  }
  float ne=signalAt(source+uTexel);
  float nw=signalAt(source+vec2(-uTexel.x,uTexel.y));
  float se=signalAt(source+vec2(uTexel.x,-uTexel.y));
  float sw=signalAt(source-uTexel);
  float horizontal=2.0*abs(n+s-2.0*m)+abs(ne+se-2.0*e)+abs(nw+sw-2.0*w);
  float vertical=2.0*abs(e+w-2.0*m)+abs(ne+nw-2.0*n)+abs(se+sw-2.0*s);
  bool isHorizontal=horizontal>=vertical;
  float positive=isHorizontal?n:e, negative=isHorizontal?s:w;
  float gp=abs(positive-m), gn=abs(negative-m);
  highp float pixelStep=isHorizontal?uTexel.y:uTexel.x;
  float opposite=positive, gradient=gp;
  if(gn>gp) {pixelStep=-pixelStep;opposite=negative;gradient=gn;}
  highp vec2 normalStep=isHorizontal?vec2(0.0,pixelStep):vec2(pixelStep,0.0);
  highp vec2 along=isHorizontal?vec2(uTexel.x,0.0):vec2(0.0,uTexel.y);
  highp vec2 edgeUV=source+normalStep*0.5;
  float edgeValue=(m+opposite)*0.5, threshold=gradient*0.25;
  highp vec2 puv=edgeUV+along, nuv=edgeUV-along;
  float pd=signalAt(puv)-edgeValue, nd=signalAt(nuv)-edgeValue;
  bool pEnd=abs(pd)>=threshold, nEnd=abs(nd)>=threshold;
  for(int i=0;i<5;i++) {
    highp float step=stepSize(i);
    if(!pEnd) {puv+=along*step;pd=signalAt(puv)-edgeValue;pEnd=abs(pd)>=threshold;}
    if(!nEnd) {nuv-=along*step;nd=signalAt(nuv)-edgeValue;nEnd=abs(nd)>=threshold;}
    if(pEnd&&nEnd) break;
  }
  if(!pEnd) puv+=along*8.0;
  if(!nEnd) nuv-=along*8.0;
  highp float pDistance=isHorizontal?puv.x-source.x:puv.y-source.y;
  highp float nDistance=isHorizontal?source.x-nuv.x:source.y-nuv.y;
  highp float nearest=min(pDistance,nDistance);
  bool endSign=(pDistance<=nDistance?pd:nd)>=0.0;
  float edgeBlend=0.0;
  if(endSign!=(m-edgeValue>=0.0)) edgeBlend=0.5-nearest/max(pDistance+nDistance,0.000001);
  float sub=abs((2.0*(n+s+e+w)+ne+nw+se+sw)/12.0-m)/max(contrast,0.000001);
  sub=smoothstep(0.0,1.0,clamp(sub,0.0,1.0));
  float blend=max(edgeBlend,sub*sub*uTuning.z);
  uv=source+normalStep*blend;
  return texture(uScene,uv);
}
vec3 displayColour(vec3 rgb) {
  return max(rgb,vec3(0.0))*uBrightness;
}
void main() {
  highp vec2 backdropUV=vUV+(vUV-.5)*uBackdropCrop.xy+vec2(uBackdropCrop.z,0);
  vec3 background;
  if(uMusicMix==1.0) background=texture(uMusicBackdrop,backdropUV).rgb;
  else {
    background=texture(uBackdrop,backdropUV).rgb;
    if(uMusicMix>0.0) background=mix(background,texture(uMusicBackdrop,backdropUV).rgb,uMusicMix);
  }
  bool extended=uBackdropScale>1.0;
  vec2 ambient=vec2(1.0,0.0);
  // Only over-range RGB controls need the undecorated cache representation.
  // Ordinary palettes keep the one-read, already-decorated background path.
  if(extended) {
    background*=uBackdropScale;
    ambient=texture(uAmbient,backdropUV).rg;
  }
  vec3 displayBackground=extended?clamp(background,0.0,1.0)*ambient.x+vec3(ambient.y):background;
  highp vec2 ribbonUV=vec2(ribbonX(vUV.x),vUV.y);
  vec3 scene=uHomeGlowEnabled?texture(uHomeGlow,ribbonUV).rgb:vec3(0.0);
  bool inBand=vUV.y>=uBand.x&&vUV.y<=uBand.y;
  if(inBand) {
    highp vec2 uv;
    vec4 center=ribbonSample(ribbonUV,uv);
    vec3 ribbon=center.rgb;
    if(uSoftness>0.0&&center.a>0.0) {
      highp vec2 stepUV=uTexel*uSoftness;
      vec3 neighbors=texture(uScene,uv+vec2(stepUV.x,0)).rgb+
        texture(uScene,uv-vec2(stepUV.x,0)).rgb+texture(uScene,uv+vec2(0,stepUV.y)).rgb+
        texture(uScene,uv-vec2(0,stepUV.y)).rgb;
      ribbon=mix(ribbon,neighbors*0.25,clamp(uSoftness/3.0,0.0,0.65));
    }
    scene+=ribbon;
  }
  if((!extended||!inBand)&&all(equal(scene,vec3(0.0)))) {
    outColor=vec4(displayColour(displayBackground*uIdleBrightness.x),1.0);
    return;
  }
  // Only wave-covered fragments need the cached transmission/halo. Recovering
  // the undecorated base preserves the old tone-mapping order; darkening the
  // background alone would make the wave and particles noticeably brighter.
  if(!extended&&uAmbientEnabled) ambient=texture(uAmbient,backdropUV).rg;
  vec3 base=extended?background:(background-vec3(ambient.y))/ambient.x;
  vec3 c=base+scene;
  // 0.9999 rounds to 1 in fp16; this representable knee keeps room nonzero.
  float knee=min(0.9990234375,max(0.75,max(base.r,max(base.g,base.b))));
  float peak=max(c.r,max(c.g,c.b));
  if(!uHdr&&peak>knee) {
    float room=1.0-knee;
    c*=(knee+room*(1.0-exp(-(peak-knee)/room)))/max(peak,0.000001);
  }
  c=c*ambient.x+vec3(ambient.y);
  // Separate the completed wave contribution from the decorated backdrop.
  // Filtering and tone mapping stay unchanged; equal gains dim the original
  // image exactly, and a zero wave gain leaves only the unoccluded backdrop.
  c=c*uIdleBrightness.y+displayBackground*(uIdleBrightness.x-uIdleBrightness.y);
  outColor=vec4(displayColour(c),1.0);
}
