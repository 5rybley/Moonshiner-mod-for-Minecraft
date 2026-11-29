package ru.samogon.process;

/**
 * Headless checks for the heat curves. These are plain numbers, so the test
 * pins the exact shape of the firebox damper, the machine load, the spread over
 * distance and the scorch/bonus score.
 */
public final class HeatTest {
    private static final double EPS = 1e-6;

    public static void main(String[] args) {
        // Damper positions, small vs large furnace.
        require(Heat.sourceTemp(false, 0) == 0.0, "small furnace off is cold");
        require(Heat.sourceTemp(false, 2) == 0.70, "small furnace steady is 0.70");
        require(Heat.sourceTemp(false, 4) == 1.05, "small furnace blazing is 1.05");
        require(Heat.sourceTemp(true, 2) == 0.90, "large furnace steady is 0.90");
        require(Heat.sourceTemp(true, 4) == 1.40, "large furnace blazing is 1.40");
        require(Heat.sourceTemp(true, 2) > Heat.sourceTemp(false, 2), "large is hotter than small");
        // The damper index is clamped instead of throwing.
        require(Heat.sourceTemp(true, 99) == Heat.sourceTemp(true, 4), "damper clamps high");
        require(Heat.sourceTemp(true, -3) == 0.0, "damper clamps low");

        // Fuel burn grows with the damper and is zero when the fire is out.
        require(Heat.fuelBurn(0) == 0.0, "no fuel use when off");
        require(Heat.fuelBurn(2) == 1.0, "steady burns at 1x");
        require(Heat.fuelBurn(4) > Heat.fuelBurn(3), "blazing burns faster than strong");

        // Machine load: the same damper feeds fewer machines on a small furnace.
        double smallCold = Heat.effectiveSource(0.70, false, 3, 0.25);
        double largeCold = Heat.effectiveSource(0.90, true, 3, 0.25);
        require(smallCold < 0.70 && smallCold > 0.0, "load lowers the small furnace");
        require(largeCold > smallCold, "the large furnace keeps more heat under load");
        double smallNone = Heat.effectiveSource(0.70, false, 0, 0.25);
        require(near(smallNone, 0.70), "no machines means no load loss");

        // Distance and valves.
        double atSource = Heat.tempAt(0.90, 0, 0.9, 1.0);
        require(near(atSource, 0.90), "zero distance keeps the source heat");
        double onePipe = Heat.tempAt(0.90, 1, 0.9, 1.0);
        require(near(onePipe, 0.81), "one pipe loses the pipe loss");
        double throttled = Heat.tempAt(0.90, 1, 0.9, 0.35);
        require(throttled < onePipe, "a valve cools the pipe behind it");

        // Thresholds.
        require(!Heat.working(0.29), "below the working floor is idle");
        require(Heat.working(0.30), "at the floor it works");
        require(Heat.inWindow(0.55) && Heat.inWindow(0.80), "window edges count");
        require(!Heat.inWindow(0.54) && !Heat.inWindow(0.81), "outside the window does not");
        require(!Heat.scorching(1.05), "at the scorch line is still safe");
        require(Heat.scorching(1.06), "above it scorches");

        // The score rewards the window and punishes scorching.
        require(Heat.heatScore(1.0, 0.0) == 8, "a perfect window run gives +8");
        require(Heat.heatScore(0.0, 1.0) == -20, "a full scorch gives -20");
        require(Heat.heatScore(0.0, 0.0) == 0, "a plain run changes nothing");
        int mixed = Heat.heatScore(0.5, 0.5);
        require(mixed < 0, "scorching outweighs a half window");

        // Pacing.
        require(near(Heat.speedFactor(0.65), 1.0), "reference heat is normal pace");
        require(Heat.speedFactor(0.0) == 0.25, "cold heat floors the pace");
        require(Heat.speedFactor(99.0) == 2.0, "overheat caps the pace at 2x");

        // The watch turns a run into the same score: window ticks pay, scorch
        // ticks cost, and a run with nothing in it changes nothing.
        HeatWatch watch = new HeatWatch();
        require(watch.score() == 0 && watch.empty(), "an untouched watch scores zero");
        for (int i = 0; i < 100; i++) {
            watch.sample(0.65);
        }
        require(near(watch.windowFraction(), 1.0), "steady heat fills the window");
        require(watch.score() == 8, "a run held in the window gives +8");
        require(!watch.scorching(), "the window does not scorch");
        watch.reset();
        for (int i = 0; i < 100; i++) {
            watch.sample(1.40);
        }
        require(near(watch.scorchFraction(), 1.0), "full flame fills the scorch share");
        require(watch.score() == -20, "a run at full flame gives -20");
        require(watch.scorching(), "the latest sample scorches");
        watch.reset();
        for (int i = 0; i < 100; i++) {
            watch.sample(0.40);
        }
        require(watch.score() == 0, "heat outside the window neither pays nor costs");
        watch.reset();
        watch.load(100, 40, 20);
        require(watch.ticks() == 100, "a loaded run keeps its length");
        require(near(watch.windowFraction(), 0.40), "a loaded run keeps its window share");
        require(watch.score() < 0, "a partly scorched run loses quality");

        System.out.println("Heat curves passed");
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < EPS;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private HeatTest() {
    }
}
