#version 300 es
precision highp float;
precision highp int;
in vec3 vEye, vRay, vStarRay;
flat in vec3 vSun;
flat in float vSunClearance;
layout(location=0) out vec4 outColor;
uniform highp sampler2D uSurface, uClouds, uCities, uWater;
uniform vec2 uGain;
uniform bool uFixedPoint;
uniform vec3 uStarLight; // catalogue brightness, power and whiteness
uniform vec4 uEarthLighting; // ground albedo, atmospheric scattering, sea and land reflectivity
uniform vec2 uCloudLighting; // reflectance and coverage of the high-detail cloud layer
uniform vec2 uGlintPower; // sea and land exponents of the captured reflection lookup
uniform vec2 uEarthTone; // adapted exposure and reference white

const float PI = 3.14159265;
const float atmosphereRadius = 1.019;
const float cloudRadius = 1.0022;

// NASA's equirectangular images run north to south in bitmap row order.
vec2 atlas(vec3 n) {
    return vec2(atan(n.x, n.z) / (2.0*PI) + .5, .5 - asin(clamp(n.y,-1.0,1.0)) / PI);
}

uint cellHash(uvec2 p) {
    uint x = 1664525u*p.x + 1013904223u*p.y;
    x ^= x >> 16; x *= 2246822519u; return x ^ (x >> 13);
}

vec3 linearToSrgb(vec3 radiance);

// Broad water patches in Earth coordinates stay continuous across the poles and date line.
float seaRoughness(vec3 n) {
    vec2 p = vec2(n.x+.61*n.y*n.z, n.y-.47*n.x+.51*n.z)*vec2(48.,29.);
    uvec2 cell = uvec2(ivec2(floor(p)));
    vec2 t = smoothstep(vec2(0),vec2(1),fract(p));
    uvec4 corners = uvec4(cellHash(cell),cellHash(cell+uvec2(1,0)),
                          cellHash(cell+uvec2(0,1)),cellHash(cell+uvec2(1,1)));
    vec4 values = vec4(corners >> 24u)*(2./255.)-1.;
    return mix(mix(values.x,values.y,t.x),mix(values.z,values.w,t.x),t.y);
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
            float intensity = .7 * pow(strength / .16, .31);
            vec3 tint = mix(vec3(-.11,-.07,0), vec3(0,-.07,-.14), float((h >> 16) & 255u)/255.);
            tint = mix(tint, vec3(dot(tint, vec3(1./3.))), uStarLight.z);
            vec3 emission = .10 * uStarLight.x * exp2(8.643856 * uStarLight.y * (intensity + tint));
            light += linearToSrgb(emission) * gain * (1. - smoothstep(.02/.28, 1., d));
        }
    }
    return light;
}

// Irradiance at sea level, fitted to the captured RGB table. Blue skylight outlasts the direct beam.
vec3 groundIrradiance(float mu) {
    const float halfWidth = .001465; // One quarter of a captured sample interval.
    if (mu <= -.010803-halfWidth) return vec3(0);
    float day = max(mu, 0.0);
    vec3 direct = day * (vec3(19.066,15.497,15.311)
            - vec3(.2701,.6559,.9289)*(1.0-day)/(day+vec3(.0471,.0694,.0843)));
    if (mu >= .027) return direct;
    // Each term adds the measured increase in slope at a twilight sample.
    // Round each corner so radiance and its slope stay continuous as the globe turns.
    vec4 offset = mu - vec4(-.010803,-.004883,.000977,.006836);
    vec4 corner = clamp(offset+halfWidth,0.0,2.0*halfWidth);
    vec4 rise = max(offset-halfWidth,0.0) + corner*corner*(.25/halfWidth);
    vec3 twilight = vec3(0,0,2.380)*rise.x + vec3(2.982,5.438,1.506)*rise.y
                  + vec3(11.370,1.135,.811)*rise.z + vec3(.794,.974,.943)*rise.w;
    return mix(twilight,direct,smoothstep(.016,.027,mu));
}

vec3 srgbToLinear(vec3 display) {
    return mix(pow((display+.055)/1.055, vec3(2.4)),display/12.92,
               lessThanEqual(display,vec3(.04045)));
}

vec3 linearToSrgb(vec3 radiance) {
    return mix(1.055 * pow(radiance,vec3(1.0/2.4))-.055,12.92*radiance,
               lessThanEqual(radiance,vec3(.0031308)));
}

vec3 sunLight(vec3 ray, vec3 tangent, float pixelWidth) {
    vec3 offset = ray-vSun;
    if (dot(offset,offset) > .004) return vec3(0);
    // At the limb the captured sunrise lifts by about 1.5 pixels at a 13.5-degree field of view.
    float bend = .0005*exp(-max(length(tangent)-1.0,0.0)/.0023);
    float angle = length(offset-bend*tangent);
    // The preset's solar quad spans one degree. Its texture's half-bright radius is 31.75/128.
    const float radius = (PI/180.) * (31.75/128.);
    // The neutral solar texture fades over texels 28–35.5 around its 31.75-texel radius.
    float feather = length(vec2(radius*.12,pixelWidth));
    return vec3(3.4*(1.0-smoothstep(max(0.0,radius-feather),radius+feather,angle)));
}

// Integrate each colour along the view ray from near to far. At sunrise the
// sunlit far air is seen through the shadowed foreground, which filters it red.
float singleScatter(vec3 columns, vec3 sunMass, vec3 lit, float extinction, float solarExtinction,
                    inout float transmit) {
    vec3 cumulative = transmit*exp(-extinction*columns);
    vec3 weights = vec3(transmit,cumulative.xy)-cumulative;
    transmit = cumulative.z;
    return dot(lit*exp(-solarExtinction*sunMass),weights);
}

vec3 airLight(vec3 ray, float nearAir, float farAir, float facing, float impact, out vec3 transmit) {
    transmit = vec3(1);
    vec3 scatter = vec3(0);
    vec2 moment = vec2(0);
    // At twilight a coarse interval can lose the sunlit part of dense, low air in
    // one step, leaving a coloured stripe over the night side. Resolve that shadow.
    float eyeSun = dot(vEye,vSun);
    vec2 sunHeight = eyeSun + facing*vec2(nearAir,farAir);
    const float topHorizon = sqrt(atmosphereRadius*atmosphereRadius-1.0);
    float fromShadow = max(min(sunHeight.x,sunHeight.y),-max(sunHeight.x,sunHeight.y)-topHorizon);
    float maxSpan = mix(.024,.07,smoothstep(.08,.22,fromShadow));
    for (float start=nearAir; start<farAir; start+=maxSpan) {
        float span = min(maxSpan,farAir-start);
        vec3 sampleAt = start + span*vec3(.1127017,.5,.8872983);
        vec3 height = vec3(length(vEye+ray*sampleAt.x),length(vEye+ray*sampleAt.y),
                           length(vEye+ray*sampleAt.z))-1.0;
        vec3 localDensity = exp(-max(height,0.0)/.0023);
        vec3 density = (span/.011)*localDensity*vec3(.2777778,.4444444,.2777778);
        vec3 columns = vec3(density.x,density.x+density.y,dot(density,vec3(1)));
        vec3 cosine = (eyeSun+facing*sampleAt)/(1.0+height);
        vec3 horizon = sqrt(max(height*(2.0+height),0.0))/(1.0+height);
        vec3 lit = smoothstep(vec3(-.015),vec3(.002),cosine+horizon);
        if (any(greaterThan(lit,vec3(0)))) {
            vec3 mass = 2.0*localDensity/(sqrt(cosine*cosine+.0036)+cosine);
            scatter.r += singleScatter(columns,mass,lit,.24,.047,transmit.r);
            scatter.g += singleScatter(columns,mass,lit,.46,.11,transmit.g);
            scatter.b += singleScatter(columns,mass,lit,.77,.19,transmit.b);
        } else {
            // Earth's shadow blocks incoming sunlight, but still attenuates the view ray.
            transmit *= exp(-vec3(.24,.46,.77)*columns.z);
        }
        moment += vec2(dot(sampleAt,density),columns.z);
    }
    vec3 airNormal = normalize(vEye+ray*(moment.x/max(moment.y,.000001)));
    float limb = 1.0-abs(dot(airNormal,ray));
    float rayleigh = (.08+.56*limb*limb)*(1.0+facing*facing);
    float aerosol = .14 / pow(max(.06,1.55-1.45*facing),1.5);
    // The captured daybreak brightens the rim as the sun crosses the horizon.
    float clearance = vSunClearance;
    float daybreak = smoothstep(-.070,0.0,clearance)*(1.0-smoothstep(0.0,.061,clearance));
    float sunward = exp(-7.0*length(ray-vSun));
    vec3 rim = 1.0 + vec3(2.4,1.1,.16)*daybreak*sunward*limb;
    vec3 air = scatter*(vec3(.58,.94,1.29)*rayleigh + vec3(.33,.15,.071)*aerosol)*rim;
    // Twilight is nearly neutral facing away from the sun and bluer toward the sunrise.
    float localSun = dot(airNormal,vSun);
    vec3 twilight = smoothstep(vec3(-.025,-.085,-.102),vec3(.38,.16,.10),vec3(localSun));
    float diffuse = smoothstep(-.085,.17,localSun);
    twilight = mix(vec3(diffuse),twilight,smoothstep(-.30,.50,facing));
    air *= mix(twilight,vec3(1.0),smoothstep(.73,.92,facing));
    // The filtered horizon in Gaia extends inward. Even after the ground hides the
    // far side of the atmosphere, the sunward edge carries a narrow band of scattered light.
    float depth = 1.0-impact;
    if (facing > .85 && depth < .017) {
        float bleed = smoothstep(-.004,.002,depth)*(1.0-smoothstep(.002,.017,depth));
        float emerging = smoothstep(-.009,.034,clearance);
        vec3 solar = mix(vec3(1.40,.82,.38),vec3(2.15,2.05,1.25),emerging*sqrt(sunward));
        float visible = smoothstep(-.070,-.010,clearance)*(1.0-smoothstep(.061,.13,clearance))
                      * smoothstep(.85,.95,facing);
        // Even the top of the atmosphere is in shadow beyond this tangent.
        vec3 tangent = vEye - dot(vEye,ray)*ray;
        visible *= smoothstep(-.19,-.09,dot(tangent,vSun)/max(impact,.001));
        float path = length(ray-vSun);
        vec3 beam = exp(-vec3(12.,20.,26.)*path-vec3(42.,95.,145.)*max(depth,0.0));
        vec3 crest = vec3(1.55,1.45,1.05)*smoothstep(vec3(-.008,-.009,-.0095),
                vec3(0),vec3(depth));
        air *= mix(vec3(1),crest,visible*(1.0-smoothstep(0.0,.012,depth)));
        air += solar*beam*(bleed*visible);
    }
    float sunlitRim = smoothstep(-.05,.15,dot(airNormal,vSun))
                    * smoothstep(.65,.97,limb)*smoothstep(.4,1.39,uEarthLighting.y);
    return air*(uEarthLighting.y/2.176)*(1.0+2.3*sunlitRim);
}

void main() {
    vec3 ray = normalize(vRay);
    float distanceToCentre = -dot(ray,vEye);
    vec3 closest = vEye + distanceToCentre*ray;
    float impact = length(closest);
    float impact2 = dot(closest,closest);
    float groundDistance = distanceToCentre - sqrt(max(0.0,1.0-impact2));
    vec3 n = normalize(vEye+groundDistance*ray);
    vec2 uv = atlas(n);
    // Take derivatives before branching at the limb and unwrap longitude on the seam.
    vec2 dx = dFdx(uv), dy = dFdy(uv);
    dx.x -= round(dx.x);
    dy.x -= round(dy.x);
    vec3 starRay = normalize(vStarRay);
    float starWidth = .7 * max(length(dFdx(starRay)), length(dFdy(starRay)));
    float angularWidth = .7*max(length(dFdx(ray)),length(dFdy(ray)));
    float edgeWidth = max(fwidth(impact)*.65,.0001);
    float planet = distanceToCentre > 0.0 ? 1.0-smoothstep(-edgeWidth,edgeWidth,impact-1.0) : 0.0;
    float closeFlyover = 1.0-smoothstep(2.2*2.2,3.25*3.25,dot(vEye,vEye));
    float facing = dot(ray,vSun);
    vec3 space = planet < 1.0 && uGain.x > 0.0 && uStarLight.x > 0.0
               ? sky(starRay,starWidth)*(1.0-planet) : vec3(0);
    vec3 surfaceLight = vec3(0);
    vec3 reflectedSea = vec3(0);
    if (planet > 0.0) {
        vec3 surfaceSample = textureGrad(uSurface,uv,dx,dy).rgb;
        vec3 surface = srgbToLinear(surfaceSample);
        float ocean = textureGrad(uWater,uv,dx,dy).r;
        vec3 cloudPosition = closest - sqrt(max(0.0,cloudRadius*cloudRadius-impact2))*ray;
        vec3 cloudNormal = normalize(cloudPosition);
        float cloud = textureGrad(uClouds,atlas(cloudNormal),dx,dy).r;
        float light = dot(n,vSun);
        float cloudOverSun = textureGrad(uClouds,atlas(normalize(n + vSun*(.0022/max(.19,light)))),dx,dy).r;
        float shadow = clamp(cloudOverSun-.8*cloud,0.0,1.0);
        vec3 direct = groundIrradiance(light)*mix(.06,1.0,smoothstep(-.03,.32,light));
        vec3 skylight = vec3(.19,.30,.56)*smoothstep(-.11,.07,light);
        float reflected = max(dot(reflect(-vSun,n),-ray),0.0);
        // Polar ice sits between land and open water in the original reflectance map.
        float ice = .443*smoothstep(.49,.95,min(surfaceSample.r,min(surfaceSample.g,surfaceSample.b)));
        float seaLobe = pow(reflected,uGlintPower.x);
        float patchWeight = closeFlyover*ocean*seaLobe*(1.-seaLobe);
        if (patchWeight > .0001 && light > 0.) {
            // Fade unresolved patches at grazing angles. The calibrated central peak stays fixed.
            float footprint = angularWidth*groundDistance/max(.001,-dot(n,ray));
            seaLobe += .46*patchWeight*(1.-smoothstep(.003,.012,footprint))*seaRoughness(n);
        }
        float glint = mix(uEarthLighting.w*pow(reflected,uGlintPower.y),
                          uEarthLighting.z*seaLobe,mix(ice,1.0,ocean));
        vec3 glintTint = vec3(.80,0,0)+(.5+.5*max(0.0,dot(n,-ray)))*vec3(.071,.788,.706);
        vec3 ground = (surface + vec3(.003,.016,.028)*ocean)*(direct+skylight+.007)
                *(1.0-shadow)*uEarthLighting.x;
        if (light < .015) {
            // Both layers are linear emission, filtered before sampling. The bright
            // centers show through dusk first; the amber outskirts emerge later.
            vec2 lamps = textureGrad(uCities,uv,dx,dy).rg;
            vec2 night = 1.0-smoothstep(vec2(-.22,-.15),vec2(-.035,.015),vec2(light));
            // Use the shot's surface-light scale for lamps as well. A small floor
            // keeps the network legible in shots that omit direct ground lighting.
            vec3 emission = vec3(.081,.036,.009)*(lamps.r*night.r)
                          + vec3(.168,.134,.084)*(lamps.g*night.g);
            ground += emission*(.042+3.0*min(uEarthLighting.x,.08));
        }
        // The elevated cloud deck sees the Sun up to 3.8 degrees before the ground.
        const float cloudHorizon = sqrt(1.0-1.0/(cloudRadius*cloudRadius));
        float cloudSun = dot(cloudNormal,vSun);
        float firstLight = smoothstep(-cloudHorizon,.018,cloudSun)*(1.0-smoothstep(.018,.19,cloudSun));
        vec3 clouds = (direct+.1*skylight+vec3(.62,.32,.115)*(firstLight*closeFlyover))*uCloudLighting.x;
        vec3 reflection = glintTint*direct*glint*(1.0-shadow);
        float cloudWeight = uCloudLighting.y*cloud*cloud;
        // The preset controls cloud brightness. Dense clouds still hide the surface beneath them.
        float denseCover = uCloudLighting.y > 0. ? smoothstep(.5,1.,cloud) : 0.;
        float transmission = (1.-cloudWeight)*(1.-denseCover);
        surfaceLight = ((ground+reflection)*transmission + clouds*cloudWeight)*planet;
        reflectedSea = reflection*(ocean*planet*transmission);
    }
    float rimShare = 0.;
    // Soften the solar silhouette on the sky side of the solid limb.
    float solarVisibility = distanceToCentre > 0.0 ? smoothstep(0.0,edgeWidth,impact-1.0) : 1.0;
    vec3 sunlight = solarVisibility*sunLight(ray,distanceToCentre > 0.0 ? closest : vEye,angularWidth);
    if (distanceToCentre > 0.0 && impact < atmosphereRadius) {
        float shell = sqrt(max(0.0,atmosphereRadius*atmosphereRadius-impact2));
        vec3 transmit;
        float farAir = distanceToCentre+shell;
        vec3 air = airLight(ray,distanceToCentre-shell,planet > 0.0 ? groundDistance : farAir,facing,impact,transmit);
        surfaceLight *= transmit;
        reflectedSea *= transmit;
        if (planet > 0.0 && planet < 1.0) {
            // A silhouette pixel sees two path lengths. Blend their radiances after extinction.
            vec3 clearAir = airLight(ray,distanceToCentre-shell,farAir,facing,impact,transmit);
            air = mix(clearAir,air,planet);
        }
        surfaceLight += air;
        // Only bright, sun-facing air at the limb feeds the optical glow with the solar disc.
        float airShare = dot(air,vec3(1.0))/max(dot(surfaceLight,vec3(1.0)),.000001);
        float brightRim = smoothstep(.92,.99,impact)*smoothstep(.85,.98,facing);
        float radiance = max(air.r,max(air.g,air.b))*(uEarthTone.x/1.16);
        // The visible shell covers more solid angle on approach. Compensate its glare energy.
        float distanceFactor = clamp(.007*(dot(vEye,vEye)-1.0),0.0,.31);
        rimShare = distanceFactor*airShare*brightRim*smoothstep(.45,1.65,radiance);
        sunlight *= transmit;
        space *= transmit;
    }
    vec3 exposed = surfaceLight*(uEarthTone.x/1.16);
    float whiteSquared = uEarthTone.y*uEarthTone.y;
    vec3 lighting = exposed*(1.0+exposed/whiteSquared)/(1.0+exposed) + sunlight;
    // The glare pass weights direct sunlight separately after occultation and air absorption.
    float solarShare = dot(sunlight,vec3(1.0))/max(dot(lighting,vec3(1.0)),.000001);
    // The captured material writes tone-mapped colour directly. Apply that response
    // to the reflected water's share, using the shot's headroom above display white.
    vec3 seaShare = reflectedSea / max(surfaceLight,vec3(.000001));
    float headroom = max(0.0,1.0-1.0/uEarthTone.y);
    vec3 display = mix(linearToSrgb(max(lighting,0.0)),lighting,seaShare*(1.0-solarShare)*headroom);
    // Android can dim the wallpaper after HDR encoding, collapsing many shadow pixels to one code.
    // Dither the dark planet before that conversion and keep black, space and daylight intact.
    float shadow = planet * (1.0-smoothstep(10./255.,25./255.,max(display.r,max(display.g,display.b))));
    float threshold = fract(52.9829189*fract(dot(gl_FragCoord.yx,vec2(.06711056,.00583715))));
    display += (2.0*threshold-1.0)*shadow*min(display,vec3(1.5/255.));
    display = space*uGain.x + display*uGain.y;
    if (uFixedPoint) display /= max(1.0, max(display.r, max(display.g, display.b)));
    outColor = vec4(display,mix(solarShare,1.0,rimShare));
}
