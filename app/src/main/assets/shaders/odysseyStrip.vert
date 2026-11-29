#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uEvents;
uniform vec2 uSize;
uniform int uKind, uLayer, uFirst, uSpin;
uniform ivec3 uGrid;
uniform vec2 uGaps;
uniform vec3 uCamera, uDepth;
uniform vec4 uPose;
uniform vec3 uBirth[5];
uniform vec4 uExit;
uniform float uLight, uCenterX, uFade;
uniform int uWarp;
uniform vec4 uShape;
uniform vec3 uCellBlend;
out vec4 vColour;
out float vAcross, vRadius, vAlong;
flat out float vTaper;

float random01(uint counter) {
    uint n = counter ^ (counter << 13u);
    return 1. - float((n * (n * n * 15731u + 789221u) + 1376312589u) & 0x7fffffffu) / 2147483648.;
}

vec3 camera(float x, float z) {
    vec3 position = vec3(x, 0., z);
    float wave = dot(position.xz, uShape.zw);
    if (uWarp == 1) {
        position.y = uShape.y * sin(uShape.x + wave);
    } else if (uWarp == 2) {
        position += uCellBlend * (sign(wave) * mod(abs(wave), uShape.y));
    }
    float p = uCamera.x, r = uCamera.y;
    float depth = position.z * uPose.w;
    vec2 xy = vec2(position.x*uPose.z, cos(p)*position.y - sin(p)*depth) + uPose.xy;
    return vec3(mat2(cos(r),sin(r),-sin(r),cos(r)) * xy, sin(p)*position.y + cos(p)*depth);
}

void main() {
    gl_Position = vec4(2.,2.,0.,1.);
    int lanes = uGrid.x * uGrid.y * uGrid.z;
    int serial = uFirst + gl_InstanceID / lanes;
    int slot = serial & 511;
    int lane = gl_InstanceID % lanes;
    ivec2 loc = ivec2(3 * slot, uLayer);
    vec4 birth = texelFetch(uEvents,loc,0);
    vec4 shape = texelFetch(uEvents,loc+ivec2(1,0),0);
    uint tag = uint(birth.x);
    int preset = int(tag >> 16u);
    uint seed = uKind == 1 ? 1u + uint(birth.z) + (uint(shape.w) << 16u) : 1u + uint(serial) * uint(3*uGrid.x);
    vec4 grid = texelFetch(uEvents,loc+ivec2(2,0),0);
    vTaper = uKind == 2 ? 0. : grid.w;
    float age = mod(uDepth.y - grid.x, 16.);
    float z = uDepth.x - age;
    float width = shape.x, spread = shape.y;
    float x, x2, z2;
    if (uKind == 0) {
        float direction = uSpin != 0 ? sin(birth.z + 6.2831853*float(lane)/float(uGrid.x)) : 2.*random01(seed + 3u*uint(lane))-1.;
        x = uCenterX + .5 * spread * direction;
        x2 = x;
        z -= .5 * birth.w;
        z2 = z + birth.w;
    } else if (uKind == 1) {
        int row = lane / (uGrid.x * uGrid.y);
        int column = (lane / uGrid.y) % uGrid.x;
        float columns = max(grid.y, 1.);
        if (float(column) >= columns) return;
        if (random01(seed + 2u + uint(row * (1+int(columns)) + column)) > shape.z) return;
        float span = columns*width*width + (columns-1.)*grid.z + float(uGrid.y-1)*uGaps.x;
        float cell = span / columns;
        float mini = (cell-grid.z) / float(uGrid.y);
        width = max(0., mini-uGaps.x);
        x = -.5*span + (random01(seed)-.5)*spread + float(column)*cell
          + float(lane % uGrid.y)*mini + .5*(grid.z+width);
        x2 = x;
        z += float(row) * birth.w / float(uGrid.z);
        z2 = z + max(0., birth.w / float(uGrid.z) - uGaps.y);
    } else {
        ivec2 next = ivec2(3*((slot + 1)&511),uLayer);
        vec4 nextBirth = texelFetch(uEvents,next,0);
        vec4 nextShape = texelFetch(uEvents,next+ivec2(1,0),0);
        float lanePhase = 6.2831853*float(lane)/float(uGrid.x);
        x = .5*spread*sin(birth.z+lanePhase*shape.w);
        x2 = .5*nextShape.y*sin(nextBirth.z+lanePhase*nextShape.w);
        z2 = uDepth.x - mod(uDepth.y - texelFetch(uEvents,next+ivec2(2,0),0).x, 16.);
    }
    if (width <= 0. && uKind != 2) return;
    vec3 a = camera(x,z), b = camera(x2,z2);
    // Clip the centreline before projecting either endpoint; near-plane crossings stay finite.
    const float near = .001;
    if (max(a.z,b.z) <= near) return;
    float start = a.z < near ? (near-a.z)/(b.z-a.z) : 0.;
    float end = b.z < near ? (near-a.z)/(b.z-a.z) : 1.;
    vec3 startEye = mix(a,b,start);
    vec3 endEye = mix(a,b,end);
    float focal = .5 * min(uSize.x,uSize.y) / tan(.5*uCamera.z);
    vec2 p0 = startEye.xy * focal / max(near,startEye.z);
    vec2 p1 = endEye.xy * focal / max(near,endEye.z);
    vec2 delta = p1-p0;
    if (dot(delta,delta) < .00001) return;
    vec2 normal = normalize(vec2(-delta.y,delta.x));
    float along = float(gl_VertexID >> 1), side = float((gl_VertexID & 1)*2-1);
    float original = mix(start,end,along);
    float eyeZ = max(near,mix(startEye.z,endEye.z,along));
    vec2 widthVector = .5*width*uPose.z*focal/eyeZ * vec2(cos(uCamera.y),sin(uCamera.y));
    if (uWarp != 0) {
        float px = mix(x,x2,original), pz = mix(z,z2,original);
        vec3 left = camera(px - .5*width,pz), right = camera(px + .5*width,pz);
        if (min(left.z,right.z) > near) widthVector = .5*focal*(right.xy/right.z - left.xy/left.z);
    }
    float radius = abs(dot(normal,widthVector));
    float line = uKind == 2 ? min(uSize.x, uSize.y) / 1080. : 0.;
    float across = side * (radius + .5 * line + 1.);
    // Keep stroke coverage in pixel space while colour and taper follow the strip in 3D.
    vRadius = radius * eyeZ;
    vAcross = across * eyeZ;
    vAlong = original;
    float localZ = max(0.,mix(z,z2,original));
    float exitWeight = clamp(1. - localZ/max(.0001,uExit.w),0.,1.);
    float fade = localZ / max(.0001,uFade);
    float energy = mix(birth.y * clamp(1.-fade,0.,1.), uDepth.z, exitWeight) * clamp(uFade-fade,0.,1.);
    vColour = vec4(mix(uBirth[preset],uExit.rgb,exitWeight) * uLight, clamp(energy,0.,1.));
    vec2 clip = 2.*(mix(p0,p1,along) + normal * across)/uSize;
    gl_Position = vec4(clip * eyeZ, 0., eyeZ);
}
