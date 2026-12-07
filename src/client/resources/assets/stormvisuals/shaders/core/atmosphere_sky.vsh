#version 330

out vec2 vNdc;

void main() {
    // Fullscreen triangle at Reverse-Z far plane (z = 0.0 -> matches sky pixels ONLY with CompareOp.EQUAL)
    vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    vec2 ndc = uv * 2.0 - 1.0;
    gl_Position = vec4(ndc, 0.0, 1.0);
    vNdc = ndc;
}
