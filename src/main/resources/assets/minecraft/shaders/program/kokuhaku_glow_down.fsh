#version 150

// Halves the picture and keeps only what's bright enough to glow: the sky round the sun,
// white cloud, lamps and lit windows. Four taps, one for each pixel of a two-by-two block.
uniform sampler2D DiffuseSampler;

uniform vec2 InSize;
uniform float Threshold;

in vec2 texCoord;

out vec4 fragColor;

vec3 bright(vec3 c) {
    c *= c;
    // By brightness, not the strongest channel, so a deep blue sky doesn't glow.
    float peak = dot(c, vec3(0.2126, 0.7152, 0.0722));
    // A soft knee, so nothing pops in and out of glowing as it crosses the line.
    float knee = clamp(peak - Threshold + 0.2, 0.0, 0.4);
    float keep = max(knee * knee / 0.8, peak - Threshold) / max(peak, 0.0001);
    return c * keep;
}

void main() {
    vec2 h = 0.5 / InSize;
    vec3 sum = bright(texture(DiffuseSampler, texCoord + vec2(-h.x, -h.y)).rgb)
             + bright(texture(DiffuseSampler, texCoord + vec2( h.x, -h.y)).rgb)
             + bright(texture(DiffuseSampler, texCoord + vec2(-h.x,  h.y)).rgb)
             + bright(texture(DiffuseSampler, texCoord + vec2( h.x,  h.y)).rgb);
    fragColor = vec4(sum * 0.25, 1.0);
}
