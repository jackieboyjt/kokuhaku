#version 150

// The screen effects that need the picture itself (see client/fx/ScreenFx): torn bands, the colours pulled
// apart, blocks of the picture in the wrong place, the colour drained out, and the picture in negative.
uniform sampler2D DiffuseSampler;

uniform vec2 InSize;
uniform float Desat;
uniform float Invert;
// How far apart red and blue are pulled, in pixels.
uniform float Split;
// 0..1: how torn the picture is, and how many blocks have gone wrong.
uniform float Tear;
uniform float Blocks;
// A new number every couple of frames, so the tearing stutters rather than shimmers.
uniform float Seed;

in vec2 texCoord;

out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

void main() {
    vec2 uv = texCoord;
    bool wrong = false;
    if (Tear > 0.0) {
        // Wide bands slid sideways, and thin lines of picture slipped further.
        float band = floor(uv.y * 22.0);
        if (hash(vec2(band, Seed)) < Tear * 0.5) uv.x += (hash(vec2(band, Seed + 7.0)) - 0.5) * 0.22 * Tear;
        float line = floor(uv.y * 180.0);
        if (hash(vec2(line, Seed + 3.0)) < Tear * 0.18) uv.x += (hash(vec2(line, Seed + 11.0)) - 0.5) * 0.08;
    }
    if (Blocks > 0.0) {
        vec2 grid = vec2(18.0, 10.0);
        vec2 cell = floor(uv * grid);
        if (hash(cell + vec2(Seed * 1.7, Seed)) < Blocks * 0.14) {
            // A block of somewhere else entirely.
            vec2 from = floor(vec2(hash(cell + Seed + 2.0), hash(cell + Seed + 5.0)) * grid);
            uv = (from + fract(uv * grid)) / grid;
            wrong = true;
        }
    }
    uv = clamp(uv, vec2(0.0), vec2(1.0));
    float s = Split / max(InSize.x, 1.0);
    vec3 c = vec3(texture(DiffuseSampler, clamp(uv + vec2(s, 0.0), 0.0, 1.0)).r,
                  texture(DiffuseSampler, uv).g,
                  texture(DiffuseSampler, clamp(uv - vec2(s, 0.0), 0.0, 1.0)).b);
    if (wrong) {
        // Posterised, and its channels swapped round.
        c = floor(c * 3.0) / 3.0;
        c = hash(uv + Seed) < 0.5 ? c.brg : c.gbr;
    }
    float grey = dot(c, vec3(0.299, 0.587, 0.114));
    c = mix(c, vec3(grey), clamp(Desat, 0.0, 1.0));
    c = mix(c, vec3(1.0) - c, clamp(Invert, 0.0, 1.0));
    fragColor = vec4(c, 1.0);
}
