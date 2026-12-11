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
in vec2 UV0;      // local block UV (UV0.x < -0.5 marks pinned bottom of snowdrift skirt)
in vec4 Color;    // x = smoothWetness (>1.0 encodes wall snowdrift banking), y = affinity, z = smoothSkyLight, w = smoothBlockLight

out vec3 vLocalPos;
out vec3 vRelPos;
out vec3 vWorldPos;
out vec4 vData;
out vec4 vClipPos;
out float vSnowLift;
out float vSkirt;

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

// Sculpted wind-blown snowdrift mounds + rolling dune ridges ("сугробы")
// Kept identical to atmosphere_ground.fsh so 3D geometry & lighting match 100%!
float snowDriftShape(vec2 wp) {
    vec2 warp = vec2(
        vnoise(wp * 0.16 + vec2(3.1, 7.4)),
        vnoise(wp * 0.16 + vec2(11.7, 2.3))
    ) - 0.5;
    vec2 p = wp + warp * 1.9;

    float mound1 = vnoise(p * 0.22 + vec2(4.1, 9.2));
    float mound2 = vnoise(p * 0.44 - vec2(7.3, 2.8));
    float baseMound = mound1 * 0.66 + mound2 * 0.34;
    float bank = smoothstep(0.24, 0.84, baseMound);
    bank = bank * bank * (3.0 - 2.0 * bank);

    float dunePhase = dot(p, vec2(0.58, 0.36)) + vnoise(p * 0.28) * 1.6;
    float dune = pow(0.5 + 0.5 * sin(dunePhase), 1.8) * 0.22 * smoothstep(0.18, 0.62, baseMound);
    float detail = vnoise(wp * 0.85 + vec2(1.9, 5.4)) * 0.08;

    return clamp(bank * 0.82 + dune + detail, 0.0, 1.12);
}

void main() {
    vec3 baseLocal = Position;
    vec3 localPos = Position;
    vec3 worldPos = Position + OriginMod.xyz;
    float snowLift = 0.0;
    float skirtBottom = (UV0.x < -0.5) ? 1.0 : 0.0;

    // In Snow style: physically sculpt rolling 3D snowdrifts AND press square trails into them!
    // Color.x = edge-tapered drift support (0 at block drop-offs so edges hug the block with ZERO floating sheets!)
    if (Params1.z >= 0.5 && skirtBottom < 0.5) {
        vec3 baseRel = localPos + OriginMinusCam.xyz;
        float dist = length(baseRel);
        float maxR = max(Params1.y, 4.0);
        float distFade = 1.0 - smoothstep(maxR * 0.64, maxR, dist);

        float edgeSupport = clamp(Color.x, 0.0, 1.0);
        float wallBank = max(0.0, Color.x - 1.0);
        // Smooth edge taper: 0 at drop-off rim -> full plump drift inside flat terrain
        float liftWeight = edgeSupport * edgeSupport * (3.0 - 2.0 * edgeSupport);
        float cov = Params0.x * Color.y * WeatherTint.a * distFade;

        float drift = snowDriftShape(worldPos.xz);
        // Natural pillowy 3D snowdrifts (~0.02..0.34 blocks on open ground, up to ~0.46 banked against walls)
        float rawH = cov * liftWeight * (0.02 + drift * 0.32) + cov * wallBank * (0.24 + drift * 0.16);

        // Real-time 3D vertex trampling with square Minecraft footprint shape
        float trample = 0.0;
        int tCount = int(ProjInfo.z + 0.5);
        if (ProjInfo.w > 0.5 && tCount > 0) {
            for (int i = 0; i < 64; i++) {
                if (i >= tCount) break;
                vec4 tp = TrailPos[i];
                vec3 d = baseLocal - tp.xyz;
                if (abs(d.y) > 0.95) continue;
                float r2 = dot(d.xz, d.xz);
                if (r2 > 0.72) continue;

                vec4 tm = TrailMeta[i];
                float lifeFade = 1.0 - smoothstep(16.0, 28.0, tp.w);
                if (lifeFade <= 0.01) continue;

                vec2 right = vec2(-tm.y, tm.x);
                vec2 q = vec2(dot(d.xz, right), dot(d.xz, tm.xy));
                vec2 halfExt = vec2(0.145, 0.155) * tm.z * (tm.w > 1.5 ? 1.12 : 1.0);
                vec2 bd = abs(q) - halfExt;
                float boxDist = length(max(bd, 0.0)) + min(max(bd.x, bd.y), 0.0);

                float press = smoothstep(0.16, -0.02, boxDist) * lifeFade * min(tm.w, 1.35);
                trample = max(trample, press);
            }
        }

        // Press deep snowdrift down toward the ground where player stepped
        snowLift = max(0.004, rawH * (1.0 - clamp(trample, 0.0, 1.0) * 0.90));
        localPos.y += snowLift;
        worldPos.y += snowLift;
    }

    vec3 relPos = localPos + OriginMinusCam.xyz;
    vec4 clip = ProjMat * ViewRotMat * vec4(relPos, 1.0);
    gl_Position = clip;
    vLocalPos = baseLocal;
    vRelPos = relPos;
    vWorldPos = worldPos;
    vData = Color;
    vClipPos = clip;
    vSnowLift = snowLift;
    vSkirt = skirtBottom;
}
