#version 330

uniform sampler2D Sampler0;

layout(std140) uniform MotionBlur {
    vec3 CameraRotation;
    vec2 ProjectionScale;
};

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec2 size = vec2(textureSize(Sampler0, 0));
    vec2 ndc = texCoord * 2.0 - 1.0;
    vec3 ray = vec3(ndc / ProjectionScale, -1.0);
    vec3 rayMotion = cross(CameraRotation, ray);
    vec2 motion = 0.5 * (rayMotion.xy * ProjectionScale + ndc * rayMotion.z);

    // Limit the smear during quick flicks and shorten it smoothly at the frame edges.
    float span = length(motion * size);
    float spanLimit = 0.045 * min(size.x, size.y);
    motion *= min(1.0, spanLimit / max(span, 0.001));
    vec2 edgeRoom = max(min(texCoord, 1.0 - texCoord) - 0.5 / size, vec2(0.0));
    vec2 edgeScale = 2.0 * edgeRoom / max(abs(motion), vec2(0.000001));
    float edgeFactor = min(1.0, min(edgeScale.x, edgeScale.y));
    motion *= edgeFactor;
    span = min(span, spanLimit) * edgeFactor;

    vec4 center = texture(Sampler0, texCoord);
    if (span < 0.5) {
        fragColor = center;
        return;
    }
    if (span <= 6.0) {
        vec2 nearOffset = motion * 0.18;
        vec2 farOffset = motion * 0.42;
        vec3 nearColor = texture(Sampler0, texCoord + nearOffset).rgb + texture(Sampler0, texCoord - nearOffset).rgb;
        vec3 farColor = texture(Sampler0, texCoord + farOffset).rgb + texture(Sampler0, texCoord - farOffset).rgb;
        vec3 color = center.rgb * 0.20 + nearColor * 0.29 + farColor * 0.11;
        fragColor = vec4(mix(center.rgb, color, smoothstep(0.5, 1.5, span)), center.a);
        return;
    }
    vec3 color = center.rgb * 0.20;
    const float weights[4] = float[4](0.17, 0.12, 0.075, 0.035);
    for (int step = 0; step < 4; step++) {
        vec2 offset = motion * (float(step + 1) * 0.125);
        color += (texture(Sampler0, texCoord + offset).rgb + texture(Sampler0, texCoord - offset).rgb) * weights[step];
    }
    fragColor = vec4(color, center.a);
}
