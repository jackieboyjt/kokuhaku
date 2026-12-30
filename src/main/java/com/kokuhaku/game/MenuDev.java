package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Developer testing only (KOKUHAKU_STAGE=v2menus): the menus you open while you play,
 * one after another, about seven seconds apart, logged as "Menus: name": the bag, the
 * phone, the board, a vending machine and a job. Each opens over the last, so close one
 * yourself to see it go. The title's own menus are in KOKUHAKU_GUISHOTS (see GuiTour).
 */
public final class MenuDev {
    private static final int EACH = 140;
    private static final String[] NAMES = {"bag", "phone", "board", "vending", "job"};

    private MenuDev() {
    }

    public static void dev(ServerPlayerEntity p, RunState s) {
        step(p, s, 0);
    }

    private static void step(ServerPlayerEntity p, RunState s, int i) {
        if (p.isDisconnected() || p.isRemoved() || i >= NAMES.length) return;
        Kokuhaku.LOG.info("Menus: {}", NAMES[i]);
        switch (i) {
            case 0 -> RunManager.openBag(p);
            case 1 -> Phone.open(p, false);
            case 2 -> SuspectBoard.open(p, s);
            case 3 -> {
                PacketByteBuf buf = PacketByteBufs.create();
                buf.writeVarInt(s.yen);
                ServerPlayNetworking.send(p, Net.OPEN_VENDING, buf);
            }
            default -> {
                PacketByteBuf buf = PacketByteBufs.create();
                buf.writeVarInt(Job.KONBINI.ordinal());
                buf.writeVarInt(s.yen);
                ServerPlayNetworking.send(p, Net.OPEN_JOB, buf);
            }
        }
        RunManager.later(EACH, () -> step(p, s, i + 1));
    }
}
