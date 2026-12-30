package com.kokuhaku.screen;

import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.UiFx;
import com.kokuhaku.client.ui.UiSounds;
import com.kokuhaku.KokuhakuClient;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.Identifier;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * How the game's own menus come and go. A screen that {@link Rises} settles into
 * place when it opens: everything on it starts a few pixels low and in the dark,
 * and lifts and brightens over a third of a second. Its buttons come in one after
 * another the first time it's laid out (not every time it's laid out again).
 * Going from one menu to another is through black ({@link #go}); back to the game
 * is straight away, because in this game you may need your eyes back quickly.
 */
public final class Motion {
    /** A screen that settles in when it opens. */
    public interface Rises {
    }

    private static final long RISE_MS = 320, FIRST_LAYOUT_MS = 120;
    private static final float RISE = 6f, DARK = 0.55f;
    /** Before every other drawing hook, so a fade over the top is never shifted with the screen. */
    private static final Identifier EARLY = new Identifier(KokuhakuClient.MOD_ID, "motion_early");
    private static final Map<Screen, Long> OPENED = new WeakHashMap<>();
    /** Which events each screen's already hooked into: a layout inside a layout fires AFTER_INIT twice on the same ones. */
    private static final Map<Screen, Object> HOOKED = new WeakHashMap<>();
    private static boolean registered = false;

    private Motion() {
    }

    /** Hooks every screen's drawing. Once, from the client's start. */
    public static void register() {
        if (registered) return;
        registered = true;
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof Rises)) return;
            OPENED.putIfAbsent(screen, Anim.now());
            // Each layout gives the screen fresh events, so these are hooked again every time,
            // but only once per set: twice would push twice and darken twice.
            Object events = ScreenEvents.afterRender(screen);
            if (HOOKED.get(screen) == events) return;
            HOOKED.put(screen, events);
            ScreenEvents.beforeRender(screen).register((s, context, mouseX, mouseY, delta) -> {
                float off = offset(s);
                context.getMatrices().push();
                if (off > 0.01f) context.getMatrices().translate(0, off, 0);
            });
            Event<ScreenEvents.AfterRender> after = ScreenEvents.afterRender(screen);
            after.addPhaseOrdering(EARLY, Event.DEFAULT_PHASE);
            after.register(EARLY, (s, context, mouseX, mouseY, delta) -> {
                context.getMatrices().pop();
                float dark = DARK * (1f - in(s));
                if (dark > 0.004f) {
                    context.getMatrices().push();
                    context.getMatrices().translate(0, 0, 400);
                    context.fill(0, 0, s.width, s.height, (int) (dark * 255) << 24 | 0x050304);
                    context.getMatrices().pop();
                }
            });
        });
    }

    /** Settles in again, as if just opened: for a page turned over in place. */
    public static void again(Screen screen) {
        if (OPENED.containsKey(screen)) OPENED.put(screen, Anim.now());
    }

    /** How far it has settled in, 0 to 1. Screens that don't rise are always in. */
    public static float in(Screen screen) {
        Long at = OPENED.get(screen);
        if (at == null) return 1f;
        return Ease.outCubic((Anim.now() - at) / (float) RISE_MS);
    }

    /** How far down it still is, in GUI pixels. */
    public static float offset(Screen screen) {
        return RISE * (1f - in(screen));
    }

    /** True while the screen's being laid out for the first time, which is when its buttons should come in. */
    public static boolean firstLayout(Screen screen) {
        Long at = OPENED.get(screen);
        return at == null || Anim.now() - at < FIRST_LAYOUT_MS;
    }

    /**
     * The first time a screen's laid out, its buttons come in one after another from
     * {@code delayMs}, in the order they were added. Laid out again (a toggle, a new size), they're just there.
     */
    public static void stagger(Screen screen, Iterable<? extends Element> children, long delayMs) {
        if (!firstLayout(screen)) return;
        int i = 0;
        for (Element e : children) if (e instanceof AnimatedButton b) b.entrance(i++, delayMs, 45);
    }

    /** To another menu, through black. */
    public static void go(Screen next) {
        UiFx.open(next);
    }

    /** Back to where this menu was opened from: another menu through black, or the game straight away. */
    public static void back(Screen parent) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (parent == null) {
            UiSounds.play("kokuhaku:v2.ui_close", 0.3f, 1f);
            client.setScreen(null);
            return;
        }
        if (UiFx.open(parent)) UiSounds.play("kokuhaku:v2.ui_close", 0.3f, 1f);
    }

    /** A screen opening over the game: its own small sound. */
    public static void opened() {
        UiSounds.play("kokuhaku:v2.ui_open", 0.3f, 1f);
    }
}
