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

// Trig-free gradient lookup matching main_menu_smoke.fsh for exact live backdrop blur
vec2 smokeGrad2(ivec2 cell) {
    uint h = uint(cell.x) * 374761393u + uint(cell.y) * 668265263u;
    h = (h ^ (h >> 13u)) * 1274126177u;
    h = h ^ (h >> 16u);
    const vec2 G[8] = vec2[8](
        vec2( 1.0,  0.0), vec2(-1.0,  0.0),
        vec2( 0.0,  1.0), vec2( 0.0, -1.0),
        vec2( 0.70710678,  0.70710678), vec2(-0.70710678,  0.70710678),
        vec2( 0.70710678, -0.70710678), vec2(-0.70710678, -0.70710678)
    );
    return G[h & 7u];
}

float smokeGnoise(vec2 p, int maskX) {
    vec2 fl = floor(p);
    ivec2 i = ivec2(fl);
    vec2 f = p - fl;
    vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    int x0 = i.x & maskX;
    int x1 = (i.x + 1) & maskX;
    float n00 = dot(smokeGrad2(ivec2(x0, i.y)),     f - vec2(0.0, 0.0));
    float n10 = dot(smokeGrad2(ivec2(x1, i.y)),     f - vec2(1.0, 0.0));
    float n01 = dot(smokeGrad2(ivec2(x0, i.y + 1)), f - vec2(0.0, 1.0));
    float n11 = dot(smokeGrad2(ivec2(x1, i.y + 1)), f - vec2(1.0, 1.0));
    return mix(mix(n00, n10, u.x), mix(n01, n11, u.x), u.y) * 0.70710678 + 0.5;
}

// Low-pass filtered sample of main_menu_smoke (simulates smooth ~28px frosted Gaussian blur)
vec3 evalBlurredMenuSmoke(vec2 uv, float phase) {
    vec2 uvc = clamp(uv, 0.0, 1.0);
    vec2 p = vec2((uvc.x - 0.5) * 1.78, uvc.y - 0.5);
    float driftSlow = 8.0 * phase;
    float driftMid  = 16.0 * phase;

    vec2 warpP = vec2(p.x * 1.05 - driftSlow, p.y * 1.38 + 2.5);
    vec2 warp = vec2(
        smokeGnoise(warpP, 7) - 0.5,
        smokeGnoise(warpP + vec2(3.0, 6.8), 7) - 0.5
    ) * vec2(0.42, 0.30);

    // 5-tap wide Gaussian kernel over the low-frequency smoke bands
    vec2 base1 = vec2(p.x * 1.45 - driftSlow, p.y * 1.92 + 4.0) + warp;
    float s1 = (
        smokeGnoise(base1, 7) * 0.36 +
        smokeGnoise(base1 + vec2( 0.16,  0.14), 7) * 0.16 +
        smokeGnoise(base1 + vec2(-0.16,  0.14), 7) * 0.16 +
        smokeGnoise(base1 + vec2( 0.16, -0.14), 7) * 0.16 +
        smokeGnoise(base1 + vec2(-0.16, -0.14), 7) * 0.16
    );
    vec2 base2 = vec2(p.x * 2.15 - driftMid, p.y * 2.65 + 15.3) + warp * 0.55;
    float s2 = smokeGnoise(base2, 15);

    float cloudMain = smoothstep(0.24, 0.80, s1);
    float cloudDet  = smoothstep(0.28, 0.82, s2);
    float smoke = clamp(cloudMain * 0.72 + cloudDet * 0.32 + cloudMain * cloudDet * 0.18, 0.0, 1.0);

    float visibility = mix(0.32, 0.96, pow(uvc.y, 1.20));
    vec3 col = mix(vec3(0.004, 0.010, 0.030), vec3(0.009, 0.022, 0.064), uvc.y);

    vec3 deepBlue   = vec3(0.014, 0.046, 0.195);
    vec3 richBlue   = vec3(0.030, 0.108, 0.415);
    vec3 brightBlue = vec3(0.064, 0.205, 0.640);

    vec3 smokeCol = mix(deepBlue, richBlue, smoothstep(0.08, 0.62, smoke * mix(0.64, 1.05, uvc.y)));
    smokeCol = mix(smokeCol, brightBlue, smoothstep(0.42, 0.94, smoke) * smoothstep(0.20, 1.0, uvc.y));

    col += smokeCol * smoke * visibility * 0.98;
    // Balanced frosted lift — slightly brighter than dark mode without washing out
    return clamp(col * 1.18 + vec3(0.008, 0.018, 0.048), 0.0, 1.0);
}

void main() {
    vec4 meta  = texelFetch(Sampler1, ivec2(0, vShapeIndex), 0);
    vec4 radii = texelFetch(Sampler1, ivec2(1, vShapeIndex), 0);
    vec4 tint  = texelFetch(Sampler1, ivec2(2, vShapeIndex), 0);

    vec2 size = max(meta.xy, vec2(1.0));
    vec2 halfSize = size * 0.5;
    vec2 p = vLocalPos - halfSize;

    float d;
    if (meta.z > 1.5 && meta.z < 3.5) {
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
    if (meta.z > 3.5) {
        // Mode 4.0: Live frosted Gaussian blur of the main menu smoke backdrop
        vec4 uvRect = texelFetch(Sampler1, ivec2(3, vShapeIndex), 0);
        vec2 localUV = clamp(vLocalPos / size, vec2(0.0), vec2(1.0));
        vec2 menuUV = uvRect.xy + localUV * uvRect.zw;
        vec3 blurred = evalBlurredMenuSmoke(menuUV, meta.w);
        vec3 mixed = mix(blurred, tint.rgb, tint.a);
        outCol = vec4(mixed, mask * vGlobalAlpha) * ColorModulator;
    } else if (meta.z > 2.5) {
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
