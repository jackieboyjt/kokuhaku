package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Personality;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.world.town.Town;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Looking into her yourself, rather than waiting to be told. You can ask a girl's
 * neighbours and friends where she was last night, follow her home after school,
 * or ask a teacher who signed out late. Everything you learn is true. But she
 * hears about it: every question about her gets back to her, and she lets you know
 * it, a little more each time, until it's somebody else who pays for what they told you.
 *
 * And naming the wrong girl isn't just a guess gone: the girl you named won't come
 * to school, nobody will hear another name from you for days, and the one who did
 * it heard you get it wrong.
 */
final class Investigation {
    static final String WHERE = "Where was %s last night?", LATE = "Who stayed late this week?";
    /** How many people you can ask about last night in a day before it's all round the school. */
    private static final int ASKS_A_DAY = 3;
    /** How much she has to have noticed for each of her answers: a note, your gate, a message, a name. */
    private static final int[] NOTICE_AT = {4, 9, 14, 20};
    /** Past the last of those, each this much more and she's bolder again. */
    private static final int MORE_EVERY = 6;
    private static final int ASKED_HER = 2, FOLLOWED_HER = 2, SPOTTED_BY_HER = 5, PICKED_UP = 1, NAMED_WRONG = 4;
    /** Days before you can name anyone else, and days the girl you named stays home. */
    private static final int WAIT_DAYS = 3, HIDE_DAYS = 3;
    /** How much more often she kills for each step bolder. */
    private static final float BOLDER_KILLS = 0.3f;
    /** The nights she's out, the days she stands at the end of your road instead of going home, by difficulty. */
    private static final float[] OUT_CHANCE = {0.55f, 0.5f, 0.45f, 0.4f}, WATCH_CHANCE = {0.5f, 0.4f, 0.33f, 0.25f};
    /** How likely a neighbour was to have looked out of the window at all, by difficulty. */
    private static final float[] NEIGHBOUR_SAW = {1f, 0.85f, 0.7f, 0.55f};
    /** A friend who stopped hearing from her: now and then she'd only fallen asleep. */
    private static final float FELL_ASLEEP = 0.25f;
    /** How many others are in the late book on any day, by difficulty; how likely she is to be there on a day she had no note to leave. */
    private static final int[] LATE_OTHERS = {2, 3, 4, 5};
    private static final float LATE_ANYWAY = 0.3f, DECOY_LATE = 0.6f;
    private static final int LATE_BOOK_MINUTES = 15;
    /** How long she stays at the end of your road, in minutes, after she'd have gone home. */
    private static final int WATCH_MINUTES = 30;

    // ------------------------------------------------------------ following

    /** Sneak behind her between these distances, after school, to start; and the rest of the tail. */
    private static final double START_NEAR = 4, START_FAR = 20, TOO_CLOSE = 3.5, LOSE_AT = 28;
    /** How far she can see you when she looks round: crouched, and standing. */
    private static final double SEEN_CROUCHED = 10, SEEN_STANDING = 16;
    /** In ticks: between her looks round, her slowing down first, the look itself, how long too close is, how long out of sight is lost. */
    private static final int GLANCE_MIN = 110, GLANCE_MORE = 130, PAUSE = 22, LOOK = 34, CLOSE_FOR = 30, LOST_FOR = 160;
    /** In ticks of tailing: enough to see where she ends up, or enough to have seen where she was going. */
    private static final int ENOUGH_AT_DOOR = 200, ENOUGH_ANYWAY = 900;

    private static final class Tail {
        final StudentEntity her;
        int ticks, progress, close, lost, glanceIn, pause, look;
        /** Where she was going: the route's name goes once she's there. */
        String key;

        Tail(StudentEntity her) {
            this.her = her;
            key = her.routeKey();
            glanceIn = GLANCE_MIN + RANDOM.nextInt(GLANCE_MORE);
        }
    }

    private static final Random RANDOM = new Random();
    private static final Map<UUID, Tail> tails = new HashMap<>();
    /** The day each player last followed someone all the way. One a day: she'd know your face. */
    private static final Map<UUID, Integer> followedOn = new HashMap<>();
    /** For each player, {day, questions about last night}; and "player:day:witness:girl", once asked. */
    private static final Map<UUID, int[]> asks = new HashMap<>();
    private static final Set<String> asked = new HashSet<>();
    private static int lateAskedOn = 0;

    /** The shape at your gate, who it's for, and how long it's been looked at and stood there. */
    private static StudentEntity gate;
    private static ServerPlayerEntity gateFor;
    private static int gateLooked, gateAge;

    private Investigation() {
    }

    static void clear() {
        for (Tail t : tails.values()) t.her.setHeld(false);
        tails.clear();
        followedOn.clear();
        asks.clear();
        asked.clear();
        lateAskedOn = 0;
        vanishGate();
    }

    static NbtCompound write(RunState s) {
        NbtCompound c = new NbtCompound();
        c.putIntArray("Ints", new int[]{s.noticed, s.noticedStage, s.bolder, s.accuseAgainOn, s.hiding, s.hidingUntil, s.toldOnHer, s.textDue});
        c.putBoolean("Locker", s.lockerDue);
        c.putBoolean("Gate", s.gateDue);
        c.putBoolean("Name", s.nameDue);
        // How much asking around and following each of you has done today, so a Continue doesn't hand it all back.
        NbtCompound perDay = new NbtCompound();
        for (Map.Entry<UUID, int[]> e : asks.entrySet()) perDay.putIntArray(e.getKey().toString(), e.getValue());
        c.put("Asks", perDay);
        NbtCompound followed = new NbtCompound();
        for (Map.Entry<UUID, Integer> e : followedOn.entrySet()) followed.putInt(e.getKey().toString(), e.getValue());
        c.put("Followed", followed);
        net.minecraft.nbt.NbtList once = new net.minecraft.nbt.NbtList();
        for (String key : asked) once.add(net.minecraft.nbt.NbtString.of(key));
        c.put("Asked", once);
        c.putInt("LateAsked", lateAskedOn);
        return c;
    }

    static void read(RunState s, NbtCompound c) {
        int[] v = c.getIntArray("Ints");
        int[] d = {0, 0, 0, 0, -1, 0, -1, 0};
        System.arraycopy(v, 0, d, 0, Math.min(v.length, d.length));
        s.noticed = d[0];
        s.noticedStage = d[1];
        s.bolder = d[2];
        s.accuseAgainOn = d[3];
        s.hiding = d[4];
        s.hidingUntil = d[5];
        s.toldOnHer = d[6];
        s.textDue = d[7];
        s.lockerDue = c.getBoolean("Locker");
        s.gateDue = c.getBoolean("Gate");
        s.nameDue = c.getBoolean("Name");
        // Older saves don't have these: nobody's asked or followed anyone yet today.
        asks.clear();
        followedOn.clear();
        asked.clear();
        NbtCompound perDay = c.getCompound("Asks");
        for (String id : perDay.getKeys()) {
            int[] today = perDay.getIntArray(id);
            UUID who = uuid(id);
            if (who != null && today.length == 2) asks.put(who, today.clone());
        }
        NbtCompound followed = c.getCompound("Followed");
        for (String id : followed.getKeys()) {
            UUID who = uuid(id);
            if (who != null) followedOn.put(who, followed.getInt(id));
        }
        for (net.minecraft.nbt.NbtElement e : c.getList("Asked", net.minecraft.nbt.NbtElement.STRING_TYPE)) asked.add(e.asString());
        lateAskedOn = c.getInt("LateAsked");
    }

    private static UUID uuid(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Off: she's a known quantity, or there's nobody to dig into. */
    private static boolean off(RunState s) {
        return s.devoted || Living.active(s) || Kept.on(s);
    }

    private static boolean isHer(RunState s, int g) {
        return s.mystery().isYandere(g) && !s.caught.contains(g);
    }

    /** She hears about it. */
    private static void noticed(RunState s, int amount, String why) {
        if (amount <= 0) return;
        s.noticed += amount;
        s.markDirty();
        Kokuhaku.LOG.info("She noticed: {} (+{}, {} now)", why, amount, s.noticed);
    }

    private static void note(ServerPlayerEntity p, RunState s, String line) {
        s.notes.add(line);
        s.markDirty();
        RunManager.tell(p, "", "You make a note of that.");
    }

    // ------------------------------------------------------------ last night

    /** Whether to offer the question about her, to this person, now. */
    static boolean canAskWhere(ServerPlayerEntity p, RunState s, int girl) {
        if (off(s) || s.day < 2 || s.dead.contains(girl)) return false;
        int[] today = asks.get(p.getUuid());
        return today == null || today[0] != s.day || today[1] < ASKS_A_DAY;
    }

    /**
     * Where she really was the night before today: null if she stayed in, otherwise which way she went.
     * She's out the night someone dies, and many others besides; a girl who walks at night is out on hers.
     */
    static String outLastNight(RunState s, int girl) {
        int night = s.day - 1;
        if (night < 1) return null;
        Mystery m = s.mystery();
        if (isHer(s, girl)) {
            for (int v = 0; v < Roster.TOTAL; v++) {
                if (s.diedOn[v] == night) return "towards " + m.districts[v].label();
            }
            Random r = new Random(s.seed ^ night * 0x4F5554L ^ girl * 0x9E37L);
            if (r.nextFloat() < OUT_CHANCE[s.difficulty.ordinal()]) {
                String[] ways = {"towards your street", "towards the station", "towards the park", "down to the beach"};
                return ways[r.nextInt(ways.length)];
            }
        }
        if (Secrets.walkedOn(s, girl, night)) return "park".equals(Secrets.nightPlace(s, girl, night)) ? "towards the park" : "down to the beach";
        return null;
    }

    private static final Map<Personality, String> SHRUG = Map.of(
            Personality.CHEERFUL, "Last night? No idea, sorry! I don't live anywhere near her. Ask someone on her street?",
            Personality.SHY, "I... I wouldn't know. I don't live near her. Someone on her street might.",
            Personality.COLD, "How would I know? I don't live near her. Ask her neighbours.",
            Personality.GOSSIP, "Ugh, I'd love to know, but she's not on my side of town. Somebody on her street would.",
            Personality.POLITE, "I'm afraid I couldn't say. I don't live near her. Perhaps one of her neighbours.",
            Personality.SPORTY, "No clue. Not my end of town. Ask someone who lives by her.");

    /** What someone tells you about where a girl was last night. True, as far as they could see it. */
    static String whereWas(ServerPlayerEntity p, RunState s, Student who, int g) {
        Student her = Roster.get(g);
        String first = her.firstName();
        String key = p.getUuid() + ":" + s.day + ":" + who.id() + ":" + g;
        if (!asked.add(key)) return "I've told you what I know about last night. Nothing's changed since.";
        int[] today = asks.get(p.getUuid());
        if (today == null || today[0] != s.day) asks.put(p.getUuid(), today = new int[]{s.day, 0});
        today[1]++;
        if (today[1] >= ASKS_A_DAY) RunManager.later(60, () -> p.sendMessage(Text.literal("That's enough asking around about last night for one day. People are starting to look at you.").formatted(Formatting.GRAY, Formatting.ITALIC), true));
        // Whatever they know, the asking gets back to her.
        if (isHer(s, g)) noticed(s, ASKED_HER, "asked " + who.firstName() + " where she was");

        Mystery m = s.mystery();
        String out = outLastNight(s, g);
        boolean neighbour = m.districts[who.id()] == m.districts[g];
        boolean friend = Routines.group(who) == Routines.group(her);
        Random r = new Random(s.seed ^ s.day * 0x57484552L ^ who.id() * 131L ^ g * 7L);
        String line;
        if (neighbour && r.nextFloat() < NEIGHBOUR_SAW[s.difficulty.ordinal()]) {
            line = out != null
                    ? "She says she was in all night. She wasn't. I saw her go past our house after eleven, " + out + "."
                    : "She was in. Her light was on till late. I can see her window from mine.";
        } else if (friend) {
            boolean asleep = out != null || r.nextFloat() < FELL_ASLEEP;
            line = asleep
                    ? "She stopped answering messages about ten. In the morning she said she'd fallen asleep."
                    : "We were messaging till gone midnight. She was at home, moaning about homework.";
        } else if (neighbour) {
            line = "I didn't see her. I was asleep by ten. Someone else on our street might have.";
        } else {
            return SHRUG.get(who.personality());
        }
        if (isHer(s, g)) {
            s.toldOnHer = who.id();
            s.markDirty();
        }
        Kokuhaku.LOG.info("Asked {} where {} was last night ({}): {}", who.firstName(), first, out == null ? "in" : out, line);
        RunManager.later(40, () -> note(p, s, "Day " + s.day + ", " + who.firstName() + " on where " + first + " was last night: \"" + line + "\""));
        return line;
    }

    // ------------------------------------------------------------ the late book

    /** Who signed out after six on a day: her before every note she left, some of the others any day. */
    static List<Integer> stayedLate(RunState s, int day) {
        Mystery m = s.mystery();
        int her = s.freeYandere();
        Random r = new Random(s.seed ^ day * 0x4C415445L);
        List<Integer> girls = new ArrayList<>();
        int hospital = Secrets.keeper(s, Secrets.Kind.HOSPITAL), decoy = Sleuthing.decoy(s);
        for (int g = 0; g < Roster.girlsFor(Math.max(1, s.party.size())); g++) {
            // Not anyone dead by then, and not the girl who's at the hospital every evening.
            if (g == her || g == decoy || g == hospital || s.diedOn[g] > 0 && s.diedOn[g] < day) continue;
            girls.add(g);
        }
        Collections.shuffle(girls, r);
        List<Integer> late = new ArrayList<>(girls.subList(0, Math.min(LATE_OTHERS[s.difficulty.ordinal()], girls.size())));
        boolean note = m.clues.stream().anyMatch(c -> c.kind() == Mystery.Kind.NOTE && c.id() != 0 && c.day() == day + 1);
        if (note || r.nextFloat() < LATE_ANYWAY) late.add(her);
        if (!(s.diedOn[decoy] > 0 && s.diedOn[decoy] < day) && r.nextFloat() < DECOY_LATE) late.add(decoy);
        // A boy or two, so it reads like the book it is.
        List<Integer> boys = new ArrayList<>();
        for (int b = Roster.GIRLS; b < Roster.GIRLS + Roster.boysFor(Math.max(1, s.party.size())); b++) boys.add(b);
        Collections.shuffle(boys, r);
        late.addAll(boys.subList(0, 1 + r.nextInt(2)));
        Collections.shuffle(late, r);
        return late;
    }

    /** A teacher fetches the sign-out book: the last two school days, after six. Once a day, and it takes a while. */
    static void lateBook(ServerPlayerEntity p, RunState s, String teacher) {
        if (s.minute < Schedule.AFTER_SCHOOL) {
            Talk.say(p, teacher, "The sign-out book lives in the staff room. Ask me after school, not in the middle of the day.", Talk.leave("Sorry."));
            return;
        }
        if (lateAskedOn == s.day) {
            Talk.say(p, teacher, "You've already had the book out once today. It's not a library.", Talk.leave("Sorry."));
            return;
        }
        List<String> lines = new ArrayList<>();
        for (int d = s.day - 1; d >= 1 && lines.size() < 2; d--) {
            if (!Schedule.isSchoolDay(d)) continue;
            List<String> names = new ArrayList<>();
            for (int id : stayedLate(s, d)) names.add(Roster.get(id).firstName());
            lines.add(0, Schedule.WEEKDAYS[Schedule.weekday(d)] + " (day " + d + "): " + String.join(", ", names) + ".");
        }
        if (lines.isEmpty()) {
            Talk.say(p, teacher, "There's been no school since the book started. There's nothing in it.", Talk.leave("Thanks."));
            return;
        }
        lateAskedOn = s.day;
        RunManager.skipMinutes(p.server, s, LATE_BOOK_MINUTES);
        String book = String.join(" ", lines);
        Kokuhaku.LOG.info("Late book: {}", book);
        Talk.say(p, teacher, "Here. Everyone who signed out after six. " + book + " Why do you want to know?", Talk.leave("No reason."));
        RunManager.later(40, () -> note(p, s, "The late book, day " + s.day + ": " + book));
    }

    // ------------------------------------------------------------ following

    /** Whether you're following this girl right now. */
    static boolean tailing(ServerPlayerEntity p, int girl) {
        Tail t = tails.get(p.getUuid());
        return t != null && t.her.getSkin() == girl;
    }

    /** The days she doesn't go straight home. Its own random, so nobody else's day moves. */
    static Routines.Target watching(int id, RunState s, Town town, int goHome) {
        if (off(s) || !isHer(s, id) || !Schedule.isSchoolDay(s.day) || s.day < 2 || s.minute < goHome || s.minute >= goHome + WATCH_MINUTES) return null;
        Random r = new Random(s.seed ^ s.day * 0x57415443L ^ id * 0x48L);
        if (r.nextFloat() >= WATCH_CHANCE[s.difficulty.ordinal()]) return null;
        int node = Secrets.roadNode(s, town, s.day % Math.max(1, s.party.size()), r);
        return node < 0 ? null : new Routines.Target("secret:watch", node, null, Float.NaN);
    }

    private static boolean walkingSomewhere(StudentEntity e) {
        String key = e.routeKey();
        return e.hasRoute() && (key.startsWith("home") || key.startsWith("secret") || key.startsWith("club"));
    }

    private static boolean looking(ServerPlayerEntity p, StudentEntity e) {
        Vec3d to = e.getEyePos().subtract(p.getEyePos()).normalize();
        return p.getRotationVec(1f).dotProduct(to) > 0.85 && p.canSee(e);
    }

    /** Crouched, a way behind her, looking at her: the start of it. */
    private static void startIfSneaking(ServerPlayerEntity p, RunState s, List<StudentEntity> all) {
        if (!p.isSneaking() || tails.containsKey(p.getUuid()) || followedOn.getOrDefault(p.getUuid(), -1) == s.day) return;
        if (s.minute < Schedule.AFTER_SCHOOL || s.minute >= RunManager.curfewOf(s) || RunManager.inOwnScene(p) || RunManager.isGhost(p) || RunManager.isOut(p)) return;
        for (StudentEntity e : all) {
            int id = e.getSkin();
            if (id >= Roster.GIRLS || s.dead.contains(id) || s.caught.contains(id) || e.isTalking() || !walkingSomewhere(e)) continue;
            double d = e.distanceTo(p);
            if (d < START_NEAR || d > START_FAR || !looking(p, e)) continue;
            // Behind her, not in front where she'd walk straight into you.
            Vec3d ahead = e.waypoint() == null ? Vec3d.ZERO : e.waypoint().subtract(e.getPos()).multiply(1, 0, 1);
            Vec3d toYou = p.getPos().subtract(e.getPos()).multiply(1, 0, 1);
            if (ahead.lengthSquared() > 0.01 && ahead.normalize().dotProduct(toYou.normalize()) > 0.2) continue;
            tails.put(p.getUuid(), new Tail(e));
            Kokuhaku.LOG.info("Following {} ({})", Roster.get(id).firstName(), e.routeKey());
            RunManager.tell(p, "", "You start following " + Roster.get(id).firstName() + ". Keep back, and out of her sight.");
            return;
        }
    }

    private static void endTail(ServerPlayerEntity p, Tail t) {
        Kokuhaku.LOG.info("Tail on {} over after {} ticks ({} unseen)", Roster.get(t.her.getSkin()).firstName(), t.ticks, t.progress);
        tails.remove(p.getUuid());
        t.her.setHeld(false);
    }

    private static void tickTail(ServerPlayerEntity p, RunState s, Tail t) {
        StudentEntity e = t.her;
        int id = e.getSkin();
        String name = Roster.get(id).firstName();
        if (e.isRemoved() || s.dead.contains(id) || RunManager.inOwnScene(p) || RunManager.isGhost(p) || e.getWorld() != p.getWorld()) {
            Kokuhaku.LOG.info("Tail broken off: removed {}, scene {}", e.isRemoved(), RunManager.inOwnScene(p));
            endTail(p, t);
            return;
        }
        t.ticks++;
        if (!e.routeKey().isEmpty()) t.key = e.routeKey();
        double d = e.distanceTo(p);
        // Every so often she slows, then looks round. If she can see you then, near enough to know you, that's it.
        if (t.look > 0) {
            e.getLookControl().lookAt(p, 40f, 40f);
            if (--t.look == 0) {
                e.setHeld(false);
                t.glanceIn = GLANCE_MIN + RANDOM.nextInt(GLANCE_MORE);
            } else if (e.canSee(p) && d < (p.isSneaking() ? SEEN_CROUCHED : SEEN_STANDING)) {
                spotted(p, s, t, name, false);
                return;
            }
        } else if (t.pause > 0) {
            if (--t.pause == 0) t.look = LOOK;
        } else if (--t.glanceIn <= 0 && e.hasRoute()) {
            e.setHeld(true);
            t.pause = PAUSE;
        }
        // Right on her heels, she hears you whether she looks or not.
        if (d < TOO_CLOSE) {
            if (++t.close >= CLOSE_FOR) {
                spotted(p, s, t, name, true);
                return;
            }
        } else {
            t.close = Math.max(0, t.close - 1);
        }
        if (d > LOSE_AT || d > START_FAR && !p.canSee(e)) {
            if (++t.lost >= LOST_FOR) {
                endTail(p, t);
                followedOn.put(p.getUuid(), s.day);
                Kokuhaku.LOG.info("Lost {}", name);
                RunManager.tell(p, "", "You've lost " + name + ". She could be anywhere by now.");
                return;
            }
        } else {
            t.lost = Math.max(0, t.lost - 2);
            t.progress++;
        }
        if (t.ticks % 10 == 0) {
            int bars = Math.min(10, t.progress * 10 / ENOUGH_ANYWAY);
            String how = t.pause > 0 || t.look > 0 ? "she's stopping..." : d < TOO_CLOSE + 2 ? "too close" : d > LOSE_AT - 6 ? "losing her" : "unseen";
            p.sendMessage(Text.literal("Following " + name + "  " + "|".repeat(bars) + ".".repeat(10 - bars) + "  " + how).formatted(Formatting.GRAY), true);
        }
        boolean there = !e.hasRoute() && t.pause == 0 && t.look == 0;
        if (there && t.key.startsWith("club")) {
            // Only to her club: she'll be a while, and you've given nothing away.
            endTail(p, t);
            Traits.Club club = s.mystery().clubs[id];
            RunManager.tell(p, "", name + " went to the " + club.label().toLowerCase() + " club room. She'll be in there a while yet.");
            return;
        }
        if (there && t.progress >= ENOUGH_AT_DOOR || t.progress >= ENOUGH_ANYWAY) followed(p, s, t, name, there);
    }

    private static void spotted(ServerPlayerEntity p, RunState s, Tail t, String name, boolean heard) {
        endTail(p, t);
        followedOn.put(p.getUuid(), s.day);
        int id = t.her.getSkin();
        t.her.getLookControl().lookAt(p, 40f, 40f);
        Kokuhaku.LOG.info("{} {} you following her", name, heard ? "heard" : "saw");
        if (isHer(s, id)) {
            noticed(s, SPOTTED_BY_HER, "saw you following her");
            Shadow.saw(s, "You followed her home. She let you see that she'd seen you.");
            RunManager.announce(p, "She turned round.", name + " looked straight at you, and smiled, and walked on. She didn't look back again.", 0);
        } else {
            s.fondness[id] = Math.max(-5, s.fondness[id] - 2);
            s.markDirty();
            RunManager.announce(p, "She turned round.", "\"Are you following me?\" " + name + " hurries off without waiting for an answer.", 0);
        }
    }

    /** Whose road, said as the follower would say it. */
    private static String road(RunState s, ServerPlayerEntity p, boolean crush) {
        int slot = crush ? Secrets.crushSlot(s) : s.day % Math.max(1, s.party.size());
        if (s.party.indexOf(p.getUuid()) == slot) return "your road";
        if (slot < s.party.size() && p.getServer() != null) {
            ServerPlayerEntity owner = p.getServer().getPlayerManager().getPlayer(s.party.get(slot));
            if (owner != null) return owner.getName().getString() + "'s road";
        }
        return "someone's road";
    }

    private static void followed(ServerPlayerEntity p, RunState s, Tail t, String name, boolean there) {
        endTail(p, t);
        followedOn.put(p.getUuid(), s.day);
        int id = t.her.getSkin();
        String key = t.key;
        Student who = Roster.get(id);
        String what;
        if (key.startsWith("home")) {
            RunManager.learned(p, who);
            what = name + " went straight home. She lives " + s.mystery().districts[id].livesPhrase + ".";
        } else if (key.startsWith("secret:watch") || key.startsWith("secret:road")) {
            what = name + " didn't go home. She stopped at the end of " + road(s, p, key.startsWith("secret:road"))
                    + " and stood there a long time, watching the house. Then she went home.";
        } else if (key.startsWith("secret:hospital")) {
            what = name + " went into the hospital, and up to the second floor. She knew the way.";
        } else if (key.startsWith("secret:park") || key.startsWith("secret:beach")) {
            what = name + " walked " + (key.contains("park") ? "to the park" : "down to the beach") + " on her own, and just stood there in the dark.";
        } else {
            what = name + " didn't go anywhere you could make anything of.";
        }
        if (!there) what = "You kept with her long enough to see where she was going. " + what;
        if (isHer(s, id)) {
            noticed(s, FOLLOWED_HER, "felt you behind her");
            Shadow.saw(s, "You followed her home. She knew by the second corner, and let you.");
        }
        Kokuhaku.LOG.info("Followed {} to {}: {}", name, key, what);
        RunManager.announce(p, "", what, 0);
        String line = "Day " + s.day + ": you followed " + name + " after school. " + what;
        RunManager.later(60, () -> note(p, s, line));
    }

    // ------------------------------------------------------------ her answer

    /** Called every tick. */
    static void tick(MinecraftServer server, RunState s, List<ServerPlayerEntity> players, int ticks) {
        if (off(s)) {
            if (!tails.isEmpty()) for (UUID id : new ArrayList<>(tails.keySet())) tails.remove(id).her.setHeld(false);
            vanishGate();
            return;
        }
        // Whoever was following her has gone (left, or out of it): she walks on, rather than standing held for good.
        if (!tails.isEmpty()) {
            tails.entrySet().removeIf(en -> {
                boolean stale = players.stream().noneMatch(p -> p.getUuid().equals(en.getKey()));
                if (stale) en.getValue().her.setHeld(false);
                return stale;
            });
        }
        for (ServerPlayerEntity p : players) {
            Tail t = tails.get(p.getUuid());
            if (t != null) tickTail(p, s, t);
        }
        if (gate != null) tickGate(s);
        if (ticks % 10 != 0) return;
        List<StudentEntity> all = null;
        for (ServerPlayerEntity p : players) {
            if (all == null) all = RunManager.studentsOf(server);
            startIfSneaking(p, s, all);
        }
        if (s.textDue > 0 && s.minute >= Schedule.AFTER_SCHOOL + 40 && s.minute < Schedule.EVENING + 180) text(server, s);
        if (s.gateDue && gate == null && s.minute >= Schedule.EVENING - 20) {
            for (ServerPlayerEntity p : players) {
                if (RunManager.isHomeNow(p, s) && !RunManager.inScene(p) && !RunManager.isGhost(p) && atGate(p, s)) break;
            }
        }
    }

    /** Each morning: whether she's let it go this far, and who's back at school. */
    static void morning(RunState s) {
        if (s.hiding >= 0 && s.day >= s.hidingUntil) {
            Kokuhaku.LOG.info("{} comes back to school", Roster.get(s.hiding).firstName());
            s.hiding = -1;
        }
        if (off(s)) return;
        int stage = s.noticedStage;
        int needs = stage < NOTICE_AT.length ? NOTICE_AT[stage] : NOTICE_AT[NOTICE_AT.length - 1] + MORE_EVERY * (stage - NOTICE_AT.length + 1);
        if (s.noticed < needs) return;
        s.noticedStage++;
        switch (stage) {
            case 0 -> s.lockerDue = true;
            case 1 -> s.gateDue = true;
            case 2 -> s.textDue = 1;
            case 3 -> s.nameDue = true;
            default -> {
                s.bolder++;
                s.textDue = 3;
            }
        }
        Kokuhaku.LOG.info("She's noticed enough ({}): stage {}", s.noticed, s.noticedStage);
        s.markDirty();
    }

    /** Before she goes out tonight: whoever told you about her, if she's due a name. */
    static void night(RunState s) {
        if (!s.nameDue || off(s)) return;
        s.nameDue = false;
        int w = s.toldOnHer;
        if (w >= 0 && !s.dead.contains(w) && !s.mystery().isYandere(w) && s.livingVictim < 0) {
            s.livingVictim = w;
            s.textDue = 2;
            Shadow.saw(s, Roster.get(w).firstName() + " told you where she'd been at night. She asked " + Roster.get(w).firstName() + " about it herself.");
            Kokuhaku.LOG.info("She's going to see {} tonight", Roster.get(w).firstName());
        } else {
            s.bolder++;
        }
        s.markDirty();
    }

    /** How much sooner she kills, for everything that's made her bolder. */
    static float bolder(RunState s) {
        return 1f + BOLDER_KILLS * s.bolder;
    }

    private static void text(MinecraftServer server, RunState s) {
        int what = s.textDue;
        s.textDue = 0;
        s.markDirty();
        String body = switch (what) {
            case 1 -> "Who else have you been asking about me? You could just ask me. I'd tell you anything.";
            case 2 -> s.toldOnHer >= 0 && s.dead.contains(s.toldOnHer)
                    ? "You shouldn't have asked " + Roster.get(s.toldOnHer).firstName() + ". Now look."
                    : null;
            default -> "You're still asking about me. I'm starting to think you want me to come and find you.";
        };
        if (body == null) return;
        Kokuhaku.LOG.info("She texts: {}", body);
        Phone.fromHer(server, s, body);
    }

    /** The note waiting in your locker, if she's left one. True if it was there. */
    static boolean lockerNote(ServerPlayerEntity p, RunState s) {
        if (!s.lockerDue || off(s)) return false;
        s.lockerDue = false;
        s.notes.add("A note in your locker, folded the same way as the first: \"You've been asking about me. You only had to ask me.\"");
        s.markDirty();
        Kokuhaku.LOG.info("The asking-about-me note");
        RunManager.announce(p, "\"You've been asking about me.\"", "Another note, folded the same way as the first. It's in your bag.", 0);
        return true;
    }

    // ------------------------------------------------------------ at your gate

    /** Her, out at the end of your path, where you'll see her if you look. True if there was somewhere to stand. */
    private static boolean atGate(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        Town.Home home = RunManager.homeFor(s, p);
        if (town == null || home == null) return false;
        ServerWorld world = p.getServerWorld();
        BlockPos door = RunManager.frontDoor(world, home);
        Vec3d from = door == null ? Vec3d.ofBottomCenter(town.graph.pos(home.inside())) : Vec3d.ofBottomCenter(door);
        Vec3d best = null;
        double bestGap = 99;
        for (int n = 0; n < town.graph.size(); n++) {
            BlockPos at = town.graph.pos(n);
            Vec3d v = Vec3d.ofBottomCenter(at);
            double d = v.distanceTo(from);
            if (d < 4 || d > 10 || Math.abs(at.getY() - from.y) > 2 || home.containsBlock(at) || !world.isSkyVisible(at) || !RunManager.standable(world, at)) continue;
            if (Math.abs(d - 6) < bestGap) {
                bestGap = Math.abs(d - 6);
                best = v;
            }
        }
        s.gateDue = false;
        s.markDirty();
        if (best == null) {
            Kokuhaku.LOG.info("Nowhere to stand at the gate");
            return false;
        }
        StudentEntity e = Kokuhaku.STUDENT.create(world);
        if (e == null) return false;
        float yaw = (float) (Math.toDegrees(Math.atan2(from.z - best.z, from.x - best.x)) - 90);
        e.refreshPositionAndAngles(best.x, best.y, best.z, yaw, 0f);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
        e.setSkin(s.freeYandere());
        e.setPeek(StudentEntity.SILHOUETTE);
        e.setKeptClose(true);
        e.setAiDisabled(true);
        world.spawnEntity(e);
        gate = e;
        gateFor = p;
        gateLooked = 0;
        gateAge = 0;
        Shadow.saw(s, "She stood at your gate after dark, so you'd know she knew where you lived. As if you hadn't.");
        Kokuhaku.LOG.info("She's at the gate of {} at {}", p.getGameProfile().getName(), e.getBlockPos().toShortString());
        RunManager.later(30, () -> RunManager.tell(p, "", "There's someone standing at your gate."));
        return true;
    }

    private static void tickGate(RunState s) {
        ServerPlayerEntity p = gateFor;
        if (p == null || p.isRemoved() || gate.isRemoved() || ++gateAge > 20 * 120) {
            vanishGate();
            return;
        }
        Vec3d to = gate.getEyePos().subtract(p.getEyePos()).normalize();
        if (p.getRotationVec(1f).dotProduct(to) > 0.95 && p.canSee(gate)) {
            if (++gateLooked >= 25) {
                p.getServerWorld().playSound(null, gate.getX(), gate.getY(), gate.getZ(), SoundEvents.BLOCK_WOODEN_DOOR_CLOSE, SoundCategory.HOSTILE, 0.4f, 0.6f);
                vanishGate();
            }
        }
    }

    private static void vanishGate() {
        if (gate != null) gate.discard();
        gate = null;
        gateFor = null;
    }

    // ------------------------------------------------------------ naming the wrong girl

    /** Whether you can name anyone yet, after the last one. */
    static int daysToWait(RunState s) {
        return Math.max(0, s.accuseAgainOn - s.day);
    }

    /** The girl you named won't come in. */
    static boolean hiding(RunState s, int id) {
        return id == s.hiding && s.day < s.hidingUntil;
    }

    /** Called after a wrong guess that didn't end the run: what it cost besides. */
    static void namedWrong(ServerPlayerEntity p, RunState s, int girl) {
        s.hiding = girl;
        s.hidingUntil = s.day + 1 + HIDE_DAYS;
        s.accuseAgainOn = s.day + WAIT_DAYS;
        s.bolder++;
        noticed(s, NAMED_WRONG, "heard you name " + Roster.get(girl).firstName());
        s.markDirty();
        String name = Roster.get(girl).firstName();
        RunManager.later(110, () -> RunManager.announce(p, "", name + " won't be at school for a while. Whoever it really was heard you get it wrong. She won't wait so long now.", 0));
        RunManager.later(220, () -> RunManager.announce(p, "", "Nobody will listen if you name anyone else before day " + s.accuseAgainOn + ".", 0));
    }

    /** What you say to yourself when it's too soon to name anyone. */
    static String tooSoon(RunState s) {
        int days = daysToWait(s);
        String who = s.hiding >= 0 ? Roster.get(s.hiding).firstName() : "the last girl you named";
        return "After what you said about " + who + ", nobody would believe you. Not yet. Give it " + (days == 1 ? "another day." : days + " more days.");
    }

    /** Something of hers, picked up: she misses it. */
    static void pickedUp(RunState s, String text) {
        if (off(s) || Sleuthing.decoys(s, text)) return;
        noticed(s, PICKED_UP, "missed something she dropped");
    }

    // ------------------------------------------------------------ developer testing

    /**
     * Developer testing only (KOKUHAKU_STAGE=dig): KOKUHAKU_DIG=ask (the question about her, put to her neighbour),
     * late (the late book), follow (tail a girl home from a safe distance), caught (right on her heels),
     * locker (she's noticed: the note in your locker), gate (her at your gate), wrong (name the wrong girl), text (her message).
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        String what = String.valueOf(System.getenv("KOKUHAKU_DIG"));
        if (!what.contains(",")) {
            dev(p, s, what);
            return;
        }
        // A list, each a while after the last: long enough for a tail to play out.
        int at = 0;
        for (String one : what.split(",")) {
            RunManager.later(at, () -> dev(p, s, one));
            at += one.equals("follow") || one.equals("caught") ? 20 * 75 : 20 * 15;
        }
    }

    private static void dev(ServerPlayerEntity p, RunState s, String what) {
        Talk.close(p);
        for (Tail t : new ArrayList<>(tails.values())) endTail(p, t);
        followedOn.clear();
        Town town = RunManager.town();
        Mystery m = s.mystery();
        int her = s.freeYandere();
        String day = System.getenv("KOKUHAKU_DAY");
        s.day = day == null ? 9 : Integer.parseInt(day.trim());
        s.markDirty();
        Kokuhaku.LOG.info("DIG dev: {} on day {}, she is {}", what, s.day, Roster.get(her).firstName());
        switch (what) {
            case "ask" -> {
                Gossip.askAbout.put(p.getUuid(), her);
                for (StudentEntity e : RunManager.studentsOf(p.server)) {
                    int w = e.getSkin();
                    if (w >= Roster.TOTAL || w == her || m.districts[w] != m.districts[her]) continue;
                    p.teleport(p.getServerWorld(), e.getX() + 1.3, e.getY(), e.getZ(), 90f, 0f);
                    e.setAiDisabled(true);
                    RunManager.talk(p, e);
                    RunManager.later(60, () -> shot(p));
                    // Whatever she asked first, answered, then the question.
                    RunManager.later(70, () -> RunManager.choose(p, w, 0));
                    RunManager.later(110, () -> RunManager.devPick(p, w, String.format(WHERE, Roster.get(her).firstName())));
                    RunManager.later(170, () -> shot(p));
                    return;
                }
            }
            case "late" -> {
                s.minute = Schedule.AFTER_SCHOOL + 20;
                for (int d = s.day - 1; d >= s.day - 6 && d >= 1; d--) Kokuhaku.LOG.info("Late on day {}: {}", d, stayedLate(s, d).stream().map(i -> Roster.get(i).firstName()).toList());
                lateAskedOn = 0;
                lateBook(p, s, "Ms. Kuroda");
                RunManager.later(60, () -> shot(p));
            }
            case "follow", "caught" -> devFollow(p, s, what.equals("caught"), 0);
            case "locker" -> {
                s.noticed = NOTICE_AT[0];
                morning(s);
                BlockPos locker = null;
                BlockPos foyer = town.graph.pos(town.place("foyer"));
                int number = s.lockers[Math.max(0, s.party.indexOf(p.getUuid()))];
                for (BlockPos at : BlockPos.iterate(foyer.add(-40, -3, -40), foyer.add(40, 4, 40))) {
                    var state = p.getServerWorld().getBlockState(at);
                    if (state.isOf(com.kokuhaku.block.ModBlocks.LOCKER) && state.get(com.kokuhaku.block.LockerBlock.NUMBER) == number) {
                        locker = at.toImmutable();
                        break;
                    }
                }
                if (locker == null) {
                    Kokuhaku.LOG.info("DIG dev: no locker {}", number);
                    return;
                }
                s.found.add(0);
                BlockPos at = locker;
                var facing = p.getServerWorld().getBlockState(at).get(com.kokuhaku.block.LockerBlock.FACING);
                Vec3d stand = Vec3d.ofBottomCenter(at.offset(facing, 2));
                p.teleport(p.getServerWorld(), stand.x, stand.y, stand.z, facing.getOpposite().asRotation(), 10f);
                RunManager.later(40, () -> RunManager.useBlock(p, at));
                RunManager.later(70, () -> shot(p));
            }
            case "gate" -> {
                s.gateDue = true;
                s.minute = Schedule.EVENING + 30;
                Town.Home home = RunManager.homeFor(s, p);
                Vec3d bed = RunManager.bedsideOf(p, home);
                p.teleport(p.getServerWorld(), bed.x, bed.y, bed.z, 0f, 0f);
                RunManager.later(60, () -> {
                    if (gate == null) return;
                    // At the window, looking out at her.
                    Vec3d look = gate.getEyePos().subtract(p.getEyePos());
                    float yaw = (float) (Math.toDegrees(Math.atan2(look.z, look.x)) - 90);
                    p.teleport(p.getServerWorld(), gate.getX() + Math.sin(Math.toRadians(yaw)) * 5, gate.getY(), gate.getZ() - Math.cos(Math.toRadians(yaw)) * 5, yaw, 5f);
                    RunManager.later(10, () -> shot(p));
                });
            }
            case "wrong" -> {
                // Name a girl who isn't her, then try to name another straight away.
                int wrong = her == 0 ? 1 : 0;
                RunManager.accuse(p, wrong);
                Kokuhaku.LOG.info("DIG dev: named {}: guesses {}, hiding {} till {}, wait till {}, bolder {}, home today {}", Roster.get(wrong).firstName(), s.guessesLeft,
                        s.hiding, s.hidingUntil, s.accuseAgainOn, s.bolder, People.stayingHome(s, wrong));
                RunManager.later(250, () -> shot(p));
                RunManager.later(270, () -> Confront.ask(p, s, Roster.get(her)));
                RunManager.later(300, () -> shot(p));
            }
            case "text" -> {
                s.textDue = 1;
                s.minute = Schedule.AFTER_SCHOOL + 45;
            }
            default -> Kokuhaku.LOG.info("DIG dev: KOKUHAKU_DIG=ask|late|follow|caught|locker|gate|wrong|text");
        }
    }

    private static void shot(ServerPlayerEntity p) {
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.empty());
    }

    /** Puts you behind a girl on her way home, then keeps you there: well back, or right on her heels. */
    private static void devFollow(ServerPlayerEntity p, RunState s, boolean close, int tries) {
        if (tries == 0) {
            s.minute = 17 * 60 + 25;
            followedOn.clear();
            for (int i = 0; i < 25; i++) RunManager.hurryMinute(p.server, s);
        }
        StudentEntity pick = null;
        for (StudentEntity e : RunManager.studentsOf(p.server)) {
            if (e.getSkin() < Roster.GIRLS && e.hasRoute() && e.routeKey().startsWith("home") && e.distanceLeft() > 60) {
                pick = e;
                break;
            }
        }
        if (pick == null) {
            if (tries < 20) RunManager.later(40, () -> devFollow(p, s, close, tries + 1));
            else Kokuhaku.LOG.info("DIG dev: nobody walking home");
            return;
        }
        StudentEntity her = pick;
        Kokuhaku.LOG.info("DIG dev: following {} home, {} left", Roster.get(her.getSkin()).firstName(), (int) her.distanceLeft());
        Vec3d dir = her.waypoint() == null ? new Vec3d(1, 0, 0) : her.waypoint().subtract(her.getPos()).multiply(1, 0, 1);
        if (dir.lengthSquared() < 0.01) dir = new Vec3d(1, 0, 0);
        Vec3d at = her.getPos().subtract(dir.normalize().multiply(8));
        trail.clear();
        p.teleport(p.getServerWorld(), at.x, her.getY(), at.z, p.getYaw(), 0f);
        p.setSneaking(true);
        RunManager.later(5, () -> devKeepUp(p, s, her, close, -1));
    }

    private static final java.util.ArrayDeque<Vec3d> trail = new java.util.ArrayDeque<>();

    private static void devKeepUp(ServerPlayerEntity p, RunState s, StudentEntity her, boolean close, int step) {
        Tail t = tails.get(p.getUuid());
        Vec3d look = her.getEyePos().subtract(p.getEyePos());
        float yaw = (float) (Math.toDegrees(Math.atan2(look.z, look.x)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
        if (t == null && step >= 0) {
            Kokuhaku.LOG.info("DIG dev: the tail is over after {} steps", step);
            RunManager.later(15, () -> shot(p));
            return;
        }
        if (t == null) {
            // Not following yet: face her, crouch, and try again in a moment.
            p.teleport(p.getServerWorld(), p.getX(), p.getY(), p.getZ(), yaw, pitch);
            p.setSneaking(true);
            startIfSneaking(p, s, List.of(her));
            if (!tails.containsKey(p.getUuid())) {
                Kokuhaku.LOG.info("DIG dev: not started ({} away, route {}, sees {}, sneaking {})", (int) her.distanceTo(p), her.routeKey(), p.canSee(her), p.isSneaking());
                if (step > -12) RunManager.later(5, () -> devKeepUp(p, s, her, close, step - 1));
                return;
            }
            RunManager.later(5, () -> devKeepUp(p, s, her, close, 0));
            return;
        }
        // Walk where she walked: well back on the safe run, right on her heels on the other.
        double want = close ? 2.5 : SEEN_CROUCHED + 3;
        trail.addFirst(her.getPos());
        Vec3d to = null;
        for (Vec3d v : trail) {
            if (v.distanceTo(her.getPos()) >= want) {
                to = v;
                break;
            }
        }
        while (trail.size() > 200) trail.removeLast();
        if (to != null) p.teleport(p.getServerWorld(), to.x, to.y, to.z, yaw, pitch);
        else p.teleport(p.getServerWorld(), p.getX(), p.getY(), p.getZ(), yaw, pitch);
        if (step == 40) shot(p);
        RunManager.later(5, () -> devKeepUp(p, s, her, close, step + 1));
    }
}
