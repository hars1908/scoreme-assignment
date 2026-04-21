package scoreme;

import java.util.Arrays;

/**
 * Brute-force optimal solver for small instances (n ≤ 14).
 *
 * Design decision: used exclusively for benchmarking Tasks 6 to compute the
 * empirical approximation ratio.  The exponential time complexity (K^n) makes
 * it unusable beyond n≈12, but for small instances it guarantees optimality.
 *
 * Optimisation: prune branches early when partial assignment already violates
 * F1, F2, or F3 (backtracking).  This reduces the effective search space
 * drastically for constrained instances.
 */
public class BruteForce {

    private int[]  bestSigma;
    private double bestPenalty;
    private final Instance inst;

    public BruteForce(Instance inst) {
        this.inst = inst;
    }

    /**
     * Enumerate all assignments and return the minimum-penalty feasible one.
     * Returns null if the instance is infeasible.
     *
     * @param timeLimitMs abort and return best-found after this many ms
     */
    public Scheduler.Result solve(long timeLimitMs) {
        long start = System.currentTimeMillis();
        bestSigma   = null;
        bestPenalty = Double.MAX_VALUE;

        int[] sigma = new int[inst.n];
        Arrays.fill(sigma, -1);
        double[][] load = new double[inst.K][inst.d];

        backtrack(sigma, load, 0, start, timeLimitMs);

        long ms = System.currentTimeMillis() - start;
        if (bestSigma == null)
            return new Scheduler.Result(sigma, Double.MAX_VALUE, ms, false,
                                        "Brute force found no feasible assignment");
        return new Scheduler.Result(bestSigma, bestPenalty, ms, true, null);
    }

    private void backtrack(int[] sigma, double[][] load, int idx,
                           long start, long limit) {
        if (System.currentTimeMillis() - start > limit) return;

        if (idx == inst.n) {
            double p = PenaltyFunction.compute(inst, sigma);
            if (p < bestPenalty) {
                bestPenalty = p;
                bestSigma   = sigma.clone();
            }
            return;
        }

        Task t = inst.tasks.get(idx);
        for (int s = t.slaLo; s <= t.slaHi; s++) {
            if (!FeasibilityChecker.canPlace(inst, sigma, load, idx, s)) continue;
            // Assign
            sigma[idx] = s;
            Scheduler.updateLoad(load, t, s, +1);
            backtrack(sigma, load, idx + 1, start, limit);
            // Undo
            Scheduler.updateLoad(load, t, s, -1);
            sigma[idx] = -1;
        }
    }
}
