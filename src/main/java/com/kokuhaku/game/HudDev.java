package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Developer testing only (KOKUHAKU_STAGE=v2hud): everything the HUD can show, one
 * after another, about every six seconds, logged as "HUD: name". The client runs the
 * dread, the chase clock and her patience through their range on its own meanwhile
 * (see RunHud), since those come from the run's state. Then it all goes round again.
 */
public final class HudDev {
    private static final int EACH = 120;

    private HudDev() {
    }

    public static void dev(ServerPlayerEntity p, RunState s) {
        step(p, s, 0);
    }

    private static void step(ServerPlayerEntity p, RunState s, int i) {
        if (p.isDisconnected() || p.isRemoved()) return;
        String name;
        switch (i % 10) {
            case 0 -> {
                name = "day card";
                int left = Schedule.DAYS - s.day;
                RunManager.announce(p, "Day " + s.day, Schedule.WEEKDAYS[Schedule.weekday(s.day)] + "  ·  " + left + (left == 1 ? " day left" : " days left"), 0);
            }
            case 1 -> {
                name = "title";
                RunManager.announce(p, "You found something.", "A hair tie under the bench, pale pink. Someone's been sitting here a long time.", 0);
            }
            case 2 -> {
                name = "line";
                RunManager.announce(p, "", "From outside, not loudly: \"" + p.getGameProfile().getName() + "?\"", 0);
            }
            case 3 -> {
                name = "banner";
                ping(p, "Class 2-A", "Kenji", "did anyone else hear that last night", false);
            }
            case 4 -> {
                name = "banner, then another";
                ping(p, "Unknown number", "", "I saw you looking for me today.", true);
                RunManager.later(40, () -> {
                    if (!p.isDisconnected()) ping(p, "Unknown number", "", "You looked tired. Go to bed early.", true);
                });
            }
            case 5 -> {
                name = "money up";
                s.yen += 1500;
                RunManager.sendState(p, s);
            }
            case 6 -> {
                name = "money down";
                s.yen -= 1500;
                RunManager.sendState(p, s);
            }
            case 7 -> {
                name = "long title";
                RunManager.announce(p, "\"You've been asking about me.\"", "Another note, folded the same way as the first. It's in your bag.", 0);
            }
            case 8 -> {
                name = "sleep";
                RunManager.announce(p, "Later", "You earned ¥1,200.", 1);
            }
            default -> {
                name = "two at once";
                RunManager.announce(p, "The School Festival", "No lessons. The whole school's on the sports field. Fireworks at 19:00.", 0);
                RunManager.announce(p, "Day " + s.day, Schedule.WEEKDAYS[Schedule.weekday(s.day)] + "  ·  No school today  ·  Last day", 0);
            }
        }
        Kokuhaku.LOG.info("HUD: {}", name);
        RunManager.later(i % 10 == 8 || i % 10 == 9 ? EACH + 60 : EACH, () -> step(p, s, i + 1));
    }

    /** A message banner, as the phone sends one, to this player only. Nothing goes in the phone. */
    private static void ping(ServerPlayerEntity p, String chat, String sender, String body, boolean hers) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeString(chat);
        buf.writeString(sender);
        buf.writeString(body);
        buf.writeBoolean(false);
        buf.writeBoolean(false);
        buf.writeVarInt(Phone.TEXT);
        buf.writeBoolean(hers);
        ServerPlayNetworking.send(p, Net.PHONE_PING, buf);
    }
}
