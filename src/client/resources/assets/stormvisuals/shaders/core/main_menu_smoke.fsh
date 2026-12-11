#version 330

in vec2 vUV;
flat in float vTime;

out vec4 fragColor;

float hash21(vec2 p) {
    vec3 q = fract(p.xyx * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

// Fast trig-free unit gradient lookup (8 directions, zero sin/cos, Vulkan/OpenGL safe)
vec2 grad2(ivec2 cell) {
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

// Smooth C2 quintic Perlin gradient noise, tileable along X (period = maskX + 1)
float gnoise(vec2 p, int maskX) {
    vec2 fl = floor(p);
    ivec2 i = ivec2(fl);
    vec2 f = p - fl;
    vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);

    int x0 = i.x & maskX;
    int x1 = (i.x + 1) & maskX;

    float n00 = dot(grad2(ivec2(x0, i.y)),     f - vec2(0.0, 0.0));
    float n10 = dot(grad2(ivec2(x1, i.y)),     f - vec2(1.0, 0.0));
    float n01 = dot(grad2(ivec2(x0, i.y + 1)), f - vec2(0.0, 1.0));
    float n11 = dot(grad2(ivec2(x1, i.y + 1)), f - vec2(1.0, 1.0));

    float nx0 = mix(n00, n10, u.x);
    float nx1 = mix(n01, n11, u.x);
    return mix(nx0, nx1, u.y) * 0.70710678 + 0.5;
}

// Fast 4-octave Perlin fBM (smooth natural smoke clouds, zero grid artifacts)
float fbm4(vec2 p, int maskX) {
    float sum = 0.0;
    float amp = 0.52;
    float norm = 0.0;
    for (int i = 0; i < 4; i++) {
        sum += amp * gnoise(p, maskX);
        norm += amp;
        p = p * 2.0 + vec2(7.0, 13.7);
        maskX = (maskX << 1) | 1;
        amp *= 0.52;
    }
    return sum / norm;
}

void main() {
    vec2 uv = clamp(vUV, 0.0, 1.0);
    float phase = vTime * (120.0 / 65536.0); // Seamless [0..1) over slow 240s loop

    vec2 p = vec2((uv.x - 0.5) * 1.78, uv.y - 0.5);

    // 1. Slightly lighter deep royal-navy backdrop
    vec3 col = mix(vec3(0.004, 0.010, 0.030), vec3(0.009, 0.022, 0.064), uv.y);

    // Slow, smooth rightward drift (seamless on periods 8 & 16)
    float driftSlow = 8.0 * phase;
    float driftMid  = 16.0 * phase;

    // Lightweight 1-octave organic warp (2 taps instead of 8)
    vec2 warpP = vec2(p.x * 1.05 - driftSlow, p.y * 1.38 + 2.5);
    vec2 warp = vec2(
        gnoise(warpP, 7) - 0.5,
        gnoise(warpP + vec2(3.0, 6.8), 7) - 0.5
    ) * vec2(0.52, 0.38);

    // 2. Main 4-octave Perlin smoke clouds + light 2-octave foreground parallax layer (8 taps total!)
    vec2 pLayer1 = vec2(p.x * 1.45 - driftSlow, p.y * 1.92 + 4.0) + warp;
    float s1 = fbm4(pLayer1, 7);

    vec2 pLayer2 = vec2(p.x * 2.15 - driftMid, p.y * 2.65 + 15.3) + warp * 0.6;
    float s2 = gnoise(pLayer2, 15) * 0.65 + gnoise(pLayer2 * 2.0 + vec2(5.0, 11.3), 31) * 0.35;

    float cloudMain   = smoothstep(0.28, 0.78, s1);
    float cloudDetail = smoothstep(0.30, 0.80, s2);
    float smoke = clamp(cloudMain * 0.68 + cloudDetail * 0.38 + cloudMain * cloudDetail * 0.24, 0.0, 1.0);

    // 3. Full-screen smoke: slightly brighter overall, darker near top and clearly visible below
    float visibility = mix(0.32, 0.96, pow(uv.y, 1.20));

    // 4. Pure saturated royal/cobalt blue (zero cyan/sky-blue, zero gray)
    vec3 deepBlue   = vec3(0.011, 0.038, 0.168);
    vec3 richBlue   = vec3(0.024, 0.092, 0.368);
    vec3 brightBlue = vec3(0.052, 0.175, 0.585);

    vec3 smokeCol = mix(deepBlue, richBlue, smoothstep(0.08, 0.62, smoke * mix(0.64, 1.05, uv.y)));
    smokeCol = mix(smokeCol, brightBlue, smoothstep(0.44, 0.94, smoke) * smoothstep(0.20, 1.0, uv.y));

    col += smokeCol * smoke * visibility * 0.92;

    float dither = (hash21(floor(gl_FragCoord.xy)) - 0.5) / 255.0;
    fragColor = vec4(clamp(col + dither, 0.0, 1.0), 1.0);
}
