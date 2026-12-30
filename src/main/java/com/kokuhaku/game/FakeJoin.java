package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * There's no chat in this game. So a line in the corner, in the game's own yellow, saying somebody joined, is wrong
 * before you've even read the name. A while later they leave. Or someone whispers to you, though nobody can. Or, with
 * friends, one of them leaves the game while they're standing right next to you, and comes back a little later.
 *
 * The name is never hers: a girl who's already dead, or one nobody can read. Insane, or the last week, only.
 */
final class FakeJoin {
    enum Variant { JOIN_LEAVE, WHISPER, FRIEND_LEFT }

    private static final int FROM_DAY_INSANE = 3, LAST_WEEK = 22;
    /** A second's chance of one, before the director's rate; more in the evening. */
    private static final float CHANCE = 1f / 420f, EVENING = 2f;
    /** Ticks between joining and leaving: the least, and how much more. */
    private static final int STAYS = 320, STAYS_MORE = 400;
    private static final String[] WHISPERS = {"turn around", "i like your room", "you look tired", "3:12", "don't lock it tonight",
            "i saw you", "you didn't look back", "who were you talking to"};
    private static final String[] SAYS = {"hi", "found you", "where did you go", "i can see your house from here", "wait for me"};

    /** Player and day: how many today. */
    private static final Map<String, Integer> today = new HashMap<>();

    private FakeJoin() {
    }

    static void clear() {
        today.clear();
    }

    static void check(ServerPlayerEntity p, RunState s, List<ServerPlayerEntity> living) {
        boolean insane = ScareDirector.insane(p);
        if (!(insane && s.day >= FROM_DAY_INSANE || s.day >= LAST_WEEK) || ScareDirector.calm(p)) return;
        String key = p.getUuid() + ":" + s.day;
        if (today.getOrDefault(key, 0) >= (insane ? 2 : 1)) return;
        float chance = CHANCE * (s.minute >= Schedule.EVENING ? EVENING : 1f);
        if (!SetPieces.roll(p, s, chance) || !ScareDirector.mayFire(p, s, ScareDirector.Kind.SCARE)) return;
        ServerPlayerEntity friend = null;
        for (ServerPlayerEntity other : living) {
            if (other != p && !SetPieces.gone(other) && other.distanceTo(p) < 24) friend = other;
        }
        Variant v;
        int roll = SetPieces.RANDOM.nextInt(100);
        if (friend != null && roll < 30) v = Variant.FRIEND_LEFT;
        else if (s.day >= 15 && roll < 60) v = Variant.WHISPER;
        else v = Variant.JOIN_LEAVE;
        today.merge(key, 1, Integer::sum);
        play(p, s, v, friend);
    }

    /** friend: whose name for FRIEND_LEFT, or null for anyone else in the run (or yourself, alone). */
    static void play(ServerPlayerEntity p, RunState s, Variant v, ServerPlayerEntity friend) {
        if (SetPieces.gone(p)) return;
        Kokuhaku.LOG.info("Fake chat for {}: {}", p.getGameProfile().getName(), v);
        ScareDirector.fired(p, ScareDirector.Kind.SCARE);
        switch (v) {
            case JOIN_LEAVE -> {
                String name = name(s);
                line(p, SetPieces.JOINED, name, "");
                int stays = STAYS + SetPieces.RANDOM.nextInt(STAYS_MORE);
                // On Insane, sometimes, she says something while she's here.
                if (ScareDirector.insane(p) && SetPieces.RANDOM.nextBoolean()) {
                    String says = SAYS[SetPieces.RANDOM.nextInt(SAYS.length)];
                    RunManager.later(stays / 2, () -> line(p, SetPieces.SAID, name, says));
                }
                RunManager.later(stays, () -> line(p, SetPieces.LEFT, name, ""));
            }
            case WHISPER -> {
                line(p, SetPieces.WHISPER, "", WHISPERS[SetPieces.RANDOM.nextInt(WHISPERS.length)]);
                Sfx.whisper(p);
            }
            case FRIEND_LEFT -> {
                ServerPlayerEntity who = friend;
                if (who == null) {
                    List<ServerPlayerEntity> others = new ArrayList<>(p.server.getPlayerManager().getPlayerList());
                    others.remove(p);
                    who = others.isEmpty() ? p : others.get(SetPieces.RANDOM.nextInt(others.size()));
                }
                String name = who.getGameProfile().getName();
                line(p, SetPieces.LEFT, name, "");
                RunManager.later(200 + SetPieces.RANDOM.nextInt(200), () -> line(p, SetPieces.JOINED, name, ""));
            }
        }
    }

    /** A girl who's dead, now and then; otherwise nobody you could name. Empty means the client scrambles it. */
    private static String name(RunState s) {
        List<Integer> dead = SetPieces.deadGirls(s);
        if (!dead.isEmpty() && SetPieces.RANDOM.nextBoolean()) return Roster.get(dead.get(SetPieces.RANDOM.nextInt(dead.size()))).firstName();
        return "";
    }

    private static void line(ServerPlayerEntity p, int style, String name, String text) {
        if (SetPieces.gone(p)) return;
        SetPieces.send(p, SetPieces.CHAT, buf -> {
            buf.writeVarInt(style);
            buf.writeString(name);
            buf.writeString(text);
        });
    }
}
