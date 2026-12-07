#version 330

layout(std140) uniform Atmosphere {
    mat4 ViewRotMat;
    vec4 OriginMinusCam;
    vec4 OriginMod;
    vec4 Params0;
    vec4 Params1;
    vec4 SkyColor;
    vec4 SunDir;
    vec4 RainTint;
    vec4 FogColor;
};

in vec2 vUV;
in vec4 vColor;
out vec4 fragColor;
in float vDist;

void main() {
    if (vColor.a <= 0.003) {
        discard;
    }

    vec3 rgb = vColor.rgb;
    float a = 0.0;

    if (vUV.x < 1.5) {
        // MODE 0: Sleek 3D motion-blurred raindrop streak
        // vUV.x in [0..1] across width, vUV.y in [0..1] from top tail (0) -> leading drop head (1)
        float x = (vUV.x - 0.5) * 2.0;
        float y = vUV.y;

        // Slightly thicker at the leading drop head, razor-thin tail tapering to 0 at top
        float halfWidth = mix(0.26, 0.82, pow(y, 1.6));
        float radial = abs(x) / max(halfWidth, 0.01);
        if (radial >= 1.0) {
            discard;
        }
        float crossProfile = exp(-radial * radial * 5.2) * smoothstep(1.0, 0.45, radial);

        // Smooth length taper: fades softly at tail (y=0) and crisply rounded at drop head (y=1)
        float tailFade = smoothstep(0.0, 0.55, y);
        float headCap = smoothstep(1.0, 0.86, y);
        float headHighlight = exp(-pow((y - 0.88) * 7.5, 2.0)) * exp(-radial * radial * 4.0);

        rgb = mix(vColor.rgb, vec3(0.97, 0.99, 1.0), headHighlight * 0.72 + crossProfile * 0.22);
        a = (crossProfile * tailFade * headCap * 0.66 + headHighlight * 0.42) * vColor.a;
    } else if (vUV.x < 3.5) {
        // MODE 1: Ground impact splash ring (lies flat on the hit surface!)
        vec2 p = vec2((vUV.x - 2.5) * 2.0, (vUV.y - 0.5) * 2.0);
        float r = length(p);
        if (r >= 1.0) {
            discard;
        }
        // Thin crisp outer ring + soft misty inner sheen
        float ring = exp(-pow((r - 0.74) * 7.5, 2.0)) * smoothstep(1.0, 0.82, r);
        float innerMist = exp(-r * r * 3.8) * 0.20 * smoothstep(1.0, 0.5, r);
        rgb = mix(vColor.rgb, vec3(0.96, 0.99, 1.0), ring * 0.65);
        a = (ring * 0.85 + innerMist) * vColor.a;
    } else {
        // MODE 2: Glossy 3D falling ledge drip / splash micro-droplet
        vec2 p = vec2((vUV.x - 4.5) * 2.0, (vUV.y - 0.5) * 2.0);
        // Slightly teardrop-shaped (narrower at top p.y > 0)
        p.x *= mix(1.0, 1.45, clamp(p.y * 0.5 + 0.5, 0.0, 1.0));
        float r2 = dot(p, p);
        if (r2 >= 1.0) {
            discard;
        }
        float r = sqrt(r2);
        float body = smoothstep(1.0, 0.42, r);
        // Tiny bright specular catchlight on upper-left of the water drop
        float spec = exp(-dot(p - vec2(-0.24, 0.20), p - vec2(-0.24, 0.20)) * 22.0);
        float rim = smoothstep(0.45, 0.92, r) * body * 0.45;
        rgb = mix(vColor.rgb * 0.90, vec3(1.0), clamp(spec * 0.92 + rim * 0.45, 0.0, 1.0));
        a = (body * 0.68 + spec * 0.45) * vColor.a;
    }

    // Soft distance fade into atmosphere
    float maxR = max(Params1.y, 12.0) * 1.25;
    float distFade = 1.0 - smoothstep(maxR * 0.65, maxR, vDist);
    a *= distFade;

    if (a <= 0.003) {
        discard;
    }
    fragColor = vec4(rgb, clamp(a, 0.0, 0.95));
}
