package ru.samogon.menu;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import ru.samogon.block.FireboxBlockEntity;
import ru.samogon.process.Heat;
import ru.samogon.registry.ModBlocks;
import ru.samogon.registry.ModMenus;

/**
 * The firebox interface: the fuel slots, the damper lever and the player
 * inventory. The small furnace shows a single slot, the large one all four; the
 * lever writes the damper position straight back to the block entity.
 */
public final class FireboxMenu extends AbstractContainerMenu {
    public static final int FUEL_X = 28;
    public static final int FUEL_Y = 20;
    public static final int FUEL_STEP = 18;
    public static final int PLAYER_INV_X = 9;
    public static final int PLAYER_INV_Y = 130;
    public static final int HOTBAR_Y = 184;

    /** Menu button ids above this offset carry the damper position. */
    public static final int DAMPER_BUTTON_BASE = 200;

    private final Container container;
    private final ContainerData data;
    private final BlockPos pos;
    private final FireboxBlockEntity firebox;

    private FireboxMenu(int id, Inventory playerInventory, Container container, ContainerData data,
                        BlockPos pos, FireboxBlockEntity firebox) {
        super(ModMenus.FIREBOX.get(), id);
        this.container = container;
        this.data = data;
        this.pos = pos;
        this.firebox = firebox;

        for (int i = 0; i < FireboxBlockEntity.SLOT_COUNT; i++) {
            final int index = i;
            addSlot(new Slot(container, i, fuelX(i), fuelY(i)) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return (index == FireboxBlockEntity.SLOT_FUEL || formed())
                            && FireboxBlockEntity.isFuel(stack);
                }

                @Override
                public boolean isActive() {
                    // The small furnace only ever uses the first slot; the
                    // others appear once the 2x2x2 shell has formed.
                    return index == FireboxBlockEntity.SLOT_FUEL || formed();
                }
            });
        }

        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(playerInventory, column + row * 9 + 9,
                        PLAYER_INV_X + column * 18, PLAYER_INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(playerInventory, column,
                    PLAYER_INV_X + column * 18, HOTBAR_Y));
        }
        addDataSlots(data);
    }

    /** X of fuel slot {@code index}, laid out as a two-column tray. */
    public static int fuelX(int index) {
        return FUEL_X + (index % 2) * FUEL_STEP;
    }

    /** Y of fuel slot {@code index}. */
    public static int fuelY(int index) {
        return FUEL_Y + (index / 2) * FUEL_STEP;
    }

    public static FireboxMenu server(int id, Inventory playerInventory, FireboxBlockEntity firebox) {
        return new FireboxMenu(id, playerInventory, firebox.inventory(), firebox.data(),
                firebox.getBlockPos(), firebox);
    }

    public static FireboxMenu client(int id, Inventory playerInventory, BlockPos pos) {
        return new FireboxMenu(id, playerInventory,
                new SimpleContainer(FireboxBlockEntity.SLOT_COUNT),
                new SimpleContainerData(FireboxBlockEntity.DATA_COUNT), pos, null);
    }

    public int data(int index) {
        return data.get(index);
    }

    public int damper() {
        return data(FireboxBlockEntity.DATA_DAMPER);
    }

    /** Heat at the furnace mouth, in hundredths. */
    public int heatPercent() {
        return data(FireboxBlockEntity.DATA_HEAT);
    }

    public boolean formed() {
        return data(FireboxBlockEntity.DATA_FORMED) == 1;
    }

    public int burnTime() {
        return data(FireboxBlockEntity.DATA_BURN);
    }

    public int burnTotal() {
        return data(FireboxBlockEntity.DATA_BURN_TOTAL);
    }

    @Override
    public boolean stillValid(Player player) {
        if (firebox != null && firebox.isRemoved()) {
            return false;
        }
        Level level = player.level();
        return level.getBlockState(pos).is(ModBlocks.FIREBOX.get())
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack result = stack.copy();
        if (index < FireboxBlockEntity.SLOT_COUNT) {
            if (!moveItemStackTo(stack, FireboxBlockEntity.SLOT_COUNT, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else if (FireboxBlockEntity.isFuel(stack)) {
            if (!moveItemStackTo(stack, FireboxBlockEntity.SLOT_FUEL,
                    FireboxBlockEntity.SLOT_COUNT, false)) {
                return ItemStack.EMPTY;
            }
        } else {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == result.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return result;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (firebox == null || id < DAMPER_BUTTON_BASE
                || id >= DAMPER_BUTTON_BASE + Heat.DAMPER_LEVELS) {
            return false;
        }
        firebox.setDamper(id - DAMPER_BUTTON_BASE);
        return true;
    }
}
