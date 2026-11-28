package ru.samogon.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import ru.samogon.block.FireboxBlockEntity;
import ru.samogon.menu.FireboxMenu;
import ru.samogon.process.Heat;
import ru.samogon.registry.ModBlocks;

import java.util.Locale;

/**
 * The firebox on a cooper's ledger page: the fuel tray, the mercury gauge that
 * shows how hot the fire is running, the damper rail and the readouts.
 *
 * <p>The page is painted in code rather than baked into a texture, so the panel
 * needs no art to work. The live parts are the mercury column, the damper knob
 * and the numbers; the fuel slots are framed for however many the furnace has
 * (one for the small furnace, four once the 2x2x2 shell is built).</p>
 */
public final class FireboxScreen extends AbstractContainerScreen<FireboxMenu> {
    private static final int IMAGE_W = 176;
    private static final int IMAGE_H = 214;

    /** Interior of the mercury tube. */
    private static final int GAUGE_X = 132;
    private static final int GAUGE_W = 14;
    private static final int GAUGE_TOP = 20;
    private static final int GAUGE_BASE = 64;

    /** The full scale of the gauge: the large furnace's blazing flame. */
    private static final double GAUGE_MAX = 1.4;

    /** The damper rail and the brass knob that rides it. */
    private static final int LEVER_X = 20;
    private static final int LEVER_Y = 84;
    private static final int LEVER_W = 112;
    private static final int KNOB_W = 10;
    private static final int KNOB_H = 16;
    private static final int KNOB_Y = 80;

    private static final int FUEL_BAR_X = 20;
    private static final int FUEL_BAR_Y = 66;
    private static final int FUEL_BAR_W = 96;
    private static final int FUEL_BAR_H = 5;

    private static final int PANEL = 0xFFE3C89A;
    private static final int PANEL_LIGHT = 0xFFF1DFBB;
    private static final int FRAME = 0xFF6E351B;
    private static final int WELL = 0xFF3A2415;
    private static final int WELL_EDGE = 0xFF8A6A4B;
    private static final int INK = 0xFF352218;
    private static final int SOFT = 0xFF6B4E36;
    private static final int BRASS = 0xFFC09246;
    private static final int BRASS_HI = 0xFFE0BE72;
    private static final int BRASS_DARK = 0xFF7A582A;
    private static final int MERCURY = 0xFFB8301F;
    private static final int MERCURY_HI = 0xFFE4644C;
    private static final int FLAME = 0xFFE4913C;
    private static final int TRACK = 0xFF8A6A4B;
    private static final int GREEN = 0xFF4C6438;
    private static final int RED = 0xFF8E2E25;

    private boolean dragging;
    /** Damper the player is dragging to, shown before the server answers. */
    private int pendingDamper = -1;
    private int sentDamper = -1;

    public FireboxScreen(FireboxMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = IMAGE_W;
        this.imageHeight = IMAGE_H;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        graphics.fill(x - 3, y - 3, x + IMAGE_W + 3, y + IMAGE_H + 3, 0x55000000);
        graphics.fill(x, y, x + IMAGE_W, y + IMAGE_H, FRAME);
        graphics.fill(x + 1, y + 1, x + IMAGE_W - 1, y + IMAGE_H - 1, PANEL_LIGHT);
        graphics.fill(x + 2, y + 2, x + IMAGE_W - 2, y + IMAGE_H - 2, PANEL);

        graphics.renderItem(ModBlocks.FIREBOX.get().asItem().getDefaultInstance(), x + 8, y + 6);
        graphics.drawString(font, title.copy().withStyle(ChatFormatting.BOLD),
                x + 30, y + 10, INK, false);

        drawFuelWells(graphics, x, y);
        drawFuelBar(graphics, x, y);
        drawGauge(graphics, x, y);
        drawLever(graphics, x, y);
        drawReadouts(graphics, x, y);

        Component inventory = Component.translatable("gui.samogon.inventory");
        graphics.drawString(font, inventory, x + IMAGE_W / 2 - font.width(inventory) / 2,
                y + 118, SOFT, false);
    }

    /** A recessed well behind every fuel slot the furnace currently has. */
    private void drawFuelWells(GuiGraphics graphics, int x, int y) {
        int shown = menu.formed() ? FireboxBlockEntity.SLOT_COUNT : 1;
        for (int i = 0; i < shown; i++) {
            int wellX = x + FireboxMenu.fuelX(i) - 1;
            int wellY = y + FireboxMenu.fuelY(i) - 1;
            graphics.fill(wellX, wellY, wellX + 18, wellY + 18, WELL_EDGE);
            graphics.fill(wellX + 1, wellY + 1, wellX + 17, wellY + 17, WELL);
        }
    }

    /** How much fuel is left in the burning item, drawn as a small flame bar. */
    private void drawFuelBar(GuiGraphics graphics, int x, int y) {
        graphics.fill(x + FUEL_BAR_X, y + FUEL_BAR_Y,
                x + FUEL_BAR_X + FUEL_BAR_W, y + FUEL_BAR_Y + FUEL_BAR_H, TRACK);
        int burn = menu.burnTime();
        int total = menu.burnTotal();
        if (burn <= 0 || total <= 0) {
            return;
        }
        int filled = Math.max(1, Math.round(FUEL_BAR_W * Math.min(1.0F, burn / (float) total)));
        graphics.fill(x + FUEL_BAR_X, y + FUEL_BAR_Y,
                x + FUEL_BAR_X + filled, y + FUEL_BAR_Y + FUEL_BAR_H, FLAME);
    }

    /** The mercury column inside the glass tube, plus the two risk marks. */
    private void drawGauge(GuiGraphics graphics, int x, int y) {
        graphics.fill(x + GAUGE_X - 1, y + GAUGE_TOP - 1,
                x + GAUGE_X + GAUGE_W + 1, y + GAUGE_BASE + 1, TRACK);
        graphics.fill(x + GAUGE_X, y + GAUGE_TOP,
                x + GAUGE_X + GAUGE_W, y + GAUGE_BASE, 0xFF20140C);

        int span = GAUGE_BASE - GAUGE_TOP;
        double heat = menu.heatPercent() / 100.0;
        int filled = Mth.clamp((int) Math.round(heat / GAUGE_MAX * span), 0, span);
        if (filled > 0) {
            graphics.fill(x + GAUGE_X, y + GAUGE_BASE - filled,
                    x + GAUGE_X + GAUGE_W, y + GAUGE_BASE, MERCURY);
            graphics.fill(x + GAUGE_X + 2, y + GAUGE_BASE - filled,
                    x + GAUGE_X + GAUGE_W - 2, y + GAUGE_BASE, MERCURY_HI);
        }
        // The careful window and the scorch line, so the player can aim.
        mark(graphics, x + GAUGE_X - 2, y, Heat.WINDOW_LOW, span, GREEN);
        mark(graphics, x + GAUGE_X - 2, y, Heat.WINDOW_HIGH, span, GREEN);
        mark(graphics, x + GAUGE_X - 2, y, Heat.SCORCH, span, RED);
    }

    private void mark(GuiGraphics graphics, int x, int y, double heat, int span, int color) {
        int at = y + GAUGE_BASE - Mth.clamp((int) Math.round(heat / GAUGE_MAX * span), 0, span);
        graphics.fill(x, at, x + 3, at + 1, color);
    }

    /** The damper rail with its five stops and the brass knob. */
    private void drawLever(GuiGraphics graphics, int x, int y) {
        graphics.fill(x + LEVER_X, y + LEVER_Y, x + LEVER_X + LEVER_W, y + LEVER_Y + 2, TRACK);
        for (int stop = 0; stop < Heat.DAMPER_LEVELS; stop++) {
            int at = x + stopX(stop) + KNOB_W / 2 - 1;
            graphics.fill(at, y + LEVER_Y - 2, at + 2, y + LEVER_Y + 4, FRAME);
            graphics.fill(at, y + LEVER_Y + 4, at + 2, y + LEVER_Y + 6, SOFT);
        }
        int knobX = x + stopX(shownDamper());
        int top = y + KNOB_Y;
        int bottom = top + KNOB_H;
        graphics.fill(knobX, top + 1, knobX + KNOB_W, bottom - 1, BRASS_DARK);
        graphics.fill(knobX + 1, top, knobX + KNOB_W - 1, bottom, BRASS_DARK);
        graphics.fill(knobX + 1, top + 1, knobX + KNOB_W - 1, bottom - 1, BRASS);
        graphics.fill(knobX + 2, top + 2, knobX + KNOB_W - 2, top + 4, BRASS_HI);
        graphics.fill(knobX + 4, top + 6, knobX + 6, bottom - 5, BRASS_DARK);
    }

    /** The damper name on the left and the heat percentage on the right. */
    private void drawReadouts(GuiGraphics graphics, int x, int y) {
        Component damper = Component.translatable("heat.samogon.damper." + shownDamper());
        graphics.drawString(font, damper, x + 20, y + 103, INK, false);

        String heat = String.format(Locale.ROOT, "%d%%", menu.heatPercent());
        double value = menu.heatPercent() / 100.0;
        int color = Heat.scorching(value) ? RED : Heat.working(value) ? INK : SOFT;
        graphics.drawString(font, heat, x + 140 - font.width(heat), y + 103, color, false);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // Labels are painted in renderBg; this keeps item tooltips above them.
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && overLever(mouseX, mouseY)) {
            dragging = true;
            sentDamper = -1;
            setDamperFromMouse(mouseX);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            setDamperFromMouse(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void containerTick() {
        super.containerTick();
        if (pendingDamper >= 0 && menu.damper() == pendingDamper) {
            pendingDamper = -1;
        }
    }

    /** Damper to draw: the drag target until the server echoes it. */
    private int shownDamper() {
        return pendingDamper >= 0 ? pendingDamper : menu.damper();
    }

    /** Left edge of the knob at a damper position, relative to the panel. */
    private int stopX(int stop) {
        int clamped = Mth.clamp(stop, 0, Heat.DAMPER_LEVELS - 1);
        return LEVER_X + Math.round((LEVER_W - KNOB_W) * clamped / (float) (Heat.DAMPER_LEVELS - 1));
    }

    private boolean overLever(double mouseX, double mouseY) {
        int lx = leftPos + LEVER_X;
        int ly = topPos + LEVER_Y;
        return mouseX >= lx - 6 && mouseX < lx + LEVER_W + 6
                && mouseY >= ly - 6 && mouseY < ly + KNOB_H;
    }

    private void setDamperFromMouse(double mouseX) {
        double travel = LEVER_W - KNOB_W;
        int stop = Math.round((float) ((mouseX - (leftPos + LEVER_X) - KNOB_W / 2.0)
                / travel * (Heat.DAMPER_LEVELS - 1)));
        stop = Mth.clamp(stop, 0, Heat.DAMPER_LEVELS - 1);
        pendingDamper = stop;
        if (stop == sentDamper) {
            return;
        }
        sentDamper = stop;
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                    FireboxMenu.DAMPER_BUTTON_BASE + stop);
        }
    }
}
