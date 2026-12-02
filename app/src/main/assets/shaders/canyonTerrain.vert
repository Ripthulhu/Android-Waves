#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;

uniform bool separateRows, smoothTerrain;
uniform sampler2D heights;
uniform int newest, joinedRows;
uniform float progress, slide, audioHeightGain;
uniform vec2 lens, terrainScale, detailScale, rowEffect, fogDepth, focus;
uniform vec3 eye, forward, right, up, lineShape;
uniform vec4 valley;
out vec3 world, normal;
out vec4 viewAndVisibility;
out float blur;

float sampleBand(int x, int z) {
    int column = clamp(x,0,127);
    float height = texelFetch(heights, ivec2(column, (newest + clamp(z,0,127) - 127) & 127), 0).r;
    if (z < 127) return height;
    // The new row starts with its neighbour's shape, including the vertices beyond the clip.
    float previous = texelFetch(heights, ivec2(column, (newest - 1) & 127), 0).r;
    return mix(previous, height, smoothstep(0., 1., progress));
}
float band(int x, int z) {
    float edge = abs(float(clamp(x, 0, 127)) / 64. - 1. - valley.y);
    float slope = smoothstep(0., 1., (edge - valley.z) * valley.w);
    return sampleBand(x,z) * audioHeightGain + valley.x * slope;
}

// Both the roughness and the release time belong to the cell, including its four corners.
float releaseHeight(int column, int row) {
    float edge = float(column) / 64. - 1.;
    float ahead = max(0., (float(row + 1) - progress - 50. * edge * edge - rowEffect.y) * .01);
    uint seed = (uint(newest) + uint(row)) * 128u + uint(column) + 1u;
    seed ^= seed << 13;
    uint noise = seed * (seed * seed * 15731u + 789221u) + 1376312589u;
    float random = 1. - float(noise & 2147483647u) / 1073741824.;
    return random * 500. * ahead * ahead;
}

// The scan line deforms the terrain as well as changing its colour.
float stripeAt(float distanceToLine) {
    return 1. - smoothstep(0., max(.001, detailScale.y), distanceToLine);
}

vec2 lineGain(int z) {
    float distanceToLine = abs(float(z) - progress - lineShape.x);
    float stripe = stripeAt(distanceToLine);
    if (detailScale.y < 3. && distanceToLine < detailScale.y + .75) {
        // A narrow ridge otherwise changes slope abruptly as its peak moves between terrain rows.
        float filtered = .5 * stripe + .25 * (stripeAt(abs(distanceToLine - .75)) + stripeAt(distanceToLine + .75));
        stripe = mix(filtered, stripe, smoothstep(2., 3., detailScale.y));
    }
    float height = terrainScale.x + lineShape.y * (stripe + lineShape.z) * cos(distanceToLine * rowEffect.x);
    float releaseGain = height * (1. - .2 * stripe);
    return vec2(releaseGain + .2 * stripe * terrainScale.x, releaseGain);
}

// Height and its two slopes in grid coordinates, using the original mesh's normal.
vec3 gridPoint(int x, int z, vec3 gains) {
    vec3 point = vec3(band(x,z) * gains.y,
                .5 * (band(x+1,z) - band(x-1,z)) * gains.y,
                .5 * (band(x,z+1) * gains.z - band(x,z-1) * gains.x));
    // Give the lens room where a ridge rises through it. Keep released tiles on their own flight paths.
    vec2 fromEye = vec2((float(x)-64.-slide)*terrainScale.y, float(z)-progress) - eye.xz;
    float ceiling = eye.y - 3. + .18*dot(fromEye, fromEye);
    float excess = point.x-ceiling;
    if (excess > -1.) {
        float blend = clamp(.5+.5*excess, 0., 1.);
        point.x -= blend * (excess + 1. - blend);
        point.yz = mix(point.yz, .36*fromEye*vec2(terrainScale.y,1.), blend);
    }
    return point;
}

// Halfway along a cubic Hermite segment. Limit steep turns without flattening a rounded crest.
vec3 midpoint(vec3 a, vec3 b, bool across) {
    float delta = b.x - a.x;
    vec2 tangents = across ? vec2(a.y, b.y) : vec2(a.z, b.z);
    vec2 slopes = clamp(tangents, min(0., 3.*delta), max(0., 3.*delta));
    if (tangents.x * tangents.y < 0.) {
        vec2 speed = abs(tangents);
        float roundness = smoothstep(.45, .8, min(speed.x, speed.y) / max(speed.x, speed.y));
        vec2 correction = tangents - slopes;
        // Even a balanced turn can add at most a quarter of a world unit to the midpoint.
        slopes += roundness * (2. / max(2., abs(correction.x - correction.y))) * correction;
    }
    float h = .5*(a.x + b.x) + .125*(slopes.x - slopes.y);
    float slope = 1.5*delta - .25*(slopes.x + slopes.y);
    return across ? vec3(h, slope, .5*(a.z + b.z)) : vec3(h, .5*(a.y + b.y), slope);
}

vec3 joinedRow(int x, int z, bool halfColumn, vec3 gains) {
    vec3 a = gridPoint(x, z, gains);
    if (!halfColumn) return a;
    vec3 b = gridPoint(x+1, z, gains);
    // The neighbouring loose tiles have straight edges.
    if (z == joinedRows) return .5*(a + b);
    return midpoint(a, b, true);
}

void main() {
    vec2 grid;
    vec3 point;
    if (separateRows) {
        int cellX = gl_InstanceID % 127, cellZ = joinedRows + gl_InstanceID / 127;
        int x = cellX + gl_VertexID / 2;
        int z = cellZ + (gl_VertexID & 1);
        grid = vec2(x,z);
        float release = joinedRows < 127 ? releaseHeight(cellX, cellZ) : 0.;
        vec2 back = lineGain(z-1), centre = lineGain(z), front = lineGain(z+1);
        point = gridPoint(x,z,vec3(back.x,centre.x,front.x));
        point.x += release * centre.y;
        point.z += .5 * release * (front.y - back.y);
    } else {
        int width = smoothTerrain ? 255 : 128;
        int col = gl_VertexID % width, row = gl_VertexID / width;
        // Reverse both axes so the same diagonal joins each quad from either camera direction.
        if (forward.z >= 0.) {
            col = width-1-col;
            row = 2*joinedRows-row;
        }
        grid = vec2(float(col) * (smoothTerrain ? .5 : 1.), .5 * float(row));
        int x = smoothTerrain ? col / 2 : col, z = row / 2;
        bool halfColumn = smoothTerrain && (col & 1) == 1;
        // The moving stripe has one gain per row, shared by every corner of the patch.
        vec3 gains = vec3(lineGain(z-1).x, lineGain(z).x, lineGain(z+1).x);
        point = joinedRow(x,z,halfColumn,gains);
        if ((row & 1) == 1) {
            vec3 nextGains = vec3(gains.yz, lineGain(z+2).x);
            point = midpoint(point, joinedRow(x,z+1,halfColumn,nextGains), false);
        }
    }
    float dx = max(.05, terrainScale.y);
    world = vec3((grid.x-64.-slide) * dx, point.x, grid.y-progress);
    normal = normalize(vec3(-point.y/dx, 1., -point.z));
    vec3 delta = world-eye;
    float distanceToEye = length(delta);
    viewAndVisibility.xyz = -delta / max(.001, distanceToEye);
    viewAndVisibility.w = 1. - clamp((distanceToEye - fogDepth.x) / max(.01, fogDepth.y - fogDepth.x), 0., 1.);
    blur = clamp(abs(distanceToEye - focus.x) / max(1., abs(focus.y)), 0., 1.);
    float depth = dot(delta,forward);
    const float nearPlane = .1, farPlane = 10000.;
    const float depthScale = (farPlane + nearPlane) / (farPlane - nearPlane);
    const float depthOffset = -2. * nearPlane * farPlane / (farPlane - nearPlane);
    gl_Position = vec4(dot(delta,right)*lens.y/lens.x, dot(delta,up)*lens.y, depth*depthScale+depthOffset, depth);
}
