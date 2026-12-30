package com.kokuhaku.client.insane;

import com.kokuhaku.client.GameSettings;
import com.kokuhaku.game.SetPieces;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * The client's half of the v2 set pieces (game/SetPieces): the fake crash, the chat that shouldn't exist, the photo of
 * you asleep, and the title screen remembering. Also tells the server your Scares setting, which it can't see, so its
 * scare director (game/ScareDirector) can pace things for you.
 */
public final class InsaneClient {
    /** What the server was last told, or null if it hasn't been told on this connection. */
    private static GameSettings.Scares told = null;

    private InsaneClient() {
    }

    /** Called once, from KokuhakuClient. */
    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(Net.SET_PIECE, (client, handler, buf, sender) -> {
            int kind = buf.readVarInt();
            switch (kind) {
                case SetPieces.CRASH -> {
                    int faceAt = buf.readVarInt();
                    client.execute(() -> CrashScreen.start(client, faceAt));
                }
                case SetPieces.CHAT -> {
                    int style = buf.readVarInt();
                    String name = buf.readString(), text = buf.readString();
                    client.execute(() -> FakeChat.add(client, style, name, text));
                }
                case SetPieces.PHOTO_ARM -> {
                    BlockPos head = buf.readBlockPos(), foot = buf.readBlockPos();
                    Vec3d corner = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
                    client.execute(() -> PhotoOfYou.arm(head, foot, corner));
                }
                case SetPieces.TITLE_ARM -> client.execute(TitleMemory::died);
                default -> {
                }
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(InsaneClient::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> told = null));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            told = null;
            FakeChat.clear();
            CrashScreen.abandon(client);
            PhotoOfYou.clear(client);
        }));
        HudRenderCallback.EVENT.register(FakeChat::render);
        PhotoOfYou.init();
        TitleMemory.init();
    }

    /** Answers the server about a set piece (game/SetPieces.back). */
    static void tell(int kind) {
        if (MinecraftClient.getInstance().getNetworkHandler() == null || !ClientPlayNetworking.canSend(Net.SET_PIECE_BACK)) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(kind);
        ClientPlayNetworking.send(Net.SET_PIECE_BACK, buf);
    }

    private static void tick(MinecraftClient client) {
        CrashScreen.titleTick(client);
        // Told on joining, once the server's said it can hear it, and again whenever it changes.
        if (client.getNetworkHandler() == null) return;
        GameSettings.load();
        if (GameSettings.scares == told || !ClientPlayNetworking.canSend(Net.SCARES)) return;
        told = GameSettings.scares;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(told.ordinal());
        ClientPlayNetworking.send(Net.SCARES, buf);
    }
}
