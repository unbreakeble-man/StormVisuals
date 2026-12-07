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

out vec2 vLocalPos;
flat out int vShapeIndex;
flat out float vGlobalAlpha;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vLocalPos = UV0;
    int lo = int(round(Color.r * 255.0));
    int hi = int(round(Color.g * 255.0));
    vShapeIndex = lo + (hi << 8);
    vGlobalAlpha = Color.a;
}
