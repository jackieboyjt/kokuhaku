package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/**
 * Screen effects for a scare, a fade or a change of scene: a short timeline of steps, sent in one packet and played on
 * the client (client/fx/ScreenFx), over the world, the HUD and any screen.
 *
 * <pre>
 * Fx.to(player).fadeOut(10, 0xFF000000).hold(20).fadeIn(30).send();
 * Fx.to(player).sound("kokuhaku:v2.sting_slam").face(skin, 14).shake(1.0f, 12).flash(0xFFFF0000, 4).send();
 * </pre>
 *
 * There's a cursor, in ticks from when it arrives. Fades are sequential: each one moves the cursor on to its end, so
 * fadeOut, hold, fadeIn reads the way it plays. Everything else starts at the cursor and overlaps whatever else starts
 * there. hold(n) moves the cursor on n ticks, then() to the end of the last step added, at(n) straight to tick n.
 *
 * The server never sees the player's settings: Scares (calm, normal, insane) and Photosensitive mode are applied on the
 * client as it plays, so send the full-strength version and let the client soften it.
 */
public final class Fx {
    // Step kinds. The client reads the same numbers.
    public static final int FADE = 0, FLASH = 1, PULSE = 2, VIGNETTE = 3, STATIC = 4, GLITCH = 5, SHAKE = 6, LOOK = 7,
            BARS = 8, FACE = 9, SLAM = 10, SUBTITLE = 11, TONE = 12, SOUND = 13;
    /** Packet flag: stop whatever's already playing first (fades and bars included). */
    public static final int CLEAR_FIRST = 1;
    /** Longest text a step carries. */
    public static final int MAX_TEXT = 512;

    /** How a fade, a look or the bars get from one value to the next. */
    public enum Ease {
        LINEAR, SMOOTH, EXPO_IN, EXPO_OUT, EXPO;

        public float apply(float t) {
            t = Math.max(0f, Math.min(1f, t));
            return switch (this) {
                case LINEAR -> t;
                case SMOOTH -> t * t * (3f - 2f * t);
                case EXPO_IN -> t <= 0f ? 0f : (float) Math.pow(2, 10 * (t - 1));
                case EXPO_OUT -> t >= 1f ? 1f : 1f - (float) Math.pow(2, -10 * t);
                case EXPO -> t <= 0f ? 0f : t >= 1f ? 1f : t < 0.5f ? (float) Math.pow(2, 20 * t - 10) / 2f : (2f - (float) Math.pow(2, -20 * t + 10)) / 2f;
            };
        }

        public static Ease of(int ordinal) {
            Ease[] all = values();
            return all[Math.floorMod(ordinal, all.length)];
        }
    }

    /** How a face comes at you. CALM on the client turns any of them into the silhouette. */
    public enum Face { PLAIN, MOUTH, SILHOUETTE }

    /** One step, as it goes down the wire. Which of a, b, c, x, y, z and text mean anything depends on the kind. */
    public record Step(int kind, int start, int duration, int color, int ease, int flags, float a, float b, float c,
                       double x, double y, double z, String text) {
        void write(PacketByteBuf buf) {
            buf.writeByte(kind);
            buf.writeVarInt(start);
            buf.writeVarInt(duration);
            buf.writeInt(color);
            buf.writeByte(ease);
            buf.writeVarInt(flags);
            buf.writeFloat(a);
            buf.writeFloat(b);
            buf.writeFloat(c);
            buf.writeDouble(x);
            buf.writeDouble(y);
            buf.writeDouble(z);
            buf.writeString(text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text, MAX_TEXT);
        }

        public static Step read(PacketByteBuf buf) {
            return new Step(buf.readByte(), buf.readVarInt(), buf.readVarInt(), buf.readInt(), buf.readByte(), buf.readVarInt(),
                    buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readString(MAX_TEXT));
        }
    }

    private final List<ServerPlayerEntity> players;
    private final List<Step> steps = new ArrayList<>();
    private int cursor = 0, lastEnd = 0, packetFlags = 0;

    private Fx(List<ServerPlayerEntity> players) {
        this.players = players;
    }

    public static Fx to(ServerPlayerEntity player) {
        return new Fx(List.of(player));
    }

    public static Fx to(Collection<ServerPlayerEntity> players) {
        return new Fx(List.copyOf(players));
    }

    /** For the client to build and play on its own screen (client.fx.ScreenFx.playHere), with nobody to send it to. */
    public static Fx local() {
        return new Fx(List.of());
    }

    /** What's been built so far, in the order it was added. */
    public List<Step> steps() {
        return List.copyOf(steps);
    }

    /** Stops everything on their screen at once: fades, bars, the lot. */
    public static void clear(ServerPlayerEntity player) {
        to(player).clearFirst().send();
    }

    // ------------------------------------------------------------------------------------------ the cursor

    /** Moves the cursor to this tick. */
    public Fx at(int tick) {
        cursor = Math.max(0, tick);
        return this;
    }

    /** Moves the cursor on. */
    public Fx hold(int ticks) {
        cursor += Math.max(0, ticks);
        return this;
    }

    /** Moves the cursor on to the end of the last step added. */
    public Fx then() {
        cursor = Math.max(cursor, lastEnd);
        return this;
    }

    /** Stop whatever's already playing before this starts. */
    public Fx clearFirst() {
        packetFlags |= CLEAR_FIRST;
        return this;
    }

    /** The tick the cursor's at, for anyone lining something up on the server. */
    public int cursor() {
        return cursor;
    }

    private Fx add(int kind, int duration, int color, Ease ease, int flags, float a, float b, float c, Vec3d at, String text) {
        duration = Math.max(1, duration);
        steps.add(new Step(kind, cursor, duration, color, ease.ordinal(), flags, a, b, c,
                at == null ? 0 : at.x, at == null ? 0 : at.y, at == null ? 0 : at.z, text == null ? "" : text));
        lastEnd = Math.max(lastEnd, cursor + duration);
        return this;
    }

    // ------------------------------------------------------------------------------------------ fades

    /** From wherever the screen is now to this colour (ARGB), and it stays there. Moves the cursor on. */
    public Fx fadeTo(int ticks, int argb, Ease ease) {
        add(FADE, ticks, argb, ease, 0, 0, 0, 0, null, null);
        cursor += Math.max(1, ticks);
        return this;
    }

    public Fx fadeOut(int ticks, int argb, Ease ease) {
        return fadeTo(ticks, argb, ease);
    }

    public Fx fadeOut(int ticks, int argb) {
        return fadeTo(ticks, argb, Ease.SMOOTH);
    }

    /** To black. */
    public Fx fadeOut(int ticks) {
        return fadeTo(ticks, 0xFF000000, Ease.SMOOTH);
    }

    /** Back from whatever colour it's faded to. Moves the cursor on. */
    public Fx fadeIn(int ticks, Ease ease) {
        // Alpha nothing: the client keeps the colour it's fading out of.
        return fadeTo(ticks, 0, ease);
    }

    public Fx fadeIn(int ticks) {
        return fadeIn(ticks, Ease.SMOOTH);
    }

    // ------------------------------------------------------------------------------------------ light

    /** A flash of colour, in at once and gone over the ticks. Photosensitive mode makes it a soft fade. */
    public Fx flash(int argb, int ticks) {
        return add(FLASH, ticks, argb, Ease.LINEAR, 0, 0, 0, 0, null, null);
    }

    /** White. */
    public Fx flash(int ticks) {
        return flash(0xFFFFFFFF, ticks);
    }

    /** The red that floods in when you're hurt and ebbs with your heart. strength 0..1. */
    public Fx pulse(float strength, int ticks) {
        return pulse(strength, ticks, 0x500008);
    }

    public Fx pulse(float strength, int ticks, int rgb) {
        return add(PULSE, ticks, rgb, Ease.LINEAR, 0, strength, 0, 0, null, null);
    }

    /** Dark round the edges. strength 0..1; it comes and goes gently at either end. */
    public Fx vignette(float strength, int ticks) {
        return vignette(strength, ticks, 0x000000, 0f);
    }

    /** In a colour (RGB), beating pulseHz times a second (0 for steady). */
    public Fx vignette(float strength, int ticks, int rgb, float pulseHz) {
        return add(VIGNETTE, ticks, rgb, Ease.SMOOTH, 0, strength, pulseHz, 0, null, null);
    }

    /** Snow on the screen, like a television between stations. strength 0..1. */
    public Fx noise(float strength, int ticks) {
        return add(STATIC, ticks, 0, Ease.LINEAR, 0, strength, 0, 0, null, null);
    }

    /** The picture breaking up: torn bands, the colours pulled apart, blocks gone wrong. strength 0..1. */
    public Fx glitch(float strength, int ticks) {
        return add(GLITCH, ticks, 0, Ease.LINEAR, 0, strength, 0, 0, null, null);
    }

    /** The world drained of colour, amount 0..1, coming and going over ramp ticks at either end. */
    public Fx desaturate(float amount, int ticks, int ramp) {
        return add(TONE, ticks, 0, Ease.SMOOTH, 0, amount, 0, ramp, null, null);
    }

    /** The world in negative. ramp 0 cuts straight in and out; Photosensitive mode always fades it. */
    public Fx invert(int ticks, int ramp) {
        return add(TONE, ticks, 0, Ease.SMOOTH, 0, 0, 1f, ramp, null, null);
    }

    // ------------------------------------------------------------------------------------------ the camera

    /** The view shaking. strength 1 is a hard jolt; about 14 shakes a second. */
    public Fx shake(float strength, int ticks) {
        return shake(strength, ticks, 14f);
    }

    public Fx shake(float strength, int ticks, float hz) {
        return add(SHAKE, ticks, 0, Ease.LINEAR, 0, strength, hz, 0, null, null);
    }

    /** Turns your head to look at this over the ticks, and lets go when it's there. */
    public Fx lookAt(Vec3d at, int ticks, Ease ease) {
        return add(LOOK, ticks, 0, ease, 0, 0, 0, 0, at, null);
    }

    public Fx lookAt(Vec3d at, int ticks) {
        return lookAt(at, ticks, Ease.SMOOTH);
    }

    /** Your head snapped round to it, in a couple of ticks. */
    public Fx snapLook(Vec3d at) {
        return lookAt(at, 3, Ease.EXPO_OUT);
    }

    /** Black bars in, top and bottom, and they stay until barsOut. */
    public Fx barsIn(int ticks) {
        return add(BARS, ticks, 0, Ease.SMOOTH, 0, 1f, 0, 0, null, null);
    }

    public Fx barsOut(int ticks) {
        return add(BARS, ticks, 0, Ease.SMOOTH, 0, 0f, 0, 0, null, null);
    }

    /** Bars in, held, and out again, from the cursor. Doesn't move the cursor. */
    public Fx letterbox(int in, int hold, int out) {
        int at = cursor;
        barsIn(in);
        cursor = at + in + hold;
        barsOut(out);
        cursor = at;
        return this;
    }

    // ------------------------------------------------------------------------------------------ her

    /** Her face, the whole screen, coming at you. skin is the student's skin (a yandere's id is her skin). */
    public Fx face(int skin, int ticks) {
        return face(skin, ticks, Face.PLAIN);
    }

    public Fx face(int skin, int ticks, Face style) {
        return add(FACE, ticks, 0, Ease.LINEAR, style.ordinal(), skin, 0, 0, null, null);
    }

    // ------------------------------------------------------------------------------------------ words

    /** One word or a few, huge in the middle, slammed on and shaking. In the game's red. */
    public Fx slam(String text, int ticks) {
        return slam(text, ticks, 0xFFD01C30);
    }

    public Fx slam(String text, int ticks, int argb) {
        return add(SLAM, ticks, argb, Ease.LINEAR, 0, 0, 0, 0, null, text);
    }

    /** A line along the bottom, typed out a letter at a time, then gone. */
    public Fx subtitle(String text, int ticks) {
        return subtitle(text, ticks, 0xFFE8E0E4);
    }

    public Fx subtitle(String text, int ticks, int argb) {
        return add(SUBTITLE, ticks, argb, Ease.LINEAR, 0, 0, 0, 0, null, text);
    }

    // ------------------------------------------------------------------------------------------ sound

    /** A sound by id, at your own ears. It needn't exist yet: if it doesn't, nothing plays. */
    public Fx sound(String id, float volume, float pitch) {
        return add(SOUND, 1, 0, Ease.LINEAR, 0, volume, pitch, 0, null, id);
    }

    public Fx sound(String id) {
        return sound(id, 1f, 1f);
    }

    public Fx sound(SoundEvent sound, float volume, float pitch) {
        return sound(sound.getId().toString(), volume, pitch);
    }

    // ------------------------------------------------------------------------------------------ sending

    public void send() {
        for (ServerPlayerEntity p : players) {
            if (p == null || p.isDisconnected()) continue;
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeVarInt(packetFlags);
            buf.writeVarInt(steps.size());
            for (Step s : steps) s.write(buf);
            ServerPlayNetworking.send(p, Net.FX, buf);
        }
    }

    // ------------------------------------------------------------------------------------------ ready-made

    /** Her face out of nowhere: the sting, the face, the jolt, a red flash and the picture breaking. About a second. */
    public static void jumpscare(ServerPlayerEntity p, int skin) {
        to(p).sound("kokuhaku:v2.sting_slam").sound("minecraft:entity.elder_guardian.curse", 0.6f, 0.6f)
                .face(skin, 18).shake(1f, 16).glitch(0.7f, 6).flash(0xFFB00010, 5).pulse(0.8f, 40)
                .hold(18).fadeOut(1).hold(6).fadeIn(14).send();
    }

    /** To black and back, for a cut: out, held, in. */
    public static void dip(ServerPlayerEntity p, int out, int hold, int in) {
        to(p).fadeOut(out).hold(hold).fadeIn(in).send();
    }

    // ------------------------------------------------------------------------------------------ developer testing

    /** Developer testing only: every effect, a few seconds apart, or just KOKUHAKU_FX's. */
    static void dev(ServerPlayerEntity p, RunState s) {
        int skin = s.freeYandere();
        Vec3d behind = p.getEyePos().subtract(p.getRotationVec(1f).multiply(6));
        List<Object[]> shows = new ArrayList<>();
        shows.add(new Object[]{"fade", (Consumer<Fx>) f -> f.fadeOut(10, 0xFF000000).hold(20).fadeIn(30)});
        shows.add(new Object[]{"fadered", (Consumer<Fx>) f -> f.fadeOut(20, 0xFF600008, Ease.EXPO_IN).hold(10).fadeIn(40, Ease.EXPO_OUT)});
        shows.add(new Object[]{"flash", (Consumer<Fx>) f -> f.flash(8).hold(20).flash(0xFFFF0000, 6)});
        shows.add(new Object[]{"pulse", (Consumer<Fx>) f -> f.pulse(1f, 60)});
        shows.add(new Object[]{"vignette", (Consumer<Fx>) f -> f.vignette(0.9f, 80, 0x200000, 1.2f)});
        shows.add(new Object[]{"static", (Consumer<Fx>) f -> f.noise(0.7f, 50).sound("minecraft:block.fire.ambient", 1f, 2f)});
        shows.add(new Object[]{"glitch", (Consumer<Fx>) f -> f.glitch(1f, 30).sound("kokuhaku:wall_glitch")});
        shows.add(new Object[]{"shake", (Consumer<Fx>) f -> f.shake(1f, 30)});
        shows.add(new Object[]{"look", (Consumer<Fx>) f -> f.lookAt(behind, 30).hold(50).snapLook(p.getEyePos().add(p.getRotationVec(1f).multiply(6)))});
        shows.add(new Object[]{"bars", (Consumer<Fx>) f -> f.letterbox(20, 50, 20).subtitle("She was waiting for you the whole time.", 80)});
        shows.add(new Object[]{"face", (Consumer<Fx>) f -> f.sound("minecraft:entity.elder_guardian.curse", 1f, 0.7f).face(skin, 20).shake(1f, 16).flash(0xFFB00010, 5).glitch(0.6f, 6)});
        shows.add(new Object[]{"mouth", (Consumer<Fx>) f -> f.sound("minecraft:entity.warden.roar", 1f, 1.4f).face(skin, 24, Face.MOUTH).shake(1.2f, 20).pulse(0.8f, 40)});
        shows.add(new Object[]{"silhouette", (Consumer<Fx>) f -> f.face(skin, 30, Face.SILHOUETTE).vignette(0.8f, 30)});
        shows.add(new Object[]{"slam", (Consumer<Fx>) f -> f.slam("MINE", 40).shake(0.6f, 10).sound("minecraft:entity.zombie.break_wooden_door", 1f, 0.6f).hold(50).slam("Found you.", 40, 0xFFFFFFFF)});
        shows.add(new Object[]{"subtitle", (Consumer<Fx>) f -> f.subtitle("You shouldn't have come back here.", 70)});
        shows.add(new Object[]{"desaturate", (Consumer<Fx>) f -> f.desaturate(1f, 70, 15)});
        shows.add(new Object[]{"invert", (Consumer<Fx>) f -> f.invert(20, 0).hold(30).invert(40, 15)});
        shows.add(new Object[]{"sound", (Consumer<Fx>) f -> f.sound("minecraft:entity.warden.heartbeat", 1f, 1f).hold(20).sound("kokuhaku:v2.not_there_yet")});
        shows.add(new Object[]{"jumpscare", null});
        String only = System.getenv("KOKUHAKU_FX");
        int at = 0;
        for (Object[] show : shows) {
            String name = (String) show[0];
            if (only != null && !only.equalsIgnoreCase(name)) continue;
            @SuppressWarnings("unchecked") Consumer<Fx> build = (Consumer<Fx>) show[1];
            RunManager.later(at, () -> {
                Kokuhaku.LOG.info("Fx: {}", name);
                if (build == null) jumpscare(p, skin);
                else {
                    Fx f = to(p);
                    build.accept(f);
                    f.send();
                }
            });
            at += 110;
        }
        if (at == 0) Kokuhaku.LOG.warn("Fx: there's no effect called {}", only);
    }
}
