#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;

uniform bool separateRows, smoothTerrain;
uniform sampler2D heights;
uniform int newest, joinedRows;
uniform ivec3 refinedRows; // First source row, number of rows with quarter steps, strip offset.
uniform float progress, audioHeightGain;
uniform float rowSlides[128];
uniform vec2 lens, terrainScale, detailScale, rowEffect, fogDepth, focus;
uniform vec3 eye, forward, right, up, lineShape;
out vec3 world, normal;
out vec4 viewAndVisibility;
out float across;
out float blur;

int rowSlot(int z) {
    return (newest + clamp(z,0,127) - 127) & 127;
}

float slideAt(int z) {
    float slide = rowSlides[rowSlot(z)];
    if (z < 127) return slide;
    return mix(rowSlides[rowSlot(126)], slide, smoothstep(0., 1., progress));
}

// Keep the horizontal offset and its derivative together when subdividing a bend.
vec2 rowPath(int z) {
    return vec2(slideAt(z), .5 * (slideAt(z+1) - slideAt(z-1)));
}

// Red/green hold the spring surface and the undamped scan target. The last two
// channels carry the matching valley profile, which stays put during audio fades.
vec2 band(int x, int z) {
    int column = clamp(x,0,127);
    vec4 pair = texelFetch(heights, ivec2(column, rowSlot(z)), 0);
    if (z >= 127) {
        // The new row starts with its neighbour's shape, including the vertices beyond the clip.
        vec4 previous = texelFetch(heights, ivec2(column, (newest - 1) & 127), 0);
        pair = mix(previous, pair, smoothstep(0., 1., progress));
    }
    return pair.rg * audioHeightGain + pair.ba;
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

vec3 lineGain(int z) {
    float distanceToLine = abs(float(z) - progress - lineShape.x);
    float stripe = stripeAt(distanceToLine);
    if (detailScale.y < 3. && distanceToLine < detailScale.y + .75) {
        // A narrow ridge otherwise changes slope abruptly as its peak moves between terrain rows.
        float filtered = .5 * stripe + .25 * (stripeAt(abs(distanceToLine - .75)) + stripeAt(distanceToLine + .75));
        stripe = mix(filtered, stripe, smoothstep(2., 3., detailScale.y));
    }
    float height = terrainScale.x + lineShape.y * (stripe + lineShape.z) * cos(distanceToLine * rowEffect.x);
    // The sweep pulls the mesh towards the target. Reflection uses the gain before that pull.
    return vec3(height * (1. - .2 * stripe), .2 * stripe * terrainScale.x, height);
}

struct Surface {
    vec3 point; // Height and Hermite derivatives in grid coordinates.
    vec2 slopes; // Independent lighting slopes in native sample units.
};

Surface gridPoint(int x, int z, mat3 gains, vec2 path) {
    vec2 centre = band(x,z), acrossStep = band(x+1,z) - band(x-1,z);
    vec2 front = band(x,z+1), back = band(x,z-1);
    vec3 point = vec3(dot(centre, gains[1].xy),
                      .5 * dot(acrossStep, gains[1].xy),
                      .5 * (dot(front, gains[2].xy) - dot(back, gains[0].xy)));
    // The captured normal spans two rows at fixed X. Its longitudinal tangent
    // steps back one row through the moving light, before horizontal scaling.
    float along = front.x - back.x + path.y * acrossStep.x;
    vec2 slopes = vec2(.5 * acrossStep.x * gains[1].z,
                       along * gains[0].z + centre.x * (gains[1].z - gains[0].z));
    // Give the lens room where a ridge rises through it. Keep released tiles on their own flight paths.
    vec2 fromEye = vec2((float(x)-64.-path.x)*terrainScale.y, float(z)-progress) - eye.xz;
    float ceiling = eye.y - 3. + .18*dot(fromEye, fromEye);
    float excess = point.x-ceiling;
    if (excess > -1.) {
        float blend = clamp(.5+.5*excess, 0., 1.);
        point.x -= blend * (excess + 1. - blend);
        vec2 ceilingSlope = .36 * fromEye;
        slopes = mix(slopes, ceilingSlope, blend);
        ceilingSlope.x *= terrainScale.y;
        ceilingSlope.y -= path.y * ceilingSlope.x;
        point.yz = mix(point.yz, ceilingSlope, blend);
    }
    return Surface(point, slopes);
}

// Sample the same limited Hermite curve for half and quarter steps.
Surface surfaceAt(Surface first, Surface second, bool horizontal, float t) {
    vec3 a = first.point, b = second.point;
    float delta = b.x - a.x;
    vec2 tangents = horizontal ? vec2(a.y, b.y) : vec2(a.z, b.z);
    vec2 slopes = clamp(tangents, min(0., 3.*delta), max(0., 3.*delta));
    if (tangents.x * tangents.y < 0.) {
        vec2 speed = abs(tangents);
        float roundness = smoothstep(.45, .8, min(speed.x, speed.y) / max(speed.x, speed.y));
        vec2 correction = tangents - slopes;
        // Even a balanced turn can add at most a quarter of a world unit to the midpoint.
        slopes += roundness * (2. / max(2., abs(correction.x - correction.y))) * correction;
    }
    // The across-row midpoint carries its interpolated Z derivative into the next step.
    vec3 point = mix(a,b,t);
    if (t == .5) point.x += .125*(slopes.x - slopes.y);
    else point.x += t*(1.-t)*((1.-t)*(slopes.x-delta) - t*(slopes.y-delta));
    return Surface(point, mix(first.slopes, second.slopes, t));
}

void main() {
    vec2 grid, path;
    Surface surface;
    if (separateRows) {
        int cellX = gl_InstanceID % 127, cellZ = joinedRows + gl_InstanceID / 127;
        int x = cellX + gl_VertexID / 2;
        int z = cellZ + (gl_VertexID & 1);
        grid = vec2(x,z);
        float release = releaseHeight(cellX, cellZ);
        vec3 back = lineGain(z-1), centre = lineGain(z), front = lineGain(z+1);
        path = rowPath(z);
        surface = gridPoint(x,z,mat3(back,centre,front),path);
        surface.point.x += release * centre.x;
        surface.slopes.y += release * (centre.z - back.z);

        // Keep loose tiles from flashing across the lens. Scale all four corners
        // about a shared centre, leaving attached terrain and distant tiles intact.
        vec2 mid = vec2(cellX, cellZ) + .5;
        float slide = .5 * (slideAt(cellZ) + slideAt(cellZ + 1));
        vec2 offset = vec2((mid.x - 64. - slide) * terrainScale.y, mid.y - progress) - eye.xz;
        float dist2 = dot(offset, offset);
        if (dist2 < 49. && release != 0.) {
            vec3 g0 = z == cellZ ? centre : back, g1 = z == cellZ ? front : centre;
            vec2 b0 = .5 * (band(cellX, cellZ) + band(cellX + 1, cellZ));
            vec2 b1 = .5 * (band(cellX, cellZ + 1) + band(cellX + 1, cellZ + 1));
            float y = .5 * (dot(b0, g0.xy) + dot(b1, g1.xy));
            y = min(y, eye.y - 3. + .18 * dist2) + .5 * release * (g0.x + g1.x);
            float eyeDistance = length(vec3(offset, y - eye.y));
            float shrink = (1. - smoothstep(.8, 7., eyeDistance))
                         * smoothstep(0., 3., abs(release) * terrainScale.x);
            grid = mix(grid, mid, shrink);
            path.x = mix(path.x, slide, shrink);
            surface.point.x = mix(surface.point.x, y, shrink);
        }
    } else {
        int width = smoothTerrain ? 255 : 128;
        int col = gl_VertexID % width, row = gl_VertexID / width + refinedRows.z;
        // Reverse both axes so the same diagonal joins each quad from either camera direction.
        if (forward.z >= 0.) {
            col = width-1-col;
            row = 2*(joinedRows+refinedRows.y)-row;
        }
        // Count in quarter steps. Outside the band each strip covers two of them.
        int quarter = 2*row - clamp(row - 2*refinedRows.x, 0, 4*refinedRows.y);
        int x = smoothTerrain ? col / 2 : col, z = quarter / 4;
        float t = .25 * float(quarter & 3);
        if ((quarter & 1) != 0) {
            // Grow each new sample from the preceding half step. At either boundary
            // it duplicates that vertex exactly, including its light and row slide.
            float distanceZ = abs(float(z) + t - progress - eye.z);
            float blend = (1. - smoothstep(10.,13.,distanceZ))
                        * smoothstep(2.,3.,min(rowEffect.y,127.) + progress - float(z));
            t = .25 * (float(quarter & 2) + blend);
        }
        grid = vec2(float(col) * (smoothTerrain ? .5 : 1.), float(z) + t);
        bool halfColumn = smoothTerrain && (col & 1) == 1;
        // The moving stripe has one gain per row, shared by every corner of the patch.
        mat3 gains = mat3(lineGain(z-1), lineGain(z), lineGain(z+1));
        vec2 cornerPath = rowPath(z);
        path = cornerPath;
        Surface corner = gridPoint(x,z,gains,path);
        surface = corner;
        if (halfColumn) surface = surfaceAt(corner,gridPoint(x+1,z,gains,path),true,.5);
        if (t > 0.) {
            mat3 nextGains = mat3(gains[1], gains[2], lineGain(z+2));
            vec2 nextPath = rowPath(z+1);
            Surface next = gridPoint(x,z+1,nextGains,nextPath);
            if (halfColumn) next = surfaceAt(next,gridPoint(x+1,z+1,nextGains,nextPath),true,.5);
            path = mix(path, nextPath, t);
            surface = surfaceAt(surface,next,false,t);
        }
        // A newly joined tile must start as the same two triangles as its loose copy.
        // Grow the extra vertices out of their corners over one row of travel.
        if (z >= joinedRows-1) {
            float blend = smoothstep(1.,2.,min(rowEffect.y,127.) + progress - float(z));
            grid = mix(vec2(x,z),grid,blend);
            path = mix(cornerPath,path,blend);
            surface.point = mix(corner.point,surface.point,blend);
            surface.slopes = mix(corner.slopes,surface.slopes,blend);
        }
    }
    float dx = max(.05, terrainScale.y);
    across = (grid.x - 63.5) / 127.;
    world = vec3((grid.x-64.-path.x) * dx, surface.point.x, grid.y-progress);
    normal = normalize(vec3(-surface.slopes.x, 1., -surface.slopes.y));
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
