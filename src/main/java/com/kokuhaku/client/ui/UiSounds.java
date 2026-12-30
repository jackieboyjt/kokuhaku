package com.kokuhaku.client.ui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

import java.util.concurrent.ThreadLocalRandom;

/**
 * The menus' own sounds, played by name. A sound that isn't there (not in any
 * sounds.json yet) is simply not played, so a screen can ask for one before
 * it's been made.
 */
public final class UiSounds {
    public static final String HOVER = "kokuhaku:v2.ui_hover", CLICK = "kokuhaku:v2.ui_click";
    /** Never more than one hover sound in this long, so running down a list doesn't rattle. */
    private static final long HOVER_GAP_MS = 45;
    private static long lastHover = 0L;

    private UiSounds() {
    }

    /** Whether a sound by this name has been loaded. */
    public static boolean exists(String id) {
        Identifier at = Identifier.tryParse(id);
        MinecraftClient client = MinecraftClient.getInstance();
        return at != null && client != null && client.getSoundManager().get(at) != null;
    }

    /** Plays it if it's there; true if it was. Pitch is varied a little so repeats don't sound stamped out. */
    public static boolean play(String id, float volume, float pitch) {
        if (!exists(id)) return false;
        SoundManager sounds = MinecraftClient.getInstance().getSoundManager();
        float wobble = 1f + (ThreadLocalRandom.current().nextFloat() - 0.5f) * 0.06f;
        sounds.play(PositionedSoundInstance.master(SoundEvent.of(new Identifier(id)), pitch * wobble, volume));
        return true;
    }

    public static void hover() {
        long now = Anim.now();
        if (now - lastHover < HOVER_GAP_MS) return;
        lastHover = now;
        play(HOVER, 0.35f, 1f);
    }

    /** The click: ours if it's there, otherwise the game's own button click. */
    public static void click(SoundManager sounds) {
        if (!play(CLICK, 0.6f, 1f)) {
            sounds.play(PositionedSoundInstance.master(net.minecraft.sound.SoundEvents.UI_BUTTON_CLICK, 1f));
        }
    }
}
