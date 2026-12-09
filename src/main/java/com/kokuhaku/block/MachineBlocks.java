package com.kokuhaku.block;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;

import java.util.List;

/**
 * The street's machines and the small things round them, modelled box by box (their art and models come from
 * tools/machine_art.py): drinks machines in four liveries, a cigarette machine, a row of gachapon, the station
 * ticket machine, a post box, the can and bottle bins that stand beside the drinks machines, a green public phone
 * and a bike rack. The lit faces (the can windows, headers and screens) are drawn full bright by the client.
 */
public final class MachineBlocks {
    private static final double[][] UPRIGHT = {{0.2, 0, 3, 15.8, 31, 16}};
    private static final double[][] UPRIGHT_SOLID = {{0.5, 0, 3.5, 15.5, 16, 16}};

    public static final Block DRINK_WHITE = register("drink_machine_white", upright(12));
    public static final Block DRINK_RED = register("drink_machine_red", upright(12));
    public static final Block DRINK_BLUE = register("drink_machine_blue", upright(12));
    public static final Block DRINK_GREEN = register("drink_machine_green", upright(12));
    public static final Block CIGARETTE = register("cigarette_machine", upright(10));
    public static final Block TICKET = register("ticket_machine", new MachineBlock(metal().luminance(s -> s.get(MachineBlock.DARK) ? 0 : 9), true,
            new double[][]{{0.3, 0, 3.6, 15.7, 31, 16}}, new double[][]{{0.5, 0, 4, 15.5, 16, 16}}));
    /** Four capsule machines, two on two, on a stand with its sign. alt: the other set of prizes. */
    public static final Block GACHAPON = register("gachapon", new Gachapon(metal()));
    public static final Block POST_BOX = register("post_box", new MachineBlock(metal(), false,
            new double[][]{{2.6, 0, 4.1, 13.4, 23, 12.4}}, new double[][]{{3, 0, 4.5, 13, 16, 12}}));
    public static final Block RECYCLE_BIN = register("recycle_bin", new MachineBlock(AbstractBlock.Settings.copy(Blocks.WHITE_CONCRETE).nonOpaque(), false,
            new double[][]{{0.6, 0, 4.6, 15.4, 14.2, 13.4}}, new double[][]{{0.6, 0, 4.6, 15.4, 14.2, 13.4}}));
    public static final Block PUBLIC_PHONE = register("public_phone", new MachineBlock(metal(), false,
            new double[][]{{1.6, 0, 3.5, 13.5, 24, 12}}, new double[][]{{3, 0, 4, 13, 16, 12}}));
    public static final Block BIKE_RACK = register("bike_rack", new MachineBlock(metal(), false,
            new double[][]{{0, 0, 1, 16, 7, 14}}, new double[][]{{0, 0, 1, 16, 1, 14}}));
    /** The upper half of every tall machine. lit: the one below is, so this carries its light up. */
    public static final Block MACHINE_TOP = register("machine_top", new MachineTopBlock(metal().luminance(s -> s.get(MachineTopBlock.LIT) ? 11 : 0)));

    /** The drinks machines, by livery. */
    public static final List<Block> DRINKS = List.of(DRINK_WHITE, DRINK_RED, DRINK_BLUE, DRINK_GREEN);
    /** Every block this class makes that gets its lit faces drawn full bright, by registry path. */
    public static final List<String> LIT_MODELS = List.of("drink_machine_white", "drink_machine_red", "drink_machine_blue", "drink_machine_green",
            "cigarette_machine", "ticket_machine", "vending_machine");

    private MachineBlocks() {
    }

    private static AbstractBlock.Settings metal() {
        return AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).nonOpaque();
    }

    private static MachineBlock upright(int light) {
        return new MachineBlock(metal().luminance(s -> s.get(MachineBlock.DARK) ? 0 : light), true, UPRIGHT, UPRIGHT_SOLID);
    }

    /** Forces the class to load so the blocks register during mod init. */
    public static void init() {
    }

    private static Block register(String name, Block block) {
        return Registry.register(Registries.BLOCK, new Identifier(Kokuhaku.MOD_ID, name), block);
    }

    // ------------------------------------------------------------------ placing them

    /** A drinks machine by its livery: "white", "red", "blue", "green", or "cigarette" for the tobacco machine. */
    public static Block drink(String variant) {
        return switch (variant) {
            case "red" -> DRINK_RED;
            case "blue" -> DRINK_BLUE;
            case "green" -> DRINK_GREEN;
            case "cigarette", "tobacco" -> CIGARETTE;
            default -> DRINK_WHITE;
        };
    }

    /** One of the four liveries, the same one for the same spot every time. */
    public static Block drinkFor(int x, int z) {
        int v = (x * 73856093) ^ (z * 19349663);
        v ^= v >>> 13;
        return DRINKS.get(Math.floorMod(v, DRINKS.size()));
    }

    /** The machine's lower block, its front to facing. */
    public static BlockState facing(Block block, Direction facing) {
        return block.getDefaultState().with(MachineBlock.FACING, facing.getAxis().isHorizontal() ? facing : Direction.NORTH);
    }

    /** The invisible upper half to go over a tall machine. */
    public static BlockState top(Direction facing, boolean lit) {
        return MACHINE_TOP.getDefaultState().with(MachineTopBlock.FACING, facing.getAxis().isHorizontal() ? facing : Direction.NORTH).with(MachineTopBlock.LIT, lit);
    }

    /** A drinks machine, both halves, front to facing (its back goes against whatever's behind it). */
    public static void placeVending(WorldAccess world, BlockPos pos, Direction facing, String variant) {
        place(world, pos, drink(variant), facing);
    }

    /** Any of the machines, both halves if it's a tall one. */
    public static void place(WorldAccess world, BlockPos pos, Block block, Direction facing) {
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        BlockState base = facing(block, facing);
        world.setBlockState(pos, base, flags);
        if (block instanceof MachineBlock m && m.tall()) world.setBlockState(pos.up(), top(facing, base.getLuminance() > 0), flags);
    }

    /**
     * Which way a machine at pos should face: away from a wall behind it, onto open ground, if there's a way that
     * does that; otherwise the fallback.
     */
    public static Direction faceOut(BlockView world, BlockPos pos, Direction fallback) {
        if (world == null) return fallback;
        for (Direction d : new Direction[]{fallback, fallback.rotateYClockwise(), fallback.rotateYCounterclockwise(), fallback.getOpposite()}) {
            BlockPos back = pos.offset(d.getOpposite()), front = pos.offset(d);
            if (world.getBlockState(back).isOpaqueFullCube(world, back) && world.getBlockState(back.up()).isOpaqueFullCube(world, back.up())
                    && world.getBlockState(front).getCollisionShape(world, front).isEmpty() && world.getBlockState(front.up()).getCollisionShape(world, front.up()).isEmpty()) return d;
        }
        return fallback;
    }

    /** Whether right-clicking here buys a drink: either half of one of the drinks machines. */
    public static boolean sellsDrinks(BlockView world, BlockPos pos) {
        BlockState s = world.getBlockState(pos);
        if (s.isOf(MACHINE_TOP)) s = world.getBlockState(pos.down());
        for (Block b : DRINKS) if (s.isOf(b)) return true;
        return false;
    }

    /** Whether this is either half of the cigarette machine. */
    public static boolean isCigarettes(BlockView world, BlockPos pos) {
        BlockState s = world.getBlockState(pos);
        if (s.isOf(MACHINE_TOP)) s = world.getBlockState(pos.down());
        return s.isOf(CIGARETTE);
    }

    /** Where the developer showroom is built: in the air, clear of everything. */
    public static final BlockPos SHOWROOM = new BlockPos(-560, 170, 320);

    /**
     * Developer testing only (KOKUHAKU_STAGE=machines): every machine in a row against a wall, on a floor in the
     * air, facing south, so they can be photographed by day and at night. Pairs of drink machines and a bin at the
     * left, as they'd stand in town.
     */
    public static void devShowroom(net.minecraft.server.world.ServerWorld world) {
        int x0 = SHOWROOM.getX(), y = SHOWROOM.getY(), z0 = SHOWROOM.getZ();
        for (int x = x0 - 2; x <= x0 + 27; x++) {
            for (int z = z0 - 1; z <= z0 + 9; z++) {
                world.setBlockState(new BlockPos(x, y - 1, z), (x + z) % 2 == 0 ? Blocks.SMOOTH_STONE.getDefaultState() : Blocks.LIGHT_GRAY_CONCRETE.getDefaultState());
                for (int h = 0; h < 4; h++) world.setBlockState(new BlockPos(x, y + h, z), z == z0 - 1 ? Blocks.WHITE_CONCRETE.getDefaultState() : Blocks.AIR.getDefaultState());
            }
        }
        Block[] row = {DRINK_WHITE, DRINK_RED, RECYCLE_BIN, DRINK_BLUE, DRINK_GREEN, CIGARETTE, TICKET, GACHAPON, GACHAPON, POST_BOX, PUBLIC_PHONE, BIKE_RACK, BIKE_RACK};
        int[] at = {0, 1, 2, 4, 5, 7, 9, 11, 12, 14, 16, 18, 19};
        for (int i = 0; i < row.length; i++) {
            BlockPos pos = new BlockPos(x0 + at[i], y, z0);
            place(world, pos, row[i], Direction.SOUTH);
            if (i == 8) world.setBlockState(pos, world.getBlockState(pos).with(Gachapon.ALT, true), Block.NOTIFY_LISTENERS);
        }
        // The old machine, which has no facing of its own, for comparison.
        world.setBlockState(new BlockPos(x0 + 26, y, z0 + 3), ModBlocks.VENDING_MACHINE.getDefaultState());
        world.setBlockState(new BlockPos(x0 + 26, y + 1, z0 + 3), ModBlocks.VENDING_MACHINE_TOP.getDefaultState());
    }

    /**
     * Developer testing only: finds the machines in an area, one of each sort and a couple of drinks machines, and
     * returns views of them for the vista stage ("x,y,z,yaw,pitch,time;..."), all by day and then all by night.
     */
    public static String devMachineViews(net.minecraft.server.world.ServerWorld world, int x0, int x1, int z0, int z1) {
        java.util.Map<Block, java.util.List<BlockPos>> found = new java.util.LinkedHashMap<>();
        BlockPos.Mutable at = new BlockPos.Mutable();
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++)
                for (int y = 18; y <= 32; y++) {
                    BlockState s = world.getBlockState(at.set(x, y, z));
                    if (s.getBlock() instanceof MachineBlock) found.computeIfAbsent(s.getBlock(), k -> new java.util.ArrayList<>()).add(at.toImmutable());
                }
        StringBuilder day = new StringBuilder(), night = new StringBuilder();
        found.forEach((block, list) -> {
            Kokuhaku.LOG.info("MACHINES {} x{}: first at {}", Registries.BLOCK.getId(block), list.size(), list.get(0));
            int n = 1;
            for (int i = 0; i < n; i++) {
                BlockPos p = list.get(list.size() / 2);
                Direction f = world.getBlockState(p).get(MachineBlock.FACING);
                double cx = p.getX() + 0.5 + f.getOffsetX() * 4.5, cz = p.getZ() + 0.5 + f.getOffsetZ() * 4.5;
                float yaw = f.getOpposite().asRotation();
                String v = cx + "," + p.getY() + "," + cz + "," + yaw + ",8,";
                day.append(v).append("6000;");
                night.append(v).append("18000;");
            }
        });
        return day.append(night).toString();
    }

    /** The gachapon stand, with a second set of prizes. */
    public static final class Gachapon extends MachineBlock {
        public static final BooleanProperty ALT = BooleanProperty.of("alt");

        Gachapon(Settings settings) {
            super(settings, true, new double[][]{{0, 0, 1.5, 16, 32, 16}}, new double[][]{{0, 0, 2, 16, 16, 16}});
            setDefaultState(getDefaultState().with(ALT, false));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, DARK, ALT);
        }
    }
}
