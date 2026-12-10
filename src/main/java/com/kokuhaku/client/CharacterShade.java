package com.kokuhaku.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Shades a character a corner at a time, the way the blocks round her are shaded, instead of one light for the
 * whole of her. The game lights a mob from a single light level and two fixed lamps in the sky, so a face goes
 * half as dark just by turning east, and nothing about her knows where the street lamp is.
 *
 * Here each corner of her takes the light from just off its own face, smoothly, out of the light round her: the
 * side towards a lamp is lit by it and the side away is in her own shadow; faces up to the sky are lighter than
 * faces down to the ground; she darkens towards her feet and under her arms, where the light doesn't get, and
 * where she's up against a wall; and in daylight the side away from the sun is a shade darker. Her colours carry
 * all of it, so the game's own two lamps are told every face is lit from the front and stand aside.
 *
 * With a shader pack on, the pack lights her itself, with real shadows, and needs her own normals to do it, so
 * none of this is used then.
 */
public final class CharacterShade implements VertexConsumer {
    /** The light round her, a block either side and from under her feet to over her head. */
    private static final int SPAN = 5, LOW = 1;
    /** How far off each face its light is taken from: far enough that the side away from a lamp is in the shade. */
    private static final float OFF_FACE = 0.55f;
    /** How far each corner's own light can wander from hers, in light levels, either way. */
    private static final float SPREAD = 2.2f;

    private static final CharacterShade INSTANCE = new CharacterShade();
    /** Developer testing only (KOKUHAKU_SHADE=off): the old flat lighting, for a picture to set against. */
    private static final boolean OFF_FOR_TESTING = DevShots.ON && "off".equals(System.getenv("KOKUHAKU_SHADE"));

    private VertexConsumer out;
    private final Matrix4f toLocal = new Matrix4f();
    private final Matrix3f toWorld = new Matrix3f();
    private float upX, upY, upZ;
    /** From her feet to where the renderer was handed her; and her feet, in the box's own coordinates. */
    private float ox, oy, oz, cx, cy, cz;
    private int bx, by, bz;
    private final float[] block = new float[SPAN * SPAN * SPAN], sky = new float[SPAN * SPAN * SPAN];
    private final boolean[] solid = new boolean[SPAN * SPAN * SPAN];
    private float meanBlock, meanSky, skyCap;
    private float sunX, sunY, sunZ, sunW;
    private float lampX, lampY, lampZ, lampW;
    private boolean upright;
    /** Down her hall: the lanterns' warm pool is on her, and their light catches the edges of her against the dark. */
    private boolean hallLit;
    /** How much the lantern light lifts her, in light levels, the least she's lit by, and how much more her edges catch. */
    private static final float HALL_POOL = 2.5f, HALL_LEAST = 10.5f, HALL_RIM = 4.5f;
    /** What the last corner's light came to, while it's being written. */
    private float sampledBlock, sampledSky, open;

    private CharacterShade() {
    }

    /** Whether to shade characters here at all: not under a shader pack, and only in a world. */
    public static boolean on() {
        return MinecraftClient.getInstance().world != null && !Shaders.packInUse() && !OFF_FOR_TESTING;
    }

    /**
     * Ready to shade one character. entry is the matrices as the renderer was handed them, before anything's been
     * done to them: the camera's turn and the step out to her. origin is where she was handed to us; at is where
     * she's really drawn and standing (her feet). light is her own light, as CharacterLight made it.
     * upright: stood or sat, so her middle runs up and down (not lying, or dragged along a floor).
     */
    public static VertexConsumer wrap(VertexConsumer out, MatrixStack.Entry entry, Vec3d origin, Vec3d at, int light, boolean upright, float tickDelta) {
        CharacterShade s = INSTANCE;
        s.out = out;
        s.toLocal.set(entry.getPositionMatrix()).invert();
        s.toWorld.set(entry.getNormalMatrix()).invert();
        // The world's up, as the camera sees it: a face pointing there is lit full by both the game's own lamps.
        Matrix3f view = entry.getNormalMatrix();
        float ux = view.m10, uy = view.m11, uz = view.m12;
        float len = MathHelper.sqrt(ux * ux + uy * uy + uz * uz);
        s.upX = ux / len;
        s.upY = uy / len;
        s.upZ = uz / len;
        s.ox = (float) (origin.x - at.x);
        s.oy = (float) (origin.y - at.y);
        s.oz = (float) (origin.z - at.z);
        s.upright = upright;
        s.meanBlock = (light & 0xFFFF) / 16f;
        s.meanSky = (light >>> 16 & 0xFFFF) / 16f;
        s.skyCap = s.meanSky + 1.5f;
        s.gather(at, tickDelta);
        s.hallLit = Cutscene.active() && Cutscene.type() == Cutscene.Type.DRAG;
        return s;
    }

    /** The same character, on into another buffer: her glasses, say. */
    public static VertexConsumer again(VertexConsumer out) {
        INSTANCE.out = out;
        return INSTANCE;
    }

    private int at(int x, int y, int z) {
        return (x * SPAN + y) * SPAN + z;
    }

    private void gather(Vec3d at, float tickDelta) {
        ClientWorld world = MinecraftClient.getInstance().world;
        BlockPos feet = BlockPos.ofFloored(at.x, at.y + 0.2, at.z);
        bx = feet.getX() - SPAN / 2;
        by = feet.getY() - LOW;
        bz = feet.getZ() - SPAN / 2;
        // Her feet, in the box: its coordinates are block centres.
        cx = (float) (at.x - bx - 0.5);
        cy = (float) (at.y - by - 0.5);
        cz = (float) (at.z - bz - 0.5);
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int x = 0; x < SPAN; x++) {
            for (int y = 0; y < SPAN; y++) {
                for (int z = 0; z < SPAN; z++) {
                    p.set(bx + x, by + y, bz + z);
                    int i = at(x, y, z);
                    solid[i] = world.getBlockState(p).isOpaqueFullCube(world, p);
                    block[i] = world.getLightLevel(LightType.BLOCK, p);
                    sky[i] = world.getLightLevel(LightType.SKY, p);
                }
            }
        }
        // Which way the lamp light comes from: up the slope of it across her, at her middle.
        float gx = 0, gy = 0, gz = 0;
        for (int y = 1; y <= 2; y++) {
            gx += slope(at(3, y, 2), at(1, y, 2), at(2, y, 2));
            gz += slope(at(2, y, 3), at(2, y, 1), at(2, y, 2));
        }
        gy = slope(at(2, 3, 2), at(2, 0, 2), at(2, 1, 2));
        float g = MathHelper.sqrt(gx * gx + gy * gy + gz * gz);
        // Only when it's lamp light she's in, not the day's: how much more of it there is than sky.
        float daylight = meanSky - world.getAmbientDarkness();
        float lamps = MathHelper.clamp((meanBlock - Math.max(0f, daylight)) / 4f + 0.25f, 0f, 1f);
        lampW = g < 0.05f ? 0f : MathHelper.clamp(g / 2.5f, 0f, 1f) * lamps;
        if (g >= 0.05f) {
            lampX = gx / g;
            lampY = gy / g;
            lampZ = gz / g;
        }
        // The sun, from the east in the morning to the west in the evening, while it's up and she's out under it.
        float angle = world.getSkyAngle(tickDelta) * MathHelper.TAU;
        sunX = -MathHelper.sin(angle);
        sunY = MathHelper.cos(angle);
        sunZ = 0f;
        float clear = 1f - world.getRainGradient(tickDelta) * 0.85f;
        sunW = MathHelper.clamp(sunY * 4f, 0f, 1f) * MathHelper.clamp((meanSky - 9f) / 5f, 0f, 1f) * clear * (1f - MathHelper.clamp(meanBlock / 15f, 0f, 1f) * 0.5f);
    }

    /** Levels a block, from b to a across her; a wall on either side counts as her own light. */
    private float slope(int a, int b, int mid) {
        float la = solid[a] ? block[mid] : block[a], lb = solid[b] ? block[mid] : block[b];
        return (la - lb) / 2f;
    }

    /** Her light at a point, in the box's own blocks, smoothly between block centres; walls left out, and counted. */
    private void sample(float x, float y, float z) {
        x = MathHelper.clamp(x, 0f, SPAN - 1.001f);
        y = MathHelper.clamp(y, 0f, SPAN - 1.001f);
        z = MathHelper.clamp(z, 0f, SPAN - 1.001f);
        int x0 = (int) x, y0 = (int) y, z0 = (int) z;
        float tx = x - x0, ty = y - y0, tz = z - z0;
        float b = 0, s = 0, w = 0;
        for (int i = 0; i < 8; i++) {
            int dx = i & 1, dy = i >> 1 & 1, dz = i >> 2 & 1;
            float k = (dx == 0 ? 1 - tx : tx) * (dy == 0 ? 1 - ty : ty) * (dz == 0 ? 1 - tz : tz);
            int c = at(x0 + dx, y0 + dy, z0 + dz);
            if (solid[c]) continue;
            b += block[c] * k;
            s += sky[c] * k;
            w += k;
        }
        open = w;
        if (w < 0.02f) {
            sampledBlock = meanBlock;
            sampledSky = meanSky;
        } else {
            sampledBlock = b / w;
            sampledSky = s / w;
        }
    }

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    @Override
    public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        // Back out of the camera: where this corner is, from her feet, and which way its face looks, in the world.
        float lx = toLocal.m00() * x + toLocal.m10() * y + toLocal.m20() * z + toLocal.m30() + ox;
        float ly = toLocal.m01() * x + toLocal.m11() * y + toLocal.m21() * z + toLocal.m31() + oy;
        float lz = toLocal.m02() * x + toLocal.m12() * y + toLocal.m22() * z + toLocal.m32() + oz;
        float wx = toWorld.m00 * nx + toWorld.m10 * ny + toWorld.m20 * nz;
        float wy = toWorld.m01 * nx + toWorld.m11 * ny + toWorld.m21 * nz;
        float wz = toWorld.m02 * nx + toWorld.m12 * ny + toWorld.m22 * nz;
        float n = MathHelper.sqrt(wx * wx + wy * wy + wz * wz);
        if (n > 1e-4f) {
            wx /= n;
            wy /= n;
            wz /= n;
        }
        sample(cx + lx + wx * OFF_FACE, cy + ly + wy * OFF_FACE, cz + lz + wz * OFF_FACE);
        float bl = MathHelper.clamp(sampledBlock, meanBlock - SPREAD, meanBlock + SPREAD);
        float sk = Math.min(MathHelper.clamp(sampledSky, meanSky - SPREAD, meanSky + SPREAD), skyCap);
        int packed = MathHelper.clamp(Math.round(bl * 16), 0, 240) | MathHelper.clamp(Math.round(sk * 16), 0, 240) << 16;

        float shade = shade(wx, wy, wz, lx, lz, ly);
        if (hallLit) {
            // Edge on to your eyes, a face catches the lamps behind it: the outline of her shows against the hall.
            // Everything else is only a little lifted out of the dark, so she's still mostly shadow.
            float vl = MathHelper.sqrt(x * x + y * y + z * z), nl = MathHelper.sqrt(nx * nx + ny * ny + nz * nz);
            float facing = vl > 1e-4f && nl > 1e-4f ? Math.abs((x * nx + y * ny + z * nz) / (vl * nl)) : 1f;
            float rim = (1f - facing) * (1f - facing);
            float lit = Math.max(bl + HALL_POOL, HALL_LEAST) + HALL_RIM * rim;
            packed = MathHelper.clamp(Math.round(Math.min(15f, lit) * 16), 0, 240) | (packed & 0xFFFF0000);
            shade = Math.min(1f, shade + 0.12f + 0.3f * rim);
        }
        out.vertex(x, y, z, red * shade, green * shade, blue * shade, alpha, u, v, overlay, packed, upX, upY, upZ);
    }

    /** How much light falls on a corner: the sky over it, the lamp or the sun to one side of it, and what's in the way. */
    private float shade(float wx, float wy, float wz, float lx, float lz, float h) {
        // Open sky above, the ground below: up-facing faces get all of it, the undersides about half.
        float f = 0.62f + 0.38f * (0.5f + 0.5f * wy);
        if (sunW > 0f) f *= 1f - sunW * 0.2f * (1f - Math.max(0f, wx * sunX + wy * sunY + wz * sunZ));
        if (lampW > 0f) f *= 1f - lampW * 0.24f * (1f - Math.max(0f, wx * lampX + wy * lampY + wz * lampZ));
        if (upright) {
            // Darker towards her feet, and right down by the ground, where the light doesn't get in.
            f *= 0.84f + 0.16f * smooth(h / 1.5f);
            f *= 0.86f + 0.14f * smooth(h / 0.28f);
            // In under her arms: faces turned in towards her middle, close to it.
            float r = MathHelper.sqrt(lx * lx + lz * lz);
            if (r > 0.04f) {
                float inward = Math.max(0f, -(wx * lx + wz * lz) / r) * (1f - smooth((r - 0.2f) / 0.14f));
                f *= 1f - 0.24f * inward;
            }
        }
        // Up against a wall, or with something over her.
        f *= 0.74f + 0.26f * open;
        return Math.max(f, 0.4f);
    }

    @Override
    public VertexConsumer vertex(double x, double y, double z) {
        return out.vertex(x, y, z);
    }

    @Override
    public VertexConsumer color(int r, int g, int b, int a) {
        return out.color(r, g, b, a);
    }

    @Override
    public VertexConsumer texture(float u, float v) {
        return out.texture(u, v);
    }

    @Override
    public VertexConsumer overlay(int u, int v) {
        return out.overlay(u, v);
    }

    @Override
    public VertexConsumer light(int u, int v) {
        return out.light(u, v);
    }

    @Override
    public VertexConsumer normal(float x, float y, float z) {
        return out.normal(x, y, z);
    }

    @Override
    public void next() {
        out.next();
    }

    @Override
    public void fixedColor(int r, int g, int b, int a) {
        out.fixedColor(r, g, b, a);
    }

    @Override
    public void unfixColor() {
        out.unfixColor();
    }
}
