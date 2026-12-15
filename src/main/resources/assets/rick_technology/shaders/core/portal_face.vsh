#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec2 uv;

void main() {
    float offset = (round(Color.a * 255.0) - 128.0) / 127.0;
    vec4 viewPosition = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPosition;
    if (offset != 0.0) {
        vec3 normal = mat3(ModelViewMat) * Normal;
        float side = dot(normal, viewPosition.xyz);
        vec4 bent = ProjMat * (viewPosition + vec4(normal * offset, 0.0));
        // From the outer side, inward motion keeps the nominal face depth at the new
        // screen position. A backing wall no longer bites into the bent texture, while
        // foreground blocks can still obscure the door and the rear uses actual depth.
        if (offset < 0.0 && side < -.001 && bent.w > .001) {
            vec4 facePlane = transpose(inverse(ProjMat)) * vec4(normal, -side);
            if (abs(facePlane.z) > .0001) {
                float outsideDepth = -(dot(facePlane.xy, bent.xy) + facePlane.w * bent.w) / facePlane.z;
                bent.z = min(bent.z, outsideDepth);
            }
        }
        gl_Position = bent;
    }
    uv = UV0;

}
