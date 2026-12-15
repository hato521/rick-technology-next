#version 150
uniform sampler2D Sampler0;
uniform vec3 Transit;
uniform vec3 Tint;
in vec2 uv;
out vec4 fragColor;
void main() {
    float t = Transit.x;
    vec2 p = (uv - .5) * 2;
    float edge = smoothstep(.24,.96, length(p));
    p.x *= Transit.z;
    float boost = max(Transit.y-1.0,0.0);
    float ring = length(p) * 24 - t * 1.95 + (2.2+2.8*boost) * sin(atan(p.y,p.x)*3+t*.38);
    float fade = smoothstep(0,2.5,t) * (1.0-smoothstep(6.6,11,t)) * Transit.y * edge;
    float wave = sin(ring);
    vec2 bend = vec2(cos(ring*1.04),wave) * (.0065 * smoothstep(3.7,6,t) * fade);
    vec3 scene = texture(Sampler0,clamp(uv+bend,vec2(.001),vec2(.999))).rgb;
    float line = smoothstep(.50,1.0,wave);
    vec3 hue = mix(Tint,vec3(1),line*(.69-.38*boost));
    hue = clamp(mix(vec3(dot(hue,vec3(.2126,.7152,.0722))),hue,1.0+.65*boost),0.0,1.0);
    fragColor = vec4(mix(scene,hue,fade*(.08+.24*line)),1);
}
