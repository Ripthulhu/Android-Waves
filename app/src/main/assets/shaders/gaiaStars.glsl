// SPDX-License-Identifier: GPL-3.0-or-later
// Gaia's sky is also drawn directly when the Earth and glare are switched off.
uniform vec3 uStarLight; // catalogue brightness, power and whiteness
uniform float uStarHighlights;
const float PI = 3.14159265;
const float atmosphereRadius = 1.019;
const float cloudRadius = 1.0022;
const vec3 extinction = vec3(.24,.46,.77);
const vec3 sampleOffsets = vec3(.1127017,.5,.8872983);
const vec3 sampleWeights = vec3(.2777778,.4444444,.2777778);

// NASA's equirectangular images run north to south in bitmap row order.
vec2 atlas(vec3 n) {
    return vec2(atan(n.x, n.z) / (2.0*PI) + .5, .5 - asin(clamp(n.y,-1.0,1.0)) / PI);
}

uint cellHash(uvec2 p) {
    uint x = 1664525u*p.x + 1013904223u*p.y;
    x ^= x >> 16; x *= 2246822519u; return x ^ (x >> 13);
}

vec3 linearToSrgb(vec3 radiance) {
    return mix(1.055 * pow(radiance,vec3(1.0/2.4))-.055,12.92*radiance,
               lessThanEqual(radiance,vec3(.0031308)));
}

vec3 sky(vec3 ray, float pixelWidth) {
    vec2 uv = atlas(ray);
    float y = uv.y * 900.;
    // Widen the spot by the pixel footprint and conserve its integrated light.
    float span = pixelWidth * (900. / PI);
    float radius = min(1.25, length(vec2(.28, 1.6 * span)));
    float gain = .28 * .28 / (radius * radius);
    vec3 light = vec3(0.);
    int first = max(0, int(ceil(y - radius - .85)));
    int last = min(899, int(floor(y + radius - .15)));
    for (int row = first; row <= last; row++) {
        // Equal angular spacing keeps a polar pixel from crossing dozens of longitudes.
        int columns = max(1, int(round(1800. * sin((float(row) + .5) * PI / 900.))));
        float x = uv.x * float(columns);
        int left = int(ceil(x - radius - .85)), right = int(floor(x + radius - .15));
        for (int col = left; col <= right; col++) {
            uint h = cellHash(uvec2((col + columns) % columns, row));
            float strength = float(h >> 24)/255. - .84;
            if ((h & 7u) != 0u || strength <= 0.) continue;
            vec2 centre = .15 + .7 * vec2(h & 255u, (h >> 8) & 255u)/255.;
            float d = length(vec2(x - float(col), y - float(row)) - centre) / radius;
            if (d >= 1.) continue;
            float magnitude = strength / .16;
            float intensity = .7 * pow(magnitude, .31);
            vec3 tint = mix(vec3(-.11,-.07,0), vec3(0,-.07,-.14), float((h >> 16) & 255u)/255.);
            tint = mix(tint, vec3(dot(tint, vec3(1./3.))), uStarLight.z);
            vec3 emission = .10 * uStarLight.x * exp2(8.643856 * uStarLight.y * (intensity + tint));
            vec3 peak = linearToSrgb(emission) * gain;
            if (uStarHighlights > 0.) {
                // Ease back the midtones. The brightest stars follow the sky as the camera turns.
                float middle = smoothstep(.12, .46, magnitude) * (1. - smoothstep(.70, 1., magnitude));
                float highlight = smoothstep(.95, 1., magnitude) * smoothstep(.72, .96, ray.z);
                float scale = 1. - .35 * middle + uStarHighlights * highlight;
                float brightest = max(peak.r, max(peak.g, peak.b));
                peak *= min(scale, .965 / max(.001, brightest));
            }
            light = max(light, peak * (1. - smoothstep(.02/.28, 1., d)));
        }
    }
    return light;
}

vec2 cloudAtRay(vec3 ray) {
    vec3 closest = vEye - dot(ray,vEye)*ray;
    float depth = sqrt(max(0., cloudRadius*cloudRadius-dot(closest,closest)));
    return atlas(normalize(closest-depth*ray));
}

// Use the same antialiased Earth and cloud silhouettes in the composite and sky-only paths.
vec3 starField(float gain, float cloudBlend) {
    if (gain <= 0. || uStarLight.x <= 0.) return vec3(0);
    vec3 ray = normalize(vRay);
    float distanceToCentre = -dot(ray,vEye);
    vec3 closest = vEye + distanceToCentre*ray;
    float impact = length(closest);
    float edgeWidth = max(fwidth(impact)*.65,.0001);
    float visible = distanceToCentre > 0. ? smoothstep(-edgeWidth,edgeWidth,impact-1.) : 1.;
    vec3 starRay = normalize(vStarRay);
    float starWidth = .7 * max(length(dFdx(starRay)), length(dFdy(starRay)));
    vec3 rayDx = dFdx(vRay), rayDy = dFdy(vRay);
    if (visible <= 0.) return vec3(0);
    vec3 stars = sky(starRay,starWidth) * (gain*visible);
    if (distanceToCentre > 0. && impact < atmosphereRadius && any(greaterThan(stars, vec3(0)))) {
        // Only extinction matters for starlight. The full column is symmetric
        // about the tangent, so integrate two intervals on just the near half.
        float impact2 = dot(closest,closest);
        float stepSize = .5*sqrt(max(0.,atmosphereRadius*atmosphereRadius-impact2));
        float column = 0.;
        for (int i = 0; i < 2; i++) {
            vec3 t = (float(i)+sampleOffsets)*stepSize;
            vec3 height = max(sqrt(impact2+t*t)-1.,0.);
            column += dot(sampleWeights, exp(-height/.0023));
        }
        stars *= exp(-extinction*(2.*stepSize/.011)*column);
        float deck = 1.-smoothstep(-edgeWidth,edgeWidth,impact-cloudRadius);
        if (deck > 0. && cloudBlend > 0.) {
            // Project neighbouring rays only for stars touching the cloud deck.
            vec2 cloudUV = cloudAtRay(ray);
            vec2 dx = cloudAtRay(normalize(vRay+rayDx))-cloudUV;
            vec2 dy = cloudAtRay(normalize(vRay+rayDy))-cloudUV;
            dx.x -= round(dx.x);
            dy.x -= round(dy.x);
            float cloud = textureGrad(uClouds,cloudUV,dx,dy).r;
            float weight = cloudBlend*cloud*cloud;
            stars *= mix(1.,(1.-weight)*(1.-smoothstep(.5,1.,cloud)),deck);
        }
    }
    return stars;
}
