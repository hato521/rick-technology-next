#version 150
uniform sampler2D PixelAtlas;
uniform vec4 Tile;
uniform vec3 BaseColor;
uniform vec3 SurfaceColor;
uniform vec3 HighlightColor;
uniform float Grid;
in vec2 uv;
out vec4 fragColor;

void main() {
    // Snap in membrane space before rotation. The squares stay attached to the door.
    vec2 p = (floor(uv * Grid) + .5) * (2.0 / Grid) - 1.0;
    if (dot(p,p) > .90) discard;
    vec2 brush = mat2(Tile.x, -Tile.y, Tile.y, Tile.x) * p;
    vec4 mask = textureLod(PixelAtlas, Tile.zw + brush * .0625, 0.0);
    if (mask.a < .5) discard;
    vec3 rgb = mask.r * BaseColor + mask.g * SurfaceColor + mask.b * HighlightColor;
    fragColor = vec4(floor(rgb * 16.0 + .5) * .0625, 1.0);
}
