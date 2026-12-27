uniform float uWaveEdgeFit;

// Keep the centre at stock scale and spread the outer quarters to the display edges.
float waveEdge(float x) {
  float shoulder = clamp(abs(x) - 0.25, 0.0, 0.5);
  return sign(x) * 2.0 * (shoulder * shoulder + max(abs(x) - 0.75, 0.0));
}

vec4 fitWaveFrame(vec4 p) {
  if (uWaveEdgeFit > 0.0 && p.w > 0.0)
    p.x = mix(p.x, waveEdge(p.x / p.w) * p.w, uWaveEdgeFit);
  return p;
}

// All four corners and the glare share one offset. Only the centre follows the
// nonlinear wave mapping, leaving local shape and perspective at native scale.
vec4 fitSparkleFrame(vec4 p, vec3 centre, vec4 rowX, vec4 rowW) {
  if (uWaveEdgeFit > 0.0) {
    vec4 origin = vec4(centre, 1.0);
    float w = dot(rowW, origin);
    if (w > 0.00001)
      p.x = mix(p.x, waveEdge(dot(rowX, origin) / w) * p.w, uWaveEdgeFit);
  }
  return p;
}
