package com.kokuhaku.client;

import com.kokuhaku.ModSounds;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Schedule;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.sound.MovingSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.biome.Biome;

/**
 * The sound of an ordinary day, under everything else. Of an evening, out under the sky, the higurashi call from
 * the trees; in a crowded room there's the murmur of everyone talking at once, thinning as the room does.
 *
 * Neither is ever loud, and both stop the moment something's wrong: a chase, the dread drone, her music. The
 * insects going quiet all at once is the first thing you notice.
 */
public final class DayAmbience {
    /** When the cicadas start, are at their loudest, and stop: minutes since midnight. */
    private static final int CICADAS_FROM = 16 * 60 + 20, CICADAS_FULL = 17 * 60, CICADAS_FADE = 18 * 60 + 40, CICADAS_UNTIL = 19 * 60 + 30;
    private static final float CICADAS_LOUDEST = 0.32f, CICADAS_INDOORS = 0.22f;
    /** How many people make a murmur, how many make it as loud as it gets, and how far away they count. */
    private static final int CROWD_FROM = 4, CROWD_FULL = 14;
    private static final double CROWD_WITHIN = 11;
    private static final float CHATTER_LOUDEST = 0.26f, CHATTER_OUTDOORS = 0.6f;
    /** Ticks to come in, to go out, and to stop dead when something's wrong. */
    private static final int EASE_IN = 80, EASE_OUT = 60, HUSH = 6;
    /** How often to look round, in ticks. */
    private static final int LOOK_EVERY = 10;

    private static Loop cicadas = null, chatter = null;
    private static float outdoors = 0f;
    private static int ticks = 0;

    private DayAmbience() {
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(DayAmbience::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> stop(client)));
    }

    /** Everything off, at once. */
    public static void stop(MinecraftClient client) {
        if (cicadas != null) client.getSoundManager().stop(cicadas);
        if (chatter != null) client.getSoundManager().stop(chatter);
        cicadas = chatter = null;
    }

    /**
     * Something's wrong: no insect, no voice. A scene playing (a death, a set piece), the screen gone dark or her face
     * on it, or the static of a hunt. Not drone_dread: that's only the everyday sound of some places at some hours.
     */
    private static boolean hushed(ClientPlayerEntity p) {
        if (ClientRun.chase >= 0 || ClientRun.ghost || com.kokuhaku.world.MenuRoom.holds(p)) return true;
        if (Cutscene.active() || com.kokuhaku.client.fx.ScreenFx.darkened()) return true;
        String drone = Soundscape.playing();
        if (drone.startsWith("v2.")) drone = drone.substring(3);
        return drone.equals("static_loop");
    }

    private static void tick(MinecraftClient client) {
        // Nothing new starts while the fake crash has the game "frozen".
        if (client.isPaused() || com.kokuhaku.client.insane.CrashScreen.isOpen()) return;
        ClientPlayerEntity p = client.player;
        if (p == null || client.world == null || !ClientRun.active) {
            if (cicadas != null || chatter != null) {
                fade(cicadas, 0f, EASE_OUT);
                fade(chatter, 0f, EASE_OUT);
            }
            forget();
            return;
        }
        if (++ticks % LOOK_EVERY != 0) {
            forget();
            return;
        }
        boolean hush = hushed(p);
        BlockPos head = BlockPos.ofFloored(p.getEyePos());
        float sky = client.world.isSkyVisible(head) ? 1f : 0f;
        outdoors += (sky - outdoors) * 0.35f;

        // The cicadas: summer evenings, out of the rain and the snow.
        float bugs = 0f;
        int minute = ClientRun.minute;
        if (!hush && minute >= CICADAS_FROM && minute < CICADAS_UNTIL && !client.world.isRaining() && !Schedule.isSnowDay(ClientRun.day) && warm(client, head)) {
            float rise = MathHelper.clamp((minute - CICADAS_FROM) / (float) (CICADAS_FULL - CICADAS_FROM), 0f, 1f);
            float fall = MathHelper.clamp((CICADAS_UNTIL - minute) / (float) (CICADAS_UNTIL - CICADAS_FADE), 0f, 1f);
            bugs = CICADAS_LOUDEST * Math.min(rise, fall) * MathHelper.lerp(outdoors, CICADAS_INDOORS, 1f);
        }
        cicadas = drive(client, cicadas, ModSounds.CICADAS, bugs, hush);

        // The murmur: enough people close by, in the day.
        float talk = 0f;
        if (!hush && minute >= 7 * 60 && minute < Schedule.EVENING) {
            int crowd = client.world.getEntitiesByClass(StudentEntity.class, p.getBoundingBox().expand(CROWD_WITHIN), e -> e.isAlive() && !e.isInvisible()).size();
            float many = MathHelper.clamp((crowd - CROWD_FROM) / (float) (CROWD_FULL - CROWD_FROM), 0f, 1f);
            talk = CHATTER_LOUDEST * many * MathHelper.lerp(outdoors, 1f, CHATTER_OUTDOORS);
        }
        chatter = drive(client, chatter, ModSounds.CHATTER, talk, hush);
        forget();
    }

    /** Not up a snowy mountain: cicadas don't sing in the cold. */
    private static boolean warm(MinecraftClient client, BlockPos at) {
        return client.world.getBiome(at).value().getPrecipitation(at) != Biome.Precipitation.SNOW;
    }

    /** Lets go of a loop once it's faded all the way out. */
    private static void forget() {
        if (cicadas != null && cicadas.isDone()) cicadas = null;
        if (chatter != null && chatter.isDone()) chatter = null;
    }

    /** Starts it, eases it, or lets it go: whichever gets it to this loudness. */
    private static Loop drive(MinecraftClient client, Loop loop, SoundEvent sound, float target, boolean hush) {
        if (loop != null && loop.isDone()) loop = null;
        if (loop == null) {
            if (target <= 0.001f) return null;
            loop = new Loop(sound);
            client.getSoundManager().play(loop);
        } else if (client.getSoundManager().isPlaying(loop)) {
            loop.missing = 0;
        } else if ((loop.missing += LOOK_EVERY) > 40) {
            // Dropped by the sound system (a reload, a new device): start it again where it was.
            Loop again = new Loop(sound);
            again.startAt(loop.level());
            client.getSoundManager().play(again);
            loop = again;
        }
        fade(loop, target, target <= 0.001f && hush ? HUSH : target > loop.target ? EASE_IN : EASE_OUT);
        return loop;
    }

    private static void fade(Loop loop, float to, int ticks) {
        if (loop == null || Math.abs(loop.target - to) < 0.002f) return;
        loop.fadeTo(to, ticks);
    }

    /** One loop, flat in both ears, easing its own volume. It lets itself go once it's silent. */
    private static final class Loop extends MovingSoundInstance {
        float from, target;
        int left, total, age, missing;

        Loop(SoundEvent sound) {
            super(sound, SoundCategory.AMBIENT, Random.create());
            repeat = true;
            repeatDelay = 0;
            relative = true;
            x = y = z = 0;
            attenuationType = SoundInstance.AttenuationType.NONE;
            volume = 0f;
        }

        float level() {
            return volume;
        }

        void startAt(float level) {
            volume = from = target = level;
        }

        void fadeTo(float to, int ticks) {
            from = volume;
            target = MathHelper.clamp(to, 0f, 1f);
            total = left = Math.max(1, ticks);
        }

        @Override
        public void tick() {
            age++;
            if (left > 0) {
                left--;
                float k = 1f - left / (float) total;
                k = k * k * (3f - 2f * k);
                volume = from + (target - from) * k;
            } else {
                volume = target;
            }
            if (volume <= 0.0005f && target <= 0f && left == 0 && age > 2) setDone();
        }

        /** It starts silent and fades in, so the sound system mustn't skip it for being quiet. */
        @Override
        public boolean shouldAlwaysPlay() {
            return true;
        }
    }
}
