#version 330

uniform sampler2D Sampler0;

in vec2 vTexCoord;

out vec4 fragColor;

vec3 sampleSource(vec2 uv, float texelHeight) {
#ifdef BLUR_VERTICAL
    return texture(Sampler0, uv).rgb;
#else
    // Cover four source rows while reducing the framebuffer to quarter resolution.
    vec2 dy = vec2(0.0, texelHeight);
    return 0.5 * (texture(Sampler0, uv - dy).rgb + texture(Sampler0, uv + dy).rgb);
#endif
}

void main() {
    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));

#ifdef BLUR_VERTICAL
    vec2 dir = vec2(0.0, texel.y);
#else
    vec2 dir = vec2(texel.x * 3.4, 0.0);
#endif

    vec3 sum = sampleSource(vTexCoord, texel.y) * 0.19648255;

    vec2 o1 = dir * 1.4117647;
    vec2 o2 = dir * 3.2941176;
    vec2 o3 = dir * 5.1764705;

    sum += sampleSource(vTexCoord + o1, texel.y) * 0.29690696;
    sum += sampleSource(vTexCoord - o1, texel.y) * 0.29690696;
    sum += sampleSource(vTexCoord + o2, texel.y) * 0.09447039;
    sum += sampleSource(vTexCoord - o2, texel.y) * 0.09447039;
    sum += sampleSource(vTexCoord + o3, texel.y) * 0.01038136;
    sum += sampleSource(vTexCoord - o3, texel.y) * 0.01038136;

    fragColor = vec4(sum, 1.0);
}
