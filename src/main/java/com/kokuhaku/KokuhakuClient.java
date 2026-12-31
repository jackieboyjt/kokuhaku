package com.kokuhaku;

import com.kokuhaku.client.ClientRun;
import com.kokuhaku.block.ModBlocks;
import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.DevShots;
import com.kokuhaku.game.Job;
import com.kokuhaku.screen.JobScreen;
import com.kokuhaku.screen.JumpscareScreen;
import com.kokuhaku.screen.LessonScreen;
import com.kokuhaku.screen.VendingScreen;
import com.kokuhaku.screen.WalkScreen;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.Vec3d;
import com.kokuhaku.client.KeyBindings;
import com.kokuhaku.client.MenuScene;
import com.kokuhaku.client.Party;
import com.kokuhaku.client.Voice;
import com.kokuhaku.client.WindowTitle;
import com.kokuhaku.client.RunHud;
import com.kokuhaku.client.StepRule;
import com.kokuhaku.client.StudentRenderer;
import com.kokuhaku.game.RunState;
import com.kokuhaku.net.Net;
import com.kokuhaku.screen.BagScreen;
import com.kokuhaku.screen.DialogueScreen;
import com.kokuhaku.screen.EndScreen;
import com.kokuhaku.screen.TimetableScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.ResourcePackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class KokuhakuClient implements ClientModInitializer {
    public static final String MOD_ID = Kokuhaku.MOD_ID;
    public static final Identifier MENU_FONT = new Identifier(MOD_ID, "menu");

    /** Text in the menus' custom font. */
    private static final int NO_BLOOD = 0x303030;
    /** Whether the host said hello with our protocol. Read on the network thread. */
    private static volatile boolean sameVersion = false;
    private static final String OTHER_VERSION = "Your friend is playing a different version of Kokuhaku. Close the game and open the launcher to update.";

    /** Drops a host on another build, before its packets are read wrongly. */
    private static boolean otherVersion(net.minecraft.client.network.ClientPlayNetworkHandler handler) {
        if (sameVersion) return false;
        handler.getConnection().disconnect(Text.literal(OTHER_VERSION));
        return true;
    }

    public static MutableText menuText(String s) {
        // The menu font stops at ordinary letters. Her marks need the plain one, or they come out as boxes.
        if (s.equals(com.kokuhaku.game.Pages.TRUE_NAME)) return Text.literal(s);
        return Text.literal(s).styled(style -> style.withFont(MENU_FONT));
    }

    /**
     * There's no sprint key. Space stays, because it's how you swim up, and
     * jumping on land is stopped by NoJumpMixin. Older installs saved it unbound.
     */
    /** Chat, the player list and every shader key: none of them have any business in the middle of this. */
    private static void unbindTheRest(MinecraftClient client) {
        if (client.options == null) return;
        boolean changed = false;
        for (net.minecraft.client.option.KeyBinding key : client.options.allKeys) {
            boolean gone = key == client.options.chatKey || key == client.options.commandKey || key == client.options.playerListKey || key.getCategory().toLowerCase(java.util.Locale.ROOT).contains("iris");
            if (gone && !key.isUnbound()) {
                key.setBoundKey(InputUtil.UNKNOWN_KEY);
                changed = true;
            }
        }
        if (client.options.tutorialStep != net.minecraft.client.tutorial.TutorialStep.NONE) {
            client.options.tutorialStep = net.minecraft.client.tutorial.TutorialStep.NONE;
            changed = true;
        }
        if (changed) {
            net.minecraft.client.option.KeyBinding.updateKeysByCode();
            client.options.write();
        }
    }

    private static void unbindMovement(MinecraftClient client) {
        if (client.options == null || (client.options.sprintKey.isUnbound() && !client.options.jumpKey.isUnbound())) return;
        client.options.sprintKey.setBoundKey(InputUtil.UNKNOWN_KEY);
        if (client.options.jumpKey.isUnbound()) client.options.jumpKey.setBoundKey(InputUtil.Type.KEYSYM.createFromCode(GLFW.GLFW_KEY_SPACE));
        client.options.getSprintToggled().setValue(false);
        client.options.getAutoJump().setValue(false);
        KeyBinding.updateKeysByCode();
        client.options.write();
    }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(Kokuhaku.STUDENT, StudentRenderer::new);
        // Everyone near a lightning strike jumps at the crack.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof net.minecraft.entity.LightningEntity) com.kokuhaku.client.Mannerisms.thunder(entity);
        });
        // The map's look comes from its resource pack.
        FabricLoader.getInstance().getModContainer(MOD_ID).ifPresent(mod -> ResourceManagerHelper.registerBuiltinResourcePack(
                new Identifier(MOD_ID, "shota"), mod, ResourcePackActivationType.ALWAYS_ENABLED));
        KeyBindings.init();
        com.kokuhaku.client.Soundscape.init();
        com.kokuhaku.client.DayAmbience.init();
        HudRenderCallback.EVENT.register(RunHud::render);
        HudRenderCallback.EVENT.register(DialogueScreen::renderLeaving);
        HudRenderCallback.EVENT.register(com.kokuhaku.client.PhoneBanner::render);
        // Screen effects (game/Fx): its own packet, ticks and drawing, over everything else.
        com.kokuhaku.client.fx.ScreenFx.init();
        com.kokuhaku.screen.Motion.register();
        ClientTickEvents.END_CLIENT_TICK.register(com.kokuhaku.client.PhotoAlbum::tick);
        ClientTickEvents.END_CLIENT_TICK.register(com.kokuhaku.client.Snowfall::tick);
        ClientTickEvents.END_CLIENT_TICK.register(com.kokuhaku.client.TrailScene::tick);
        ClientTickEvents.END_CLIENT_TICK.register(com.kokuhaku.client.Mannerisms::tick);
        ClientTickEvents.END_CLIENT_TICK.register(com.kokuhaku.client.SkiParty::tick);
        ClientTickEvents.END_CLIENT_TICK.register(com.kokuhaku.client.VoicePlayer::tick);
        // Photosensitive mode: no sky flashing white with the lightning (the storm's bolts are real ones).
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null || client.world.getLightningTicksLeft() <= 0) return;
            boolean safe = com.kokuhaku.client.GameSettings.photosafe;
            com.kokuhaku.client.DevScript.lightning(client, safe);
            if (safe) client.world.setLightningTicksLeft(0);
        });
        WorldRenderEvents.START.register(context -> com.kokuhaku.client.DevScript.frame(MinecraftClient.getInstance()));
        WorldRenderEvents.END.register(context -> com.kokuhaku.client.PhotoAlbum.frameDrawn());
        WorldRenderEvents.END.register(context -> com.kokuhaku.client.FilmLook.worldDrawn());
        // The film look's shaders come from resources, so a reload (F3+T, a pack switched) builds them again.
        ResourceManagerHelper.get(net.minecraft.resource.ResourceType.CLIENT_RESOURCES).registerReloadListener(
                new net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener() {
                    @Override
                    public Identifier getFabricId() {
                        return new Identifier(MOD_ID, "film_look");
                    }

                    @Override
                    public void reload(net.minecraft.resource.ResourceManager manager) {
                        com.kokuhaku.client.FilmLook.reload();
                    }
                });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            com.kokuhaku.client.GameSettings.tick(client);
            MenuScene.tick(client);
            Party.tick();
            Voice.tick(client);
            WindowTitle.tick(client);
            unbindMovement(client);
            unbindTheRest(client);
            StepRule.tick(client);
            com.kokuhaku.client.Unease.tick(client);
            com.kokuhaku.client.BodyFeel.tick(client);
            if (client.player != null && ClientRun.active) {
                // Only two slots to your name.
                if (client.player.getInventory().selectedSlot > 1) client.player.getInventory().selectedSlot = 0;
            }
            while (KeyBindings.MUTE.wasPressed()) Voice.muted = !Voice.muted;
            while (KeyBindings.PHONE.wasPressed()) {
                if (ClientRun.active && client.currentScreen == null) ClientPlayNetworking.send(Net.OPEN_PHONE, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.empty());
            }
            while (KeyBindings.TIMETABLE.wasPressed()) {
                if (ClientRun.active && client.currentScreen == null) {
                    client.setScreen(new TimetableScreen());
                }
            }
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> MenuScene.joined(client)));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            sameVersion = false;
            ClientRun.reset();
            com.kokuhaku.client.BodyFeel.reset();
            com.kokuhaku.client.RadioPlayer.stop(client);
            Cutscene.stop();
            Party.reset();
            MenuScene.disconnected();
            Voice.stopAll();
            com.kokuhaku.client.VoicePlayer.stop();
            com.kokuhaku.client.OutfitSkins.clear();
            com.kokuhaku.client.PhotoAlbum.clear(client);
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.HELLO, (client, handler, buf, sender) -> {
            int protocol = buf.readVarInt();
            if (protocol == Net.PROTOCOL) sameVersion = true;
            else handler.getConnection().disconnect(Text.literal(OTHER_VERSION));
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Cutscene.tick();
            com.kokuhaku.client.Journey.sounds();
            DevShots.uiTest(client);
        });
        // The v2 set pieces: the fake crash, the chat that isn't there, the photo, the title remembering.
        // After WindowTitle's tick, so the crash can freeze the window's title.
        com.kokuhaku.client.insane.InsaneClient.init();
        ClientPlayNetworking.registerGlobalReceiver(Net.PARTY, (client, handler, buf, sender) -> {
            List<Party.Member> members = new ArrayList<>();
            int count = buf.readVarInt();
            for (int i = 0; i < count; i++) members.add(new Party.Member(buf.readUuid(), buf.readString(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
            client.execute(() -> Party.members = members);
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.RUN_START, (client, handler, buf, sender) -> client.execute(() -> {
            // A new run: nobody's still in last run's clothes.
            com.kokuhaku.client.OutfitSkins.clear();
            MenuScene.runStarted(client);
        }));
        ClientPlayNetworking.registerGlobalReceiver(Net.PEEK_PATH, (client, handler, buf, sender) -> {
            List<Vec3d> path = new ArrayList<>();
            int count = buf.readVarInt();
            for (int i = 0; i < count; i++) path.add(new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble()));
            client.execute(() -> Cutscene.walkPath = path);
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.VOICE_OUT, (client, handler, buf, sender) -> {
            UUID who = buf.readUuid();
            float gain = buf.readFloat();
            byte[] data = buf.readByteArray(1024);
            Voice.play(client, who, gain, data); // right away: the game thread would only bunch them up
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.SHOT, (client, handler, buf, sender) -> client.execute(() -> {
            // Only the host's own client, or one with the dev variables, takes the shot. A guest never does.
            if (DevShots.ON || client.getServer() != null) DevShots.take();
        }));
        ClientPlayNetworking.registerGlobalReceiver(Net.RADIO, (client, handler, buf, sender) -> {
            boolean on = buf.readBoolean();
            net.minecraft.util.math.BlockPos at = buf.readBlockPos();
            int track = buf.readVarInt();
            client.execute(() -> com.kokuhaku.client.RadioPlayer.set(client, on, at, track));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.WALK_CLOCK, (client, handler, buf, sender) -> {
            int age = buf.readVarInt();
            client.execute(() -> com.kokuhaku.client.Cutscene.walkClock(age));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.RADIO_OPEN, (client, handler, buf, sender) -> {
            boolean under = buf.readBoolean();
            int[] tracks = buf.readIntArray();
            client.execute(() -> {
                com.kokuhaku.client.RadioPlayer.playlist = tracks;
                // With it off, the bar and the play button go with a song this station has.
                if (!com.kokuhaku.client.RadioPlayer.on() && tracks.length > 0 && java.util.Arrays.stream(tracks).noneMatch(t -> t == com.kokuhaku.client.RadioPlayer.track)) com.kokuhaku.client.RadioPlayer.track = tracks[0];
                client.setScreen(new com.kokuhaku.screen.RadioScreen(under));
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.TRAY, (client, handler, buf, sender) -> {
            String item = buf.readString();
            client.execute(() -> com.kokuhaku.client.ClientRun.tray = item.isEmpty() ? null : new net.minecraft.item.ItemStack(net.minecraft.registry.Registries.ITEM.get(new net.minecraft.util.Identifier(item))));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.WALK_HOLD, (client, handler, buf, sender) -> {
            boolean hold = buf.readBoolean();
            client.execute(() -> Cutscene.holdWalk(hold));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.TRAIL, (client, handler, buf, sender) -> {
            Vec3d from = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3d to = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3d her = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            int[] times = buf.readIntArray();
            client.execute(() -> com.kokuhaku.client.TrailScene.start(from, to, her, times));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.CUTSCENE, (client, handler, buf, sender) -> {
            Cutscene.Type type = Cutscene.Type.values()[buf.readVarInt()];
            Vec3d cam = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3d look = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3d head = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3d foot = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            int ticks = buf.readVarInt();
            String text = buf.readString();
            client.execute(() -> Cutscene.start(type, cam, look, head, foot, ticks, text));
        });
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.AFTER_ENTITIES.register(com.kokuhaku.client.ChalkBoard::render);
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.AFTER_ENTITIES.register(com.kokuhaku.client.SkiParty::renderChairs);
        com.kokuhaku.client.PosterWall.init();
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderLayer.getCutout(), ModBlocks.EVIDENCE, ModBlocks.PHOTOS, ModBlocks.CLUE);
        com.kokuhaku.client.MachineModels.init();
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderLayer.getCutout(), com.kokuhaku.block.StreetBlocks.CUTOUT);
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderLayer.getCutout(), com.kokuhaku.block.SchoolBlocks.CUTOUT);
        com.kokuhaku.client.PlaceRenders.init();
        com.kokuhaku.client.PowerRenders.init();
        // With blood off, the stains are only ever dark marks.
        net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.BLOCK.register((state, world, pos, tint) -> com.kokuhaku.client.GameSettings.noBlood ? NO_BLOOD : 0xFFFFFF, ModBlocks.EVIDENCE);
        net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.BLOCK.register((state, world, pos, tint) -> com.kokuhaku.block.ClueBlock.HAIR_RGB[Math.min(state.get(com.kokuhaku.block.ClueBlock.COLOUR), 6)], ModBlocks.CLUE);
        ClientPlayNetworking.registerGlobalReceiver(Net.LESSON, (client, handler, buf, sender) -> {
            NbtCompound nbt = buf.readNbt();
            client.execute(() -> client.setScreen(new LessonScreen(nbt)));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.PRACTICAL, (client, handler, buf, sender) -> {
            boolean kitchen = buf.readBoolean();
            int level = buf.readVarInt();
            client.execute(() -> client.setScreen(new com.kokuhaku.screen.PracticalScreen(kitchen, level)));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.HOOPS, (client, handler, buf, sender) -> {
            int level = buf.readVarInt();
            client.execute(() -> client.setScreen(new com.kokuhaku.screen.HoopScreen(level)));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.GHOST, (client, handler, buf, sender) -> client.execute(() -> {
            // Out of the chair: the room's scene gives the HUD back as it was, so that comes first.
            Cutscene.stop();
            JumpscareScreen.reset();
            client.options.hudHidden = false;
            ClientRun.ghost = true;
            client.setScreen(null);
        }));
        ClientPlayNetworking.registerGlobalReceiver(Net.OPEN_VENDING, (client, handler, buf, sender) -> {
            int yen = buf.readVarInt();
            client.execute(() -> client.setScreen(new VendingScreen(yen)));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.OPEN_TICKETS, (client, handler, buf, sender) -> {
            com.kokuhaku.screen.TicketScreen screen = com.kokuhaku.screen.TicketScreen.read(buf);
            client.execute(() -> client.setScreen(screen));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.OPEN_JOB, (client, handler, buf, sender) -> {
            Job job = Job.values()[buf.readVarInt()];
            int yen = buf.readVarInt();
            client.execute(() -> client.setScreen(new JobScreen(job, yen)));
        });

        ClientPlayNetworking.registerGlobalReceiver(Net.STATE, (client, handler, buf, sender) -> {
            if (otherVersion(handler)) return;
            int day = buf.readVarInt(), minute = buf.readVarInt(), guesses = buf.readVarInt();
            Difficulty difficulty = Difficulty.values()[buf.readVarInt()];
            RunState.Status status = RunState.Status.values()[buf.readVarInt()];
            int yen = buf.readVarInt(), locker = buf.readVarInt(), party = buf.readVarInt(), alive = buf.readVarInt();
            long week = buf.readLong();
            String objective = buf.readString();
            int dread = buf.readVarInt();
            int temper = buf.readVarInt();
            net.minecraft.util.math.BlockPos target = buf.readBoolean() ? buf.readBlockPos() : null;
            int unread = buf.readVarInt();
            int chase = buf.readVarInt();
            boolean slowing = buf.readBoolean();
            int food = buf.readVarInt(), water = buf.readVarInt();
            client.execute(() -> {
                ClientRun.chase = chase;
                ClientRun.slowing = slowing;
                ClientRun.food = food;
                ClientRun.water = water;
                ClientRun.unread = unread;
                ClientRun.target = target;
                ClientRun.dread = dread;
                ClientRun.temper = temper;
                ClientRun.week = week;
                com.kokuhaku.game.Schedule.snowSeed = status == RunState.Status.PLAYING ? week : 0;
                ClientRun.objective = objective;
                ClientRun.party = party;
                ClientRun.alive = alive;
                ClientRun.active = status == RunState.Status.PLAYING;
                ClientRun.yen = yen;
                ClientRun.locker = locker;
                ClientRun.day = day;
                ClientRun.minute = minute;
                ClientRun.guessesLeft = guesses;
                ClientRun.difficulty = difficulty;
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.ANNOUNCE, (client, handler, buf, sender) -> {
            ClientRun.Announcement a = new ClientRun.Announcement(buf.readString(), buf.readString(), buf.readVarInt());
            client.execute(() -> ClientRun.announce(a));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.DIALOGUE, (client, handler, buf, sender) -> {
            NbtCompound nbt = buf.readNbt();
            client.execute(() -> {
                // The scene's over: its last line comes down by itself.
                if (nbt != null && nbt.getBoolean("Close")) {
                    if (client.currentScreen instanceof DialogueScreen) client.setScreen(null);
                    return;
                }
                if (Cutscene.closing()) Cutscene.stop();
                if (client.currentScreen instanceof WalkScreen walk) walk.show(nbt);
                else client.setScreen(new DialogueScreen(nbt));
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.BAG, (client, handler, buf, sender) -> {
            NbtCompound nbt = buf.readNbt();
            client.execute(() -> client.setScreen(new BagScreen(nbt)));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.REEL, (client, handler, buf, sender) -> {
            String reel = buf.readString();
            client.execute(() -> ClientRun.reel = reel);
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.RECAP, (client, handler, buf, sender) -> {
            NbtCompound nbt = buf.readNbt();
            client.execute(() -> ClientRun.recap = nbt);
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.BOARD, (client, handler, buf, sender) -> {
            NbtCompound nbt = buf.readNbt();
            client.execute(() -> client.setScreen(new com.kokuhaku.screen.BoardScreen(nbt)));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.PHONE_PING, (client, handler, buf, sender) -> {
            if (otherVersion(handler)) return;
            String chat = buf.readString(), from = buf.readString(), body = buf.readString();
            boolean dead = buf.readBoolean(), photo = buf.readBoolean();
            int kind = buf.readVarInt();
            boolean hers = buf.readBoolean();
            client.execute(() -> com.kokuhaku.client.PhoneBanner.show(chat, from, body, dead, photo, kind, hers));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.PHOTO_TAKE, (client, handler, buf, sender) -> {
            int id = buf.readVarInt();
            client.execute(() -> com.kokuhaku.client.PhotoAlbum.request(id));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.OUTFITS, (client, handler, buf, sender) -> {
            int n = buf.readVarInt();
            java.util.UUID[] who = new java.util.UUID[n];
            int[] what = new int[n];
            for (int i = 0; i < n; i++) {
                who[i] = buf.readUuid();
                what[i] = buf.readVarInt();
            }
            client.execute(() -> {
                for (int i = 0; i < n; i++) com.kokuhaku.client.OutfitSkins.set(who[i], what[i]);
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.PHONE, (client, handler, buf, sender) -> {
            NbtCompound nbt = buf.readNbt();
            client.execute(() -> com.kokuhaku.screen.PhoneScreen.receive(client, nbt));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.END, (client, handler, buf, sender) -> {
            int kind = buf.readVarInt(), yandere = buf.readVarInt();
            String text = buf.readString();
            client.execute(() -> com.kokuhaku.client.Cutscene.stop());
            client.execute(() -> client.setScreen(kind >= 2 && com.kokuhaku.screen.EndingsScreen.ON ? new com.kokuhaku.screen.EndingsScreen() : kind >= 2 ? new JumpscareScreen(kind == 5 ? JumpscareScreen.UNMASK + text : text) : new EndScreen(kind == 1, text)));
        });
    }
}
