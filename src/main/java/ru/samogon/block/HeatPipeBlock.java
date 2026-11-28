package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
import net.minecraft.world.phys.BlockHitResult;
import ru.samogon.registry.ModItems;

/**
 * A length of heat pipe. It carries the heat a firebox pushes into the network
 * to whatever machine touches it. Pipes connect in every direction and branch
 * freely; the model shows stubs on all six faces so a run always reads as
 * connected.
 *
 * <p>The valve {@link HeatValveBlock} is the same block entity with a damper on
 * it; both are registered under one block entity type.</p>
 */
public final class HeatPipeBlock extends Block implements EntityBlock {
    /** Heat below this is treated as "no heat" when a machine looks at a pipe. */
    public static final double COLD = 0.02;

    public HeatPipeBlock() {
        super(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK)
                .strength(2.0f)
                .sound(SoundType.COPPER)
                .noOcclusion());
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

    // Unused state definition kept explicit so adding connection states later is a local change.
    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        // No properties yet: the pipe model shows every direction at once.
    }
}
