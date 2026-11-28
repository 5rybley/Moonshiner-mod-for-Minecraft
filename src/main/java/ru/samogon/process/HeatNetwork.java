package ru.samogon.process;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Spreads heat from one firebox through a pipe graph.
 *
 * <p>The pipes and valves form an ordinary graph; heat drops by a fixed factor
 * per pipe and is additionally attenuated by any valve on the way. Because heat
 * only ever decreases along an edge, the hottest path to a node is found by
 * expanding nodes from hottest to coldest, which is exact and needs no
 * iteration.</p>
 *
 * <p>The graph itself is supplied by the caller, so this class stays free of
 * Minecraft types and is covered by {@code verifyHeatNetwork}. The block
 * entities adapt their pipes to the {@link Graph} interface.</p>
 */
public final class HeatNetwork {
    /** The pipe graph as one firebox sees it. */
    public interface Graph<N> {
        /** Every node reachable in one step from {@code node} (its pipe neighbours). */
        Iterable<N> neighbours(N node);

        /** Fraction of heat that passes from {@code from} into {@code to}; 1 for a plain pipe. */
        double transfer(N from, N to);
    }

    private HeatNetwork() {
    }

    /**
     * Hottest heat value at every node reachable from {@code source}.
     *
     * @param sourceTemp heat at the source, already reduced by the machine load
     *                   ({@link Heat#effectiveSource}); 0 disables the network
     * @param loss       fraction of heat that survives each pipe edge (0..1)
     * @param maxNodes   safety cap so a careless build cannot stall the server
     * @return the heat per node; nodes that are too cold or unreachable are absent
     */
    public static <N> Map<N, Double> distribute(N source, Graph<N> graph, double sourceTemp,
                                                double loss, int maxNodes) {
        Map<N, Double> best = new HashMap<>();
        if (source == null || sourceTemp <= 0 || maxNodes <= 0) return best;
        PriorityQueue<Step<N>> queue = new PriorityQueue<>(
                Comparator.comparingDouble((Step<N> s) -> s.heat).reversed());
        queue.add(new Step<>(source, sourceTemp));
        best.put(source, sourceTemp);
        int settled = 0;
        while (!queue.isEmpty() && settled < maxNodes) {
            Step<N> step = queue.poll();
            Double known = best.get(step.node);
            if (known == null || step.heat < known - 1e-9) continue;
            settled++;
            for (N next : graph.neighbours(step.node)) {
                if (next == null) continue;
                double value = step.heat * loss * graph.transfer(step.node, next);
                if (value <= 0) continue;
                Double current = best.get(next);
                if (current == null) {
                    if (best.size() >= maxNodes) continue;
                } else if (value <= current + 1e-9) {
                    continue;
                }
                best.put(next, value);
                queue.add(new Step<>(next, value));
            }
        }
        return best;
    }

    private record Step<N>(N node, double heat) {
    }
}
