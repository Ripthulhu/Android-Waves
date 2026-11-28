#version 300 es
precision highp float;
precision highp int;
in vec3 vEye, vRay;
flat in vec3 vRight, vUp, vSun;
layout(location=0) out vec4 outColor;
uniform sampler2D uSurface, uClouds, uCities, uWater;
uniform float uCloudShift;
uniform vec2 uGain;

const float PI = 3.14159265;
const float atmosphereRadius = 1.020;
const float cloudRadius = 1.0022;
const vec2 mapOrigin = vec2(.125, 0.0);

// NASA's equirectangular images run north to south in bitmap row order.
vec2 atlas(vec3 n) {
    return vec2(atan(n.x, n.z) / (2.0*PI) + .5, .5 - asin(clamp(n.y,-1.0,1.0)) / PI);
}

uint starHash(uvec2 p) {
    uint x = 1664525u*p.x + 1013904223u*p.y;
    x ^= x >> 16; x *= 2246822519u; return x ^ (x >> 13);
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
            uint h = starHash(uvec2((col + columns) % columns, row));
            float strength = float(h >> 24)/255. - .84;
            if ((h & 7u) != 0u || strength <= 0.) continue;
            vec2 centre = .15 + .7 * vec2(h & 255u, (h >> 8) & 255u)/255.;
            float d = length(vec2(x - float(col), y - float(row)) - centre) / radius;
            vec3 colour = mix(vec3(.47,.66,1.), vec3(1.,.66,.4), float((h >> 16) & 255u)/255.);
            light += strength * gain * (1. - smoothstep(.02/.28, 1., d)) * colour;
        }
    }
    return light;
}

vec3 srgbToLinear(vec3 display) {
    return mix(pow((display+.055)/1.055, vec3(2.4)),display/12.92,
               lessThanEqual(display,vec3(.04045)));
}

vec3 linearToSrgb(vec3 radiance) {
    return mix(1.055 * pow(radiance,vec3(1.0/2.4))-.055,12.92*radiance,
               lessThanEqual(radiance,vec3(.0031308)));
}

vec3 sunLight(vec3 ray, float facing, float pixelWidth) {
    if (facing < .982) return vec3(0);
    float angle = sqrt(2.0*max(0.0,1.0-facing));
    float disc = 1.0-smoothstep(max(.0,.008-pixelWidth),.008+pixelWidth,angle);
    vec3 relative = ray-vSun;
    vec2 lens = vec2(dot(relative,vRight),dot(relative,vUp));
    vec2 diagonal = abs(mat2(.866,.5,-.5,.866)*lens);
    float sunDistance = max(0.0,-dot(vSun,vEye));
    float horizon = length(vEye+sunDistance*vSun);
    float visible = smoothstep(-.008,.008,(horizon-1.0)/max(1.0,sunDistance));
    float fringe = exp2(-85.0*angle) * .23;
    float streak = exp2(-dot(diagonal,vec2(690.0,26.0))) + exp2(-dot(diagonal,vec2(36.0,620.0)));
    return vec3(1.0,.81,.56) * (4.0*disc + visible*(fringe+.11*streak));
}

vec3 airLight(vec3 ray, float nearAir, float farAir, float facing, out vec3 transmit) {
    float lengthInAir = farAir-nearAir;
    // Three weighted samples integrate density along the ray segment. Aerosols stay closer to the ground.
    vec3 sampleAt = nearAir + lengthInAir*vec3(.1127017,.5,.8872983);
    vec3 height = vec3(length(vEye+ray*sampleAt.x),length(vEye+ray*sampleAt.y),
                       length(vEye+ray*sampleAt.z))-1.0;
    vec3 density = exp(-max(height,0.0)/.0023)*vec3(.2777778,.4444444,.2777778);
    float total = dot(density,vec3(1));
    float column = lengthInAir*total/.011;
    vec3 samplePoint = vEye+ray*dot(sampleAt,density)/max(total,.000001);
    vec3 radial = normalize(samplePoint);
    float mu = dot(radial,vSun);
    float horizon = sqrt(max(0.0,1.0-1.0/dot(samplePoint,samplePoint)));
    float lit = smoothstep(-.010,.014,mu+horizon);
    // Long paths through air absorb blue light first, leaving a warmer terminator.
    vec3 sunlight = exp(-vec3(.12,.29,.62)*(.13/(.085+max(mu+horizon,0.0))));
    vec3 extinction = vec3(.24,.46,.77)*column;
    transmit = exp(-extinction);
    float limb = 1.0-abs(dot(radial,ray));
    float rayleigh = (.16+.64*limb*limb)*(1.0+facing*facing);
    float aerosol = .14 / pow(max(.06,1.55-1.45*facing),1.5);
    return vec3(.58,.94,1.29) * sunlight * lit * (1.0-transmit) * rayleigh
            + vec3(1.0,.84,.68) * (aerosol*lit*(1.0-exp(-.08*column)));
}

void main() {
    vec3 ray = normalize(vRay);
    float distanceToCentre = -dot(ray,vEye);
    vec3 closest = vEye + distanceToCentre*ray;
    float impact = length(closest);
    float impact2 = dot(closest,closest);
    float groundDistance = distanceToCentre - sqrt(max(0.0,1.0-impact2));
    vec3 n = normalize(vEye+groundDistance*ray);
    vec2 uv = atlas(n) + mapOrigin;
    // Take derivatives before branching at the limb and unwrap longitude on the seam.
    vec2 dx = dFdx(uv), dy = dFdy(uv);
    dx.x -= round(dx.x);
    dy.x -= round(dy.x);
    float angularWidth = .7*max(length(dFdx(ray)),length(dFdy(ray)));
    float edgeWidth = max(fwidth(impact)*.65,.0001);
    float planet = distanceToCentre > 0.0 ? 1.0-smoothstep(-edgeWidth,edgeWidth,impact-1.0) : 0.0;
    float facing = dot(ray,vSun);
    vec3 space = planet < 1.0 && uGain.x > 0.0 ? sky(ray,angularWidth)*(1.0-planet) : vec3(0);
    vec3 surfaceLight = vec3(0);
    if (planet > 0.0) {
        vec3 surface = srgbToLinear(textureGrad(uSurface,uv,dx,dy).rgb);
        float ocean = textureGrad(uWater,uv,dx,dy).r;
        vec3 cloudPosition = closest - sqrt(max(0.0,cloudRadius*cloudRadius-impact2))*ray;
        vec3 cloudNormal = normalize(cloudPosition);
        vec2 wind = vec2(uCloudShift,0.0);
        float cloud = textureGrad(uClouds,atlas(cloudNormal)+mapOrigin+wind,dx,dy).r;
        float light = dot(n,vSun);
        float shadow = textureGrad(uClouds,atlas(normalize(n + vSun*(.0022/max(.19,light))))+mapOrigin+wind,dx,dy).r;
        float daylight = pow(max(0.0,light),.63);
        float reflected = max(dot(reflect(-vSun,n),-ray),0.0);
        float fresnel = .03 + .97*pow(1.0-max(0.0,dot(n,-ray)),5.0);
        float glint = (3.0*pow(reflected,52.0)+.27*pow(reflected,12.0))*(.36+1.4*fresnel);
        vec3 ground = (surface + vec3(.003,.016,.028)*ocean)*(daylight*1.20+.00085)*(1.0-.38*shadow);
        ground += vec3(1.0,.86,.71) * glint * ocean * daylight * (1.0-.55*shadow);
        float city = textureGrad(uCities,uv,dx,dy).r * (1.0-smoothstep(-.22,.015,light));
        ground += vec3(.95,.51,.18)*city*city*.052;
        float cloudLight = pow(max(0.0,dot(cloudNormal,vSun)+.018),.7);
        surfaceLight = mix(ground,vec3(.71,.75,.84)*cloudLight,smoothstep(.02,.97,cloud))*planet;
    }
    vec3 lighting = surfaceLight+(1.0-planet)*sunLight(ray,facing,angularWidth);
    if (distanceToCentre > 0.0 && impact < atmosphereRadius) {
        float shell = sqrt(max(0.0,atmosphereRadius*atmosphereRadius-impact2));
        vec3 transmit;
        vec3 air = airLight(ray,distanceToCentre-shell,mix(distanceToCentre+shell,groundDistance,planet),facing,transmit);
        lighting = lighting*transmit + air;
        space *= transmit;
    }
    // The shared display pass expects sRGB values and preserves highlights above white for HDR.
    outColor = vec4(space*uGain.x+linearToSrgb(max(lighting,0.0))*uGain.y,1.0);
}
