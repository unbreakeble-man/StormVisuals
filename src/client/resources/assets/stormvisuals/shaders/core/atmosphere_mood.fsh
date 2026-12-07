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

in vec2 vNdc;
out vec4 fragColor;

void main() {
    float fade = WeatherTint.a * SkyColor.a;
    if (fade <= 0.004) {
        discard;
    }

    float isSnow = Params1.z;
    float day = SunDir.w;
    float vig = smoothstep(0.35, 1.45, length(vNdc));

    if (isSnow < 0.5) {
        // Cool moody stormy rain atmosphere wash & subtle misty edge vignette
        vec3 stormTint = mix(vec3(0.05, 0.07, 0.11), vec3(0.24, 0.30, 0.38), day);
        float a = (0.11 + vig * 0.09) * fade;
        fragColor = vec4(stormTint, a);
    } else {
        // Crisp frosty luminous winter air wash & soft icy edge vignette
        vec3 snowTint = mix(vec3(0.10, 0.15, 0.24), vec3(0.76, 0.84, 0.94), day);
        float a = (0.08 + vig * 0.08) * fade;
        fragColor = vec4(snowTint, a);
    }
}
