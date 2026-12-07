#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

in vec2 vUV;
in vec4 vColor;

out vec4 fragColor;

void main() {
    vec4 base = vColor * ColorModulator;
    if (base.a <= 0.002) {
        discard;
    }

    vec3 rgb = base.rgb;
    float a = 0.0;

    if (vUV.x < 1.5) {
        // MODE 0: Bold, smooth 3D energy ribbon
        // Strictly reaches 0.0 at v=0 and v=1 -> ZERO quad-edge clipping!
        float d = abs(vUV.y - 0.5) * 2.0;
        if (d >= 1.0) {
            discard;
        }
        float edgeFade = smoothstep(1.0, 0.70, d);
        float core = exp(-d * d * 12.0);
        float halo = pow(1.0 - d, 2.8) * 0.56 * edgeFade;
        rgb = mix(base.rgb, vec3(1.0), core * 0.52);
        a = (core * 0.94 + halo) * base.a;
    } else if (vUV.x < 3.5) {
        // MODE 1: Rich, smooth radial glow orb (Ghosts head core)
        vec2 p = vec2((vUV.x - 2.5) * 2.0, (vUV.y - 0.5) * 2.0);
        float r = length(p);
        if (r >= 1.0) {
            discard;
        }
        float edgeFade = smoothstep(1.0, 0.62, r);
        float core = exp(-r * r * 11.5);
        float halo = pow(1.0 - r, 2.6) * 0.55 * edgeFade;
        rgb = mix(base.rgb, vec3(1.0), core * 0.78);
        a = (core * 0.96 + halo) * base.a;
    } else if (vUV.x < 5.5) {
        // MODE 2: Bold 3D SDF hollow stadium/oval chain link with lush bloom
        vec2 p = vec2((vUV.x - 4.5) * 2.0, (vUV.y - 0.5) * 2.0);
        vec2 q = abs(p) - vec2(0.40, 0.14);
        float dCap = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - 0.30;
        float dRing = abs(dCap);

        float edgeFade = smoothstep(0.99, 0.64, max(abs(p.x), abs(p.y)));
        float body = smoothstep(0.155, 0.105, dRing);
        float halo = exp(-dRing * dRing * 18.0) * 0.52 * edgeFade;
        rgb = mix(base.rgb, vec3(1.0), body * 0.22);
        a = clamp(body * 0.94 + halo, 0.0, 1.0) * base.a;
    } else if (vUV.x < 7.5) {
        // MODE 3: Bold 3D SDF solid rounded capsule bridge link (interlocking edge-on link)
        vec2 p = vec2((vUV.x - 6.5) * 2.0, (vUV.y - 0.5) * 2.0);
        vec2 q = abs(p) - vec2(0.56, 0.0);
        float dBar = length(max(q, 0.0)) - 0.21;

        float edgeFade = smoothstep(0.99, 0.64, max(abs(p.x), abs(p.y)));
        float body = smoothstep(0.055, -0.025, dBar);
        float halo = exp(-max(dBar, 0.0) * max(dBar, 0.0) * 20.0) * 0.52 * edgeFade;
        rgb = mix(base.rgb, vec3(1.0), body * 0.34);
        a = clamp(body * 0.95 + halo, 0.0, 1.0) * base.a;
    } else if (vUV.x < 9.5) {
        // MODE 4: Pure volumetric Gaussian plasma splat (twist-free, bead-free Ghosts trail!)
        vec2 p = vec2((vUV.x - 8.5) * 2.0, (vUV.y - 0.5) * 2.0);
        float r2 = dot(p, p);
        if (r2 >= 1.0) {
            discard;
        }
        float r = sqrt(r2);
        float edgeFade = smoothstep(1.0, 0.62, r);
        float core = exp(-r2 * 13.5);
        float halo = exp(-r2 * 4.5) * edgeFade;
        rgb = mix(base.rgb, vec3(1.0), core * 0.26);
        a = (core * 0.22 + halo * 0.14) * base.a;
    } else {
        // MODE 5: Soft radial bloom aura (Crystals glow halo)
        vec2 p = vec2((vUV.x - 10.5) * 2.0, (vUV.y - 0.5) * 2.0);
        float r2 = dot(p, p);
        if (r2 >= 1.0) {
            discard;
        }
        float r = sqrt(r2);
        float edgeFade = smoothstep(1.0, 0.55, r);
        float glow = exp(-r2 * 4.8) * edgeFade;
        float core = exp(-r2 * 14.0);
        rgb = mix(base.rgb, vec3(1.0), core * 0.30);
        a = clamp(glow * 0.85 + core * 0.35, 0.0, 1.0) * base.a;
    }

    if (a <= 0.003) {
        discard;
    }
    fragColor = vec4(rgb, a);
}
