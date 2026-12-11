package com.kokuhaku.game;

import com.kokuhaku.game.Mystery.Clue;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything she really did this run, kept as it happened. When it's over the
 * mask comes off and you're shown what you walked past. Nothing here is made
 * up afterwards, so the mystery was always fair.
 */
final class Shadow {
    private static final int SHOWN = 11;
    private static final String FIRST = "Day 1: She was at your locker before the caretaker. She folded the note four times.";

    private Shadow() {
    }

    /** What she did is kept with the run now, so it lasts through a Continue. Nothing to forget here. */
    static void clear() {
    }

    /** Marks a line that would point to her (or clear someone) while friends are still out there. */
    private static final String NAMED = "\u0001";

    static void saw(RunState s, String what) {
        add(s, "Day " + s.day + ": " + what);
    }

    /** A line that gives away who she is, or who she isn't: left out of the masked reel. */
    static void sawNamed(RunState s, String what) {
        add(s, NAMED + "Day " + s.day + ": " + what);
    }

    private static void add(RunState s, String line) {
        if (s.shadow.contains(line)) return;
        s.shadow.add(line);
        s.markDirty();
    }

    /** Evenly through the month, always ending on the last thing she did. masked: nothing that names anyone. */
    private static List<String> chosen(RunState s, boolean masked) {
        List<String> events = new ArrayList<>();
        for (String line : s.shadow) {
            if (!line.startsWith(NAMED)) events.add(line);
            else if (!masked) events.add(line.substring(NAMED.length()));
        }
        List<String> picked = new ArrayList<>(List.of(FIRST));
        int room = SHOWN - 1, count = events.size();
        for (int i = 0; i < Math.min(room, count); i++) {
            picked.add(events.get(count <= room ? i : (int) Math.round(i * (count - 1) / (double) (room - 1))));
        }
        return picked;
    }

    /**
     * The worst of it, for the reel: the few things she did that come nearest you (in your room, on your bed, her
     * hand on you, someone dead for it), and always the last thing she did. In the order they happened.
     */
    static List<String> moments(RunState s) {
        List<String> all = new ArrayList<>();
        for (String line : s.shadow) all.add(line.startsWith(NAMED) ? line.substring(NAMED.length()) : line);
        if (all.size() <= MOMENTS) return all;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < all.size() - 1; i++) order.add(i);
        // Nearest first; between two as bad, the later, when she'd stopped holding back.
        order.sort((a, b) -> chill(all.get(a)) != chill(all.get(b)) ? Integer.compare(chill(all.get(b)), chill(all.get(a))) : Integer.compare(b, a));
        List<Integer> keep = new ArrayList<>(order.subList(0, MOMENTS - 1));
        keep.add(all.size() - 1);
        java.util.Collections.sort(keep);
        List<String> out = new ArrayList<>();
        for (int i : keep) out.add(all.get(i));
        return out;
    }

    /** How close a thing she did came to you. */
    private static int chill(String line) {
        String l = line.toLowerCase(java.util.Locale.ROOT);
        int score = 0;
        for (String[] tier : CHILL) {
            int weight = Integer.parseInt(tier[0]);
            for (int i = 1; i < tier.length; i++) {
                if (l.contains(tier[i])) {
                    score += weight;
                    break;
                }
            }
        }
        return score;
    }

    /** Each tier counts once: its weight, then what it's listening for. */
    private static final String[][] CHILL = {
            {"4", "saw to that", "only wanted you to be frightened", "waiting at the other end", "so she came in"},
            {"4", "your bed", "your pillow", "while you slept", "your hair", "breathe", "your breaths", "in your room", "let herself in", "watched you, all night"},
            {"3", "took hold of you", "hand on your shoulder", "your wrist", "right behind you", "behind you until"},
            {"2", "your door", "your house", "your gate", "your street", "your road", "your footprints", "your name", "from the other side"},
            {"1", "watched you", "followed you", "the whole time", "until it got light", "in the dark", "after dark", "all night"},
    };
    private static final int MOMENTS = 5;

    /** masked: there are still friends out there, so you never learn her name. */
    static String reel(RunState s, boolean masked) {
        return reel(s, masked, -1);
    }

    /**
     * The reel: who it was, a handful of the worst of what she did, and what she was. The rest of it, day by day,
     * and the reckoning (what you heard, what you missed, what was true) is her month's to tell (Recap). Masked,
     * there's no month to follow, so the reel is the whole of it, through the month, with nothing that names her.
     * slot: whose board to look back over, for the month.
     */
    static String reel(RunState s, boolean masked, int slot) {
        Mystery m = s.mystery();
        List<String> lines = new ArrayList<>();
        lines.add(masked ? "You never saw her face." : "It was " + String.join(" and ", m.yanderes.stream().map(y -> Roster.get(y).name()).toList()) + ".");
        if (masked) {
            lines.addAll(chosen(s, true));
            return String.join("\n", lines);
        }
        lines.add(FIRST);
        lines.addAll(moments(s));
        lines.add("");
        lines.add(Habits.kind(s));
        if (!s.dead.isEmpty()) lines.add(s.dead.size() + (s.dead.size() == 1 ? " person" : " people") + " didn't see the end of it.");
        String helper = Accomplice.reveal();
        if (helper != null) lines.add(helper);
        lines.add(Story.lastLine());
        return String.join("\n", lines);
    }

    /**
     * For the end of her month: what was true that the days themselves don't say. What your board came to, what the
     * rumours were really about, whose the other things at your door were, and the secrets she wasn't keeping.
     */
    static List<String> truths(RunState s, int slot) {
        Mystery m = s.mystery();
        List<String> out = new ArrayList<>();
        if (slot >= 0 && (slot + 1) * Roster.GIRLS <= s.marks.length) out.addAll(board(s, m, slot));
        Clue herring = m.clues.stream().filter(c -> c.kind() == Mystery.Kind.HERRING && s.found.contains(c.id())
                && c.about() >= 0 && c.about() < Roster.GIRLS).findFirst().orElse(null);
        if (herring != null && !m.isYandere(herring.about())) {
            String first = Roster.get(herring.about()).firstName();
            int idx = Mystery.herringIndex(herring.text(), first);
            if (idx >= 0 && idx < Mystery.HERRING_TRUTH.length) out.add(String.format(Mystery.HERRING_TRUTH[idx], first));
        }
        String adm = Habits.reelLine(s);
        if (adm != null) out.add(adm);
        out.addAll(Secrets.reelLines(s));
        return out;
    }

    /** What your own board said about her, and how many others you had down for it. */
    private static List<String> board(RunState s, Mystery m, int slot) {
        List<String> out = new ArrayList<>();
        boolean several = m.yanderes.size() > 1;
        for (int y : m.yanderes) {
            int i = slot * Roster.GIRLS + y;
            String who = several ? Roster.get(y).firstName() : "her";
            // Marks from before the day was kept read 0: say nothing of when.
            String on = s.markedOn[i] > 0 ? " on day " + s.markedOn[i] : "";
            // A mark with its day is on the month already, on that day.
            if ((s.marks[i] == 1 || s.marks[i] == 3) && s.markedOn[i] > 0) continue;
            switch (s.marks[i]) {
                case 1 -> out.add("You'd marked " + who + on + ".");
                case 3 -> out.add("You'd ruled " + who + " out" + on + ".");
                default -> out.add("You never settled on " + who + ".");
            }
        }
        int n = 0;
        for (int g = 0; g < Roster.girlsFor(m.party); g++) {
            if (!m.isYandere(g) && s.marks[slot * Roster.GIRLS + g] == 1) n++;
        }
        if (n > 0) out.add("You suspected " + n + (n == 1 ? " other girl." : " other girls."));
        return out;
    }

    static void send(ServerPlayerEntity p, RunState s, boolean masked) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeString(reel(s, masked, s.party.indexOf(p.getUuid())));
        // With friends still out there, you don't get to see her month: it'd say who she is.
        if (!masked) Recap.send(p, s);
        ServerPlayNetworking.send(p, Net.REEL, buf);
    }
}
