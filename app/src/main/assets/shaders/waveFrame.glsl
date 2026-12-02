uniform float uWaveEdgeFit;

// Keep the centre at stock scale and spread the outer quarters to the display edges.
vec4 fitWaveFrame(vec4 p) {
  if (uWaveEdgeFit > 0.0 && p.w > 0.0) {
    float x = p.x / p.w;
    float shoulder = clamp(abs(x) - 0.25, 0.0, 0.5);
    float edge = 2.0 * (shoulder * shoulder + max(abs(x) - 0.75, 0.0));
    p.x = mix(p.x, sign(x) * edge * p.w, uWaveEdgeFit);
  }
  return p;
}
