#version 330

layout(std140) uniform Projection {
    mat4 ProjMat;
};

layout(std140) uniform Atmosphere {
    mat4 ViewRotMat;
    mat4 InvViewRotMat;
    vec4 OriginMinusCam;
    vec4 OriginMod;
    vec4 Params0;
    vec4 Params1;
    vec4 SkyColor;
    vec4 SunDir;
    vec4 WeatherTint;
    vec4 FogColor;
    vec4 ProjInfo;
};

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec2 vUV;
out vec4 vColor;
out float vDist;

void main() {
    gl_Position = ProjMat * ViewRotMat * vec4(Position, 1.0);
    vUV = UV0;
    vColor = Color;
    vDist = length(Position);
}
