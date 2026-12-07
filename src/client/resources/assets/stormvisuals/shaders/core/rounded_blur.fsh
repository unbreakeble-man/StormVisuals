#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0; // Blurred world framebuffer texture
uniform sampler2D Sampler1; // ShapeDataAtlas RGBA32F

in vec2 vLocalPos;
in vec2 vScreenUV;
flat in int vShapeIndex;
flat in float vGlobalAlpha;

out vec4 fragColor;

float sdRoundedRect(vec2 p, vec2 halfSize, vec4 radii) {
    vec2 topOrBottom = (p.y < 0.0) ? radii.xy : radii.wz;
    float r = (p.x < 0.0) ? topOrBottom.x : topOrBottom.y;
    r = clamp(r, 0.0, min(halfSize.x, halfSize.y));
    vec2 q = abs(p) - halfSize + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

void main() {
    vec4 meta  = texelFetch(Sampler1, ivec2(0, vShapeIndex), 0);
    vec4 radii = texelFetch(Sampler1, ivec2(1, vShapeIndex), 0);
    vec4 tint  = texelFetch(Sampler1, ivec2(2, vShapeIndex), 0);

    vec2 size = max(meta.xy, vec2(1.0));
    vec2 halfSize = size * 0.5;
    vec2 p = vLocalPos - halfSize;

    float d;
    if (meta.z > 1.5) {
        // Mode 2.0 (blur) / 3.0 (solid): SDF smooth-union metaball bridge between two rounded rects
        vec4 aRect = radii;
        vec4 bRect = texelFetch(Sampler1, ivec2(3, vShapeIndex), 0);
        vec4 rAB   = texelFetch(Sampler1, ivec2(4, vShapeIndex), 0);
        float dA = sdRoundedRect(vLocalPos - aRect.xy, aRect.zw, vec4(rAB.x));
        float dB = sdRoundedRect(vLocalPos - bRect.xy, bRect.zw, vec4(rAB.y));
        float dMin = min(dA, dB);
        float k = max(meta.w, 0.001);
        float h = max(k - abs(dA - dB), 0.0) / k;
        d = dMin - h * h * k * 0.25;
    } else {
        d = sdRoundedRect(p, halfSize, radii);
    }

    float aa = max(fwidth(d) * 0.65, 0.35);
    float mask = 1.0 - smoothstep(-aa, aa, d);
    if (mask <= 0.002) {
        discard;
    }

    vec4 outCol;
    if (meta.z > 2.5) {
        outCol = vec4(tint.rgb, tint.a * mask * vGlobalAlpha) * ColorModulator;
    } else if (meta.z > 0.5 && meta.z < 1.5) {
        vec4 uvRect = texelFetch(Sampler1, ivec2(3, vShapeIndex), 0);
        vec2 localUV = clamp(vLocalPos / size, vec2(0.0), vec2(1.0));
        vec2 texUV = mix(uvRect.xy, uvRect.zw, localUV);
        vec4 sampled = texture(Sampler0, texUV);
        outCol = vec4(sampled.rgb * tint.rgb, sampled.a * tint.a * mask * vGlobalAlpha) * ColorModulator;
    } else {
        vec3 blurred = texture(Sampler0, clamp(vScreenUV, vec2(0.001), vec2(0.999))).rgb;
        vec3 mixed = mix(blurred, tint.rgb, tint.a);
        outCol = vec4(mixed, mask * vGlobalAlpha) * ColorModulator;
    }
    if (outCol.a <= 0.002) {
        discard;
    }
    fragColor = outCol;
}
