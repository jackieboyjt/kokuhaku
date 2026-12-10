package com.kokuhaku.game;

import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Personality;
import com.kokuhaku.game.Roster.Student;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Everyone remembers you. Whether you've met, what you were asking about, how
 * long it's been, and whether you've been bothering them, and they've got lives
 * of their own: friends they've lost, and days they can't face coming in.
 */
final class People {
    private static final int PESTERING_WITHIN = 25, FORGOTTEN_AFTER = 6, GRIEF_DAYS = 3, AFRAID_FROM = 15, MANY_DEAD = 3;
    private static final int ABSENT_IN_100 = 3, MORE_FOR_EACH_DEATH = 2, MOST_ABSENT = 14;
    private static final float REMEMBERS = 0.55f;
    private static final Random RANDOM = new Random();

    private static final class Memory {
        int talks, lastDay, lastMinute, pestered;
        boolean askedAround;
    }

    /** What each of them remembers of each of you: in a party, meeting one of you isn't meeting the others. */
    private static final Map<java.util.UUID, Map<Integer, Memory>> memories = new HashMap<>();

    private static final Map<Personality, List<String>> FIRST_MEETING = Map.of(
            Personality.CHEERFUL, List.of("Oh! I don't think we've ever really talked! I'm %s!", "Finally! You're the one who never says hi. I'm %s.",
                    "Hi hi! I'm %s! Like the name? I picked it. Well, my mum did. But I'd have picked it."),
            Personality.SHY, List.of("Oh. Um. I'm %s. You probably didn't know that.", "...You know my name? No? It's %s. Sorry.",
                    "I-I'm %s. We've been in the same corridor all term. That's okay. Nobody notices."),
            Personality.COLD, List.of("We don't talk. Why are we talking? I'm %s, if you need that for something.", "%s. Now you know. What do you want?",
                    "%s. I sit by the window. Don't take it."),
            Personality.GOSSIP, List.of("Well, well. I know all about you. I'm %s, in case nobody's warned you.", "%s. Remember it. Everyone does.",
                    "Oh, you're finally talking to me. I'm %s. I already know your shoe size, so we're even."),
            Personality.POLITE, List.of("I don't believe we've been introduced. I'm %s. It's nice to meet you.", "Pleased to meet you. I'm %s.",
                    "Ah, forgive me, we've never spoken properly. %s. I hope you're settling in."),
            Personality.SPORTY, List.of("Hey, new face! Well, not new. I'm %s.", "I'm %s. You're the one who walks everywhere so slowly.",
                    "Yo! %s. You've seen me at the track. Everyone's seen me at the track."));

    private static final Map<Personality, List<String>> PESTERED = Map.of(
            Personality.CHEERFUL, List.of("You again! Twice! This is a record.", "Hi again! Did you forget something?", "Back so soon? You must really like me. Or you're lost."),
            Personality.SHY, List.of("...Did I do something wrong?", "S-sorry, was there something else?", "Oh. You're... still here. Um."),
            Personality.COLD, List.of("We just did this.", "Still here?", "You were here five minutes ago. I remember. Unfortunately."),
            Personality.GOSSIP, List.of("Back already? People will talk. I'll make sure of it.", "Twice in one hour. Should I be flattered?", "Again? Okay, now this is the gossip."),
            Personality.POLITE, List.of("Was there something else I could help with?", "Hello again. Did you need something more?", "Oh, hello again. Did I forget to answer something?"),
            Personality.SPORTY, List.of("Hey again. Didn't we just...?", "You're keeping me from practice, you know.", "Round two? Okay, but I'm stretching while we talk."));

    private static final Map<Personality, String> FED_UP = Map.of(
            Personality.CHEERFUL, "Okay, even I need a minute. Go on. Shoo.",
            Personality.SHY, "Please. People are looking.",
            Personality.COLD, "Go away.",
            Personality.GOSSIP, "You know what? I've run out of things to say. Mark the date.",
            Personality.POLITE, "I'm sorry, I really must get on.",
            Personality.SPORTY, "Dude. Space.");

    private static final List<String> ACCUSED = List.of("I know what you told them about me.", "You said it was me. In front of everyone.",
            "I don't know why you're talking to me. After what you said.", "My mum asked why nobody walks home with me any more. I told her to ask you.",
            "Don't. Whatever it is, don't.");
    private static final List<String> GRIEF = List.of("I keep saving %s a seat. I know. I know.", "%s was my friend. I don't really want to talk.",
            "I had a message from %s the night before. I still haven't read it.", "We were meant to go somewhere on Sunday. Me and %s.",
            "%s still owes me a juice. That's stupid. Why is that what I keep thinking about?");
    private static final List<String> ASKED_YESTERDAY = List.of("Did you ever find out what you were asking about?", "You were asking me things yesterday. It's been bothering me.",
            "I thought about what you said yesterday.", "About yesterday. Why did you want to know all that?");
    private static final Map<Personality, List<String>> TALKED_YESTERDAY = Map.of(
            Personality.CHEERFUL, List.of("You again! Good. Yesterday was nice.", "Oh, hi! Two days running! That's basically friends."),
            Personality.SHY, List.of("Oh, hi. I was hoping I'd see you.", "...Hi. Again. That's, um. Nice."),
            Personality.COLD, List.of("Two days in a row. Don't make it a habit.", "You. Again."),
            Personality.GOSSIP, List.of("Hey. Sleep any better?", "Back for more? I've got more."),
            Personality.POLITE, List.of("Good to see you again. Did you get home alright yesterday?", "Hello again. I hope yesterday wasn't a bother."),
            Personality.SPORTY, List.of("Hey! Same time tomorrow? We'll make it a routine.", "Yo. You look less tired than yesterday. Slightly."));
    private static final List<String> LONG_TIME = List.of("It's been ages. I thought you were avoiding me.", "Oh. I'd started to think you'd left.",
            "Where've you been? Nobody tells me anything.", "Oh! A ghost. No, wait, it's just you. Where've you been?");
    private static final List<String> IN_CLASS = List.of("Shh. Not now. After class.", "(whispering) They're looking right at us.",
            "(whispering) Can it wait? I'm trying to copy this down.", "(without looking up) What?", "(whispering) If I get detention, you're doing my cleaning duty.",
            "(writing on the corner of her notebook) LATER.");
    private static final List<String> AT_LUNCH = List.of("(through a mouthful) Hang on.", "Want some? No? More for me.", "This is the only ten minutes I get all day.",
            "(holding up a tamagoyaki) Trade you for a sausage. Final offer.", "Shh, I'm eating. Eating is sacred.");
    /** Someone you did a favour for, remembering it. */
    private static final Map<Personality, String> OWE_YOU = Map.of(
            Personality.CHEERFUL, "My hero! I still owe you a crepe, you know. A big one.",
            Personality.SHY, "...I never thanked you properly. For finding it. Thank you.",
            Personality.COLD, "I haven't forgotten you helped me. Don't make me say it twice.",
            Personality.GOSSIP, "I told everyone you found it for me. You're welcome.",
            Personality.POLITE, "I still owe you a kindness. Please do let me know when I can return it.",
            Personality.SPORTY, "My saviour! Seriously, I'd have been running laps for a week.");
    /** The one you're going out with. */
    private static final Map<Personality, List<String>> SWEETHEART = Map.of(
            Personality.CHEERFUL, List.of("There you are! I told everyone you were mine. Was that okay? Too late!", "Hi! I thought about you in maths. Instead of maths."),
            Personality.SHY, List.of("...Hi. People keep looking at us. I don't mind. I think.", "I-I saved you a seat. If you want it."),
            Personality.COLD, List.of("You're late. ...I wasn't waiting. I just happened to be here.", "Walk me to the gate. Don't hold my hand. ...Fine, hold it."),
            Personality.GOSSIP, List.of("Everyone's talking about us. Finally, news I actually like.", "Guess who's the talk of the whole year. Us. Obviously."),
            Personality.POLITE, List.of("Hello, you. My mother wants to meet you. Don't panic.", "I hope you're eating properly. I'll check."),
            Personality.SPORTY, List.of("There's my favourite slowcoach. Race you to the gate?", "Hey! Come watch practice. You can hold my water."));

    private People() {
    }

    static void reset() {
        memories.clear();
    }

    /** Who died, and the day they did: kept with the run, so a Continue doesn't forget them. */
    static void died(RunState s, int id) {
        if (id >= 0 && id < s.diedOn.length) s.diedOn[id] = s.day;
    }

    private static String pick(List<String> lines) {
        return lines.get(RANDOM.nextInt(lines.size()));
    }

    /** The friend they've just lost, if they have. */
    private static String lost(RunState s, Student who) {
        String name = null;
        int group = Routines.group(who);
        for (int id = 0; id < s.diedOn.length; id++) {
            if (s.diedOn[id] > 0 && s.diedOn[id] < s.day && id != who.id() && Routines.group(Roster.get(id)) == group && s.day - s.diedOn[id] <= GRIEF_DAYS) name = Roster.get(id).firstName();
        }
        return name;
    }

    static boolean grieving(RunState s, int id) {
        return id < Roster.TOTAL && lost(s, Roster.get(id)) != null;
    }

    /** How they're carrying themselves today. */
    static int mood(RunState s, int id) {
        if (grieving(s, id)) return StudentEntity.GRIEVING;
        return s.day >= AFRAID_FROM || s.dead.size() >= MANY_DEAD ? StudentEntity.AFRAID : StudentEntity.AT_EASE;
    }

    /** Off sick, or can't face it. Anyone can be, her included. Whoever you live with walks in beside you. */
    static boolean stayingHome(RunState s, int id) {
        if (id == s.livingWith) return false;
        // The girl you named, keeping out of everyone's way.
        if (Investigation.hiding(s, id)) return true;
        return rolledOff(s, id) && !late(s, id);
    }

    /** Off first thing, then in after all, around the first break. Anyone can be, her included. */
    static boolean late(RunState s, int id) {
        if (id == s.livingWith) return false;
        // The morning after one of her nights, she's rarely in on time.
        if (Tells.inLateAfter(s, id)) return true;
        return rolledOff(s, id) && new Random(s.seed ^ s.day * 15485863L ^ id * 32452843L ^ 0x4C415445L).nextFloat() < 0.3f;
    }

    /** Not there first thing: off for the day, or in late. */
    static boolean notInFirstThing(RunState s, int id) {
        return id != s.livingWith && rolledOff(s, id);
    }

    /** Whether today's roll keeps them home. Haruto always turns up on day 1: he walks you in. */
    private static boolean rolledOff(RunState s, int id) {
        if (id >= Roster.TOTAL || !Schedule.isSchoolDay(s.day) || Festival.on(s) || (s.day == 1 && id == Roster.GIRLS)) return false;
        if (Tells.inLateAfter(s, id)) return true;
        Random today = new Random(s.seed ^ s.day * 15485863L ^ id * 32452843L);
        int chance = Math.min(MOST_ABSENT, ABSENT_IN_100 + deadBy(s) * MORE_FOR_EACH_DEATH);
        return today.nextInt(100) < (grieving(s, id) ? chance * 8 : chance);
    }

    /** How many had died before this morning. Deaths come in the night, so a day only counts the nights before it,
     *  and the bag's counts for past days don't shift when someone dies later. */
    private static int deadBy(RunState s) {
        int before = 0, recorded = 0;
        for (int d : s.diedOn) {
            if (d > 0) recorded++;
            if (d > 0 && d < s.day) before++;
        }
        // A run saved before death days were kept: fall back to everyone dead so far.
        return recorded < s.dead.size() ? s.dead.size() : before;
    }

    /** School days they've missed so far. Anyone's can climb, hers included. */
    static int daysOff(RunState s, int id) {
        int off = 0, today = s.day;
        for (s.day = 1; s.day < today; s.day++) if (rolledOff(s, id) && !late(s, id)) off++;
        s.day = today;
        return off;
    }

    /** School days they've come in late so far. Anyone can, her included. */
    static int lateDays(RunState s, int id) {
        int late = 0, today = s.day;
        for (s.day = 1; s.day < today; s.day++) if (rolledOff(s, id) && late(s, id)) late++;
        s.day = today;
        return late;
    }

    /** What they say when you walk up to them: what they remember, or else whatever they'd have said anyway. */
    static String greet(RunState s, java.util.UUID you, Student who, boolean isHer, boolean sitting, String usual) {
        Memory m = memories.computeIfAbsent(you, k -> new HashMap<>()).computeIfAbsent(who.id(), k -> new Memory());
        boolean first = m.talks == 0, today = m.lastDay == s.day, recent = today && s.minute - m.lastMinute < PESTERING_WITHIN;
        int since = s.day - m.lastDay;
        m.pestered = recent ? m.pestered + 1 : 0;
        m.talks++;
        m.lastDay = s.day;
        m.lastMinute = s.minute;
        // Her own greeting is the tell on Easy. Any harder, she remembers you like anyone does,
        // and her odd line only slips out when nothing else comes to mind.
        if (isHer && s.difficulty == com.kokuhaku.Difficulty.EASY) return usual;
        if (m.pestered >= 3) return FED_UP.get(who.personality());
        if (m.pestered >= 1) return pick(PESTERED.get(who.personality()));
        if (s.accused.contains(who.id())) return pick(ACCUSED);
        String friend = lost(s, who);
        if (friend != null) return String.format(pick(GRIEF), friend);
        if (first) return String.format(pick(FIRST_MEETING.get(who.personality())), who.firstName());
        if (s.dating == who.id() && RANDOM.nextFloat() < REMEMBERS) return pick(SWEETHEART.get(who.personality()));
        if (s.favoured.contains(who.id()) && RANDOM.nextInt(4) == 0) return OWE_YOU.get(who.personality());
        if (sitting) return pick(IN_CLASS);
        if (s.minute >= Schedule.LUNCH && s.minute < Schedule.PERIOD_START[4] && RANDOM.nextFloat() < REMEMBERS) return pick(AT_LUNCH);
        if (since >= FORGOTTEN_AFTER && RANDOM.nextFloat() < REMEMBERS) return pick(LONG_TIME);
        if (since == 1 && RANDOM.nextFloat() < REMEMBERS) {
            boolean asked = m.askedAround;
            m.askedAround = false;
            return pick(asked ? ASKED_YESTERDAY : TALKED_YESTERDAY.get(who.personality()));
        }
        return usual;
    }

    /** You went fishing for what they know. They'll remember that tomorrow. */
    static void askedAround(java.util.UUID you, int id) {
        memories.computeIfAbsent(you, k -> new HashMap<>()).computeIfAbsent(id, k -> new Memory()).askedAround = true;
    }
}
