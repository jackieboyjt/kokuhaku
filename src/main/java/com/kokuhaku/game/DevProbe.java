package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Developer testing only, all of it off unless its variable is set. KOKUHAKU_WATCH=1 logs, whenever it changes, what
 * each player is caught up in (scenes, a question waiting, her free-roam scares) and whether a keepsake could come.
 * KOKUHAKU_KEEPTRY=1 tries a keepsake every minute after one of those scares has started, so you can see it held back
 * and then let through. KOKUHAKU_ASKAT=HH:MM puts an ordinary question to you then. KOKUHAKU_TPAT=HH:MM@x,y,z,yaw,pitch
 * (several, split by ;) moves you there then. KOKUHAKU_SEATED=1: the head tests put you where a seated student can see you.
 */
final class DevProbe {
    static final boolean PROBE = "1".equals(System.getenv("KOKUHAKU_WATCH"));
    private static final boolean KEEPTRY = "1".equals(System.getenv("KOKUHAKU_KEEPTRY"));
    private static final String ASK_AT = System.getenv("KOKUHAKU_ASKAT"), TP_AT = System.getenv("KOKUHAKU_TPAT");
    static final boolean SEATED = "1".equals(System.getenv("KOKUHAKU_SEATED"));
    private static final Map<UUID, String> last = new HashMap<>();
    private static boolean sawScare, keptAfter;

    private DevProbe() {
    }

    static void tick(RunState s, List<ServerPlayerEntity> living, int ticks) {
        if (!PROBE || ticks % 5 != 0) return;
        for (ServerPlayerEntity p : living) {
            boolean house = InTheHouse.active(p), window = WindowFace.watching(p), outage = Outage.hunting(p), chase = Chase.active(p), trail = NightTrail.active(p);
            if (house || window || outage || chase || trail) sawScare = true;
            String now = "scene=" + RunManager.inScene(p) + " talk=" + Talk.waiting(p) + " house=" + house + " window=" + window + " outage=" + outage
                    + " chase=" + chase + " trail=" + trail + " keepsakeFree=" + Keepsakes.free(p);
            if (!now.equals(last.put(p.getUuid(), now))) Kokuhaku.LOG.info("Probe {} day {} {}: {}", p.getGameProfile().getName(), s.day, Schedule.clock(s.minute), now);
        }
    }

    static void minute(RunState s, List<ServerPlayerEntity> living) {
        if (living.isEmpty()) return;
        ServerPlayerEntity p = living.get(0);
        String clock = Schedule.clock(s.minute);
        if (clock.equals(ASK_AT)) {
            Kokuhaku.LOG.info("Probe: asking {} an ordinary question at {}", p.getGameProfile().getName(), clock);
            Talk.say(p, "A test question", "Something else is asking you something. Is it still here at 8:12?", Talk.leave("It is."));
        }
        if (TP_AT != null) {
            for (String one : TP_AT.split(";")) {
                String[] parts = one.split("@");
                if (parts.length != 2 || !parts[0].equals(clock)) continue;
                String[] n = parts[1].split(",");
                double x = Double.parseDouble(n[0]), z = Double.parseDouble(n[2]);
                // "top": stood on whatever's highest there.
                if (n[1].equals("top")) p.getServerWorld().getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
                double y = n[1].equals("top") ? p.getServerWorld().getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z)) : Double.parseDouble(n[1]);
                p.teleport(p.getServerWorld(), x, y, z, Float.parseFloat(n[3]), Float.parseFloat(n[4]));
                Kokuhaku.LOG.info("Probe: moved {} to {} at {}", p.getGameProfile().getName(), parts[1], clock);
            }
        }
        if (KEEPTRY && sawScare && !keptAfter) {
            if (Keepsakes.devTry(p, s)) {
                keptAfter = true;
                Kokuhaku.LOG.info("Probe: a keepsake came at {} (day {}), once nothing else had {}", clock, s.day, p.getGameProfile().getName());
            } else {
                Kokuhaku.LOG.info("Probe: keepsake held back at {} (day {}): {}", clock, s.day, last.get(p.getUuid()));
            }
        }
    }

    /** For the head tests: somewhere a seated student, at her desk, has you in plain sight. */
    static boolean nearSeated(ServerPlayerEntity p) {
        var world = p.getServerWorld();
        List<StudentEntity> sat = world.getEntitiesByClass(StudentEntity.class, p.getBoundingBox().expand(160), e -> e.isSittingDown() && !e.isAiDisabled()
                && e.getSkin() < Roster.TOTAL && !Townsfolk.isOne(e) && !Teachers.isOne(e) && !Years.isOne(e));
        Kokuhaku.LOG.info("Probe: {} students seated within 160", sat.size());
        for (StudentEntity e : sat) {
            for (int dist = 4; dist <= 7; dist++) {
                for (int a = 0; a < 16; a++) {
                    double ang = a * Math.PI / 8;
                    Vec3d at = new Vec3d(e.getX() + Math.cos(ang) * dist, e.getY(), e.getZ() + Math.sin(ang) * dist);
                    BlockPos foot = BlockPos.ofFloored(at);
                    if (!RunManager.standable(world, foot)) continue;
                    float yaw = (float) (Math.toDegrees(Math.atan2(e.getZ() - at.z, e.getX() - at.x)) - 90);
                    p.teleport(world, foot.getX() + 0.5, foot.getY(), foot.getZ() + 0.5, yaw, 10f);
                    if (p.canSee(e)) {
                        Kokuhaku.LOG.info("Probe: put {} {} blocks from seated {} at {}", p.getGameProfile().getName(), dist, e.getName().getString(), foot.toShortString());
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
