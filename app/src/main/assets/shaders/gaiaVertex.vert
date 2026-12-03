#version 300 es
precision highp float;
uniform vec3 uEyeDirection, uForward, uCameraUp;
uniform float uDistance;
uniform vec3 uProjection; // current aperture and the horizontal limit for portrait reframing
uniform vec2 uSunAngles;
uniform vec2 uSubsolar; // Greenwich longitude (east positive) and latitude in radians
uniform bool uFollowSun;
out vec3 vEye, vRay, vStarRay;
out vec2 vUV;
flat out vec3 vSun;
flat out float vSunClearance;

void main() {
    vec2 screen = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2) * 2.0 - 1.0;
    vUV = screen * .5 + .5;
    vec3 forward = normalize(uForward);
    vec3 vRight = normalize(cross(forward,uCameraUp));
    vec3 vUp = cross(vRight,forward);
    vEye = uDistance*normalize(uEyeDirection);
    float sunYaw = uSunAngles.x;
    if (uFollowSun) {
        vec3 closest = vEye - dot(vEye,forward)*forward;
        vec3 ground = closest - sqrt(max(0.0,1.0-dot(closest,closest)))*forward;
        sunYaw += atan(ground.z,ground.x);
    }
    float sunLatitude = cos(uSunAngles.y);
    vSun = vec3(sunLatitude*cos(sunYaw), sin(uSunAngles.y), sunLatitude*sin(sunYaw));
    float sunDistance = max(.001, -dot(vEye, vSun));
    vSunClearance = (length(vEye + sunDistance * vSun) - 1.0) / sunDistance;
    vec2 ray = screen*uProjection.xy;
    if (uProjection.z > uProjection.x) {
        // Some wide shots put the entire limb beyond a portrait crop.
        float center = -dot(vEye,vRight)/max(.01,-dot(vEye,forward));
        float shift = clamp(abs(center) - uProjection.x, 0.0, uProjection.z - uProjection.x);
        ray.x += sign(center)*shift;
    }
    vRay = forward + ray.x*vRight + ray.y*vUp;
    // Gaia's star camera keeps its own 42.5 degree vertical field as Earth zooms.
    vStarRay = forward + (vRay - forward) * (tan(radians(42.5) * .5) / uProjection.y);
    // Keep the flight and star field in the shot frame. Rotate Earth so its real
    // subsolar point lies under this shot's sun, keeping geographic north upright.
    vec3 shotEast = vec3(sin(sunYaw),0.,-cos(sunYaw));
    mat3 shotBasis = mat3(shotEast,cross(vSun,shotEast),vSun);
    vec3 earthEast = vec3(cos(uSubsolar.x),0.,-sin(uSubsolar.x));
    vec3 earthSun = vec3(-earthEast.z*cos(uSubsolar.y),sin(uSubsolar.y),earthEast.x*cos(uSubsolar.y));
    mat3 toEarth = mat3(earthEast,cross(earthSun,earthEast),earthSun) * transpose(shotBasis);
    vEye = toEarth*vEye;
    vRay = toEarth*vRay;
    vSun = earthSun;
    gl_Position = vec4(screen, 0.0, 1.0);
}
