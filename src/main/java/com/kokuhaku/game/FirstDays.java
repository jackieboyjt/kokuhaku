package com.kokuhaku.game;

import net.minecraft.server.MinecraftServer;

/**
 * The first few days, Haruto texts you what anyone would: that the note's real, that it's what people say that
 * adds up, that the rest can wait, and what to do if you ever know. Nobody explains the game. A friend tells you
 * what he'd do. And the week it starts, he tells you not to let anyone walk home alone.
 */
final class FirstDays {
    private static final String FROM = "Haruto";
    private static final int EVENING = 19 * 60 + 30;

    private FirstDays() {
    }

    static void minute(MinecraftServer server, RunState s) {
        if (!s.started || s.devoted || Living.active(s) || Kept.on(s) || Accomplice.active() || s.day > Jealousy.FIRST_NIGHT) return;
        int m = s.minute;
        String text = null;
        if (s.day == 1 && m == Schedule.AFTER_SCHOOL + 15) {
            text = s.found.contains(0) ? "that note in your locker. don't laugh it off. someone in our class wrote it and they meant it"
                    : "check your shoe locker before you go home. there's something in it, i saw the corner sticking out";
        } else if (s.day == 1 && m == Schedule.AFTER_SCHOOL + 18) {
            text = "if it was me i'd keep anything weird. who said what, where people go after school. it adds up";
        } else if (s.day == 2 && m == EVENING) {
            text = "honestly forget clubs and the job and all that for now. just talk to people. lunch is when everyone actually talks";
        } else if (s.day == 3 && m == EVENING) {
            text = "and if you ever work out who it is, don't put it in the group chat. go up and say it to her face. only when you're sure tho";
        } else if (s.day == Jealousy.FIRST_NIGHT && m == Schedule.AFTER_SCHOOL + 5) {
            text = "my mum says nobody's to walk home on their own this week. if one of the girls is going your way, go with her";
        }
        if (text != null) Phone.text(server, s, FROM, text);
    }
}
