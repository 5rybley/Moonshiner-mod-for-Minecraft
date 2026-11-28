package ru.samogon.process;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Headless checks for the heat network: a straight run loses heat per pipe, a
 * branch feeds both sides, a valve cools everything behind it and the node cap
 * stops a runaway build. The fake graph is plain strings, so no Minecraft types
 * are involved.
 */
public final class HeatNetworkTest {
    public static void main(String[] args) {
        // A straight run of pipes cools by the loss factor each step.
        Net chain = new Net();
        chain.link("fire", "p1");
        chain.link("p1", "p2");
        chain.link("p2", "p3");
        Map<String, Double> run = HeatNetwork.distribute("fire", chain, 0.90, 0.9, 256);
        require(near(run.get("fire"), 0.90), "the source keeps its heat");
        require(near(run.get("p1"), 0.81), "first pipe drops once");
        require(near(run.get("p2"), 0.729), "second pipe drops twice");
        require(run.get("p3") < run.get("p2"), "heat keeps falling down the run");

        // A branch feeds both arms.
        Net branch = new Net();
        branch.link("fire", "hub");
        branch.link("hub", "left");
        branch.link("hub", "right");
        Map<String, Double> tree = HeatNetwork.distribute("fire", branch, 0.90, 0.9, 256);
        require(near(tree.get("left"), tree.get("right")), "both branches get the same heat");
        require(tree.get("left") < 0.90, "a branch is cooler than the source");

        // A valve throttles the whole run behind it.
        Net valved = new Net();
        valved.link("fire", "p1");
        valved.link("p1", "valve");
        valved.linkFactor("valve", "p2", 0.35);
        valved.link("p2", "p3");
        Map<String, Double> throttled = HeatNetwork.distribute("fire", valved, 0.90, 0.9, 256);
        require(throttled.get("p2") < throttled.get("p1") * 0.5, "the valve cuts the heat downstream");
        require(throttled.get("p3") < throttled.get("p2"), "the run stays cool after the valve");

        // A closed valve (factor 0) cuts the branch off entirely.
        Net closed = new Net();
        closed.link("fire", "p1");
        closed.linkFactor("p1", "dead", 0.0);
        Map<String, Double> cut = HeatNetwork.distribute("fire", closed, 0.90, 0.9, 256);
        require(cut.get("dead") == null, "a closed valve leaves the far side unreached");

        // Of two paths, the hotter one wins.
        Net diamond = new Net();
        diamond.link("fire", "a");
        diamond.link("a", "goal");
        diamond.link("fire", "b");
        diamond.linkFactor("b", "goal", 0.1);
        Map<String, Double> best = HeatNetwork.distribute("fire", diamond, 1.0, 0.9, 256);
        require(near(best.get("goal"), 1.0 * 0.9 * 0.9), "the hotter path decides the node");

        // The node cap stops a very long run.
        Net longRun = new Net();
        longRun.link("fire", "n0");
        for (int i = 0; i < 40; i++) {
            longRun.link("n" + i, "n" + (i + 1));
        }
        Map<String, Double> capped = HeatNetwork.distribute("fire", longRun, 1.0, 0.9, 5);
        require(capped.size() <= 5, "the network obeys the node cap, got " + capped.size());

        // A cold source produces nothing.
        require(HeatNetwork.distribute("fire", chain, 0.0, 0.9, 256).isEmpty(), "a cold fire spreads nothing");

        System.out.println("Heat network passed");
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1e-6;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private HeatNetworkTest() {
    }

    /** A plain undirected string graph with an optional per-edge transfer factor. */
    private static final class Net implements HeatNetwork.Graph<String> {
        private final Map<String, List<String>> adjacency = new HashMap<>();
        private final Map<String, Double> factors = new HashMap<>();

        void link(String a, String b) {
            linkFactor(a, b, 1.0);
        }

        void linkFactor(String a, String b, double factor) {
            adjacency.computeIfAbsent(a, key -> new ArrayList<>()).add(b);
            adjacency.computeIfAbsent(b, key -> new ArrayList<>()).add(a);
            factors.put(a + ">" + b, factor);
            factors.put(b + ">" + a, factor);
        }

        @Override
        public Iterable<String> neighbours(String node) {
            return adjacency.getOrDefault(node, List.of());
        }

        @Override
        public double transfer(String from, String to) {
            return factors.getOrDefault(from + ">" + to, 1.0);
        }
    }
}
