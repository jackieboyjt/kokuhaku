package com.kokuhaku.game;

import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Mystery.Clue;
import com.kokuhaku.game.Roster.Student;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * What people say about the girls when they think you aren't listening, and
 * what they say when you ask. All of it is true of someone, and any of it
 * could be about anyone: none of it ever asks which girl is her.
 */
final class Gossip {
    private static final Random RANDOM = new Random();
    private static final float OVERHEAR_CHANCE = 0.05f;
    private static final int PER_DAY = 2;

    /** For each player: {day, how many they've overheard that day}. */
    private static final Map<UUID, int[]> heard = new HashMap<>();
    /** "player:day:speaker:girl", once asked. */
    private static final Set<String> asked = new HashSet<>();
    /** The girl each player means to ask about next. */
    static final Map<UUID, Integer> askAbout = new HashMap<>();

    private Gossip() {
    }

    static void clear() {
        heard.clear();
        asked.clear();
        askAbout.clear();
    }

    /** Plain facts about a girl, the way people let them drop: her club, her street. Never written down for you. */
    private static final String[] CLUB_TALK = {
            "...%s'll be in the %s club room till six...",
            "...ask %s, she's %s club, they hear everything in there...",
            "...%s quit cram school for the %s club. Her mum was livid..."};
    private static final String[] HOME_TALK = {
            "...%s lives %s, doesn't she?...",
            "...I walked %s home once. She lives %s. Didn't ask me in...",
            "...%s gets home before any of us. She's only %s..."};
    private static final String[] LIKES_YOU = {
            "...%s? She only ever looks at one person. Guess who...",
            "...%s redid her fringe twice this week. For who, though?...",
            "...%s keeps asking what the new one's like. Like, a lot..."};
    private static final String[] DATING = {
            "...%s and the new one. Since when?...",
            "...%s's got someone to walk home with now. Lucky her..."};

    /** One thing true of her right now, the way people say it. Worked out the same way for every girl. */
    static String fragment(RunState s, int g, Random r) {
        Mystery m = s.mystery();
        String first = Roster.get(g).firstName();
        List<String> lines = new ArrayList<>();
        if (s.fondness[g] >= 3) lines.add(String.format(LIKES_YOU[r.nextInt(LIKES_YOU.length)], first));
        if (s.dating == g) lines.add(String.format(DATING[r.nextInt(DATING.length)], first));
        if (s.accused.contains(g) && !s.caught.contains(g)) lines.add(String.format(r.nextBoolean()
                ? "...%s hasn't sat with anyone since. Would you?..." : "...%s eats on the roof now. On her own. After what was said...", first));
        if (People.grieving(s, g)) lines.add(String.format(r.nextBoolean()
                ? "...%s still saves her friend a seat. Every day..." : "...%s still has her friend's charm on her bag. Hasn't taken it off...", first));
        // Older runs only ever pinned these on girls who weren't her, so they only come up in newer ones.
        if (m.version >= 1) {
            for (Clue c : m.clues) {
                if (c.kind() != Mystery.Kind.HERRING || c.about() != g || c.day() > s.day) continue;
                int i = Mystery.herringIndex(c.text(), first);
                if (i >= 0 && i < Mystery.HERRING_RUMOUR.length) lines.add(String.format(Mystery.HERRING_RUMOUR[i], first));
            }
        }
        lines.add(String.format(CLUB_TALK[r.nextInt(CLUB_TALK.length)], first, m.clubs[g].label().toLowerCase()));
        lines.add(String.format(HOME_TALK[r.nextInt(HOME_TALK.length)], first, m.districts[g].livesPhrase));
        String secret = Secrets.surface(s, g);
        if (secret != null) lines.add(secret);
        return lines.get(r.nextInt(lines.size()));
    }

    /**
     * Whether a line is only a fact about a classmate (her club, her street, who she likes)
     * rather than something odd worth keeping. The bag never keeps those for you.
     */
    static boolean isFact(RunState s, String line) {
        Mystery m = s.mystery();
        for (int g = 0; g < Roster.GIRLS; g++) {
            String first = Roster.get(g).firstName();
            if (!line.contains(first)) continue;
            for (String t : CLUB_TALK) if (line.contains(bare(String.format(t, first, m.clubs[g].label().toLowerCase())))) return true;
            for (String t : HOME_TALK) if (line.contains(bare(String.format(t, first, m.districts[g].livesPhrase)))) return true;
            for (String t : LIKES_YOU) if (line.contains(bare(String.format(t, first)))) return true;
            for (String t : DATING) if (line.contains(bare(String.format(t, first)))) return true;
        }
        return false;
    }

    private static String bare(String line) {
        return line.replace("...", "").trim();
    }

    /** Somebody with nothing to tell you, talking about somebody else. True if you heard it. */
    static boolean overheard(ServerPlayerEntity p, RunState s, StudentEntity e) {
        int speakerId = e.getSkin();
        if (speakerId < 0 || speakerId >= Roster.TOTAL || RANDOM.nextFloat() >= OVERHEAR_CHANCE) return false;
        if (!s.party.contains(p.getUuid()) || RunManager.isGhost(p) || RunManager.isOut(p)) return false;
        int[] today = heard.get(p.getUuid());
        if (today == null || today[0] != s.day) {
            today = new int[]{s.day, 0};
            heard.put(p.getUuid(), today);
        }
        if (today[1] >= PER_DAY) return false;
        List<Integer> girls = new ArrayList<>();
        for (int g = 0; g < Roster.girlsFor(Math.max(1, s.party.size())); g++) {
            if (g != speakerId && !s.dead.contains(g) && !s.caught.contains(g)) girls.add(g);
        }
        if (girls.isEmpty()) return false;
        String speaker = Roster.get(speakerId).firstName();
        // Sometimes it's not about anyone: it's about something lying where it shouldn't be.
        String lying = Clues.rumour(s, RANDOM);
        if (lying != null) {
            p.sendMessage(Text.literal("You overhear " + speaker + ": " + lying).formatted(Formatting.GRAY, Formatting.ITALIC), false);
            RunManager.tell(p, "", "You overhear " + speaker + ": " + lying);
            today[1]++;
            return true;
        }
        int subject = girls.get(RANDOM.nextInt(girls.size()));
        String line = fragment(s, subject, RANDOM);
        p.sendMessage(Text.literal("You overhear " + speaker + ": " + line).formatted(Formatting.GRAY, Formatting.ITALIC), false);
        // Something odd goes in the bag. Who's in which club, you'll have to remember.
        if (!isFact(s, line)) {
            s.notes.add("Overheard " + speaker + ", about " + Roster.get(subject).firstName() + ": \"" + line + "\"");
            s.markDirty();
            RunManager.tell(p, "", "You make a note of that.");
        }
        today[1]++;
        return true;
    }

    /** What someone makes of her, when you ask. Never anything they'd tell you as a clue. */
    static String about(RunState s, ServerPlayerEntity p, Student who, int g) {
        String key = p.getUuid() + ":" + s.day + ":" + who.id() + ":" + g;
        if (!asked.add(key)) return switch (who.personality()) {
            case COLD -> "I already said. I don't repeat myself.";
            case GOSSIP -> "Same as before. If I hear more, you'll be second to know.";
            case SHY -> "I... I don't think I know any more than I said. Sorry.";
            case POLITE -> "I'm afraid I've told you all I can.";
            case SPORTY -> "Already told you. Write it on your hand or something.";
            case CHEERFUL -> "You asked me that already, silly! Nothing's changed.";
        };
        Random r = new Random(s.seed ^ s.day * 0x6A09E667L ^ who.id() * 31L ^ g * 7L);
        Mystery m = s.mystery();
        Student her = Roster.get(g);
        String first = her.firstName();
        if (Routines.group(who) == Routines.group(her)) {
            RunManager.learned(p, her);
            String club = m.clubs[g].label().toLowerCase(), home = m.districts[g].livesPhrase;
            return switch (who.personality()) {
                case CHEERFUL -> first + "? She's one of us! " + cap(club) + " club, lives " + home + ". Why, do you like her?";
                case SHY -> "W-we eat lunch together. She's in the " + club + " club. She lives " + home + "... why?";
                case COLD -> first + ". " + cap(club) + " club. Lives " + home + ". Ask her yourself next time.";
                case GOSSIP -> "Same group, so I know everything. " + cap(club) + " club, lives " + home + ". The rest costs extra.";
                case POLITE -> "We're friends, yes. She's in the " + club + " club, and she lives " + home + ". Is something the matter?";
                case SPORTY -> "Yeah, she's with us. " + cap(club) + " club, lives " + home + ". Takes the stairs two at a time.";
            };
        }
        if (Secrets.kindOf(s, g) != null && r.nextBoolean()) {
            String secret = Secrets.surface(s, g);
            if (secret != null) return spoken(secret);
        }
        if (r.nextFloat() < 0.6f) return spoken(fragment(s, g, r));
        String[] shrug = switch (who.personality()) {
            case COLD -> new String[]{"Never noticed her.", "Why would I know anything about " + first + "?", "She's in the way on the stairs sometimes. That's all I've got."};
            case GOSSIP -> new String[]{"Her? Ask me again tomorrow. I'm still finding out.", first + "'s a closed book. I hate closed books.", "Nothing. Which, with " + first + ", is suspicious in itself."};
            case SHY -> new String[]{"She was nice to me once.", "She lent me an eraser in first year. I still have it. Is that weird?", "I don't... really talk to her. Sorry."};
            case POLITE -> new String[]{"I wouldn't like to say.", "She's always been perfectly pleasant to me.", "I'd rather not talk about someone who isn't here to answer."};
            case SPORTY -> new String[]{"Fast. Doesn't talk much.", "Never seen her at the track. Couldn't tell you.", "She's alright. Bit quiet in PE."};
            case CHEERFUL -> new String[]{first + "'s lovely! Is she? I think she is.", "Oh, " + first + "! She has the cutest pencil case. That's all I know, sorry!", first + "? We did a group project once. She did all of it."};
        };
        return shrug[r.nextInt(shrug.length)];
    }

    private static String cap(String w) {
        return w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1);
    }

    /** A rumour said to your face: without the trailing off. */
    private static String spoken(String line) {
        String out = line;
        if (out.startsWith("...")) out = out.substring(3);
        if (out.endsWith("...")) out = out.substring(0, out.length() - 3);
        out = out.trim();
        if (!out.isEmpty() && ".?!".indexOf(out.charAt(out.length() - 1)) < 0) out += ".";
        return out;
    }
}
