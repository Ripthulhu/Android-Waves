#version 300 es
precision highp float;
precision highp int;
#include "waveFrame.glsl"
uniform highp sampler2D uControls;
uniform vec4 uBasis[8];
uniform vec4 uDerivative[8];
uniform int uGrid;
uniform vec2 uSceneScale;
// Android wallpaper camera: move only the projection, preserving optical normals.
uniform float uPan;
uniform float uLift;
uniform vec3 uMaterial; // Fresnel, brightness and mipmap bias
out highp vec4 vLightParams;
out mediump float vEdge;
out highp float vSourceClipX;
void main() {
  ivec2 sampleIndex=ivec2(gl_VertexID%uGrid,gl_VertexID/uGrid);
  // A 64-point subset needs one three-cell interval. Keep it in the edge
  // fade (0, 3, 5, ..., 127) so spacing stays even through the centre.
  if(uGrid==64) sampleIndex=2*sampleIndex+min(sampleIndex,ivec2(1));
  ivec2 patchIndex=sampleIndex/8;
  ivec2 localIndex=sampleIndex%8;
  vec4 bx=uBasis[localIndex.x],by=uBasis[localIndex.y];
  vec4 dx=uDerivative[localIndex.x],dy=uDerivative[localIndex.y];
  vec4 p=vec4(0),du=vec4(0),dv=vec4(0);
  for(int y=0;y<4;y++) {
    vec4 row=vec4(0),tangent=vec4(0);
    for(int x=0;x<4;x++) {
      vec4 c=texelFetch(uControls,patchIndex+ivec2(x,y),0);
      row+=c*bx[x];tangent+=c*dx[x];
    }
    p+=row*by[y];du+=tangent*by[y];dv+=row*dy[y];
  }
  // lines1.vpo 0x0030..0x0110: compute TEX1.xyz before interpolation.
  vec3 normal=cross(dv.xyz,du.xyz);
  float inverseDistance=inversesqrt(max(dot(p.xyz,p.xyz),1e-20));
  vec3 eye=p.xyz*inverseDistance;
  float facing=abs(dot(eye,normal));
  float cosine=facing*inversesqrt(max(dot(normal,normal),1e-20));
  float density=facing*inverseDistance*uMaterial.z;
  vLightParams=vec4(uMaterial.xy,cosine,1.0)*density;
  gl_Position=fitWaveFrame(vec4(p.xy*uSceneScale,p.zw));
  vSourceClipX=p.x;
  gl_Position.x+=uPan*p.w;
  gl_Position.y+=uLift*p.w;
  // Recovered attribute 8.y: linear 10% ramps at all four sheet edges.
  // Calculate before rasterization, as in the original coordinate stream.
  vec2 uv=vec2(sampleIndex)/127.0;
  vec2 taper=min(vec2(1.0),10.0*min(uv,1.0-uv));
  vEdge=taper.x*taper.y;
}
