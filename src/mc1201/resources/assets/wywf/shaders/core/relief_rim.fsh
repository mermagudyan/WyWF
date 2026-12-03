#version 150

flat in vec3 Tint;
in vec2 UV;
out vec4 fragColor;

void main() {
    float fade = 1.0 - clamp(UV.y / 8.0, 0.0, 1.0);
    fragColor = vec4(Tint, fade * fade * (3.0 - 2.0 * fade));
}
