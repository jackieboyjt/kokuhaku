package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.world.town.Town;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Near the end of the month, the power goes across the whole town at once. Out
 * on the street she stops pretending and comes for you. At home you've got as
 * long as it takes someone to climb the stairs, and one place to choose.
 */
final class Blackout {
    /** The fourth Thursday. */
    private static final int DAY = 25, AT = Schedule.EVENING + 60, DARK_TICKS = 20 * 90;
    private static final Random RANDOM = new Random();
    private static final String[] PLACES = {"Under the bed.", "In the wardrobe.", "Behind the door."};

    private Blackout() {
    }

    private static boolean due(RunState s) {
        return s.day == DAY && s.minute == AT && !s.devoted && !Living.active(s) && !Kept.on(s);
    }

    static void minute(RunState s, List<ServerPlayerEntity> living, Town town) {
        if (!due(s)) return;
        Kokuhaku.LOG.info("Blackout");
        Shadow.saw(s, "The whole town went dark at seven. She'd been in the substation since lunch.");
        Outage.herDoing(living.isEmpty() ? null : living.get(0).server, s, living);
        List<ServerPlayerEntity> outside = new ArrayList<>();
        for (ServerPlayerEntity p : living) {
            p.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, DARK_TICKS, 0, false, false));
            p.playSound(SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.MASTER, 1f, 0.6f);
            // Everything dying at once: a crack of static, a dip to black, and a long low sound under it all.
            Fx.to(p).sound(ModSounds.STATIC_BURST, 0.8f, 0.7f).sound(ModSounds.RUMBLE_SUB, 0.7f, 0.8f)
                    .fadeTo(3, 0xE0000000, Fx.Ease.LINEAR).hold(16).fadeIn(40)
                    .at(0).shake(0.3f, 10).vignette(0.7f, 20 * 20).send();
            Radio.silence(p);
            if (RunManager.isHomeNow(p, s)) hide(p, s);
            else if (Ward.isAdmitted(p)) RunManager.tell(p, "The power's gone.", "The ward lights die. Somewhere down the hall, a generator coughs and catches.");
            else {
                RunManager.tell(p, "The power's gone.", "Every light in town, all at once. Get home.");
                // Not the one she promised to leave alone, and not someone already in the middle of something.
                if (!Accomplice.is(p) && !RunManager.inScene(p)) outside.add(p);
            }
        }
        // There's only one of her. She picks one of you, and if there's no way to
        // come at that one, she tries the next.
        Collections.shuffle(outside, RANDOM);
        for (ServerPlayerEntity p : outside) {
            if (Stalker.comeFor(p, s, town)) break;
        }
    }

    private static void hide(ServerPlayerEntity p, RunState s) {
        int wrong = RANDOM.nextInt(PLACES.length);
        Talk.Option[] options = new Talk.Option[PLACES.length];
        for (int i = 0; i < PLACES.length; i++) {
            boolean found = i == wrong;
            options[i] = Talk.option(PLACES[i], q -> {
                // Holding your breath in there, and the stairs.
                Fx.to(q).vignette(0.85f, 140).sound(ModSounds.HEARTBEAT_FAST, 0.8f, 1f).send();
                Vec3d near = q.getPos();
                for (int step = 0; step < 4; step++) {
                    float loud = 0.45f + step * 0.15f;
                    Dread.later(q, 10 + step * 12, () -> Sfx.at(q, SoundEvents.BLOCK_WOOD_STEP, near.add(0, 1, 0), loud, 0.75f));
                }
                if (found) {
                    // The steps stop right beside you. A breath. A face in the dark, not quite a face.
                    Dread.later(q, 62, () -> Sfx.near(q, ModSounds.BREATH_CLOSE, 1f, 0.9f));
                    Fx.to(q).at(84).sound(ModSounds.STING_SHORT, 0.9f, 0.8f).face(s.freeYandere(), 14, Fx.Face.SILHOUETTE)
                            .shake(0.6f, 10).hold(14).fadeOut(2).hold(16).fadeIn(30).send();
                    s.longed(1);
                    s.notes.add("The night the power went, someone found you in the dark. They didn't do anything. They said goodnight.");
                    s.markDirty();
                    Talk.say(q, "In the dark", "The steps stop right beside you. Someone crouches down. You can hear them smiling. \"Goodnight.\" Then they're gone, and the lights don't come back until morning.", Talk.leave("..."));
                } else {
                    Dread.later(q, 80, () -> Sfx.near(q, ModSounds.DOOR_SLAM, 0.45f, 0.8f));
                    Talk.say(q, "In the dark", "The steps go past. The door of your room opens, stays open a long time, and closes. You don't move until it's light.", Talk.leave("..."));
                }
            });
        }
        Talk.say(p, "The power's gone.", "Every light on the street, all at once. Then, downstairs, your front door opens. You locked that. There's time to do one thing.", options);
    }
}
