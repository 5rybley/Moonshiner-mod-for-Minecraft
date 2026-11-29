package ru.samogon.process;

/**
 * Follows the fire through one hot step and turns it into a quality score.
 *
 * <p>A mash tun or a brewery kettle is sampled once per tick while it works:
 * time inside {@link Heat#WINDOW_LOW}..{@link Heat#WINDOW_HIGH} earns a small
 * bonus, time above {@link Heat#SCORCH} earns a much bigger penalty, and time
 * that is merely warm earns nothing. The result is a single number in the
 * spirit of {@link Heat#heatScore(double, double)}: at most +8 for a run kept
 * exactly in the careful window, down to -20 for a run left at full flame.</p>
 */
public final class HeatWatch {
    private int ticks;
    private int windowTicks;
    private int scorchTicks;
    /** Whether the latest sample was above the scorch line. */
    private boolean scorching;

    /** Records one tick of a hot step run at {@code heat}. */
    public void sample(double heat) {
        ticks++;
        scorching = Heat.scorching(heat);
        if (scorching) {
            scorchTicks++;
        } else if (Heat.inWindow(heat)) {
            windowTicks++;
        }
    }

    /** Fraction of the run spent in the careful window, 0..1. */
    public double windowFraction() {
        return ticks == 0 ? 0.0 : windowTicks / (double) ticks;
    }

    /** Fraction of the run spent scorching, 0..1. */
    public double scorchFraction() {
        return ticks == 0 ? 0.0 : scorchTicks / (double) ticks;
    }

    /** Quality change this run earned, from -20 to +8. */
    public int score() {
        return Heat.heatScore(windowFraction(), scorchFraction());
    }

    /** Whether the fire is scorching right now, for soot and hissing. */
    public boolean scorching() {
        return scorching;
    }

    /** How many ticks have been sampled. */
    public int ticks() {
        return ticks;
    }

    /** Whether anything has been sampled at all. */
    public boolean empty() {
        return ticks == 0;
    }

    /** Forgets the run: called when a step starts, stops or is reloaded. */
    public void reset() {
        ticks = 0;
        windowTicks = 0;
        scorchTicks = 0;
        scorching = false;
    }

    /** Restores a saved run. */
    public void load(int ticks, int windowTicks, int scorchTicks) {
        this.ticks = Math.max(0, ticks);
        this.windowTicks = Math.max(0, Math.min(this.ticks, windowTicks));
        this.scorchTicks = Math.max(0, Math.min(this.ticks - this.windowTicks, scorchTicks));
        this.scorching = false;
    }

    /** Sampled ticks, window ticks and scorch ticks, in that order, for NBT. */
    public int[] save() {
        return new int[] {ticks, windowTicks, scorchTicks};
    }
}