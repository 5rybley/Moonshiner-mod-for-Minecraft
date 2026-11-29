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
 * across it, the bolt collars, the thermometer housing and the dimple the
 * handwheel sits in - is baked into {@code textures/gui/valve_panel.png} by
 * {@code tools/GenerateValveGui.java}. Only the live parts are painted here: the
 * heat glowing in the two bores, the mercury column, the mark where the target
 * is set and the handwheel itself, which is turned with the mouse.</p>
 *
 * <p>The pipe is the point of the panel: the left bore is what arrives at the
 * valve, the right bore is what leaves it, so the two sides of the throttle can
 * be compared at a glance instead of being guessed from one number. The target
 * is not picked on a slider but turned on a valve wheel, like the real thing:
 * a drag around the rim or a turn of the scroll wheel sets it.</p>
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
    /** The mark showing where the target is set. */
    private static final int MARK_X = 71;
    private static final int MARK_W = 4;

    /** The full scale of the gauge: the large furnace's blazing fire. */
    private static final double GAUGE_MAX = 1.4;

    /** The handwheel, big enough to grab, and its hit test. */
    private static final int WHEEL_CX = 132;
    private static final int WHEEL_CY = 64;
    private static final int WHEEL_R = 24;
    /** Thickness of the rim, from the outside in. */
    private static final int RIM = 3;
    /** Empty sits at -135 degrees from the top, full at +135, clockwise. */
    private static final double SWEEP_START = -135.0;
    private static final double SWEEP = 270.0;
    /** How far outside the rim a click still grabs the wheel. */
    private static final int WHEEL_GRAB = 8;
    /** One notch of the mouse wheel turns the valve this many target steps. */
    private static final int SCROLL_STEPS = 2;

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
    /**
     * The handwheel is cast copper: a warm orange-brown, five tones from the
     * deep shade under the rim to the specular streak on its top edge.
     */
    private static final int COPPER_DARK = 0xFF6B3512;
    private static final int COPPER_LO = 0xFF8E4B1E;
    private static final int COPPER = 0xFFB87333;
    private static final int COPPER_HI = 0xFFDA9B5E;
    private static final int COPPER_SHEEN = 0xFFF4C892;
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
        drawWheel(graphics, x, y);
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

    /**
     * The handwheel, painted into the page. A valve wheel, not a disc: a thin
     * cast rim open in the middle, four slim spokes and a small raised hub, so
     * the plate behind it shows through the gaps. Lit from the upper left, the
     * rim takes a bright edge and a glint on top, and the red mark riding the
     * rim says where the valve is set.
     */
    private void drawWheel(GuiGraphics graphics, int x, int y) {
        int cx = x + WHEEL_CX;
        int cy = y + WHEEL_CY;
        double angle = shownAngle();

        // The rim. Three pixels of casting, a lit outer edge uphill, shade
        // downhill, and a dark groove where it turns in toward the spokes.
        ring(graphics, cx, cy, WHEEL_R, WHEEL_R - RIM, COPPER);
        arc(graphics, cx, cy, WHEEL_R - 1, -170, -20, COPPER_HI, 1);
        arc(graphics, cx, cy, WHEEL_R - 2, -140, -60, COPPER_SHEEN, 1);
        arc(graphics, cx, cy, WHEEL_R - 1, 30, 150, COPPER_LO, 1);
        arc(graphics, cx, cy, WHEEL_R - RIM, -180, 180, COPPER_DARK, 1);
        // The underside of the rim, seen through the wheel.
        arc(graphics, cx, cy, WHEEL_R - RIM - 1, -70, 70, COPPER_LO, 1);

        // Four spokes, kept slim: a bright edge uphill, the body, and shade.
        for (int spoke = 0; spoke < 4; spoke++) {
            double bearing = angle + spoke * 90.0;
            line(graphics, cx, cy, bearing, 4, WHEEL_R - RIM, COPPER, 2);
            line(graphics, cx - 1, cy - 1, bearing, 6, WHEEL_R - RIM - 2, COPPER_HI, 1);
            line(graphics, cx + 1, cy + 1, bearing, 7, WHEEL_R - RIM - 1, COPPER_DARK, 1);
        }

        // A small hub: dark collar, bright face, one specular pixel uphill.
        disc(graphics, cx, cy, 5, COPPER_DARK);
        disc(graphics, cx, cy, 4, COPPER_LO);
        disc(graphics, cx - 1, cy - 1, 3, COPPER);
        disc(graphics, cx - 2, cy - 2, 1, COPPER_SHEEN);

        // The index mark sits on the rim and carries a bright tip.
        line(graphics, cx, cy, angle, WHEEL_R - RIM, WHEEL_R + 1, MERCURY, 2);
        line(graphics, cx, cy, angle, WHEEL_R + 1, WHEEL_R + 1, MERCURY_HI, 2);
    }

    /** A radial mark, one two-pixel dab per pixel of radius. */
    private void line(GuiGraphics graphics, int cx, int cy, double degrees,
                      int from, int to, int color, int width) {
        double rad = Math.toRadians(degrees);
        double dx = Math.sin(rad);
        double dy = -Math.cos(rad);
        int pad = width / 2;
        for (int r = from; r <= to; r++) {
            int px = cx + (int) Math.round(dx * r);
            int py = cy + (int) Math.round(dy * r);
            graphics.fill(px - pad, py - pad, px - pad + width, py - pad + width, color);
        }
    }

    /** A one-pixel arc, one dab per degree, where 0 is up and 90 is right. */
    private void arc(GuiGraphics graphics, int cx, int cy, double radius,
                     double from, double to, int color, int width) {
        int steps = Math.max(1, (int) Math.abs(Math.round(to - from)));
        for (int i = 0; i <= steps; i++) {
            double degrees = from + (to - from) * i / (double) steps;
            double rad = Math.toRadians(degrees);
            int px = cx + (int) Math.round(Math.sin(rad) * radius);
            int py = cy - (int) Math.round(Math.cos(rad) * radius);
            graphics.fill(px, py, px + width, py + width, color);
        }
    }

    /** A filled disc of whole pixels. */
    private void disc(GuiGraphics graphics, int cx, int cy, int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            int half = span(radius, dy);
            if (half >= 0) {
                graphics.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
            }
        }
    }

    /** Pixels of a circle of {@code radius} at row {@code dy}, or -1 outside it. */
    private void ring(GuiGraphics graphics, int cx, int cy, int outer, int inner, int color) {
        for (int dy = -outer; dy <= outer; dy++) {
            int edge = span(outer, dy);
            if (edge < 0) {
                continue;
            }
            int hole = Math.abs(dy) <= inner ? span(inner, dy) : -1;
            if (hole < 0) {
                graphics.fill(cx - edge, cy + dy, cx + edge + 1, cy + dy + 1, color);
            } else {
                graphics.fill(cx - edge, cy + dy, cx - hole, cy + dy + 1, color);
                graphics.fill(cx + hole + 1, cy + dy, cx + edge + 1, cy + dy + 1, color);
            }
        }
    }

    private static int span(int radius, int dy) {
        int square = radius * radius - dy * dy;
        return square < 0 ? -1 : (int) Math.sqrt(square);
    }

    /** Where the red mark points for the current target. */
    private double shownAngle() {
        return SWEEP_START + SWEEP * shownTarget()
                / (double) (HeatValveMenu.TARGET_STEPS * HeatValveMenu.TARGET_STEP);
    }

    /** The target and the damper position the valve settled on. */
    private void drawReadouts(GuiGraphics graphics, int x, int y) {
        row(graphics, x, y + 96, Component.translatable("gui.samogon.valve.target"),
                percent(shownTarget() / 1000.0F), INK);
        // The damper is a single word, so it gets the row to itself: a label
        // plus a word would need more room than the column has.
        graphics.drawString(font, Component.translatable("valve.samogon.open." + menu.open()),
                x + TEXT_X, y + 107, menu.open() == 0 ? INK : SOFT, false);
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
        if (button == 0 && overWheel(mouseX, mouseY)) {
            dragging = true;
            sentTarget = -1;
            setTargetFromWheel(mouseX, mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            setTargetFromWheel(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (overWheel(mouseX, mouseY)) {
            turnBy(scrollY > 0 ? SCROLL_STEPS : -SCROLL_STEPS);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        // A wheel is not an obvious control on a static page, so say what it
        // does while the mouse is on it.
        if (overWheel(mouseX, mouseY)) {
            graphics.renderTooltip(font,
                    Component.translatable("gui.samogon.valve.hint"), mouseX, mouseY);
        }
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

    private boolean overWheel(double mouseX, double mouseY) {
        double dx = mouseX - (leftPos + WHEEL_CX);
        double dy = mouseY - (topPos + WHEEL_CY);
        double reach = WHEEL_R + WHEEL_GRAB;
        return dx * dx + dy * dy <= reach * reach;
    }

    /** Angle of the mouse around the wheel: 0 at the top, positive clockwise. */
    private double angleAt(double mouseX, double mouseY) {
        double dx = mouseX - (leftPos + WHEEL_CX);
        double dy = mouseY - (topPos + WHEEL_CY);
        return Math.toDegrees(Math.atan2(dx, -dy));
    }

    /** Turns the valve so its mark points at the mouse. */
    private void setTargetFromWheel(double mouseX, double mouseY) {
        // Outside the sweep (under the wheel) the value simply stops at the
        // nearest end instead of jumping across the scale.
        double fraction = (angleAt(mouseX, mouseY) - SWEEP_START) / SWEEP;
        sendStep((int) Math.round(Mth.clamp(fraction, 0.0, 1.0) * HeatValveMenu.TARGET_STEPS));
    }

    /**
     * One step of the scroll wheel is a whole percent: fine enough to trim a
     * target, coarse enough not to need thirty notches.
     */
    private void turnBy(int steps) {
        int step = Math.round(shownTarget() / (float) HeatValveMenu.TARGET_STEP) + steps;
        sendStep(step);
    }

    private void sendStep(int step) {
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