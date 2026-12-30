package com.kokuhaku;

import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

public final class ModSounds {
    public static final SoundEvent CAR_ENGINE = register("car_engine");
    public static final SoundEvent CAR_HORN = register("car_horn");

    /** The v2 horror pack (assets/kokuhaku/sounds/v2, made by tools/v2-sounds/make_sounds.py). Ids are "v2.<name>". */
    private static final java.util.Map<String, SoundEvent> V2 = new java.util.LinkedHashMap<>();
    public static final SoundEvent STING_SLAM = v2reg("sting_slam");
    public static final SoundEvent STING_SCREECH = v2reg("sting_screech");
    public static final SoundEvent STING_SHORT = v2reg("sting_short");
    public static final SoundEvent STING_REVERSE = v2reg("sting_reverse");
    public static final SoundEvent HEARTBEAT_SLOW = v2reg("heartbeat_slow");
    public static final SoundEvent HEARTBEAT_FAST = v2reg("heartbeat_fast");
    public static final SoundEvent BREATH_CLOSE = v2reg("breath_close");
    public static final SoundEvent WHISPER_1 = v2reg("whisper_1");
    public static final SoundEvent WHISPER_2 = v2reg("whisper_2");
    public static final SoundEvent WHISPER_3 = v2reg("whisper_3");
    /** Any one of the three whispers. */
    public static final SoundEvent WHISPER = v2reg("whisper");
    public static final SoundEvent STATIC_BURST = v2reg("static_burst");
    public static final SoundEvent STATIC_LOOP = v2reg("static_loop");
    public static final SoundEvent DRONE_DREAD = v2reg("drone_dread");
    public static final SoundEvent DRONE_SCHOOL_NIGHT = v2reg("drone_school_night");
    public static final SoundEvent DRONE_FOREST = v2reg("drone_forest");
    public static final SoundEvent DRONE_HOME = v2reg("drone_home");
    public static final SoundEvent RUMBLE_SUB = v2reg("rumble_sub");
    public static final SoundEvent HER_LULLABY = v2reg("her_lullaby");
    public static final SoundEvent HER_LULLABY_BROKEN = v2reg("her_lullaby_broken");
    public static final SoundEvent PHONE_RING_WRONG = v2reg("phone_ring_wrong");
    public static final SoundEvent DOOR_SLAM = v2reg("door_slam");
    public static final SoundEvent KNOCK_THREE = v2reg("knock_three");
    public static final SoundEvent SCRAPE_METAL = v2reg("scrape_metal");
    public static final SoundEvent GLASS_CRACK = v2reg("glass_crack");
    public static final SoundEvent GIGGLE_DISTANT = v2reg("giggle_distant");
    public static final SoundEvent TINNITUS = v2reg("tinnitus");
    public static final SoundEvent UI_HOVER = v2reg("ui_hover");
    public static final SoundEvent UI_CLICK = v2reg("ui_click");
    public static final SoundEvent UI_OPEN = v2reg("ui_open");
    public static final SoundEvent UI_CLOSE = v2reg("ui_close");
    public static final SoundEvent UI_PAGE = v2reg("ui_page");
    public static final SoundEvent TRANSITION_WHOOSH = v2reg("transition_whoosh");
    /** Everyday life (tools/v2-sounds/daylife_sounds.py): a letter of a line typing out, the evening cicadas, a room talking. */
    public static final SoundEvent TEXT_TICK = v2reg("text_tick");
    public static final SoundEvent CICADAS = v2reg("cicadas");
    public static final SoundEvent CHATTER = v2reg("chatter");

    private ModSounds() {
    }

    private static SoundEvent register(String name) {
        Identifier id = new Identifier(Kokuhaku.MOD_ID, name);
        return Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
    }

    private static SoundEvent v2reg(String name) {
        SoundEvent e = register("v2." + name);
        V2.put(name, e);
        return e;
    }

    /** A v2 sound by its short name ("sting_slam", or "v2.sting_slam"), or null if there's no such sound. */
    public static SoundEvent v2(String name) {
        if (name == null) return null;
        return V2.get(name.startsWith("v2.") ? name.substring(3) : name);
    }

    /** Every v2 sound's short name, in the order they're listed above. */
    public static java.util.Set<String> v2Names() {
        return java.util.Collections.unmodifiableSet(V2.keySet());
    }

    /** Forces the class to load so the sounds register during mod init. */
    public static void init() {
    }
}