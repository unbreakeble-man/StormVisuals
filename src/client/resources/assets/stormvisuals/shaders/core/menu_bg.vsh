#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};
layout(std140) uniform Projection {
    mat4 ProjMat;
};

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec2 vUV;
flat out vec2 vMouse;
flat out float vTime;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vUV = UV0;
    vMouse = Color.rg;
    int lo = int(round(Color.b * 255.0));
    int hi = int(round(Color.a * 255.0));
    vTime = float(lo + (hi << 8)) / 120.0;
}
