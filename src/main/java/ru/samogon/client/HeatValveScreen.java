package ru.samogon.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import ru.samogon.menu.HeatValveMenu;
import ru.samogon.process.Heat;
import ru.samogon.registry.ModBlocks;

import java.util.Locale;

/**
 * The heat valve as a piece of the workshop drawn on a cooper's ledger page.
 *
 * <p>The page - the oak frame, the iron pipe cut open with the brass valve body
 * across it, the bolt collars, the thermometer housing and the slider rail - is
 * baked into {@code textures/gui/valve_panel.png} by
 * {@code tools/GenerateValveGui.java}. Only the live parts are painted here: the
 * heat glowing in the two bores, the mercury column, the mark where the slider
 * is set, the handle on the rail and the numbers.</p>
 *
 * <p>The pipe is the point of the panel: the left bore is what arrives at the
 * valve, the right bore is what leaves it, so the two sides of the throttle can
 * be compared at a glance instead of being guessed from one number.</p>
 */
public final class HeatValveScreen extends AbstractContainerScreen<HeatValveMenu> {
    private static final int IMAGE_W = 180;
    private static final int IMAGE_H = 214;

    /** Drop shadow reaches four pixels past the panel, so the texture has a margin. */
    private static final int MARGIN = 4;
    private static final int PANEL_W = IMAGE_W + 2 * MARGIN;
    private static final int PANEL_H = IMAGE_H + 2 * MARGIN;
    private static final ResourceLocation PANEL =
            ResourceLocation.fromNamespaceAndPath("samogon", "textures/gui/valve_panel.png");

    /** The two bore windows cut into the baked pipe. */
    private static final int BORE_IN_X = 12;
    private static final int BORE_OUT_X = 44;
    private static final int BORE_Y = 56;
    private static final int BORE_W = 18;
    private static final int BORE_H = 12;

    /** The mercury column inside the baked glass tube. */
    private static final int GAUGE_X = 77;
    private static final int GAUGE_W = 8;
    private static final int GAUGE_TOP = 36;
    private static final int GAUGE_BASE = 91;
    /** The mark showing where the slider is set. */
    private static final int MARK_X = 71;
    private static final int MARK_W = 4;

    /** The full scale of the gauge: the large furnace's blazing fire. */
    private static final double GAUGE_MAX = 1.4;

    /** The baked slider rail and the brass handle that rides it. */
    private static final int LEVER_X = 96;
    private static final int LEVER_Y = 60;
    private static final int LEVER_W = 72;
    private static final int KNOB_W = 10;
    private static final int KNOB_Y = 57;
    private static final int KNOB_H = 18;

    private static final int TEXT_X = 96;
    private static final int READOUT_RIGHT = 167;
    /** Breathing room between a readout label and its right-aligned value. */
    private static final int READOUT_GAP = 5;

    private static final int INK = 0xFF352218;
    private static final int SOFT = 0xFF6B4E36;
    private static final int BRASS = 0xFFC09246;
    private static final int BRASS_HI = 0xFFE0BE72;
    private static final int BRASS_DARK = 0xFF7A582A;
    private static final int MERCURY = 0xFFB8301F;
    private static final int MERCURY_HI = 0xFFE4644C;
    private static final int GREEN = 0xFF4C6438;
    private static final int AMBER = 0xFFE4913C;
    private static final int AMBER_HI = 0xFFFFD36A;

    private boolean dragging;
    /** Target the player is dragging to, shown before the server answers. */
    private int pendingTarget = -1;
    private int sentTarget = -1;

    public HeatValveScreen(HeatValveMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = IMAGE_W;
        this.imageHeight = IMAGE_H;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        graphics.blit(PANEL, x - MARGIN, y - MARGIN, PANEL_W, PANEL_H,
                0.0F, 0.0F, PANEL_W, PANEL_H, PANEL_W, PANEL_H);

        graphics.renderItem(ModBlocks.HEAT_VALVE.get().asItem().getDefaultInstance(), x + 9, y + 8);
        graphics.drawString(font, title.copy().withStyle(ChatFormatting.BOLD),
                x + 34, y + 12, INK, false);

        drawBores(graphics, x, y);
        drawMercury(graphics, x, y);
        drawMark(graphics, x, y);
        drawKnob(graphics, x, y);
        drawReadouts(graphics, x, y);

        centered(graphics, Component.translatable("gui.samogon.inventory"),
                x + IMAGE_W / 2, y + 118, SOFT);
    }

    /** The heat glowing inside the two bores: what arrives, and what leaves. */
    private void drawBores(GuiGraphics graphics, int x, int y) {
        bore(graphics, x + BORE_IN_X, y + BORE_Y, menu.input() / 1000.0);
        bore(graphics, x + BORE_OUT_X, y + BORE_Y, menu.output() / 1000.0);

        float in = menu.input() / 1000.0F;
        float out = menu.output() / 1000.0F;
        centered(graphics, Component.translatable("gui.samogon.valve.in"),
                x + BORE_IN_X + BORE_W / 2, y + 80, SOFT);
        centered(graphics, Component.translatable("gui.samogon.valve.out"),
                x + BORE_OUT_X + BORE_W / 2, y + 80, SOFT);
        centered(graphics, Component.literal(percent(in)),
                x + BORE_IN_X + BORE_W / 2, y + 91, Heat.inWindow(in) ? GREEN : INK);
        centered(graphics, Component.literal(percent(out)),
                x + BORE_OUT_X + BORE_W / 2, y + 91, Heat.inWindow(out) ? GREEN : INK);
    }

    /** One bore, filled from the bottom up by the heat passing through it. */
    private void bore(GuiGraphics graphics, int x, int y, double heat) {
        int filled = Mth.clamp((int) Math.round(heat / GAUGE_MAX * BORE_H), 0, BORE_H);
        if (filled <= 0) {
            return;
        }
        graphics.fill(x, y + BORE_H - filled, x + BORE_W, y + BORE_H, AMBER);
        graphics.fill(x + 3, y + BORE_H - filled, x + BORE_W - 3, y + BORE_H, AMBER_HI);
    }

    /** Red column climbing the baked glass tube, plus the bulb at its foot. */
    private void drawMercury(GuiGraphics graphics, int x, int y) {
        int span = GAUGE_BASE - GAUGE_TOP;
        double heat = menu.output() / 1000.0;
        int filled = Mth.clamp((int) Math.round(heat / GAUGE_MAX * span), 0, span);
        if (filled > 0) {
            graphics.fill(x + GAUGE_X, y + GAUGE_BASE - filled, x + GAUGE_X + GAUGE_W,
                    y + GAUGE_BASE, MERCURY);
            graphics.fill(x + GAUGE_X + 2, y + GAUGE_BASE - filled, x + GAUGE_X + GAUGE_W - 2,
                    y + GAUGE_BASE, MERCURY_HI);
        }
        graphics.fill(x + 75, y + 91, x + 87, y + 98, MERCURY);
        graphics.fill(x + 79, y + 92, x + 83, y + 95, MERCURY_HI);
    }

    /** The green mark on the tube where the player has set the target. */
    private void drawMark(GuiGraphics graphics, int x, int y) {
        int span = GAUGE_BASE - GAUGE_TOP;
        int at = Mth.clamp(y + GAUGE_BASE - (int) Math.round(shownTarget() / 1000.0 / GAUGE_MAX * span),
                y + GAUGE_TOP, y + GAUGE_BASE - 1);
        graphics.fill(x + MARK_X, at, x + MARK_X + MARK_W, at + 1, GREEN);
    }

    /** The brass handle riding the baked rail. */
    private void drawKnob(GuiGraphics graphics, int x, int y) {
        // travel is measured from the rail's own left edge, so the rail offset
        // belongs in the position as well; without it the knob sat a whole
        // thermometer to the left of where the mouse set it.
        int knobX = x + LEVER_X + Math.round((LEVER_W - KNOB_W) * shownTarget()
                / (float) (HeatValveMenu.TARGET_STEPS * HeatValveMenu.TARGET_STEP));
        int top = y + KNOB_Y;
        int bottom = top + KNOB_H;
        graphics.fill(knobX, top + 1, knobX + KNOB_W, bottom - 1, BRASS_DARK);
        graphics.fill(knobX + 1, top, knobX + KNOB_W - 1, bottom, BRASS_DARK);
        graphics.fill(knobX + 1, top + 1, knobX + KNOB_W - 1, bottom - 1, BRASS);
        graphics.fill(knobX + 2, top + 2, knobX + KNOB_W - 2, top + 4, BRASS_HI);
        graphics.fill(knobX + 4, top + 6, knobX + 6, bottom - 5, BRASS_DARK);
    }

    /** The target and the damper position the valve settled on. */
    private void drawReadouts(GuiGraphics graphics, int x, int y) {
        row(graphics, x, y + 77, Component.translatable("gui.samogon.valve.target"),
                percent(shownTarget() / 1000.0F), INK);
        // The damper is a single word, so it gets the row to itself: a label
        // plus a word would need more room than the column has.
        graphics.drawString(font, Component.translatable("valve.samogon.open." + menu.open()),
                x + TEXT_X, y + 90, menu.open() == 0 ? INK : SOFT, false);
    }

    /**
     * A label on the left and its value pinned to the right edge of the column,
     * with the label trimmed to whatever room is left. No translation can then
     * run a word into the number.
     */
    private void row(GuiGraphics graphics, int x, int y, Component label, String value, int valueColor) {
        int valueX = x + READOUT_RIGHT - font.width(value);
        int room = Math.max(0, valueX - (x + TEXT_X) - READOUT_GAP);
        graphics.drawString(font, font.plainSubstrByWidth(label.getString(), room),
                x + TEXT_X, y, SOFT, false);
        graphics.drawString(font, value, valueX, y, valueColor, false);
    }

    private static String percent(float heat) {
        return String.format(Locale.ROOT, "%d%%", Math.round(heat * 100.0F));
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // Labels are painted in renderBg.
    }

    private void centered(GuiGraphics graphics, Component text, int centerX, int y, int color) {
        graphics.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && overRail(mouseX, mouseY)) {
            dragging = true;
            sentTarget = -1;
            setTargetFromMouse(mouseX);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            setTargetFromMouse(mouseX);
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
        // Drop the optimistic value as soon as the server confirms it.
        if (pendingTarget >= 0 && menu.target() == pendingTarget) {
            pendingTarget = -1;
        }
    }

    /** Target to draw, in thousandths: the drag value until the server echoes it. */
    private int shownTarget() {
        return pendingTarget >= 0 ? pendingTarget : menu.target();
    }

    private boolean overRail(double mouseX, double mouseY) {
        int lx = leftPos + LEVER_X;
        // The handle is taller than the rail and rides above it, so the hit box
        // follows the handle rather than the groove.
        int ly = topPos + KNOB_Y;
        return mouseX >= lx - 4 && mouseX < lx + LEVER_W + 4
                && mouseY >= ly - 2 && mouseY < ly + KNOB_H;
    }

    private void setTargetFromMouse(double mouseX) {
        double travel = LEVER_W - KNOB_W;
        int step = Math.round((float) ((mouseX - (leftPos + LEVER_X) - KNOB_W / 2.0)
                / travel * HeatValveMenu.TARGET_STEPS));
        step = Mth.clamp(step, 0, HeatValveMenu.TARGET_STEPS);
        int target = step * HeatValveMenu.TARGET_STEP;
        pendingTarget = target;
        // Only tell the server when the value really moved, not on every
        // mouse-move event, or a single drag floods it with packets.
        if (target == sentTarget) {
            return;
        }
        sentTarget = target;
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                    HeatValveMenu.TARGET_BUTTON_BASE + step);
        }
    }
}