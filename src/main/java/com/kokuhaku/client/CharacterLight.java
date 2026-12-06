package com.kokuhaku.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;

/**
 * Lights a character the way the blocks round her are lit, so she sits in the scene instead of
 * standing out of it like a cut-out. Vanilla lights a mob from the single block at her feet, at
 * full strength, with no shade from the walls beside her; blocks get smooth light and corner
 * shadow. Here the light is averaged over her height and the air round her, walls and overhangs
 * close by shade her a little, and the open sky colours her the way it colours the ground:
 * cool at night and in the rain, warm at sunset.
 */
public final class CharacterLight {
    private CharacterLight() {}

    /** Smoothed light, packed for the lightmap (fractional levels, like smooth-lit blocks). */
    public static int light;
    /** Colour to multiply her by. */
    public static float r = 1f, g = 1f, b = 1f;

    private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    public static void sample(Entity entity, Vec3d at, float tickDelta, int vanilla) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientWorld world = client.world;
        if (world == null) { light = vanilla; r = g = b = 1f; return; }

        BlockPos feet = BlockPos.ofFloored(at.x, at.y + 0.2, at.z);
        float block = 0, sky = 0, weight = 0;
        int walls = 0;
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int up = 0; up <= 1; up++) {
            // Her own column counts twice: that's where she is.
            p.set(feet.getX(), feet.getY() + up, feet.getZ());
            if (!world.getBlockState(p).isOpaqueFullCube(world, p)) {
                block += 2 * world.getLightLevel(LightType.BLOCK, p);
                sky += 2 * world.getLightLevel(LightType.SKY, p);
                weight += 2;
            }
            for (int[] d : AROUND) {
                p.set(feet.getX() + d[0], feet.getY() + up, feet.getZ() + d[1]);
                if (world.getBlockState(p).isOpaqueFullCube(world, p)) { walls++; continue; }
                block += world.getLightLevel(LightType.BLOCK, p);
                sky += world.getLightLevel(LightType.SKY, p);
                weight++;
            }
        }
        // Something over her head shades her even when the sky light still leaks round it.
        p.set(feet.getX(), feet.getY() + 2, feet.getZ());
        boolean roofed = world.getBlockState(p).isOpaqueFullCube(world, p);

        int vb = net.minecraft.client.render.LightmapTextureManager.getBlockLightCoordinates(vanilla);
        int vs = net.minecraft.client.render.LightmapTextureManager.getSkyLightCoordinates(vanilla);
        if (weight == 0) { block = vb; sky = vs; } else { block /= weight; sky /= weight; }
        // Not lit by sky she can't see from where she stands.
        sky = Math.min(sky, vs + 1.5f);
        light = (MathHelper.clamp(Math.round(block * 16), 0, 240)) | (MathHelper.clamp(Math.round(sky * 16), 0, 240) << 16);

        // Corner shade: walls close by and a roof overhead, like the ambient occlusion on blocks.
        float shade = 1f - 0.035f * walls - (roofed ? 0.08f : 0f);

        // The sky's own colour, where the sky is what lights her.
        float open = MathHelper.clamp(sky / 15f, 0f, 1f) * (1f - MathHelper.clamp(block / 15f, 0f, 1f) * 0.7f);
        Vec3d skyColour = world.getSkyColor(at, tickDelta);
        float sr = (float) skyColour.x, sg = (float) skyColour.y, sb = (float) skyColour.z;
        float top = Math.max(0.001f, Math.max(sr, Math.max(sg, sb)));
        sr /= top; sg /= top; sb /= top;
        float tint = 0.16f * open;
        float tr = MathHelper.lerp(tint, 1f, sr), tg = MathHelper.lerp(tint, 1f, sg), tb = MathHelper.lerp(tint, 1f, sb);

        // Sunrise and sunset paint her warm from the side, as they do the hills.
        float[] glow = world.getDimensionEffects().getFogColorOverride(world.getSkyAngle(tickDelta), tickDelta);
        if (glow != null) {
            float w = glow[3] * 0.35f * open;
            tr = MathHelper.lerp(w, tr, glow[0]);
            tg = MathHelper.lerp(w, tg, glow[1]);
            tb = MathHelper.lerp(w, tb, glow[2]);
        }

        // Rain and storm cloud flatten her as they do everything else.
        float wet = world.getRainGradient(tickDelta) * 0.12f + world.getThunderGradient(tickDelta) * 0.08f;
        // Skins are painted brighter than the world's textures: take the edge off so she matches.
        float base = 0.9f * shade * (1f - wet * open);
        r = tr * base; g = tg * base; b = tb * base;
    }
}
