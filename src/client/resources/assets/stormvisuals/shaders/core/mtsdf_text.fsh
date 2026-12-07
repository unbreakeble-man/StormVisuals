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

float median(float r, float g, float b) {
    return max(min(r, g), min(max(r, g), b));
}

void main() {
    vec4 mtsd = texture(Sampler0, texCoord0);
    float msdf = median(mtsd.r, mtsd.g, mtsd.b);
    float sd = msdf - 0.5;

    // Exact screen-space pixel distance range from pxrange=6.0 & analytical derivatives
    vec2 texSize = vec2(textureSize(Sampler0, 0));
    vec2 unitRange = vec2(6.0) / texSize;
    vec2 screenTexSize = vec2(1.0) / max(fwidth(texCoord0), vec2(1e-6));
    float screenPxRange = max(0.5 * dot(unitRange, screenTexSize), 1.0);

    float screenPxDistance = screenPxRange * sd;
    float alpha = clamp(screenPxDistance + 0.5, 0.0, 1.0);

    vec4 col = vec4(vertexColor.rgb, vertexColor.a * alpha) * ColorModulator;
    if (col.a <= 0.002) {
        discard;
    }
    fragColor = col;
}
