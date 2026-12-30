package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * In bed, in the dark. The room dims further than it should. Then breathing, right beside you, slow and
 * close, from the side of the bed that should be empty. Your head turns to it by itself, slowly, the whole
 * way. There's nothing there. You lie looking at the nothing. Then her face.
 *
 * Alone, it's the night itself: instead of a dream, you lie awake (from Nightmares). In a party, it's one of
 * the things that happen while you wait in bed for the others (RunManager.lyingAwake). Never two nights
 * running, more often as the month goes on, and never on top of another scare.
 */
final class UnderCovers {
    private static final int FIRST_DAY = 5;
    /** Nights between one and the next, by week. */
    private static final int[] NIGHTS_BETWEEN = {99, 5, 3, 2};
    /** The night alone: lying looking up, the turn, the nothing, the face, the black. In ticks. */
    private static final int NIGHT_TICKS = 200, NOTHING = 40, FACE = 16, BLACK = 46;
    private static final Random RANDOM = new Random();
    private static int lastDay = 0;
    /** The waking version still playing, by player: which one, and the server tick it's over. */
    private static final Map<UUID, long[]> playing = new HashMap<>();
    private static long scenes;

    private UnderCovers() {
    }

    static void clear() {
        lastDay = 0;
        playing.clear();
    }

    /**
     * Everyone's asleep and the night's starting: if they were still lying there with her beside them, it ends
     * now, so the turn of the head and her face don't land in the middle of the night instead.
     */
    static void interrupt(ServerPlayerEntity p) {
        long[] scene = playing.remove(p.getUuid());
        if (scene == null || Dread.now(p) >= scene[1]) return;
        Fx.clear(p);
        Sfx.stop(p, ModSounds.BREATH_CLOSE);
    }

    /** Still the same scene, not cut short: for the breaths that come later in it. */
    private static boolean still(ServerPlayerEntity p, long scene) {
        long[] now = playing.get(p.getUuid());
        return now != null && now[0] == scene;
    }

    private static boolean due(RunState s, float... byWeek) {
        if (lastDay > s.day) lastDay = 0; // a new run
        if (s.day < FIRST_DAY || s.devoted || Living.active(s) || Kept.on(s)) return false;
        if (lastDay > 0 && s.day - lastDay < NIGHTS_BETWEEN[Dread.week(s) - 1]) return false;
        return RANDOM.nextFloat() < Dread.chance(s, byWeek);
    }

    /** Developer testing only: tonight's the night, whatever the odds. */
    static boolean devForce;

    static boolean forced() {
        return devForce || "COVERS".equals(System.getenv("KOKUHAKU_TERROR"));
    }

    /** Right beside your pillow, on the empty side of the bed, about as high as a head on a pillow. */
    private static Vec3d besideYou(ServerPlayerEntity p, Town.Home home) {
        Vec3d head = Vec3d.ofCenter(home.bedHead()), foot = Vec3d.ofCenter(home.bedFoot());
        Vec3d along = foot.subtract(head).normalize(), side = new Vec3d(-along.z, 0, along.x);
        Vec3d clear = RunManager.bedsideOf(p, home);
        // The side with the room in it, not the wall.
        if (clear.subtract(head).dotProduct(side) < 0) side = side.multiply(-1);
        return head.add(along.multiply(0.3)).add(side.multiply(0.95)).add(0, 0.25, 0);
    }

    /**
     * Alone, in place of a nightmare: the whole night is this. Returns false if tonight's not the night;
     * otherwise morning runs once it's over.
     */
    static boolean night(ServerPlayerEntity p, RunState s, Town.Home home, Runnable morning) {
        // Straight after another big scare (going to bed on one), tonight's a quiet night.
        if (!forced() && (!Dread.ready(p, s) || !due(s, 0f, 0.18f, 0.25f, 0.35f))) return false;
        lastDay = s.day;
        Kokuhaku.LOG.info("Under the covers: {}", p.getGameProfile().getName());
        Shadow.saw(s, "One night you woke and someone was breathing beside you in your bed. It was her.");
        Vec3d beside = besideYou(p, home);
        // On your back looking up, then your head turning to the pillow beside you (client Cutscene WARD, in the dark).
        RunManager.sendDark(p, home, beside, NIGHT_TICKS);
        int turnStarts = Math.round(NIGHT_TICKS * 0.55f), face = NIGHT_TICKS + NOTHING;
        int[] f = SetPieces.face(s);
        Fx.to(p).vignette(0.85f, face + FACE)
                .at(20).fadeTo(40, 0x66000000, Fx.Ease.SMOOTH)
                .at(34).sound(ModSounds.HEARTBEAT_SLOW, 0.55f, 0.9f)
                .at(turnStarts + 30).sound(ModSounds.HEARTBEAT_FAST, 0.6f, 0.95f)
                .at(face).sound(ModSounds.STING_SLAM, 1f, 0.95f)
                .face(f[0], FACE, SetPieces.faceStyle(f))
                .shake(1.1f, 14).glitch(0.6f, 6).flash(0xFFB00010, 4).pulse(0.7f, 40)
                .at(face + FACE).fadeOut(1)
                .at(face + BLACK + 30).fadeIn(30)
                .send();
        // Her breath, from right there, the first time while you're still looking up and again as you turn.
        Dread.later(p, 50, () -> Sfx.at(p, ModSounds.BREATH_CLOSE, beside, 0.8f, 0.85f));
        Dread.later(p, turnStarts + 10, () -> Sfx.at(p, ModSounds.BREATH_CLOSE, beside, 1f, 0.8f));
        // The nothing: the breath cut off dead.
        Dread.later(p, NIGHT_TICKS - 6, () -> Sfx.stop(p, ModSounds.BREATH_CLOSE));
        Dread.mark(p, face + BLACK, ScareDirector.Kind.SET_PIECE);
        // Morning comes whatever happens, and only once.
        RunManager.later(face + BLACK, morning);
        return true;
    }

    /**
     * In a party, lying in bed waiting for the others: no camera of its own, so the look is your own head
     * being turned. True if it happened (and nothing else should, this time).
     */
    static boolean awake(ServerPlayerEntity p, RunState s) {
        if (!Dread.ready(p, s) || WindowFace.watching(p) || !forced() && !due(s, 0f, 0.15f, 0.25f, 0.35f)) return false;
        lastDay = s.day;
        play(p, s);
        return true;
    }

    /** The waking version: dim, breath beside you, your head turned to it, nothing, her. */
    static void play(ServerPlayerEntity p, RunState s) {
        Kokuhaku.LOG.info("Under the covers (awake): {}", p.getGameProfile().getName());
        boolean right = RANDOM.nextBoolean();
        Vec3d beside = Dread.beside(p, 0.9, right);
        int look = 110, face = look + 50 + NOTHING;
        int[] f = SetPieces.face(s);
        Fx.to(p).fadeTo(40, 0x88000000, Fx.Ease.SMOOTH)
                .at(0).vignette(0.8f, face + FACE)
                .at(30).sound(ModSounds.HEARTBEAT_SLOW, 0.55f, 0.9f)
                .at(look).lookAt(beside, 50, Fx.Ease.SMOOTH)
                .at(face).sound(ModSounds.STING_SLAM, 1f, 0.95f)
                .face(f[0], FACE, SetPieces.faceStyle(f))
                .shake(1.1f, 14).glitch(0.6f, 6).flash(0xFFB00010, 4).pulse(0.7f, 40)
                .at(face + FACE).fadeOut(1)
                .hold(20).fadeIn(30)
                .send();
        long scene = ++scenes;
        playing.put(p.getUuid(), new long[] {scene, Dread.now(p) + face + FACE + 50});
        Dread.later(p, 50, () -> {
            if (still(p, scene)) Sfx.at(p, ModSounds.BREATH_CLOSE, Dread.beside(p, 0.9, right), 0.8f, 0.85f);
        });
        Dread.later(p, look - 10, () -> {
            if (still(p, scene)) Sfx.at(p, ModSounds.BREATH_CLOSE, Dread.beside(p, 0.7, right), 1f, 0.8f);
        });
        Dread.later(p, look + 46, () -> Sfx.stop(p, ModSounds.BREATH_CLOSE));
        Dread.mark(p, face + FACE + 50, ScareDirector.Kind.SET_PIECE);
    }
}
