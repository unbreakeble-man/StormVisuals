#version 330

uniform sampler2D Sampler0;

layout(std140) uniform Projection {
    mat4 ProjMat;
};

layout(std140) uniform Atmosphere {
    mat4 ViewRotMat;
    vec4 OriginMinusCam;  // xyz = meshOrigin - camPos, w = timeSeconds
    vec4 OriginMod;       // xyz = meshOrigin wrapped to 4096, w = rainIntensity
    vec4 Params0;         // x = wetness, y = reflections, z = windX, w = windZ
    vec4 Params1;         // x = ripplesOn, y = radius, z = wallStreamsOn, w = sunIntensity
    vec4 SkyColor;        // rgb = sky color, a = overcastFactor
    vec4 SunDir;          // xyz = normalized sun/moon key light dir, w = dayFactor
    vec4 RainTint;        // rgb = tint, a = globalFade
    vec4 FogColor;        // rgb = fog color, a = fogEnd
};

in vec3 vRelPos;
in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUV;
in vec4 vData;   // x = surfaceWetness, y = puddleAffinity/edgeSpill, z = skyLight, w = blockLight
in vec4 vClipPos;

out vec4 fragColor;

// ---- Fast deterministic 2D hash & smooth value noise ----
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
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm3(vec2 p) {
    float v = 0.0;
    float amp = 0.54;
    mat2 rot = mat2(0.80, -0.60, 0.60, 0.80);
    for (int i = 0; i < 3; i++) {
        v += amp * vnoise(p);
        p = rot * p * 2.04 + vec2(13.7, 7.3);
        amp *= 0.48;
    }
    return v;
}

// ---- Analytical 2-layer expanding concentric raindrop ripples ----
// Returns vec3(dH/dx, dH/dz, ringHighlight)
vec3 computeRipples(vec2 xz, float time, float intensity) {
    if (intensity <= 0.01) {
        return vec3(0.0);
    }
    vec2 grad = vec2(0.0);
    float glint = 0.0;

    // Layer 1: Primary medium raindrop rings
    for (int layer = 0; layer < 2; layer++) {
        float scale = (layer == 0) ? 1.45 : 2.35;
        float speed = (layer == 0) ? 1.05 : 1.48;
        vec2 p = xz * scale + vec2(float(layer) * 19.3, float(layer) * 7.1);
        vec2 cell = floor(p);
        vec2 local = fract(p);

        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                vec2 nc = cell + vec2(float(dx), float(dy));
                vec2 rnd = hash22(nc + vec2(float(layer) * 41.7, 3.1));
                float t = fract(time * speed * (0.72 + rnd.x * 0.55) + rnd.y);

                // Drop impact position inside neighbor cell
                vec2 dropCenter = vec2(float(dx), float(dy)) + (0.18 + 0.64 * hash22(nc * 1.37 + floor(time * speed * (0.72 + rnd.x * 0.55) + rnd.y) * 7.13));
                vec2 diff = local - dropCenter;
                float dist = length(diff);

                float maxR = 0.58;
                float radius = t * maxR;
                float delta = dist - radius;

                // Two crisp concentric wave crests fading cleanly with life & distance
                float lifeFade = (1.0 - t) * (1.0 - t) * smoothstep(0.0, 0.08, t);
                float env = exp(-delta * delta * 58.0) * lifeFade * smoothstep(maxR, maxR * 0.25, dist);
                float wave = sin(delta * 34.0);
                float dWave = cos(delta * 34.0) * env;

                vec2 dir = diff / max(dist, 0.0005);
                float weight = (layer == 0) ? 0.22 : 0.14;
                grad += dir * dWave * weight;
                glint += max(0.0, wave) * env * (layer == 0 ? 0.65 : 0.42);
            }
        }
    }

    return vec3(grad * intensity, clamp(glint * intensity, 0.0, 1.0));
}

// ---- Procedural atmospheric rainy sky + drifting clouds fallback for reflections ----
vec3 sampleProceduralSky(vec3 R, float time, float skyLight) {
    float up = clamp(R.y, 0.0, 1.0);
    vec3 skyBase = SkyColor.rgb;
    vec3 horizonCol = mix(FogColor.rgb, skyBase * 1.18 + vec3(0.06, 0.08, 0.11), 0.42);
    vec3 zenithCol = mix(skyBase * 0.68, skyBase * 0.95 + vec3(0.03, 0.05, 0.09), 0.45);
    vec3 col = mix(horizonCol, zenithCol, pow(up, 0.52));

    // Drifting overcast / bright cloud layers reflected in puddles
    vec2 cloudUV = R.xz / max(R.y + 0.18, 0.18) * 0.65 + vec2(time * 0.018, time * 0.011);
    float c1 = fbm3(cloudUV * 1.6);
    float c2 = fbm3(cloudUV * 3.1 - vec2(time * 0.012, -time * 0.008));
    float cloudMask = smoothstep(0.36, 0.78, c1 * 0.65 + c2 * 0.35) * smoothstep(0.02, 0.24, up);
    vec3 cloudBright = mix(horizonCol * 1.15, vec3(0.86, 0.91, 0.98) * max(0.24, SunDir.w), 0.55);
    col = mix(col, cloudBright, cloudMask * 0.52);

    // Subtle sun / moon glow disc in reflected sky
    float sunDot = max(dot(normalize(R), normalize(SunDir.xyz)), 0.0);
    vec3 sunCol = mix(vec3(0.68, 0.78, 0.98), vec3(1.0, 0.96, 0.88), SunDir.w);
    col += sunCol * (pow(sunDot, 22.0) * 0.35 + pow(sunDot, 180.0) * 0.85) * Params1.w;

    return col * mix(0.22, 1.0, skyLight);
}

// ---- Real-time Screen-Space Reflection sampling Sampler0 with smooth sky fallback ----
vec3 sampleSceneReflection(vec3 relPos, vec3 R, vec2 screenUV, float time, float skyLight, float roughness) {
    vec3 skyFallback = sampleProceduralSky(R, time, skyLight);

    // Sample two distances along reflected ray R so both nearby walls/trees AND distant buildings/sky reflect cleanly
    vec3 accum = vec3(0.0);
    float accumW = 0.0;

    float dists[2] = float[2](4.8, 16.0);
    float weights[2] = float[2](0.68, 0.32);

    for (int i = 0; i < 2; i++) {
        vec3 targetRel = relPos + R * dists[i];
        vec4 clip = ProjMat * ViewRotMat * vec4(targetRel, 1.0);
        if (clip.w <= 0.08) {
            continue;
        }
        vec2 uv = (clip.xy / clip.w) * 0.5 + 0.5;

        // Guard screen borders with smooth vignette & ensure reflection samples strictly above ground pixel for flat puddles
        vec2 edge = smoothstep(vec2(0.0), vec2(0.09), uv) * smoothstep(vec2(1.0), vec2(0.91), uv);
        float valid = edge.x * edge.y;
        if (R.y > 0.02) {
            valid *= smoothstep(screenUV.y + 0.002, screenUV.y + 0.045, uv.y);
        }
        if (valid <= 0.001) {
            continue;
        }

        // Micro-roughness 3-tap blur on wet margins, crisp single-tap inside mirror pools
        vec3 s = texture(Sampler0, uv).rgb;
        if (roughness > 0.08) {
            float blur = roughness * 0.0042;
            s = s * 0.50
              + texture(Sampler0, clamp(uv + vec2(blur, blur * 0.5), 0.002, 0.998)).rgb * 0.25
              + texture(Sampler0, clamp(uv - vec2(blur, -blur * 0.5), 0.002, 0.998)).rgb * 0.25;
        }
        float w = weights[i] * valid;
        accum += s * w;
        accumW += w;
    }

    if (accumW > 0.001) {
        vec3 ssr = accum / accumW;
        // Blend screen reflection with sky fallback when partially off-screen
        float blend = clamp(accumW * 1.15, 0.0, 0.92);
        return mix(skyFallback, ssr, blend);
    }
    return skyFallback;
}

void main() {
    float globalFade = RainTint.a;
    if (globalFade <= 0.004 || vData.x <= 0.005) {
        discard;
    }

    float dist = length(vRelPos);
    float maxRadius = max(Params1.y, 4.0);
    float distFade = 1.0 - smoothstep(maxRadius * 0.68, maxRadius, dist);
    if (distFade <= 0.004) {
        discard;
    }

    // Current pixel's screen UV in Sampler0
    vec2 screenUV = (vClipPos.xy / max(vClipPos.w, 0.0001)) * 0.5 + 0.5;
    if (screenUV.x < 0.0 || screenUV.x > 1.0 || screenUV.y < 0.0 || screenUV.y > 1.0) {
        discard;
    }

    vec3 baseScene = texture(Sampler0, screenUV).rgb;
    float time = OriginMinusCam.w;
    float wetnessSetting = Params0.x;
    float reflSetting = Params0.y;
    float rainIntensity = OriginMod.w;
    float ripplesOn = Params1.x;
    float skyLight = clamp(vData.z, 0.0, 1.0);
    float blockLight = clamp(vData.w, 0.0, 1.0);
    float lightLevel = max(skyLight * mix(0.28, 1.0, SunDir.w), blockLight * 0.95);

    vec3 V = normalize(-vRelPos);
    vec3 L = normalize(SunDir.xyz);
    vec3 Nbase = normalize(vNormal);

    // =========================================================================
    // BRANCH A: HORIZONTAL TOP SURFACES (Puddles, Wet Sheen, Reflections, Ripples)
    // =========================================================================
    if (Nbase.y > 0.5) {
        float surfaceWet = vData.x * wetnessSetting;
        float puddleAffinity = vData.y;

        // Continuous world-space organic puddle basins (seamless across all blocks, stairs, slabs!)
        vec2 wp = vWorldPos.xz;
        float broad = fbm3(wp * 0.24 + vec2(3.1, 8.7));
        float detail = fbm3(wp * 0.78 - vec2(11.4, 4.2));
        float micro = vnoise(wp * 2.85);
        float noiseVal = broad * 0.66 + detail * 0.26 + micro * 0.08;

        // Slight height variation breaks uniformity across tiered stairs/slabs
        noiseVal += sin(vWorldPos.y * 1.7 + broad * 4.0) * 0.04;

        // Puddle pool threshold controlled cleanly by Wetness slider & block affinity
        float poolThreshold = mix(0.76, 0.36, clamp(surfaceWet * puddleAffinity, 0.0, 1.0));
        float puddleMask = smoothstep(poolThreshold - 0.055, poolThreshold + 0.085, noiseVal);

        // Damp glistening halo surrounding every puddle & general rain-soaked block film
        float dampMask = clamp(
            smoothstep(poolThreshold - 0.26, poolThreshold + 0.02, noiseVal) * 0.85 + surfaceWet * 0.38,
            0.0, 1.0
        );

        // Animated ripples inside puddles + subtle wind micro-wave
        float rippleStrength = puddleMask * ripplesOn * rainIntensity;
        vec3 rip = computeRipples(wp, time, rippleStrength);

        vec2 windDir = Params0.zw;
        float windWave = sin(dot(wp, vec2(4.2, 3.1) + windDir * 3.0) - time * 3.6) * 0.012
                       + cos(dot(wp, vec2(-2.9, 5.1)) - time * 2.7) * 0.009;
        vec2 totalSlope = rip.xy * 0.68 + vec2(windWave, -windWave * 0.8) * (0.3 + length(windDir)) * puddleMask;

        // Micro-surface roughness normal for damp non-puddle wet blocks
        vec2 microGrad = (vec2(vnoise(wp * 9.0), vnoise(wp * 9.0 + 17.3)) - 0.5) * 0.075 * (1.0 - puddleMask);
        vec3 N = normalize(vec3(-(totalSlope.x + microGrad.x), 1.0, -(totalSlope.y + microGrad.y)));

        // Subtle underwater refraction inside puddles when ripples disturb the surface
        vec2 refractOffset = totalSlope * 0.011 * puddleMask;
        vec3 underColor = texture(Sampler0, clamp(screenUV + refractOffset, 0.002, 0.998)).rgb;

        // Real wet-surface porous darkening & contrast boost (wet stone/wood/grass looks richer & darker!)
        vec3 wetDarkened = pow(max(underColor, vec3(0.0001)), vec3(1.16)) * mix(1.0, 0.64, dampMask * 0.65 + puddleMask * 0.35);
        // Subtle cool water absorption tint inside deep puddle centers
        vec3 deepWaterBase = mix(wetDarkened, wetDarkened * vec3(0.76, 0.84, 0.94) + SkyColor.rgb * 0.03, puddleMask * 0.42);

        // Physically-motivated Schlick Fresnel
        float ndotv = clamp(dot(N, V), 0.0, 1.0);
        float f0 = mix(0.03, 0.08, puddleMask);
        float fresnel = f0 + (1.0 - f0) * pow(1.0 - ndotv, 4.0);
        // Puddle mirror reflectance increases smoothly with puddle depth & Reflection slider
        float reflAmount = clamp((puddleMask * mix(0.24, 0.92, fresnel) + dampMask * (1.0 - puddleMask) * fresnel * 0.42) * reflSetting, 0.0, 0.94);

        vec3 R = reflect(-V, N);
        R.y = max(R.y, 0.03);
        float roughness = mix(0.55, 0.04, puddleMask);
        vec3 reflCol = sampleSceneReflection(vRelPos, R, screenUV, time, skyLight, roughness);

        // Combine wet darkened block + reflected world/sky
        vec3 finalRgb = mix(deepWaterBase, reflCol, reflAmount);

        // ---- Specular Glints ("небольшие блики") ----
        // 1. Key sky / sun / moon glint on ripples & glossy water
        vec3 H = normalize(L + V);
        float ndoth = max(dot(N, H), 0.0);
        float specTight = pow(ndoth, mix(26.0, 110.0, puddleMask));
        float specBroad = pow(ndoth, 14.0) * 0.24;
        vec3 skyGlintCol = mix(vec3(0.76, 0.86, 1.0), vec3(1.0, 0.97, 0.90), SunDir.w) * mix(0.35, 1.0, skyLight);
        finalRgb += skyGlintCol * (specTight * 0.72 + specBroad) * (0.28 * dampMask + 0.72 * puddleMask) * reflSetting * (0.55 + 0.45 * Params1.w);

        // 2. Crisp silver-white shimmer along raindrop ripple crests
        float rippleRim = rip.z * (0.30 + 0.70 * fresnel) * (0.40 + 0.60 * lightLevel);
        finalRgb += mix(RainTint.rgb, vec3(0.95, 0.98, 1.0), 0.55) * rippleRim * 0.42 * reflSetting;

        // 3. Warm golden-amber specular glints near torches / lanterns / glowstone!
        if (blockLight > 0.08) {
            vec3 torchDir = normalize(vec3(0.35, 0.86, 0.36));
            vec3 Ht = normalize(torchDir + V);
            float torchSpec = pow(max(dot(N, Ht), 0.0), mix(18.0, 64.0, puddleMask));
            float torchShimmer = (0.35 + 0.65 * rip.z) * blockLight * blockLight;
            finalRgb += vec3(1.0, 0.78, 0.46) * (torchSpec * 0.58 + torchShimmer * 0.14) * (0.35 * dampMask + 0.65 * puddleMask) * reflSetting;
        }

        // 4. Subtle crisp wet-shoreline meniscus edge highlight right along puddle rim
        float shoreline = smoothstep(0.10, 0.48, puddleMask) * (1.0 - smoothstep(0.55, 0.92, puddleMask));
        finalRgb += skyGlintCol * shoreline * (0.06 + 0.14 * fresnel) * reflSetting;

        // Subtle atmospheric distance fog
        float fogT = smoothstep(maxRadius * 0.55, maxRadius, dist) * 0.35;
        finalRgb = mix(finalRgb, FogColor.rgb, fogT * puddleMask * 0.35);

        // Hardware TRANSLUCENT blending mixes finalRgb over baseScene using alpha
        float alpha = clamp(smoothstep(0.02, 0.28, dampMask + puddleMask) * distFade * globalFade, 0.0, 1.0);
        if (alpha <= 0.004) {
            discard;
        }
        fragColor = vec4(finalRgb, alpha);
        return;
    }

    // =========================================================================
    // BRANCH B: VERTICAL WALLS & SIDES (Steaming/Trickling Runoff & Droplets!)
    // =========================================================================
    if (Params1.z < 0.5) {
        discard;
    }

    float wallWet = vData.x * wetnessSetting;
    float edgeSpill = vData.y; // High right below wet ledges/roof edges!

    // Continuous world-space coordinates along wall tangent (wallU) and vertical height (wallY)
    float wallU = (abs(Nbase.x) > 0.5) ? vWorldPos.z : vWorldPos.x;
    float wallY = vWorldPos.y;
    vec3 wallTangent = (abs(Nbase.x) > 0.5) ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0);

    // ---- Layer 1: Primary meandering downward water rivulets ----
    float colScale1 = 3.2;
    float colId1 = floor(wallU * colScale1);
    float colLocal1 = fract(wallU * colScale1) - 0.5;
    float colRnd1 = hash12(vec2(colId1, dot(Nbase.xz, vec2(17.3, 31.7))));

    // Natural meandering path as water runs down block faces
    float wiggle1 = sin(wallY * 2.6 + colRnd1 * 6.2831) * 0.16
                  + sin(wallY * 6.1 - colRnd1 * 12.0) * 0.06;
    float trackDist1 = abs(colLocal1 - wiggle1);
    float trackWidth1 = mix(0.08, 0.19, colRnd1) * (0.75 + 0.35 * wallWet);
    float trackMask1 = smoothstep(trackWidth1, trackWidth1 * 0.18, trackDist1);

    // Animated downward-flowing water pulses/beads inside each rivulet
    float speed1 = (1.45 + colRnd1 * 1.35) * (0.65 + 0.55 * rainIntensity);
    float flowPhase1 = wallY * 0.85 + time * speed1 + colRnd1 * 13.7;
    float beadCell1 = fract(flowPhase1);
    // Elongated teardrop head at bottom (beadCell near 0), tapering wet tail trailing upward!
    float beadHead1 = smoothstep(0.0, 0.10, beadCell1) * exp(-beadCell1 * 5.2);
    float wetTrail1 = smoothstep(0.0, 0.12, beadCell1) * (1.0 - smoothstep(0.18, 0.92, beadCell1)) * 0.55;
    float stream1 = trackMask1 * (beadHead1 * 1.15 + wetTrail1 + 0.22 * edgeSpill);

    // ---- Layer 2: Slower, finer clinging micro-droplets with stick-slip motion ----
    float colScale2 = 6.8;
    float colId2 = floor(wallU * colScale2 + 11.3);
    float colLocal2 = fract(wallU * colScale2 + 11.3) - 0.5;
    float colRnd2 = hash12(vec2(colId2, dot(Nbase.xz, vec2(43.1, 19.9)) + 5.0));

    float wiggle2 = sin(wallY * 4.4 + colRnd2 * 9.0) * 0.13;
    float trackDist2 = abs(colLocal2 - wiggle2);
    float trackMask2 = smoothstep(0.17, 0.03, trackDist2);

    // Stick-slip pulsing speed (water bead pauses briefly then slides down)
    float slipTime = time * (0.65 + colRnd2 * 0.55) + sin(time * 2.2 + colRnd2 * 6.28) * 0.16;
    float flowPhase2 = wallY * 1.45 + slipTime + colRnd2 * 21.1;
    float beadCell2 = fract(flowPhase2);
    float bead2 = smoothstep(0.0, 0.08, beadCell2) * exp(-beadCell2 * 8.5);
    float stream2 = trackMask2 * bead2 * 0.95;

    // ---- Layer 3: Top-edge spill sheet where puddle spills over roof/stair/ledge lip ----
    float topEdgeSheet = edgeSpill * smoothstep(0.45, 1.0, vUV.y) * (0.45 + 0.55 * vnoise(vec2(wallU * 5.5, time * 1.6)));

    // Combine wall wetness & active flowing streams
    float dampPatch = fbm3(vec2(wallU * 0.65, wallY * 0.38)) * 0.65 + 0.35;
    float wallDampFilm = clamp(wallWet * dampPatch * (0.42 + 0.35 * edgeSpill), 0.0, 0.85);
    float rivulet = clamp((stream1 * 0.82 + stream2 * 0.68 + topEdgeSheet * 0.72) * wallWet, 0.0, 1.0);

    // Meniscus normal perturbation on the rounded bead/rivulet profile
    float sideSlope = ((colLocal1 - wiggle1) / max(trackWidth1, 0.05)) * trackMask1 * (beadHead1 + 0.25) * 0.42
                    + ((colLocal2 - wiggle2) / 0.15) * trackMask2 * bead2 * 0.32;
    float vertSlope = (beadHead1 * 0.55 + bead2 * 0.45) * 0.38;
    vec3 N = normalize(Nbase + wallTangent * sideSlope + vec3(0.0, vertSlope, 0.0));

    // Subtle refraction inside water beads + porous wet wall darkening
    vec2 wallRefract = vec2(sideSlope, vertSlope) * 0.006 * rivulet;
    vec3 underWall = texture(Sampler0, clamp(screenUV + wallRefract, 0.002, 0.998)).rgb;
    vec3 wetWall = pow(max(underWall, vec3(0.0001)), vec3(1.13)) * mix(1.0, 0.66, wallDampFilm * 0.55 + rivulet * 0.45);

    // Wall Fresnel & sky/scene glossy reflection
    float ndotv = clamp(dot(N, V), 0.0, 1.0);
    float fresnel = 0.04 + 0.96 * pow(1.0 - ndotv, 3.8);
    vec3 R = reflect(-V, N);
    vec3 reflCol = sampleProceduralSky(vec3(R.x, max(R.y, 0.06), R.z), time, skyLight);
    // Subtle sample of scene along wall reflection for environmental color bounce
    vec4 rClip = ProjMat * ViewRotMat * vec4(vRelPos + R * 4.0, 1.0);
    if (rClip.w > 0.1) {
        vec2 rUv = (rClip.xy / rClip.w) * 0.5 + 0.5;
        vec2 rEdge = smoothstep(vec2(0.0), vec2(0.12), rUv) * smoothstep(vec2(1.0), vec2(0.88), rUv);
        float rValid = rEdge.x * rEdge.y;
        if (rValid > 0.01) {
            reflCol = mix(reflCol, texture(Sampler0, rUv).rgb, rValid * 0.42);
        }
    }

    float wallReflAmt = clamp((wallDampFilm * fresnel * 0.32 + rivulet * mix(0.18, 0.78, fresnel)) * reflSetting, 0.0, 0.82);
    vec3 finalRgb = mix(wetWall, reflCol, wallReflAmt);

    // Crisp specular glints on each trickling water bead & stream rim!
    vec3 H = normalize(L + V);
    float specBead = pow(max(dot(N, H), 0.0), 68.0);
    float specSheen = pow(max(dot(N, normalize(vec3(0.0, 0.85, 0.0) + V)), 0.0), 22.0);
    vec3 glintCol = mix(vec3(0.78, 0.88, 1.0), vec3(1.0, 0.98, 0.92), SunDir.w) * mix(0.32, 1.0, skyLight);
    finalRgb += glintCol * (specBead * 0.85 + specSheen * 0.36) * (0.22 * wallDampFilm + 0.88 * rivulet) * reflSetting;

    // Bright silvery catchlight right on the bottom meniscus of sliding droplets
    float dropletSparkle = (beadHead1 * trackMask1 + bead2 * trackMask2) * (0.30 + 0.70 * lightLevel);
    finalRgb += mix(RainTint.rgb, vec3(1.0), 0.55) * dropletSparkle * 0.32 * reflSetting;

    // Warm torchlight reflection on wet walls near torches/lanterns
    if (blockLight > 0.08) {
        finalRgb += vec3(1.0, 0.78, 0.46) * blockLight * blockLight * (rivulet * 0.28 + wallDampFilm * 0.08) * reflSetting;
    }

    float alpha = clamp((wallDampFilm * 0.62 + rivulet * 0.90) * distFade * globalFade, 0.0, 0.96);
    if (alpha <= 0.004) {
        discard;
    }
    fragColor = vec4(finalRgb, alpha);
}
