#version 150

uniform sampler2D Sampler0;
uniform vec4 Lens;       // logical size, corner radius, active control emphasis
uniform float Opacity;
uniform vec4 View;       // origin and size of captured GUI viewport in device pixels
uniform vec4 Pigment;    // accent and refraction strength
uniform vec4 Surface;    // pointer viewport UV, sheet capture, raised control
in vec2 localUV;
out vec4 fragColor;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

// Match the optical footprint to the GUI scale, including a full-size MSAA resolve.
// Level zero keeps the thin rim clear. The larger levels filter foliage and lettering
// before the nine taps so the centre does not show multiple copies of the background.
vec3 diffuse(vec2 uv, vec2 stepUV) {
    float lod = clamp(log2(stepUV.x * float(textureSize(Sampler0, 0).x)), 0.0, 2.0);
    vec2 dx = vec2(stepUV.x, 0.0), dy = vec2(0.0, stepUV.y);
    vec3 c = 4.0 * textureLod(Sampler0, uv, lod).rgb;
    c += 2.0 * (textureLod(Sampler0, uv + dx, lod).rgb + textureLod(Sampler0, uv - dx, lod).rgb
              + textureLod(Sampler0, uv + dy, lod).rgb + textureLod(Sampler0, uv - dy, lod).rgb);
    c += textureLod(Sampler0, uv + dx + dy, lod).rgb + textureLod(Sampler0, uv - dx - dy, lod).rgb
       + textureLod(Sampler0, uv - dx + dy, lod).rgb + textureLod(Sampler0, uv + dx - dy, lod).rgb;
    return c * 0.0625;
}

void main() {
    vec2 halfSize = Lens.xy * 0.5;
    vec2 position = (localUV - 0.5) * Lens.xy;
    float radius = min(Lens.z, min(halfSize.x, halfSize.y));
    vec2 corner = abs(position) - halfSize + radius;
    vec2 outside = max(corner, 0.0);
    float sd = length(outside) + min(max(corner.x, corner.y), 0.0) - radius;
    float aa = max(fwidth(sd), 0.1);
    vec2 pixelStep = max(vec2(0.1), vec2(length(dFdx(position)), length(dFdy(position))));
    vec2 unit = 1.0 / (pixelStep * View.zw);
    vec2 screen = (gl_FragCoord.xy - View.xy) / View.zw;
    float coverage = clamp(0.5 - sd / aa, 0.0, 1.0);

    float sheet = Surface.z, control = Surface.w, strong = Pigment.a;
    if (coverage <= 0.0) {
        float falloff = max(0.0, 1.0 - sd / mix(9.0, 2.0, control));
        if (falloff <= 0.0) discard;
        float shadow = falloff * falloff * (0.13 + localUV.y * 0.23);
        fragColor = vec4(0.014, 0.023, 0.042, shadow * Opacity);
        return;
    }
    float depth = max(0.0, -sd);
    vec2 face = corner.x > corner.y ? vec2(1.0,0.0) : vec2(0.0,1.0);
    vec2 normal = sign(position) * (dot(outside,outside) > 0.0 ? normalize(outside) : face);
    vec2 outward = vec2(normal.x, -normal.y);
    vec2 toPointer = (Surface.xy - screen) / unit;
    float spot = exp(-dot(toPointer,toPointer) / mix(6200.0, 1300.0, control));

    // A rounded lip turns the image back on itself just inside the contour.
    // Scale the bend down on short capsules so the two edges never meet under a label.
    float width = min(min(halfSize.x, halfSize.y), mix(21.0 + 10.0 * strong, 5.0 + strong, control));
    float slope = clamp(1.0 - depth / width, 0.0, 1.0);
    float roll = slope * slope * (2.0 - slope);
    float offset = mix(22.5 + strong * 14.0, 6.5 + strong * 3.0, control);
    // Blend the normals further inside large lenses: the bend can reach past the corner radius.
    vec2 arc = max(abs(position) - halfSize + width, 0.0);
    vec2 bend = width <= radius ? normal : sign(position) * arc / max(length(arc), 0.001);
    // Curvature along the long axis keeps a straight roofline from forming a second flat strip.
    // Only the edge responds to the pointer, leaving the reading area still.
    vec2 tangent = vec2(-bend.y, bend.x);
    float along = dot(tangent, position / halfSize);
    float bow = 1.0 - along * along;
    float tilt = dot(tangent, vec2(toPointer.x, -toPointer.y) / max(halfSize, vec2(32.0)));
    bend = bend * (0.76 + 0.25 * bow + 0.13 * spot)
         + tangent * (0.48 * along - 0.18 * clamp(tilt, -1.0, 1.0));
    vec2 ray = vec2(bend.x, -bend.y) * unit * offset * roll;
    vec2 base = screen - vec2(position.x, -position.y) * unit * mix(0.022, 0.035, strong) * (1.0 - control);
    vec2 uv = base - ray;
    float spread = mix(2.65 - 0.38 * control, 6.6, sheet);
    vec3 scene = diffuse(uv, unit * mix(spread, 1.10 + sheet * 1.6, slope));
    if (slope > 0.0) {
        // Only the turned edge splits colour; text is drawn afterwards in native GUI pixels.
        vec2 fringe = ray * (0.046 - 0.010 * strong);
        float lod = 0.65 + sheet;
        vec3 prism = vec3(textureLod(Sampler0, uv - fringe, lod).r,
                          textureLod(Sampler0, uv, lod).g,
                          textureLod(Sampler0, uv + fringe, lod).b);
        scene = mix(scene, prism, roll * 0.48);
    }

    // Retain the scene's hue and lift dark detail. Compress the brightest backgrounds
    // under text independently of the light/strong refraction setting.
    float luma = dot(scene, LUMA);
    float gain = 1.22 / (1.0 + 2.06 * luma);
    vec3 light = max(vec3(0.0), luma + (scene - luma) * 1.31);
    vec3 body = light * gain + vec3(0.040,0.056,0.079);
    body = mix(body, light * 0.60 + vec3(0.062,0.085,0.12), sheet);
    body = mix(body, body * 0.59 + vec3(0.104,0.123,0.148), control);
    body += Pigment.rgb * Lens.w * (0.080 + 0.040 * control);
    body += vec3(0.80,0.92,1.0) * (0.016 + 0.108 * control) * (1.0 - localUV.y);
    body = mix(body, scene, roll * (0.48 - 0.20 * control));
    body += vec3(0.84,0.93,1.0) * spot * (0.019 + 0.044 * control);

    // Two opposing soft reflections travel around the rounded contour as the pointer moves.
    vec2 key = normalize(vec2(-0.56,0.84) + (Surface.xy - 0.5) * 0.68);
    float alignment = dot(outward, key);
    float streak = dot(localUV - 0.5, vec2(0.78, -0.62)) + dot(Surface.xy - 0.5, vec2(0.38,0.28));
    float reflection = pow(abs(alignment), 5.0);
    float beam = exp(-streak * streak * 22.0);
    float highlight = clamp(0.035 + reflection * 0.82 + beam * 0.54 + spot * 0.56, 0.0, 1.0);
    float lip = min(radius, mix(7.5, 3.5, control));
    float inner = 1.0 - smoothstep(0.0, 1.0, abs(depth - lip * 0.54) / (lip * 0.54));
    body *= 1.0 - inner * (0.10 + 0.19 * (1.0 - highlight) + 0.065 * normal.y);
    vec3 glint = mix(vec3(0.86,0.95,1.0), Pigment.rgb, Lens.w * 0.21);
    float edge = 1.0 - smoothstep(0.0, lip, depth);
    body += glint * (0.040 + 0.28 * highlight) * edge * edge;
    float focus = 1.0 - smoothstep(0.0, 0.28, abs(slope - 0.53));
    body += glint * focus * (0.022 + 0.044 * highlight) * (1.0 - control);
    body += glint * beam * (0.018 + 0.040 * control);
    float rim = 1.0 - smoothstep(0.53 - aa * 0.5, 0.78 + aa * 0.5, depth);
    body = mix(body, glint, rim * (0.15 + 0.79 * highlight));
    fragColor = vec4(body, coverage * Opacity);
}

