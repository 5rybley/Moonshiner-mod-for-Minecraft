package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import ru.samogon.registry.ModBlocks;
import ru.samogon.registry.ModItems;

/**
 * A length of heat pipe. It carries the heat a firebox pushes into the network
 * to whatever machine touches it. Pipes connect in every direction and branch
 * freely, but only where there is something to connect to: the block state keeps
 * one flag per face, so a straight run reads as one tube with flanges instead of
 * a hub of six stubs.
 *
 * <p>The valve {@link HeatValveBlock} is the same block entity with a damper on
 * it; both are registered under one block entity type.</p>
 */
public final class HeatPipeBlock extends Block implements EntityBlock {
    /** Heat below this is treated as "no heat" when a machine looks at a pipe. */
    public static final double COLD = 0.02;

    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    /** The eight-pixel collar in the middle of every pipe. */
    private static final VoxelShape CORE = Block.box(4, 4, 4, 12, 12, 12);
    /** One stub per face, indexed by {@link Direction#ordinal()}. */
    private static final VoxelShape[] STUBS = new VoxelShape[6];
    /** Cached outline per connection mask, so a run costs nothing to draw. */
    private static final VoxelShape[] PIPE_SHAPES = new VoxelShape[64];

    static {
        STUBS[Direction.DOWN.ordinal()] = Block.box(4, 0, 4, 12, 4, 12);
        STUBS[Direction.UP.ordinal()] = Block.box(4, 12, 4, 12, 16, 12);
        STUBS[Direction.NORTH.ordinal()] = Block.box(4, 4, 0, 12, 12, 4);
        STUBS[Direction.SOUTH.ordinal()] = Block.box(4, 4, 12, 12, 12, 16);
        STUBS[Direction.WEST.ordinal()] = Block.box(0, 4, 4, 4, 12, 12);
        STUBS[Direction.EAST.ordinal()] = Block.box(12, 4, 4, 16, 12, 12);
    }

    public HeatPipeBlock() {
        super(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK)
                .strength(2.0f)
                .sound(SoundType.COPPER)
                .noOcclusion());
        BlockState state = stateDefinition.any();
        for (Direction side : Direction.values()) {
            state = state.setValue(prop(side), false);
        }
        registerDefaultState(state);
    }

    /** The connection flag for one face. */
    public static BooleanProperty prop(Direction side) {
        return switch (side) {
            case NORTH -> NORTH;
            case EAST -> EAST;
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case UP -> UP;
            case DOWN -> DOWN;
        };
    }

    /**
     * Whether a pipe should run into this neighbour. Pipes, valves and fireboxes
     * always join; the machines that read heat join too, so the tube visibly ends
     * in their casing instead of stopping a block early.
     */
    public static boolean connects(BlockState state) {
        if (state.getBlock() instanceof HeatPipeBlock || state.getBlock() instanceof HeatValveBlock) {
            return true;
        }
        return state.is(ModBlocks.FIREBOX.get())
                || state.is(ModBlocks.MASH_TUN.get())
                || state.is(ModBlocks.BREWERY.get())
                || state.is(ModBlocks.DISTILLER.get())
                || state.is(ModBlocks.REFLUX_COLUMN.get())
                || state.is(ModBlocks.BANYA_STOVE.get());
    }

    public static BlockState withConnections(BlockState state, BlockGetter level, BlockPos pos) {
        BlockState out = state;
        for (Direction side : Direction.values()) {
            out = out.setValue(prop(side), connects(level.getBlockState(pos.relative(side))));
        }
        return out;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return withConnections(defaultBlockState(), context.getLevel(), context.getClickedPos());
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && !oldState.is(state.getBlock())) {
            BlockState connected = withConnections(state, level, pos);
            if (connected != state) {
                level.setBlock(pos, connected, Block.UPDATE_CLIENTS);
            }
        }
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level,
                                     BlockPos pos, BlockPos neighbourPos) {
        BooleanProperty prop = prop(side);
        boolean connected = connects(neighbour);
        return state.getValue(prop) == connected ? state : state.setValue(prop, connected);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return pipeShape(state);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return pipeShape(state);
    }

    /** The pipe outline: a core plus a stub for every connected face. */
    public static VoxelShape pipeShape(BlockState state) {
        return tubeShape(state, CORE, PIPE_SHAPES);
    }

    /** Shared by the pipe and the valve, each with its own core and cache. */
    static VoxelShape tubeShape(BlockState state, VoxelShape core, VoxelShape[] cache) {
        int mask = 0;
        for (Direction side : Direction.values()) {
            if (state.getValue(prop(side))) {
                mask |= 1 << side.ordinal();
            }
        }
        VoxelShape shape = cache[mask];
        if (shape == null) {
            shape = core;
            for (Direction side : Direction.values()) {
                if (state.getValue(prop(side))) {
                    shape = Shapes.or(shape, STUBS[side.ordinal()]);
                }
            }
            cache[mask] = shape;
        }
        return shape;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HeatPipeBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (lvl, pos, st, be) -> {
            if (be instanceof HeatPipeBlockEntity pipe) pipe.tick();
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof HeatPipeBlockEntity pipe)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide && stack.is(ModItems.THERMOMETER.get())) {
            player.displayClientMessage(Component.translatable("message.samogon.pipe.heat",
                    String.format(java.util.Locale.ROOT, "%.0f", pipe.heat() * 100.0)), false);
            return ItemInteractionResult.sidedSuccess(false);
        }
        if (!level.isClientSide && stack.is(ModItems.BELLOWS.get())) {
            // Fanning a pipe blows on the firebox that feeds it.
            if (pipe.owner() != null
                    && level.getBlockEntity(pipe.owner()) instanceof FireboxBlockEntity firebox
                    && firebox.boost()) {
                if (!player.getAbilities().instabuild) {
                    player.getCooldowns().addCooldown(ModItems.BELLOWS.get(),
                            FireboxBlockEntity.BOOST_TICKS);
                }
                level.playSound(null, pos, net.minecraft.sounds.SoundEvents.FIRECHARGE_USE,
                        net.minecraft.sounds.SoundSource.BLOCKS, 0.5f, 1.1f);
                player.displayClientMessage(Component.translatable("message.samogon.firebox.bellows"), true);
            } else {
                player.displayClientMessage(Component.translatable("message.samogon.firebox.no_fire"), true);
            }
            return ItemInteractionResult.sidedSuccess(false);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    /** Heat a pipe hands to a neighbouring machine, ignoring a cold trickle. */
    public static double pipeHeat(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof HeatPipeBlockEntity pipe) {
            double heat = pipe.heat();
            return heat >= COLD ? heat : 0;
        }
        return 0;
    }

    /** The neighbours a heat run can flow into: adjacent pipes and valves. */
    public static Iterable<BlockPos> pipeNeighbours(Level level, BlockPos pos) {
        java.util.List<BlockPos> out = new java.util.ArrayList<>(6);
        for (Direction side : Direction.values()) {
            BlockPos next = pos.relative(side);
            BlockState state = level.getBlockState(next);
            if (state.getBlock() instanceof HeatPipeBlock || state.getBlock() instanceof HeatValveBlock) {
                out.add(next);
            }
        }
        return out;
    }
}