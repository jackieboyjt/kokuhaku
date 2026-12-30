package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.PlaySoundFromEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.StopSoundS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sounds from the server: to one player, somewhere near them or behind them, or
 * out loud in the world for everyone. And the drone under everything (client.Soundscape).
 * Scares go out on the AMBIENT channel, like RunManager.soundFor.
 */
public final class Sfx {
    private static final SoundCategory CATEGORY = SoundCategory.AMBIENT;

    private Sfx() {
    }

    /** A sound only this player hears, from that spot. */
    public static void at(ServerPlayerEntity p, SoundEvent sound, Vec3d at, float vol, float pitch) {
        if (p == null || sound == null) return;
        p.networkHandler.sendPacket(new PlaySoundS2CPacket(Registries.SOUND_EVENT.getEntry(sound), CATEGORY,
                at.x, at.y, at.z, vol, pitch, p.getRandom().nextLong()));
    }

    /** A sound only this player hears, right where they are. */
    public static void near(ServerPlayerEntity p, SoundEvent sound, float vol, float pitch) {
        if (p == null) return;
        at(p, sound, p.getEyePos(), vol, pitch);
    }

    /** A sound only this player hears, a few blocks behind where they're looking, at head height. */
    public static void behind(ServerPlayerEntity p, SoundEvent sound, double distance, float vol) {
        if (p == null) return;
        at(p, sound, behindOf(p, distance), vol, 1f);
    }

    /** Where "behind them" is: back along the way they're facing, level with their head. */
    public static Vec3d behindOf(ServerPlayerEntity p, double distance) {
        float yaw = p.getYaw() * MathHelper.RADIANS_PER_DEGREE;
        Vec3d back = new Vec3d(MathHelper.sin(yaw), 0, -MathHelper.cos(yaw)); // the opposite of facing
        return p.getEyePos().add(back.multiply(distance));
    }

    /** A sound out loud in the world: anyone near enough hears it. */
    public static void world(ServerWorld world, Vec3d pos, SoundEvent sound, float vol, float pitch) {
        if (world == null || sound == null) return;
        world.playSound(null, pos.x, pos.y, pos.z, sound, CATEGORY, vol, pitch);
    }

    /**
     * A sound inside their own head: it goes where they go, so running doesn't leave it behind on the road. Still on
     * the AMBIENT channel, so stop() can cut it short.
     */
    public static void inHead(ServerPlayerEntity p, SoundEvent sound, float vol, float pitch) {
        if (p == null || sound == null) return;
        p.networkHandler.sendPacket(new PlaySoundFromEntityS2CPacket(Registries.SOUND_EVENT.getEntry(sound), CATEGORY, p, vol, pitch, p.getRandom().nextLong()));
    }

    /** How long each heartbeat sample runs, in ticks (they're several beats long). */
    private static final int HEARTBEAT_FAST_TICKS = 93, HEARTBEAT_SLOW_TICKS = 109;
    /** Each player's heartbeat playing now: the server tick it started, and whether it's the fast one. */
    private static final Map<UUID, long[]> beating = new HashMap<>();

    /**
     * Their own heart, loud in their ears. Only ever one at a time: a new one before the last has run out cuts the
     * last off, so two never beat out of step with each other.
     */
    public static void heartbeat(ServerPlayerEntity p, boolean fast) {
        if (p == null || p.server == null) return;
        long now = p.server.getTicks();
        long[] was = beating.get(p.getUuid());
        if (was != null && was[0] <= now && now - was[0] < (was[1] != 0 ? HEARTBEAT_FAST_TICKS : HEARTBEAT_SLOW_TICKS)) {
            stop(p, was[1] != 0 ? ModSounds.HEARTBEAT_FAST : ModSounds.HEARTBEAT_SLOW);
        }
        beating.put(p.getUuid(), new long[]{now, fast ? 1 : 0});
        inHead(p, fast ? ModSounds.HEARTBEAT_FAST : ModSounds.HEARTBEAT_SLOW, fast ? 0.9f : 0.75f, 1f);
    }

    /** One of the whispers, just behind them. */
    public static void whisper(ServerPlayerEntity p) {
        if (p == null) return;
        behind(p, ModSounds.WHISPER, 1.6 + p.getRandom().nextDouble(), 0.7f);
    }

    /** Cuts a sound short for this player (a looping one, or a sting that should stop dead). */
    public static void stop(ServerPlayerEntity p, SoundEvent sound) {
        if (p == null || sound == null) return;
        p.networkHandler.sendPacket(new StopSoundS2CPacket(sound.getId(), CATEGORY));
    }

    /**
     * The drone under everything, for this player. The old one fades out as the new one fades in.
     * drone(p, "drone_dread", 0.6f, 60) to start one; drone(p, null, 0f, 40) to fade to nothing.
     * Asking for the drone that's already playing just moves its volume.
     */
    public static void drone(ServerPlayerEntity p, String id, float volume, int fadeTicks) {
        if (p == null) return;
        String name = id == null ? "" : id.startsWith("v2.") ? id.substring(3) : id;
        if (!name.isEmpty() && ModSounds.v2(name) == null) {
            Kokuhaku.LOG.warn("No such drone: {}", id);
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeString(name);
        buf.writeFloat(MathHelper.clamp(volume, 0f, 1f));
        buf.writeVarInt(Math.max(0, fadeTicks));
        ServerPlayNetworking.send(p, Net.SOUNDSCAPE, buf);
    }

    // ------------------------------------------------------------------------------------------
    // Developer testing only

    /** How long to leave each sound before the next, in ticks (a little over its length). */
    private static final Map<String, Integer> DEV_TICKS = Map.ofEntries(
            Map.entry("sting_slam", 110), Map.entry("sting_screech", 95), Map.entry("sting_short", 45),
            Map.entry("sting_reverse", 135), Map.entry("heartbeat_slow", 115), Map.entry("heartbeat_fast", 100),
            Map.entry("breath_close", 155), Map.entry("whisper_1", 80), Map.entry("whisper_2", 90),
            Map.entry("whisper_3", 100), Map.entry("whisper", 100), Map.entry("static_burst", 35),
            Map.entry("rumble_sub", 135), Map.entry("her_lullaby", 245), Map.entry("her_lullaby_broken", 345),
            Map.entry("phone_ring_wrong", 170), Map.entry("door_slam", 60), Map.entry("knock_three", 55),
            Map.entry("scrape_metal", 80), Map.entry("glass_crack", 45), Map.entry("giggle_distant", 85),
            Map.entry("tinnitus", 145), Map.entry("transition_whoosh", 55));
    /** Loops get this long, fading in and out, before the next. */
    private static final int DEV_LOOP_TICKS = 200;

    private static boolean loops(String name) {
        return name.startsWith("drone_") || name.equals("static_loop");
    }

    /**
     * KOKUHAKU_STAGE=sounds: every v2 sound in turn, named as it plays. KOKUHAKU_SOUND=<name>
     * plays only that one.
     */
    static void dev(ServerPlayerEntity p) {
        String only = System.getenv("KOKUHAKU_SOUND");
        List<String> names;
        if (only != null && !only.isBlank()) {
            String name = only.trim().startsWith("v2.") ? only.trim().substring(3) : only.trim();
            if (ModSounds.v2(name) == null) {
                Kokuhaku.LOG.warn("KOKUHAKU_SOUND: no such sound {}", only);
                p.sendMessage(Text.literal("No such sound: " + only), false);
                return;
            }
            names = List.of(name);
        } else {
            names = List.copyOf(ModSounds.v2Names());
        }
        devNext(p, names, 0);
    }

    private static void devNext(ServerPlayerEntity p, List<String> names, int i) {
        if (i >= names.size() || p.isRemoved()) {
            Kokuhaku.LOG.info("Sounds: done");
            return;
        }
        String name = names.get(i);
        Kokuhaku.LOG.info("Sounds: {} ({}/{})", name, i + 1, names.size());
        p.sendMessage(Text.literal(name), true);
        int wait;
        if (loops(name)) {
            drone(p, name, 0.8f, 40);
            RunManager.later(DEV_LOOP_TICKS - 40, () -> drone(p, null, 0f, 40));
            wait = DEV_LOOP_TICKS + 10;
        } else if (name.equals("whisper")) {
            whisper(p);
            wait = DEV_TICKS.get(name);
        } else {
            near(p, ModSounds.v2(name), 1f, 1f);
            wait = DEV_TICKS.getOrDefault(name, 30);
        }
        RunManager.later(wait, () -> devNext(p, names, i + 1));
    }
}
