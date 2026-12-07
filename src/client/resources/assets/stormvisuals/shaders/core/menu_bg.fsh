#version 330

in vec2 vUV;
flat in vec2 vMouse;
flat in float vTime;

out vec4 fragColor;

// True C2-continuous 2D Simplex Noise
vec3 mod289(vec3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec2 mod289(vec2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec3 permute(vec3 x) { return mod289(((x * 34.0) + 1.0) * x); }

float snoise(vec2 v) {
    const vec4 C = vec4(
         0.211324865405187,
         0.366025403784439,
        -0.577350269189626,
         0.024390243902439
    );
    vec2 i  = floor(v + dot(v, C.yy));
    vec2 x0 = v - i + dot(i, C.xx);

    vec2 i1 = (x0.x > x0.y) ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    vec4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;

    i = mod289(i);
    vec3 p = permute(permute(i.y + vec3(0.0, i1.y, 1.0)) + i.x + vec3(0.0, i1.x, 1.0));

    vec3 m = max(0.5 - vec3(dot(x0, x0), dot(x12.xy, x12.xy), dot(x12.zw, x12.zw)), 0.0);
    m = m * m;
    m = m * m;

    vec3 x = 2.0 * fract(p * C.www) - 1.0;
    vec3 h = abs(x) - 0.5;
    vec3 ox = floor(x + 0.5);
    vec3 a0 = x - ox;

    m *= 1.79284291400159 - 0.85373472095314 * (a0 * a0 + h * h);

    vec3 g;
    g.x  = a0.x  * x0.x  + h.x  * x0.y;
    g.yz = a0.yz * x12.xz + h.yz * x12.yw;
    return 130.0 * dot(m, g);
}

// Smooth flowing silk-wave elevation field for crisp topographic contour lines
float field(vec2 p, float t) {
    vec2 q = vec2(
        snoise(p * 0.62 + vec2(t * 0.052, -t * 0.030)),
        snoise(p * 0.62 + vec2(-t * 0.040 + 4.1, t * 0.034 + 2.7))
    );
    float n1 = snoise(p * 0.90 + q * 0.70 + vec2(t * 0.025, t * 0.016));
    float n2 = snoise(p * 1.75 - q * 0.40 + vec2(-t * 0.020, t * 0.028));
    return n1 * 0.68 + n2 * 0.32;
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

void main() {
    float t = vTime;
    vec2 uv01 = vec2(vUV.x / 1.777, vUV.y);
    vec2 mouseUV = vec2(vMouse.x * 1.777, vMouse.y);

    // 1. Lighter neutral architectural graphite base (matches ClickGUI cleanly)
    vec3 colTop = vec3(0.118, 0.126, 0.145);
    vec3 colBot = vec3(0.074, 0.080, 0.094);
    vec3 col = mix(colTop, colBot, smoothstep(0.0, 1.0, vUV.y));

    // Bright studio halo behind center
    vec2 spotP = (uv01 - vec2(0.5, 0.42)) * vec2(1.02, 1.22);
    float spot = exp(-dot(spotP, spotP) * 1.25);
    col += vec3(0.095, 0.104, 0.122) * spot;

    // 2. Smooth flowing satin silk waves
    vec2 p = vUV * 1.12 + (vMouse - 0.5) * 0.10;
    float h = field(p, t);
    float hx = field(p + vec2(0.028, 0.0), t);
    float hy = field(p + vec2(0.0, 0.028), t);

    vec3 normal = normalize(vec3((h - hx) * 5.0, (h - hy) * 5.0, 1.0));
    vec3 lightDir = normalize(vec3(-0.35 + (vMouse.x - 0.5) * 0.45, -0.50 + (vMouse.y - 0.5) * 0.35, 0.72));
    float spec = pow(max(dot(normal, lightDir), 0.0), 4.2);
    float silkBand = smoothstep(-0.42, 0.55, h);

    col += vec3(0.072, 0.079, 0.094) * silkBand;
    col += vec3(0.165, 0.180, 0.210) * spec * 0.95;

    // 3. Crisp anti-aliased topographic contour lines (bright & clean, zero dots!)
    float contourFreq = 7.2;
    float cVal = h * contourFreq;
    float cDist = abs(fract(cVal - 0.5) - 0.5) / max(fwidth(cVal), 0.001);
    float contourLine = 1.0 - smoothstep(0.0, 1.45, cDist);

    float majorVal = h * (contourFreq / 3.0);
    float majorDist = abs(fract(majorVal - 0.5) - 0.5) / max(fwidth(majorVal), 0.001);
    float majorLine = 1.0 - smoothstep(0.0, 1.55, majorDist);

    float mouseDist = length(vUV - mouseUV);
    float mouseGlow = exp(-mouseDist * mouseDist * 3.0);

    float lineStrength = (contourLine * 0.105 + majorLine * 0.140) * (0.80 + 1.25 * mouseGlow);
    col += vec3(0.82, 0.86, 0.94) * lineStrength;

    // Soft interactive cursor spotlight
    col += vec3(0.065, 0.072, 0.088) * mouseGlow;

    // 4. Gentle vignette + anti-banding dither
    vec2 vigP = (uv01 - 0.5) * 2.0;
    float vig = 1.0 - dot(vigP, vigP) * 0.14;
    col *= clamp(vig, 0.76, 1.0);

    float dither = (hash12(gl_FragCoord.xy + fract(t)) - 0.5) * (1.5 / 255.0);
    col = clamp(col + dither, 0.0, 1.0);

    fragColor = vec4(col, 1.0);
}
