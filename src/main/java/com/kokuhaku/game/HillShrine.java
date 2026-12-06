package com.kokuhaku.game;

import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
import com.kokuhaku.world.terrain.ChinetsuTerrain;
import com.kokuhaku.world.terrain.LandShape;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LanternBlock;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The shrine gates on the hilltops: a red torii, two stone lanterns, a gravel way through, and nobody. People climb
 * up to them with a wish. Somebody has.
 */
final class HillShrine extends Zones.Zone {
    /** How near the gate counts as being at the shrine. */
    private static final double NEAR = 16, ABOVE = 10;
    private static final int BLUE_TICKS = 200;
    /** Gates found, by chunk: where the middle of the way through is, or nowhere. */
    private static final Map<Long, BlockPos> gates = new HashMap<>();
    private static final BlockPos NONE = BlockPos.ORIGIN;

    HillShrine() {
        super("shrine");
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        if (!Zones.wild(p, 25)) return false;
        BlockPos gate = gate(p);
        v.anchor = gate;
        return gate != null;
    }

    /** The gate near you, if there is one: only chunks whose dice said they might have one are looked at, once each. */
    private static BlockPos gate(ServerPlayerEntity p) {
        ServerWorld world = p.getServerWorld();
        ChunkPos here = p.getChunkPos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int cx = here.x + dx, cz = here.z + dz;
                if (!ChinetsuTerrain.mayHaveShrine(cx, cz)) continue;
                BlockPos gate = gates.computeIfAbsent(ChunkPos.toLong(cx, cz), k -> find(world, cx, cz));
                if (gate == NONE) continue;
                double x = gate.getX() + 0.5 - p.getX(), z = gate.getZ() + 0.5 - p.getZ();
                if (x * x + z * z < NEAR * NEAR && Math.abs(gate.getY() - p.getY()) < ABOVE) return gate;
            }
        }
        return null;
    }

    /** Whether the chunk's middle really has a gate: the black lintel on top and red under it, with the way through clear. */
    private static BlockPos find(ServerWorld world, int cx, int cz) {
        int x = (cx << 4) + 8, z = (cz << 4) + 8;
        int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
        BlockPos lintel = new BlockPos(x, top - 1, z);
        if (!world.getBlockState(lintel).isOf(Blocks.BLACKSTONE) || !world.getBlockState(lintel.down()).isOf(Blocks.RED_CONCRETE)) return NONE;
        return lintel.down(5);
    }

    /** Which way the way through the gate runs: along x if the posts stand either side of it in z. */
    private static boolean alongX(ServerWorld world, BlockPos gate) {
        return world.getBlockState(gate.south(2)).isOf(Blocks.RED_CONCRETE);
    }

    @Override
    void events(Ctx c, List<Event> out) {
        out.add(new Event("bell", 5, HillShrine::bell));
        if (c.dark()) out.add(new Event("lanterns", 4, HillShrine::lanterns));
        out.add(new Event("waiting", c.dusk() ? 3 : 1, HillShrine::waiting));
        if (!c.seen(Zones.EMA) && c.s().day >= 2) out.add(new Event("ema", 4, HillShrine::ema));
        if (!c.seen(Zones.OFFERING)) out.add(new Event("offering", 3, HillShrine::offering));
    }

    /** A bell, from the gate. There's no bell at this shrine. */
    private static void bell(Ctx c) {
        BlockPos gate = c.v().anchor;
        if (gate == null) return;
        ServerPlayerEntity p = c.p();
        Zones.sound(c.world(), Vec3d.ofCenter(gate.up(4)), SoundEvents.BLOCK_BELL_USE, 0.7f, 0.7f);
        RunManager.later(45, () -> Zones.sound(c.world(), Vec3d.ofCenter(gate.up(4)), SoundEvents.BLOCK_BELL_RESONATE, 0.4f, 0.7f));
        RunManager.later(70, () -> Zones.murmur(p, Zones.pick("A bell rings, once, from the gate. There's no bell at this shrine.",
                "A bell, from the gate, as if someone had come to pray. There's no bell. There's nobody.")));
    }

    /** The lanterns either side of the way burn blue for a moment. */
    private static void lanterns(Ctx c) {
        BlockPos gate = c.v().anchor;
        if (gate == null) return;
        ServerWorld world = c.world();
        List<BlockPos> lit = new ArrayList<>();
        for (BlockPos at : BlockPos.iterate(gate.add(-4, 0, -4), gate.add(4, 2, 4))) {
            if (world.getBlockState(at).isOf(Blocks.LANTERN)) lit.add(at.toImmutable());
        }
        if (lit.isEmpty()) return;
        for (BlockPos at : lit) world.setBlockState(at, Blocks.SOUL_LANTERN.getDefaultState().with(LanternBlock.HANGING, world.getBlockState(at).get(LanternBlock.HANGING)));
        Zones.sound(world, Vec3d.ofCenter(gate), SoundEvents.BLOCK_CANDLE_EXTINGUISH, 0.6f, 0.6f);
        Zones.murmur(c.p(), "The lanterns either side of the gate burn blue, just for a moment.");
        RunManager.later(BLUE_TICKS, () -> {
            for (BlockPos at : lit) {
                BlockState now = world.getBlockState(at);
                if (now.isOf(Blocks.SOUL_LANTERN)) world.setBlockState(at, Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, now.get(LanternBlock.HANGING)));
            }
        });
    }

    /** Somebody under the gate, as you come up to it, looking at you. */
    private static void waiting(Ctx c) {
        BlockPos gate = c.v().anchor;
        if (gate == null || c.p().getPos().squaredDistanceTo(Vec3d.ofBottomCenter(gate)) < 14 * 14) return;
        Zones.figure(c, Vec3d.ofBottomCenter(gate), Zones.FACING, "She waited for you under the shrine gate on the hill.");
    }

    /** A prayer plaque on a red string, hung from the gate's crossbar. Your name's on it. */
    private static void ema(Ctx c) {
        BlockPos gate = c.v().anchor;
        if (gate == null) return;
        ServerWorld world = c.world();
        float yaw = alongX(world, gate) ? 90f : 0f;
        List<Entity> props = new ArrayList<>();
        props.add(Zones.prop(world, Vec3d.ofBottomCenter(gate).add(0, 2.35, 0), "minecraft:oak_hanging_sign", 0.7f, false, yaw));
        Zones.murmur(c.p(), "Something's hanging from the gate on a red string.");
        String trace = c.s().devoted ? null : Zones.trace(c.s());
        Zones.leaveFind(c, gate, 3.2, Zones.EMA, props, (p, s) -> {
            Shadow.saw(s, "She climbed to the shrine on the hill and hung up a wish with your name on it.");
            String text = "An ema: a little wooden plaque, the kind you buy at a shrine and hang up with a wish on it. Somebody carried this one all the way up here. On the front, your name, in a careful round hand, written over and over round the edge. On the back, the wish: \"Let him look at me. Let him only ever look at me.\"";
            if (trace == null) Talk.say(p, "An ema", text, Talk.leave("Leave it for the gods."));
            else Talk.say(p, "An ema", text,
                    Talk.option("Take it down.", q -> Zones.keep(q, s, "An ema from the shrine gate on the hill: your name round the edge, and on the back her wish that you'd only ever look at her. Tied up in its string: " + trace + ".", true)),
                    Talk.leave("Leave it for the gods."));
        });
    }

    /** Set out under the gate, the way you leave things for the gods: lunch, for you. */
    private static void offering(Ctx c) {
        BlockPos gate = c.v().anchor;
        if (gate == null) return;
        ServerWorld world = c.world();
        Vec3d at = Vec3d.ofBottomCenter(gate);
        List<Entity> props = new ArrayList<>();
        props.add(Zones.prop(world, at.add(-0.15, 0, 0), "minecraft:bread", 0.32f, true, 20f));
        props.add(Zones.prop(world, at.add(0.2, 0, 0.1), "minecraft:paper", 0.26f, true, -10f));
        props.add(Zones.prop(world, at.add(0.05, 0, -0.25), "minecraft:white_tulip", 0.3f, true, 70f));
        Zones.leaveFind(c, gate, 2.2, Zones.OFFERING, props, (p, s) -> {
            int slot = Math.max(0, s.party.indexOf(p.getUuid()));
            Talk.say(p, "Under the gate", "Set out on the gravel, the way people leave things for the gods: rice balls in a cloth, a flask of tea that's still warm, a white flower and a card. On the card: \"For you. It's a long way up. You'll be hungry.\"",
                    Talk.option("Eat.", q -> {
                        s.food[slot] = 1000;
                        s.water[slot] = Math.min(1000, s.water[slot] + 500);
                        s.longed(1);
                        s.markDirty();
                        Shadow.saw(s, "She left you lunch at the shrine on the hill, and watched you eat every bit of it.");
                        RunManager.later(60, () -> Zones.murmur(q, "It's exactly how you like it. You've never told anyone how you like it."));
                    }),
                    Talk.option("Leave it for the gods.", q -> {
                        s.longed(-1);
                        s.markDirty();
                        Shadow.saw(s, "She left you lunch at the shrine on the hill. You didn't touch it.");
                        RunManager.later(60, () -> Zones.murmur(q, "Behind you, very faintly, somebody sighs."));
                    }));
        });
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        LandShape land = Zones.land(world);
        if (land == null) return null;
        int mx = -635 >> 4, mz = -65 >> 4;
        // Nearest chunk first whose dice say yes and whose ground could hold a gate; then go and look.
        for (int r = 2; r < 60; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int cx = mx + dx, cz = mz + dz;
                    if (!ChinetsuTerrain.mayHaveShrine(cx, cz)) continue;
                    int x = (cx << 4) + 8, z = (cz << 4) + 8;
                    double d = TownMask.current().distance(x, z);
                    int top = land.top(x, z);
                    if (d < 30 || d > 300 || top < 30 || top > 120 || land.field(x, z) != null) continue;
                    world.getChunk(cx, cz);
                    BlockPos gate = find(world, cx, cz);
                    if (gate == NONE) continue;
                    gates.put(ChunkPos.toLong(cx, cz), gate);
                    // A little way down the gravel from it, looking up.
                    return alongX(world, gate) ? gate.add(-12, 0, 0).withY(Zones.ground(world, gate.getX() - 11.5, gate.getZ() + 0.5))
                            : gate.add(0, 0, -12).withY(Zones.ground(world, gate.getX() + 0.5, gate.getZ() - 11.5));
                }
            }
        }
        return null;
    }

    @Override
    int devMinute() {
        return Schedule.EVENING + 90;
    }
}
