package ru.samogon.menu;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import ru.samogon.block.HeatPipeBlockEntity;
import ru.samogon.registry.ModBlocks;
import ru.samogon.registry.ModMenus;

/**
 * The valve panel: the temperature arriving at the valve, the temperature
 * leaving it and the slider that sets what it should leave at.
 *
 * <p>There is nothing to put in the valve, so the panel holds only the player
 * inventory plus the slider. Every drag step is sent as one menu button; the
 * block entity clamps it and settles the damper on its next tick.</p>
 */
public final class HeatValveMenu extends AbstractContainerMenu {
    public static final int PLAYER_INV_X = 9;
    public static final int PLAYER_INV_Y = 130;
    public static final int HOTBAR_Y = 184;

    /** Menu button ids above this offset carry the target, in slider steps. */
    public static final int TARGET_BUTTON_BASE = 300;

    /** One slider step, in thousandths of the heat scale. */
    public static final int TARGET_STEP = HeatPipeBlockEntity.TARGET_STEP;
    public static final int TARGET_STEPS = HeatPipeBlockEntity.TARGET_MAX / TARGET_STEP;

    private final ContainerData data;
    private final BlockPos pos;
    private final HeatPipeBlockEntity valve;

    private HeatValveMenu(int id, Inventory playerInventory, ContainerData data,
                          BlockPos pos, HeatPipeBlockEntity valve) {
        super(ModMenus.HEAT_VALVE.get(), id);
        this.data = data;
        this.pos = pos;
        this.valve = valve;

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

    public static HeatValveMenu server(int id, Inventory playerInventory, BlockPos pos,
                                       HeatPipeBlockEntity valve) {
        return new HeatValveMenu(id, playerInventory, valve.data(), pos, valve);
    }

    public static HeatValveMenu client(int id, Inventory playerInventory, BlockPos pos) {
        return new HeatValveMenu(id, playerInventory,
                new SimpleContainerData(HeatPipeBlockEntity.DATA_COUNT), pos, null);
    }

    public int data(int index) {
        return data.get(index);
    }

    /** Heat arriving at the valve, in thousandths. */
    public int input() {
        return data(HeatPipeBlockEntity.DATA_INPUT);
    }

    /** Heat leaving the valve, in thousandths. */
    public int output() {
        return data(HeatPipeBlockEntity.DATA_OUTPUT);
    }

    /** Wanted heat behind the valve, in thousandths. */
    public int target() {
        return data(HeatPipeBlockEntity.DATA_TARGET);
    }

    /** Damper position the valve settled on. */
    public int open() {
        return data(HeatPipeBlockEntity.DATA_OPEN);
    }

    @Override
    public boolean stillValid(Player player) {
        if (valve != null && valve.isRemoved()) {
            return false;
        }
        Level level = player.level();
        return level.getBlockState(pos).is(ModBlocks.HEAT_VALVE.get())
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }

    /**
     * Nothing the valve owns can be shift-clicked, so the click only shuffles
     * items inside the player inventory: main rows down to the hotbar and back.
     */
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
        boolean moved = index < 27
                ? moveItemStackTo(stack, 27, 36, false)
                : moveItemStackTo(stack, 0, 27, false);
        if (!moved) {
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
        if (valve == null || id < TARGET_BUTTON_BASE
                || id > TARGET_BUTTON_BASE + TARGET_STEPS) {
            return false;
        }
        valve.setValveTarget((id - TARGET_BUTTON_BASE) * TARGET_STEP);
        return true;
    }
}