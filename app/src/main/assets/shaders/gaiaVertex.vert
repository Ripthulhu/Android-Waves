#version 300 es
precision highp float;
uniform vec3 uEyeDirection, uForward, uCameraUp;
uniform float uDistance;
uniform vec3 uProjection; // current aperture and the horizontal limit for portrait reframing
uniform vec2 uSunAngles;
uniform bool uFollowSun;
out vec3 vEye, vRay, vStarRay;
flat out vec3 vRight, vUp, vSun;

void main() {
    vec2 screen = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2) * 2.0 - 1.0;
    vec3 forward = normalize(uForward);
    vRight = normalize(cross(forward,uCameraUp));
    vUp = cross(vRight,forward);
    vEye = uDistance*normalize(uEyeDirection);
    float sunYaw = uSunAngles.x;
    if (uFollowSun) {
        vec3 closest = vEye - dot(vEye,forward)*forward;
        vec3 ground = closest - sqrt(max(0.0,1.0-dot(closest,closest)))*forward;
        sunYaw += atan(ground.z,ground.x);
    }
    float sunLatitude = cos(uSunAngles.y);
    vSun = vec3(sunLatitude*cos(sunYaw), sin(uSunAngles.y), sunLatitude*sin(sunYaw));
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
    gl_Position = vec4(screen, 0.0, 1.0);
}
