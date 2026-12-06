#version 150

// One direction of a nine-wide gaussian in five taps: the buffer's linear filtering
// blends each pair of neighbours in a single read.
uniform sampler2D DiffuseSampler;

uniform vec2 InSize;
uniform vec2 BlurDir;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec2 near = BlurDir * 1.3846 / InSize;
    vec2 far = BlurDir * 3.2308 / InSize;
    vec3 sum = texture(DiffuseSampler, texCoord).rgb * 0.2270
             + (texture(DiffuseSampler, texCoord + near).rgb + texture(DiffuseSampler, texCoord - near).rgb) * 0.3162
             + (texture(DiffuseSampler, texCoord + far).rgb + texture(DiffuseSampler, texCoord - far).rgb) * 0.0703;
    fragColor = vec4(sum, 1.0);
}
