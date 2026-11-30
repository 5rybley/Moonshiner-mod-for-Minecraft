package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import ru.samogon.config.SamogonConfig;
import ru.samogon.registry.ModBlocks;

/**
 * A length of heat pipe, or the valve that throttles it.
 *
 * <p>Each pipe holds the heat currently flowing through it. The firebox that
 * feeds the run writes a target value once a second; the pipe eases towards it
 * every tick, so heat travels and dies away with some inertia instead of
 * jumping instantly. A pipe also remembers which firebox feeds it ({@code owner}),
 * so two fireboxes never fight over the same run.</p>
 *
 * <p>A valve carries one number more: the heat the player wants <em>behind</em>
 * it. Every tick it picks the damper position that reaches that heat without
 * overshooting, so the run is held at a set point instead of being guessed at by
 * eye. The panel shows what arrives, what leaves and where the damper was left.</p>
 */
public final class HeatPipeBlockEntity extends BlockEntity {
    /** How fast the pipe heat eases towards the value the firebox computed. */
    private static final double EASE = 0.1;

    /** Heat arriving at the valve, in thousandths. */
    public static final int DATA_INPUT = 0;
    /** Heat leaving the valve, in thousandths. */
    public static final int DATA_OUTPUT = 1;
    /** The heat the valve is asked to hold behind it, in thousandths. */
    public static final int DATA_TARGET = 2;
    /** The damper position the valve settled on, 0..4. */
    public static final int DATA_OPEN = 3;
    public static final int DATA_COUNT = 4;

    /** Finest step of the target: half a percent of the heat scale. */
    public static final int TARGET_STEP = 5;
    /** Highest target, in thousandths: the top of the large furnace. */
    public static final int TARGET_MAX = 1400;

    private double heat;
    private double target;
    /** The firebox that feeds this pipe, or null when none does. */
    private BlockPos owner;
    /** Heat asked for behind a valve, in thousandths; a plain pipe ignores it. */
    private int valveTarget = TARGET_MAX;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case DATA_INPUT -> milli(heat());
                case DATA_OUTPUT -> milli(outputHeat());
                case DATA_TARGET -> valveTarget;
                case DATA_OPEN -> damperPosition();
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            if (index == DATA_TARGET) {
                setValveTarget(value);
            }
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    };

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

    /** True when this block is a valve rather than a plain length of pipe. */
    public boolean isValve() {
        return getBlockState().getBlock() instanceof HeatValveBlock;
    }

    /** Heat asked for behind the valve, on the 0..1.4 scale. */
    public double valveTarget() {
        return valveTarget / 1000.0;
    }

    /** Sets the asked-for heat behind the valve, in thousandths. */
    public void setValveTarget(int milli) {
        int clamped = Math.max(0, Math.min(TARGET_MAX, milli));
        if (clamped != valveTarget) {
            valveTarget = clamped;
            setChanged();
        }
    }

    /** Heat that leaves the valve: the damper eats a share of what arrives. */
    public double outputHeat() {
        if (!isValve()) {
            return heat;
        }
        return heat * SamogonConfig.firePipeLoss() * HeatValveBlock.transferOf(getBlockState());
    }

    public int damperPosition() {
        BlockState state = getBlockState();
        return state.getBlock() instanceof HeatValveBlock ? state.getValue(HeatValveBlock.OPEN) : 4;
    }

    /** Container data for the valve panel. */
    public ContainerData data() {
        return data;
    }

    public void tick() {
        // A stale owner (firebox broken or replaced) releases the pipe so its
        // heat fades instead of lingering.
        if (owner != null && level != null
                && !(level.getBlockEntity(owner) instanceof FireboxBlockEntity)) {
            clearOwner();
        }
        if (heat != target) {
            heat += (target - heat) * EASE;
            boolean snapped = false;
            if (Math.abs(heat - target) < 0.005) {
                heat = target;
                snapped = true;
            }
            // The last, exact step must be written as well: the check above is
            // false on the very next tick, so a snap that missed the %100 window
            // would otherwise never reach the disk.
            if (level != null && (snapped || level.getGameTime() % 100 == 0)) {
                setChanged();
            }
        }
        if (isValve()) {
            settleDamper();
        }
    }

    /**
     * Picks the damper position that reaches the asked-for heat behind the valve
     * without overshooting it, and writes it onto the block. A target of zero
     * shuts the valve; a target the run cannot supply leaves it wide open, which
     * is the honest answer - the valve cannot make heat, only keep it back.
     */
    private void settleDamper() {
        if (level == null || level.isClientSide) {
            return;
        }
        BlockState state = getBlockState();
        if (!(state.getBlock() instanceof HeatValveBlock)) {
            return;
        }
        int last = HeatValveBlock.MAX_OPEN;
        int best = valveTarget <= 0 ? 0 : last;
        if (valveTarget > 0) {
            double supply = heat * SamogonConfig.firePipeLoss();
            for (int open = 0; open <= last; open++) {
                if (supply * HeatValveBlock.transfer(open) >= valveTarget / 1000.0 - 1e-6) {
                    best = open;
                    break;
                }
            }
        }
        if (state.getValue(HeatValveBlock.OPEN) != best) {
            level.setBlock(worldPosition, state.setValue(HeatValveBlock.OPEN, best),
                    Block.UPDATE_CLIENTS);
        }
    }

    private static int milli(double value) {
        return (int) Math.round(Math.max(0.0, value) * 1000.0);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("Heat", heat);
        tag.putDouble("Target", target);
        tag.putInt("ValveTarget", valveTarget);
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
        valveTarget = tag.contains("ValveTarget")
                ? Math.max(0, Math.min(TARGET_MAX, tag.getInt("ValveTarget")))
                : TARGET_MAX;
        owner = tag.contains("OwnerX")
                ? new BlockPos(tag.getInt("OwnerX"), tag.getInt("OwnerY"), tag.getInt("OwnerZ"))
                : null;
    }
}