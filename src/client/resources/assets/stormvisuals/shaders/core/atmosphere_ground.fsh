#version 330

uniform sampler2D Sampler0;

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

in vec3 vLocalPos;
in vec3 vRelPos;
in vec3 vWorldPos;
in vec4 vData;        // x = smoothWetness (>1.0 = wall drift bank), y = affinity, z = smoothSkyLight, w = smoothBlockLight
in vec4 vClipPos;
in float vSnowLift;
in float vSkirt;

out vec4 fragColor;

// ---- Fast hash & noise ----
float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec2 hash22(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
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

float fbm3(vec2 p) {
    float v = 0.0;
    float amp = 0.54;
    mat2 rot = mat2(0.80, -0.60, 0.60, 0.80);
    for (int i = 0; i < 3; i++) {
        v += amp * vnoise(p);
        p = rot * p * 2.03 + vec2(13.7, 7.3);
        amp *= 0.48;
    }
    return v;
}

// ---- Optimized 2x2-neighborhood analytical raindrop ripples (2.25x faster than 3x3!) ----
vec3 computeFastRipples(vec2 xz, float time, float intensity) {
    if (intensity <= 0.01) {
        return vec3(0.0);
    }
    vec2 grad = vec2(0.0);
    float glint = 0.0;

    for (int layer = 0; layer < 2; layer++) {
        float scale = (layer == 0) ? 1.50 : 2.45;
        float speed = (layer == 0) ? 1.10 : 1.55;
        vec2 p = xz * scale + vec2(float(layer) * 19.3, float(layer) * 7.1);
        vec2 cell = floor(p - 0.5);
        vec2 local = p - cell;

        // Only 2x2 nearest cells needed when drop center stays within [0.22..0.78] + radius <= 0.46!
        for (int dy = 0; dy <= 1; dy++) {
            for (int dx = 0; dx <= 1; dx++) {
                vec2 nc = cell + vec2(float(dx), float(dy));
                vec2 rnd = hash22(nc + vec2(float(layer) * 41.7, 3.1));
                float cyc = time * speed * (0.76 + rnd.x * 0.48) + rnd.y;
                float t = fract(cyc);
                float epoch = floor(cyc);

                vec2 dropPos = vec2(float(dx), float(dy)) + (0.24 + 0.52 * hash22(nc * 1.37 + epoch * 7.13));
                vec2 diff = local - dropPos;
                float dist = length(diff);

                float maxR = 0.46;
                float radius = t * maxR;
                float delta = dist - radius;

                float lifeFade = (1.0 - t) * (1.0 - t) * smoothstep(0.0, 0.07, t);
                float env = exp(-delta * delta * 78.0) * lifeFade * smoothstep(maxR, maxR * 0.25, dist);
                float wave = sin(delta * 38.0);
                float dWave = cos(delta * 38.0) * env;

                vec2 dir = diff / max(dist, 0.0005);
                float w = (layer == 0) ? 0.20 : 0.13;
                grad += dir * dWave * w;
                glint += max(0.0, wave) * env * (layer == 0 ? 0.55 : 0.36);
            }
        }
    }

    return vec3(grad * intensity, clamp(glint * intensity, 0.0, 1.0));
}

// ---- Oriented Minecraft-style square footprint SDF in XZ plane ----
// Returns signed distance (< 0 inside square footprint) and analytical outward edge normal in gradWorld
float mcSquarePrintSdf(vec2 relXZ, vec2 fwd, float sc, bool stomp, out vec2 gradWorld) {
    vec2 right = vec2(-fwd.y, fwd.x);
    vec2 q = vec2(dot(relXZ, right), dot(relXZ, fwd));
    // Crisp square Minecraft player foot (~4x4 pixels = ~0.24x0.25 blocks)
    vec2 halfExt = vec2(0.115, 0.125) * sc * (stomp ? 1.12 : 1.0);
    vec2 d = abs(q) - halfExt;
    float outside = length(max(d, 0.0));
    float inside = min(max(d.x, d.y), 0.0);
    float sdf = outside + inside;

    vec2 sq = vec2(q.x >= 0.0 ? 1.0 : -1.0, q.y >= 0.0 ? 1.0 : -1.0);
    vec2 gLocal;
    if (d.x > 0.0 || d.y > 0.0) {
        vec2 m = max(d, 0.0);
        gLocal = (m / max(length(m), 0.0001)) * sq;
    } else {
        gLocal = (d.x > d.y) ? vec2(sq.x, 0.0) : vec2(0.0, sq.y);
    }
    gradWorld = right * gLocal.x + fwd * gLocal.y;
    return sdf;
}

// Sculpted wind-blown snowdrift mounds + rolling dune ridges (matches atmosphere_ground.vsh 100%)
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

// ---- Procedural overcast storm sky fallback (soft, non-blowing-out) ----
vec3 sampleStormSkyReflection(vec3 R, float time, float skyLight) {
    float up = clamp(R.y, 0.0, 1.0);
    float day = SunDir.w;
    vec3 horizonCol = mix(vec3(0.09, 0.11, 0.15), vec3(0.42, 0.48, 0.56), day);
    vec3 zenithCol  = mix(vec3(0.05, 0.07, 0.10), vec3(0.22, 0.28, 0.37), day);
    vec3 col = mix(horizonCol, zenithCol, pow(up, 0.55));

    vec2 cloudUV = R.xz / max(R.y + 0.22, 0.22) * 0.72 - vec2(Params0.z + 0.16, Params0.w + 0.08) * time * 0.03;
    float c1 = fbm3(cloudUV * 1.45);
    float cloudMask = smoothstep(0.32, 0.80, c1) * smoothstep(0.02, 0.22, up);
    vec3 cloudCol = mix(vec3(0.14, 0.17, 0.23), vec3(0.62, 0.68, 0.75), day);
    col = mix(col, cloudCol, cloudMask * 0.45);

    // Subtle soft sun/moon break (capped cleanly so it never blows out white!)
    float sunDot = max(dot(normalize(R), normalize(SunDir.xyz)), 0.0);
    vec3 sunCol = mix(vec3(0.55, 0.65, 0.85), vec3(0.95, 0.92, 0.86), day);
    col += sunCol * (pow(sunDot, 20.0) * 0.16 + pow(sunDot, 90.0) * 0.24) * Params1.w;

    return col * mix(0.26, 1.0, skyLight);
}

// ---- Clean, artifact-free Screen-Space Reflection with soft luminance cap ----
vec3 sampleCleanReflection(vec3 relPos, vec3 R, vec2 screenUV, float time, float skyLight, float roughness) {
    vec3 skyFallback = sampleStormSkyReflection(R, time, skyLight);

    vec3 targetRel = relPos + R * 9.5;
    vec4 clip = ProjMat * ViewRotMat * vec4(targetRel, 1.0);
    if (clip.w <= 0.15) {
        return skyFallback;
    }
    vec2 uv = (clip.xy / clip.w) * 0.5 + 0.5;

    // Smooth border & horizon guard so we never sample geometry below the puddle or off-screen
    vec2 edge = smoothstep(vec2(0.02), vec2(0.14), uv) * smoothstep(vec2(0.98), vec2(0.86), uv);
    float aboveGuard = smoothstep(screenUV.y + 0.015, screenUV.y + 0.09, uv.y);
    float valid = edge.x * edge.y * aboveGuard;
    if (valid <= 0.004) {
        return skyFallback;
    }

    float blur = mix(0.0018, 0.0055, roughness);
    vec3 ssr = texture(Sampler0, uv).rgb * 0.50
             + texture(Sampler0, clamp(uv + vec2(blur, blur * 0.6), 0.004, 0.996)).rgb * 0.25
             + texture(Sampler0, clamp(uv - vec2(blur, -blur * 0.6), 0.004, 0.996)).rgb * 0.25;

    // Soft-compress overly bright pixels (like white sun disc or white clouds) so puddles stay silky, never blown out!
    ssr = ssr / (vec3(1.0) + ssr * 0.35);
    ssr *= mix(0.30, 1.0, skyLight);

    return mix(skyFallback, ssr, valid * 0.68);
}

// Soft tone-mapping helper for crisp, non-blinding glints
vec3 softHighlight(vec3 c) {
    return c / (vec3(1.0) + c * 0.85);
}

void main() {
    float globalFade = WeatherTint.a;
    bool isSnowMode = (Params1.z >= 0.5);
    if (globalFade <= 0.004 || (!isSnowMode && vData.x <= 0.005) || (isSnowMode && vData.y <= 0.005)) {
        discard;
    }

    float dist = length(vRelPos);
    float maxRadius = max(Params1.y, 4.0);
    float distFade = 1.0 - smoothstep(maxRadius * 0.64, maxRadius, dist);
    if (distFade <= 0.004) {
        discard;
    }

    vec2 screenUV = (vClipPos.xy / max(vClipPos.w, 0.0001)) * 0.5 + 0.5;
    if (screenUV.x < 0.0 || screenUV.x > 1.0 || screenUV.y < 0.0 || screenUV.y > 1.0) {
        discard;
    }

    float time = OriginMinusCam.w;
    float coverage = Params0.x;
    float skyLight = clamp(vData.z, 0.0, 1.0);
    float blockLight = clamp(vData.w, 0.0, 1.0);
    float day = SunDir.w;
    vec3 V = normalize(-vRelPos);
    vec3 L = normalize(SunDir.xyz);
    vec2 wp = vWorldPos.xz;
    int tCount = int(ProjInfo.z + 0.5);
    bool doFootprints = (ProjInfo.w > 0.5 && tCount > 0);

    // =========================================================================
    // STYLE 1: SNOW — Sculpted 3D Snowdrifts ("Сугробы") + Square MC Footprints!
    // =========================================================================
    if (isSnowMode) {
        float edgeSupport = clamp(vData.x, 0.0, 1.0);
        float wallBank = max(0.0, vData.x - 1.0);
        float snowMaskBase = vData.y * coverage;

        // Exact same 3D snowdrift heightfield as vertex shader so lighting matches geometry 100%!
        float driftH = snowDriftShape(wp);
        float totalDepth = clamp(driftH * (0.45 + 0.55 * edgeSupport) + wallBank * 0.45, 0.0, 1.25);

        // Smooth snow coverage: solid on full blocks, light dusting on leaves/thin edges
        float snowCover = smoothstep(0.08, 0.34, snowMaskBase * (0.55 + 0.65 * totalDepth));
        if (snowCover <= 0.006) {
            discard;
        }

        // Expressive analytical slope normal of the 3D snowdrift so every mound has clear sunlit & shaded sides!
        float eps = 0.075;
        float hX = snowDriftShape(wp + vec2(eps, 0.0));
        float hZ = snowDriftShape(wp + vec2(0.0, eps));
        float slopeScale = (1.25 * coverage * (0.35 + 0.65 * edgeSupport) + wallBank * 0.45);
        vec2 slope = vec2(hX - driftH, hZ - driftH) / eps * slopeScale;

        // ---- Evaluate crisp square Minecraft-style footprints from Trails UBO! ----
        float cavity = 0.0;     // 1.0 inside pressed square footprint
        float rimBump = 0.0;    // subtle pushed-out snow rim around square edge
        vec2 printGrad = vec2(0.0);

        if (doFootprints) {
            for (int i = 0; i < 64; i++) {
                if (i >= tCount) break;
                vec4 tp = TrailPos[i];
                vec3 d = vLocalPos - tp.xyz;
                if (abs(d.y) > 0.95) continue;
                float r2 = dot(d.xz, d.xz);
                if (r2 > 0.56) continue;

                vec4 tm = TrailMeta[i];
                // Fresh snow gradually refills footprints over 16..28 seconds
                float refill = 1.0 - smoothstep(16.0, 28.0, tp.w);
                if (refill <= 0.01) continue;

                bool stomp = (tm.w > 1.5);
                vec2 edgeNormal;
                float sdf = mcSquarePrintSdf(d.xz, tm.xy, tm.z, stomp, edgeNormal);

                // Crisp square depression (sharp Minecraft edges, not blurry blobs!)
                float dep = smoothstep(0.016, -0.014, sdf) * refill * min(tm.w, 1.35);
                // Thin crisp displaced snow ridge right outside the square border
                float rim = exp(-pow((sdf - 0.026) * 32.0, 2.0)) * refill * 0.65;

                if (dep > 0.005 || rim > 0.005) {
                    // Square cavity wall tilts cleanly along the exact side normal of the square
                    float wallEdge = exp(-sdf * sdf * 1400.0) * refill;
                    printGrad += edgeNormal * (wallEdge * 1.45 - rim * 0.40);
                }

                cavity = max(cavity, clamp(dep, 0.0, 1.0));
                rimBump = max(rimBump, rim);
            }
        }

        // Subtle Minecraft 16x16 pixel snow grain + fine powder variation
        vec2 pxCoord = floor(wp * 16.0);
        float pxGrain = (hash12(pxCoord) - 0.5) * 0.065;
        float nMicro = vnoise(wp * 9.0);
        vec2 microN = (vec2(vnoise(wp * 12.0), vnoise(wp * 12.0 + 19.1)) - 0.5) * 0.12;
        vec3 N = normalize(vec3(-(slope.x + printGrad.x + microN.x), 1.0, -(slope.y + printGrad.y + microN.y)));

        // ---- Sculpted 3D Snowdrift Lighting (Never blown-out flat white!) ----
        // Use a slightly lower winter sun elevation so drift mounds always show crisp sunlit crests & cool blue shaded slopes!
        vec3 winterL = normalize(vec3(L.x + 0.35, clamp(L.y * 0.52, 0.26, 0.62), L.z + 0.25));
        float ndotl = clamp(dot(N, winterL) * 0.60 + 0.42, 0.0, 1.0);
        float crestHeight = clamp(vSnowLift * 3.1, 0.0, 1.0);
        float valleyAO = mix(0.84, 1.04, crestHeight);
        float skyFactor = mix(0.26, 1.0, skyLight) * mix(0.34, 1.0, day);

        // Bright fresh white-cream sunlit crests vs crisp winter icy-blue shadow slopes & troughs
        vec3 snowLightCol  = mix(vec3(0.46, 0.56, 0.74), vec3(0.95, 0.97, 1.00), day);
        vec3 snowShadowCol = mix(vec3(0.15, 0.21, 0.35), vec3(0.56, 0.69, 0.87), day);
        float shadeMix = clamp(ndotl * 0.70 + crestHeight * 0.18 - (1.0 - crestHeight) * 0.10 + nMicro * 0.06 + pxGrain + rimBump * 0.14, 0.0, 1.0);
        vec3 snowCol = mix(snowShadowCol, snowLightCol, shadeMix);
        snowCol *= mix(0.36, 1.01, skyFactor) * valleyAO;

        // Soft powdery rim highlight along drift crests
        float fres = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 3.2);
        snowCol += snowLightCol * fres * 0.07 * crestHeight * skyFactor * (1.0 - cavity);

        // Inside square Minecraft footprint: clean deeper compacted icy-blue shadow cavity
        vec3 pressedCol = mix(vec3(0.10, 0.15, 0.27), vec3(0.42, 0.56, 0.76), day) * mix(0.36, 1.0, skyFactor);
        pressedCol *= mix(0.94, 0.78, crestHeight);
        pressedCol += vec3(pxGrain * 0.45);
        snowCol = mix(snowCol, pressedCol, cavity * 0.85);

        // Subtle bright frosty lip right around the square footprint edge
        snowCol += snowLightCol * rimBump * 0.15 * skyFactor;

        // Warm cozy torch / lantern glow on snowdrifts at night
        if (blockLight > 0.05) {
            float b2 = blockLight * blockLight;
            vec3 warmSnow = vec3(1.0, 0.80, 0.52) * b2 * (0.70 - cavity * 0.28);
            snowCol += warmSnow;
        }

        // Sparkling ice-crystal micro-glints on undisturbed snowdrifts
        vec2 glintCell = floor(wp * 16.0);
        vec2 gRnd = hash22(glintCell);
        vec3 sparkN = normalize(vec3((gRnd.x - 0.5) * 0.9, 1.0, (gRnd.y - 0.5) * 0.9));
        float sparkle = pow(max(dot(sparkN, normalize(L + V)), 0.0), 110.0)
                      * step(0.84, hash12(glintCell + vec2(3.7, 1.9)))
                      * (1.0 - cavity * 0.90);
        snowCol += vec3(0.95, 0.98, 1.0) * sparkle * (0.45 * skyFactor + 0.55 * blockLight);

        // Subtle atmospheric horizon fog blend
        float fogT = smoothstep(maxRadius * 0.54, maxRadius, dist) * 0.35;
        snowCol = mix(snowCol, FogColor.rgb, fogT);

        float alpha = clamp(snowCover * distFade * globalFade, 0.0, 0.98);
        if (alpha <= 0.005) {
            discard;
        }
        fragColor = vec4(snowCol, alpha);
        return;
    }

    // =========================================================================
    // STYLE 0: RAIN — Bug-Free Glossy Puddles, Clean Reflections, Ripples & Footprints!
    // =========================================================================
    float surfaceWet = vData.x * coverage;
    float puddleAffinity = vData.y;

    float broad = fbm3(wp * 0.23 + vec2(3.1, 8.7));
    float detail = fbm3(wp * 0.72 - vec2(11.4, 4.2));
    float micro = vnoise(wp * 2.6);
    float noiseVal = broad * 0.68 + detail * 0.24 + micro * 0.08;

    float poolThreshold = mix(0.75, 0.38, clamp(surfaceWet * puddleAffinity, 0.0, 1.0));
    float puddleMask = smoothstep(poolThreshold - 0.055, poolThreshold + 0.085, noiseVal);
    float dampMask = clamp(
        smoothstep(poolThreshold - 0.25, poolThreshold + 0.03, noiseVal) * 0.78 + surfaceWet * 0.34,
        0.0, 1.0
    );

    // ---- Evaluate player wet footprints & live expanding footstep ripples! ----
    float footPrintWet = 0.0;
    vec2 footRipGrad = vec2(0.0);
    float footRipGlint = 0.0;

    if (doFootprints) {
        for (int i = 0; i < 64; i++) {
            if (i >= tCount) break;
            vec4 tp = TrailPos[i];
            vec3 d = vLocalPos - tp.xyz;
            if (abs(d.y) > 0.65) continue;
            float r2 = dot(d.xz, d.xz);
            if (r2 > 1.35) continue;

            vec4 tm = TrailMeta[i];
            float age = tp.w;
            float wetLife = 1.0 - smoothstep(3.5, 9.0, age);

            // 1. Wet square Minecraft footprint impression on damp ground/stone
            if (r2 < 0.25 && wetLife > 0.01) {
                vec2 unusedNormal;
                float sdf = mcSquarePrintSdf(d.xz, tm.xy, tm.z, tm.w > 1.5, unusedNormal);
                float mark = smoothstep(0.016, -0.014, sdf) * wetLife;
                footPrintWet = max(footPrintWet, mark);
            }

            // 2. Live expanding circular water ripple radiating from every footstep!
            if (age < 1.35) {
                float rt = age / 1.35;
                float distToStep = sqrt(r2);
                float maxR = (tm.w > 1.5) ? 1.10 : 0.72;
                float ringR = rt * maxR;
                float delta = distToStep - ringR;
                float life = (1.0 - rt) * (1.0 - rt) * smoothstep(0.0, 0.05, rt);
                float env = exp(-delta * delta * 34.0) * life * smoothstep(maxR, maxR * 0.2, distToStep);
                float wave = sin(delta * 28.0);
                float dWave = cos(delta * 28.0) * env;
                vec2 rDir = d.xz / max(distToStep, 0.001);
                footRipGrad += rDir * dWave * 0.32 * min(tm.w, 1.5);
                footRipGlint += max(0.0, wave) * env * 0.75;
            }
        }
    }

    // Wet footprints make the stepped spot slightly darker & glossier even outside pools!
    dampMask = clamp(dampMask + footPrintWet * 0.55, 0.0, 1.0);
    float puddleWithSteps = clamp(puddleMask + footPrintWet * 0.35, 0.0, 1.0);

    // Optimized ambient raindrop ripples + live footstep ripples
    float rippleStrength = puddleMask * Params1.x * OriginMod.w;
    vec3 rip = computeFastRipples(wp, time, rippleStrength);

    vec2 windDir = Params0.zw;
    float windWave = sin(dot(wp, vec2(4.0, 3.0) + windDir * 3.0) - time * 3.4) * 0.009;
    vec2 totalSlope = rip.xy * 0.62 + footRipGrad * (0.35 + 0.65 * puddleMask)
                    + vec2(windWave, -windWave * 0.8) * (0.25 + length(windDir)) * puddleMask;
    vec2 microGrad = (vec2(vnoise(wp * 8.5), vnoise(wp * 8.5 + 17.3)) - 0.5) * 0.055 * (1.0 - puddleMask);
    vec3 N = normalize(vec3(-(totalSlope.x + microGrad.x), 1.0, -(totalSlope.y + microGrad.y)));

    // Gentle refraction (subtle 0.0045 so block outline wireframe never ghosts!)
    vec2 refractUV = clamp(screenUV + totalSlope * 0.0045 * puddleMask, 0.002, 0.998);
    vec3 underColor = texture(Sampler0, refractUV).rgb;

    // Porous wet darkening + extra dark wet footprint contrast
    float darkAmt = dampMask * 0.52 + puddleMask * 0.26 + footPrintWet * 0.28;
    vec3 wetDarkened = pow(max(underColor, vec3(0.0001)), vec3(1.13)) * mix(1.0, 0.62, clamp(darkAmt, 0.0, 1.0));
    vec3 waterBase = mix(wetDarkened, wetDarkened * vec3(0.78, 0.85, 0.94) + SkyColor.rgb * 0.025, puddleMask * 0.36);

    // Clean Schlick Fresnel + bug-free Reflection (never blows out to white!)
    float ndotv = clamp(dot(N, V), 0.0, 1.0);
    float fresnel = 0.04 + 0.96 * pow(1.0 - ndotv, 4.2);
    float reflSetting = Params0.y;
    float reflAmount = clamp(
        (puddleMask * mix(0.18, 0.82, fresnel) + dampMask * (1.0 - puddleMask) * fresnel * 0.34 + footPrintWet * 0.22 * fresnel) * reflSetting,
        0.0, 0.84
    );

    vec3 R = reflect(-V, N);
    R.y = max(R.y, 0.05);
    float roughness = mix(0.60, 0.06, puddleMask);
    vec3 reflCol = sampleCleanReflection(vRelPos, R, screenUV, time, skyLight, roughness);

    vec3 finalRgb = mix(waterBase, reflCol, reflAmount);

    // ---- Tasteful Tone-Mapped Specular Glints (ZERO blinding white blobs!) ----
    vec3 H = normalize(L + V);
    float ndoth = max(dot(N, H), 0.0);
    float specTight = pow(ndoth, mix(28.0, 95.0, puddleMask));
    float specBroad = pow(ndoth, 16.0) * 0.14;
    vec3 skyGlintCol = mix(vec3(0.68, 0.78, 0.95), vec3(0.95, 0.94, 0.90), day) * mix(0.32, 0.92, skyLight);
    vec3 glints = skyGlintCol * (specTight * 0.38 + specBroad) * (0.25 * dampMask + 0.75 * puddleWithSteps) * reflSetting * (0.50 + 0.50 * Params1.w);

    // Crisp silvery shimmer along raindrop & footstep ripple rings
    float lightLevel = max(skyLight * mix(0.28, 1.0, day), blockLight * 0.95);
    float totalRipGlint = clamp(rip.z * 0.85 + footRipGlint * (0.45 + 0.55 * puddleMask), 0.0, 1.0);
    glints += mix(WeatherTint.rgb, vec3(0.94, 0.97, 1.0), 0.55) * totalRipGlint * (0.28 + 0.55 * fresnel) * (0.42 + 0.58 * lightLevel) * reflSetting * 0.44;

    // Warm torchlight glints near torches / lanterns
    if (blockLight > 0.08) {
        vec3 torchH = normalize(normalize(vec3(0.35, 0.86, 0.36)) + V);
        float torchSpec = pow(max(dot(N, torchH), 0.0), mix(20.0, 64.0, puddleMask));
        float b2 = blockLight * blockLight;
        glints += vec3(1.0, 0.78, 0.46) * (torchSpec * 0.40 + (0.22 + 0.58 * totalRipGlint) * 0.14) * b2 * (0.35 * dampMask + 0.65 * puddleMask) * reflSetting;
    }

    finalRgb += softHighlight(glints);

    // Subtle puddle shoreline sheen
    float shoreline = smoothstep(0.12, 0.48, puddleMask) * (1.0 - smoothstep(0.55, 0.90, puddleMask));
    finalRgb += skyGlintCol * shoreline * (0.04 + 0.09 * fresnel) * reflSetting;

    float fogT = smoothstep(maxRadius * 0.55, maxRadius, dist) * 0.32;
    finalRgb = mix(finalRgb, FogColor.rgb, fogT * puddleMask * 0.32);

    float alpha = clamp(smoothstep(0.02, 0.26, dampMask + puddleMask + footPrintWet) * distFade * globalFade, 0.0, 0.96);
    if (alpha <= 0.004) {
        discard;
    }
    fragColor = vec4(finalRgb, alpha);
}
