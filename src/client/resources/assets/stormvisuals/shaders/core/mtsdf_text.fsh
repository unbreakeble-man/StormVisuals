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

    // Quicksand and Nunito share a 6-texel range at 48 texels per em.
    vec2 atlasPos = texCoord0 * vec2(textureSize(Sampler0, 0));
    vec2 dx = dFdx(atlasPos);
    vec2 dy = dFdy(atlasPos);
    vec2 texelsPerPixel = vec2(length(vec2(dx.x, dy.x)), length(vec2(dx.y, dy.y)));
    float screenPxRange = 3.0 * dot(vec2(1.0), 1.0 / max(texelsPerPixel, vec2(1e-4)));

    // Give fine stems more contrast at small physical sizes, then restore the full AA ramp.
    float smallText = 1.0 - smoothstep(1.5, 3.0, screenPxRange);
    float edgeWidth = mix(1.0, 0.80, smallText);
    float inkGain = 0.06 * smallText;
    float screenPxDistance = max(screenPxRange, 1.0) * sd;
    float alpha = clamp((screenPxDistance + inkGain) / edgeWidth + 0.5, 0.0, 1.0);

    vec4 col = vec4(vertexColor.rgb, vertexColor.a * alpha) * ColorModulator;
    if (col.a <= 0.002) {
        discard;
    }
    fragColor = col;
}
