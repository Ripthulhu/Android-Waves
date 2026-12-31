#version 300 es
// FXAA edge search adapted from three.js FXAAShader.js caddbf4cd84b62d7edf6b9fc937ca709afdfe915.
// Copyright 2010-2025 three.js authors. MIT: licenses/THREE-FXAA-MIT.txt.
// Native ES 3.00 and integration: lg-xmb contributors.
// Keep FXAA in mediump. Use highp for texture coordinates and exposure.
precision mediump float;
precision mediump sampler2D;
#include "homeLight.glsl"
uniform sampler2D uScene;
uniform sampler2D uBackdrop;
uniform sampler2D uMusicBackdrop;
uniform highp sampler2D uHomeGlow;
uniform bool uHomeGlowEnabled;
uniform highp vec3 uBackdropCrop;
uniform float uMusicMix;
uniform float uBrightness;
uniform vec2 uIdleBrightness; // background, wave
uniform highp vec2 uTexel;
uniform float uSoftness;
uniform bool uFilter;
uniform bool uFixedWave;
uniform bool uHdr;
uniform vec3 uTuning;
uniform highp vec2 uBand;
uniform highp float uWaveSampleFit;
in highp vec2 vUV;
layout(location=0) out mediump vec4 outColor;
float edgeLight(vec4 sheet) {
  // On RGBA8 the packed Home light resolves faint folds lost in alpha.
  // Keep the continuous signal on float targets and for Purple.
  if(!uFixedWave) return sheet.a;
  return mix(dot(sheet.rg,vec2(1./32.,.5)),sheet.a,uMusicMix);
}
float coverage(vec4 sheet) {
  return min(edgeLight(sheet)*mix(3.4,4.0,uMusicMix),1.0);
}
float signalAt(highp vec2 uv) {
  return coverage(texture(uScene,uv));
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
vec4 sheetSample(highp vec2 uv) {
  // Match fixed-point accumulation before the softness taps mix adjacent
  // folds. The independent Purple and AA signals retain their float range.
  vec4 sheet=texture(uScene,uv);
  sheet.rg=min(sheet.rg,1.);
  return sheet;
}
vec4 ribbonSample(highp vec2 source, out highp vec2 uv) {
  uv=source;
  vec4 center=sheetSample(source);
  if(!uFilter) return center;
  float m=coverage(center);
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
  return sheetSample(uv);
}
void main() {
  highp vec2 backdropUV=vUV+(vUV-.5)*uBackdropCrop.xy+vec2(uBackdropCrop.z,0);
  highp vec2 ribbonUV=vec2(ribbonX(vUV.x),vUV.y);
  vec4 sheet=vec4(0.);
  if(vUV.y>=uBand.x&&vUV.y<=uBand.y) {
    highp vec2 uv;
    sheet=ribbonSample(ribbonUV,uv);
    if(uSoftness>0.0&&edgeLight(sheet)>0.0) {
      highp vec2 stepUV=uTexel*uSoftness;
      vec4 neighbors=sheetSample(uv+vec2(stepUV.x,0))+
        sheetSample(uv-vec2(stepUV.x,0))+sheetSample(uv+vec2(0,stepUV.y))+
        sheetSample(uv-vec2(0,stepUV.y));
      sheet=mix(sheet,neighbors*0.25,clamp(uSoftness/3.0,0.0,0.65));
    }
  }

  // Expose the Home backdrop and its overlapping folds together. Crossfade
  // finished colours so Purple never passes through Home's black cutoff.
  highp vec3 base=vec3(0.), c=vec3(0.);
  if(uMusicMix<1.) {
    highp vec3 background=texture(uBackdrop,backdropUV).rgb;
    base=homeTone(background);
    c=any(greaterThan(sheet.rg,vec2(0.))) ? homeTone(background+homeRibbon(sheet)) : base;
  }
  if(uMusicMix>0.) {
    vec3 purple=texture(uMusicBackdrop,backdropUV).rgb;
    vec3 ribbon=vec3(1.,5./6.,11./12.)*sheet.a-vec3(7./12.,5./6.,.5)*sheet.b;
    base=mix(base,purple,uMusicMix);
    c=mix(c,purple+4.*uRibbon*ribbon,uMusicMix);
  }
  if(uHomeGlowEnabled) c+=texture(uHomeGlow,ribbonUV).rgb;
  // Keep the hue-preserving SDR shoulder. HDR carries the full peak.
  highp float knee=min(.9990234375,max(.75,max(base.r,max(base.g,base.b))));
  highp float peak=max(c.r,max(c.g,c.b));
  if(!uHdr&&peak>knee) {
    highp float room=1.-knee;
    c*=(knee+room*(1.-exp(-(peak-knee)/room)))/peak;
  }
  // Dim the finished wave independently of the unoccluded background.
  c=c*uIdleBrightness.y+base*(uIdleBrightness.x-uIdleBrightness.y);
  outColor=vec4(max(c,vec3(0.))*uBrightness,1.);
}
