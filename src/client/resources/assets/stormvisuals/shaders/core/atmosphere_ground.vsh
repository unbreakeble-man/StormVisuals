#version 330

layout(std140) uniform Projection {
    mat4 ProjMat;
};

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

layout(std140) uniform Trails {
    vec4 TrailPos[64];    // xyz = trailWorld - meshOrigin, w = ageSeconds
    vec4 TrailMeta[64];   // x = dirX, y = dirZ, z = scale, w = strength
};

in vec3 Position; // origin-relative position
in vec2 UV0;      // local block UV (for subtle edge taper on slabs/stairs)
in vec4 Color;    // x = smoothWetness, y = affinity, z = smoothSkyLight, w = smoothBlockLight

out vec3 vLocalPos;
out vec3 vRelPos;
out vec3 vWorldPos;
out vec4 vData;
out vec4 vClipPos;
out float vSnowLift;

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

float snowDriftWave(vec2 wp) {
    float n1 = vnoise(wp * 0.24 + vec2(4.1, 9.2));
    float n2 = vnoise(wp * 0.62 - vec2(7.3, 2.8));
    return n1 * 0.68 + n2 * 0.32;
}

void main() {
    vec3 localPos = Position;
    vec3 worldPos = Position + OriginMod.xyz;
    float snowLift = 0.0;

    // In Snow style: physically sculpt rolling 3D snowdrifts AND squash them down along player trails!
    if (Params1.z >= 0.5) {
        vec3 baseRel = localPos + OriginMinusCam.xyz;
        float dist = length(baseRel);
        float maxR = max(Params1.y, 4.0);
        float distFade = 1.0 - smoothstep(maxR * 0.62, maxR, dist);

        float cov = Params0.x * Color.x * Color.y * WeatherTint.a * distFade;
        float drift = snowDriftWave(worldPos.xz);
        // Natural undulating snowdrifts ("сугробы") up to ~0.24 blocks high
        float rawH = cov * (0.025 + pow(drift, 1.35) * 0.22);

        // Real-time 3D vertex trampling ("притаптывание") from player footsteps!
        float trample = 0.0;
        int tCount = int(ProjInfo.z + 0.5);
        if (ProjInfo.w > 0.5 && tCount > 0) {
            for (int i = 0; i < 64; i++) {
                if (i >= tCount) break;
                vec4 tp = TrailPos[i];
                vec3 d = localPos - tp.xyz;
                if (abs(d.y) > 0.75) continue;
                float r2 = dot(d.xz, d.xz);
                if (r2 > 0.64) continue;

                vec4 tm = TrailMeta[i];
                float lifeFade = 1.0 - smoothstep(14.0, 24.0, tp.w);
                float rad = 0.34 * tm.z;
                float press = smoothstep(rad, rad * 0.22, sqrt(r2)) * lifeFade * min(tm.w, 1.4);
                trample = max(trample, press);
            }
        }

        // Squash lifted snowdrift smoothly down toward ground when stepped on
        snowLift = max(0.003, rawH * (1.0 - trample * 0.88));
        localPos.y += snowLift;
        worldPos.y += snowLift;
    }

    vec3 relPos = localPos + OriginMinusCam.xyz;
    vec4 clip = ProjMat * ViewRotMat * vec4(relPos, 1.0);
    gl_Position = clip;
    vLocalPos = localPos;
    vRelPos = relPos;
    vWorldPos = worldPos;
    vData = Color;
    vClipPos = clip;
    vSnowLift = snowLift;
}
