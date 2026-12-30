package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;

/**
 * The morning after, there's a photo in your bag you didn't put there: you, asleep, from the corner of your room,
 * with the flash on. Taken last night.
 *
 * The server only decides it'll be tonight and tells your game where your bed and that corner are. Your own game takes
 * the picture while the screen's black at bedtime, and shows it the next time you open the bag after waking
 * (client.insane.PhotoOfYou). It only counts once the client says it's been found: until then, every evening at home
 * it's set up again, so one lost to a disconnect or a night away is taken another night.
 * Once a run, from the second week (the first, on Insane), on an evening at home.
 */
final class SleepPhoto {
    private static final int FROM_DAY = 8, FROM_DAY_INSANE = 4;
    private static final float CHANCE = 0.3f;

    /** Player and day: tonight's already been decided one way or the other. */
    private static final Set<String> decided = new HashSet<>();
    /** Players it's been set up for that haven't found it yet. */
    private static final Set<java.util.UUID> armed = new HashSet<>();

    private SleepPhoto() {
    }

    static void clear() {
        decided.clear();
        armed.clear();
    }

    static void check(ServerPlayerEntity p, RunState s) {
        if (s.minute < Schedule.EVENING || !SetPieces.ordinaryNight(s) || !SetPieces.atOwnHome(p, s)) return;
        if (s.day < (ScareDirector.insane(p) ? FROM_DAY_INSANE : FROM_DAY) || SetPieces.done(p, s, "photo")) return;
        // One roll a night, the first time you're home in the evening.
        if (!decided.add(p.getUuid() + ":" + s.day)) return;
        // Already meant to be, and not taken yet: tonight again, no roll.
        if (!armed.contains(p.getUuid()) && !SetPieces.roll(p, s, CHANCE)) return;
        arm(p, s);
    }

    /** Tonight. */
    static void arm(ServerPlayerEntity p, RunState s) {
        Town.Home home = SetPieces.ownHome(p, s);
        if (home == null) home = RunManager.homeFor(s, p);
        Town.Home bed = home;
        Vec3d corner = bed.cameraSpot();
        armed.add(p.getUuid());
        SetPieces.send(p, SetPieces.PHOTO_ARM, buf -> {
            buf.writeBlockPos(bed.bedHead());
            buf.writeBlockPos(bed.bedFoot());
            buf.writeDouble(corner.x);
            buf.writeDouble(corner.y);
            buf.writeDouble(corner.z);
        });
        Kokuhaku.LOG.info("The photo: tonight, for {}", p.getGameProfile().getName());
    }

    /** The client's found it in the bag: that's the run's photo. */
    static void found(ServerPlayerEntity p, RunState s) {
        armed.remove(p.getUuid());
        SetPieces.markDone(p, s, "photo");
        Kokuhaku.LOG.info("The photo: found by {}", p.getGameProfile().getName());
    }
}
