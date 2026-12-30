package com.kokuhaku.client;

import com.kokuhaku.ModSounds;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.MovingSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.random.Random;

import java.util.ArrayList;
import java.util.List;

/**
 * The drone under everything. The server picks one (game.Sfx.drone) and how loud, and it
 * crossfades in over whatever was playing, which fades out on its own and stops.
 */
public final class Soundscape {
    /** How long a drone can be missing from the sound system before it's started again. */
    private static final int LOST_TICKS = 40;

    private static Drone current = null;
    private static final List<Drone> fading = new ArrayList<>();
    private static int missing = 0;

    private Soundscape() {
    }

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(Net.SOUNDSCAPE, (client, handler, buf, sender) -> {
            String id = buf.readString();
            float volume = buf.readFloat();
            int fade = buf.readVarInt();
            client.execute(() -> set(client, id, volume, fade));
        });
        ClientTickEvents.END_CLIENT_TICK.register(Soundscape::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> stop(client)));
    }

    /** What's playing now, or "" for nothing. */
    public static String playing() {
        return current == null ? "" : current.name;
    }

    /** A drone asked for while the fake crash had the game "frozen": started once it lets go. */
    private static boolean queued = false;
    private static String queuedId;
    private static float queuedVolume;
    private static int queuedFade;

    /** Crossfade to this drone (or to nothing, if id is empty) at this volume over this many ticks. */
    public static void set(MinecraftClient client, String id, float volume, int fadeTicks) {
        if (com.kokuhaku.client.insane.CrashScreen.isOpen()) {
            queued = true;
            queuedId = id;
            queuedVolume = volume;
            queuedFade = fadeTicks;
            return;
        }
        SoundEvent sound = id == null || id.isEmpty() ? null : ModSounds.v2(id);
        if (current != null && sound != null && current.name.equals(id) && volume > 0f) {
            current.fadeTo(volume, fadeTicks);
            return;
        }
        if (current != null) {
            current.fadeTo(0f, fadeTicks);
            fading.add(current);
            current = null;
        }
        if (sound == null || volume <= 0f) return;
        current = new Drone(id, sound, 0f);
        current.fadeTo(volume, fadeTicks);
        client.getSoundManager().play(current);
        missing = 0;
    }

    /** Everything off, at once. */
    public static void stop(MinecraftClient client) {
        if (current != null) client.getSoundManager().stop(current);
        for (Drone d : fading) client.getSoundManager().stop(d);
        current = null;
        fading.clear();
        missing = 0;
        queued = false;
    }

    private static void tick(MinecraftClient client) {
        if (com.kokuhaku.client.insane.CrashScreen.isOpen()) return;
        if (queued) {
            queued = false;
            set(client, queuedId, queuedVolume, queuedFade);
        }
        fading.removeIf(Drone::finished);
        if (current != null && current.finished()) current = null;
        if (current == null || client.isPaused()) return;
        // The sound system drops everything on a reload (or when the device changes): start it again.
        if (!client.getSoundManager().isPlaying(current)) {
            if (++missing > LOST_TICKS) {
                Drone again = new Drone(current.name, current.event, current.level());
                again.fadeTo(current.target, Math.max(1, current.left));
                current = again;
                client.getSoundManager().play(current);
                missing = 0;
            }
        } else {
            missing = 0;
        }
    }

    /** One looping drone, flat in both ears, that eases its own volume towards where it's told. */
    private static final class Drone extends MovingSoundInstance {
        final String name;
        final SoundEvent event;
        float from, target;
        int left, total;

        Drone(String name, SoundEvent event, float start) {
            super(event, SoundCategory.AMBIENT, Random.create());
            this.name = name;
            this.event = event;
            repeat = true;
            repeatDelay = 0;
            relative = true;
            x = y = z = 0;
            attenuationType = SoundInstance.AttenuationType.NONE;
            volume = start;
            from = target = start;
        }

        float level() {
            return volume;
        }

        void fadeTo(float to, int ticks) {
            from = volume;
            target = Math.max(0f, Math.min(1f, to));
            total = left = Math.max(0, ticks);
            if (total == 0) volume = target;
        }

        boolean finished() {
            return isDone();
        }

        @Override
        public void tick() {
            if (left > 0) {
                left--;
                float k = 1f - left / (float) total;
                k = k * k * (3f - 2f * k); // ease in and out
                volume = from + (target - from) * k;
            } else {
                volume = target;
            }
            if (volume <= 0.0005f && target <= 0f && left == 0) setDone();
        }

        /** It plays silently at the start of a fade in, or the sound system would skip it. */
        @Override
        public boolean shouldAlwaysPlay() {
            return true;
        }
    }
}
