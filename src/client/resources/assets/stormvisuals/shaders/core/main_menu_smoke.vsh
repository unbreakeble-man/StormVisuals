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
flat out float vTime;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vUV = UV0;
    ivec3 clock = ivec3(round(Color.rba * 255.0));
    int phase = clock.x | (clock.y << 8) | (clock.z << 16);
    vTime = float(phase) / 30720.0;
}
