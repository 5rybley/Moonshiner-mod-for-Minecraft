package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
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
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import ru.samogon.registry.ModBlocks;

/**
 * A valve set into a heat run. Its damper has five positions from fully closed
 * to wide open and it throttles the heat of the pipe run behind it: shut it and
 * the next length goes cold, crack it open and a little heat leaks through,
 * open it fully and the run carries on as if the valve were not there.
 */
public final class HeatValveBlock extends Block implements EntityBlock {
    /** 0 closed ... 4 wide open. */
    public static final IntegerProperty OPEN = IntegerProperty.create("open", 0, 4);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    /** Fraction of heat that passes per valve position. */
    private static final double[] TRANSFER = {0.0, 0.35, 0.6, 0.85, 1.0};

    public HeatValveBlock() {
        super(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK)
                .strength(2.0f)
                .sound(SoundType.COPPER)
                .noOcclusion());
        registerDefaultState(stateDefinition.any()
                .setValue(OPEN, 4)
                .setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(OPEN, FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    /** How much heat a valve at this position lets through, 0..1. */
    public static double transferOf(BlockState state) {
        if (!(state.getBlock() instanceof HeatValveBlock)) {
            return 1.0;
        }
        return TRANSFER[Math.max(0, Math.min(TRANSFER.length - 1, state.getValue(OPEN)))];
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
        if (!level.isClientSide) {
            int open = player.isSecondaryUseActive()
                    ? (state.getValue(OPEN) + OPEN.getPossibleValues().size() - 1)
                    % OPEN.getPossibleValues().size()
                    : (state.getValue(OPEN) + 1) % OPEN.getPossibleValues().size();
            level.setBlock(pos, state.setValue(OPEN, open), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f,
                    0.8f + open * 0.06f);
            player.displayClientMessage(Component.translatable("message.samogon.valve.open",
                    Component.translatable("valve.samogon.open." + open)), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
