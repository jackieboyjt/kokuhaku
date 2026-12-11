package com.kokuhaku.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** What people are saying by now. The school notices what's happening, and it notices what you did. */
final class Rumours {
    private static final float CHANCE = 0.35f;
    private static final int FIRST_DAY = 3;
    private static final Random RANDOM = new Random();

    private static final List<List<String>> BY_WEEK = List.of(
            List.of(),
            List.of("Some parents have started keeping their kids at home.", "The teachers keep having meetings. Nobody says what about.",
                    "The PTA sent a letter home. My dad read it twice and put it in the drawer.", "Somebody wrote something on the shoe lockers. The caretaker scrubbed it off before anyone could read it."),
            List.of("My mum picks me up now. She won't tell me why.", "Half the class sits with their backs to the wall these days.",
                    "There's a police car parked by the konbini every night now.", "Nobody's signed up for cleaning duty on the top floor. Nobody."),
            List.of("Nobody walks home alone any more. Nobody talks about it either.", "The caretaker's put new locks on everything. They don't seem to help.",
                    "The class chat's gone quiet. Everyone's reading, nobody's typing.", "At registration they just skip the gaps now. Nobody looks up."),
            List.of("I think we all know it isn't over.", "I've stopped counting the empty desks.",
                    "My little brother asked if I'm going to die. I said don't be stupid. I didn't sleep.", "Someone's left a paper crane on every empty desk. Nobody saw who."));

    private Rumours() {
    }

    /** Something to add after a hello, or nothing. */
    static String line(RunState s) {
        if (!s.devoted && !Living.active(s) && LunchScene.missed(s) >= LunchScene.MISSED_FROM && RANDOM.nextBoolean()) return " We saved you a seat at lunch. You never came.";
        if (s.devoted || Living.active(s) || s.day < FIRST_DAY || RANDOM.nextFloat() > CHANCE) return "";
        List<String> open = new ArrayList<>(BY_WEEK.get(Schedule.stage(s.day, BY_WEEK.size())));
        for (int g : s.accused) {
            if (s.caught.contains(g) || s.dead.contains(g)) continue;
            String name = Roster.get(g).firstName();
            open.add("Everyone knows you named " + name + ". She eats lunch by herself now.");
            open.add("Did you really say it to " + name + "'s face? In front of everyone?");
        }
        if (!s.dead.isEmpty()) {
            String last = null;
            for (int d : s.dead) last = Roster.get(d).firstName();
            open.add("They've moved " + last + "'s desk to the back. Nobody will sit near it.");
            open.add(last + "'s shoes are still in the locker. Nobody wants to be the one to move them.");
            open.add("Someone keeps leaving milk tea on " + last + "'s desk. Every morning. Nobody owns up to it.");
            if (s.dead.size() > 1) open.add("That's " + s.dead.size() + " now. The teachers have stopped saying the names.");
        }
        return open.isEmpty() ? "" : " " + open.get(RANDOM.nextInt(open.size()));
    }
}
