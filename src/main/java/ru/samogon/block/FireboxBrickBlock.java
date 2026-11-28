package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One firebrick of the large furnace's shell.
 *
 * <p>A firebrick is a plain block, but it has to tell the firebox inside the
 * shell when the shell is finished: the last brick of a 2x2x2 cube is usually
 * the far corner, which is not a neighbour of the firebox, so the firebox would
 * never hear about it. Every brick therefore pokes the fireboxes that could be
 * sitting in a cube with it, on both placing and breaking.</p>
 */
public final class FireboxBrickBlock extends Block {
    public FireboxBrickBlock() {
        super(BlockBehaviour.Properties.ofFullCopy(Blocks.BRICKS)
                .strength(2.5f)
                .sound(SoundType.STONE));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        FireboxBlock.refreshAround(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!state.is(newState.getBlock())) {
            FireboxBlock.refreshAround(level, pos);
        }
    }
}