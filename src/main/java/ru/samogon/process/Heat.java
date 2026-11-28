package ru.samogon.process;

/**
 * Heat curves for the firebox and the heat network.
 *
 * <p>Everything in this class is plain arithmetic so the whole heat model can be
 * checked headlessly (see {@code verifyHeat}). The numbers are gameplay values:
 * the firebox damper has five positions and each one fixes how hot the fire at
 * the furnace is, how fast it eats fuel and how much heat is left for the pipes
 * once the connected machines have taken their share.</p>
 *
 * <p>The scale is the same one {@link Environment} and the pot still already
 * speak: 0 is cold, about 0.65 is the "steady" working point, values over
 * {@link #SCORCH} burn the mash. Keeping one scale means a pipe is just another
 * heat source and the machines need no new branches.</p>
 */
public final class Heat {
    /** Damper positions: 0 closed, 1 embers, 2 steady, 3 strong, 4 blazing. */
    public static final int DAMPER_LEVELS = 5;
    /** Below this a machine has no useful heat and stands still. */
    public static final double MIN_WORKING = 0.30;
    /** Lowest heat of the careful window that earns the quality bonus. */
    public static final double WINDOW_LOW = 0.55;
    /** Highest heat of the careful window that earns the quality bonus. */
    public static final double WINDOW_HIGH = 0.80;
    /** Above this the mash scorches. Only the top damper position reaches it. */
    public static final double SCORCH = 1.05;
    /** Reference heat at which a hot step runs at its normal pace. */
    public static final double SPEED_REFERENCE = 0.65;

    /** Heat at the furnace mouth for the small (free-standing) firebox. */
    private static final double[] SMALL_TEMP = {0.0, 0.45, 0.70, 0.90, 1.05};
    /** Heat at the furnace mouth for the large (2x2x2) firebox. */
    private static final double[] LARGE_TEMP = {0.0, 0.60, 0.90, 1.15, 1.40};
    /** Fuel burn multiplier per damper position. */
    private static final double[] FUEL_BURN = {0.0, 0.4, 1.0, 1.8, 2.8};

    /** How much heat the small firebox can supply before the connected machines eat into it. */
    private static final double SUPPLY_SMALL = 1.0;
    /** The large firebox supplies three times as much, so it feeds many more machines. */
    private static final double SUPPLY_LARGE = 3.0;

    private Heat() {
    }

    /** Heat at the furnace mouth for a damper position, given the furnace size. */
    public static double sourceTemp(boolean large, int damper) {
        double[] table = large ? LARGE_TEMP : SMALL_TEMP;
        return table[level(damper, table.length)];
    }

    /** How fast fuel is spent at a damper position; 0 when the fire is out. */
    public static double fuelBurn(int damper) {
        return FUEL_BURN[level(damper, FUEL_BURN.length)];
    }

    /**
     * Effective heat at the furnace once the connected machines have drawn their
     * share. A small firebox supports a couple of machines; the large one has
     * three times the supply and keeps its heat with a whole workshop attached.
     */
    public static double effectiveSource(double sourceTemp, boolean large, int consumers, double load) {
        double supply = large ? SUPPLY_LARGE : SUPPLY_SMALL;
        int draw = Math.max(0, consumers);
        double factor = supply / (supply + Math.max(0.0, load) * draw);
        return sourceTemp * factor;
    }

    /**
     * Heat at a pipe {@code distance} edges from the furnace, after the valve
     * factors along the path. A pipe run loses a fixed fraction per edge, so a
     * small firebox fades out after a few pipes while a large one reaches across
     * the workshop.
     */
    public static double tempAt(double sourceEff, int distance, double loss, double valveProduct) {
        return sourceEff * Math.pow(loss, Math.max(0, distance)) * valveProduct;
    }

    /** Whether the heat is enough to run a hot step at all. */
    public static boolean working(double heat) {
        return heat >= MIN_WORKING;
    }

    /** Whether the heat scorches the mash. */
    public static boolean scorching(double heat) {
        return heat > SCORCH;
    }

    /** Whether the heat is inside the careful window that earns the bonus. */
    public static boolean inWindow(double heat) {
        return heat >= WINDOW_LOW && heat <= WINDOW_HIGH;
    }

    /**
     * Quality change from how the fire was run: a small bonus for time spent in
     * the careful window, a larger penalty for time spent scorching. Both
     * fractions are 0..1 of the hot step's duration.
     */
    public static int heatScore(double windowFraction, double scorchFraction) {
        double window = Simulation.clamp(windowFraction, 0.0, 1.0);
        double scorch = Simulation.clamp(scorchFraction, 0.0, 1.0);
        return (int) Math.round(8.0 * window - 20.0 * scorch);
    }

    /** How a hot step is paced by the heat it is given. */
    public static double speedFactor(double heat) {
        return Simulation.clamp(heat / SPEED_REFERENCE, 0.25, 2.0);
    }

    private static int level(int damper, int size) {
        return Math.max(0, Math.min(size - 1, damper));
    }
}
