package ru.samogon.client;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import ru.samogon.menu.FireboxMenu;
import ru.samogon.process.Heat;
import ru.samogon.registry.ModBlocks;

import java.util.Locale;

/**
 * The firebox as a furnace drawn on a cooper's ledger page.
 *
 * <p>The page itself - the oak frame, the stone hearth with its arched firehole
 * and bar grate, the brass thermometer housing and the damper rail - is baked
 * into {@code textures/gui/firebox_panel.png} by
 * {@code tools/GenerateFireboxGui.java}, exactly like {@code banya_panel.png} is
 * baked for the stove. Only the live parts are painted here: the flame, the
 * mercury column, the two risk marks, the lever knob, the numbers and the size
 * of the furnace. Every label sits on its own row, so nothing can overlap at any
 * GUI scale.</p>
 */
public final class FireboxScreen extends AbstractContainerScreen<FireboxMenu> {
    private static final int IMAGE_W = 180;
    private static final int IMAGE_H = 214;

    /** Drop shadow reaches four pixels past the panel, so the texture has a margin. */
    private static final int MARGIN = 4;
    private static final int PANEL_W = IMAGE_W + 2 * MARGIN;
    private static final int PANEL_H = IMAGE_H + 2 * MARGIN;
    private static final ResourceLocation PANEL =
            ResourceLocation.fromNamespaceAndPath("samogon", "textures/gui/firebox_panel.png");

    /**
     * The baked arch, course by course, bottom first: {x, y, width, height}.
     * The flame is clipped to these courses so it never spills onto the stone
     * above the shoulders. Must stay in step with {@code GenerateFireboxGui}.
     */
    private static final int[][] ARCH = {
            {14, 66, 46, 31},
            {16, 61, 42, 5},
            {19, 57, 36, 4},
            {23, 54, 28, 3},
            {28, 51, 18, 3},
    };
    /** Tallest the flame may burn, measured from the grate. */
    private static final int FLAME_TOP = 48;
    private static final int FLAME_BASE = 86;

    /** The mercury column inside the baked glass tube. */
    private static final int GAUGE_X = 77;
    private static final int GAUGE_W = 8;
    private static final int GAUGE_TOP = 36;
    private static final int GAUGE_BASE = 91;
    /** The risk marks live in the brass between the housing edge and the glass. */
    private static final int MARK_X = 71;
    private static final int MARK_W = 4;

    /** The full scale of the gauge: the large furnace's blazing fire. */
    private static final double GAUGE_MAX = 1.4;

    /** The baked damper rail and the brass knob that rides it. */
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
    private static final int FUEL_BAR_Y = 88;
    private static final int FUEL_BAR_H = 5;

    private static final int INK = 0xFF352218;
    private static final int SOFT = 0xFF6B4E36;
    private static final int BRASS = 0xFFC09246;
    private static final int BRASS_HI = 0xFFE0BE72;
    private static final int BRASS_DARK = 0xFF7A582A;
    private static final int MERCURY = 0xFFB8301F;
    private static final int MERCURY_HI = 0xFFE4644C;
    private static final int GREEN = 0xFF4C6438;
    private static final int RED = 0xFF8E2E25;
    private static final int TRACK = 0xFF8A6A48;
    private static final int FLAME = 0xFFE4913C;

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

        graphics.blit(PANEL, x - MARGIN, y - MARGIN, PANEL_W, PANEL_H,
                0.0F, 0.0F, PANEL_W, PANEL_H, PANEL_W, PANEL_H);

        graphics.renderItem(ModBlocks.FIREBOX.get().asItem().getDefaultInstance(), x + 9, y + 8);
        graphics.drawString(font, title.copy().withStyle(ChatFormatting.BOLD),
                x + 34, y + 12, INK, false);

        // The fire goes under the baked arch, which is stamped back on top.
        drawFire(graphics, x, y);
        drawMercury(graphics, x, y);
        drawMarks(graphics, x, y);
        drawKnob(graphics, x, y);
        drawReadouts(graphics, x, y);

        centered(graphics, Component.translatable("gui.samogon.inventory"),
                x + IMAGE_W / 2, y + 118, SOFT);
    }

    /**
     * Flames licking up from the baked grate, capped by the arch. The gradient is
     * laid down once per arch course, each course scissored to its own opening, so
     * the fire follows the masonry: full width at the grate, narrowing in the
     * stepped shoulders, and never a lick of orange on the stone.
     */
    private void drawFire(GuiGraphics graphics, int x, int y) {
        int burn = menu.burnTime();
        int total = menu.burnTotal();
        if (burn <= 0 || total <= 0) {
            return;
        }
        float heat = Math.min(1.0F, burn / (float) total);
        int base = y + FLAME_BASE;
        int height = Math.max(4, Math.round((FLAME_BASE - FLAME_TOP) * 0.8F * heat));
        int flicker = (int) ((Util.getMillis() / 90L) % 3L);
        int top = base - height - flicker;

        for (int[] course : ARCH) {
            int from = Math.max(top, y + course[1]);
            int to = Math.min(base, y + course[1] + course[3]);
            if (to <= from) {
                continue;
            }
            graphics.enableScissor(x + course[0], from, x + course[0] + course[2], to);
            graphics.fillGradient(x + 18, top, x + 56, base, 0x00FF9A2E, 0xD8FF7A18);
            graphics.fillGradient(x + 24, top + height / 3, x + 50, base, 0x00FFD36A, 0xE6FFC24A);
            graphics.disableScissor();
        }

        // Put the fuel well back over the flame.
        graphics.blit(PANEL, x + 26, y + 66, 20, 20,
                26 + MARGIN, 66 + MARGIN, 20, 20, PANEL_W, PANEL_H);
    }

    /** Red column climbing the baked glass tube, plus the bulb at its foot. */
    private void drawMercury(GuiGraphics graphics, int x, int y) {
        int span = GAUGE_BASE - GAUGE_TOP;
        double heat = menu.heatPercent() / 100.0;
        int filled = Mth.clamp((int) Math.round(heat / GAUGE_MAX * span), 0, span);
        if (filled > 0) {
            graphics.fill(x + GAUGE_X, y + GAUGE_BASE - filled, x + GAUGE_X + GAUGE_W,
                    y + GAUGE_BASE, MERCURY);
            graphics.fill(x + GAUGE_X + 2, y + GAUGE_BASE - filled, x + GAUGE_X + GAUGE_W - 2,
                    y + GAUGE_BASE, MERCURY_HI);
        }
        // The bulb: 12 px of red inside the baked well, lit by one glint down
        // its middle, exactly under the column.
        graphics.fill(x + 75, y + 91, x + 87, y + 98, MERCURY);
        graphics.fill(x + 79, y + 92, x + 83, y + 95, MERCURY_HI);
    }

    /** The careful window and the scorch line, so the player can aim the damper. */
    private void drawMarks(GuiGraphics graphics, int x, int y) {
        int span = GAUGE_BASE - GAUGE_TOP;
        mark(graphics, x, y, Heat.WINDOW_LOW, span, GREEN);
        mark(graphics, x, y, Heat.WINDOW_HIGH, span, GREEN);
        mark(graphics, x, y, Heat.SCORCH, span, RED);
    }

    private void mark(GuiGraphics graphics, int x, int y, double heat, int span, int color) {
        int at = Mth.clamp(y + GAUGE_BASE - (int) Math.round(heat / GAUGE_MAX * span),
                y + GAUGE_TOP, y + GAUGE_BASE - 1);
        graphics.fill(x + MARK_X, at, x + MARK_X + MARK_W, at + 1, color);
    }

    /** The brass handle riding the baked rail. */
    private void drawKnob(GuiGraphics graphics, int x, int y) {
        int knobX = x + stopX(shownDamper());
        int top = y + KNOB_Y;
        int bottom = top + KNOB_H;
        graphics.fill(knobX, top + 1, knobX + KNOB_W, bottom - 1, BRASS_DARK);
        graphics.fill(knobX + 1, top, knobX + KNOB_W - 1, bottom, BRASS_DARK);
        graphics.fill(knobX + 1, top + 1, knobX + KNOB_W - 1, bottom - 1, BRASS);
        graphics.fill(knobX + 2, top + 2, knobX + KNOB_W - 2, top + 4, BRASS_HI);
        graphics.fill(knobX + 4, top + 6, knobX + 6, bottom - 5, BRASS_DARK);
    }

    /** Heat, the damper name, the burn left in the log and the furnace size. */
    private void drawReadouts(GuiGraphics graphics, int x, int y) {
        int percent = menu.heatPercent();
        double value = percent / 100.0;
        int color = Heat.scorching(value) ? RED : Heat.inWindow(value) ? GREEN : INK;
        graphics.drawString(font, percent + "%", x + TEXT_X, y + 34, color, false);
        graphics.drawString(font, Component.translatable("heat.samogon.damper." + shownDamper()),
                x + TEXT_X, y + 46, INK, false);

        // Fuel left in the log on the fire: label on the left, percentage pinned
        // to the right edge, and a bar under it.
        int burn = menu.burnTime();
        int total = menu.burnTotal();
        String left = total > 0 && burn > 0
                ? String.format(Locale.ROOT, "%d%%", Math.round(100.0F * burn / total))
                : "--";
        int valueX = x + READOUT_RIGHT - font.width(left);
        Component label = Component.translatable("gui.samogon.firebox.fuel");
        int labelRoom = Math.max(0, valueX - (x + TEXT_X) - READOUT_GAP);
        graphics.drawString(font, font.plainSubstrByWidth(label.getString(), labelRoom),
                x + TEXT_X, y + 77, SOFT, false);
        graphics.drawString(font, left, valueX, y + 77, INK, false);

        graphics.fill(x + TEXT_X, y + FUEL_BAR_Y, x + READOUT_RIGHT, y + FUEL_BAR_Y + FUEL_BAR_H,
                TRACK);
        if (burn > 0 && total > 0) {
            int width = READOUT_RIGHT - TEXT_X;
            int filled = Math.max(1, Math.round(width * Math.min(1.0F, burn / (float) total)));
            graphics.fill(x + TEXT_X, y + FUEL_BAR_Y, x + TEXT_X + filled,
                    y + FUEL_BAR_Y + FUEL_BAR_H, FLAME);
        }

        Component size = menu.formed()
                ? Component.translatable("gui.samogon.firebox.large")
                : Component.translatable("gui.samogon.firebox.small");
        graphics.drawString(font, size, x + 9, y + 104, menu.formed() ? GREEN : SOFT, false);

        if (Heat.scorching(value)) {
            graphics.drawString(font, Component.translatable("gui.samogon.firebox.scorching"),
                    x + TEXT_X, y + 104, RED, false);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        // Explain only the empty slot. Once a fuel item sits there (or is carried
        // on the cursor) super.render already draws its own tooltip, and a second
        // box at the same corner would hide the item name and its burn time.
        boolean slotFree = (hoveredSlot == null || !hoveredSlot.hasItem())
                && menu.getCarried().isEmpty();
        if (slotFree && isHovering(FireboxMenu.FUEL_X, FireboxMenu.FUEL_Y, 16, 16, mouseX, mouseY)) {
            graphics.renderTooltip(font,
                    Component.translatable("gui.samogon.firebox.fuel.tooltip"), mouseX, mouseY);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // Labels are painted in renderBg; this keeps item tooltips above them.
    }

    private void centered(GuiGraphics graphics, Component text, int centerX, int y, int color) {
        graphics.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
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
        // Drop the optimistic value as soon as the server confirms it.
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
        return mouseX >= lx - 4 && mouseX < lx + LEVER_W + 4
                && mouseY >= ly - 5 && mouseY < ly + KNOB_H;
    }

    private void setDamperFromMouse(double mouseX) {
        double travel = LEVER_W - KNOB_W;
        int stop = Math.round((float) ((mouseX - (leftPos + LEVER_X) - KNOB_W / 2.0)
                / travel * (Heat.DAMPER_LEVELS - 1)));
        stop = Mth.clamp(stop, 0, Heat.DAMPER_LEVELS - 1);
        pendingDamper = stop;
        // Only tell the server when the value really moved, not on every
        // mouse-move event, or a single drag floods it with packets.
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