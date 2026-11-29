package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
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
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import ru.samogon.menu.HeatValveMenu;

/**
 * A valve set into a heat run.
 *
 * <p>Its damper has five positions from fully closed to wide open and it
 * throttles the heat of the pipe run behind it. The player does not pick the
 * position by hand any more: the valve panel asks for a temperature behind the
 * valve, and the valve settles on whatever position delivers it - shut for a
 * cold branch, cracked open to keep a mash just inside its window, wide open
 * when the run is cooler than asked for.</p>
 */
public final class HeatValveBlock extends Block implements EntityBlock {
    /** 0 closed ... 4 wide open. */
    public static final IntegerProperty OPEN = IntegerProperty.create("open", 0, 4);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** Highest damper position. */
    public static final int MAX_OPEN = 4;

    /** Fraction of heat that passes per valve position. */
    private static final double[] TRANSFER = {0.0, 0.35, 0.6, 0.85, 1.0};

    private static final VoxelShape BODY = Block.box(3, 3, 3, 13, 13, 13);
    private static final VoxelShape[] SHAPES = new VoxelShape[64];

    public HeatValveBlock() {
        super(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK)
                .strength(2.0f)
                .sound(SoundType.COPPER)
                .noOcclusion());
        BlockState state = stateDefinition.any()
                .setValue(OPEN, 4)
                .setValue(FACING, Direction.NORTH);
        for (Direction side : Direction.values()) {
            state = state.setValue(HeatPipeBlock.prop(side), false);
        }
        registerDefaultState(state);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(OPEN, FACING, HeatPipeBlock.NORTH, HeatPipeBlock.EAST, HeatPipeBlock.SOUTH,
                HeatPipeBlock.WEST, HeatPipeBlock.UP, HeatPipeBlock.DOWN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return HeatPipeBlock.withConnections(
                defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()),
                context.getLevel(), context.getClickedPos());
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && !oldState.is(state.getBlock())) {
            BlockState connected = HeatPipeBlock.withConnections(state, level, pos);
            if (connected != state) {
                level.setBlock(pos, connected, Block.UPDATE_CLIENTS);
            }
        }
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level,
                                     BlockPos pos, BlockPos neighbourPos) {
        BooleanProperty prop = HeatPipeBlock.prop(side);
        boolean connected = HeatPipeBlock.connects(neighbour);
        return state.getValue(prop) == connected ? state : state.setValue(prop, connected);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return HeatPipeBlock.tubeShape(state, BODY, SHAPES);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return HeatPipeBlock.tubeShape(state, BODY, SHAPES);
    }

    /** How much heat a valve at this position lets through, 0..1. */
    public static double transferOf(BlockState state) {
        if (!(state.getBlock() instanceof HeatValveBlock)) {
            return 1.0;
        }
        return transfer(state.getValue(OPEN));
    }

    /** How much heat position {@code open} lets through, 0..1. */
    public static double transfer(int open) {
        return TRANSFER[Math.max(0, Math.min(TRANSFER.length - 1, open))];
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
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer server
                && level.getBlockEntity(pos) instanceof HeatPipeBlockEntity valve) {
            server.openMenu(new SimpleMenuProvider(
                            (id, inventory, ignored) -> HeatValveMenu.server(
                                    id, inventory, pos, valve),
                            state.getBlock().getName()),
                    buffer -> buffer.writeBlockPos(pos));
        }
        return InteractionResult.SUCCESS;
    }
}
