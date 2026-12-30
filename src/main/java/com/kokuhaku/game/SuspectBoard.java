package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.ModBlocks;
import com.kokuhaku.block.SuspectBoardBlock;
import com.kokuhaku.game.Mystery.Clue;
import com.kokuhaku.game.Mystery.Kind;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.game.Traits.Phrased;
import com.kokuhaku.net.Net;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A corkboard on your bedroom wall: every girl it could be, and what you've
 * found out pinned up beside them. It only ever says what you could say
 * yourself. A clue is linked to a girl when you can see it's true of her (her
 * hair, her class), or once you've found out her club and street; never because
 * the game knows. Nobody is crossed off but by you.
 */
public final class SuspectBoard {
    /** How a pinned note stands with a girl. */
    public static final int NONE = 0, FITS = 1, DOESNT = 2, UNKNOWN = 3, NAMED = 4;
    /** What sort of note it is: something someone noticed, something left lying about, something said about one girl. */
    public static final int NOTICED = 0, FOUND = 1, SAID = 2;
    /** "One letter: K." on the back of her photo; "first initial: K." is the older wording. */
    private static final Pattern INITIAL = Pattern.compile("(?:first initial|one letter): (\\p{L})\\.");

    /** Homes whose board is up this session. */
    private static final Set<Integer> hung = new HashSet<>();
    private static MinecraftServer server;

    private SuspectBoard() {
    }

    /** Every few seconds: a board on the wall of each player's bedroom, once it's loaded. */
    static void tick(RunState s, List<ServerPlayerEntity> living, int ticks) {
        if (ticks % 100 != 37) return;
        Town town = RunManager.town();
        if (town == null || s.homes == null) return;
        for (ServerPlayerEntity p : living) {
            if (p.server != server) {
                server = p.server;
                hung.clear();
            }
            Town.Home home = ownHome(s, p, town);
            if (home == null || hung.contains(home.index())) continue;
            ServerWorld world = p.server.getOverworld();
            if (!world.isChunkLoaded(home.bedHead().getX() >> 4, home.bedHead().getZ() >> 4)) continue;
            hung.add(home.index());
            if (find(world, home) == null) hang(world, home);
        }
    }

    /** Your own bedroom, wherever you're sleeping tonight. */
    static Town.Home ownHome(RunState s, ServerPlayerEntity p, Town town) {
        int slot = s.party.indexOf(p.getUuid());
        if (slot < 0 || Roster.TOTAL + slot >= s.homes.length) return null;
        Town.Home home = town.homes.get(s.homes[Roster.TOTAL + slot]);
        return home == null || home.index() < 0 ? null : home;
    }

    /** The board's left half in this room, if it's up. */
    public static BlockPos find(ServerWorld world, Town.Home home) {
        int x0 = Math.min(home.a().getX(), home.b().getX()), x1 = Math.max(home.a().getX(), home.b().getX());
        int z0 = Math.min(home.a().getZ(), home.b().getZ()), z1 = Math.max(home.a().getZ(), home.b().getZ());
        int y = home.a().getY();
        for (BlockPos at : BlockPos.iterate(x0 - 1, y, z0 - 1, x1 + 1, y + 2, z1 + 1)) {
            BlockState st = world.getBlockState(at);
            if (st.isOf(ModBlocks.SUSPECT_BOARD) && !st.get(SuspectBoardBlock.RIGHT)) return at.toImmutable();
        }
        return null;
    }

    /**
     * Two cells side by side against a solid wall, at eye height: away from the door
     * and the switch, not over the bed, with room to stand in front.
     */
    private static void hang(ServerWorld world, Town.Home home) {
        int x0 = Math.min(home.a().getX(), home.b().getX()), x1 = Math.max(home.a().getX(), home.b().getX());
        int z0 = Math.min(home.a().getZ(), home.b().getZ()), z1 = Math.max(home.a().getZ(), home.b().getZ());
        int y = home.a().getY();
        BlockPos best = null;
        Direction bestFacing = null;
        int bestScore = Integer.MIN_VALUE;
        // What the room's walls are made of, most of the way round: a wardrobe or a shelf in the wall line isn't wall.
        java.util.Map<Block, Integer> walls = new java.util.HashMap<>();
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                if (x >= x0 && x <= x1 && z >= z0 && z <= z1) continue;
                BlockPos at = new BlockPos(x, y + 1, z);
                if (world.getBlockState(at).isSolidBlock(world, at)) walls.merge(world.getBlockState(at).getBlock(), 1, Integer::sum);
            }
        }
        Block wallBlock = walls.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).map(java.util.Map.Entry::getKey).orElse(null);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (x != x0 && x != x1 && z != z0 && z != z1) continue;
                for (Direction wall : Direction.Type.HORIZONTAL) {
                    Direction facing = wall.getOpposite();
                    BlockPos right = new BlockPos(x, y + 1, z), left = right.offset(facing.rotateYClockwise());
                    // Only on the room's own walls, looking in.
                    if (home.containsBlock(right.offset(wall)) || !home.containsBlock(left) || !fits(world, right, wall) || !fits(world, left, wall)) continue;
                    int score = 0;
                    for (BlockPos cell : new BlockPos[]{right, left}) {
                        for (int up = 0; up <= 1; up++) {
                            Block back = world.getBlockState(cell.offset(wall).up(up)).getBlock();
                            if (back == wallBlock) score += 8;
                            else if (!net.minecraft.registry.Registries.BLOCK.getId(back).getNamespace().equals("minecraft")) score -= 40;
                        }
                    }
                    // Somewhere to stand and look at it.
                    if (world.getBlockState(right.down().offset(facing)).isAir()) score += 6;
                    if (world.getBlockState(left.down().offset(facing)).isAir()) score += 6;
                    for (BlockPos cell : new BlockPos[]{right, left}) {
                        for (int k = -2; k <= 2; k++) {
                            BlockPos along = cell.offset(facing.rotateYClockwise(), k);
                            for (int up = -1; up <= 1; up++) {
                                BlockState there = world.getBlockState(along.offset(wall).up(up));
                                if (there.getBlock() instanceof DoorBlock) score -= 20;
                                if (world.getBlockState(along.up(up)).isOf(com.kokuhaku.block.LightBlocks.LIGHT_SWITCH)) score -= 12;
                            }
                        }
                        if (Math.abs(cell.getX() - home.bedHead().getX()) + Math.abs(cell.getZ() - home.bedHead().getZ()) <= 1) score -= 30;
                        if (Math.abs(cell.getX() - home.bedFoot().getX()) + Math.abs(cell.getZ() - home.bedFoot().getZ()) <= 0) score -= 10;
                    }
                    if (score > bestScore) {
                        bestScore = score;
                        best = right;
                        bestFacing = facing;
                    }
                }
            }
        }
        if (best == null) {
            Kokuhaku.LOG.info("Suspect board: no wall for it in home {}", home.index());
            return;
        }
        BlockState state = ModBlocks.SUSPECT_BOARD.getDefaultState().with(SuspectBoardBlock.FACING, bestFacing);
        world.setBlockState(best, state.with(SuspectBoardBlock.RIGHT, true), Block.NOTIFY_LISTENERS);
        world.setBlockState(best.offset(bestFacing.rotateYClockwise()), state.with(SuspectBoardBlock.RIGHT, false), Block.NOTIFY_LISTENERS);
        Kokuhaku.LOG.info("Suspect board: home {} at {} facing {} (score {}), on {}, the walls are {}", home.index(), best.toShortString(), bestFacing, bestScore,
                net.minecraft.registry.Registries.BLOCK.getId(world.getBlockState(best.offset(bestFacing.getOpposite())).getBlock()),
                wallBlock == null ? "nothing" : net.minecraft.registry.Registries.BLOCK.getId(wallBlock));
    }

    private static boolean fits(ServerWorld world, BlockPos at, Direction wall) {
        BlockPos behind = at.offset(wall);
        BlockState back = world.getBlockState(behind);
        return world.getBlockState(at).isAir() && back.isSolidBlock(world, behind) && !(back.getBlock() instanceof DoorBlock);
    }

    /** Developer testing only: the board in this player's room, put up now if it isn't; its left half, and which way it faces. */
    static BlockPos devHang(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        Town.Home home = ownHome(s, p, town);
        if (home == null) return null;
        ServerWorld world = p.server.getOverworld();
        BlockPos at = find(world, home);
        // Put up afresh, so a change to where it goes shows.
        if (at != null) {
            BlockState was = world.getBlockState(at);
            world.removeBlock(at.offset(was.get(SuspectBoardBlock.FACING).rotateYCounterclockwise()), false);
            world.removeBlock(at, false);
            at = null;
        }
        if (at == null) {
            hang(world, home);
            hung.add(home.index());
            at = find(world, home);
        }
        return at;
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=board or boardearly): stand in front of the board, photograph it,
     * then open it. "board" first fills in a week and a half: clues heard, a club register read, a death, marks.
     */
    static void dev(ServerPlayerEntity p, RunState s, boolean rich) {
        Mystery m = s.mystery();
        if (rich) {
            s.day = 10;
            s.found.add(0);
            for (Clue c : m.clues) {
                if (c.day() <= 10 && (c.kind() == Kind.TRAIT || c.kind() == Kind.HERRING || c.kind() == Kind.ALIBI) && s.found.size() < 7) {
                    s.found.add(c.id());
                    s.foundOn.put(c.id(), Math.max(2, c.day()));
                }
            }
            Student her = Roster.get(s.freeYandere());
            s.notes.add("A hair clip on the floor. " + her.hair().phrase(Math.max(1, s.difficulty.ordinal())));
            s.noteDays.add(4);
            for (int g = 0; g < Roster.girlsFor(s.party.size()); g += 3) s.known.add(g);
            int victim = -1;
            for (int g = 0; g < Roster.girlsFor(s.party.size()); g++) if (!m.isYandere(g) && g != her.id()) victim = victim < 0 && g > 4 ? g : victim;
            if (victim >= 0) {
                s.dead.add(victim);
                s.diedOn[victim] = 7;
            }
            s.dead.add(Roster.GIRLS + 3);
            s.diedOn[Roster.GIRLS + 3] = 9;
            int slot = Math.max(0, s.party.indexOf(p.getUuid()));
            int crossed = 0;
            for (int g = 0; g < Roster.girlsFor(s.party.size()) && crossed < 4; g++) {
                if (m.isYandere(g) || s.dead.contains(g) || g % 2 == 0) continue;
                s.marks[slot * Roster.GIRLS + g] = 3;
                s.markedOn[slot * Roster.GIRLS + g] = 8;
                crossed++;
            }
            s.marks[slot * Roster.GIRLS + (her.id() == 0 ? 2 : 0)] = 1;
            s.markDirty();
        }
        BlockPos left = devHang(p, s);
        if (left == null) return;
        Direction facing = p.server.getOverworld().getBlockState(left).get(SuspectBoardBlock.FACING);
        BlockPos right = left.offset(facing.rotateYCounterclockwise());
        double cx = (left.getX() + right.getX()) / 2.0 + 0.5 + facing.getOffsetX() * 2.3, cz = (left.getZ() + right.getZ()) / 2.0 + 0.5 + facing.getOffsetZ() * 2.3;
        p.teleport(p.getServerWorld(), cx, left.getY() - 1, cz, facing.getOpposite().asRotation(), 8f);
        Kokuhaku.LOG.info("BOARDSHOT stand at {} {} facing {}", cx, cz, facing.getOpposite());
        RunManager.later(60, () -> ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty()));
        RunManager.later(90, () -> open(p, s));
    }

    /** Clicking the board. */
    static boolean use(ServerPlayerEntity p, RunState s, BlockState state) {
        if (!state.isOf(ModBlocks.SUSPECT_BOARD)) return false;
        p.getServerWorld().playSound(null, p.getBlockPos(), SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.PLAYERS, 0.6f, 0.9f);
        open(p, s);
        return true;
    }

    // ------------------------------------------------------------------ what's on it

    /** Every trait a piece of text says, at any difficulty's wording. */
    private static List<Phrased> traitsIn(String text) {
        List<Phrased> out = new ArrayList<>();
        List<Phrased[]> all = List.of(Traits.Hair.values(), Traits.Length.values(), Traits.Glasses.values(),
                Traits.Homeroom.values(), Traits.Club.values(), Traits.District.values());
        for (Phrased[] values : all) {
            for (Phrased v : values) {
                boolean says = false;
                for (int level = 0; level < 4 && !says; level++) says = text.contains(v.phrase(level));
                if (says || saysPlainly(text, v)) out.add(v);
            }
        }
        return out;
    }

    /**
     * The way a thing left lying about says it, rather than the way somebody tells you: "Whoever lost it has red
     * hair.", "It came from 2-B." The same trait, in other words.
     */
    private static boolean saysPlainly(String text, Phrased v) {
        String lower = v.label().toLowerCase();
        if (v instanceof Traits.Hair) return text.contains("Whoever") && text.contains(" has " + lower + " hair.");
        if (v instanceof Traits.Length) return text.contains("Whoever reads this has " + lower + " hair.");
        if (v == Traits.Glasses.YES) return text.contains("Whoever it was wears glasses.");
        if (v instanceof Traits.Homeroom) return text.contains("It came from " + v.label() + ".");
        if (v instanceof Traits.Club) return text.contains("Whoever dropped it is in the " + lower + " club.");
        return false;
    }

    /** Whether what a note says is true of her, as far as you could know. */
    private static int link(RunState s, Mystery m, List<Phrased> said, Character initial, int g) {
        Student girl = Roster.get(g);
        boolean unknown = false;
        for (Phrased v : said) {
            Object hers;
            boolean seen = true;
            if (v instanceof Traits.Hair) hers = girl.hair();
            else if (v instanceof Traits.Length) hers = girl.length();
            else if (v instanceof Traits.Glasses) hers = girl.glasses();
            else if (v instanceof Traits.Homeroom) hers = girl.homeroom();
            else if (v instanceof Traits.Club) {
                hers = m.clubs[g];
                seen = s.known.contains(g);
            } else {
                hers = m.districts[g];
                seen = s.known.contains(g);
            }
            if (!seen) unknown = true;
            else if (!v.equals(hers)) return DOESNT;
        }
        if (initial != null && Character.toUpperCase(girl.firstName().charAt(0)) != Character.toUpperCase(initial)) return DOESNT;
        return unknown ? UNKNOWN : FITS;
    }

    static void open(ServerPlayerEntity p, RunState s) {
        Mystery m = s.mystery();
        int girls = Roster.girlsFor(Math.max(1, s.party.size()));
        int slot = s.party.indexOf(p.getUuid());
        boolean ownBoard = slot >= 0 && slot < Roster.MAX_PARTY && s.status == RunState.Status.PLAYING;
        NbtCompound nbt = new NbtCompound();
        nbt.putBoolean("CanMark", ownBoard);
        nbt.putInt("Guesses", s.guessesLeft);
        nbt.putInt("Day", s.day);
        nbt.putInt("Party", m.yanderes.size());

        NbtList cards = new NbtList();
        for (int g = 0; g < girls; g++) {
            Student girl = Roster.get(g);
            NbtCompound c = new NbtCompound();
            c.putInt("Id", g);
            c.putString("Name", girl.name());
            c.putString("Class", girl.homeroom().label());
            c.putBoolean("Dead", s.dead.contains(g));
            c.putInt("DiedOn", s.diedOn[g]);
            c.putBoolean("Accused", s.accused.contains(g) && !s.caught.contains(g));
            c.putBoolean("Caught", s.caught.contains(g));
            int i = slot * Roster.GIRLS + g;
            boolean has = slot >= 0 && i >= 0 && i < s.marks.length;
            c.putInt("Mark", has ? s.marks[i] : 0);
            c.putString("Memo", has && s.memos[i] != null ? s.memos[i] : "");
            c.putBoolean("Known", s.known.contains(g));
            cards.add(c);
        }
        nbt.put("Girls", cards);

        NbtList notes = new NbtList();
        // What people noticed, and what was said about one girl or another, in the order you came by it.
        for (int id : s.found) {
            if (id < 0 || id >= m.clues.size()) continue;
            Clue c = m.clue(id);
            if (c.kind() == Kind.NOTE) continue;
            int[] links = new int[girls];
            int kind;
            String needs = "";
            if (c.kind() == Kind.TRAIT) {
                List<Phrased> said = traitsIn(c.text());
                if (said.isEmpty()) continue;
                for (int g = 0; g < girls; g++) links[g] = link(s, m, said, null, g);
                kind = NOTICED;
                needs = needs(said);
            } else {
                if (c.about() >= 0 && c.about() < girls) links[c.about()] = NAMED;
                kind = SAID;
            }
            Integer on = s.foundOn.get(id);
            notes.add(note(c.text(), c.witness() >= 0 ? Roster.get(c.witness()).firstName() : "", on != null && on > 0 ? on : c.day(), kind, links, needs));
        }
        // What was left lying about, or heard, that says what she's like.
        for (int n = 0; n < s.notes.size(); n++) {
            String text = s.notes.get(n);
            if (Gossip.isFact(s, text)) continue;
            // Where the girl you followed lives says nothing about her.
            if (text.contains(": you followed ")) continue;
            List<Phrased> said = traitsIn(text);
            Matcher initial = INITIAL.matcher(text);
            Character letter = initial.find() ? initial.group(1).charAt(0) : null;
            if (said.isEmpty() && letter == null) continue;
            int[] links = new int[girls];
            for (int g = 0; g < girls; g++) links[g] = link(s, m, said, letter, g);
            notes.add(note(text, "", n < s.noteDays.size() ? s.noteDays.get(n) : 0, FOUND, links, needs(said)));
        }
        nbt.put("Notes", notes);

        NbtList gone = new NbtList();
        for (int d : s.dead) {
            NbtCompound c = new NbtCompound();
            c.putString("Name", Roster.get(d).firstName());
            c.putInt("Day", s.diedOn[d]);
            c.putBoolean("Female", Roster.get(d).female());
            gone.add(c);
        }
        nbt.put("Gone", gone);

        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeNbt(nbt);
        ServerPlayNetworking.send(p, Net.BOARD, buf);
    }

    /** What you'd have to find out about a girl before this note could tell you anything about her. */
    private static String needs(List<Phrased> said) {
        boolean club = said.stream().anyMatch(v -> v instanceof Traits.Club), street = said.stream().anyMatch(v -> v instanceof Traits.District);
        return club && street ? "club or street" : club ? "club" : street ? "street" : "";
    }

    private static NbtCompound note(String text, String from, int day, int kind, int[] links, String needs) {
        NbtCompound e = new NbtCompound();
        e.putString("Needs", needs);
        e.putString("Text", text);
        e.putString("From", from);
        e.putInt("Day", day);
        e.putInt("Kind", kind);
        e.putIntArray("Links", links);
        return e;
    }
}
