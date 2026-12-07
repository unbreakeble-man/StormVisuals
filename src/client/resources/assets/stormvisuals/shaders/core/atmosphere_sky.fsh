#version 330

layout(std140) uniform Atmosphere {
    mat4 ViewRotMat;
    mat4 InvViewRotMat;
    vec4 OriginMinusCam;  // xyz = origin - camPos, w = timeSeconds
    vec4 OriginMod;       // xyz = originMod4096, w = weatherIntensity
    vec4 Params0;         // x = coverage, y = reflections, z = windX, w = windZ
    vec4 Params1;         // x = ripplesOn, y = radius, z = styleMode (0=Rain, 1=Snow), w = sunIntensity
    vec4 SkyColor;        // rgb = sky color, a = skyMoodStrength
    vec4 SunDir;          // xyz = keyLightDir, w = dayFactor
    vec4 WeatherTint;     // rgb = tint, a = globalFade
    vec4 FogColor;        // rgb = fog color, a = fogEnd
    vec4 ProjInfo;        // x = invProjM00, y = invProjM11, z = trailCount, w = footprintsOn
};

in vec2 vNdc;
out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x),
        mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x),
        u.y
    );
}

float fbm4(vec2 p) {
    float v = 0.0;
    float amp = 0.52;
    mat2 rot = mat2(0.80, -0.60, 0.60, 0.80);
    for (int i = 0; i < 4; i++) {
        v += amp * vnoise(p);
        p = rot * p * 2.02 + vec2(11.3, 5.7);
        amp *= 0.48;
    }
    return v;
}

void main() {
    float fade = WeatherTint.a * SkyColor.a;
    if (fade <= 0.004) {
        discard;
    }

    // Reconstruct exact 3D world-space sky view ray
    vec3 viewRay = normalize(vec3(vNdc.x * ProjInfo.x, vNdc.y * ProjInfo.y, -1.0));
    vec3 ray = normalize((InvViewRotMat * vec4(viewRay, 0.0)).xyz);

    float time = OriginMinusCam.w;
    float isSnow = Params1.z;
    float day = SunDir.w;
    float up = clamp(ray.y, 0.0, 1.0);
    vec2 windDrift = vec2(Params0.z + 0.18, Params0.w + 0.09) * time * 0.045;

    // Project onto curved sky dome for volumetric-looking drifting clouds
    vec2 domeUV = ray.xz / max(up + 0.24, 0.24) * 1.15;

    float cBase = fbm4(domeUV * 1.25 - windDrift);
    float cDetail = fbm4(domeUV * 2.75 - windDrift * 1.6 + vec2(cBase * 0.45, -cBase * 0.35));
    float cloudDensity = smoothstep(0.28, 0.82, cBase * 0.62 + cDetail * 0.38);

    // Subtle soft sun/moon break through overcast clouds
    float sunDot = max(dot(ray, normalize(SunDir.xyz)), 0.0);
    float silverLining = pow(sunDot, 10.0) * (1.0 - cloudDensity * 0.55) * Params1.w;

    vec3 skyRgb;
    float skyAlpha;

    if (isSnow < 0.5) {
        // ---- RAIN STORM SKY: deep dramatic slate-blue storm clouds + misty horizon ----
        vec3 stormHorizon = mix(vec3(0.08, 0.10, 0.14), vec3(0.36, 0.42, 0.50), day);
        vec3 stormZenith  = mix(vec3(0.04, 0.05, 0.08), vec3(0.18, 0.23, 0.31), day);
        vec3 cloudDark    = mix(vec3(0.05, 0.06, 0.09), vec3(0.20, 0.24, 0.30), day);
        vec3 cloudLight   = mix(vec3(0.14, 0.17, 0.23), vec3(0.56, 0.62, 0.70), day);

        skyRgb = mix(stormHorizon, stormZenith, pow(up, 0.58));

        // Layered storm clouds with soft sunlit/moonlit undersides
        float cloudFade = smoothstep(-0.04, 0.14, ray.y);
        vec3 cloudCol = mix(cloudLight, cloudDark, smoothstep(0.32, 0.78, cBase));
        cloudCol += mix(vec3(0.30, 0.38, 0.54), vec3(0.85, 0.88, 0.92), day) * silverLining * 0.38;
        skyRgb = mix(skyRgb, cloudCol, cloudDensity * cloudFade * 0.88);

        // Distant rain-shaft curtains near the horizon
        float az = atan(ray.z, ray.x);
        float shafts = vnoise(vec2(az * 7.5 + time * 0.04, ray.y * 2.0)) * smoothstep(0.34, 0.0, ray.y) * smoothstep(-0.18, 0.02, ray.y);
        skyRgb = mix(skyRgb, stormHorizon * 0.86, shafts * 0.45);

        skyAlpha = clamp(0.82 * fade, 0.0, 0.88);
    } else {
        // ---- WINTER SNOW SKY: luminous frosty pale-blue overcast + cozy winter glow ----
        vec3 winterHorizon = mix(vec3(0.12, 0.16, 0.24), vec3(0.76, 0.82, 0.89), day);
        vec3 winterZenith  = mix(vec3(0.06, 0.09, 0.16), vec3(0.52, 0.62, 0.75), day);
        vec3 cloudSoft     = mix(vec3(0.16, 0.21, 0.30), vec3(0.88, 0.92, 0.97), day);
        vec3 cloudShade    = mix(vec3(0.09, 0.12, 0.19), vec3(0.64, 0.72, 0.82), day);

        skyRgb = mix(winterHorizon, winterZenith, pow(up, 0.55));
        float cloudFade = smoothstep(-0.05, 0.16, ray.y);
        vec3 cloudCol = mix(cloudSoft, cloudShade, smoothstep(0.35, 0.80, cBase));
        cloudCol += mix(vec3(0.38, 0.48, 0.68), vec3(1.0, 0.98, 0.95), day) * silverLining * 0.32;
        skyRgb = mix(skyRgb, cloudCol, cloudDensity * cloudFade * 0.78);

        // Soft snowy horizon mist glow
        float mist = smoothstep(0.28, -0.05, ray.y);
        skyRgb = mix(skyRgb, winterHorizon, mist * 0.55);

        skyAlpha = clamp(0.76 * fade, 0.0, 0.82);
    }

    fragColor = vec4(skyRgb, skyAlpha);
}
