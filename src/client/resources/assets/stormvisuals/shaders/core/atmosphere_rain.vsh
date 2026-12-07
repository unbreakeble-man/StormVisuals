#version 330

layout(std140) uniform Projection {
    mat4 ProjMat;
};

layout(std140) uniform Atmosphere {
    mat4 ViewRotMat;
    vec4 OriginMinusCam;
    vec4 OriginMod;
    vec4 Params0;
    vec4 Params1;
    vec4 SkyColor;
    vec4 SunDir;
    vec4 RainTint;
    vec4 FogColor;
};

in vec3 Position; // Camera-relative 3D position
in vec2 UV0;      // u: [0..1] streak, [2..3] splash ring, [4..5] droplet bead
in vec4 Color;    // rgba

out vec2 vUV;
out vec4 vColor;
out float vDist;

void main() {
    gl_Position = ProjMat * ViewRotMat * vec4(Position, 1.0);
    vUV = UV0;
    vColor = Color;
    vDist = length(Position);
}
