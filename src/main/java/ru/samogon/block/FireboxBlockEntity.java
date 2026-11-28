package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import ru.samogon.config.SamogonConfig;
import ru.samogon.process.Heat;
import ru.samogon.registry.ModBlocks;

/**
 * The firebox: the mod's controllable heat source.
 *
 * <p>A damper with five positions sets how hot the fire runs. The heat itself is
 * a continuous value that eases towards the damper setting and cools down slowly
 * once the fuel is spent, so a machine next to it warms up and cools down with
 * some inertia instead of snapping between states. Fuel is anything a furnace
 * burns, plus the mod's own strong spirits.</p>
 *
 * <p>Standing alone the firebox is the small furnace. Built into a 2x2x2 shell
 * of {@link FireboxBlock#FORMED firebricks} it becomes the large one: hotter,
 * with a bigger fuel buffer (later phases). The block only exposes the small
 * behaviour until that shell exists.</p>
 */
public final class FireboxBlockEntity extends BlockEntity {
    public static final int SLOT_FUEL = 0;
    public static final int SLOT_COUNT = 1;

    public static final int DATA_BURN = 0;
    public static final int DATA_BURN_TOTAL = 1;
    public static final int DATA_DAMPER = 2;
    public static final int DATA_HEAT = 3;
    public static final int DATA_FORMED = 4;
    public static final int DATA_COUNT = 5;

    /** How fast the heat eases towards the damper setting, per tick. */
    private static final double HEAT_EASE = 0.1;

    private final SimpleContainer inventory = new SimpleContainer(SLOT_COUNT) {
        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return isFuel(stack);
        }

        @Override
        public void setChanged() {
            super.setChanged();
            FireboxBlockEntity.this.setChanged();
        }
    };

    private final ContainerData machineData = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case DATA_BURN -> burnTime;
                case DATA_BURN_TOTAL -> burnTotal;
                case DATA_DAMPER -> damper;
                case DATA_HEAT -> (int) Math.round(heat * 100.0);
                case DATA_FORMED -> formed() ? 1 : 0;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            if (index == DATA_DAMPER) setDamper(value);
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    };

    private int burnTime;
    private int burnTotal;
    /** Fractional fuel ticks, so a low damper setting really does burn less fuel. */
    private double fuelFraction;
    private int damper = 2;
    private double heat;

    public FireboxBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.FIREBOX_ENTITY.get(), pos, state);
    }

    public SimpleContainer inventory() {
        return inventory;
    }

    public ContainerData data() {
        return machineData;
    }

    /** Current heat at the furnace mouth, on the 0..1.4 scale the machines speak. */
    public double heat() {
        return heat;
    }

    public int damper() {
        return damper;
    }

    public boolean formed() {
        BlockState state = getBlockState();
        return state.hasProperty(FireboxBlock.FORMED) && state.getValue(FireboxBlock.FORMED);
    }

    public void setDamper(int value) {
        int clamped = Math.max(0, Math.min(Heat.DAMPER_LEVELS - 1, value));
        if (clamped != damper) {
            damper = clamped;
            setChanged();
        }
    }

    /** Steps the damper to the next position and returns the new value. */
    public int cycleDamper() {
        setDamper((damper + 1) % Heat.DAMPER_LEVELS);
        return damper;
    }

    /** True when the stack can be burned in the firebox. */
    public static boolean isFuel(ItemStack stack) {
        return fuelTicks(stack) > 0;
    }

    /** Burn time in ticks, or zero for a non-fuel item. */
    public static int fuelTicks(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        return Math.max(0, stack.getBurnTime(RecipeType.SMELTING));
    }

    public void tick() {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server)) {
            return;
        }
        if (damper > 0 && burnTime <= 0) {
            ignite();
        }
        if (burnTime > 0) {
            fuelFraction += fuelledBurn();
            int consume = (int) fuelFraction;
            if (consume > 0) {
                fuelFraction -= consume;
                burnTime = Math.max(0, burnTime - consume);
            }
        }

        double target = burnTime > 0
                ? Heat.sourceTemp(formed(), damper) * SamogonConfig.fireHeatMultiplier()
                : 0.0;
        heat += (target - heat) * HEAT_EASE;
        if (heat < 0.001) heat = 0.0;

        boolean nowLit = burnTime > 0;
        BlockState state = getBlockState();
        if (state.hasProperty(FireboxBlock.LIT) && state.getValue(FireboxBlock.LIT) != nowLit) {
            server.setBlock(worldPosition, state.setValue(FireboxBlock.LIT, nowLit), Block.UPDATE_CLIENTS);
        }
        // The heat changes every tick, so mark the chunk occasionally or the
        // fire is forgotten when the chunk unloads.
        if (server.getGameTime() % 100 == 0) {
            setChanged();
        }
    }

    /** Burns a fractional amount of fuel and carries the remainder to the next tick. */
    private double fuelledBurn() {
        return Heat.fuelBurn(damper);
    }

    /** Pulls one item out of the fuel slot and lights it. */
    private void ignite() {
        ItemStack fuel = inventory.getItem(SLOT_FUEL);
        int ticks = fuelTicks(fuel);
        if (ticks <= 0) {
            return;
        }
        ItemStack remainder = fuel.getCraftingRemainingItem();
        fuel.shrink(1);
        if (!remainder.isEmpty() && level != null) {
            // Never stall the only fuel slot with a non-fuel remainder (an empty
            // spirit bottle): a remainder that is itself fuel may stay, anything
            // else is handed back beside the firebox.
            if (fuel.isEmpty() && fuelTicks(remainder) > 0) {
                inventory.setItem(SLOT_FUEL, remainder);
            } else {
                Block.popResource(level, worldPosition.above(), remainder);
            }
        }
        burnTotal = ticks;
        burnTime = ticks;
        fuelFraction = 0.0;
        inventory.setChanged();
    }

    public void dropContents() {
        if (level == null) {
            return;
        }
        ItemStack fuel = inventory.removeItemNoUpdate(SLOT_FUEL);
        if (!fuel.isEmpty()) {
            Block.popResource(level, worldPosition, fuel);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, inventory.getItems(), registries);
        tag.putInt("BurnTime", burnTime);
        tag.putInt("BurnTotal", burnTotal);
        tag.putInt("Damper", damper);
        tag.putDouble("Heat", heat);
        tag.putDouble("FuelFraction", fuelFraction);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        NonNullList<ItemStack> items = inventory.getItems();
        for (int slot = 0; slot < items.size(); slot++) {
            items.set(slot, ItemStack.EMPTY);
        }
        ContainerHelper.loadAllItems(tag, items, registries);
        burnTime = Math.max(0, tag.getInt("BurnTime"));
        burnTotal = Math.max(0, tag.getInt("BurnTotal"));
        damper = tag.contains("Damper")
                ? Math.max(0, Math.min(Heat.DAMPER_LEVELS - 1, tag.getInt("Damper")))
                : 2;
        heat = Math.max(0.0, tag.getDouble("Heat"));
        fuelFraction = Math.max(0.0, Math.min(4.0, tag.getDouble("FuelFraction")));
    }
}
