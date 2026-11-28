package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import ru.samogon.registry.ModBlocks;

/**
 * A length of heat pipe, or the valve that throttles it.
 *
 * <p>Each pipe holds the heat currently flowing through it. The firebox that
 * feeds the run writes a target value once a second; the pipe eases towards it
 * every tick, so heat travels and dies away with some inertia instead of
 * jumping instantly. A pipe also remembers which firebox feeds it ({@code owner}),
 * so two fireboxes never fight over the same run.</p>
 */
public final class HeatPipeBlockEntity extends BlockEntity {
    /** How fast the pipe heat eases towards the value the firebox computed. */
    private static final double EASE = 0.1;

    private double heat;
    private double target;
    /** The firebox that feeds this pipe, or null when none does. */
    private BlockPos owner;

    public HeatPipeBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.HEAT_PIPE_ENTITY.get(), pos, state);
    }

    public double heat() {
        return heat;
    }

    public double target() {
        return target;
    }

    public BlockPos owner() {
        return owner;
    }

    /** Called by the feeding firebox once a second. */
    public void setTarget(BlockPos owner, double target) {
        this.owner = owner;
        this.target = Math.max(0.0, target);
    }

    /** Clears a stale owner, e.g. when the firebox that fed this pipe is gone. */
    public void clearOwner() {
        owner = null;
        target = 0.0;
    }

    public void tick() {
        // A stale owner (firebox broken or replaced) releases the pipe so its
        // heat fades instead of lingering.
        if (owner != null && level != null
                && !(level.getBlockEntity(owner) instanceof FireboxBlockEntity)) {
            clearOwner();
        }
        if (heat == target) {
            return;
        }
        heat += (target - heat) * EASE;
        if (Math.abs(heat - target) < 0.005) {
            heat = target;
        }
        if (level != null && level.getGameTime() % 100 == 0) {
            setChanged();
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("Heat", heat);
        tag.putDouble("Target", target);
        if (owner != null) {
            tag.putInt("OwnerX", owner.getX());
            tag.putInt("OwnerY", owner.getY());
            tag.putInt("OwnerZ", owner.getZ());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        heat = Math.max(0.0, tag.getDouble("Heat"));
        target = Math.max(0.0, tag.getDouble("Target"));
        owner = tag.contains("OwnerX")
                ? new BlockPos(tag.getInt("OwnerX"), tag.getInt("OwnerY"), tag.getInt("OwnerZ"))
                : null;
    }
}
