#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

void main() {
    // Subtle negative LOD bias (-0.35) preserves razor-sharp vector stroke crispness
    // while hardware trilinear mipmaps + anisotropy eliminate aliasing and shimmer.
    vec4 tex = texture(Sampler0, texCoord0, -0.35);
    vec4 col = tex * vertexColor * ColorModulator;
    if (col.a <= 0.002) {
        discard;
    }
    fragColor = col;
}
