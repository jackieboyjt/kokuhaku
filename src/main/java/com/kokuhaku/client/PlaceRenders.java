package com.kokuhaku.client;

import com.kokuhaku.block.PlaceBlocks;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactories;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.world.World;
import org.joml.Matrix4f;

/** How the places' own blocks are drawn: the grates and strip lights cut out, and the lighthouse's turning beams. */
public final class PlaceRenders {
    private PlaceRenders() {
    }

    public static void init() {
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderLayer.getCutout(), PlaceBlocks.STEAM_VENT, PlaceBlocks.STRIP_LIGHT);
        BlockRenderLayerMap.INSTANCE.putBlock(PlaceBlocks.LIGHTHOUSE_LAMP, RenderLayer.getTranslucent());
        BlockEntityRendererFactories.register(PlaceBlocks.LAMP_ENTITY, Beams::new);
    }

    /**
     * The lighthouse's light: two beams opposite each other, turning slowly round over the sea after dark, each a long
     * cone of light that thins out with distance. Drawn added on top of what's behind, the way light in haze looks.
     */
    static final class Beams implements BlockEntityRenderer<PlaceBlocks.Lamp.Entity> {
        /** Ticks for a whole turn, how far the beams reach, how wide they get. */
        private static final float TURN = 200, LENGTH = 72, NEAR = 0.3f, FAR = 5.5f, TALL = 2.6f;

        Beams(BlockEntityRendererFactory.Context context) {
        }

        @Override
        public void render(PlaceBlocks.Lamp.Entity lamp, float tickDelta, MatrixStack matrices, VertexConsumerProvider buffers, int light, int overlay) {
            World world = lamp.getWorld();
            if (world == null) return;
            long time = Math.floorMod(world.getTimeOfDay(), 24000L);
            // From dusk to dawn, and in the rain.
            float on = time > 12300 && time < 23700 ? 1f : world.isRaining() ? 0.7f : 0f;
            if (time > 12300 && time < 13300) on = (time - 12300) / 1000f;
            if (time > 22700 && time < 23700) on = (23700 - time) / 1000f;
            if (on <= 0) return;
            float angle = (Math.floorMod(world.getTime(), (long) TURN) + tickDelta) / TURN * 360f;
            VertexConsumer out = buffers.getBuffer(RenderLayer.getLightning());
            matrices.push();
            matrices.translate(0.5, 0.5, 0.5);
            for (int k = 0; k < 2; k++) {
                matrices.push();
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(angle + k * 180));
                beam(matrices.peek().getPositionMatrix(), out, on);
                matrices.pop();
            }
            matrices.pop();
        }

        /** One cone along +x, in a few slices so it can fade from bright at the lamp to nothing at its far end. */
        private static void beam(Matrix4f m, VertexConsumer out, float on) {
            int slices = 6;
            for (int i = 0; i < slices; i++) {
                float t0 = i / (float) slices, t1 = (i + 1) / (float) slices;
                float x0 = 0.4f + t0 * LENGTH, x1 = 0.4f + t1 * LENGTH;
                float w0 = NEAR + (FAR - NEAR) * t0, w1 = NEAR + (FAR - NEAR) * t1;
                float h0 = NEAR + (TALL - NEAR) * t0, h1 = NEAR + (TALL - NEAR) * t1;
                // A little downward, so it sweeps the sea rather than the sky.
                float d0 = -t0 * 3f, d1 = -t1 * 3f;
                float a0 = on * 0.42f * (1 - t0) * (1 - t0), a1 = on * 0.42f * (1 - t1) * (1 - t1);
                // Top, bottom and both sides; each both ways round, so it shows from anywhere.
                quad(m, out, x0, d0 + h0, -w0, x1, d1 + h1, -w1, x1, d1 + h1, w1, x0, d0 + h0, w0, a0, a1);
                quad(m, out, x0, d0 - h0, -w0, x1, d1 - h1, -w1, x1, d1 - h1, w1, x0, d0 - h0, w0, a0, a1);
                quad(m, out, x0, d0 - h0, w0, x1, d1 - h1, w1, x1, d1 + h1, w1, x0, d0 + h0, w0, a0, a1);
                quad(m, out, x0, d0 - h0, -w0, x1, d1 - h1, -w1, x1, d1 + h1, -w1, x0, d0 + h0, -w0, a0, a1);
            }
        }

        private static void quad(Matrix4f m, VertexConsumer out, float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz,
                                 float dx, float dy, float dz, float near, float far) {
            float r = 1f, g = 0.93f, b = 0.74f;
            out.vertex(m, ax, ay, az).color(r, g, b, near).next();
            out.vertex(m, bx, by, bz).color(r, g, b, far).next();
            out.vertex(m, cx, cy, cz).color(r, g, b, far).next();
            out.vertex(m, dx, dy, dz).color(r, g, b, near).next();
            out.vertex(m, dx, dy, dz).color(r, g, b, near).next();
            out.vertex(m, cx, cy, cz).color(r, g, b, far).next();
            out.vertex(m, bx, by, bz).color(r, g, b, far).next();
            out.vertex(m, ax, ay, az).color(r, g, b, near).next();
        }

        @Override
        public boolean rendersOutsideBoundingBox(PlaceBlocks.Lamp.Entity lamp) {
            return true;
        }

        @Override
        public int getRenderDistance() {
            return 256;
        }
    }
}
