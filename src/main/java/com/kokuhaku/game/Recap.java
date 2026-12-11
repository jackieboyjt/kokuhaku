package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.game.Mystery.Clue;
import com.kokuhaku.game.Mystery.Kind;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.net.Net;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Her month, night by night, for after the ending. Where she was, who she was
 * watching, what she left lying about and who she killed, kept as it happened
 * (RunState.herLog), with what you did about each of them beside it. It's all
 * true, and all of it was there to be found.
 */
public final class Recap {
    static final int WHERE = 0, DROP = 1, DECOY = 2, KILL = 3;
    /** When she's looked for: after school on a school day, the afternoon on a day off, and late at night. */
    private static final int SCHOOL_DAY = Schedule.AFTER_SCHOOL + 40, DAY_OFF = 14 * 60, LATE = 21 * 60;

    private static final String[] HOW = {
            "She let herself in with a key she'd had cut.",
            "She rang the bell and said she'd left her notebook behind. They let her in.",
            "She came in through the kitchen window and waited in the dark.",
            "She sat on the stairs until the last light went out.",
            "She walked {o} home, and went in too.",
            "She left a note saying you wanted to meet {o}, and was there instead.",
    };

    private Recap() {
    }

    private static void log(RunState s, int day, int kind, String text, String ref) {
        String line = day + "\t" + kind + "\t" + text.replace('\t', ' ') + "\t" + (ref == null ? "" : ref.replace('\t', ' '));
        if (s.herLog.contains(line)) return;
        s.herLog.add(line);
        s.markDirty();
    }

    /** Once a minute: at the hours she's looked for, where her day has really taken her. */
    static void minute(RunState s, Town town) {
        if (town == null || s.homes == null || s.day > Schedule.DAYS || s.devoted || Living.active(s) || Kept.on(s)) return;
        boolean school = Schedule.isSchoolDay(s.day);
        // Within a while of the hour, not on the minute: a scene can carry the clock straight past it.
        int from = school ? SCHOOL_DAY : DAY_OFF;
        boolean afternoon = s.minute >= from && s.minute < from + 90;
        if (!afternoon && (s.minute < LATE || s.minute >= LATE + 60)) return;
        Mystery m = s.mystery();
        for (int y : m.yanderes) {
            String mark = "\t" + y + (afternoon ? ":A" : ":L");
            if (s.caught.contains(y) || s.herLog.stream().anyMatch(l -> l.startsWith(s.day + "\t" + WHERE + "\t") && l.endsWith(mark))) continue;
            String where;
            try {
                where = where(y, s, town, afternoon, school);
            } catch (RuntimeException e) {
                continue;
            }
            if (where == null) continue;
            String who = m.yanderes.size() > 1 ? Roster.get(y).firstName() : "she";
            String when = afternoon ? (school ? "After school" : "In the afternoon") : "Late that evening";
            String text = where.startsWith("!") ? cap(who) + where.substring(1) : when + " " + who + " was " + where + ".";
            log(s, s.day, WHERE, text, mark.substring(1));
        }
    }

    /** Her routine at this minute, in words. Null for nothing worth saying (at home late, as everyone is). */
    private static String where(int y, RunState s, Town town, boolean afternoon, boolean school) {
        String key = Routines.target(y, s, town).key();
        Mystery m = s.mystery();
        if (key.equals("home")) {
            // A "!" line is said as it is.
            if (afternoon && school && People.stayingHome(s, y)) return "! stayed at home all day, and never came in to school.";
            return null;
        }
        // Keys are what she's doing and where: "club:center:06", "hangout:beach", "secret:park".
        String what = key.startsWith("secret:") ? key : key.contains(":") ? key.substring(0, key.indexOf(':')) : key;
        String place = switch (what) {
            case "club" -> {
                String room = Routines.clubPlace(m.clubs[y]);
                String club = m.clubs[y].label().toLowerCase(java.util.Locale.ROOT);
                if (Rain.indoors(s) && m.clubs[y] == Traits.Club.TENNIS) yield "in the gym, with the tennis club, out of the rain";
                yield "in " + roomName(room) + ", with the " + club + " club";
            }
            case "hangout" -> "out " + hangoutName(key.substring(key.indexOf(':') + 1));
            case "festival" -> "at the festival";
            case "secret:hospital" -> "at the hospital, where she goes most evenings";
            case "secret:park" -> "walking in the park on her own";
            case "secret:beach" -> "walking on the beach on her own";
            case "secret:road" -> "standing at the end of your road, watching your door";
            default -> null;
        };
        return place;
    }

    private static String roomName(String place) {
        return switch (place) {
            case "center:06" -> "the art room";
            case "center:08" -> "the home economics room";
            case "gym_stage" -> "the gym, on the stage";
            case "gym_kendo" -> "the kendo hall";
            case "center:Library" -> "the library";
            case "center:07" -> "the music room";
            case "center:Darkroom" -> "the darkroom";
            case "tennis" -> "the tennis courts";
            default -> "her club room";
        };
    }

    private static String hangoutName(String place) {
        return switch (place) {
            case "station" -> "at the station";
            case "beach" -> "on the beach";
            case "park" -> "in the park";
            case "shops" -> "at the shops";
            case "field" -> "by the field";
            default -> "in town";
        };
    }

    /** Something turned up this morning: one of hers, or the other girl's. */
    static void dropped(RunState s, Sleuthing.Drop drop) {
        if (drop == null) return;
        String place = drop.where();
        if (s.mystery().isYandere(drop.whose())) {
            log(s, s.day, DROP, "She dropped something " + place + ". \"" + drop.text() + "\"", drop.text());
        } else {
            log(s, s.day, DECOY, Roster.get(drop.whose()).firstName() + " lost something " + place + ", and looked for it all week. \"" + drop.text() + "\"", drop.text());
        }
    }

    /** Somebody died tonight: whose house, how she got in, and what they knew. */
    static void killed(RunState s, int victim, boolean marked, int heldClue) {
        Student v = Roster.get(victim);
        Town town = RunManager.town();
        String where = "";
        if (town != null && s.homes != null && victim < s.homes.length) {
            Town.Home home = town.homes.get(s.homes[victim]);
            if (home.district() != null) where = ", " + home.district().livesPhrase;
        }
        String how = HOW[new Random(s.seed ^ s.day * 0x4B494C4CL).nextInt(HOW.length)].replace("{o}", v.female() ? "her" : "him");
        String why = marked ? " " + v.firstName() + " had got too close to you." : "";
        log(s, s.day, KILL, "She went to " + v.firstName() + "'s house" + where + ". " + how + why, Integer.toString(heldClue));
    }

    private static String cap(String t) {
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static String lower(String t) {
        return t.isEmpty() ? t : Character.toLowerCase(t.charAt(0)) + t.substring(1);
    }

    // ---------------------------------------------------------------- the recap itself

    /** One line on the recap: what kind of thing (for its colour), what happened, and what became of it. */
    private record Line(int day, int order, String tag, String text, String after, boolean missed) {
    }

    private static final String HER = "her", CLUE = "clue", FOUND = "found", OTHER = "other", DEATH = "death", YOU = "you", WATCH = "watch";

    static NbtCompound build(RunState s, int slot) {
        Mystery m = s.mystery();
        List<Line> lines = new ArrayList<>();
        int lastDay = Math.max(1, Math.min(s.day, Schedule.DAYS + 1));

        // What she left lying about, and what she did, as logged.
        int dropsHers = 0, dropsFound = 0;
        java.util.Map<String, String> lastWhere = new java.util.HashMap<>();
        for (String raw : s.herLog) {
            String[] f = raw.split("\t", -1);
            if (f.length < 4) continue;
            int day = parse(f[0]), kind = parse(f[1]);
            String text = f[2], ref = f[3];
            switch (kind) {
                case WHERE -> {
                    // Her club every afternoon is said once, not every day: only where she went that was different.
                    if (!text.equals(lastWhere.put(ref + text.substring(0, Math.min(12, text.length())), text))) lines.add(new Line(day, 2, HER, text, null, false));
                }
                case DROP, DECOY -> {
                    int at = s.notes.indexOf(ref);
                    String after;
                    boolean missed = false;
                    if (at >= 0) {
                        int on = at < s.noteDays.size() ? s.noteDays.get(at) : 0;
                        after = on > 0 ? (on == day ? "You picked it up the same day." : "You picked it up on day " + on + ".") : "You picked it up.";
                    } else if (s.trail.containsValue(ref)) {
                        after = "It was still lying there at the end.";
                        missed = true;
                    } else {
                        after = "Nobody picked it up.";
                        missed = true;
                    }
                    if (kind == DROP) {
                        dropsHers++;
                        if (!missed) dropsFound++;
                    }
                    lines.add(new Line(day, 0, kind == DROP ? FOUND : OTHER, text, after, kind == DROP && missed));
                }
                case KILL -> {
                    int held = parse(ref);
                    String after = null;
                    boolean missed = false;
                    if (held >= 0 && held < m.clues.size()) {
                        Clue c = m.clue(held);
                        String knew = Roster.get(c.witness()).firstName() + " knew something: \"" + c.text() + "\" ";
                        Integer on = s.foundOn.get(held);
                        if (on != null) after = knew + (on > 0 ? "You found it in the room on day " + on + "." : "You found it in the room.");
                        else {
                            after = knew + "It stayed in the room. Nobody went to look.";
                            missed = true;
                        }
                    }
                    lines.add(new Line(day, 9, DEATH, "Night. " + text, after, missed));
                }
                default -> {
                }
            }
        }

        // What she did that you never saw. The worst of it was the reel's, just now, and isn't said twice.
        java.util.Set<String> inTheReel = new java.util.HashSet<>(Shadow.moments(s));
        for (String raw : s.shadow) {
            String line = raw.startsWith("\u0001") ? raw.substring(1) : raw;
            if (!line.startsWith("Day ") || inTheReel.contains(line)) continue;
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            int day = parse(line.substring(4, colon));
            String text = line.substring(colon + 1).strip();
            // The deaths are told above, with more to them.
            if (text.endsWith("She saw to that.") || text.endsWith("She only wanted you to be frightened.")) continue;
            lines.add(new Line(day, 8, HER, text, null, false));
        }

        // Everything people noticed about her, the day they noticed it, and whether you ever asked.
        int told = 0, heard = 0;
        for (Clue c : m.clues) {
            if (c.witness() < 0 || c.day() > lastDay) continue;
            Student w = Roster.get(c.witness());
            boolean found = s.found.contains(c.id());
            if (c.kind() == Kind.TRAIT) {
                told++;
                if (found) heard++;
                String after;
                boolean missed = false;
                if (found) {
                    Integer on = s.foundOn.get(c.id());
                    after = on != null && on > 0 ? (on <= c.day() ? "You heard it that day." : "You heard it on day " + on + ".") : "You heard it.";
                } else if (s.burned.contains(c.id())) {
                    after = "She made you give it up.";
                    missed = true;
                } else if (s.dead.contains(c.witness())) {
                    after = (w.female() ? "She" : "He") + " died before you asked.";
                    missed = true;
                } else {
                    after = "Nobody asked " + (w.female() ? "her" : "him") + ".";
                    missed = true;
                }
                lines.add(new Line(c.day(), 1, CLUE, w.firstName() + " noticed something: \"" + c.text() + "\"", after, missed));
            } else if (found && (c.kind() == Kind.HERRING || c.kind() == Kind.ALIBI)) {
                String after = c.kind() == Kind.HERRING ? "True, and nothing to do with you." : c.id() == m.falseAlibi ? "It wasn't true." : m.hedged(c.id()) ? "It was true, as it happens." : null;
                if (c.kind() == Kind.HERRING && m.isYandere(c.about())) after = "True. She had worse reasons.";
                lines.add(new Line(c.day(), 1, OTHER, w.firstName() + " told you: \"" + c.text() + "\"", after, false));
            }
        }

        // Who she watched you with.
        for (int g = 0; g < Roster.girlsFor(m.party); g++) {
            int bits = s.daysWith[g];
            if (bits == 0) continue;
            for (int d = 1; d <= Math.min(30, lastDay); d++) {
                if ((bits & (1 << d)) == 0) continue;
                String text = m.isYandere(g) ? "You spent the day with her. She went over every minute of it that night."
                        : "She watched you with " + Roster.get(g).firstName() + ".";
                lines.add(new Line(d, 3, WATCH, text, null, false));
            }
        }

        // What your board said, and when.
        if (slot >= 0 && (slot + 1) * Roster.GIRLS <= s.marks.length) {
            for (int g = 0; g < Roster.girlsFor(m.party); g++) {
                int i = slot * Roster.GIRLS + g, day = s.markedOn[i];
                if (day <= 0) continue;
                boolean her = m.isYandere(g);
                String name = Roster.get(g).firstName();
                if (s.marks[i] == 3 && her) lines.add(new Line(day, 5, YOU, "You crossed " + name + " off your board.", null, true));
                if (s.marks[i] == 1) lines.add(new Line(day, 5, YOU, "You circled " + name + " on your board." + (her ? "" : " It wasn't her."), null, !her));
            }
        }

        lines.sort((a, b) -> a.day != b.day ? Integer.compare(a.day, b.day) : Integer.compare(a.order, b.order));
        NbtList days = new NbtList();
        NbtCompound current = null;
        NbtList entries = null;
        for (Line l : lines) {
            if (l.day < 1 || l.day > lastDay) continue;
            if (current == null || current.getInt("Day") != l.day) {
                current = new NbtCompound();
                current.putInt("Day", l.day);
                current.putString("Weekday", Schedule.WEEKDAYS[Schedule.weekday(l.day)]);
                entries = new NbtList();
                current.put("Lines", entries);
                days.add(current);
            }
            NbtCompound e = new NbtCompound();
            e.putString("Tag", l.tag);
            e.putString("Text", l.text);
            if (l.after != null) e.putString("After", l.after);
            e.putBoolean("Missed", l.missed);
            entries.add(e);
        }

        NbtCompound out = new NbtCompound();
        out.put("Days", days);
        NbtList head = new NbtList();
        for (int y : m.yanderes) {
            Student her = Roster.get(y);
            head.add(NbtString.of(her.name() + ". Class " + her.homeroom().label() + ", the " + m.clubs[y].label().toLowerCase(java.util.Locale.ROOT)
                    + " club, " + m.districts[y].livesPhrase + "."));
        }
        out.put("Her", head);
        NbtList sum = new NbtList();
        if (told > 0) sum.add(NbtString.of("People noticed " + told + (told == 1 ? " thing" : " things") + " about her. You heard " + heard + "."));
        if (dropsHers > 0) sum.add(NbtString.of("She dropped " + dropsHers + (dropsHers == 1 ? " thing" : " things") + ". You picked up " + dropsFound + "."));
        int by = m.knowableBy();
        if (by > 0) sum.add(NbtString.of("Everything you needed was out there by day " + by + "."));
        out.put("Summary", sum);
        // And at the end, what was true that the days don't say.
        NbtList truths = new NbtList();
        for (String line : Shadow.truths(s, slot)) truths.add(NbtString.of(line));
        out.put("Truths", truths);
        out.putBoolean("Won", s.status == RunState.Status.WON);
        return out;
    }

    private static int parse(String t) {
        try {
            return Integer.parseInt(t.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=recap): two and a half weeks of her, lived through quickly, with
     * some of it found and some not, then a loss, so the reel and the recap come up.
     */
    static void devMonth(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        Mystery m = s.mystery();
        int slot = Math.max(0, s.party.indexOf(p.getUuid()));
        Random r = new Random(s.seed);
        List<Integer> innocents = new ArrayList<>();
        for (int g : Roster.active(s.party.size())) if (!m.isYandere(g)) innocents.add(g);
        java.util.Collections.shuffle(innocents, r);
        for (int d = 1; d <= 17; d++) {
            s.day = d;
            s.minute = Schedule.WAKE;
            Sleuthing.Drop drop = Sleuthing.todaysDrop(s, town);
            if (drop != null) {
                dropped(s, drop);
                if (d % 3 != 1) {
                    s.notes.add(drop.text());
                } else {
                    s.trail.put(new net.minecraft.util.math.BlockPos(0, -60 - d, 0), drop.text());
                }
                s.markDirty();
            }
            for (Clue c : m.clues) {
                if (c.day() == d && c.witness() >= 0 && c.kind() != Kind.NOTE && r.nextInt(3) > 0) {
                    s.found.add(c.id());
                    s.foundOn.put(c.id(), d + r.nextInt(3));
                }
            }
            if (d % 4 == 2) s.daysWith[innocents.get(d % 5)] |= 1 << d;
            s.minute = Schedule.isSchoolDay(d) ? SCHOOL_DAY : DAY_OFF;
            minute(s, town);
            s.minute = LATE;
            minute(s, town);
            if (d == 3) Shadow.saw(s, "She followed you out of school and watched you from round the corner.");
            if (d == 5) Shadow.saw(s, "She stood outside your locked door until it got light.");
            if (d == 9) Shadow.saw(s, "She made your bed while you were out. She lay in it first.");
            if (d == 6 || d == 13) {
                int victim = innocents.get(d);
                Clue held = m.clues.stream().filter(c -> c.witness() == victim && !s.found.contains(c.id())).findFirst().orElse(null);
                s.dead.add(victim);
                s.diedOn[victim] = d;
                killed(s, victim, d == 13, held == null ? -1 : held.id());
                if (held != null && d == 6) {
                    s.found.add(held.id());
                    s.foundOn.put(held.id(), 7);
                }
            }
            if (d == 8 || d == 11) {
                int g = d == 8 ? innocents.get(1) : s.freeYandere();
                s.marks[slot * Roster.GIRLS + g] = 3;
                s.markedOn[slot * Roster.GIRLS + g] = d;
            }
            s.markDirty();
        }
        s.day = 17;
        s.minute = Schedule.AFTER_SCHOOL;
        Kokuhaku.LOG.info("RECAP dev: {} logged, {} found, {} dead", s.herLog.size(), s.found.size(), s.dead.size());
    }

    static void send(ServerPlayerEntity p, RunState s) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeNbt(build(s, s.party.indexOf(p.getUuid())));
        ServerPlayNetworking.send(p, Net.RECAP, buf);
    }
}
