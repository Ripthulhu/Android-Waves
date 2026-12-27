#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform highp sampler2D uEvents;
uniform vec2 uSize;
uniform int uKind, uLayer, uFirst, uSpin, uSkip;
uniform ivec3 uGrid;
uniform vec2 uGaps;
uniform vec3 uDepth;
uniform vec4 uCamera; // cos(pitch), sin(pitch), cos(roll), sin(roll)
uniform float uFocal;
uniform vec4 uPose;
uniform vec3 uBirth[5];
uniform vec4 uExit;
uniform float uLight, uCenterX, uFade;
uniform int uWarp;
uniform vec4 uShape;
uniform vec3 uCellBlend;
uniform float uPart;
uniform int uTipSerial;
uniform vec4 uTip; // Next rotation, spread, lane spacing and travel per tick.
uniform vec4 uTipBirth; // Previous rotation, alpha, width and palette.
flat out vec3 vBirth;
flat out vec4 vExitWeights, vAlphas;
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
    float depth = position.z * uPose.w;
    vec2 xy = vec2(position.x*uPose.z, uCamera.x*position.y - uCamera.y*depth);
    // The captured local basis faces left. Translation is in the camera frame, outside the roll.
    mat2 basis = mat2(-uCamera.z,uCamera.w,uCamera.w,uCamera.z);
    return vec3(basis * xy + uPose.xy, uCamera.y*position.y + uCamera.x*depth);
}

void main() {
    gl_Position = vec4(2.,2.,0.,1.);
    int lanes = uGrid.x * uGrid.y * uGrid.z;
    int instance = gl_InstanceID + uSkip;
    int serial = uFirst + instance / lanes;
    int slot = serial & 511;
    int lane = instance % lanes;
    ivec2 loc = ivec2(3 * slot, uLayer);
    bool tip = uKind == 2 && uPart > 0. && serial == uTipSerial;
    vec4 birth = tip ? vec4(0., uTipBirth.y, uTip.x, uTipBirth.x) : texelFetch(uEvents,loc,0);
    vec4 shape = tip ? vec4(uTipBirth.z, uTip.y, uTip.w, uTip.z) : texelFetch(uEvents,loc+ivec2(1,0),0);
    int preset = tip ? int(uTipBirth.w) : int(uint(birth.x) >> 16u);
    uint seed = uKind == 1 ? 1u + uint(birth.z) + (uint(shape.w) << 16u) : 1u + uint(serial) * uint(3*uGrid.x);
    vec4 grid = tip ? vec4(0.) : texelFetch(uEvents,loc+ivec2(2,0),0);
    vTaper = uKind == 2 ? 0. : grid.w;
    float age = tip ? uPart * uTip.w : mod(uDepth.y - grid.x, 16.);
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
        // Pack actual columns first so uSkip also works inside a variable-size batch.
        float columns = max(grid.y, 1.);
        int row = lane / (int(columns) * uGrid.y);
        if (row >= uGrid.z) return;
        int column = (lane / uGrid.y) % int(columns);
        if (random01(seed + 2u + uint(row * (1+int(columns)) + column)) > shape.z) return;
        float span = columns*width*width + (columns-1.)*grid.z + float(uGrid.y-1)*uGaps.x;
        float cell = span / columns;
        float mini = (cell-grid.z) / float(uGrid.y);
        // Some B6 and H6 pulse shoulders are reversed. Use their signed span for the centre.
        width = mini-uGaps.x;
        x = -.5*span + (random01(seed)-.5)*spread + float(column)*cell
          + float(lane % uGrid.y)*mini + .5*(grid.z+width);
        width = abs(width);
        x2 = x;
        z += float(row) * birth.w / float(uGrid.z);
        z2 = z + max(0., birth.w / float(uGrid.z) - uGaps.y);
    } else {
        float offset = 6.2831853 * float(lane) / float(uGrid.x) * shape.w;
        x = .5 * spread * sin(birth.w + offset);
        x2 = .5 * spread * sin(birth.z + offset);
        z2 = z;
        z -= shape.z;
        if (tip) {
            x2 = mix(x, x2, uPart);
            z2 = mix(z, z2, uPart);
        }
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
    vec2 p0 = startEye.xy * uFocal / max(near,startEye.z);
    vec2 p1 = endEye.xy * uFocal / max(near,endEye.z);
    vec2 delta = p1-p0;
    if (dot(delta,delta) < .00001) return;
    vec2 normal = normalize(vec2(-delta.y,delta.x));
    float along = float(gl_VertexID >> 1), side = float((gl_VertexID & 1)*2-1);
    float original = mix(start,end,along);
    float eyeZ = max(near,mix(startEye.z,endEye.z,along));
    vec2 widthVector = .5*width*uPose.z*uFocal/eyeZ * vec2(-uCamera.z,uCamera.w);
    if (uWarp != 0) {
        float px = mix(x,x2,original), pz = mix(z,z2,original);
        vec3 left = camera(px - .5*width,pz), right = camera(px + .5*width,pz);
        if (min(left.z,right.z) > near) widthVector = .5*uFocal*(right.xy/right.z - left.xy/left.z);
    }
    float radius = abs(dot(normal,widthVector));
    vec2 edge;
    if (uKind == 2) {
        float line = min(uSize.x, uSize.y) / 1080.;
        edge = normal * (radius + .5 * line + 1.);
    } else {
        // The taper shoulders lie along local X. Preserve that whole projected axis
        // so vAlong follows depth even when a shoulder projects past the tip.
        // Pad by one pixel across the strip, limiting expansion for edge-on views.
        float pad = 1. / max(max(radius, length(widthVector) / 64.), .00001);
        edge = widthVector * (1. + pad);
    }
    // Keep stroke coverage in pixel space while colour and taper follow the strip in 3D.
    vRadius = radius * eyeZ;
    vAcross = side * dot(normal,edge) * eyeZ;
    // Evaluate the two tips and shoulders before clipping. A long ray can cross the
    // near plane between its shoulders, where interpolation is already under way.
    float shoulder = .5 * vTaper * (z2 - z);
    vec4 localZ = vec4(z, z + shoulder, z2 - shoulder, z2);
    vAlong = original;
    if (vTaper <= 0.) {
        localZ = max(vec4(0.), mix(vec4(z), vec4(z2), vec4(start,start,end,end)));
        vAlong = along;
    }
    vBirth = uBirth[preset] * uLight;
    vExitWeights = clamp(1. - localZ/max(.0001,uExit.w),0.,1.);
    vec4 fade = localZ / max(.0001,uFade);
    vAlphas = mix(birth.y * clamp(1.-fade,0.,1.), vec4(uDepth.z), vExitWeights) * clamp(uFade-fade,0.,1.);
    vec2 clip = 2.*(mix(p0,p1,along) + side * edge)/uSize;
    gl_Position = vec4(clip * eyeZ, 0., eyeZ);
}
