#version 330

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

in vec3 Position;
in vec3 Normal;
in vec2 UV0;
in vec4 Color; // x = surfaceWetness, y = puddleAffinity / edgeSpill, z = skyLight, w = blockLight

out vec3 vRelPos;
out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUV;
out vec4 vData;
out vec4 vClipPos;

void main() {
    vec3 relPos = Position + OriginMinusCam.xyz;
    vec4 clip = ProjMat * ViewRotMat * vec4(relPos, 1.0);
    gl_Position = clip;
    vRelPos = relPos;
    vWorldPos = Position + OriginMod.xyz;
    vNormal = Normal;
    vUV = UV0;
    vData = Color;
    vClipPos = clip;
}
