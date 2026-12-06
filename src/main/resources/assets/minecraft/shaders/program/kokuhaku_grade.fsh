#version 150

// The whole look in one pass over the finished world: haze in the distance, glow, a film
// shoulder for the highlights, colour by time of day and weather, a vignette and grain.
uniform sampler2D DiffuseSampler;
uniform sampler2D GlowSampler;
uniform sampler2D DepthSampler;
uniform sampler2D HandDepthSampler;

uniform vec2 OutSize;
uniform float Time;
uniform float Strength;
// Daylight, golden hour, rain and snow, each 0 to 1.
uniform vec4 Sky;
// The game's own fog colour this frame, so the haze sits with the sky behind it.
uniform vec3 Air;
// The near and far clip distances, to turn depth back into blocks.
uniform vec2 Planes;
uniform float GlowStrength;

in vec2 texCoord;

out vec4 fragColor;

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float hash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

void main() {
    vec4 original = texture(DiffuseSampler, texCoord);
    vec3 src = original.rgb;
    float day = Sky.x, dusk = Sky.y, snow = Sky.w;
    float wet = max(Sky.z, snow);
    float night = 1.0 - day;

    // Near enough to linear light, so haze and glow add up the way light does.
    vec3 c = src * src;

    // How far away this pixel is, in blocks. The world's depth was kept from before the
    // hand was drawn; the hand's own is still in the main buffer, so take the nearer.
    float d = min(texture(DepthSampler, texCoord).r, texture(HandDepthSampler, texCoord).r);
    float n = Planes.x, f = Planes.y;
    float dist = 2.0 * n * f / (f + n - (d * 2.0 - 1.0) * (f - n));
    float land = step(d, 0.99999);

    // Aerial perspective: far hills go blue by day, gold at sunset, grey in rain and
    // white in snow, and at night the dark swallows them.
    vec3 tint = mix(vec3(0.62, 0.74, 0.92), vec3(0.96, 0.72, 0.55), dusk);
    tint = mix(tint, vec3(0.74, 0.77, 0.81), wet);
    tint = mix(tint, vec3(0.88, 0.90, 0.94), snow);
    tint *= mix(0.10, 1.0, day);
    vec3 air = mix(tint, Air, 0.4);
    air *= air;
    float reach = mix(1.0 / 220.0, 1.0 / 120.0, wet);
    float haze = (1.0 - exp(-max(dist - 16.0, 0.0) * reach)) * mix(0.5, 0.62, wet) * land;
    c = mix(c, air, haze);

    c += texture(GlowSampler, texCoord).rgb * GlowStrength;

    // A film shoulder: everything below it stays as it was, and anything brighter rolls
    // off into white instead of clipping flat.
    vec3 over = max(c - 0.8, 0.0);
    c = min(c, 0.8) + 0.2 * (1.0 - exp(-over / 0.2));

    vec3 g = sqrt(c);

    // Warm light and cool shade, gold at sunset. At night everything goes cold.
    vec3 shade = mix(vec3(0.96, 0.99, 1.05), vec3(0.86, 0.94, 1.14), night);
    vec3 light = mix(vec3(1.04, 1.00, 0.95), vec3(1.10, 0.98, 0.86), dusk);
    light = mix(light, vec3(0.93, 0.98, 1.08), night);
    shade = mix(shade, vec3(0.97, 0.99, 1.03), wet * day);
    light = mix(light, vec3(0.99, 1.00, 1.01), wet * day);
    g *= mix(shade, light, smoothstep(0.05, 0.75, luma(g)));

    // A touch richer by day; drained at night and in the rain.
    float sat = 1.08 - 0.30 * night - 0.14 * wet;
    g = mix(vec3(luma(g)), g, sat);

    // A gentle S-curve, a little stronger at night.
    g = clamp(g, 0.0, 1.0);
    g = mix(g, g * g * (3.0 - 2.0 * g), 0.16 + 0.10 * night);

    // Blacks lifted a little, and towards blue, like film.
    vec3 lift = mix(vec3(0.016, 0.019, 0.026), vec3(0.008, 0.012, 0.028), night);
    g = lift + g * (1.0 - lift);

    // The corners darken, more at night.
    vec2 v = (texCoord - 0.5) * vec2(1.0, 0.85);
    g *= 1.0 - (0.20 + 0.16 * night) * smoothstep(0.28, 0.75, length(v));

    // Grain, mostly in the mid-tones, and more of it in the dark. It also hides banding.
    float grain = hash(gl_FragCoord.xy + fract(Time * 0.731) * vec2(1931.0, 677.0)) - 0.5;
    g += grain * (0.014 + 0.012 * night) * (1.0 - abs(luma(g) * 2.0 - 1.0) * 0.7);

    // Alpha stays as the world left it: things drawn after may blend against it.
    fragColor = vec4(mix(src, g, Strength), original.a);
}
