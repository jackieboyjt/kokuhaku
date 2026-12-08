package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.world.terrain.Horizon;
import com.kokuhaku.world.terrain.LandShape;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.MathHelper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The far edge of the country, seen from the player's side. Out on the slopes of the mountains round it all, or a
 * long way out to sea, you're told you should go back; go on anyway and the way leads you round and back, a little
 * more firmly the further you push. Never a wall, and never a word about why.
 */
final class WorldEdge {
    /** How often it looks, in ticks, and how long before it says so again. */
    private static final int EVERY = 4, SAY_AGAIN = 20 * 40;
    private static final Map<UUID, Integer> said = new HashMap<>();
    private static int ticks = 0;

    private WorldEdge() {
    }

    static void tick(List<ServerPlayerEntity> players) {
        if (++ticks % EVERY != 0) return;
        for (ServerPlayerEntity p : players) {
            LandShape land = Zones.land(p.getServerWorld());
            if (land == null || p.isSpectator() || p.hasVehicle() || RunManager.isGhost(p)) continue;
            int x = p.getBlockX(), z = p.getBlockZ();
            TownMask mask = TownMask.current();
            double d = mask.distance(x, z);
            boolean sea = p.isTouchingWater() || land.seaward(x, z) > 0;
            double warn = sea ? Horizon.SEA_TURN_BACK : Horizon.TURN_BACK, push = sea ? Horizon.SEA_PUSH_BACK : Horizon.PUSH_BACK;
            if (d < warn) continue;
            Integer last = said.get(p.getUuid());
            if (last == null || ticks - last > SAY_AGAIN) {
                said.put(p.getUuid(), ticks);
                Zones.murmur(p, sea ? "It's a long way out, and getting colder. You should go back." : "The path's gone. You should go back.");
                Kokuhaku.LOG.info("World's edge: turned {} back at {} {} ({} from the map)", p.getGameProfile().getName(), x, z, (int) d);
            }
            if (d < push) continue;
            // Back the way the map is: down the slope of the distance to it.
            double gx = mask.distance(x + 8, z) - mask.distance(x - 8, z), gz = mask.distance(x, z + 8) - mask.distance(x, z - 8);
            double len = Math.sqrt(gx * gx + gz * gz);
            if (len < 1e-3) continue;
            double strength = 0.06 + 0.22 * MathHelper.clamp((d - push) / 60, 0, 1);
            p.addVelocity(-gx / len * strength, 0, -gz / len * strength);
            p.velocityModified = true;
        }
    }

    static void clear() {
        said.clear();
    }
}
