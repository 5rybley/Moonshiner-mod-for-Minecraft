package ru.samogon.process;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import ru.samogon.block.FireboxBlock;
import ru.samogon.block.FireboxBlockEntity;
import ru.samogon.block.HeatPipeBlock;
import ru.samogon.registry.ModBlocks;

/** Reads the local climate and the heat source below a machine. */
public final class Environment {
    public static double temperature(Level level, BlockPos pos) {
        double base = level.dimension() == Level.NETHER ? 40
                : level.dimension() == Level.END ? 10
                : 5 + level.getBiome(pos).value().getBaseTemperature() * 20;
        int heat = 0;
        int cold = 0;
        for (BlockPos cursor : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, 1, 2))) {
            BlockState state = level.getBlockState(cursor);
            if (isHeatSource(state)) heat++;
            if (isColdSource(state)) cold++;
        }
        base += Math.min(30, heat * 6);
        base -= Math.min(18, cold * 3);
        if (level.canSeeSky(pos.above()) && level.isRainingAt(pos.above())) base -= 3;
        if (level.getDayTime() % 24000 > 13000) base -= 2;
        if (!level.canSeeSky(pos.above())) base += 2;
        return Simulation.clamp(base, -15, 55);
    }

    /** Strength of a heat source directly below a pot, mash tun or column. */
    public static double heatStrength(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.is(ModBlocks.FIREBOX.get())) {
            return level.getBlockEntity(pos) instanceof FireboxBlockEntity firebox ? firebox.heat() : 0;
        }
        if (isLitCampfire(state)) return state.is(Blocks.SOUL_CAMPFIRE) ? 0.95 : 0.85;
        if (state.is(Blocks.FIRE)) return 1.0;
        if (state.is(Blocks.SOUL_FIRE)) return 1.1;
        if (state.is(Blocks.LAVA)) return 1.2;
        if (state.is(Blocks.MAGMA_BLOCK)) return 0.7;
        if (isLitFurnace(state)) return 0.65;
        return 0;
    }

    /**
     * Heat a machine actually receives. That is the old rule - a fire directly
     * below it - plus, once the heat network exists, the warmth of any pipe or
     * valve touching it on any side.
     */
    public static double machineHeat(Level level, BlockPos machinePos) {
        return Math.max(heatStrength(level, machinePos.below()), pipeHeatAround(level, machinePos));
    }

    /** Heat from any pipe or valve touching {@code pos}; 0 when it is not plumbed in. */
    public static double pipeHeatAround(Level level, BlockPos pos) {
        double heat = 0;
        for (Direction side : Direction.values()) {
            heat = Math.max(heat, pipeHeat(level, pos.relative(side)));
        }
        return heat;
    }

    /** Heat carried by a pipe or valve at {@code pos}; 0 for anything else. */
    private static double pipeHeat(Level level, BlockPos pos) {
        return HeatPipeBlock.pipeHeat(level, pos);
    }

    public static boolean isHeatSource(BlockState state) {
        return isLitCampfire(state) || isLitFurnace(state) || state.is(Blocks.FIRE)
                || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.LAVA) || state.is(Blocks.MAGMA_BLOCK)
                || (state.is(ModBlocks.FIREBOX.get())
                && state.hasProperty(FireboxBlock.LIT) && state.getValue(FireboxBlock.LIT));
    }

    private static boolean isLitCampfire(BlockState state) {
        return (state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE))
                && state.hasProperty(CampfireBlock.LIT) && state.getValue(CampfireBlock.LIT);
    }

    private static boolean isLitFurnace(BlockState state) {
        return (state.is(Blocks.FURNACE) || state.is(Blocks.BLAST_FURNACE) || state.is(Blocks.SMOKER))
                && state.hasProperty(AbstractFurnaceBlock.LIT) && state.getValue(AbstractFurnaceBlock.LIT);
    }

    private static boolean isColdSource(BlockState state) {
        return state.is(Blocks.ICE) || state.is(Blocks.PACKED_ICE) || state.is(Blocks.BLUE_ICE)
                || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.SNOW) || state.is(Blocks.POWDER_SNOW);
    }

    private Environment() {
    }
}
