#version 300 es
precision highp float;
precision highp int;
in vec3 vEye, vRay;
layout(location=0) out vec4 outColor;
uniform sampler2D uSurface, uClouds, uCities;
uniform float uCloudShift;
uniform vec2 uGain;

const float PI = 3.14159265;
const vec3 sun = vec3(.9914, .1305, .009);

// NASA's equirectangular images run north to south in bitmap row order.
vec2 atlas(vec3 n) {
    return vec2(atan(n.x, n.z) / (2.0*PI) + .5, .5 - asin(clamp(n.y,-1.0,1.0)) / PI);
}

uint starHash(uvec2 p) {
    uint x = 1664525u*p.x + 1013904223u*p.y;
    x ^= x >> 16; x *= 2246822519u; return x ^ (x >> 13);
}

vec3 sky(vec3 ray) {
    vec2 st = atlas(ray)*vec2(1800.0,900.0);
    uint h = starHash(uvec2(floor(st)));
    vec2 centre = .15 + .7*vec2(h & 255u, (h >> 8) & 255u)/255.0;
    float d = distance(fract(st),centre);
    float spot = (h & 7u) == 0u ? (1.0-smoothstep(.02,.28,d)) * max(0.0,float(h >> 24)/255.0-.84) : 0.0;
    vec3 color = mix(vec3(.47,.66,1.0),vec3(1.0,.66,.4),float(h >> 16 & 255u)/255.0);
    return spot*color*uGain.x;
}

void main() {
    vec3 ray = normalize(vRay);
    float distanceToCentre = -dot(ray,vEye);
    vec3 closest = vEye + distanceToCentre*ray;
    float impact = length(closest);
    // A thin illuminated atmosphere remains visible against space on the night pass.
    float dayRim = smoothstep(-.14,.38,dot(closest / max(impact,.0001),sun));
    vec3 rimColor = mix(vec3(.8,.24,.045),vec3(.33,.81,1.0),dayRim);
    float rim = exp(-abs(impact-1.0)/.008) * smoothstep(-.23,.08,dot(closest,sun));
    if (impact >= 1.0 || distanceToCentre <= 0.0) {
        outColor = vec4(sky(ray) + rim * rimColor * uGain.y, 1.0);
        return;
    }
    vec3 n = normalize(closest - sqrt(max(0.0,1.0-impact*impact))*ray);
    // The establishing shot looks across the Indian Ocean towards Indonesia.
    vec2 mapOrigin = vec2(.125, 0.0);
    vec2 uv = atlas(n) + mapOrigin;
    // Longitude wraps once around the globe. Use the short distance across its seam for mip selection.
    vec2 dx = dFdx(uv), dy = dFdy(uv);
    dx.x -= round(dx.x);
    dy.x -= round(dy.x);
    vec3 surface = textureGrad(uSurface,uv,dx,dy).rgb;
    vec2 weather = uv + vec2(uCloudShift,0.0);
    float cloud = textureGrad(uClouds,weather,dx,dy).r;
    // The cloud shell casts a short shadow in the opposite direction to sunlight.
    float shadow = textureGrad(uClouds,atlas(normalize(n + .006*sun)) + mapOrigin + vec2(uCloudShift,0.0),dx,dy).r;
    float light = dot(n,sun);
    float daylight = pow(max(0.0,light),.53);
    float ocean = smoothstep(.014,.065,surface.b - max(surface.r,surface.g));
    float glint = pow(max(dot(reflect(-sun,n), -ray),0.0), 10.0);
    vec3 ground = (surface + vec3(.025,.12,.17)*ocean) * (1.0 - .38*shadow);
    vec3 color = mix(ground,vec3(.89,.91,.99),cloud) * (daylight*1.26 + .009);
    color += vec3(1.40,.98,.98) * glint * ocean * (1.0-cloud) * daylight;
    float cities = textureGrad(uCities,uv,dx,dy).r * (1.0-smoothstep(-.32,.02,light));
    color += vec3(.96,.65,.34)*cities*.18*(1.0-cloud);
    float horizon = pow(1.0-max(0.0,dot(n,-ray)),3.0);
    color += vec3(.12,.41,.62)*horizon*smoothstep(-.16,.31,light);
    outColor = vec4((color + rim*rimColor)*uGain.y,1.0);
}
