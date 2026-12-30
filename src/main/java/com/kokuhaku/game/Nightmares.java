package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * You wake at 3:12. You're in bed, it's dark, and something's wrong. Each of
 * these only happens once, you choose what to do, and the brave choice is the
 * one that can find out something true about her, and the one that can get you
 * taken. Alone only: nobody else can be left waiting for you to decide.
 *
 * Each has its own sounds in the dark, some of them her song, played wrong,
 * and none of them ends quietly: when you think it's over, it isn't.
 */
final class Nightmares {
    /** Clear of the keepsakes' numbers in RunState.scenarios: see ScenarioIds. */
    private static final int FIRST_DAY = 2, WAKE_TICKS = 90, SEEN_OFFSET = ScenarioIds.NIGHTMARES;
    private static final float CHANCE = 0.3f, EXTRA_DANGER = 2f;
    private static final Random RANDOM = new Random();
    private static final String TIME = "3:12";

    /** Each player's dream still in its dark, by number: the sounds in it stop the moment they wake. */
    private static final Map<UUID, Integer> DREAMING = new HashMap<>();
    private static int dreams;

    /** Developer testing only: a nightmare tonight, whatever the odds. */
    static boolean devForce;

    private enum Terror { HANDLE, WINDOW, UNDER_BED, BESIDE_YOU, FRONT_DOOR, BREATHING, TUNNEL }

    private Nightmares() {
    }

    /** Runs one, then carries on with the night. Returns false if tonight's a quiet one. */
    static boolean play(ServerPlayerEntity p, RunState s, Town.Home home, Runnable morning) {
        if (s.party.size() != 1 || s.day < FIRST_DAY || Living.active(s) || Ward.isAdmitted(p)) return false;
        // Developer testing only: the death-morning stage wants the night itself, not a dream before it.
        if ("deathmorning".equals(System.getenv("KOKUHAKU_STAGE")) || "tells".equals(System.getenv("KOKUHAKU_STAGE")) || "walkhome".equals(System.getenv("KOKUHAKU_STAGE"))) return false;
        String wanted = System.getenv("KOKUHAKU_TERROR");
        // No dream tonight: you lie awake instead, now and then, and you aren't alone in the bed.
        if (UnderCovers.forced()) return UnderCovers.night(p, s, home, morning);
        if (wanted == null && !devForce && RANDOM.nextFloat() > CHANCE) return UnderCovers.night(p, s, home, morning);
        List<Terror> left = new ArrayList<>();
        for (Terror t : Terror.values()) if (!s.scenarios.contains(SEEN_OFFSET + t.ordinal())) left.add(t);
        if (left.isEmpty()) return UnderCovers.night(p, s, home, morning);
        Terror terror = left.get(RANDOM.nextInt(left.size()));
        if (wanted != null) terror = Terror.valueOf(wanted);
        s.scenarios.add(SEEN_OFFSET + terror.ordinal());
        s.markDirty();
        Kokuhaku.LOG.info("Nightmare: {}", terror);
        Terror chosen = terror;
        Vec3d look = home.bedCenter().add(new Vec3d(home.cameraSpot().x - home.bedCenter().x, 0, home.cameraSpot().z - home.bedCenter().z).normalize().multiply(2.5)).add(0, 0.9, 0);
        RunManager.sendDark(p, home, look, WAKE_TICKS);
        RunManager.later(WAKE_TICKS / 2, () -> sound(p, soundOf(chosen)));
        RunManager.later(WAKE_TICKS, () -> scene(p, s, chosen, morning));
        waking(p, home, chosen);
        return true;
    }

    /** Some of them come with her song, played wrong, somewhere in the dark of the room. */
    private static boolean lullaby(Terror t) {
        return t == Terror.BESIDE_YOU || t == Terror.BREATHING || t == Terror.UNDER_BED || t == Terror.TUNNEL;
    }

    /** Coming awake: the dark closing in at the edges, your heart, the house too quiet, and whatever it is. */
    private static void waking(ServerPlayerEntity p, Town.Home home, Terror t) {
        Fx f = Fx.to(p).vignette(0.75f, WAKE_TICKS + 240).desaturate(0.5f, WAKE_TICKS + 240, 40)
                .at(20).sound(ModSounds.RUMBLE_SUB, 0.5f, 0.9f)
                .at(WAKE_TICKS / 2 + 10).sound(ModSounds.HEARTBEAT_SLOW, 0.65f, 0.95f);
        if (t == Terror.TUNNEL) f.at(WAKE_TICKS - 20).noise(0.2f, 80);
        f.send();
        Vec3d bed = home.bedCenter();
        int dream = ++dreams;
        DREAMING.put(p.getUuid(), dream);
        switch (t) {
            case WINDOW -> {
                // Fingernails on the glass, slow and even.
                for (int i = 0; i < 6; i++) inDream(p, dream, WAKE_TICKS - 10 + i * 24, () -> Sfx.at(p, SoundEvents.BLOCK_GLASS_HIT, bed.add(0, 1.2, 0), 0.4f, 1.4f));
            }
            case UNDER_BED -> inDream(p, dream, WAKE_TICKS + 10, () -> Sfx.at(p, ModSounds.BREATH_CLOSE, bed.add(0, -0.6, 0), 0.7f, 0.75f));
            case BESIDE_YOU, BREATHING -> inDream(p, dream, WAKE_TICKS + 20, () -> Sfx.at(p, ModSounds.BREATH_CLOSE, bed.add(0, 0.4, 0), 0.8f, 0.85f));
            case HANDLE, FRONT_DOOR -> inDream(p, dream, WAKE_TICKS + 30, () -> Sfx.at(p, SoundEvents.BLOCK_WOODEN_DOOR_CLOSE, bed.add(0, 1, 0), 0.25f, 0.5f));
            default -> {
            }
        }
        if (lullaby(t)) inDream(p, dream, WAKE_TICKS + 40, () -> Sfx.at(p, ModSounds.HER_LULLABY_BROKEN, bed.add(0, 1.5, 0), 0.45f, 1f));
    }

    /** A sound in the dark, only if they're still in that dark when it comes: once they've woken, it never plays. */
    private static void inDream(ServerPlayerEntity p, int dream, int delay, Runnable sound) {
        RunManager.later(delay, () -> {
            Integer still = DREAMING.get(p.getUuid());
            if (still != null && still == dream) sound.run();
        });
    }

    /**
     * The end of every one. You think it's over; the song stops dead, there's a breath at your ear, and her face.
     * Then the dark, and the morning.
     */
    private static void wake(ServerPlayerEntity p, RunState s, Terror t, Runnable morning) {
        endDream(p);
        Fx.Face style = switch (t) {
            case UNDER_BED, BREATHING, TUNNEL -> Fx.Face.MOUTH;
            case WINDOW, FRONT_DOOR -> Fx.Face.SILHOUETTE;
            default -> Fx.Face.PLAIN;
        };
        int face = 34;
        // Straight after another big scare (going to bed on one), the dream ends without her face: just the dark.
        boolean ready = Dread.ready(p, s);
        // Her own face would give her away; a dead girl's, or only a shape, as every scare you live through.
        int[] who = SetPieces.face(s);
        int skin = style == Fx.Face.SILHOUETTE ? s.freeYandere() : who[0];
        if (style != Fx.Face.SILHOUETTE) style = SetPieces.faceStyle(who);
        Fx f = Fx.to(p).vignette(0.9f, face + 20);
        if (t == Terror.WINDOW) f.at(face - 4).sound(ModSounds.GLASS_CRACK, 1f, 0.9f);
        else if (t == Terror.HANDLE || t == Terror.FRONT_DOOR) f.at(face - 4).sound(ModSounds.DOOR_SLAM, 1f, 0.9f);
        if (ready) f.at(face).sound(ModSounds.STING_SLAM, 1f, 1f)
                .face(skin, 16, style)
                .shake(1.1f, 14).glitch(0.7f, 6).flash(0xFFB00010, 4).pulse(0.7f, 30);
        f.at(face + 16).fadeOut(1)
                .hold(40).fadeIn(30)
                .send();
        Dread.later(p, 8, () -> Sfx.behind(p, ModSounds.BREATH_CLOSE, 0.5, 1f));
        if (ready) Dread.mark(p, face + 60, ScareDirector.Kind.JUMPSCARE);
        RunManager.later(face + 24, morning);
    }

    /** Out of the dark, one way or the other: nothing still waiting in it plays, and the song stops dead. */
    private static void endDream(ServerPlayerEntity p) {
        DREAMING.remove(p.getUuid());
        Sfx.stop(p, ModSounds.HER_LULLABY_BROKEN);
    }

    private static SoundEvent soundOf(Terror t) {
        return switch (t) {
            case HANDLE, FRONT_DOOR -> SoundEvents.BLOCK_WOODEN_DOOR_CLOSE;
            case WINDOW -> SoundEvents.BLOCK_GLASS_HIT;
            default -> SoundEvents.ENTITY_WARDEN_HEARTBEAT;
        };
    }

    private static void sound(ServerPlayerEntity p, SoundEvent event) {
        ServerWorld world = p.getServerWorld();
        world.playSound(null, p.getX(), p.getY(), p.getZ(), event, SoundCategory.AMBIENT, 0.5f, 0.6f);
    }

    /** What you found, in your bag in the morning: true, and about her. */
    private static void learn(ServerPlayerEntity p, RunState s, String what) {
        s.notes.add(what);
        s.markDirty();
        Kokuhaku.LOG.info("Nightmare clue: {}", what);
    }

    /** The door was open and you drew attention to yourself. She doesn't need asking twice. */
    private static boolean takenBy(ServerPlayerEntity p, RunState s) {
        boolean taken = !RunManager.doorHolds(s, p) && RANDOM.nextFloat() < RunManager.abductChance(s) * EXTRA_DANGER;
        if (taken) endDream(p);
        return taken;
    }

    /** On Easy, what you saw is the first; harder, whichever fits more than her. */
    private static Traits.Phrased trace(RunState s, Traits.Phrased first, Traits.Phrased second) {
        return s.difficulty == Difficulty.EASY ? first : s.mystery().trace(s, List.of(first, second), RANDOM);
    }

    private static void scene(ServerPlayerEntity p, RunState s, Terror t, Runnable morning) {
        Student her = Roster.get(s.freeYandere());
        String name = TIME;
        java.util.function.Consumer<ServerPlayerEntity> goOn = q -> wake(q, s, t, morning);
        switch (t) {
            case HANDLE -> Talk.say(p, name, "You're awake and you don't know why. Then you hear it. Your door handle is turning, very slowly, all the way down. It stops. It stays there.",
                    Talk.option("Hold your breath.", q -> Talk.say(q, name, "It stays there for a long time. Then, just as slowly, it comes back up. The floorboards don't creak. Whoever it is knows which ones to miss.", Talk.option("...", goOn))),
                    Talk.option("Look at the gap under the door.", q -> {
                        learn(q, s, "Under your door at 3:12: two feet, not moving. " + trace(s, her.length(), her.hair()).phrase(1));
                        Talk.say(q, name, "Two shadows in the strip of light. Feet. They don't move. Then something slides out of the dark and stops by your bed: a single hair. You'll look at it in the morning.", Talk.option("...", goOn));
                    }),
                    Talk.option("Say \"Who's there?\"", q -> {
                        if (takenBy(q, s)) {
                            RunManager.takenInTheNight(q, s);
                            return;
                        }
                        s.longed(1);
                        s.markDirty();
                        Talk.say(q, name, "Silence. And then, right against the door, so quiet you might have imagined it: \"You said something to me.\" Somebody on the other side is crying with happiness.", Talk.option("...", goOn));
                    }));
            case WINDOW -> Talk.say(p, name, "Tapping. Fingernails on the glass, slow and even. Your curtains are closed. Your room is not on the ground floor.",
                    Talk.option("Pull the covers over your head.", q -> Talk.say(q, name, "It goes on until the birds start. It never once speeds up.", Talk.option("...", goOn))),
                    Talk.option("Open the curtains.", q -> {
                        learn(q, s, "At your window at 3:12: " + trace(s, her.hair(), her.length()).phrase(1));
                        Talk.say(q, name, "Nobody. Only your own breath on the glass, and, on the outside, a word written with a finger. It says your name. There's a hair stuck in it.", Talk.option("...", goOn));
                    }));
            case UNDER_BED -> Talk.say(p, name, "You're nearly asleep when you feel it. A small, patient breath, from under the bed. It isn't yours. It's slower than yours.",
                    Talk.option("Lean over and look.", q -> {
                        learn(q, s, "Under your bed: a nest of folded blankets, still warm. " + s.mystery().districts[her.id()].phrase(2));
                        Talk.say(q, name, "Nothing's there now. There's a folded blanket, though, and a hollow in it the shape of someone small. It's warm. How long has this been here?", Talk.option("...", goOn));
                    }),
                    Talk.option("Stay perfectly still.", q -> Talk.say(q, name, "After an hour it sighs, the way you sigh when you're happy. You don't sleep again.", Talk.option("...", goOn))));
            case BESIDE_YOU -> Talk.say(p, name, "Someone is lying next to you. You can feel the bed dip. An arm comes slowly round you. It's very gentle. A voice in your hair says: \"Don't turn round. Not yet.\"",
                    Talk.option("Turn round.", q -> Talk.say(q, name, "There's nobody there. The other side of the bed is warm, and the pillow has been kissed.", Talk.option("...", goOn))),
                    Talk.option("Don't turn round.", q -> {
                        s.longed(2);
                        s.markDirty();
                        Talk.say(q, name, "\"Good,\" it says, and the arm tightens, just a little, and then you're alone. You will never be sure you were awake.", Talk.option("...", goOn));
                    }));
            case FRONT_DOOR -> Talk.say(p, name, "You're not in bed. You're standing at the front door of the house in your socks with your hand on the latch. The door's open. There's a pair of shoes outside, neatly side by side, pointing in.",
                    Talk.option("Shut the door.", q -> Talk.say(q, name, "You lock it, go back upstairs, and lie there. When you check in the morning, the shoes are inside.", Talk.option("...", goOn))),
                    Talk.option("Look at the shoes.", q -> {
                        learn(q, s, "Shoes at your door, size written inside in a neat hand. " + her.homeroom().phrase(1));
                        Talk.say(q, name, "School shoes. There's a class label inside, the kind they make you sew in. You pull it out before you've thought about it.", Talk.option("...", goOn));
                    }));
            case TUNNEL -> Talk.say(p, name, "You're in the foot tunnel to Minamidai and you can't remember going in. Behind you the lights are going out, one at a time, and each one is closer. Ahead, the far end doesn't get any nearer.",
                    Talk.option("Run.", q -> Talk.say(q, name, "You run until your chest hurts and the tiles go on and on. The last light goes out over your head, and you wake with your legs knotted in the sheet and your heart going like you really ran.", Talk.option("...", goOn))),
                    Talk.option("Turn round.", q -> {
                        s.longed(1);
                        s.markDirty();
                        String said = YearsStory.momoWalked(s) ? "\"You walked her home,\" she says. \"Through here. You never walk me home.\""
                                : "\"You always come this way,\" she says. \"I always wait.\"";
                        Talk.say(q, name, "She's right behind you, so close you can't see her face, only the ribbon on her uniform. " + said + " Then the dark, and your own ceiling.", Talk.option("...", goOn));
                    }));
            case BREATHING -> Talk.say(p, name, "The house is completely silent. You've never heard it so quiet. Then you work out why: you've been breathing in time with someone else.",
                    Talk.option("Stop breathing.", q -> Talk.say(q, name, "A moment later, so do they.", Talk.option("...", goOn))),
                    Talk.option("Breathe faster.", q -> Talk.say(q, name, "They keep up. From somewhere in the room you hear a small, delighted laugh.", Talk.option("...", goOn))));
        }
    }
}
