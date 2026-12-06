package com.kokuhaku.game;

import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
import com.kokuhaku.world.terrain.LandShape;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PillarBlock;
import net.minecraft.entity.Entity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.List;

/**
 * The woods on the hills round the valley: cedar, mostly, tall and dark and close together, and quiet enough to
 * hear someone else in them. Of everywhere out here, this is where she's likeliest to come for you.
 */
final class Woods extends Zones.Zone {
    /** Far enough out that it's the woods, not the edge of town; up the hillside, where the cedars are. */
    private static final double FROM_TOWN = 40, THICK = 0.5, STAYING = 0.75;
    private static final int LOWEST = 38, REACH = 8, TRIES = 8, CANOPY = 2, TRUNK_REACH = 12;
    /** The forest north of the mountains is ForestScares' own. */
    private static final int NORTH_FOREST = -1210;

    Woods() {
        super("woods");
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        if (p.getZ() < NORTH_FOREST || p.getBlockY() < LOWEST || !Zones.wild(p, FROM_TOWN)) return false;
        LandShape land = Zones.land(p.getServerWorld());
        if (land.woods(p.getBlockX(), p.getBlockZ(), p.getBlockY()) < THICK) return false;
        // Harder to get into than to stay in: once you're under the trees, a thinner patch of them doesn't count as out.
        if (v.zone == this && land.woods(p.getBlockX(), p.getBlockZ(), p.getBlockY()) > STAYING) return true;
        return canopy(p.getServerWorld(), p.getBlockPos()) >= (v.zone == this ? 1 : CANOPY);
    }

    /** Needles overhead, here and there round you. */
    private static int canopy(ServerWorld world, BlockPos at) {
        int leaves = 0;
        for (int i = 0; i < TRIES; i++) {
            int x = at.getX() + Zones.RANDOM.nextInt(REACH * 2 + 1) - REACH, z = at.getZ() + Zones.RANDOM.nextInt(REACH * 2 + 1) - REACH;
            int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
            if (top > at.getY() + 3 && world.getBlockState(new BlockPos(x, top - 1, z)).getBlock() instanceof LeavesBlock) leaves++;
        }
        return leaves;
    }

    @Override
    void events(Ctx c, List<Event> out) {
        out.add(new Event("snap", 6, Woods::snap));
        out.add(new Event("hush", 4, Woods::hush));
        out.add(new Event("figure", c.dark() ? 5 : 2, Woods::figure));
        if (!c.seen(Zones.CARVING) && c.s().day >= 2) out.add(new Event("carving", 3, Woods::carving));
        if (!c.seen(Zones.RIBBON) && !c.s().devoted) out.add(new Event("ribbon", 3, Woods::ribbon));
    }

    /** Somewhere dark, or deep enough in that nobody's walked past in a while. */
    @Override
    boolean huntable(Ctx c) {
        return c.dark() || c.v().inside > 20 * 90;
    }

    @Override
    Zones.Signs signs() {
        return new Zones.Signs(SoundEvents.BLOCK_WOOD_BREAK, "A branch snaps behind you. Not far behind.",
                SoundEvents.BLOCK_AZALEA_LEAVES_BREAK, "Breathing, close behind you. Not yours. Get out of the trees.",
                SoundEvents.BLOCK_GRASS_STEP, "The steps behind you stop at the edge of the trees.",
                "She followed you through the woods, close enough to touch, and stopped where the trees did.");
    }

    private static void snap(Ctx c) {
        ServerPlayerEntity p = c.p();
        Zones.sound(c.world(), Zones.around(p, 12 + Zones.RANDOM.nextInt(5), Zones.RANDOM.nextBoolean() ? 90 : -90).add(0, 1, 0), SoundEvents.BLOCK_WOOD_BREAK, 0.6f, 1.4f);
        if (Zones.RANDOM.nextBoolean()) RunManager.later(30, () -> Zones.murmur(p, Zones.pick("A branch snaps, off among the cedars. Then nothing.",
                "Something in the trees, off to one side. It's stopped moving too.", "A twig, underfoot. Not your foot.")));
    }

    private static void hush(Ctx c) {
        Zones.murmur(c.p(), Zones.pick("The birds have stopped. All of them, at once.",
                "The wind's dropped. The trees have gone still, as if they're listening.",
                "Somewhere up the hill, someone's humming. It stops when you stop.",
                "There's a smell of cut flowers, out here, where there aren't any."));
    }

    private static void figure(Ctx c) {
        for (int turn : new int[]{0, 35, -35, 70, -70}) {
            Vec3d at = Zones.around(c.p(), 26, turn + (Zones.RANDOM.nextDouble() - 0.5) * 20);
            if (Math.abs(at.y - c.p().getY()) > 8) continue;
            Zones.figure(c, at, Zones.FACING, "She stood between the cedars, where you'd only see her out of the corner of your eye.");
            return;
        }
    }

    /** A trunk near you, at the height of your face, on the side facing you. */
    private static BlockPos trunk(ServerPlayerEntity p) {
        ServerWorld world = p.getServerWorld();
        BlockPos best = null;
        double nearest = Double.MAX_VALUE;
        for (int dx = -TRUNK_REACH; dx <= TRUNK_REACH; dx++) {
            for (int dz = -TRUNK_REACH; dz <= TRUNK_REACH; dz++) {
                if (dx * dx + dz * dz < 4) continue;
                // On a hillside the trunk's foot can be a little above or below yours.
                BlockPos at = null;
                for (int dy = -1; dy <= 3 && at == null; dy++) {
                    BlockPos here = p.getBlockPos().add(dx, dy, dz);
                    if (standing(world, here) && !world.getBlockState(here.down()).isIn(BlockTags.LOGS)) at = here.up();
                }
                if (at == null || !standing(world, at)) continue;
                double d = dx * dx + dz * dz;
                if (d < nearest) {
                    nearest = d;
                    best = at;
                }
            }
        }
        return best;
    }

    /** Upright trunk, with more of it above: a standing tree, not a fallen one. */
    private static boolean standing(ServerWorld world, BlockPos at) {
        BlockState log = world.getBlockState(at);
        return log.isIn(BlockTags.LOGS) && log.contains(PillarBlock.AXIS) && log.get(PillarBlock.AXIS) == Direction.Axis.Y && world.getBlockState(at.up()).isIn(BlockTags.LOGS);
    }

    /** The bark peeled back on one trunk, pale against the rest. Close up, it's been carved. */
    private static void carving(Ctx c) {
        BlockPos at = trunk(c.p());
        if (at == null) return;
        ServerWorld world = c.world();
        Identifier id = Registries.BLOCK.getId(world.getBlockState(at).getBlock());
        Block stripped = Registries.BLOCK.get(new Identifier(id.getNamespace(), "stripped_" + id.getPath()));
        if (stripped != net.minecraft.block.Blocks.AIR) world.setBlockState(at, stripped.getDefaultState().with(PillarBlock.AXIS, Direction.Axis.Y));
        Zones.murmur(c.p(), "There's a pale scar on one of the trunks, at about head height.");
        Zones.leaveFind(c, at.down(), 2.6, Zones.CARVING, new ArrayList<>(), (p, s) -> {
            Shadow.saw(s, "She carved your name into a tree up in the woods, and under it, her word for you, over and over.");
            Talk.say(p, "A tree", "The bark's been cut away, and the wood underneath carved. Your name, your whole name, very neat. Under it, one word, \"mine\", cut so many times over itself that the wood has gone soft. The sap's still wet.",
                    Talk.option("Run your fingers over it.", q -> Zones.keep(q, s, "Your name carved in a tree in the woods on the hill, and under it \"mine\", over and over. Fresh: the sap was still wet.", false)),
                    Talk.leave("Back away from it."));
        });
    }

    /** A ribbon tied round a trunk at the height of your eyes. Something's caught in the knot. */
    private static void ribbon(Ctx c) {
        BlockPos at = trunk(c.p());
        if (at == null) {
            Zones.murmur(c.p(), "Something red, far off between the trunks. When you look again, it isn't there.");
            return;
        }
        ServerPlayerEntity p = c.p();
        Vec3d face = Vec3d.ofCenter(at).add(new Vec3d(p.getX() - at.getX() - 0.5, 0, p.getZ() - at.getZ() - 0.5).normalize().multiply(0.56)).add(0, 0.1, 0);
        float yaw = (float) Math.toDegrees(Math.atan2(at.getX() + 0.5 - p.getX(), p.getZ() - at.getZ() - 0.5));
        List<Entity> props = new ArrayList<>();
        props.add(Zones.prop(c.world(), face, "minecraft:red_dye", 0.45f, false, yaw));
        Zones.murmur(p, "Something red, on one of the trunks.");
        String trace = Zones.trace(c.s());
        Zones.leaveFind(c, at.down(), 2.6, Zones.RIBBON, props, (q, s) -> Talk.say(q, "On a tree",
                "A ribbon, the red school kind, tied round the trunk at the height of your eyes. It's been tied and untied and tied again, as if whoever did it was waiting for something and had to keep their hands busy.",
                Talk.option("Untie it.", r -> {
                    Shadow.saw(s, "She waited a long time by one tree in the woods. She left her ribbon there.");
                    Zones.keep(r, s, "A red school ribbon, tied round a tree in the woods and retied a lot of times. Caught in the knot: " + trace + ".", true);
                }), Talk.leave("Leave it.")));
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        LandShape land = Zones.land(world);
        if (land == null) return null;
        return Zones.devSearch(world, 200, 900, (x, z) -> {
            int top = land.top(x, z);
            return top > 55 && top < 100 && TownMask.current().distance(x, z) > 70 && land.woods(x, z, top) > 0.95 && land.field(x, z) == null && land.seaward(x, z) < -0.5;
        });
    }

    @Override
    int devMinute() {
        return Schedule.EVENING + 50;
    }
}
