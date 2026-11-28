#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision highp float;
precision highp int;
uniform vec2 uSize;
uniform int uKind, uTick;
uniform float uFraction, uLight, uHaloScale;
uniform vec3 uHistory[128];
out vec3 vColour;
out float vAcross, vRadius, vAlong, vHalo;

float random01(uint n) {
    n ^= n >> 16u;
    n *= 2246822519u;
    n ^= n >> 13u;
    return float(n >> 8u) / 16777216.;
}

float band(vec3 audio, int family) {
    float level = family == 0 ? audio.x : (family == 1 ? audio.y : audio.z);
    return level * (2. - level);
}

vec3 ink(int family) {
    if (family == 0) return vec3(1.12,.45,.055);
    if (family == 1) return vec3(.68,.30,.61);
    return vec3(.12,.60,.49);
}

void edge(vec2 point, vec2 normal, float horizontalRadius, float side, float along, vec3 colour) {
    // Pad in output pixels so even a distant subpixel strip covers its sampling footprint.
    float radius = horizontalRadius * abs(normal.x);
    vHalo = min(18. * uHaloScale, 4. * uHaloScale + 1.5 * radius);
    vAcross = side * (radius + vHalo + 1.);
    vRadius = radius;
    vColour = colour * uLight;
    vAlong = along;
    vec2 offset = vec2(sign(normal.x)*horizontalRadius,0.) + normal*(vHalo+1.);
    gl_Position = vec4((point + side * offset) * 2. / uSize, 0., 1.);
}

void main() {
    int id = gl_InstanceID;
    float side = (gl_VertexID & 1) == 0 ? -1. : 1.;
    float focal = .84 * sqrt(uSize.x * uSize.y);
    gl_Position = vec4(2.,2.,0.,1.);
    if (uKind == 2) {
        // Each section keeps the colour of the audio that passed the emitter at that depth.
        int bank = id / 6, strand = id % 6, row = gl_VertexID / 2;
        int ageTicks = row;
        int birth = uTick - ageTicks;
        float z = 16.5 - (float(ageTicks) + uFraction) * .247;
        float phase = (float(birth & 4095) * float(23 + 4 * bank)) * (6.2831853 / 4096.)
                    + float(strand) * .50 + float(bank) * .80;
        float x = (float(bank) - 3.) * .60 + .35 * sin(phase);
        float y = (bank % 2 == 0 ? -1. : 1.) * (.34 + .014 * float(strand));
        vec2 p = vec2(x,y) * focal / z;
        vec2 tangent = vec2(.35*cos(phase) * float(23 + 4*bank) * (6.2831853/4096.) * z
                             - .247*x, -.247*y);
        vec2 normal = normalize(vec2(-tangent.y, tangent.x));
        float radius = (.0028 + .00065 * float(strand)) * focal / z;
        int family = bank % 3;
        float response = band(uHistory[birth & 127],family);
        float strength = (.012 + .21 * response)
                       * smoothstep(.55,2.5,z) * (1. - smoothstep(11.,16.5,z));
        edge(p,normal,radius,side,.5,ink(family) * strength);
        return;
    }

    bool ray = uKind == 0;
    int emitter = id / 18, slot = id % 18, column = 0, count = 1;
    if (!ray) {
        int lane = id % 27;
        int group = lane < 16 ? 0 : (lane < 21 ? 1 : (lane < 24 ? 2 : 3));
        const int starts[4] = int[4](0,16,21,24);
        const int counts[4] = int[4](16,5,3,3);
        emitter = id / (14 * 27) * 4 + group;
        slot = (id / 27) % 14;
        column = lane - starts[group];
        count = counts[group];
    }
    int family = emitter % 6 < 3 ? 0 : (emitter % 6 < 5 ? 1 : 2);
    int period = ray ? 7 + emitter % 5 : 8 + (emitter * 5) % 11;
    int offset = (emitter * 17 + (ray ? 3 : 5)) % period;
    int birth = uTick - ((uTick + offset) % period) - slot * period;
    float age = (float(uTick - birth) + uFraction) / 24.;
    uint packet = uint(birth / period) * 97u + uint(emitter * 151 + (ray ? 37 : 13));
    float scatter = random01(packet);
    float gate = random01(packet + 5017u);
    if (!ray && gate < .56) return;
    float response = band(uHistory[birth & 127],family);
    float z = 16.5 - age * (3.8 + .32 * float(emitter % 4));
    float len = ray ? .80 + 2.8 * response : .32 + .86 * response;
    float farZ = min(16.5, z + len * .5), nearZ = max(.42, z - len * .5);
    if (farZ <= nearZ) return;

    float spread = ray ? 5.3 : 4.4;
    float x = (scatter * 2. - 1.) * spread;
    float y = (emitter % 2 == 0 ? -1. : 1.) * (.36 + .08 * float(emitter % 3));
    float laneWidth = ray ? .0075 : (count == 16 ? .031 : .075);
    if (!ray) x += (float(column) - .5 * float(count - 1)) * laneWidth * 3.05;
    vec2 axis = normalize(vec2(x,y));
    vec2 normal = vec2(-axis.y, axis.x);
    float along = float(gl_VertexID >> 1);
    float depth = mix(nearZ,farZ,along);
    float radius = laneWidth * (ray ? 1. : .52) * focal / depth;
    float strength = (ray ? .032 + .94 * response * (.22 + .78 * gate * gate)
                          : .030 + .23 * response)
                   * smoothstep(.45,2.2,depth) * (1. - smoothstep(13.5,16.5,depth));
    edge(vec2(x,y) * focal / depth,normal,radius,side,along,ink(family) * strength);
}
