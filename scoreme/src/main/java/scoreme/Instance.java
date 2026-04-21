package scoreme;

import java.util.*;

/**
 * Encapsulates a fully-parsed scheduling problem instance.
 *
 * Design decision: adjacency-set representation for the conflict graph.
 * Checking "are ti and tj in conflict?" is O(1) with a HashSet per node,
 * which is critical inside the inner loop of DSATUR and local-search.
 * An adjacency matrix would be O(1) too but wastes n² memory for sparse graphs.
 */
public class Instance {

    public final int           n;             // number of tasks
    public final int           K;             // number of slots
    public final int           d;             // resource dimensions (4)
    public final List<Task>    tasks;
    public final double[][]    capacities;    // [slot][dim]
    public final Set<Integer>[] adjSets;      // conflict graph adjacency

    @SuppressWarnings("unchecked")
    public Instance(List<Task> tasks, double[][] capacities,
                    List<int[]> conflictEdges, int K) {
        this.n          = tasks.size();
        this.K          = K;
        this.d          = capacities[0].length;
        this.tasks      = Collections.unmodifiableList(tasks);
        this.capacities = capacities;

        // Build adjacency sets
        adjSets = new HashSet[n];
        for (int i = 0; i < n; i++) adjSets[i] = new HashSet<>();
        for (int[] e : conflictEdges) {
            adjSets[e[0]].add(e[1]);
            adjSets[e[1]].add(e[0]);
        }
    }

    /** True iff tasks i and j share a conflict edge. */
    public boolean conflicts(int i, int j) {
        return adjSets[i].contains(j);
    }

    /** Degree of task i in the conflict graph. */
    public int degree(int i) { return adjSets[i].size(); }

    /**
     * Compute the chromatic number lower bound: max clique size via greedy.
     * Used in feasibility pre-check.
     */
    public int greedyCliqueLowerBound() {
        int best = 1;
        for (int start = 0; start < n; start++) {
            List<Integer> clique = new ArrayList<>();
            clique.add(start);
            for (int v = 0; v < n; v++) {
                if (v == start) continue;
                boolean allAdj = true;
                for (int u : clique) {
                    if (!conflicts(v, u)) { allAdj = false; break; }
                }
                if (allAdj) clique.add(v);
            }
            best = Math.max(best, clique.size());
        }
        return best;
    }

    @Override
    public String toString() {
        return String.format("Instance{n=%d, K=%d, d=%d, edges=%d}",
                n, K, d, adjSets[0].size()); // rough
    }
}
