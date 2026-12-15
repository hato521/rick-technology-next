#version 150
uniform sampler2D Sampler0;
in vec4 tint;
in vec2 uv;
flat in int shell;
out vec4 fragColor;
void main() {
    if (texture(Sampler0,uv).a < .35) discard;
    if ((shell == 1 && gl_FrontFacing) || (shell == 0 && !gl_FrontFacing)) discard;
    fragColor = tint;
}
