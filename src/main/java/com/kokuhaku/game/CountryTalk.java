package com.kokuhaku.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * What the people out in the hamlets say when you stop them. Mostly the weather and the work. Now and then, from
 * the second day, somebody mentions a girl from the town who walks the lanes after dark. Nobody knows who she is,
 * and nobody says anything that would tell you.
 */
final class CountryTalk {
    private static final Random RANDOM = new Random();
    /** Out of ten: how likely the talk turns to her, in the day and once it's getting dark. */
    private static final int HER_BY_DAY = 2, HER_AFTER_DARK = 5, HER_FROM_DAY = 2;

    private CountryTalk() {
    }

    private static final Map<String, String[]> DAY = Map.ofEntries(
            Map.entry("farmer", new String[]{
                    "Rice wants water at its feet and sun on its back. Same as me, really.",
                    "You're a long way from the school. The bus stops at the end of the lane, when it comes.",
                    "Mind the banks. They look firmer than they are.",
                    "The little fields get done by hand. The machine won't go down the steps.",
                    "Morning. Or is it afternoon. Out here it's mostly just the day."}),
            Map.entry("wife", new String[]{
                    "Leeks, mostly. And daikon, when the boar leave us any.",
                    "You look peaky. There's tea up at the house if you want it. No? Suit yourself.",
                    "He'll be out there till it's dark. He always is.",
                    "If you're after the shop, there isn't one. There's the machine by the bus stop."}),
            Map.entry("granny", new String[]{
                    "Sit, if you like. The boards are warm this time of day.",
                    "I've watched these fields for sixty years. They don't change. People do.",
                    "My grandson went to your school. He writes. Not often.",
                    "The persimmons are for the crows. I gave up arguing with them years ago.",
                    "You've got the look of someone who isn't sleeping. Have a sweet."}),
            Map.entry("watcher", new String[]{
                    "The bus is every two hours. Or every three. It isn't fussy.",
                    "Jizo-san looks after travellers. It wouldn't hurt to say hello on your way past.",
                    "There used to be eight families on this lane. Now there's us.",
                    "I sit here because it's somewhere to sit. Don't read anything into it."}),
            Map.entry("keeper", new String[]{
                    "It's a small shrine. The god's not fussy either. Wash your hands, if you're going up to the hall.",
                    "Leaves every day, all year round. You'd think the trees would run out.",
                    "People come up here to ask for things. Exams, mostly. Mostly they pass. I don't say it's the god.",
                    "Mind the steps going down. Everyone's careful coming up."}),
            Map.entry("priest", new String[]{
                    "Good morning. Or afternoon. Up here they run into each other.",
                    "The gravel's raked so you notice when someone's walked on it. That's the idea, anyway.",
                    "The bell goes at six. If you're down in the paddies you'll hear it.",
                    "Visiting someone? The older graves are along the back. Mind the steps."}),
            Map.entry("mourner", new String[]{
                    "My husband. Forty-one years, and then he went first, the way he did everything.",
                    "You clean the stone, you change the water, you tell them the news. There isn't much news.",
                    "You're young to be up here. Go on, don't let me keep you."}),
            Map.entry("boatman", new String[]{
                    "Out before it's light, back by eight. The fish don't keep hours, but the co-op does.",
                    "Squid, mostly, this time of year.",
                    "Don't lean on the boat. It's not mine, it's the bank's.",
                    "Gulls know when we're coming in before we do."}),
            Map.entry("netman", new String[]{
                    "A net's mostly holes. The trick's keeping them the right size.",
                    "You'll want to be off the beach by dark. The tide comes up quicker than it looks.",
                    "Pass me that. No, the other one. Never mind."}),
            Map.entry("walker", new String[]{
                    "The tobacco shop opens when she feels like it.",
                    "Town folk come down here for the quiet. Then they complain about the quiet.",
                    "I don't go out on the boat now. My knees went before the boat did."}),
            Map.entry("guest", new String[]{
                    "Second night. The water's meant to be good for the nerves. Mine haven't noticed yet.",
                    "They lock the bath at eleven. I've been told twice, so I expect I'll be told again.",
                    "You're not staying here? Then you've a long walk back. The last train's not as late as you'd think.",
                    "The manju are better at the shop by the bridge. Don't tell the inn."}),
            Map.entry("innkeeper", new String[]{
                    "Evening. If you're after a room we've one left, on the river side. It's noisy. People like it.",
                    "Sweep it in the morning, sweep it at night. The steam brings the leaves down.",
                    "Dinner's at seven. Bath until eleven. After that the town goes to bed, and so should you."}),
            Map.entry("shopwoman", new String[]{
                    "Onsen manju, ten to a box. They keep three days. They won't last one.",
                    "Everyone buys the same thing. I stopped putting the other things out.",
                    "The eggs are boiled in the spring up top. They taste of it. That's the point."}),
            Map.entry("lkeeper", new String[]{
                    "The light's been automatic since before you were born. I still go up of an evening. Somebody ought to.",
                    "Cabbages, mostly. The wind takes everything else.",
                    "You can see the whole coast from the gallery. Your town, the shrine, all of it. I don't let people up."}),
            Map.entry("miko", new String[]{
                    "Please don't climb on the foxes.",
                    "We sweep it every day and the cedars drop it all again by evening. That's the job.",
                    "If you've a wish, the box is there. If it comes true, people bring a little torii. You'll have seen them."}));

    /** About her. Nobody's sure who she is, and nobody says anything that would narrow it down. */
    private static final Map<String, String[]> HER = Map.ofEntries(
            Map.entry("farmer", new String[]{
                    "There's a girl comes down this lane some nights. From the town, by the look of her. No torch. Doesn't seem to need one.",
                    "Saw someone stood out in the far field last week, after dark. Thought it was a scarecrow. We haven't got a scarecrow."}),
            Map.entry("wife", new String[]{
                    "The dog barks at the lane at night. Always about the same time. I've stopped getting up to look.",
                    "A girl from the town asked me which house the new student was in. I said I didn't know. She thanked me as if I'd told her."}),
            Map.entry("granny", new String[]{
                    "There's a girl walks the lanes after dark. Not a farm girl. Town shoes. She stops at the gate and looks in, and then goes on.",
                    "When I was little they said you mustn't answer anyone who calls your name from the paddies at night. I'd forgotten that, until this week."}),
            Map.entry("watcher", new String[]{
                    "Somebody's been walking this lane at night. A girl, from the town. I don't know her and I don't want to.",
                    "She stops at the Jizo on her way past. Not to pray. Just stands there, like she's waiting for him to say something."}),
            Map.entry("keeper", new String[]{
                    "Someone's been hanging ema up here with no wish on them. Just a name, over and over. I burn them. More come.",
                    "Somebody comes up the steps at night. I hear them on the gravel. When I open the door there's nobody, and the bell rope's swinging."}),
            Map.entry("priest", new String[]{
                    "A girl from the town comes up here at night and walks the rows. She doesn't stop at any one grave. As if she's choosing.",
                    "Someone left flowers on the step of the hall last week. Not for anyone. Just there, at the door, where I'd have to step over them."}),
            Map.entry("mourner", new String[]{
                    "There are fresh flowers on a grave along there every morning. Nobody's been buried in that row for years. I asked the priest. He changed the subject."}),
            Map.entry("boatman", new String[]{
                    "There's a girl comes down to the end of the jetty at night. Stands by the light. When the beam comes round she's looking at the town, not the sea.",
                    "My lad says a girl from your school was asking about the boats. Whether we lock them. We don't, as it happens."}),
            Map.entry("netman", new String[]{
                    "Somebody was out on the rocks by the torii last night. A girl, no coat. There's no way out there at that tide.",
                    "The cats won't go down the jetty after dark any more. Cats know things."}),
            Map.entry("walker", new String[]{
                    "I walk the lanes in the morning because I don't walk them at night. Not now.",
                    "There's a girl from the town walks the shore path after dark. If you're on it too, she'll wait for you to pass. She'll wait as long as it takes."}),
            Map.entry("guest", new String[]{
                    "There's a girl comes up on the last train. Every night we've been here. No bag. Walks up the street, looks in at the inns, and goes back down for the first one in the morning.",
                    "My wife says the girl off the last train was in the bath last night. On her own, at midnight. They lock it at eleven.",
                    "The girl from the last train asked the shop which inn the student from town was staying at. As if one would be."}),
            Map.entry("innkeeper", new String[]{
                    "A girl from the town comes up on the last train some nights. Never takes a room. Sits on the bridge till the first train down.",
                    "Someone asked after you. I didn't say. I don't know you, so it was easy."}),
            Map.entry("shopwoman", new String[]{
                    "The girl off the last train buys one manju. Always one. Then she stands on the bridge and doesn't eat it."}),
            Map.entry("lkeeper", new String[]{
                    "Somebody stands on the point at night, at the edge, where the bench is. I've watched from the gallery. She doesn't look at the sea. She looks back along the coast.",
                    "A girl came up the path last week and asked if the light could be turned to shine on the town. I said it doesn't work like that. She said that was a shame."}),
            Map.entry("miko", new String[]{
                    "Somebody's been leaving little torii with no names on them. A lot of them. All at once.",
                    "A girl from the town comes up the gates at dusk. I've never seen her come back down."}));

    /** The old man at the end of the lane, at night. */
    private static final String[] WATCHING = {
            "Go home. I'm only keeping an eye on the lane.",
            "She comes past about now. Not every night. I like to know when she has.",
            "Don't stand in the light. She can see you better than you can see her.",
            "Who? A girl. From the town. I don't know her name, and I've no wish to.",
            "I'll go in when she's been. Or when it's light. Whichever comes first."};

    private static final String[] REPLIES = {"Right.", "Thanks.", "I'll let you get on.", "...", "Take care."};

    static String line(String who, RunState s, int minute, CountryPlaces.Act doing) {
        if (doing == CountryPlaces.Act.WATCH) return WATCHING[RANDOM.nextInt(WATCHING.length)];
        boolean dark = minute >= 17 * 60 + 30 || minute < 5 * 60;
        String[] her = HER.get(who);
        if (her != null && s.day >= HER_FROM_DAY && RANDOM.nextInt(10) < (dark ? HER_AFTER_DARK : HER_BY_DAY)) return her[RANDOM.nextInt(her.length)];
        List<String> lines = new ArrayList<>(List.of(DAY.getOrDefault(who, new String[]{"Afternoon."})));
        if (dark) lines.add("Getting on. You'll want to be home before it's properly dark.");
        if (Schedule.isSnowDay(s.day)) lines.add("Snow, this early. The old ones say that's a bad sign. The old ones say most things are.");
        return lines.get(RANDOM.nextInt(lines.size()));
    }

    static String reply() {
        return REPLIES[RANDOM.nextInt(REPLIES.length)];
    }

    /** Right-clicking one of the animals. */
    static String animal(CountryPlaces.Kind kind, boolean dark) {
        return switch (kind) {
            case CAT -> dark ? pick("Its eyes follow you, and then something past you, down the lane.", "It doesn't move. It's watching the dark the way cats do, as if something's in it.")
                    : pick("It lets you scratch behind its ears, then looks away as if you weren't there.", "It purrs, briefly, and goes back to sleep.", "It yawns at you.");
            case DOG -> dark ? pick("It won't look at you. It's watching the end of the lane, and its hackles are up.", "It whines, low, and leans against your leg.")
                    : pick("It wags at you, then goes back to watching the lane.", "It sniffs your hand very thoroughly and seems satisfied.");
            case FOX -> "";
            default -> "";
        };
    }

    private static String pick(String... lines) {
        return lines[RANDOM.nextInt(lines.length)];
    }
}
