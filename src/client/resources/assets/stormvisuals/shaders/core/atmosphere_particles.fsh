#version 330

layout(std140) uniform Atmosphere {
    mat4 ViewRotMat;
    mat4 InvViewRotMat;
    vec4 OriginMinusCam;
    vec4 OriginMod;
    vec4 Params0;
    vec4 Params1;
    vec4 SkyColor;
    vec4 SunDir;
    vec4 WeatherTint;
    vec4 FogColor;
    vec4 ProjInfo;
};

in vec2 vUV;
in vec4 vColor;
in float vDist;

out vec4 fragColor;

void main() {
    if (vColor.a <= 0.003) {
        discard;
    }

    vec3 rgb = vColor.rgb;
    float a = 0.0;

    if (vUV.x < 1.5) {
        // MODE 0: Bold, sleek, highly-visible volumetric 3D raindrop streak!
        float x = (vUV.x - 0.5) * 2.0;
        float y = vUV.y;

        float halfWidth = mix(0.32, 0.92, pow(y, 1.35));
        float radial = abs(x) / max(halfWidth, 0.01);
        if (radial >= 1.0) {
            discard;
        }
        float crossProfile = exp(-radial * radial * 3.8) * smoothstep(1.0, 0.35, radial);
        float tailFade = smoothstep(0.0, 0.42, y);
        float headCap = smoothstep(1.0, 0.85, y);
        float headSpark = exp(-pow((y - 0.87) * 6.5, 2.0)) * exp(-radial * radial * 3.2);

        rgb = mix(vColor.rgb, vec3(0.96, 0.99, 1.0), headSpark * 0.78 + crossProfile * 0.28);
        a = (crossProfile * tailFade * headCap * 0.82 + headSpark * 0.48) * vColor.a;
    } else if (vUV.x < 3.5) {
        // MODE 1: Ground impact splash ring
        vec2 p = vec2((vUV.x - 2.5) * 2.0, (vUV.y - 0.5) * 2.0);
        float r = length(p);
        if (r >= 1.0) {
            discard;
        }
        float ring = exp(-pow((r - 0.74) * 7.5, 2.0)) * smoothstep(1.0, 0.82, r);
        float innerMist = exp(-r * r * 3.6) * 0.22 * smoothstep(1.0, 0.5, r);
        rgb = mix(vColor.rgb, vec3(0.96, 0.99, 1.0), ring * 0.65);
        a = (ring * 0.88 + innerMist) * vColor.a;
    } else if (vUV.x < 5.5) {
        // MODE 2: Glossy water bounce / foot-kick droplet
        vec2 p = vec2((vUV.x - 4.5) * 2.0, (vUV.y - 0.5) * 2.0);
        float r2 = dot(p, p);
        if (r2 >= 1.0) {
            discard;
        }
        float r = sqrt(r2);
        float body = smoothstep(1.0, 0.38, r);
        float spec = exp(-dot(p - vec2(-0.22, 0.22), p - vec2(-0.22, 0.22)) * 18.0);
        rgb = mix(vColor.rgb, vec3(1.0), clamp(spec * 0.85, 0.0, 1.0));
        a = (body * 0.72 + spec * 0.35) * vColor.a;
    } else if (vUV.x < 7.5) {
        // MODE 3: Crystalline 3D Snowflake (6-fold frost crystal star + fluffy bokeh halo!)
        vec2 p = vec2((vUV.x - 6.5) * 2.0, (vUV.y - 0.5) * 2.0);
        float r = length(p);
        if (r >= 1.0) {
            discard;
        }
        float ang = atan(p.y, p.x);
        // 6-fold crystal star arms + delicate snowflake core
        float arms = pow(abs(cos(ang * 3.0)), 6.0);
        float crystal = smoothstep(0.88, 0.16, r - arms * 0.22);
        float core = exp(-r * r * 9.0);
        float softHalo = exp(-r * r * 3.2) * smoothstep(1.0, 0.45, r);

        rgb = mix(vColor.rgb, vec3(1.0), core * 0.65 + crystal * 0.25);
        a = clamp(crystal * 0.62 + core * 0.52 + softHalo * 0.38, 0.0, 1.0) * vColor.a;
    } else {
        // MODE 4: Soft powdery snow puff kicked up by boots!
        vec2 p = vec2((vUV.x - 8.5) * 2.0, (vUV.y - 0.5) * 2.0);
        float r2 = dot(p, p);
        if (r2 >= 1.0) {
            discard;
        }
        float puff = exp(-r2 * 3.8) * smoothstep(1.0, 0.35, sqrt(r2));
        rgb = mix(vColor.rgb, vec3(0.96, 0.98, 1.0), 0.5);
        a = puff * 0.58 * vColor.a;
    }

    float maxR = max(Params1.y, 12.0) * 1.35;
    float distFade = 1.0 - smoothstep(maxR * 0.62, maxR, vDist);
    a *= distFade;

    if (a <= 0.003) {
        discard;
    }
    fragColor = vec4(rgb, clamp(a, 0.0, 0.96));
}
