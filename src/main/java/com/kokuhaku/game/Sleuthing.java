package com.kokuhaku.game;

import com.kokuhaku.block.ClueBlock.Thing;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.game.Traits.Club;
import com.kokuhaku.game.Traits.District;
import com.kokuhaku.world.town.Town;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Detective work you do with your feet. Registers tell you who's in a club or
 * lives on a street, so a clue that says "art club" sends you to the art room.
 * And every few days she drops something, somewhere she's been: a real thing on
 * the floor (Clues), that catches the light if you're near. Now and then so does
 * a girl who isn't her.
 */
final class Sleuthing {
    /**
     * Something on the floor: the place it's near (a Town place name, or "home" for the doorstep of your house), what
     * it is and looks like, what picking it up tells you, what the morning says about it, and where it is in words
     * ("in the library"), for the morning and for gossip.
     */
    record Drop(String place, Thing thing, int colour, String text, String hint, String where, int whose) {
    }

    private static final int FIRST_DROP = 2, DAYS_BETWEEN = 4;
    /** How many things she lets slip, by difficulty. */
    private static final int[] DROPS = {6, 5, 3, 2};
    /** How many things an innocent girl loses on the days between, by difficulty. */
    private static final int[] DECOYS = {0, 1, 2, 2};

    private Sleuthing() {
    }

    /** What a board says today: the dead are crossed out. */
    static String read(RunState s, String what) {
        String[] parts = what.split(":");
        Mystery m = s.mystery();
        boolean club = parts[0].equals("club");
        List<String> names = new ArrayList<>();
        for (int g = 0; g < Roster.girlsFor(s.party.size()); g++) {
            boolean in = club ? m.clubs[g] == Club.valueOf(parts[1]) : m.districts[g] == District.valueOf(parts[1]);
            if (!in) continue;
            names.add(Roster.get(g).firstName() + (s.dead.contains(g) ? " (crossed out)" : ""));
            s.known.add(g);
        }
        String title = club ? Club.valueOf(parts[1]).label() + " club" : District.valueOf(parts[1]).label();
        String line = title + ": " + (names.isEmpty() ? "no girls listed." : String.join(", ", names) + ".");
        // Read off the board, not copied out: you'll have to remember it, or come back and look.
        s.markDirty();
        return line;
    }

    /** Whether today's the day something turns up, and if so, what. All of it's true. */
    static Drop todaysDrop(RunState s, Town town) {
        if (Living.active(s)) return null;
        int[][] days = schedule(s);
        // Some days it's someone else's.
        for (int k = 0; k < days[1].length; k++) {
            if (days[1][k] == s.day) return s.dead.contains(decoy(s)) ? null : place(s, decoyTemplate(s, s.mystery(), k), decoy(s));
        }
        int index = -1;
        for (int i = 0; i < days[0].length; i++) if (days[0][i] == s.day) index = i;
        if (index < 0) return null;
        Mystery m = s.mystery();
        Student her = Roster.get(s.freeYandere());
        String clubRoom = Routines.clubPlace(m.clubs[her.id()]);
        String inClub = Clues.inClubRoom(m.clubs[her.id()]);
        // Each is a place worth going back to, and something that could only have come from her.
        Object[][] drops = {
                clip(her, clubRoom, inClub),
                cutter(her),
                {"center:Library", "by the library", Thing.BOOK, 0, "A library book, dropped face down on the floor by the library and left there. Your name is written in the margins, over and over, in pencil. "
                        + (her.length() == Traits.Length.LONG
                        ? "Pressed between two pages as a bookmark: a single hair, longer than your arm. Whoever reads this has long hair."
                        : "Caught in the spine: a few snipped hairs, none of them longer than a finger. Whoever reads this has short hair.")},
                ticket(m.districts[her.id()]),
                her.glasses() == Traits.Glasses.YES
                        ? new Object[]{"park", "in the park", Thing.LENS, 0, "A lens from a pair of glasses, lying in the grass, and beside it the tiny screw that held it in. She was here, and she can't see much without these. She wears glasses."}
                        : new Object[]{"park", "in the park", Thing.LENS_CASE, 0, "A contact lens case, the left cap screwed on crooked, as if she'd put them in here in a hurry. Whoever dropped it wears contacts. She doesn't wear glasses."},
                {clubRoom, inClub, Thing.PHOTO, 0, "A photograph of you on your first day at the gate, dropped face down on the floor. The girls around you have had their faces scratched out with the point of a compass, over and over. "
                        + "Yours is circled in red. On the back, in pencil, one letter: " + her.firstName().charAt(0) + "."},
        };
        // Which of the first two comes first is the seed's call, as it is for the other girl's.
        if (index < 2) {
            List<Integer> order = new ArrayList<>(List.of(0, 1));
            Collections.shuffle(order, new Random(s.seed ^ 0x48455253L));
            index = order.get(index);
        }
        return place(s, drops[index], her.id());
    }

    /** A hair clip with her hair still caught in it, somewhere she spends her afternoons. */
    private static Object[] clip(Student who, String clubRoom, String inClub) {
        String colour = who.hair().label().toLowerCase();
        return new Object[]{clubRoom, inClub, Thing.CLIP, who.hair().ordinal(), "A hair clip with a pink star on it, kicked into a corner. A few strands are still caught in the spring, "
                + colour + ". Whoever lost it has " + colour + " hair."};
    }

    /** A box cutter by the shoe lockers, with her class on the tape. */
    private static Object[] cutter(Student who) {
        String form = who.homeroom().label();
        return new Object[]{"foyer", "by the shoe lockers", Thing.CUTTER, who.homeroom().ordinal(), "A box cutter on the floor by the shoe lockers, the blade pushed all the way out. There's masking tape round the handle with "
                + form + " on it in marker, the way every class labels its supplies. It came from " + form + "."};
    }

    /** Something from her way home, outside your house: she stood at your gate long enough to drop it. */
    private static Object[] ticket(District d) {
        String text = switch (d) {
            case NORTH_HILL -> "A bus ticket on the ground outside your house, punched for the last North Hill bus. Someone stood by your gate a long time before walking back to the stop. She lives up on North Hill.";
            case RIVERSIDE -> "A receipt by your gate, from the konbini on the river road: one hot coffee, 11:52 at night. Someone drank it here, watching your window. She lives down by the river.";
            case STATION -> "A train ticket by your gate, clipped at the station that evening and kept in a pocket till it went soft. Someone came straight here off the train. She lives near the station.";
            case SHRINE -> "A fortune slip by your gate, from the shrine on Shrine Road. Instead of tying it up there she'd folded it small and carried it home, the long way, past your house. She lives on Shrine Road.";
        };
        return new Object[]{"home", "outside your house", Thing.TICKET, d.ordinal(), text};
    }

    /**
     * The day each of hers turns up, then each of the other girl's. Her first two
     * and the other girl's share the opening days, dealt by the seed, so neither
     * the day nor the sort of thing says whose it was.
     */
    private static int[][] schedule(RunState s) {
        int n = DROPS[s.difficulty.ordinal()], dn = DECOYS[s.difficulty.ordinal()];
        int[] hers = new int[n], theirs = new int[dn];
        for (int i = 0; i < n; i++) hers[i] = FIRST_DROP + i * DAYS_BETWEEN;
        if (dn == 0) return new int[][]{hers, theirs};
        int shared = Math.min(2, n);
        // Days 2 to 2 + shared + dn - 1, all before her third (day 10).
        List<Integer> days = new ArrayList<>();
        for (int i = 0; i < shared + dn; i++) days.add(FIRST_DROP + i);
        Collections.shuffle(days, new Random(s.seed ^ 0x44415953L));
        List<Integer> other = new ArrayList<>(days.subList(0, dn));
        List<Integer> mine = new ArrayList<>(days.subList(dn, days.size()));
        Collections.sort(other);
        Collections.sort(mine);
        for (int k = 0; k < dn; k++) theirs[k] = other.get(k);
        for (int i = 0; i < shared; i++) hers[i] = mine.get(i);
        return new int[][]{hers, theirs};
    }

    /** A drop, with the morning's word on it. Clues finds the floor for it. */
    private static Drop place(RunState s, Object[] drop, int whose) {
        String where = (String) drop[1];
        String hint = switch (s.difficulty) {
            case EASY -> "Someone's dropped something " + where + ".";
            case MEDIUM -> "Someone was seen hanging about " + where + " last night.";
            default -> "";
        };
        return new Drop((String) drop[0], (Thing) drop[2], (Integer) drop[3], (String) drop[4], hint, where, whose);
    }

    /** The girl who keeps losing things. Never her, and the same one all run. */
    static int decoy(RunState s) {
        Random r = new Random(s.seed ^ 0x4445434FL);
        Mystery m = s.mystery();
        List<Integer> girls = new ArrayList<>();
        // Sized by the party the run was dealt for (one of her each), so it holds if someone leaves.
        for (int g = 0; g < Roster.girlsFor(m.yanderes.size()); g++) if (!m.isYandere(g)) girls.add(g);
        return girls.get(r.nextInt(girls.size()));
    }

    /** What she loses, and where: the same sort of thing as hers, and true of the girl who lost it. */
    private static Object[] decoyTemplate(RunState s, Mystery m, int k) {
        Student d = Roster.get(decoy(s));
        List<Integer> order = new ArrayList<>(List.of(0, 1));
        Collections.shuffle(order, new Random(s.seed ^ 0x44524F50L));
        Object[][] templates = {
                clip(d, Routines.clubPlace(m.clubs[d.id()]), Clues.inClubRoom(m.clubs[d.id()])),
                cutter(d),
        };
        return templates[order.get(k)];
    }

    /** Whether this was the other girl's, not hers. */
    static boolean decoys(RunState s, String text) {
        for (int k = 0; k < DECOYS[s.difficulty.ordinal()]; k++) if (decoyTemplate(s, s.mystery(), k)[4].equals(text)) return true;
        return false;
    }

    /** At the end: what you picked up that wasn't hers. */
    static List<String> reelLines(RunState s) {
        List<String> lines = new ArrayList<>();
        Mystery m = s.mystery();
        Student her = Roster.get(s.freeYandere());
        // If the other girl's matched one of hers word for word, there's no telling which you picked up.
        List<String> hers = List.of((String) clip(her, "", "")[4], (String) cutter(her)[4]);
        for (int k = 0; k < DECOYS[s.difficulty.ordinal()]; k++) {
            Object[] t = decoyTemplate(s, m, k);
            String text = (String) t[4];
            if (!s.notes.contains(text) || hers.contains(text)) continue;
            lines.add("The " + (t[2] == Thing.CLIP ? "hair clip" : "box cutter") + " " + t[1] + " wasn't hers. It was "
                    + Roster.get(decoy(s)).firstName() + "'s. She'd been looking for it all week.");
        }
        return lines;
    }
}
