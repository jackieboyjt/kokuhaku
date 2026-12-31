package com.kokuhaku.client;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.screen.MenuButton;
import com.kokuhaku.screen.DialogueScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Developer testing only, each part off unless its variable is set. Times are D:HH:MM, the run's day and clock.
 * KOKUHAKU_CLICK=name=n answers the nth option the first time someone of that name asks something (several, split by ;, in turn; a name of * answers anyone, every time).
 * KOKUHAKU_QUITAT=D:HH:MM brings up Quit and presses it (KOKUHAKU_QUITFILE=path: once that file exists). KOKUHAKU_BAGAT=D:HH:MM opens your bag.
 * KOKUHAKU_BURST=D:HH:MM:n takes a picture every other tick for n ticks. KOKUHAKU_FLASHLOG=1 logs every frame drawn
 * while the sky is lit by lightning, and every time photosensitive mode puts it out.
 */
public final class DevScript {
    private static final String CLICK = System.getenv("KOKUHAKU_CLICK"), QUIT_AT = System.getenv("KOKUHAKU_QUITAT"),
            BAG_AT = System.getenv("KOKUHAKU_BAGAT"), BURST = System.getenv("KOKUHAKU_BURST");
    public static final boolean FLASHLOG = "1".equals(System.getenv("KOKUHAKU_FLASHLOG"));
    private static boolean quitting, bagged;
    private static int clickNext;
    private static int quitTicks, burstLeft = -1, burstTick;
    private static int flashFrames;

    private DevScript() {
    }

    private static String now() {
        return ClientRun.day + ":" + String.format("%02d:%02d", ClientRun.minute / 60 % 24, ClientRun.minute % 60);
    }

    public static void tick(MinecraftClient client) {
        if (client.player == null || !ClientRun.active) return;
        String now = now();
        if (CLICK != null && clickNext < CLICK.split(";").length && client.currentScreen instanceof DialogueScreen sc) {
            String[] want = CLICK.split(";")[clickNext].split("=");
            String name = String.valueOf(get(sc, "name"));
            boolean any = want[0].equals("*");
            if ((any || name.contains(want[0])) && Boolean.TRUE.equals(get(sc, "skipped"))) {
                List<MenuButton> b = new ArrayList<>();
                for (var e : sc.children()) if (e instanceof MenuButton m) b.add(m);
                boolean in = !b.isEmpty();
                for (MenuButton m : b) if (m instanceof AnimatedButton a && a.entered() < 1f) in = false;
                int pick = Math.min(Integer.parseInt(want[1]), b.size() - 1);
                if (in && pick >= 0) {
                    // "*" answers everyone, every time, and stays.
                    if (!any) clickNext++;
                    Kokuhaku.LOG.info("DevScript: answering {} with option {} at {}", name, pick, now);
                    sc.mouseClicked(b.get(pick).getX() + 2, b.get(pick).getY() + 2, 0);
                }
            } else if (any || name.contains(want[0])) {
                sc.mouseClicked(0, 0, 0);
            }
        }
        if (BAG_AT != null && !bagged && now.equals(BAG_AT)) {
            bagged = true;
            Kokuhaku.LOG.info("DevScript: opening the bag at {}", now);
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(com.kokuhaku.net.Net.OPEN_BAG, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.empty());
        }
        if (BURST != null && burstLeft < 0 && BURST.startsWith(now + ":")) {
            burstLeft = Integer.parseInt(BURST.substring(now.length() + 1));
            Kokuhaku.LOG.info("DevScript: burst of pictures from {}", now);
        }
        if (burstLeft > 0) {
            burstLeft--;
            if (++burstTick % 2 == 0) DevShots.take();
        }
        String quitFile = System.getenv("KOKUHAKU_QUITFILE");
        if (quitFile != null && !quitting && java.nio.file.Files.exists(java.nio.file.Path.of(quitFile))) {
            quitting = true;
            Kokuhaku.LOG.info("DevScript: quitting at {} (asked to)", now);
            client.setScreen(new com.kokuhaku.screen.QuitScreen(null));
        }
        if (QUIT_AT != null && !quitting && now.equals(QUIT_AT)) {
            quitting = true;
            Kokuhaku.LOG.info("DevScript: quitting at {}", now);
            client.setScreen(new com.kokuhaku.screen.QuitScreen(null));
        }
        if (quitting && ++quitTicks == 40 && client.currentScreen instanceof com.kokuhaku.screen.QuitScreen q) {
            for (var e : q.children()) {
                if (e instanceof AnimatedButton a) {
                    Kokuhaku.LOG.info("DevScript: pressing {}", a.getMessage().getString());
                    q.mouseClicked(a.getX() + 2, a.getY() + 2, 0);
                    break;
                }
            }
        }
    }

    /** Photosensitive mode's lightning, as the tick ends: was the sky about to flash? */
    public static void lightning(MinecraftClient client, boolean putOut) {
        if (FLASHLOG) Kokuhaku.LOG.info("Lightning: sky lit for {} ticks{}", client.world.getLightningTicksLeft(), putOut ? ", put out (photosensitive)" : "");
    }

    /** Each frame drawn: count the ones drawn with the sky lit. */
    public static void frame(MinecraftClient client) {
        if (!FLASHLOG || client.world == null || client.world.getLightningTicksLeft() <= 0) return;
        flashFrames++;
        Kokuhaku.LOG.info("Lightning: frame drawn with the sky lit ({} so far, photosensitive {})", flashFrames, GameSettings.photosafe);
    }

    private static Object get(Object o, String name) {
        try {
            Class<?> c = o.getClass();
            while (c != null) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(o);
                } catch (NoSuchFieldException e) {
                    c = c.getSuperclass();
                }
            }
        } catch (ReflectiveOperationException e) {
            return null;
        }
        return null;
    }
}
