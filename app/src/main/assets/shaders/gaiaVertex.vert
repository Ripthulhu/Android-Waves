#version 300 es
precision highp float;
uniform vec3 uInitial, uAxis, uUp, uBias;
uniform float uAngle, uDistance;
uniform vec2 uProjection;
out vec3 vEye, vRay;

vec3 orbit(vec3 v, vec3 axis, float c, float s) {
    return v*c + cross(axis,v)*s + axis*dot(axis,v)*(1.0-c);
}

void main() {
    vec2 screen = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2) * 2.0 - 1.0;
    vec3 axis = normalize(uAxis);
    float c = cos(uAngle), s = sin(uAngle);
    vec3 away = normalize(uInitial);
    vec3 front = normalize(uBias - away);
    vec3 right = normalize(cross(front, uUp));
    vec3 up = cross(right, front);
    vEye = uDistance * orbit(away, axis, c, s);
    vRay = orbit(front + screen.x*uProjection.x*right + screen.y*uProjection.y*up, axis, c, s);
    gl_Position = vec4(screen, 0.0, 1.0);
}
