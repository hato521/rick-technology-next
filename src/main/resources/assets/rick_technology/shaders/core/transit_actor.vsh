#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec4 tint;
out vec2 uv;
flat out int shell;
void main() {
    shell = UV2.x > 100 ? 1 : 0;
    vec3 p = Position;
    if (shell == 1) p += normalize(Normal) * (.024 + .014 * Color.a);
    gl_Position = ProjMat * ModelViewMat * vec4(p,1);
    if (shell == 0) gl_Position.z -= .000015 * gl_Position.w;
    tint = Color;
    uv = UV0;
}
