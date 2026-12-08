package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.block.MapColor;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/** Developer testing only (KOKUHAKU_STAGE=railmap): a picture of the land from above, for placing stations. */
final class RailSurvey {
    private RailSurvey() {
    }

    static void run(ServerWorld world, Town town) {
        for (String name : new String[]{"station", "beach", "field", "hospital", "gym"}) {
            try {
                Kokuhaku.LOG.info("RAILMAP place {} at {}", name, town.graph.pos(town.place(name)));
            } catch (RuntimeException e) {
                Kokuhaku.LOG.info("RAILMAP no {}", name);
            }
        }
        int x1 = -1050, x2 = -200, z1 = -500, z2 = 400;
        BufferedImage img = new BufferedImage(x2 - x1 + 1, z2 - z1 + 1, BufferedImage.TYPE_INT_RGB);
        BlockPos.Mutable at = new BlockPos.Mutable();
        for (int cx = x1 >> 4; cx <= x2 >> 4; cx++) {
            for (int cz = z1 >> 4; cz <= z2 >> 4; cz++) {
                world.getChunk(cx, cz);
            }
        }
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) {
                int y = world.getTopY(Heightmap.Type.WORLD_SURFACE, x, z) - 1;
                BlockState s = world.getBlockState(at.set(x, y, z));
                MapColor c = s.getMapColor(world, at);
                int rgb = c == null ? 0 : c.color;
                double shade = 0.7 + Math.max(-0.3, Math.min(0.3, (y - 22) / 80.0));
                int r = (int) Math.min(255, ((rgb >> 16) & 255) * shade), g = (int) Math.min(255, ((rgb >> 8) & 255) * shade), b = (int) Math.min(255, (rgb & 255) * shade);
                if (Railway.nearTrack(x, z, 0)) r = 255;
                if ((x % 50 == 0 || z % 50 == 0)) {
                    r = (r + 255) / 2;
                    g /= 2;
                    b /= 2;
                }
                img.setRGB(x - x1, z - z1, r << 16 | g << 8 | b);
            }
        }
        // Heights along the shore line and a band either side, to see where a halt can stand.
        StringBuilder line = new StringBuilder();
        for (int x = -700; x <= -450; x += 10) {
            line.append(x).append(':');
            for (int z = 120; z <= 160; z += 4) line.append(world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z)).append(',');
            line.append(' ');
        }
        Kokuhaku.LOG.info("RAILMAP shore heights {}", line);
        try {
            File out = new File("railmap.png");
            ImageIO.write(img, "png", out);
            Kokuhaku.LOG.info("RAILMAP written to {} ({} to {}, {} to {})", out.getAbsolutePath(), x1, x2, z1, z2);
        } catch (Exception e) {
            Kokuhaku.LOG.warn("RAILMAP failed", e);
        }
    }
}
