package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.game.Roster.Personality;
import com.kokuhaku.game.Roster.Student;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * What students say. Each sort of person has a voice of their own, and what
 * they say leans on the day: the weather, the hour, the week, how they feel
 * about you, and what's happened. The yandere answers about herself truthfully;
 * she just sounds wrong on easier modes.
 */
public final class Dialogue {
    public static final List<String> OPTIONS = List.of("Tell me about yourself.", "Noticed anything strange lately?", "How are you doing?", "Who do you trust around here?", "Goodbye.");
    public static final int ABOUT = 0, STRANGE = 1, CHAT = 2, TRUST = 3;

    // ------------------------------------------------------------ hellos

    private static final Map<Personality, List<String>> GREETINGS = Map.of(
            Personality.CHEERFUL, List.of("Hiii! What's up?", "Oh, it's you! Hey!", "You look like you need a snack. Hi.",
                    "Oh! I was just thinking about you! About the homework, I mean.", "There you are! I was so bored.",
                    "Hey hey! Sit with us at lunch sometime?", "Ooh, perfect, settle something. Strawberry or melon Pocky?",
                    "Hi! I got a new keyring from the gacha. It's a frog. His name's Kevin."),
            Personality.SHY, List.of("O-oh... hi.", "...Um. Hello.", "You're talking to me? ...Hi.", "S-sorry, I didn't see you there.",
                    "...Did I do something wrong?", "You were at the gate this morning. ...I just noticed, that's all.",
                    "Oh! I was, um, just reading. It's fine. Hi.", "...Hello. You've got chalk on your sleeve. Sorry. Just... there."),
            Personality.COLD, List.of("What.", "Make it quick.", "...Yes?", "I'm busy.", "You again.",
                    "Did you need something, or are you just standing there?", "If this is about the class fund, I've paid.",
                    "You've got thirty seconds. I'm counting."),
            Personality.GOSSIP, List.of("Oh, perfect timing. I've got news.", "Hey! Did you hear? No? Come here.",
                    "You look like someone who needs to hear something.", "Finally, someone interesting.",
                    "I was just talking about you. Kidding. Mostly.", "Shh, shh. Lean in. No, closer. Okay, not that close.",
                    "Oh, it's you. Tell me something I don't know. Go on, I dare you."),
            Personality.POLITE, List.of("Hello. Is everything alright?", "Good afternoon. Can I help with something?",
                    "Oh, hello. Do you need something?", "Pardon me, were you looking for me?", "It's nice to see you.",
                    "Good to see you. Have you eaten?", "Ah, hello. Your collar's turned up at the back. ...There."),
            Personality.SPORTY, List.of("Yo! Wanna race later?", "Hey! Just got back from practice.", "Sup. You look like you need some exercise.",
                    "Can't stop long, coach'll kill me.", "Hey! You run? You should run.", "Yo. Bit out of breath. One sec.",
                    "Hey! Catch. ...Okay, you didn't catch. Never mind.")
    );

    private static final Map<Personality, List<String>> RAIN_HELLO = Map.of(
            Personality.CHEERFUL, List.of("Rain, rain, rain! I'm going to make a teru teru bozu so big.", "Do you have an umbrella? I've got two. One's got cats on."),
            Personality.SHY, List.of("I like the rain. Everyone's quieter.", "...My socks are wet. Sorry. That's not your problem."),
            Personality.COLD, List.of("Someone took my umbrella from the stand. Again.", "Great weather for standing about chatting. Said nobody."),
            Personality.GOSSIP, List.of("Rain means everyone's stuck inside, and everyone stuck inside talks. I love rain.", "Guess who came in soaked and wouldn't say where from?"),
            Personality.POLITE, List.of("Do be careful on the steps. They're terribly slippery when it's like this.", "I have a spare umbrella in my locker, if you need it."),
            Personality.SPORTY, List.of("Track's flooded. Coach has us doing stairs instead. I hate stairs.", "Rain's nothing. You just run between the drops.")
    );

    private static final Map<Personality, List<String>> SNOW_HELLO = Map.of(
            Personality.CHEERFUL, List.of("SNOW! No school! Snowball fight? Snowball fight!", "I made a snowman by the konbini. He's got a carrot nose and a bad attitude."),
            Personality.SHY, List.of("It's so quiet when it snows. You can hear your own feet.", "...I can't feel my fingers. Hi."),
            Personality.COLD, List.of("Snow. Wonderful. Now nobody can get anywhere.", "If you throw that, I'll bury you in it."),
            Personality.GOSSIP, List.of("Footprints everywhere. You can see exactly where everyone's been, you know.", "No school and everyone's out. Best day of the year for news."),
            Personality.POLITE, List.of("Please wrap up warmly. You'll catch your death.", "My grandmother's sure it means a hard winter. She's usually right."),
            Personality.SPORTY, List.of("Snow training! It's good for your thighs. Allegedly.", "I ran here. Fell over twice. Still counts.")
    );

    private static final Map<Personality, List<String>> MONDAY_HELLO = Map.of(
            Personality.CHEERFUL, List.of("New week! Fresh start! ...Is it Friday yet?"),
            Personality.SHY, List.of("...Mondays are long. Sorry. Hello."),
            Personality.COLD, List.of("It's Monday. Don't."),
            Personality.GOSSIP, List.of("So. The weekend. Who was where? Start talking."),
            Personality.POLITE, List.of("Did you have a restful weekend?"),
            Personality.SPORTY, List.of("Monday! Fitness test's Thursday. Start stretching.")
    );

    private static final Map<Personality, List<String>> FRIDAY_HELLO = Map.of(
            Personality.CHEERFUL, List.of("It's Friday! Karaoke? Crepes? Both? Both."),
            Personality.SHY, List.of("Friday... I'm going to sleep all weekend. Um. If that's allowed."),
            Personality.COLD, List.of("Friday. Two days without any of you."),
            Personality.GOSSIP, List.of("Friday. Weekend plans are where the good stuff happens. What are yours?"),
            Personality.POLITE, List.of("Nearly the weekend. Do you have plans?"),
            Personality.SPORTY, List.of("Friday! Match on Sunday. Come and shout for us.")
    );

    private static final Map<Personality, List<String>> AFRAID_HELLO = Map.of(
            Personality.CHEERFUL, List.of("Hi! I'm fine. Everything's fine. Why are you looking at me like that?", "I've started singing on the way home. Loudly. So nobody can sneak up."),
            Personality.SHY, List.of("...Is it just you? Okay. Okay. Hello.", "Sorry. I jump at everything lately."),
            Personality.COLD, List.of("Stop walking up behind people. It's not a good time for that.", "...Oh. It's only you."),
            Personality.GOSSIP, List.of("Nobody's telling me anything any more. That's how I know it's bad.", "I've stopped saying names out loud. Just in case. Hi."),
            Personality.POLITE, List.of("My father's driving me to school now. I'm sure it's only a precaution.", "Please, do take care. I mean it."),
            Personality.SPORTY, List.of("Coach says nobody runs the river path alone now. Not even me.", "I keep looking over my shoulder. Bad for your form.")
    );

    private static final Map<Personality, List<String>> FOND_HELLO = Map.of(
            Personality.CHEERFUL, List.of("You! My favourite! Don't tell the others.", "I saved you the last Tirol choco. Don't say I never do anything for you."),
            Personality.SHY, List.of("...I was hoping it'd be you.", "H-hi. I, um. I was going to say hi first. You beat me."),
            Personality.COLD, List.of("...Oh. It's you. That's fine, then.", "You can stay. For a bit."),
            Personality.GOSSIP, List.of("There you are. Everyone else is so boring, honestly.", "I've been saving the best bit for you. Don't make me regret it."),
            Personality.POLITE, List.of("I'm glad you came over. Really.", "Oh, it's you. I'd hoped I'd see you today."),
            Personality.SPORTY, List.of("Hey, partner! Took you long enough.", "There's my training buddy. You're still slow, but you're my slow.")
    );

    private static final Map<Personality, List<String>> COOL_HELLO = Map.of(
            Personality.CHEERFUL, List.of("Oh. Hi. ...I'm a bit busy, actually.", "Hey. Um. I said I'd meet someone. Sorry."),
            Personality.SHY, List.of("...", "...I have to go. Sorry. I don't, but I have to."),
            Personality.COLD, List.of("No.", "Not you. Not today."),
            Personality.GOSSIP, List.of("Oh, it's you. I've heard about you, you know.", "Funny. People were just saying things about you."),
            Personality.POLITE, List.of("Was there something you needed? Only I'm expected elsewhere.", "Hello. ...Yes?"),
            Personality.SPORTY, List.of("What do you want?", "Can't talk. Laps.")
    );

    /** Someone who isn't who you're going out with, and knows it. */
    private static final List<String> TAKEN = List.of("Shouldn't you be with %s?", "Does %s know you're talking to me?", "Oh, hi. Where's %s?");

    private static final List<String> MORNING = List.of("Did you do the homework? ...Me neither.", "Too early for this.", "I nearly missed the train.",
            "Is it just me or is the gate teacher angrier than usual?", "Mm. Morning. I'm not awake yet. Talk to me after first period.");
    private static final List<String> LUNCH = List.of("Is the bread queue still out the door?", "They had the curry bun today. I nearly cried.",
            "Lunch is too short. They should petition. Someone should.");
    private static final List<String> EVENING = List.of("Shouldn't you be heading home?", "It gets quiet around here after dark.", "Don't stay out too late, okay?",
            "My mum says nobody should walk alone lately.", "The streetlights on the hill road keep going out. Just so you know.");
    private static final List<String> AFTER_DEATH = List.of("Did you hear about %s? I can't stop thinking about it.", "Nobody's saying anything about %s. It's like the teachers want us to forget.",
            "%s sat right there. Right there. And now...", "They said it was an accident. %s. Do you believe that?",
            "There are flowers on %s's desk. Somebody keeps changing the water.", "I've still got %s's number in my phone. I can't delete it.");
    private static final List<String> FESTIVAL = List.of("The festival's tonight! Are you going to the fireworks?", "I'm on the takoyaki stall. Come and buy some. Please. I have a quota.",
            "I can't decide between the yukata with the goldfish or the plain one.");

    private static final List<String> WAIT_UP = List.of("Wait up!", "Hey! Hold on, I'll walk with you!", "Wait, wait! You're fast this morning!", "Oi! Don't pretend you didn't see me!",
            "Hey, wait for me!", "Hold on! My shoelace! ...Okay, go.");
    private static final List<String> WALKING = List.of("Thanks. I hate walking this bit alone.", "Did you sleep at all? You look terrible.", "If we're late again we're dead.",
            "Did you finish the maths? Please say yes.", "I swear this road gets longer every day.", "Have you noticed how quiet everyone's been?",
            "That cat's always on that wall. Every morning. I've named him Sensei.", "If the crossing's red again I'm just going to lie down in the road. Kidding.",
            "Smell that? The bakery's doing melon bread. We could be five minutes late.");

    // ------------------------------------------------------------ "anything strange?"

    private static final Map<Personality, List<String>> SMALL_TALK = Map.of(
            Personality.CHEERFUL, List.of("Strange? Nope! Everything's great!", "The canteen ran out of melon bread. That's strange AND tragic.",
                    "Only that it's somehow already this late in the term.", "Someone keeps leaving flowers by the gate. Cute, right?",
                    "The vending machine gave me two cans! Is that strange? I think that's luck."),
            Personality.SHY, List.of("N-no... I don't really notice things. Sorry.", "I... try not to look at people too much.",
                    "Sometimes it feels like someone's behind me. It's probably nothing.", "I stayed in the library. It's quiet there.",
                    "The library book I wanted has been out for weeks. Same name on the card every time. ...That's not strange. Sorry."),
            Personality.COLD, List.of("No.", "Nothing I'd tell you.", "People asking questions. That's strange.", "Mind your own business. It's safer.",
                    "You're the strangest thing that's happened today. Congratulations."),
            Personality.GOSSIP, List.of("Not about that. But did you know the art teacher's getting married?", "Nothing yet. But I'm listening. I'm always listening.",
                    "Everyone's being weird lately. Nobody's saying why.", "Somebody cried in the second floor toilets. I'll find out who.",
                    "Define strange. Because I've got a list."),
            Personality.POLITE, List.of("I'm afraid not. I'll tell you if I see anything.", "Nothing comes to mind, sorry.",
                    "Only that the corridor lights flicker in the evenings.", "I'd rather not spread rumours, if that's alright.",
                    "No. Everything's exactly as it should be, I think."),
            Personality.SPORTY, List.of("Only that I keep beating everyone at practice!", "Nah. I'm too busy running to notice stuff.",
                    "Saw someone at the track at night once. Weird time to train.", "Someone's been taking the bats out of the equipment shed.",
                    "Strange? The pool's been cold all week. That's strange. Also rubbish.")
    );

    // ------------------------------------------------------------ "how are you?"

    private static final Map<Personality, List<String>> CHAT_LINES = Map.of(
            Personality.CHEERFUL, List.of("Great! I got a new charm for my bag!", "So good! Exams can't hurt me if I don't look at them.",
                    "I'm thinking about ramen. Always.", "Today's a good day. I've decided.", "I tried to make my own bento. It's mostly rice. Rice is food!"),
            Personality.SHY, List.of("I'm okay. Thank you for asking. Nobody really asks.", "A bit tired. I read all night.", "F-fine. Um. How are you?",
                    "I had a nice lunch. By myself. It was nice.", "I'm... I finished a whole sketchbook. Nobody's seen it. That's fine."),
            Personality.COLD, List.of("Fine.", "Why do you care?", "Tired of being asked.", "Better when people leave me alone.", "Alive. Next question."),
            Personality.GOSSIP, List.of("Exhausted. Knowing everything is hard work.", "Fine, but ask me who isn't.", "I'd be better if people told me more.",
                    "Terrible. Nobody's done anything interesting all day.", "Honestly? Bored. Do something scandalous. For me."),
            Personality.POLITE, List.of("Very well, thank you. And you?", "I can't complain. How are your studies?", "A little busy with club duties, but well.",
                    "Well, thanks. Do take care walking home.", "Mother has me at calligraphy three evenings a week. It's... character-building."),
            Personality.SPORTY, List.of("Pumped! Regional qualifiers soon.", "My legs are dead. It's great.", "Starving. Training does that.",
                    "Good! Pulled a muscle, but good.", "I ate three onigiri and I'm still hungry. Is that a medical thing?")
    );

    private static final Map<Personality, List<String>> MORE_CHAT = Map.of(
            Personality.CHEERFUL, List.of("Honestly? I laugh so nobody asks.", "I'm fine! Everyone keeps asking if I'm fine. I'm fine!",
                    "I made a list of nice things today. It's a short list, but it's a list."),
            Personality.SHY, List.of("I keep a list of who says hello to me. You're on it.", "I dream about the school a lot. There's always one more floor.",
                    "S-sorry. I forgot what you asked. I was listening to something."),
            Personality.COLD, List.of("I sleep with the light on. Tell anyone and I'll end you.", "Nobody's fine. That's the whole trick.",
                    "Ask me again when there are more of us left."),
            Personality.GOSSIP, List.of("I've stopped writing things down. People kept asking to see it.", "There's a rumour about me, and I didn't start it. That's new.",
                    "Three people have asked me about you this week. Guess who."),
            Personality.POLITE, List.of("I'm keeping up appearances, thank you for asking.", "My mother says we should move away. My father won't discuss it.",
                    "I've been told it's best not to ask questions. I do hope you aren't."),
            Personality.SPORTY, List.of("Coach cancelled night practice. Wouldn't say why.", "I run faster when I think someone's behind me. Lately I've been really fast.",
                    "Good, good. Shin splints. Terror. The usual.")
    );

    /** How they are, when they like you: a little more honest. */
    private static final Map<Personality, List<String>> FOND_CHAT = Map.of(
            Personality.CHEERFUL, List.of("Better now! That's not a line. Okay, it's a bit of a line.", "Can I tell you something? I don't actually like karaoke. Don't tell anyone."),
            Personality.SHY, List.of("Better than usual. ...Because of you. S-sorry, that came out wrong. Or right.", "I drew you. Badly. I won't show you."),
            Personality.COLD, List.of("...Fine. Actually fine. Don't make it a thing.", "Tired. Don't tell anyone I said that. Especially not to you."),
            Personality.GOSSIP, List.of("Honestly? Lonely. Everybody talks to me. Nobody talks with me. ...Forget that.", "I've stopped telling people about you. I like having something that's mine."),
            Personality.POLITE, List.of("To be honest, it's been a difficult week. Thank you for asking properly.", "I'm well. I'd be better if this term were over."),
            Personality.SPORTY, List.of("Honestly? Scared I'll mess up regionals. You're the only one I've said that to.", "Good! Better when you come and watch.")
    );

    /** How they are in the rain. */
    private static final Map<Personality, String> RAIN_CHAT = Map.of(
            Personality.CHEERFUL, "Soggy! But in a fun way. Mostly.",
            Personality.SHY, "Okay. I like listening to it on the roof of the bike shed.",
            Personality.COLD, "Wet. Obviously.",
            Personality.GOSSIP, "Damp, and nobody's doing anything outdoors to talk about. Tragic.",
            Personality.POLITE, "A little chilly, but well. Did you bring an umbrella?",
            Personality.SPORTY, "Climbing the walls. Can't run in this. Well, can. Shouldn't.");

    // ------------------------------------------------------------ "who do you trust?"

    private static final Map<Personality, List<String>> TRUST_LINES = Map.of(
            Personality.CHEERFUL, List.of("Everybody! Hm. Well. %s, I suppose. She's never once asked me for anything.", "I'd have said everyone, last month. Now? %s, maybe?",
                    "%s! She gave me half her umbrella once and got soaked. Who does that?"),
            Personality.SHY, List.of("...%s was kind to me once. I think about it a lot.", "I don't, really. But %s doesn't scare me.",
                    "%s never laughs at me. That's... a lot, actually."),
            Personality.COLD, List.of("No one. If you made me pick, %s, because she's too lazy to lie.", "Trust is for people who haven't been paying attention.",
                    "%s. She's never once pretended to like me. I respect that."),
            Personality.GOSSIP, List.of("Not %s, I can tell you that. She's got a whole other face. But then, who hasn't?", "Trust? Oh, you're adorable. Ask %s what she does on Thursdays.",
                    "%s, because she's never told me a single secret. Infuriating. Trustworthy, though."),
            Personality.POLITE, List.of("I wouldn't like to say. %s has always been very correct with me.", "%s is from a good family, for whatever that's worth nowadays.",
                    "%s returned a book of mine with a pressed flower in it. That sort of person, I trust."),
            Personality.SPORTY, List.of("%s. You can tell a lot from how someone loses.", "My team. And %s, I guess, she doesn't flinch.",
                    "%s. She spotted me on the bars once. Never let go.")
    );

    private static final List<String> CLUE_LEADS = List.of("Actually... yeah. There's something.", "I wasn't going to say anything, but...", "Okay, don't freak out, but...",
            "Since you asked...", "You didn't hear this from me.", "Keep your voice down. Okay.", "I've been sitting on this for days...");
    private static final List<String> HERRING_LEADS = List.of("I don't know if it means anything, but...", "This is probably nothing, but...", "Promise you won't repeat this...",
            "Everyone's saying it, so...");

    private static final List<String> HER_GREETING_EASY = List.of("You came to see me! I knew you would. I always know.", "There you are. I was watching the door for you.",
            "You took a different way to school today. Is something wrong?", "You've had your hair cut. A little at the back. I noticed.");
    private static final List<String> HER_GREETING_MEDIUM = List.of("Oh! Hi! I was just thinking about you. Haha. Kidding.", "You look tired. Are you sleeping okay?",
            "You were talking to someone at lunch. Who was that?", "You were late out of the gate yesterday. Fourteen minutes. ...I mean, I think.");
    private static final List<String> HER_STRANGE_EASY = List.of("Strange? ...Who have you been talking to? You don't need to talk to them.",
            "Why are you asking everyone questions? You can just ask me. Only me.");
    private static final List<String> HER_STRANGE_MEDIUM = List.of("No. Everything's perfect now that you're here.", "Strange? No. Everything's going exactly how it should.");

    private static final Random RANDOM = new Random();

    private Dialogue() {
    }

    // ------------------------------------------------------------ hellos

    public static String greeting(Student s, boolean isHer, Difficulty d, int minute, String lastDead) {
        if (isHer && d == Difficulty.EASY) return pick(HER_GREETING_EASY);
        // On Medium it only slips out now and then, so one odd line is a hint, not proof.
        if (isHer && d == Difficulty.MEDIUM && RANDOM.nextFloat() < 0.3f) return pick(HER_GREETING_MEDIUM);
        if (lastDead != null && RANDOM.nextInt(3) == 0) return String.format(pick(AFTER_DEATH), lastDead);
        List<String> pool = new ArrayList<>(GREETINGS.get(s.personality()));
        if (minute < Schedule.HOMEROOM) pool.addAll(MORNING);
        if (minute >= Schedule.EVENING) pool.addAll(EVENING);
        return pick(pool);
    }

    /**
     * A hello that knows what sort of day it is: snow, rain, Monday or Friday, the festival,
     * the fear setting in as the weeks go, how she feels about you, and who you're seeing.
     */
    static String greeting(RunState st, Student s, boolean isHer, String lastDead) {
        Difficulty d = st.difficulty;
        if (isHer && d == Difficulty.EASY) return pick(HER_GREETING_EASY);
        if (isHer && d == Difficulty.MEDIUM && RANDOM.nextFloat() < 0.3f) return pick(HER_GREETING_MEDIUM);
        if (lastDead != null && RANDOM.nextInt(3) == 0) return String.format(pick(AFTER_DEATH), lastDead);
        Personality p = s.personality();
        int fond = s.id() < st.fondness.length ? st.fondness[s.id()] : 0;
        // Seeing someone else: girls who like you notice, now and then.
        if (s.female() && st.dating >= 0 && st.dating != s.id() && fond >= 1 && RANDOM.nextInt(4) == 0) {
            return String.format(pick(TAKEN), Roster.get(st.dating).firstName());
        }
        // The day itself comes first, when it's a day worth remarking on.
        if (Schedule.isSnowDay(st.day) && RANDOM.nextInt(2) == 0) return pick(SNOW_HELLO.get(p));
        if (Festival.on(st) && RANDOM.nextInt(2) == 0) return pick(FESTIVAL);
        if (Rain.now(st) && RANDOM.nextInt(3) == 0) return pick(RAIN_HELLO.get(p));
        List<String> pool = new ArrayList<>(GREETINGS.get(p));
        if (s.female() && fond >= 3) {
            pool.addAll(FOND_HELLO.get(p));
            pool.addAll(FOND_HELLO.get(p));
        } else if (s.female() && fond <= -2) {
            // They don't hide it: you get the short end, mostly.
            pool = new ArrayList<>(COOL_HELLO.get(p));
            pool.add(pick(GREETINGS.get(p)));
        }
        if (st.day >= 14 || st.dead.size() >= 2) pool.addAll(AFRAID_HELLO.get(p));
        int weekday = Schedule.weekday(st.day);
        if (weekday == 0 && st.minute < Schedule.LUNCH) pool.addAll(MONDAY_HELLO.get(p));
        if (weekday == 4) pool.addAll(FRIDAY_HELLO.get(p));
        if (st.minute < Schedule.HOMEROOM) pool.addAll(MORNING);
        if (st.minute >= Schedule.LUNCH && st.minute < Schedule.LUNCH + 50) pool.addAll(LUNCH);
        if (st.minute >= Schedule.EVENING) pool.addAll(EVENING);
        return pick(pool);
    }

    // ------------------------------------------------------------ about themselves

    /** Who they are, said once, in their own way. Nothing writes it down for you. */
    public static String about(Student s, Mystery m) {
        return about(s, m, null, false);
    }

    /** As above; asked again, they notice you've forgotten. */
    static String about(Student s, Mystery m, RunState st, boolean again) {
        String room = s.homeroom().label(), club = m.clubs[s.id()].label().toLowerCase(), home = m.districts[s.id()].livesPhrase;
        if (again && RANDOM.nextInt(3) != 0) {
            String sigh = switch (s.personality()) {
                case CHEERFUL -> "You forgot already? Rude! Okay, again:";
                case SHY -> "Oh... you forgot. That's okay. People do. Um:";
                case COLD -> "I told you this. Listen this time.";
                case GOSSIP -> "Didn't stick, did it? Fine. Short version:";
                case POLITE -> "Of course, it's easy to mix us all up.";
                case SPORTY -> "Again? Do you need it on a sweatband? Okay:";
            };
            return sigh + " " + room + ", " + club + " club, I live " + home + ".";
        }
        String[] lines = switch (s.personality()) {
            case CHEERFUL -> new String[]{
                    "Me? Okay! Class " + room + ", " + club + " club, and I live " + home + ". Oh, and I can whistle through my teeth!",
                    "Yay, someone asked! I'm in " + room + ", I do the " + club + " club, and home's " + home + ". Come and visit! Bring snacks!"};
            case SHY -> new String[]{
                    "M-me? Um... I'm in " + room + ". The " + club + " club. I live " + home + ". ...That's all. Sorry, I'm not very interesting.",
                    "...Nobody asks that. Um. Class " + room + ". I'm in the " + club + " club. I live " + home + ". Please don't laugh."};
            case COLD -> new String[]{
                    room + ". " + capital(club) + " club. I live " + home + ". Satisfied?",
                    "Fine. Class " + room + ", " + club + " club, " + home + ". Don't come round."};
            case GOSSIP -> new String[]{
                    "Finally, someone asks about ME. Class " + room + ", " + club + " club, and I live " + home + ". Everything else, you'll have to earn.",
                    "Oh, a dossier. I love it. " + room + ", " + club + " club, home's " + home + ". Write that down. Actually, don't."};
            case POLITE -> new String[]{
                    "Of course. I'm in class " + room + ", I belong to the " + club + " club, and my family lives " + home + ".",
                    "How kind of you to ask. Class " + room + ". The " + club + " club, after school. We live " + home + "."};
            case SPORTY -> new String[]{
                    "Quick version: " + room + ", " + club + " club, I live " + home + ". Long version's the same but sweatier.",
                    "Class " + room + ". " + capital(club) + " club. Live " + home + ", and I jog it both ways. Next question!"};
        };
        return lines[RANDOM.nextInt(lines.length)];
    }

    /** Someone else's class, club and street, as you'd hear it said: "She's in 2-B, art club, lives up on North Hill." */
    static String facts(Student s, Mystery m) {
        return s.firstName() + "'s in " + s.homeroom().label() + ", the " + m.clubs[s.id()].label().toLowerCase() + " club, and she lives " + m.districts[s.id()].livesPhrase + ".";
    }

    /** The same, from her own mouth. */
    static String aboutMe(Student s, Mystery m) {
        return "I'm in " + s.homeroom().label() + ", the " + m.clubs[s.id()].label().toLowerCase() + " club, and I live " + m.districts[s.id()].livesPhrase + ".";
    }

    // ------------------------------------------------------------ the rest

    public static String smallTalk(Student s, boolean isHer, Difficulty d) {
        if (isHer && d == Difficulty.EASY) return pick(HER_STRANGE_EASY);
        if (isHer && d == Difficulty.MEDIUM && RANDOM.nextFloat() < 0.3f) return pick(HER_STRANGE_MEDIUM);
        return pick(SMALL_TALK.get(s.personality()));
    }

    public static String chat(Student s) {
        List<String> pool = new ArrayList<>(CHAT_LINES.get(s.personality()));
        pool.addAll(MORE_CHAT.get(s.personality()));
        return pick(pool);
    }

    /** How they are, with the day in it: lighter early on, worse as it goes, softer if they like you. */
    static String chat(Student s, RunState st) {
        Personality p = s.personality();
        int fond = s.id() < st.fondness.length ? st.fondness[s.id()] : 0;
        if (Rain.now(st) && RANDOM.nextInt(4) == 0) return RAIN_CHAT.get(p);
        if (s.female() && fond >= 3 && RANDOM.nextInt(3) == 0) return pick(FOND_CHAT.get(p));
        List<String> pool = new ArrayList<>(CHAT_LINES.get(p));
        // The darker answers only once there's something to be dark about.
        if (st.day >= 6 || !st.dead.isEmpty()) pool.addAll(MORE_CHAT.get(p));
        if (st.day >= 15) pool.addAll(MORE_CHAT.get(p));
        return pick(pool);
    }

    /** Who they'd vouch for, which says as much about them as about her. */
    public static String trust(Student s, String someone) {
        return String.format(pick(TRUST_LINES.get(s.personality())), someone);
    }

    /** What fondness adds to a greeting: not a number, just how she holds herself. */
    public static String mood(Student s, int fondness) {
        if (!s.female() || Math.abs(fondness) < 2) return "";
        if (fondness > 0) return pick(switch (s.personality()) {
            case CHEERFUL -> List.of(" She bounces a little on her toes.", " She's already smiling before you get there.");
            case SHY -> List.of(" She tucks her hair behind her ear and doesn't look away this time.", " She goes a bit pink.");
            case COLD -> List.of(" Her mouth does something that's nearly a smile.", " She doesn't tell you to go away. That's new.");
            case GOSSIP -> List.of(" She pulls you in by the sleeve.", " She lowers her voice, just for you.");
            case POLITE -> List.of(" She looks pleased to see you.", " Her bow's a little deeper than it needs to be.");
            case SPORTY -> List.of(" She punches your arm. Gently, for her.", " She grins, out of breath.");
        });
        return pick(switch (s.personality()) {
            case CHEERFUL -> List.of(" The smile doesn't reach her eyes.", " She's looking past you, for someone else.");
            case SHY -> List.of(" She takes half a step back.", " She doesn't look up.");
            case COLD -> List.of(" She doesn't really look at you.", " She keeps her eyes on her phone.");
            case GOSSIP -> List.of(" She glances round to see who's watching.", " She's already half turned away.");
            case POLITE -> List.of(" She's perfectly correct, and perfectly cool.", " She holds her bag in front of her.");
            case SPORTY -> List.of(" She folds her arms.", " She bounces the ball and doesn't pass it.");
        });
    }

    /** What strangers say, which gets worse as the month goes on. */
    public static String passerBy(int day) {
        List<String> lines = new ArrayList<>(List.of("\"Not now, I'm late.\"", "\"Sorry, I don't know anything about that.\"", "\"You should get home before dark.\"", "\"Do I know you?\"", "\"Mind yourself.\"", "They walk past without looking at you.",
                "\"Use the crossing, love. They don't stop.\"", "\"You're from the school? Hm.\" They hurry on.", "\"Hospital's over the main road, if you're looking for it. You look like you might be.\"",
                "\"If you're after the bus, it's late. It's always late.\"", "An old man sweeping his step nods at you, and keeps sweeping.", "\"Kids these days. Always on those phones.\" You aren't."));
        if (day > 10) lines.addAll(List.of("\"Another one, was it? Terrible. Terrible.\"", "\"My daughter went to that school. Went.\"", "\"Don't tell me anything. I don't want to know.\"",
                "\"They've put the price of locks up at the hardware shop. Funny, that.\""));
        if (day > 19) lines.addAll(List.of("They cross the road when they see your uniform.", "\"You still here? I'd have thought you'd be gone by now.\"",
                "A woman pulls her little boy closer as you pass."));
        return pick(lines);
    }

    public static String waitUp() {
        return pick(WAIT_UP);
    }

    public static String walking() {
        return pick(WALKING);
    }

    public static String reveal(Mystery.Clue clue) {
        List<String> leads = clue.kind() == Mystery.Kind.HERRING ? HERRING_LEADS : CLUE_LEADS;
        return pick(leads) + "\n\n\"" + clue.text() + "\"";
    }

    public static String notYet() {
        return pick(List.of("Hmm... no. Not yet, anyway.", "Nothing I can put my finger on.", "Ask me another time. I'm not sure yet.",
                "There's something. I just can't think what. Ask me again in a day or two?", "...No. Maybe. No."));
    }

    public static String alreadyTold() {
        return pick(List.of("I already told you everything I know.", "That's all I've got. I promise.", "I've said it. I'm not saying it twice.",
                "You've got everything I know. Don't make me say it again."));
    }

    private static String capital(String w) {
        return w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1);
    }

    private static String pick(List<String> lines) {
        return lines.get(RANDOM.nextInt(lines.size()));
    }
}
