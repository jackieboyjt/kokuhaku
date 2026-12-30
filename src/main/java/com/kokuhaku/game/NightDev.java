package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Developer testing only: KOKUHAKU_STAGE=v2... sets up one of her nights and plays it, so it can be seen without
 * waiting a month for it. Each says in the log what it's doing.
 */
final class NightDev {
    /** Out on the street, in the open, the same spot the older figure stages use. */
    private static final double STREET_X = -640.5, STREET_Y = 22, STREET_Z = -60.5;

    private NightDev() {
    }

    private static void at(ServerPlayerEntity p, RunState s, int day, int minute) {
        s.day = day;
        s.minute = minute;
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
    }

    private static void home(ServerPlayerEntity p, RunState s) {
        BlockPos inside = RunManager.town().graph.pos(RunManager.homeFor(s, p).inside());
        RunManager.later(20, () -> p.teleport(p.getServerWorld(), inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5, p.getYaw(), 0f));
    }

    private static void street(ServerPlayerEntity p) {
        p.teleport(p.getServerWorld(), STREET_X, STREET_Y, STREET_Z, 180f, 0f);
    }

    static void stage(ServerPlayerEntity p, RunState s, String stage) {
        Kokuhaku.LOG.info("Night test: {}", stage);
        int curfew = RunManager.curfewOf(s);
        switch (stage) {
            // Week three, out late: she walks after you. Listen for her breathing, watch the lights.
            case "v2stalk" -> {
                at(p, s, 20, curfew - 70);
                street(p);
            }
            // She's out behind you, and the moment you turn round to look, her face.
            case "v2lookback" -> {
                Stalker.devForce = true;
                at(p, s, 22, Schedule.EVENING + 30);
                street(p);
                RunManager.later(80, () -> {
                    Vec3d her = Stalker.devWhere();
                    Kokuhaku.LOG.info("Night test: the figure is {}", her == null ? "nowhere yet (walk about)" : "behind you; turning you round");
                    if (her != null) p.teleport(p.getServerWorld(), p.getX(), p.getY(), p.getZ(), (float) (Math.toDegrees(Math.atan2(her.z - p.getZ(), her.x - p.getX())) - 90), 0f);
                });
            }
            // She's in the house: steps on another floor, a door opens. Go and look. v2hall: she's at the end of the hall.
            case "v2house", "v2hall" -> {
                InTheHouse.devEnding = stage.equals("v2hall") ? "hall" : "empty";
                at(p, s, 22, Schedule.EVENING + 90);
                home(p, s);
                RunManager.later(80, () -> InTheHouse.dev(p, s));
            }
            // Alone: go to bed and lie awake, and something's breathing beside you.
            case "v2covers" -> {
                UnderCovers.devForce = true;
                at(p, s, 20, Schedule.AFTER_SCHOOL + 10);
                RunManager.goToSleep(p.server, s);
            }
            // The awake version (the one for a party, waiting in bed), wherever you are.
            case "v2awake" -> RunManager.later(60, () -> UnderCovers.play(p, s));
            // The bat, as a film.
            case "v2bat" -> {
                at(p, s, 20, Schedule.EVENING + 60);
                street(p);
                RunManager.later(80, () -> RunManager.caughtOutside(p, s));
            }
            // A minute to curfew, out in the open, no tea.
            case "v2caught" -> {
                at(p, s, 20, curfew - 1);
                street(p);
            }
            // Her at the door; afterwards, the phone ringing wrong and three knocks on the window upstairs.
            case "v2knock" -> {
                Knock.devHer = true;
                at(p, s, 22, Schedule.EVENING + 30);
                Rain.devStorm();
                home(p, s);
                RunManager.later(80, () -> Knock.devKnock(p, s));
            }
            case "v2phone", "v2window" -> {
                at(p, s, 22, Schedule.EVENING + 60);
                home(p, s);
                RunManager.later(80, () -> {
                    if (stage.equals("v2phone")) Knock.phone(p);
                    else Knock.window(p, s);
                });
            }
            // Grabbed from behind in week four: heartbeat, static, shaking.
            case "v2grab" -> {
                at(p, s, 22, Schedule.EVENING);
                p.teleport(p.getServerWorld(), -520.5, 22, 60.5, 180f, 0f);
                RunManager.later(40, () -> Grab.start(p, s));
            }
            // A run home after curfew in week three: one figure only, and the red when you slow down.
            case "v2chase" -> {
                at(p, s, 20, curfew - 1);
                p.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 1200, 0, false, false));
                p.teleport(p.getServerWorld(), -700.5, 22, -216.5, 0f, 0f);
            }
            // A nightmare tonight (KOKUHAKU_TERROR=HANDLE, WINDOW, UNDER_BED, BESIDE_YOU, FRONT_DOOR, BREATHING or TUNNEL picks one).
            case "v2nightmare" -> {
                Nightmares.devForce = true;
                at(p, s, 12, Schedule.AFTER_SCHOOL + 10);
                RunManager.goToSleep(p.server, s);
            }
            // The fourth Thursday, a minute before the town goes dark, at home.
            case "v2blackout" -> {
                at(p, s, 25, Schedule.EVENING + 59);
                home(p, s);
            }
            // A storm: the lights going, then someone in the flash.
            case "v2storm" -> {
                at(p, s, 10, Schedule.EVENING + 30);
                Rain.devStorm();
                street(p);
                RunManager.later(80, () -> Storm.dev(p, s, "flicker"));
                RunManager.later(260, () -> Storm.dev(p, s, "figure"));
            }
            default -> Kokuhaku.LOG.warn("Night test: no such stage {}", stage);
        }
    }
}
